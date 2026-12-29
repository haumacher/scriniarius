/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;

import de.haumacher.scriniarius.bank.parser.ArtificialDepotLetters;
import de.haumacher.scriniarius.bank.parser.ArtificialDepotStatement;
import de.haumacher.scriniarius.bank.parser.ArtificialDepotStatement.Position;
import de.haumacher.scriniarius.bank.parser.ArtificialSettlementLayout;

/**
 * Artificial documents about the securities of one invented portfolio, whose money goes through the account of {@link BankSamples}.
 */
final class PortfolioSamples {

	static final String NUMBER = ArtificialDepotLetters.DEPOT;

	/** A security as its documents print it. */
	record Paper(String isin, String wkn, String name) {
		// Pure data.
	}

	static final Paper ETF = new Paper(ArtificialDepotLetters.ISIN, "TEST01", "World ETF");

	static final Paper SHARE = new Paper(ArtificialDepotLetters.OTHER, "TEST02", "Example Works");

	private PortfolioSamples() {
		// Static utility.
	}

	private static String german(String pattern, BigDecimal number) {
		return new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(number);
	}

	static String euro(BigDecimal amount) {
		return german("#,##0.00", amount);
	}

	private static BinaryData pdf(byte[] content, String name) {
		return BinaryDataFactory.createBinaryData(content, "application/pdf", name + ".pdf");
	}

	private static BinaryData settlement(ArtificialSettlementLayout layout, Paper paper, String name) {
		return pdf(layout.security(paper.isin(), paper.wkn(), paper.name()).accounts(NUMBER, BankSamples.IBAN).toPdf(), name);
	}

	/** A purchase without costs, the money moves on the second day. */
	static BinaryData purchase(Paper paper, String quantity, String price, String traded, String paid) {
		return purchase(paper, quantity, price, traded, paid, "0");
	}

	static BinaryData purchase(Paper paper, String quantity, String price, String traded, String paid, String fee) {
		BigDecimal value = new BigDecimal(quantity).multiply(new BigDecimal(price));
		ArtificialSettlementLayout layout = ArtificialSettlementLayout.order("Kauf", "Stück", german("#,##0.00###", new BigDecimal(quantity)), "EUR", euro(new BigDecimal(price)), traded)
			.eur("Kurswert", euro(value));
		if (!fee.equals("0")) {
			layout.eur("Provision", euro(new BigDecimal(fee)));
		}
		return settlement(layout.end("Endbetrag zu Ihren Lasten", euro(value.add(new BigDecimal(fee))), paid), paper, "purchase-" + traded);
	}

	static BinaryData sale(Paper paper, String quantity, String price, String traded, String paid, String fee, String tax) {
		BigDecimal value = new BigDecimal(quantity).multiply(new BigDecimal(price));
		return settlement(ArtificialSettlementLayout.order("Verkauf", "Stück", german("#,##0.00###", new BigDecimal(quantity)), "EUR", euro(new BigDecimal(price)), traded)
			.eur("Kurswert", euro(value)).eur("Provision", euro(new BigDecimal(fee))).eur("Kapitalertragsteuer", euro(new BigDecimal(tax)))
			.end("Endbetrag zu Ihren Gunsten", euro(value.subtract(new BigDecimal(fee)).subtract(new BigDecimal(tax))), paid), paper, "sale-" + traded);
	}

	/** A dividend without taxes. */
	static BinaryData dividend(Paper paper, String quantity, String perUnit, String paid) {
		BigDecimal gross = new BigDecimal(quantity).multiply(new BigDecimal(perUnit));
		return settlement(ArtificialSettlementLayout.income("Dividendengutschrift", german("#,##0.00###", new BigDecimal(quantity)))
			.row("Zins-/Dividendensatz", "EUR", euro(new BigDecimal(perUnit))).row("Ex-Tag", paid, null).row("Zahltag", paid, null).eur("Brutto", euro(gross))
			.end("Gesamtbetrag zu Ihren Gunsten", euro(gross), paid), paper, "dividend-" + paid);
	}

	/** What the portfolio holds at a day: the units and the price of each security. */
	static BinaryData holdings(String day, Position... positions) {
		BigDecimal total = BigDecimal.ZERO;
		for (Position position : positions) {
			total = total.add(new BigDecimal(position.value().replaceAll("[. EUR]", "").replace(',', '.')));
		}
		return pdf(new ArtificialDepotStatement(day, day, NUMBER, List.of("Erika Mustermann"), List.of(positions), positions.length, null, String.valueOf(positions.length),
			euro(total) + " EUR").toPdf(), "holdings-" + day);
	}

	static Position position(Paper paper, String quantity, String price) {
		return new Position(german("#,##0.####", new BigDecimal(quantity)), List.of(paper.name(), "Inhaber-Anteile"), paper.isin(), paper.wkn(),
			euro(new BigDecimal(price)) + " EUR", euro(new BigDecimal(quantity).multiply(new BigDecimal(price))) + " EUR");
	}

	static BinaryData letter(byte[] content, String name) {
		return pdf(content, name);
	}

}
