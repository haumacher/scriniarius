/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.List;
import java.util.Map;

import junit.framework.TestCase;

/**
 * Tests which payees a name fits, and which name is proposed for a payee. All payees are invented or no more than the names
 * of well-known shops.
 */
public class TestPayeeNames extends TestCase {

	/** As a statement prints them, and as an export writes them: in capitals, without umlauts, cut. */
	public void testProposal() {
		Map.ofEntries(
			Map.entry("REWE SAGT DANKE 1234 BERLIN", "REWE"),
			Map.entry("REWE SAGT DANKE. 45678901", "REWE"),
			Map.entry("Supermarkt Musterkorb", "Supermarkt Musterkorb"),
			Map.entry("SUPERMARKT MUSTERKORB 0815 KOELN", "SUPERMARKT MUSTERKORB"),
			Map.entry("Supermarkt Musterkorb Fil. 77", "Supermarkt Musterkorb"),
			Map.entry("SUPERMARKT MUSTERKORB//HAMBURG/DE", "SUPERMARKT MUSTERKORB"),
			Map.entry("Musterstrom Vertriebs GmbH & Co. KG", "Musterstrom Vertriebs"),
			Map.entry("MUSTERSTROM VERTRIEBS GMBH", "MUSTERSTROM VERTRIEBS"),
			Map.entry("Versandhaus Musterpaket EU S.a.r.l., Niederlassung Deutschland", "Versandhaus Musterpaket EU"),
			Map.entry("PAYPAL *MUSTERSHOP", "MUSTERSHOP"),
			Map.entry("SumUp  *Café Beispiel", "Café Beispiel"),
			Map.entry("Kartenzahlung Bäckerei Krume 12 München", "Bäckerei Krume"),
			Map.entry("BAECKEREI KRUME MUENCHEN DE", "BAECKEREI KRUME"),
			Map.entry("Buchhandlung Seitenweise Frankfurt am Main", "Buchhandlung Seitenweise"),
			Map.entry("Stadtwerke München", "Stadtwerke München"),
			Map.entry("STADTWERKE MUENCHEN GMBH", "STADTWERKE MUENCHEN"),
			Map.entry("Finanzamt Köln", "Finanzamt Köln"),
			Map.entry("Mustermann, Erika", "Mustermann, Erika"),
			Map.entry("Dr. med. Max Beispiel", "Dr. med. Max Beispiel"),
			Map.entry("dm-drogerie markt GmbH + Co. KG", "dm-drogerie markt"),
			Map.entry("DM DROGERIE MARKT 0123", "DM DROGERIE MARKT"),
			Map.entry("1&1 Telecom GmbH", "1&1 Telecom"),
			Map.entry("C&A 123 BERLIN", "C&A 123"),
			Map.entry("MUSTERMARKT24 GmbH", "MUSTERMARKT24 GmbH"),
			Map.entry("Tankstelle Vollgas, Ulm", "Tankstelle Vollgas"),
			Map.entry("Muster Versicherung AG", "Muster Versicherung"),
			Map.entry("Muster AG", "Muster AG"),
			Map.entry("BEISPIEL GMBH FIL 12", "BEISPIEL GMBH"),
			Map.entry("Muster - Laden 12 GmbH - Bonn", "Muster - Laden"),
			Map.entry("0049 Beispiel Mobil", "Beispiel Mobil"),
			Map.entry("Turnverein Beispiel e.V.", "Turnverein Beispiel"),
			Map.entry("MUSTER VERSICHERUNGS", "MUSTER VERSICHERUNGS"),
			Map.entry("AMZN Mktp DE*2K4AB12C3", "AMZN Mktp"))
			.forEach((payee, name) -> {
				assertEquals(payee, name, PayeeNames.propose(payee, List.of()));
				assertTrue("The proposal fits its payee: " + payee, PayeeNames.occurs(name, payee));
				assertTrue(payee, PayeeNames.letters(name) >= PayeeNames.MIN_LETTERS);
			});
	}

