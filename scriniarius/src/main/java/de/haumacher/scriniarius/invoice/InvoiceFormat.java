/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.invoice;

import java.util.Set;
import java.util.function.Function;

import javax.xml.namespace.QName;

import de.haumacher.scriniarius.xml.XmlElement;
import de.haumacher.scriniarius.xml.XmlException;

/**
 * The formats of the data of an invoice, told by the root element and its namespace.
 */
enum InvoiceFormat {

	/** Universal Business Language. */
	UBL_INVOICE("urn:oasis:names:specification:ubl:schema:xsd:Invoice-2", "Invoice", true, UblReader::read),

	/** Universal Business Language, a credit note. */
	UBL_CREDIT_NOTE("urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2", "CreditNote", true, UblReader::read),

	/** Cross Industry Invoice of UN/CEFACT, also in the PDF files of Factur-X and ZUGFeRD 2. */
	CII("urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100", "CrossIndustryInvoice", true, CiiReader::read),

	/** What there was before CII, only in the PDF files of ZUGFeRD 1. */
	ZUGFERD_1("urn:ferd:CrossIndustryDocument:invoice:1p0", "CrossIndustryDocument", false, CiiReader::read);

	/** The elements with the content of another file, which is not needed. */
	private static final Set<String> FILES = Set.of("EmbeddedDocumentBinaryObject", "AttachmentBinaryObject", "IncludedObject");

	private final QName _root;

	private final boolean _ofItsOwn;

	private final Function<XmlElement, Invoice> _reader;

	InvoiceFormat(String namespace, String root, boolean ofItsOwn, Function<XmlElement, Invoice> reader) {
		_root = new QName(namespace, root);
		_ofItsOwn = ofItsOwn;
		_reader = reader;
	}

	/** Whether an XML file in this format is an invoice without a PDF file around it. */
	boolean isOfItsOwn() {
		return _ofItsOwn;
	}

	/** The values of an invoice in this format. */
	Invoice read(byte[] content) throws InvoiceException {
		return _reader.apply(parse(content));
	}

	private static XmlElement parse(byte[] content) throws InvoiceException {
		try {
			return XmlElement.parse(content, FILES);
		} catch (XmlException ex) {
			throw new InvoiceException(switch (ex.getReason()) {
				case TOO_LARGE -> I18NConstants.ERROR_TOO_LARGE;
				case DAMAGED -> I18NConstants.ERROR_DAMAGED;
				case DOCUMENT_TYPE -> I18NConstants.ERROR_DOCUMENT_TYPE;
			}, ex);
		}
	}

	/** The format of the given data, <code>null</code> if it is none of these. */
	static InvoiceFormat of(byte[] content) {
		QName root = XmlElement.root(content);
		for (InvoiceFormat format : values()) {
			if (format._root.equals(root)) {
				return format;
			}
		}
		return null;
	}

}
