/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.pages;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSNumber;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;

import com.top_logic.ai.core.pdf.PdfDocuments;
import com.top_logic.ai.core.pdf.PdfException;
import com.top_logic.basic.io.binary.BinaryData;

/**
 * Tells whether two PDF files show the same pages, whichever way these are turned and however the files are written.
 */
public final class PageContents {

	/** What says nothing about what a note or a field on a page shows, or leads away from it. */
	private static final Set<String> OF_ANNOTATION = Set.of("Parent", "P", "M", "NM", "StructParent", "Dest", "A", "AA", "Popup");

	/** What says nothing about what a stream shows. */
	private static final Set<String> OF_STREAM = Set.of("Length", "DL", "Metadata", "LastModified", "PieceInfo", "StructParent", "StructParents");

	/** How a stream is written. */
	private static final Set<String> CODING = Set.of("Filter", "DecodeParms");

	private final MessageDigest _digest = sha256();

	/** What was added already: some objects contain themselves. */
	private final Set<COSBase> _added = Collections.newSetFromMap(new IdentityHashMap<>());

	private PageContents() {
		// See isSame().
	}

	/** Whether both are PDF files with the same pages in the same order. A page with another picture is another one, also if it shows the same. */
	public static boolean isSame(BinaryData first, BinaryData second) throws IOException {
		List<String> pages = pages(first);
		return !pages.isEmpty() && pages.equals(pages(second));
	}

	/** A hash for each page, none if the file is no PDF that can be opened. */
	private static List<String> pages(BinaryData file) throws IOException {
		byte[] content;
		try (InputStream in = file.getStream()) {
			content = in.readAllBytes();
		}
		if (!PdfDocuments.isPdf(file.getContentType(), content)) {
			return List.of();
		}
		try (PDDocument document = PdfDocuments.load(content)) {
			List<String> result = new ArrayList<>();
			for (PDPage page : document.getPages()) {
				result.add(new PageContents().hash(page));
			}
			return result;
		} catch (RuntimeException | IOException | PdfException ex) {
			// Nobody can say what it shows.
			return List.of();
		}
	}

	private String hash(PDPage page) throws IOException {
		try (InputStream in = page.getContents()) {
			if (in != null) {
				_digest.update(in.readAllBytes());
			}
		}
		// Some of it may be written at a node above the page.
		add(page.getMediaBox().getCOSArray());
		add(page.getCropBox().getCOSArray());
		add(page.getResources() == null ? null : page.getResources().getCOSObject());
		add(page.getCOSObject().getDictionaryObject(COSName.ANNOTS));
		return HexFormat.of().formatHex(_digest.digest());
	}

	private void add(COSBase object) throws IOException {
		switch (object) {
			case null -> text("null");
			case COSObject reference -> add(reference.getObject());
			case COSNumber number -> text("number " + number.floatValue());
			case COSName name -> text("name " + name.getName());
			case COSString string -> text("string " + string.toHexString());
			case COSArray array -> {
				if (isNew(array)) {
					text("array " + array.size());
					for (int n = 0; n < array.size(); n++) {
						add(array.getObject(n));
					}
				}
			}
			case COSDictionary dictionary -> {
				if (isNew(dictionary)) {
					entries(dictionary);
				}
			}
			// True or false.
			default -> text(object.toString());
		}
	}

	private void entries(COSDictionary dictionary) throws IOException {
		boolean isStream = dictionary instanceof COSStream;
		boolean isPicture = isStream && COSName.IMAGE.equals(dictionary.getCOSName(COSName.SUBTYPE));
		boolean isAnnotation = dictionary.containsKey(COSName.RECT);
		// In other dictionaries, the keys may be names somebody has chosen.
		List<String> keys = dictionary.keySet().stream().map(COSName::getName)
			.filter(key -> !(isAnnotation && OF_ANNOTATION.contains(key) || isStream && OF_STREAM.contains(key) || isStream && !isPicture && CODING.contains(key))).sorted().toList();
		text("dictionary " + keys);
		for (String key : keys) {
			add(dictionary.getDictionaryObject(COSName.getPDFName(key)));
		}
		if (dictionary instanceof COSStream stream) {
			// To decode a picture takes long, and who writes the file anew leaves it as it is.
			try (InputStream in = isPicture ? stream.createRawInputStream() : stream.createInputStream()) {
				_digest.update(in.readAllBytes());
			}
		}
	}

	private boolean isNew(COSBase object) {
		boolean result = _added.add(object);
		if (!result) {
			text("again");
		}
		return result;
	}

	private void text(String text) {
		_digest.update((text + "\n").getBytes(StandardCharsets.UTF_8));
	}

	private static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException ex) {
			throw new UncheckedIOException(new IOException(ex));
		}
	}

}
