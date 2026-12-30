/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.invoice;

import java.time.LocalDate;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import de.haumacher.scriniarius.invoice.Invoice.Address;
import de.haumacher.scriniarius.invoice.Invoice.Allowance;
import de.haumacher.scriniarius.invoice.Invoice.Attachment;
import de.haumacher.scriniarius.invoice.Invoice.Line;
import de.haumacher.scriniarius.invoice.Invoice.Means;
import de.haumacher.scriniarius.invoice.Invoice.Party;
import de.haumacher.scriniarius.invoice.Invoice.Payment;
import de.haumacher.scriniarius.invoice.Invoice.Period;
import de.haumacher.scriniarius.invoice.Invoice.Reference;
import de.haumacher.scriniarius.invoice.Invoice.ReferenceKind;
import de.haumacher.scriniarius.invoice.Invoice.Tax;
import de.haumacher.scriniarius.invoice.Invoice.Totals;
import de.haumacher.scriniarius.xml.XmlElement;

/**
 * Reads an invoice or a credit note in the format UBL.
 */
final class UblReader {

	/** The code for the subject of a note (BT-21), which UBL has no element for and which EN 16931 puts before its text. */
	private static final Pattern SUBJECT = Pattern.compile("^#[A-Z]{3}#\\s*");

	/** The code of a document that is only a number: what the invoice is about (BT-18). */
	private static final String INVOICED_OBJECT = "130";

	/** The scheme of the number of the creditor for direct debits, which stands among those of the seller. */
	private static final String SEPA = "SEPA";

	private UblReader() {
		// No instances.
	}

	static Invoice read(XmlElement root) {
		String type = root.text("InvoiceTypeCode|CreditNoteTypeCode");
		String currency = root.text("DocumentCurrencyCode");
		XmlElement seller = root.at("AccountingSupplierParty/Party");
		XmlElement payee = root.at("PayeeParty");
		return new Invoice(
			root.at("CreditNoteLine").exists() || root.at("CreditNoteTypeCode").exists() || Invoice.isCreditNote(type),
			Invoice.isSelfBilled(type),
			type,
			root.text("ID"),
			Values.xmlDate(root.text("IssueDate")),
			currency,
			root.text("BuyerReference"),
			references(root),
			party(seller),
			party(root.at("AccountingCustomerParty/Party")),
			party(payee),
			Values.xmlDate(root.text("Delivery/ActualDeliveryDate")),
			period(root.at("InvoicePeriod")),
			root.all("InvoiceLine|CreditNoteLine").stream().map(UblReader::line).toList(),
			root.all("AllowanceCharge").stream().map(UblReader::allowance).toList(),
			taxTotal(root, currency).all("TaxSubtotal").stream().map(UblReader::tax).toList(),
			totals(root, currency),
			payment(root, seller, payee),
			root.texts("Note").stream().map(note -> SUBJECT.matcher(note).replaceFirst("")).toList(),
			root.all("AdditionalDocumentReference").stream()
				.filter(attached -> !INVOICED_OBJECT.equals(attached.text("DocumentTypeCode"))).map(UblReader::attachment).toList());
	}

	private static List<Reference> references(XmlElement root) {
		return Stream.of(
			references(ReferenceKind.ORDER, root.all("OrderReference"), "ID"),
			references(ReferenceKind.SALES_ORDER, root.all("OrderReference"), "SalesOrderID"),
			references(ReferenceKind.CONTRACT, root.all("ContractDocumentReference"), "ID"),
			references(ReferenceKind.PROJECT, root.all("ProjectReference"), "ID"),
			references(ReferenceKind.DELIVERY_NOTE, root.all("DespatchDocumentReference"), "ID"),
			references(ReferenceKind.INVOICE, root.all("BillingReference/InvoiceDocumentReference"), "ID"))
			.flatMap(List::stream).toList();
	}

	private static List<Reference> references(ReferenceKind kind, List<XmlElement> documents, String number) {
		return documents.stream()
			.filter(document -> document.text(number) != null)
			.map(document -> new Reference(kind, document.text(number), Values.xmlDate(document.text("IssueDate"))))
			.toList();
	}

	private static Party party(XmlElement party) {
		if (!party.exists()) {
			return null;
		}
		XmlElement address = party.at("PostalAddress");
		XmlElement legal = party.at("PartyLegalEntity");
		XmlElement contact = party.at("Contact");
		String name = legal.text("RegistrationName");
		String tradingName = party.text("PartyName/Name");
		return new Party(
			name == null ? tradingName : name,
			name == null ? null : tradingName,
			party.all("PartyIdentification/ID").stream().filter(id -> id.attribute("schemeID") == null)
				.map(XmlElement::text).filter(id -> id != null).findFirst().orElse(null),
			address.exists() ? new Address(
				Stream.of("StreetName", "AdditionalStreetName", "AddressLine/Line").flatMap(line -> address.texts(line).stream()).toList(),
				address.text("PostalZone"), address.text("CityName"), address.text("CountrySubentity"),
				address.text("Country/IdentificationCode")) : null,
			legal.text("CompanyLegalForm"),
			legal.text("CompanyID"),
			taxNumber(party, true),
			taxNumber(party, false),
			contact.text("Name"),
			contact.text("Telephone"),
			contact.text("ElectronicMail"));
	}

