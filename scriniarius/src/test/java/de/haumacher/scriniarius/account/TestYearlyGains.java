/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.stream.Collectors;

import junit.framework.TestCase;

import de.haumacher.scriniarius.account.SecuritySheet.Event;
import de.haumacher.scriniarius.account.SecuritySheet.Line;
import de.haumacher.scriniarius.account.SecuritySheet.Movement;
import de.haumacher.scriniarius.account.SecuritySheet.Point;
import de.haumacher.scriniarius.account.YearlyGains.Amount;
import de.haumacher.scriniarius.account.YearlyGains.Exchange;
import de.haumacher.scriniarius.account.YearlyGains.Position;
import de.haumacher.scriniarius.account.YearlyGains.Price;
import de.haumacher.scriniarius.account.YearlyGains.Year;

/**
 * Tests of {@link YearlyGains} and {@link SecurityLots}. The returns are calculated by hand in the comments.
 */
public class TestYearlyGains extends TestCase {

	private static final double UNKNOWN = Double.NaN;

	/** A security with its documents. A trade states a price, too. */
	private static final class Security {

		private final String _name;

		private final List<Event<String>> _events = new ArrayList<>();

		private final List<Point> _points = new ArrayList<>();

		private final List<Price> _prices = new ArrayList<>();

		private final List<Amount> _income = new ArrayList<>();

		private final Map<String, Double> _fees = new HashMap<>();

		private final Map<String, Exchange<String>> _exchanges = new HashMap<>();

		Security(String name) {
			_name = name;
		}

		/** Bought, or sold if negative. The price is without the fee. */
		Security trade(String day, double quantity, double price, double fee) {
			String key = event(day, Movement.TRADE, quantity, quantity * price);
			_fees.put(key, Double.valueOf(fee));
			_prices.add(new Price(LocalDate.parse(day), price));
			return this;
		}

		Security trade(String day, double quantity, double price) {
			return trade(day, quantity, price, 0);
		}

		Security split(String day, double quantity) {
			event(day, Movement.SPLIT, quantity, 0);
			return this;
		}

		Security transfer(String day, double quantity) {
			event(day, Movement.TRANSFER, quantity, UNKNOWN);
			return this;
		}

		/** The last transfer of this one is the other side of the last one of the given one. */
		Security exchange(Security other) {
			Event<String> own = _events.get(_events.size() - 1);
			Event<String> side = other._events.get(other._events.size() - 1);
			_exchanges.put(own.key(), new Exchange<>(side.key(), side.day()));
			other._exchanges.put(side.key(), new Exchange<>(own.key(), own.day()));
			return this;
		}

		private String event(String day, Movement movement, double quantity, double cost) {
			String key = _name + _events.size();
			_events.add(new Event<>(key, LocalDate.parse(day), movement, quantity, cost));
			return key;
		}

		/** A document states the units and the price. */
		Security stated(String day, double quantity, double price) {
			_points.add(new Point(LocalDate.parse(day), quantity, UNKNOWN));
			_prices.add(new Price(LocalDate.parse(day), price));
			return this;
		}

		Security income(String day, double amount) {
			_income.add(new Amount(LocalDate.parse(day), amount));
			return this;
		}

		Position<String> position() {
			return new Position<>(SecuritySheet.lines(_events, _points), _prices, _income, _fees, _exchanges);
		}

	}

	private static Map<String, Position<String>> all(Security... securities) {
		Map<String, Position<String>> result = new LinkedHashMap<>();
		for (Security security : securities) {
			result.put(security._name, security.position());
		}
		return result;
	}

	/** The years: value at the start, paid in, taken out, income, value at the end, gain, return in percent. */
	private static String years(String today, Security... securities) {
		return YearlyGains.years(all(securities), LocalDate.parse(today)).stream().map(TestYearlyGains::text).collect(Collectors.joining("\n"));
	}

	private static String total(String today, Security... securities) {
		return text(YearlyGains.total(all(securities), LocalDate.parse(today)));
	}

	private static String text(Year<String> year) {
		return year.year() + (year.from() == null ? "" : " from " + year.from()) + (year.until() == null ? "" : " until " + year.until()) + ":" + amount(year.start())
			+ amount(year.paidIn()) + amount(year.takenOut()) + amount(year.income()) + amount(year.end()) + " =" + amount(year.gain())
			+ (year.rate() == null ? "" : String.format(Locale.ROOT, " %.2f%%", Double.valueOf(year.rate().doubleValue() * 100)))
			+ year.problems().stream().map(problem -> " " + problem.kind() + " " + problem.security() + " " + problem.day()).collect(Collectors.joining());
	}

