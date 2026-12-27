/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.invoice;

import com.top_logic.basic.i18n.I18NConstantsBase;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey1;
import com.top_logic.basic.util.ResKey2;

/**
 * Messages about electronic invoices, and the words on their readable page.
 */
public class I18NConstants extends I18NConstantsBase {

	/**
	 * @en The electronic invoice is damaged and could not be read.
	 * @de Die elektronische Rechnung ist beschädigt und konnte nicht gelesen werden.
	 */
	public static ResKey ERROR_DAMAGED;

	/**
	 * @en The electronic invoice was not read, since it contains a document type definition (DTD). An electronic invoice may not have one.
	 * @de Die elektronische Rechnung wurde nicht gelesen, weil sie eine Dokumenttyp-Definition (DTD) enthält. Eine elektronische Rechnung darf keine haben.
	 */
	public static ResKey ERROR_DOCUMENT_TYPE;

	/**
	 * @en The electronic invoice is too large to be read.
	 * @de Die elektronische Rechnung ist zu groß, um gelesen zu werden.
	 */
	public static ResKey ERROR_TOO_LARGE;

	/**
	 * @en Invoice
	 * @de Rechnung
	 */
	public static ResKey TITLE_INVOICE;

	/**
	 * @en Credit note
	 * @de Gutschrift
	 */
	public static ResKey TITLE_CREDIT_NOTE;

	/**
	 * @en Corrected invoice
	 * @de Rechnungskorrektur
	 */
	public static ResKey TITLE_CORRECTION;

	/**
	 * @en Invoice issued by the buyer
	 * @de Vom Käufer ausgestellte Rechnung
	 */
	public static ResKey TITLE_SELF_BILLED;

	/**
	 * @en Readable view of an electronic invoice. The invoice itself is the XML file it was made of.
	 * @de Lesbare Ansicht einer elektronischen Rechnung. Die Rechnung selbst ist die XML-Datei, aus der sie gemacht wurde.
	 */
	public static ResKey HINT_VIEW;

	/**
	 * @en This view is shortened. The XML file has everything.
	 * @de Diese Ansicht ist gekürzt. Die XML-Datei enthält alles.
	 */
	public static ResKey HINT_SHORTENED;

	/**
	 * @en Further items not shown here: {0}
	 * @de Weitere Positionen, die hier nicht gezeigt werden: {0}
	 */
	public static ResKey1 HINT_MORE_LINES__COUNT;

	/**
	 * @en Seller
	 * @de Verkäufer
	 */
	public static ResKey SELLER;

	/**
	 * @en Buyer
	 * @de Käufer
	 */
	public static ResKey BUYER;

	/**
	 * @en Payee
	 * @de Zahlungsempfänger
	 */
	public static ResKey PAYEE;

	/**
	 * @en Invoice number
	 * @de Rechnungsnummer
	 */
	public static ResKey NUMBER_INVOICE;

	/**
	 * @en Credit note number
	 * @de Gutschriftsnummer
	 */
	public static ResKey NUMBER_CREDIT_NOTE;

	/**
	 * @en Customer number
	 * @de Kundennummer
	 */
	public static ResKey NUMBER_CUSTOMER;

	/**
	 * @en Number
	 * @de Nummer
	 */
	public static ResKey NUMBER_PARTY;

	/**
	 * @en Date
	 * @de Datum
	 */
	public static ResKey DATE;

	/**
	 * @en Delivered on
	 * @de Geliefert am
	 */
	public static ResKey DELIVERY_DATE;

	/**
	 * @en Period
	 * @de Zeitraum
	 */
	public static ResKey PERIOD;

	/**
	 * @en Reference of the buyer
	 * @de Referenz des Käufers
	 */
	public static ResKey BUYER_REFERENCE;

	/**
	 * @en Order
	 * @de Bestellung
	 */
	public static ResKey REFERENCE_ORDER;

	/**
	 * @en Order confirmation
	 * @de Auftragsbestätigung
	 */
	public static ResKey REFERENCE_SALES_ORDER;

	/**
	 * @en Contract
	 * @de Vertrag
	 */
	public static ResKey REFERENCE_CONTRACT;

	/**
	 * @en Project
	 * @de Projekt
	 */
	public static ResKey REFERENCE_PROJECT;

	/**
	 * @en Delivery note
	 * @de Lieferschein
	 */
	public static ResKey REFERENCE_DELIVERY_NOTE;

	/**
	 * @en For invoice
	 * @de Zu Rechnung
	 */
	public static ResKey REFERENCE_INVOICE;

	/**
	 * @en {0} of {1}
	 * @de {0} vom {1}
	 */
	public static ResKey2 REFERENCE_DATE__NUMBER_DATE;

	/**
	 * @en VAT number
	 * @de USt-IdNr.
	 */
	public static ResKey VAT_NUMBER;

	/**
	 * @en Tax number
	 * @de Steuernummer
	 */
	public static ResKey TAX_NUMBER;

	/**
	 * @en Register number
	 * @de Registernummer
	 */
	public static ResKey REGISTRATION;

	/**
	 * @en Contact
	 * @de Kontakt
	 */
	public static ResKey CONTACT;

	/**
	 * @en Items
	 * @de Positionen
	 */
	public static ResKey LINES;

	/**
	 * @en No.
	 * @de Pos.
	 */
	public static ResKey LINE_NUMBER;

	/**
	 * @en Description
	 * @de Bezeichnung
	 */
	public static ResKey LINE_NAME;

	/**
	 * @en Article no. {0}
	 * @de Artikelnr. {0}
	 */
	public static ResKey1 LINE_ARTICLE__NUMBER;

	/**
	 * @en Quantity
	 * @de Menge
	 */
	public static ResKey LINE_QUANTITY;

