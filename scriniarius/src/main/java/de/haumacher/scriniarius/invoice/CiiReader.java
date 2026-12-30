/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.invoice;

import java.time.LocalDate;
import java.util.List;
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
 * Reads an invoice in the format CII of UN/CEFACT, and the similar one of ZUGFeRD 1.
 */
final class CiiReader {

	/** The code by UNTDID 1001 of a file that belongs to the invoice; the others are only numbers. */
	private static final String SUPPORTING_DOCUMENT = "916";

	private CiiReader() {
		// No instances.
	}

	static Invoice read(XmlElement root) {
		XmlElement document = root.at("ExchangedDocument|HeaderExchangedDocument");
		XmlElement transaction = root.at("SupplyChainTradeTransaction|SpecifiedSupplyChainTradeTransaction");
		XmlElement agreement = transaction.at("ApplicableHeaderTradeAgreement|ApplicableSupplyChainTradeAgreement");
		XmlElement delivery = transaction.at("ApplicableHeaderTradeDelivery|ApplicableSupplyChainTradeDelivery");
		XmlElement settlement = transaction.at("ApplicableHeaderTradeSettlement|ApplicableSupplyChainTradeSettlement");
		String type = document.text("TypeCode");
		String currency = settlement.text("InvoiceCurrencyCode");
		return new Invoice(
			Invoice.isCreditNote(type),
			Invoice.isSelfBilled(type),
			type,
			document.text("ID"),
			date(document.at("IssueDateTime")),
			currency,
			agreement.text("BuyerReference"),
			references(agreement, delivery, settlement),
			party(agreement.at("SellerTradeParty")),
			party(agreement.at("BuyerTradeParty")),
			party(settlement.at("PayeeTradeParty")),
			date(delivery.at("ActualDeliverySupplyChainEvent/OccurrenceDateTime")),
			period(settlement.at("BillingSpecifiedPeriod")),
			transaction.all("IncludedSupplyChainTradeLineItem").stream().map(CiiReader::line).toList(),
			settlement.all("SpecifiedTradeAllowanceCharge").stream().map(CiiReader::allowance).toList(),
			settlement.all("ApplicableTradeTax").stream().map(CiiReader::tax).toList(),
			totals(settlement.at("SpecifiedTradeSettlementHeaderMonetarySummation|SpecifiedTradeSettlementMonetarySummation"), currency),
			payment(settlement),
			document.texts("IncludedNote/Content"),
			agreement.all("AdditionalReferencedDocument").stream()
				.filter(attached -> SUPPORTING_DOCUMENT.equals(attached.text("TypeCode"))).map(CiiReader::attachment).toList());
	}

	private static List<Reference> references(XmlElement agreement, XmlElement delivery, XmlElement settlement) {
		return Stream.of(
			references(ReferenceKind.ORDER, agreement.all("BuyerOrderReferencedDocument")),
			references(ReferenceKind.SALES_ORDER, agreement.all("SellerOrderReferencedDocument")),
			references(ReferenceKind.CONTRACT, agreement.all("ContractReferencedDocument")),
			references(ReferenceKind.PROJECT, agreement.all("SpecifiedProcuringProject")),
			references(ReferenceKind.DELIVERY_NOTE, delivery.all("DespatchAdviceReferencedDocument")),
			references(ReferenceKind.INVOICE, settlement.all("InvoiceReferencedDocument")))
			.flatMap(List::stream).toList();
	}

	private static List<Reference> references(ReferenceKind kind, List<XmlElement> documents) {
		return documents.stream()
			.filter(document -> document.text("IssuerAssignedID|ID") != null)
			.map(document -> new Reference(kind, document.text("IssuerAssignedID|ID"),
				date(document.at("FormattedIssueDateTime|IssueDateTime"))))
			.toList();
	}

	private static Party party(XmlElement party) {
		if (!party.exists()) {
			return null;
		}
		XmlElement address = party.at("PostalTradeAddress");
		XmlElement contact = party.at("DefinedTradeContact");
		return new Party(
			party.text("Name"),
			party.text("SpecifiedLegalOrganization/TradingBusinessName"),
			party.text("ID"),
			address.exists() ? new Address(address.texts("LineOne|LineTwo|LineThree"), address.text("PostcodeCode"),
				address.text("CityName"), address.text("CountrySubDivisionName"), address.text("CountryID")) : null,
			party.text("Description"),
			party.text("SpecifiedLegalOrganization/ID"),
			registration(party, "VA"),
			registration(party, "FC"),
			contact.text("PersonName|DepartmentName"),
			contact.text("TelephoneUniversalCommunication/CompleteNumber"),
			contact.text("EmailURIUniversalCommunication/URIID"));
	}

	private static String registration(XmlElement party, String scheme) {
		return party.all("SpecifiedTaxRegistration/ID").stream()
			.filter(id -> scheme.equals(id.attribute("schemeID"))).map(XmlElement::text).findFirst().orElse(null);
	}

