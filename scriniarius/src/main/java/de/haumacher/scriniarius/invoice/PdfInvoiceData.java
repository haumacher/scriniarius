/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.invoice;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipException;

import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;

import com.top_logic.ai.core.pdf.PdfDocuments;
import com.top_logic.ai.core.pdf.PdfException;
import com.top_logic.basic.Logger;

import de.haumacher.scriniarius.xml.XmlElement;

/**
 * Finds the data of the invoice among the files embedded in a PDF file.
 *
 * <p>
 * ZUGFeRD and Factur-X lay down how the file with the data is called. The PDF names its embedded files
 * in a tree, and those belonging to the document as a whole in the list of associated files; not every
 * program writes both.
 * </p>
 */
final class PdfInvoiceData {

	/** The names of the file with the data, in lower case, the current one first. */
	private static final List<String> NAMES = List.of("factur-x.xml", "xrechnung.xml", "zugferd-invoice.xml");

	/** The most embedded files and nodes of their tree that are looked at. */
	private static final int MAX_NODES = 10_000;

	private static final COSName AF = COSName.getPDFName("AF");

	private static final COSName DECODE_PARMS_SHORT = COSName.getPDFName("DP");

	private PdfInvoiceData() {
		// No instances.
	}

	/**
	 * The invoice whose data is in the PDF file, <code>null</code> if there is none that can be read.
	 *
	 * @param name
	 *        How the file is called in the log.
	 */
	static Invoice read(byte[] pdf, String name) {
		List<COSStream> found = new ArrayList<>();
		try (PDDocument document = PdfDocuments.load(pdf)) {
			COSDictionary catalog = document.getDocumentCatalog().getCOSObject();
			List<COSDictionary> files = files(catalog);
			for (String wanted : NAMES) {
				files.stream().filter(file -> isCalled(file, wanted)).map(PdfInvoiceData::content)
					.filter(content -> content != null && !found.contains(content)).forEach(found::add);
			}
			for (COSStream content : found) {
				try {
					byte[] data = unpack(content);
					InvoiceFormat format = InvoiceFormat.of(data);
					if (format == null) {
						throw new InvoiceException(I18NConstants.ERROR_DAMAGED);
					}
					return format.read(data);
				} catch (IOException | RuntimeException ex) {
					Logger.warn("The data of an electronic invoice in '" + printable(name) + "' cannot be read: "
						+ printable(String.valueOf(ex.getMessage())), PdfInvoiceData.class);
				}
			}
		} catch (PdfException ex) {
			// Whoever reads the file itself says so.
			Logger.info("Not searched for the data of an invoice: '" + printable(name) + "'", PdfInvoiceData.class);
		} catch (IOException | RuntimeException ex) {
			Logger.warn("The embedded files of '" + printable(name) + "' cannot be read.", ex, PdfInvoiceData.class);
		}
		return null;
	}

	private static String printable(String text) {
		return text == null ? "" : text.replaceAll("\\p{Cntrl}", " ");
	}

	/** The specifications of the embedded files. */
	private static List<COSDictionary> files(COSDictionary catalog) {
		List<COSDictionary> result = new ArrayList<>();
		addAll(catalog.getDictionaryObject(AF), result);

		COSDictionary names = catalog.getCOSDictionary(COSName.NAMES);
		COSDictionary tree = names == null ? null : names.getCOSDictionary(COSName.EMBEDDED_FILES);
		// A damaged tree can contain itself.
		Set<COSBase> seen = Collections.newSetFromMap(new IdentityHashMap<>());
		List<COSDictionary> nodes = new ArrayList<>();
		if (tree != null) {
			nodes.add(tree);
		}
		for (int n = 0; n < nodes.size() && n < MAX_NODES; n++) {
			COSDictionary node = nodes.get(n);
			if (seen.add(node)) {
				addAll(node.getDictionaryObject(COSName.NAMES), result);
				addAll(node.getDictionaryObject(COSName.KIDS), nodes);
			}
		}
		return result;
	}

	/** Adds the dictionaries in the given list, or the one that stands there without a list. */
	private static void addAll(COSBase value, List<COSDictionary> result) {
		if (value instanceof COSDictionary dictionary) {
			result.add(dictionary);
		} else if (value instanceof COSArray array) {
			for (int n = 0; n < array.size() && result.size() < MAX_NODES; n++) {
				if (array.getObject(n) instanceof COSDictionary dictionary) {
					result.add(dictionary);
				}
			}
		}
	}

	private static boolean isCalled(COSDictionary file, String name) {
		return List.of(COSName.UF, COSName.F).stream().map(file::getString).filter(Objects::nonNull)
			.anyMatch(stated -> stated.substring(stated.lastIndexOf('/') + 1).strip().toLowerCase(Locale.ROOT).equals(name));
	}

	private static COSStream content(COSDictionary file) {
		COSDictionary embedded = file.getCOSDictionary(COSName.EF);
		if (embedded == null) {
			return null;
		}
		COSStream result = embedded.getCOSStream(COSName.F);
		return result == null ? embedded.getCOSStream(COSName.UF) : result;
	}

	/**
	 * The content of an embedded file.
	 *
	 * <p>
	 * The PDF library would unpack it as a whole, however much that is.
	 * </p>
	 */
	private static byte[] unpack(COSStream stream) throws IOException {
		COSBase filter = stream.getFilters();
		if (filter instanceof COSArray filters && filters.size() < 2) {
			filter = filters.size() == 0 ? null : filters.getObject(0);
		}
		boolean packed = COSName.FLATE_DECODE.equals(filter) || COSName.FLATE_DECODE_ABBREVIATION.equals(filter);
		if (filter != null && !packed || hasPredictor(stream)) {
			throw new IOException("Unusual compression");
		}
		try (InputStream raw = stream.createRawInputStream()) {
			return packed ? inflate(raw) : checked(raw.readNBytes(XmlElement.MAX_SIZE + 1));
		}
	}

	private static byte[] inflate(InputStream raw) throws IOException {
		Inflater inflater = new Inflater();
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		try {
			InputStream in = new InflaterInputStream(raw, inflater);
			byte[] buffer = new byte[8192];
			for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
				result.write(buffer, 0, read);
				if (result.size() > XmlElement.MAX_SIZE) {
					break;
				}
			}
		} catch (EOFException | ZipException ex) {
			// Some programs leave out the checksum at the end. The XML tells whether anything is missing.
			Logger.debug("Incomplete compression", ex, PdfInvoiceData.class);
		} finally {
			inflater.end();
		}
		return checked(result.toByteArray());
	}

	private static byte[] checked(byte[] content) throws IOException {
		if (content.length > XmlElement.MAX_SIZE) {
			throw new IOException("Too large");
		}
		return content;
	}

	/** Whether the content was prepared for the compression in a way made for pictures. */
	private static boolean hasPredictor(COSStream stream) {
		COSBase parameters = stream.getDictionaryObject(COSName.DECODE_PARMS, DECODE_PARMS_SHORT);
		if (parameters instanceof COSArray array && array.size() == 1) {
			parameters = array.getObject(0);
		}
		return parameters instanceof COSDictionary dictionary && dictionary.getInt(COSName.PREDICTOR, 1) > 1;
	}

}