	private static String taxNumber(XmlElement party, boolean vat) {
		return party.all("PartyTaxScheme").stream()
			.filter(scheme -> "VAT".equals(scheme.text("TaxScheme/ID")) == vat)
			.map(scheme -> scheme.text("CompanyID")).filter(number -> number != null).findFirst().orElse(null);
	}

	private static Line line(XmlElement line) {
		XmlElement item = line.at("Item");
		XmlElement quantity = line.at("InvoicedQuantity|CreditedQuantity");
		List<String> notes = line.texts("Note");
		return new Line(
			line.text("ID"),
			item.text("Name"),
			item.text("Description"),
			notes.isEmpty() ? null : String.join("\n", notes),
			item.text("SellersItemIdentification/ID"),
			period(line.at("InvoicePeriod")),
			Values.decimal(quantity.text()),
			quantity.attribute("unitCode"),
			Values.decimal(line.text("Price/PriceAmount")),
			Values.decimal(line.text("Price/BaseQuantity")),
			Values.decimal(item.text("ClassifiedTaxCategory/Percent")),
			Values.decimal(line.text("LineExtensionAmount")));
	}

	private static Allowance allowance(XmlElement allowance) {
		return new Allowance(
			"true".equals(allowance.text("ChargeIndicator")),
			allowance.text("AllowanceChargeReason"),
			Values.decimal(allowance.text("Amount")),
			Values.decimal(allowance.text("TaxCategory/Percent")));
	}

	/** The tax can be stated in the currency of the tax office as well. */
	private static XmlElement taxTotal(XmlElement root, String currency) {
		List<XmlElement> all = root.all("TaxTotal");
		return all.stream().filter(total -> CiiReader.inCurrency(total.all("TaxAmount"), currency) != null).findFirst()
			.orElse(root.at("TaxTotal"));
	}

	private static Tax tax(XmlElement tax) {
		return new Tax(
			tax.text("TaxCategory/ID"),
			Values.decimal(tax.text("TaxCategory/Percent")),
			Values.decimal(tax.text("TaxableAmount")),
			Values.decimal(tax.text("TaxAmount")),
			tax.text("TaxCategory/TaxExemptionReason"));
	}

	private static Totals totals(XmlElement root, String currency) {
		XmlElement totals = root.at("LegalMonetaryTotal");
		return new Totals(
			Values.decimal(totals.text("LineExtensionAmount")),
			Values.decimal(totals.text("AllowanceTotalAmount")),
			Values.decimal(totals.text("ChargeTotalAmount")),
			Values.decimal(totals.text("TaxExclusiveAmount")),
			Values.decimal(CiiReader.inCurrency(root.all("TaxTotal/TaxAmount"), currency)),
			Values.decimal(totals.text("TaxInclusiveAmount")),
			Values.decimal(totals.text("PrepaidAmount")),
			Values.decimal(totals.text("PayableRoundingAmount")),
			Values.decimal(totals.text("PayableAmount")));
	}

	private static Payment payment(XmlElement root, XmlElement seller, XmlElement payee) {
		// An invoice states it at its beginning, a credit note with the way to pay.
		List<LocalDate> dates = Stream.of("DueDate", "PaymentMeans/PaymentDueDate", "PaymentTerms/PaymentDueDate")
			.flatMap(path -> root.texts(path).stream()).map(Values::xmlDate).toList();
		List<String> terms = root.texts("PaymentTerms/Note");
		return new Payment(
			Values.dueDate(dates, terms),
			terms,
			root.text("PaymentMeans/PaymentID"),
			Stream.of(seller, payee).flatMap(party -> party.all("PartyIdentification/ID").stream())
				.filter(id -> SEPA.equals(id.attribute("schemeID"))).map(XmlElement::text).filter(id -> id != null)
				.findFirst().orElse(null),
			root.all("PaymentMeans").stream().map(UblReader::means).toList());
	}

	private static Means means(XmlElement means) {
		return new Means(
			means.text("PaymentMeansCode"),
			means.at("PaymentMeansCode").attribute("name"),
			means.text("PayeeFinancialAccount/ID"),
			means.text("PayeeFinancialAccount/Name"),
			means.text("PayeeFinancialAccount/FinancialInstitutionBranch/ID"),
			means.text("CardAccount/PrimaryAccountNumberID"),
			means.text("PaymentMandate/ID"),
			means.text("PaymentMandate/PayerFinancialAccount/ID"));
	}

	private static Attachment attachment(XmlElement document) {
		String name = document.at("Attachment/EmbeddedDocumentBinaryObject").attribute("filename");
		return new Attachment(name == null ? document.text("ID") : name, document.text("DocumentDescription"),
			document.text("Attachment/ExternalReference/URI"));
	}

	private static Period period(XmlElement period) {
		return Values.period(Values.xmlDate(period.text("StartDate")), Values.xmlDate(period.text("EndDate")));
	}

}