	/**
	 * @en Price
	 * @de Preis
	 */
	public static ResKey LINE_PRICE;

	/**
	 * @en Tax
	 * @de USt.
	 */
	public static ResKey LINE_TAX;

	/**
	 * @en Amount
	 * @de Betrag
	 */
	public static ResKey LINE_AMOUNT;

	/**
	 * @en {0} for {1}
	 * @de {0} für {1}
	 */
	public static ResKey2 LINE_PRICE_FOR__PRICE_QUANTITY;

	/**
	 * @en Allowances and charges
	 * @de Abzüge und Zuschläge
	 */
	public static ResKey ALLOWANCES;

	/**
	 * @en Allowance
	 * @de Abzug
	 */
	public static ResKey ALLOWANCE;

	/**
	 * @en Charge
	 * @de Zuschlag
	 */
	public static ResKey CHARGE;

	/**
	 * @en Tax
	 * @de Umsatzsteuer
	 */
	public static ResKey TAXES;

	/**
	 * @en Rate
	 * @de Satz
	 */
	public static ResKey TAX_RATE;

	/**
	 * @en Net amount
	 * @de Nettobetrag
	 */
	public static ResKey TAX_BASE;

	/**
	 * @en Tax amount
	 * @de Steuerbetrag
	 */
	public static ResKey TAX_AMOUNT;

	/**
	 * @en Totals
	 * @de Summen
	 */
	public static ResKey TOTALS;

	/**
	 * @en Sum of the items
	 * @de Summe der Positionen
	 */
	public static ResKey TOTAL_LINES;

	/**
	 * @en Allowances
	 * @de Abzüge
	 */
	public static ResKey TOTAL_ALLOWANCES;

	/**
	 * @en Charges
	 * @de Zuschläge
	 */
	public static ResKey TOTAL_CHARGES;

	/**
	 * @en Total without tax
	 * @de Gesamtbetrag ohne Steuer
	 */
	public static ResKey TOTAL_NET;

	/**
	 * @en Tax
	 * @de Umsatzsteuer
	 */
	public static ResKey TOTAL_TAX;

	/**
	 * @en Total with tax
	 * @de Gesamtbetrag mit Steuer
	 */
	public static ResKey TOTAL_GROSS;

	/**
	 * @en Already paid
	 * @de Bereits gezahlt
	 */
	public static ResKey TOTAL_PAID;

	/**
	 * @en Rounding
	 * @de Rundung
	 */
	public static ResKey TOTAL_ROUNDING;

	/**
	 * @en Amount due
	 * @de Zu zahlen
	 */
	public static ResKey TOTAL_DUE;

	/**
	 * @en Payment
	 * @de Zahlung
	 */
	public static ResKey PAYMENT;

	/**
	 * @en Due on
	 * @de Fällig am
	 */
	public static ResKey PAYMENT_DUE;

	/**
	 * @en Terms
	 * @de Bedingungen
	 */
	public static ResKey PAYMENT_TERMS;

	/**
	 * @en Reference of the payment
	 * @de Verwendungszweck
	 */
	public static ResKey PAYMENT_REFERENCE;

	/**
	 * @en Way of payment
	 * @de Zahlungsart
	 */
	public static ResKey PAYMENT_MEANS;

	/**
	 * @en Account
	 * @de Konto
	 */
	public static ResKey PAYMENT_ACCOUNT;

	/**
	 * @en Account holder
	 * @de Kontoinhaber
	 */
	public static ResKey PAYMENT_HOLDER;

	/**
	 * @en BIC
	 * @de BIC
	 */
	public static ResKey PAYMENT_BIC;

	/**
	 * @en Card
	 * @de Karte
	 */
	public static ResKey PAYMENT_CARD;

	/**
	 * @en Mandate
	 * @de Mandat
	 */
	public static ResKey PAYMENT_MANDATE;

	/**
	 * @en Debited account
	 * @de Belastetes Konto
	 */
	public static ResKey PAYMENT_DEBITED;

	/**
	 * @en Creditor identifier
	 * @de Gläubiger-ID
	 */
	public static ResKey PAYMENT_CREDITOR;

	/**
	 * @en Bank transfer
	 * @de Überweisung
	 */
	public static ResKey MEANS_TRANSFER;

	/**
	 * @en Direct debit
	 * @de Lastschrift
	 */
	public static ResKey MEANS_DIRECT_DEBIT;

	/**
	 * @en Card
	 * @de Karte
	 */
	public static ResKey MEANS_CARD;

	/**
	 * @en Cash
	 * @de Bar
	 */
	public static ResKey MEANS_CASH;

	/**
	 * @en Notes
	 * @de Bemerkungen
	 */
	public static ResKey NOTES;

	/**
	 * @en Attached files, contained in the XML file or to be found at the address
	 * @de Beigefügte Dateien, in der XML-Datei enthalten oder unter der Adresse zu finden
	 */
	public static ResKey ATTACHMENTS;

	/**
	 * @en pcs
	 * @de Stk.
	 */
	public static ResKey UNIT_PIECE;

	/**
	 * @en hours
	 * @de Std.
	 */
	public static ResKey UNIT_HOUR;

	/**
	 * @en min
	 * @de Min.
	 */
	public static ResKey UNIT_MINUTE;

	/**
	 * @en days
	 * @de Tage
	 */
	public static ResKey UNIT_DAY;

	/**
	 * @en months
	 * @de Monate
	 */
	public static ResKey UNIT_MONTH;

	/**
	 * @en years
	 * @de Jahre
	 */
	public static ResKey UNIT_YEAR;

	/**
	 * @en flat rate
	 * @de pauschal
	 */
	public static ResKey UNIT_FLAT;

	static {
		initConstants(I18NConstants.class);
	}
}