	private static Line line(XmlElement line) {
		XmlElement product = line.at("SpecifiedTradeProduct");
		XmlElement price = line.at("SpecifiedLineTradeAgreement|SpecifiedSupplyChainTradeAgreement").at("NetPriceProductTradePrice");
		XmlElement quantity = line.at("SpecifiedLineTradeDelivery|SpecifiedSupplyChainTradeDelivery").at("BilledQuantity");
		XmlElement settlement = line.at("SpecifiedLineTradeSettlement|SpecifiedSupplyChainTradeSettlement");
		List<String> notes = line.texts("AssociatedDocumentLineDocument/IncludedNote/Content");
		return new Line(
			line.text("AssociatedDocumentLineDocument/LineID"),
			product.text("Name"),
			product.text("Description"),
			notes.isEmpty() ? null : String.join("\n", notes),
			product.text("SellerAssignedID"),
			period(settlement.at("BillingSpecifiedPeriod")),
			Values.decimal(quantity.text()),
			quantity.attribute("unitCode"),
			Values.decimal(price.text("ChargeAmount")),
			Values.decimal(price.text("BasisQuantity")),
			Values.decimal(settlement.text("ApplicableTradeTax/RateApplicablePercent|ApplicablePercent")),
			Values.decimal(settlement.at("SpecifiedTradeSettlementLineMonetarySummation|SpecifiedTradeSettlementMonetarySummation")
				.text("LineTotalAmount")));
	}

	private static Allowance allowance(XmlElement allowance) {
		return new Allowance(
			"true".equals(allowance.text("ChargeIndicator/Indicator")),
			allowance.text("Reason"),
			Values.decimal(allowance.text("ActualAmount")),
			Values.decimal(allowance.text("CategoryTradeTax/RateApplicablePercent|ApplicablePercent")));
	}

	private static Tax tax(XmlElement tax) {
		return new Tax(
			tax.text("CategoryCode"),
			Values.decimal(tax.text("RateApplicablePercent|ApplicablePercent")),
			Values.decimal(tax.text("BasisAmount")),
			Values.decimal(tax.text("CalculatedAmount")),
			tax.text("ExemptionReason"));
	}

	private static Totals totals(XmlElement totals, String currency) {
		return new Totals(
			Values.decimal(totals.text("LineTotalAmount")),
			Values.decimal(totals.text("AllowanceTotalAmount")),
			Values.decimal(totals.text("ChargeTotalAmount")),
			Values.decimal(totals.text("TaxBasisTotalAmount")),
			Values.decimal(inCurrency(totals.all("TaxTotalAmount"), currency)),
			Values.decimal(inCurrency(totals.all("GrandTotalAmount"), currency)),
			Values.decimal(totals.text("TotalPrepaidAmount")),
			Values.decimal(totals.text("RoundingAmount")),
			Values.decimal(totals.text("DuePayableAmount")));
	}

	/** The tax can be stated in the currency of the tax office as well. */
	static String inCurrency(List<XmlElement> amounts, String currency) {
		return amounts.stream()
			.filter(amount -> amount.attribute("currencyID") == null || amount.attribute("currencyID").equals(currency))
			.map(XmlElement::text).findFirst().orElse(null);
	}

	private static Payment payment(XmlElement settlement) {
		List<XmlElement> all = settlement.all("SpecifiedTradePaymentTerms");
		// Terms with a discount may state the end of that.
		List<XmlElement> full = all.stream().filter(terms -> !terms.at("ApplicableTradePaymentDiscountTerms").exists()).toList();
		List<LocalDate> dates = full.stream().map(terms -> date(terms.at("DueDateDateTime"))).toList();
		List<String> texts = settlement.texts("SpecifiedTradePaymentTerms/Description");
		return new Payment(
			Values.dueDate(dates, texts),
			texts,
			settlement.text("PaymentReference"),
			settlement.text("CreditorReferenceID"),
			settlement.all("SpecifiedTradeSettlementPaymentMeans").stream()
				.map(means -> means(means, settlement.text("SpecifiedTradePaymentTerms/DirectDebitMandateID"))).toList());
	}

	private static Means means(XmlElement means, String mandate) {
		String debited = means.text("PayerPartyDebtorFinancialAccount/IBANID");
		return new Means(
			means.text("TypeCode"),
			means.text("Information"),
			means.text("PayeePartyCreditorFinancialAccount/IBANID|ProprietaryID"),
			means.text("PayeePartyCreditorFinancialAccount/AccountName"),
			means.text("PayeeSpecifiedCreditorFinancialInstitution/BICID"),
			means.text("ApplicableTradeSettlementFinancialCard/ID"),
			debited == null ? null : mandate,
			debited);
	}

	private static Attachment attachment(XmlElement document) {
		String name = document.all("AttachmentBinaryObject").stream().map(file -> file.attribute("filename"))
			.filter(file -> file != null).findFirst().orElse(document.text("IssuerAssignedID"));
		return new Attachment(name, document.text("Name"), document.text("URIID"));
	}

	private static Period period(XmlElement period) {
		return Values.period(date(period.at("StartDateTime")), date(period.at("EndDateTime")));
	}

	private static LocalDate date(XmlElement element) {
		XmlElement date = element.at("DateTimeString");
		return Values.codedDate(date.text(), date.attribute("format"));
	}

}
