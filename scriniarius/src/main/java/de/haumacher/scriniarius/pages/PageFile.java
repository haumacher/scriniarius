/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.pages;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageTree;

import com.top_logic.ai.core.pdf.PdfDocuments;
import com.top_logic.ai.core.pdf.PdfException;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.util.error.TopLogicException;

/**
 * The file of a document whose pages are changed: a PDF, or a picture, which counts as a PDF made of
 * it.
 *
 * <p>
 * The page tree of the PDF is changed, the pages are not copied into a new one: what belongs to the
 * PDF as a whole stays, such as embedded files and metadata, and a page keeps its content as it is.
 * </p>
 */
final class PageFile {

	/** The most pages whose arrangement can be edited: each is a picture with buttons on the screen. */
	static final int MAX_PAGES = 500;

	/** The most bytes the documents split off have together, which are in the memory until they are stored. */
	private static final long MAX_PARTS_MB = 256;

	private static final COSName PERMS = COSName.getPDFName("Perms");

	private static final COSName XFA = COSName.getPDFName("XFA");

	/** What a page may have from the nodes of the page tree above it. */
	private static final List<COSName> INHERITED =
		List.of(COSName.RESOURCES, COSName.MEDIA_BOX, COSName.CROP_BOX, COSName.ROTATE);

	/** What a part that is split off has in common with the whole: its layers, its form and its language. */
	private static final Set<COSName> SHARED = Set.of(COSName.TYPE, COSName.PAGES, COSName.VERSION,
		COSName.OCPROPERTIES, COSName.ACRO_FORM, COSName.LANG);

	/**
	 * A page of a changed file.
	 *
	 * @param index
	 *        Where the page is in the original file, counted from 0.
	 * @param rotation
	 *        By how many degrees it is turned clockwise, in addition to the rotation it has.
	 */
	record Page(int index, int rotation) {
		// Pure data.
	}

	private final BinaryData _file;

	private final String _type;

	private final byte[] _content;

	PageFile(BinaryData file) throws IOException {
		_file = file;
		_type = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
		try (InputStream in = file.getStream()) {
			_content = in.readAllBytes();
		}
	}

	/** Fails with the reason, if the pages cannot be changed. */
	void check() throws IOException {
		if (isPdf()) {
			open().close();
		} else {
			PictureFile.check(_content, _type);
		}
	}

	/** The file as a PDF. */
	byte[] pdf() throws IOException {
		if (isPdf()) {
			return _content;
		}
		try (PDDocument document = open()) {
			return save(document);
		}
	}

	/** The PDF file with the given pictures as further pages. */
	BinaryData append(Collection<BinaryData> pictures) throws IOException {
		try (PDDocument document = open()) {
			connect(document);
			for (BinaryData picture : pictures) {
				try (InputStream in = picture.getStream()) {
					PictureFile.append(document, in.readAllBytes(), picture.getContentType());
				}
			}
			// The labels of the pages do not name the new ones.
			return result(save(document), 0);
		}
	}

	/**
	 * The PDF files with the given pages of this one.
	 *
	 * <p>
	 * What belongs to the file as a whole goes to the first one, e.g. embedded files.
	 * </p>
	 *
	 * @param parts
	 *        The pages of each file.
	 */
	List<BinaryData> arrange(List<List<Page>> parts) throws IOException {
		byte[] pdf = pdf();
		List<BinaryData> result = new ArrayList<>(parts.size());
		long size = 0;
		for (List<Page> part : parts) {
			byte[] content;
			try (PDDocument document = load(pdf)) {
				arrange(document, part, result.isEmpty());
				content = save(document);
			}
			if (!result.isEmpty()) {
				size += content.length;
				if (size > MAX_PARTS_MB * 1024 * 1024) {
					throw new TopLogicException(I18NConstants.ERROR_PARTS_TOO_LARGE__MAX.fill(MAX_PARTS_MB));
				}
			}
			result.add(result(content, result.size()));
		}
		return result;
	}

	private boolean isPdf() {
		return PdfDocuments.isPdf(_type, _content);
	}

	private PDDocument open() throws IOException {
		if (isPdf()) {
			return load(_content);
		}
		PDDocument result = new PDDocument();
		try {
			PictureFile.append(result, _content, _type);
			return result;
		} catch (RuntimeException ex) {
			result.close();
			throw ex;
		}
	}

	/** Opens a PDF whose pages can be changed. */
	static PDDocument load(byte[] pdf) throws IOException {
		PDDocument result;
		try {
			result = PdfDocuments.load(pdf);
		} catch (PdfException ex) {
			throw new TopLogicException(ex.reason() == PdfException.Reason.NEEDS_PASSWORD
				? I18NConstants.ERROR_PROTECTED : I18NConstants.ERROR_DAMAGED, ex);
		} catch (RuntimeException ex) {
			throw new TopLogicException(I18NConstants.ERROR_DAMAGED, ex);
		}
		try {
			if (result.isEncrypted()) {
				// Can be read without a password, but not changed.
				throw new TopLogicException(I18NConstants.ERROR_PROTECTED);
			}
			if (!result.getSignatureDictionaries().isEmpty()
				|| result.getDocumentCatalog().getCOSObject().containsKey(PERMS)) {
				throw new TopLogicException(I18NConstants.ERROR_SIGNED);
			}
			// A page the parser leaves out would be lost unnoticed.
			int pages = pages(result).size();
			if (pages == 0 || pages != result.getNumberOfPages()) {
				throw new TopLogicException(I18NConstants.ERROR_DAMAGED);
			}
			return result;
		} catch (TopLogicException ex) {
			result.close();
			throw ex;
		} catch (RuntimeException ex) {
			result.close();
			throw new TopLogicException(I18NConstants.ERROR_DAMAGED, ex);
		}
	}

