/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.invoice;

import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;

/**
 * TL-Script functions for electronic invoices.
 */
@ScriptPrefix("invoice")
public class InvoiceFunctions extends TLScriptFunctions {

	private static final String EXTENSION = ".xml";

	/**
	 * Whether a file is an electronic invoice as an XML file: an XRechnung or another invoice or credit
	 * note of EN 16931, in the format UBL or CII.
	 *
	 * <p>
	 * The root element of the XML decides, whatever the name of the file and its content type say. The file
	 * may be damaged behind it. A PDF file is none, whether or not it contains the data of an invoice.
	 * </p>
	 *
	 * @param file
	 *        The file.
	 */
	@Label("Whether a file is an electronic invoice in XML")
	@SideEffectFree
	public static boolean isXml(@Mandatory BinaryData file) throws IOException {
		return Invoices.isInvoiceFile(file);
	}

	/**
	 * An electronic invoice in XML as it is kept: with its content unchanged, the content type
	 * <code>application/xml</code> and the extension <code>.xml</code>.
	 *
	 * @param file
	 *        A file <code>invoiceIsXml</code> accepts.
	 */
	@Label("Electronic invoice to be kept")
	@SideEffectFree
	public static BinaryData original(@Mandatory BinaryData file) throws IOException {
		String name = file.getName() == null || file.getName().isBlank() ? "invoice" : file.getName();
		String lower = name.toLowerCase(Locale.ROOT);
		if (!lower.endsWith(EXTENSION)) {
			name = (lower.endsWith(".pdf") ? name.substring(0, name.length() - 4) : name) + EXTENSION;
		}
		return BinaryDataFactory.createBinaryData(Invoices.content(file), Invoices.XML_TYPE, name);
	}

	/**
	 * All values of an electronic invoice, read from its data.
	 *
	 * <p>
	 * The answer is a dictionary with the properties of the Java type <code>Invoice</code>, e.g.
	 * <code>number</code>, <code>issueDate</code>, <code>seller</code> with <code>name</code>,
	 * <code>totals</code> with <code>due</code>, <code>payment</code> with <code>dueDate</code>,
	 * <code>lines</code> and <code>taxes</code>. A date is a text written YYYY-MM-DD. What the data does
	 * not state or what cannot be read is <code>null</code>.
	 * </p>
	 *
	 * @param file
	 *        A PDF file with the data of an invoice (ZUGFeRD, Factur-X), or an invoice in XML.
	 * @return Nothing if the file has no such data. If the data in a PDF file is damaged, the answer is
	 *         nothing as well; an XML file that is damaged fails with the reason.
	 */
	@Label("Values of an electronic invoice")
	@SideEffectFree
	public static Map<String, Object> read(@Mandatory BinaryData file) throws IOException {
		Invoice invoice = Invoices.read(file);
		return invoice == null ? null : dictionary(invoice);
	}

	/**
	 * A page to read, print and search with all values of an electronic invoice in XML, as HTML in the
	 * language of the user. It refers to nothing outside of it.
	 *
	 * @param file
	 *        A file <code>invoiceIsXml</code> accepts. If it is damaged, the function fails with the
	 *        reason.
	 */
	@Label("Readable page of an electronic invoice")
	@SideEffectFree
	public static String page(@Mandatory BinaryData file) throws IOException {
		Invoice invoice = Invoices.read(file);
		if (invoice == null) {
			throw new InvoiceException(I18NConstants.ERROR_DAMAGED);
		}
		return new InvoicePage(invoice).html();
	}

	/**
	 * The name of a country in the language of the user.
	 *
	 * @param code
	 *        By ISO 3166-1, two letters.
	 * @return Nothing if there is no such country.
	 */
	@Label("Name of a country")
	@SideEffectFree
	public static String country(String code) {
		return InvoicePage.country(code);
	}

	private static Map<String, Object> dictionary(Record values) {
		Map<String, Object> result = new LinkedHashMap<>();
		for (RecordComponent component : values.getClass().getRecordComponents()) {
			try {
				result.put(component.getName(), value(component.getAccessor().invoke(values)));
			} catch (ReflectiveOperationException ex) {
				throw new IllegalStateException(ex);
			}
		}
		return result;
	}

	private static Object value(Object value) {
		if (value instanceof Record nested) {
			return dictionary(nested);
		}
		if (value instanceof List<?> list) {
			return list.stream().map(InvoiceFunctions::value).toList();
		}
		if (value instanceof LocalDate || value instanceof Enum<?>) {
			return value.toString();
		}
		// The number type of TL-Script.
		return value instanceof BigDecimal number ? Double.valueOf(number.doubleValue()) : value;
	}

}