	private static String amount(Long cents) {
		return cents == null ? " ?" : cents.longValue() % 100 == 0 ? " " + cents.longValue() / 100 : String.format(Locale.ROOT, " %.2f", Double.valueOf(cents.longValue() / 100.0));
	}

	/** The purchases of the plan: 3 at 100, 5 at 110, 7 at 140. */
	private static Security etf() {
		return new Security("ETF").trade("2023-03-01", 3, 100).trade("2023-09-01", 5, 110).trade("2025-05-01", 7, 140);
	}

	/**
	 * The table of the plan.
	 *
	 * <ul>
	 * <li>2023: 300 were there for 305 of 365 days, 550 for 121. 250.68 + 182.33 = 433.01, and 110 / 433.01 = 25.40 %.</li>
	 * <li>2024: 120 / 960 = 12.50 %.</li>
	 * <li>2025: 980 were there for 244 of 365 days: 1080 + 655.12 = 1735.12, and 190 / 1735.12 = 10.95 %.</li>
	 * </ul>
	 */
	public void testPlan() {
		Security etf = etf().stated("2023-12-31", 8, 120).stated("2024-12-31", 8, 135).stated("2025-12-31", 15, 150);
		assertEquals("""
			2023: 0 850 0 0 960 = 110 25.40%
			2024: 960 0 0 0 1080 = 120 12.50%
			2025: 1080 980 0 0 2250 = 190 10.95%""", years("2026-02-01", etf));
		assertEquals("2023: 0 1830 0 0 2250 = 420", total("2026-02-01", etf));
	}

	/** The price for the end of 2024 is missing: both years are empty, not the one before them, and all together is known. Once it is added, they are back. */
	public void testMissingPrice() {
		Security etf = etf().stated("2023-12-31", 8, 120).stated("2025-12-31", 15, 150);
		assertEquals("""
			2023: 0 850 0 0 960 = 110 25.40%
			2024: 960 0 0 0 ? = ? PRICE ETF 2024-12-31
			2025: ? 980 0 0 2250 = ? PRICE ETF 2024-12-31""", years("2026-02-01", etf));
		assertEquals("2023: 0 1830 0 0 2250 = 420", total("2026-02-01", etf));
		assertEquals("""
			2023: 0 850 0 0 960 = 110 25.40%
			2024: 960 0 0 0 1080 = 120 12.50%
			2025: 1080 980 0 0 2250 = 190 10.95%""", years("2026-02-01", etf.stated("2024-12-31", 8, 135)));
	}

	/** The end of 2023 is a Sunday: the third bank day before Friday, the 29th, still counts, one more does not. A price of a settlement is as good. */
	public void testPriceNearTheEnd() {
		assertEquals("2023: 0 100 0 0 120 = 20 23.93%", years("2024-02-01", new Security("A").trade("2023-03-01", 1, 100).stated("2023-12-26", 1, 120)));
		assertEquals("2023: 0 100 0 0 ? = ? PRICE A 2023-12-31", years("2024-02-01", new Security("A").trade("2023-03-01", 1, 100).stated("2023-12-25", 1, 120)));
		// 100 for 305 of 365 days, 120 for 2: 83.56 + 0.66 = 84.22, and 20 / 84.22 = 23.75 %.
		assertEquals("2023: 0 220 0 0 240 = 20 23.75%", years("2024-02-01", new Security("A").trade("2023-03-01", 1, 100).trade("2023-12-29", 1, 120)));
	}

	/** What is traded in December counts for December, whenever it is paid, also if the statement of the year does not know it yet. */
	public void testPurchaseAtTheEndOfTheYear() {
		Security security = new Security("A").trade("2023-03-01", 10, 10).trade("2023-12-29", 5, 12).stated("2023-12-31", 10, 12).stated("2024-12-31", 15, 13);
		// 100 for 305 of 365 days, 60 for 2: 83.89, and 20 / 83.89 = 23.84 %. In the next year 15 / 180.
		assertEquals("""
			2023: 0 160 0 0 180 = 20 23.84%
			2024: 180 0 0 0 195 = 15 8.33%""", years("2025-02-01", security));
	}

