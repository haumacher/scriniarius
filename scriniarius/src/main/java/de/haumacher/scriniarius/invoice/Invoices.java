/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.invoice;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

import com.top_logic.ai.core.pdf.PdfDocuments;
import com.top_logic.basic.io.binary.BinaryData;

import de.haumacher.scriniarius.xml.XmlElement;

/**
 * Tells which files are electronic invoices, and reads them.
 */
public final class Invoices {

	/** The content type of an invoice that is an XML file. */
	public static final String XML_TYPE = "application/xml";

	private Invoices() {
		// No instances.
	}

	/**
	 * Whether the file is an XML file with an invoice in one of the formats of EN 16931.
	 *
	 * <p>
	 * Only the root element decides, not the name or the content type anybody has stated. What follows it
	 * may be damaged. The temporary files of programs, whose names begin with a dot or "~", are none.
	 * </p>
	 */
	public static boolean isInvoiceFile(BinaryData file) throws IOException {
		String name = file.getName() == null ? "" : file.getName().strip();
		if (name.startsWith(".") || name.startsWith("~")) {
			return false;
		}
		try (InputStream in = file.getStream()) {
			// Most files need not be read as a whole.
			if (!XmlElement.beginsLikeXml(in.readNBytes(XmlElement.HEAD))) {
				return false;
			}
		}
		InvoiceFormat format = InvoiceFormat.of(content(file));
		return format != null && format.isOfItsOwn();
	}

	/**
	 * The values of the invoice in the given file.
	 *
	 * @param file
	 *        A PDF file, whose embedded files are searched, or an XML file.
	 * @return <code>null</code> if there is no invoice data. That of a PDF file is not there either if it is
	 *         damaged, since the file can be read without it.
	 * @throws InvoiceException
	 *         If the file is an XML file with an invoice that is damaged.
	 */
	public static Invoice read(BinaryData file) throws IOException, InvoiceException {
		byte[] content = content(file);
		InvoiceFormat format = InvoiceFormat.of(content);
		if (format != null && format.isOfItsOwn()) {
			return format.read(content);
		}
		String type = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
		return PdfDocuments.isPdf(type, content) ? PdfInvoiceData.read(content, file.getName()) : null;
	}

	static byte[] content(BinaryData file) throws IOException {
		try (InputStream in = file.getStream()) {
			return in.readAllBytes();
		}
	}

}
