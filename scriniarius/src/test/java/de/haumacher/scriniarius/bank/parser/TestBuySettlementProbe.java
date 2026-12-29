/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.math.BigDecimal;
import java.util.List;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;

import com.top_logic.model.search.expr.config.SearchBuilder;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.bank.parser.DocumentParseException.Reason;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedTransaction;

/**
 * Review probe for the parser script <code>ING:Wertpapierabrechnung</code>: layouts the script was
 * not written against, to see that it follows anchors and labels and not positions. All values are
 * invented.
 *
 * <p>
 * Starts the knowledge base and the model service to evaluate TL-Script, which takes some seconds.
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestBuySettlementProbe extends BasicTestCase {

	private static final String BUY = "ING:Wertpapierabrechnung";

	/**
	 * A single order shifted on the page, with a three-line security name and two fees: 7 shares at
	 * 200,00 = 1.400,00; commission 6,90; brokerage 1,10; end amount 1.408,00.
	 */
	private static ArtificialPdf shifted(float dx, float dy, String orderType, String endLabel, boolean title) {
		float l = 66.6f + dx;
		float v = 236.7f + dx;
		float r = 401f + dx;
		ArtificialPdf pdf = new ArtificialPdf();
		pdf.text(330f + dx, 150f + dy, "Depotinhaber:");
		pdf.words(429.3f + dx, 150f + dy, "Erika Mustermann");
		pdf.text(330f + dx, 170f + dy, "Direkt-Depot Nr.:").text(429.3f + dx, 170f + dy, "9876543210");
		pdf.text(330f + dx, 182f + dy, "Datum:").text(429.3f + dx, 182f + dy, "02.02.2033");
		pdf.text(330f + dx, 194f + dy, "Seite:").text(429.3f + dx, 194f + dy, "1 von 1");
		float y = 280f + dy;
		if (title) {
			pdf.text(l, y, "Wertpapierabrechnung").text(v, y, orderType);
		}
		y += 13;
		pdf.text(l, y, "Ordernummer").text(v, y, "777888999.001");
		y += 17;
		pdf.text(l, y, "ISIN (WKN)").text(v, y, "ZZ0000TEST38 (TEST03)");
		y += 12;
		pdf.text(l, y, "Wertpapierbezeichnung").text(v, y, "Probe Holding SE");
		y += 12;
		pdf.text(v, y, "Namens-Aktien (Test)");
		y += 12;
		pdf.text(v, y, "o.N. Serie B");
		y += 20;
		pdf.text(l, y, "Nominale").text(v, y, "Stück").right(r, y, "7,00");
		y += 12;
		pdf.text(l, y, "Kurs").text(v, y, "EUR").right(r, y, "200,00");
		y += 12;
		pdf.text(l, y, "Handelsplatz").text(v, y, "Probehandel");
		y += 12;
		pdf.text(l, y, "Ausführungstag").text(l + 75.6f, y, "/ -zeit");
		pdf.text(v, y, "01.02.2033").text(v + 54f, y, "um 10:00:01 Uhr");
		y += 16;
		pdf.text(l, y, "Kurswert").text(v, y, "EUR").right(r, y, "1.400,00");
		y += 12;
		pdf.text(l, y, "Provision").text(v, y, "EUR").right(r, y, "6,90");
		y += 12;
		pdf.text(l, y, "Courtage").text(v, y, "EUR").right(r, y, "1,10");
		y += 20;
		pdf.text(l, y, endLabel).text(v, y, "EUR").right(r, y, "1.408,00");
		y += 20;
		pdf.text(l, y, "Abrechnungs-IBAN").text(v, y, "DE67 1111 2222 3333 4444 55");
		y += 12;
		pdf.text(l, y, "Valuta").text(v, y, "03.02.2033");
		y += 17;
		pdf.text(l, y, "Wertpapiere zugunsten Probeverwahrung.");
		pdf.words(l, 743.4f, "Bei Fragen besuchen Sie uns einfach unter www.example.org");
		return pdf;
	}

	public void testShiftedLayoutWithTwoFees() throws DocumentParseException {
		ParseResult result = DocumentParser.getInstance().parse(BUY,
			shifted(31f, 57f, "Kauf", "Endbetrag zu Ihren Lasten", true).toPdf());

		assertEquals(result.failedChecks().toString(), List.of(), result.failedChecks());
		assertEquals("ZZ0000TEST38", result.fields().get("isin"));
		assertEquals("9876543210", result.fields().get("depotId"));
		assertEquals("Probe Holding SE Namens-Aktien (Test) o.N. Serie B", result.fields().get("securityName"));
		assertEquals("DE6711112222333344445" + "5", result.fields().get("settlementIban"));

		assertEquals(1, result.transactions().size());
		ProposedTransaction tx = result.transactions().get(0);
		assertEquals(4, tx.postings().size());
		assertEquals(0, BigDecimal.ZERO.compareTo(tx.valueSum()));
		assertTrue(tx.balanced());

		// The security posting: amount in shares, value in EUR, not mixed up.
		assertEquals(0, new BigDecimal("7").compareTo(tx.postings().get(0).amount()));
		assertEquals(0, new BigDecimal("1400").compareTo(tx.postings().get(0).value()));
		// Two fees with their own values, and the cash posting.
		assertEquals(0, new BigDecimal("6.90").compareTo(tx.postings().get(1).value()));
		assertEquals(0, new BigDecimal("1.10").compareTo(tx.postings().get(2).value()));
		assertEquals(0, new BigDecimal("-1408").compareTo(tx.postings().get(3).value()));
	}

	/**
	 * A sell is a known order type and is booked: the security leaves the depot, the end amount is
	 * credited. Another order type is reported by its check.
	 */
	public void testSellIsKnownAndChecked() throws DocumentParseException {
		ParseResult result = DocumentParser.getInstance().parse(BUY,
			shifted(0f, 0f, "Verkauf", "Endbetrag zu Ihren Gunsten", true).toPdf());

		assertTrue(result.check("order type is known").passed());
		assertEquals("Sell", result.transactions().get(0).kind());
		assertEquals(0, new BigDecimal("-7").compareTo(result.transactions().get(0).postings().get(0).amount()));
		assertEquals(0, new BigDecimal("-1400").compareTo(result.transactions().get(0).postings().get(0).value()));
		// The deductions are printed with their sign: the end amount is the gross value plus them.
		assertTrue(result.failedChecks().toString(), result.allChecksPassed());
		assertTrue(result.transactions().get(0).balanced());
		int last = result.transactions().get(0).postings().size() - 1;
		assertTrue(result.transactions().get(0).postings().get(last).value().signum() > 0);

		result = DocumentParser.getInstance().parse(BUY,
			shifted(0f, 0f, "Tausch", "Endbetrag zu Ihren Lasten", true).toPdf());
		assertFalse(result.check("order type is known").passed());
		assertEquals("order type 'Tausch'", result.check("order type is known").message());
	}

	/** A document of another kind does not fit the script: a failure with its own reason. */
	public void testOtherDocumentDoesNotFit() {
		try {
			ParseResult result = DocumentParser.getInstance().parse(BUY,
				shifted(0f, 0f, "Kauf", "Endbetrag zu Ihren Lasten", false).toPdf());
			fail("Expected a failure, got " + result);
		} catch (DocumentParseException ex) {
			assertEquals(ex.getMessage(), Reason.EVALUATION_FAILED, ex.getReason());
			assertTrue(ex.getMessage(), ex.getMessage().contains("Wertpapierabrechnung"));
		}
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(TestBuySettlementProbe.class,
			ServiceTestSetup.createStarterFactoryForModules(SearchBuilder.Module.INSTANCE,
				ModelService.Module.INSTANCE));
	}
}