	/**
	 * Bought and sold within the year: no price is needed. The fees of 5 on both sides are contained. 1005 were there for 305 of 366 days, and 1095 are gone for the last
	 * 92: 837.50 - 275.25 = 562.25, and 90 / 562.25 = 16.01 %.
	 */
	public void testSoldWithinTheYear() {
		assertEquals("2024: 0 1005 1095 0 0 = 90 16.01%", years("2026-02-01", new Security("A").trade("2024-03-01", 10, 100, 5).trade("2024-09-30", -10, 110, 5)));
	}

	/** The gain of some days would be a return of several hundred percent on the average of the year: there is none. */
	public void testSomeDays() {
		assertEquals("2024: 0 1000 1100 0 0 = 100", years("2026-02-01", new Security("A").trade("2024-03-01", 10, 100).trade("2024-03-20", -10, 110)));
	}

	/** All sold, a dividend after that, and bought again later. The year without any units has no return. */
	public void testSoldAndBoughtAgain() {
		Security security = new Security("A").trade("2021-01-01", 10, 100).trade("2021-12-30", -10, 90).income("2022-02-01", 20).trade("2024-07-01", 10, 80).stated("2024-12-31", 10, 100);
		// 2021: 1000 for 364 of 365 days, 900 gone for 1: 994.79. 2024: 800 for 183 of 366 days.
		assertEquals("""
			2021: 0 1000 900 0 0 = -100 -10.05%
			2022: 0 0 0 20 0 = 20
			2023: 0 0 0 0 0 = 0
			2024: 0 800 0 0 1000 = 200 50.00%""", years("2025-02-01", security));
	}

	/** Twice the units between two prices are no gain, also if the price is of the days before the split. */
	public void testSplit() {
		Security security = new Security("A").trade("2023-01-02", 10, 100).stated("2023-12-31", 10, 100).split("2024-06-03", 10).stated("2024-12-31", 20, 55);
		assertEquals("2024: 1000 0 0 0 1100 = 100 10.00%", years("2025-02-01", security).split("\n")[1]);
		assertEquals("2023: 0 1000 0 0 1000 = 0 0.00%",
			years("2024-02-01", new Security("A").trade("2023-01-02", 10, 100).stated("2023-12-28", 10, 100).split("2023-12-29", 10)));
	}

	/** Units after the last price do not count yet; the year goes until it. */
	public void testCurrentYear() {
		Security security = etf().stated("2025-12-31", 15, 150).trade("2026-03-02", -6, 160);
		// 9 * 160 + 960 - 2250 = 150. What was taken out on the last day was there all the time: 150 / 2250.
		assertEquals("2026 until 2026-03-02: 2250 0 960 0 1440 = 150 6.67%", last(years("2026-12-29", security)));
		assertEquals("The dividend is of a day no price is known of.", "2026 until 2026-03-02: 2250 0 960 0 1440 = 150 6.67%", last(years("2026-12-29", security.income("2026-06-01", 30))));
		// Of the 181 days until then, 960 are gone for 120: 2250 - 636.46 = 1613.54, and 180 + 9 = 189.
		assertEquals("2026 until 2026-06-30: 2250 0 960 30 1449 = 189 11.71%", last(years("2026-12-29", security.stated("2026-06-30", 9, 161))));
		assertEquals("It is over, and nobody knows its end.", "2026: 2250 0 960 30 ? = ? PRICE ETF 2026-12-31", last(years("2027-01-02", security)));
	}

	private static String last(String lines) {
		return lines.substring(lines.lastIndexOf('\n') + 1);
	}

	/** Nothing is known of the current year yet. It is there as soon as something happens. */
	public void testNoPriceYet() {
		Security security = etf().stated("2025-12-31", 15, 150);
		assertTrue(last(years("2026-12-29", security)).startsWith("2025: "));
		assertEquals("2026: 2250 0 0 30 ? = ? NO_PRICE_YET ETF 2026-12-31", last(years("2026-12-29", security.income("2026-06-01", 30))));
	}

	/** A missing settlement: the 7 units are no gift. It may be of any day since the last document that agreed. */
	public void testMissingSettlement() {
		Security security = new Security("A").trade("2022-03-01", 8, 100).stated("2022-12-31", 8, 100).stated("2024-12-31", 15, 120).stated("2025-12-31", 15, 130)
			.trade("2023-12-29", -1, 110);
		assertEquals("""
			2022: 0 800 0 0 800 = 0 0.00%
			2023: 800 ? ? 0 770 = ? MISSING A 2024-12-31
			2024: 770 ? ? 0 1800 = ? MISSING A 2024-12-31
			2025: 1800 0 0 0 1950 = 150 8.33%""", years("2026-02-01", security));
		assertEquals("2022: 0 ? ? 0 1950 = ? MISSING A 2024-12-31", total("2026-02-01", security));
	}

