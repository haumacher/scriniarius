/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.invoice;

import java.util.function.Function;

import javax.xml.namespace.QName;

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

	private final QName _root;

	private final boolean _ofItsOwn;

	private final Function<InvoiceXml, Invoice> _reader;

	InvoiceFormat(String namespace, String root, boolean ofItsOwn, Function<InvoiceXml, Invoice> reader) {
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
		return _reader.apply(InvoiceXml.parse(content));
	}

	/** The format of the given data, <code>null</code> if it is none of these. */
	static InvoiceFormat of(byte[] content) {
		QName root = InvoiceXml.root(content);
		for (InvoiceFormat format : values()) {
			if (format._root.equals(root)) {
				return format;
			}
		}
		return null;
	}

}