	public void testNoProposal() {
		for (String payee : List.of("", "  ", "AB", "- /", "4.")) {
			assertNull(payee, PayeeNames.propose(payee, List.of()));
		}
		assertNull(PayeeNames.propose(null, List.of()));
	}

	/** A known correspondent wins, the longest name of all, and is called by its first name. */
	public void testKnown() {
		List<List<String>> known = List.of(List.of("Muster"), List.of("Musterkorb Handels GmbH", "Supermarkt Musterkorb"), List.of("Korb"), List.of("AG"));
		assertEquals("Musterkorb Handels GmbH", PayeeNames.propose("SUPERMARKT MUSTERKORB 12 BERLIN", known));
		assertEquals("Musterkorb Handels GmbH", PayeeNames.propose("SUPERMARKT MUSTERKOR", known));
		assertEquals("Muster", PayeeNames.propose("Muster Versicherung AG", known));
		assertEquals("Korbwaren Flecht", PayeeNames.propose("Korbwaren Flecht AG", known));
	}

	public void testFits() {
		assertFits("REWE", "REWE SAGT DANKE 1234 BERLIN");
		assertFits("rewe", "Rewe Markt GmbH");
		assertFits("Bäckerei Krume", "BAECKEREI KRUME 7");
		assertFits("Cafe Beispiel", "SumUp *Café Beispiel");
		assertFits("Cafe\u0301 Beispiel", "CAFE BEISPIEL");
		assertFits("dm drogerie", "dm-drogerie markt");
		assertFits("Musterstrom GmbH", "MUSTERSTROM VERTRIEBS GMBH & CO KG");
		assertFits("Musterstrom GmbH & Co. KG", "Musterstrom");
		assertFits("Muster AG", "Kartenzahlung MUSTER AG");
		assertFalse("Somebody of that name", PayeeNames.occurs("Muster AG", "Anna Muster"));
		assertFits("E.ON", "E.ON Energie");

		assertFitsNot("REWE", "BREWERS KELLER");
		assertFitsNot("Korb", "Supermarkt Musterkorb");
		assertFitsNot("Muster Strom", "Musterstrom");
		assertFitsNot("Muster Bau", "Muster Garten Bau");
		assertFitsNot("Supermarkt Musterkorb", "Supermarkt");
		assertFitsNot("Supermarkt Musterkorb", null);
		assertFitsNot("", "Supermarkt");
		assertFitsNot("&", "Muster & Sohn");
	}

	/** An export cuts the payee after 20 characters. */
	public void testCut() {
		assertFits("Supermarkt Musterkorb", "SUPERMARKT MUSTERKOR");
		assertFits("Versandhaus Musterpaket", "VERSANDHAUS MUSTERPA");
		assertFits("Versandhaus Musterpaket", "AN VERSANDHAUS MUSTER");
		// Shorter ones are not cut.
		assertFitsNot("Stadtwerke Musterstadt", "Stadtwerke Muster");
		// Too little of the name is left.
		assertFitsNot("Musterkorb Handel", "Kartenzahlung Shop Must");
		// It goes on otherwise.
		assertFitsNot("Supermarkt Musterkorb", "SUPERMARKT MUSTERMANN");
		assertFitsNot("Supermarkt Musterkorb", "SUPERMARKT MUSTER BERLIN");
	}

	public void testSame() {
		assertTrue(PayeeNames.isSame("Musterstrom GmbH", "MUSTERSTROM"));
		assertFalse(PayeeNames.isSame("Musterstrom", "Musterstrom Vertrieb"));
	}

	private static void assertFits(String name, String payee) {
		assertTrue(name + " in " + payee, PayeeNames.occurs(name, payee));
	}

	private static void assertFitsNot(String name, String payee) {
		assertFalse(name + " in " + payee, PayeeNames.occurs(name, payee));
	}

}