	/** What was there before the first document has its value from there on. A document of the end of a year says nothing about it. */
	public void testOpening() {
		// From June 30 on, 184 days: 100 / 1000.
		assertEquals("""
			2024 from 2024-06-30: 1000 0 0 0 1100 = 100 10.00%
			2025: 1100 0 0 0 1210 = 110 10.00%""", years("2026-02-01", new Security("A").stated("2024-06-30", 10, 100).stated("2024-12-31", 10, 110).stated("2025-12-31", 10, 121)));
		assertEquals("2025: 1100 0 0 0 1210 = 110 10.00%", years("2026-02-01", new Security("A").stated("2024-12-31", 10, 110).stated("2025-12-31", 10, 121)));
		assertEquals("", years("2024-08-01", new Security("A").stated("2024-06-30", 10, 100)));
	}

	/** A sale says that there were units before, but neither how many nor what they were worth. */
	public void testOpeningWithSale() {
		assertEquals("""
			2024: ? 0 500 0 1100 = ? OPENING A 2024-03-01
			2025: 1100 0 0 0 1210 = 110 10.00%""",
			years("2026-02-01", new Security("A").trade("2024-03-01", -5, 100).stated("2024-12-31", 10, 110).stated("2025-12-31", 10, 121)));
		assertEquals("2024: ? 0 500 0 0 = ? OPENING A 2024-03-01", years("2026-02-01", new Security("A").trade("2024-03-01", -5, 100)));
	}

	/** Units that come from elsewhere count with their value of the day if a document states it. */
	public void testTransfer() {
		Security security = new Security("A").trade("2024-01-01", 10, 100).transfer("2024-07-01", 10).stated("2024-12-31", 20, 110);
		assertEquals("2024: 0 ? ? 0 2200 = ? TRANSFER A 2024-07-01", years("2025-02-01", security));
		security._prices.add(new Price(LocalDate.of(2024, 6, 28), 105));
		// 1000 for 365 of 366 days, 1050 for 183: 997.27 + 525 = 1522.27, and 150 / 1522.27 = 9.85 %.
		assertEquals("2024: 0 2050 0 0 2200 = 150 9.85%", years("2025-02-01", security));
	}

	/** One security becomes another one. Each does not know what it was worth, the portfolio need not know. */
	public void testExchange() {
		Security out = new Security("Old").trade("2024-01-01", 20, 50).transfer("2024-07-01", -20);
		Security in = new Security("New").transfer("2024-07-03", 10).stated("2024-12-31", 10, 110);
		in.exchange(out);
		assertEquals("2024: 0 ? ? 0 0 = ? TRANSFER Old 2024-07-01", years("2025-02-01", out));
		assertEquals("2024: 0 ? ? 0 1100 = ? TRANSFER New 2024-07-03", years("2025-02-01", in));
		// 1000 for 365 of 366 days: 100 / 997.27.
		assertEquals("2024: 0 1000 0 0 1100 = 100 10.03%", years("2025-02-01", out, in));
		assertEquals("2024: 0 1000 0 0 1100 = 100", total("2025-02-01", out, in));
	}

	/** Between the two notices is the end of the year: the portfolio has the value of neither. */
	public void testExchangeOverTheEndOfTheYear() {
		Security out = new Security("Old").trade("2024-01-01", 20, 50).transfer("2024-12-30", -20).stated("2024-12-27", 20, 55);
		Security in = new Security("New").transfer("2025-01-02", 10).stated("2025-12-31", 10, 120);
		in.exchange(out);
		// The old ones leave with 1100 and are gone for 1 of 366 days: 997.27 - 3.01.
		assertEquals("""
			2024: 0 1000 1100 0 0 = 100 10.06%
			2025: 0 ? ? 0 1200 = ? TRANSFER New 2025-01-02""", years("2026-02-01", out, in));
		assertEquals("2024: 0 1000 0 0 1200 = 200", total("2026-02-01", out, in));
	}