	/** The number of pages of a PDF whose pages can be changed. */
	static int count(byte[] pdf) throws IOException {
		try (PDDocument document = load(pdf)) {
			return document.getNumberOfPages();
		}
	}

	/** The pages in their order. */
	static List<PDPage> pages(PDDocument document) {
		List<PDPage> result = new ArrayList<>();
		document.getPages().forEach(result::add);
		return result;
	}

	/** The parser repairs a missing page tree for itself only. */
	private static void connect(PDDocument document) {
		document.getDocumentCatalog().getCOSObject().setItem(COSName.PAGES, document.getPages().getCOSObject());
	}

	private static void arrange(PDDocument document, List<Page> pages, boolean first) {
		List<COSDictionary> before = pages(document).stream().map(PDPage::getCOSObject).toList();
		COSDictionary root = document.getPages().getCOSObject();
		Set<COSDictionary> kept = Collections.newSetFromMap(new IdentityHashMap<>());
		COSArray kids = new COSArray();
		boolean moved = pages.size() != before.size();
		for (int n = 0; n < pages.size(); n++) {
			Page page = pages.get(n);
			moved |= page.index() != n;
			COSDictionary original = before.get(page.index());
			for (COSName name : INHERITED) {
				COSBase value = PDPageTree.getInheritableAttribute(original, name);
				if (value != null) {
					original.setItem(name, value);
				}
			}
			// The same page may be in a PDF several times, and be turned in one place only.
			COSDictionary result = kept.add(original) ? original : new COSDictionary(original);
			kids.add(result);
		}
		// Not before all are taken: a copy has the rotation of the original.
		for (int n = 0; n < pages.size(); n++) {
			COSDictionary page = (COSDictionary) kids.getObject(n);
			page.setItem(COSName.PARENT, root);
			int rotation = pages.get(n).rotation();
			if (rotation != 0) {
				PDPage turned = new PDPage(page);
				turned.setRotation((turned.getRotation() + rotation) % 360);
			}
		}

		List<COSDictionary> removed = before.stream().filter(page -> !kept.contains(page)).toList();
		root.setItem(COSName.KIDS, kids);
		root.setInt(COSName.COUNT, kids.size());
		INHERITED.forEach(root::removeItem);
		root.removeItem(COSName.PARENT);
		connect(document);

		COSDictionary catalog = document.getDocumentCatalog().getCOSObject();
		if (moved) {
			catalog.removeItem(COSName.PAGE_LABELS);
		}
		if (!removed.isEmpty()) {
			clear(catalog, removed);
		}
		if (!first) {
			for (COSName name : List.copyOf(catalog.keySet())) {
				if (!SHARED.contains(name)) {
					catalog.removeItem(name);
				}
			}
			document.setDocumentInformation(new PDDocumentInformation());
		}
	}

	/**
	 * Clears the pages that were removed: bookmarks and links may still refer to them, which would keep
	 * their content in the file.
	 */
	private static void clear(COSDictionary catalog, List<COSDictionary> removed) {
		Set<COSBase> widgets = Collections.newSetFromMap(new IdentityHashMap<>());
		for (COSDictionary page : removed) {
			COSArray annotations = page.getCOSArray(COSName.ANNOTS);
			if (annotations != null) {
				for (int n = 0; n < annotations.size(); n++) {
					widgets.add(annotations.getObject(n));
				}
			}
			for (COSName name : List.copyOf(page.keySet())) {
				if (!COSName.TYPE.equals(name)) {
					page.removeItem(name);
				}
			}
		}
		// The structure repeats texts of the pages for a screen reader, the form what is filled in.
		catalog.removeItem(COSName.STRUCT_TREE_ROOT);
		catalog.removeItem(COSName.MARK_INFO);
		COSDictionary form = catalog.getCOSDictionary(COSName.ACRO_FORM);
		if (form != null) {
			form.removeItem(XFA);
			form.removeItem(COSName.CO);
			removeFields(form.getCOSArray(COSName.FIELDS), widgets, Collections.newSetFromMap(new IdentityHashMap<>()));
		}
	}

	/** Removes the fields that are shown on the removed pages only. */
	private static void removeFields(COSArray fields, Set<COSBase> widgets, Set<COSBase> seen) {
		if (fields == null || !seen.add(fields)) {
			return;
		}
		for (int n = fields.size() - 1; n >= 0; n--) {
			COSBase field = fields.getObject(n);
			boolean gone = widgets.contains(field);
			if (!gone && field instanceof COSDictionary dictionary) {
				COSArray kids = dictionary.getCOSArray(COSName.KIDS);
				if (kids != null && kids.size() > 0) {
					removeFields(kids, widgets, seen);
					gone = kids.size() == 0;
				}
			}
			if (gone) {
				fields.remove(n);
			}
		}
	}

	private static byte[] save(PDDocument document) throws IOException {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		try {
			document.save(result);
		} catch (IOException | RuntimeException ex) {
			throw new TopLogicException(I18NConstants.ERROR_DAMAGED, ex);
		}
		return result.toByteArray();
	}

	/** The file of the given number, counted from 0. The first one keeps the name of this file. */
	private BinaryData result(byte[] content, int number) {
		String name = _file.getName() == null ? "" : _file.getName();
		int dot = name.lastIndexOf('.');
		boolean extension = dot > 0 && name.substring(dot).matches("\\.[A-Za-z0-9]{1,8}");
		String base = extension ? name.substring(0, dot) : name;
		String end = isPdf() ? (extension ? name.substring(dot) : "") : ".pdf";
		String counted = number == 0 ? "" : " (" + (number + 1) + ")";
		return BinaryDataFactory.createBinaryData(content, PdfDocuments.MEDIA_TYPE, base + counted + end);
	}

}