	/** The portfolio is the sum, also of what is sold. */
	public void testPortfolio() {
		Security etf = etf().stated("2023-12-31", 8, 120).stated("2024-12-31", 8, 135).stated("2025-12-31", 15, 150);
		Security share = new Security("Share").trade("2023-07-01", 10, 40, 10).stated("2023-12-31", 10, 35).income("2024-05-02", 12).trade("2024-10-01", -10, 50, 10);
		// 2023: 433.01 and 410 for 183 of 365 days: 638.57, and 110 - 60 = 50.
		// 2024: 960 + 350 and 490 gone for 91 of 366 days: 1188.17, and 120 + 152 = 272.
		assertEquals("""
			2023: 0 1260 0 0 1310 = 50 7.83%
			2024: 1310 0 490 12 1080 = 272 22.89%
			2025: 1080 980 0 0 2250 = 190 10.95%""", years("2026-02-01", etf, share));
		assertEquals("2023: 0 2240 490 12 2250 = 512", total("2026-02-01", etf, share));
	}

	/** One security without a price makes the year of the portfolio unknown. */
	public void testPortfolioWithoutPrice() {
		Security share = new Security("Share").trade("2023-07-01", 10, 40).stated("2024-12-31", 10, 35);
		Security etf = new Security("ETF").trade("2023-03-01", 3, 100).stated("2023-12-31", 3, 120).stated("2024-12-31", 3, 130);
		assertEquals("""
			2023: 0 700 0 0 ? = ? PRICE Share 2023-12-31
			2024: ? 0 0 0 740 = ? PRICE Share 2023-12-31""", years("2025-02-01", etf, share));
	}

	/** In the current year, each goes until its last price. */
	public void testPortfolioInTheCurrentYear() {
		Security etf = new Security("ETF").trade("2025-03-03", 10, 100).stated("2025-12-31", 10, 100).stated("2026-06-30", 10, 110);
		Security share = new Security("Share").trade("2025-03-03", 10, 50).stated("2025-12-31", 10, 50).trade("2026-10-01", -10, 60);
		Year<String> year = YearlyGains.years(all(etf, share), LocalDate.of(2026, 12, 29)).get(1);
		assertEquals("2026 until 2026-10-01: 1500 0 600 0 1100 = 200 13.33%", text(year));
		assertEquals(LocalDate.of(2026, 6, 30), year.pricesFrom());
	}

	public void testNothing() {
		assertEquals("", years("2026-02-01"));
		assertNull(YearlyGains.total(all(new Security("A")), LocalDate.of(2026, 2, 1)));
	}

	private static String lots(String name, Security... securities) {
		Lots lots = SecurityLots.of(all(securities)).get(name);
		return lots.lots().stream().filter(Lots.Lot::isOpen).map(lot -> String.format(Locale.ROOT, "%s %.2f of %.2f for %.2f", lot.day(), lot.remaining(), lot.quantity(), lot.remainingCost()))
			.collect(Collectors.joining("\n"))
			+ lots.disposals().stream().filter(sale -> !sale.transfer()).map(sale -> String.format(Locale.ROOT, "\nsold %s %.2f: %.2f - %.2f = %.2f", sale.day(), sale.quantity(),
				sale.proceeds(), sale.cost(), sale.gain())).collect(Collectors.joining());
	}

	/** The year is over, and its statement is not there yet: all years together go until the last known price. */
	public void testTotalWithoutLastStatement() {
		Security etf = etf().stated("2023-12-31", 8, 120).stated("2025-12-31", 15, 150).trade("2026-05-06", -6, 150);
		assertEquals("2023 until 2026-05-06: 0 1830 900 0 1350 = 420", total("2026-12-31", etf));
		assertEquals("2023 until 2026-05-06: 0 1830 900 0 1350 = 420", total("2027-01-01", etf));
		// Nor does a year in which only units came by a split make it unknown.
		assertEquals("2023 until 2025-12-31: 0 1830 0 0 2250 = 420", total("2026-03-01", etf().stated("2025-12-31", 15, 150).split("2026-02-16", 15)));
	}

	/** The purchases of the plan, and 6 of them sold: the 3 of the first and 3 of the second. */
	public void testLots() {
		assertEquals("""
			2023-03-01 3.00 of 3.00 for 300.00
			2023-09-01 5.00 of 5.00 for 550.00
			2025-05-01 7.00 of 7.00 for 980.00""", lots("ETF", etf()));
		assertEquals("""
			2023-09-01 2.00 of 5.00 for 220.00
			2025-05-01 7.00 of 7.00 for 980.00
			sold 2026-03-02 6.00: 900.00 - 630.00 = 270.00""", lots("ETF", etf().trade("2026-03-02", -6, 150)));
	}

	/** The fees make a purchase dearer and a sale worse. */
	public void testLotsWithFees() {
		assertEquals("""
			2024-01-02 5.00 of 10.00 for 502.50
			sold 2024-03-01 5.00: 595.00 - 502.50 = 92.50""", lots("A", new Security("A").trade("2024-01-02", 10, 100, 5).trade("2024-03-01", -5, 120, 5)));
	}

	/** Nobody knows what the units had cost that were there before: a sale of them has no gain. */
	public void testLotsWithUnknownCost() {
		assertEquals("""
			2024-06-30 5.00 of 10.00 for NaN
			2024-07-01 5.00 of 5.00 for 600.00
			sold 2024-08-01 5.00: 650.00 - NaN = NaN""",
			lots("A", new Security("A").stated("2024-06-30", 10, 100).trade("2024-07-01", 5, 120).trade("2024-08-01", -5, 130)));
	}

	/** What came in an exchange has the purchases of what was given, whichever security comes first. */
	public void testLotsOfExchange() {
		Security out = new Security("Old").trade("2024-01-02", 20, 50).trade("2024-02-01", 10, 60).transfer("2024-07-01", -30);
		Security in = new Security("New").trade("2024-03-01", 1, 100).transfer("2024-07-03", 15);
		in.exchange(out);
		String expected = """
			2024-01-02 10.00 of 10.00 for 1000.00
			2024-02-01 5.00 of 5.00 for 600.00
			2024-03-01 1.00 of 1.00 for 100.00""";
		assertEquals(expected, lots("New", in, out));
		assertEquals(expected, lots("New", out, in));
		assertEquals("", lots("Old", in, out));
	}

	/** One became the other and back: each waits for the other. */
	public void testLotsOfExchangeAndBack() {
		Security first = new Security("A").trade("2024-01-02", 20, 50).transfer("2024-03-01", -20);
		Security second = new Security("B").transfer("2024-03-01", 10);
		second.exchange(first);
		second.transfer("2024-05-02", -10);
		first.transfer("2024-05-02", 20);
		first.exchange(second);
		assertEquals("2024-01-02 20.00 of 20.00 for 1000.00", lots("A", second, first));
	}

	/**
	 * Two ways to the same number, for any portfolio: the gains of the years add up to that of all time, and this is what the sales have brought, what the
	 * units still there are worth more than they cost, and the income.
	 */
	public void testYearsSalesAndHoldingAgree() {
		for (int seed = 0; seed < 300; seed++) {
			Random random = new Random(seed);
			Security[] securities = new Security[1 + random.nextInt(3)];
			double income = 0;
			double value = 0;
			for (int n = 0; n < securities.length; n++) {
				Security security = new Security("S" + n);
				securities[n] = security;
				int held = 0;
				int price = 50;
				for (int year = 2021; year <= 2024; year++) {
					for (int month = 1; month <= 11; month += 1 + random.nextInt(4)) {
						String day = String.format(Locale.ROOT, "%d-%02d-%02d", Integer.valueOf(year), Integer.valueOf(month), Integer.valueOf(1 + random.nextInt(28)));
						price = Math.max(5, price + random.nextInt(21) - 10);
						int kind = random.nextInt(5);
						if (held == 0 || kind < 2) {
							int bought = 1 + random.nextInt(9);
							security.trade(day, bought, price, random.nextInt(5));
							held += bought;
						} else if (kind == 2) {
							int sold = 1 + random.nextInt(held);
							security.trade(day, -sold, price, random.nextInt(5));
							held -= sold;
						} else if (kind == 3) {
							security.split(day, held);
							held *= 2;
							price = Math.max(5, price / 2);
						} else {
							security.income(day, 7);
							income += 7;
						}
					}
					security.stated(year + "-12-31", held, price);
				}
				value += held * price;
			}
			LocalDate today = LocalDate.parse("2025-01-15");
			long years = YearlyGains.years(all(securities), today).stream().filter(year -> year.year() < 2025).mapToLong(year -> year.gain().longValue()).sum();
			double lots = SecurityLots.of(all(securities)).values().stream().mapToDouble(own -> own.disposals().stream().mapToDouble(sale -> sale.gain()).sum() - own.costBasis()).sum();
			assertEquals("Seed " + seed, income + value + lots, years / 100.0, 0.05);
		}
	}

}
