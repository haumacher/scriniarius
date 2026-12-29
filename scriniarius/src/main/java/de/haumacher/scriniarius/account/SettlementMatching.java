/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.haumacher.scriniarius.bank.parser.ValueParsers;

/**
 * Decides which line of a bank account is the money of the settlement of a security.
 *
 * <p>
 * Both have the same amount to the cent, and the line is not far from the day the settlement says the money moves. What the line
 * says decides then: one that names the security is better than one that only looks like one of securities, and that is better than
 * any other, which is never taken without asking; nor is one a person has already said something else about. Of two that fit equally well, the one of the very day wins. Where that leaves a
 * choice that makes a difference, nothing is guessed ({@link HandMatching}).
 * </p>
 */
final class SettlementMatching {

	/** How many days a line may be away from the day of the settlement: weekends, holidays, another bank. */
	static final int MAX_DAYS = 5;

	private static final Pattern ISIN = Pattern.compile("(?<![A-Z0-9])[A-Z]{2}[A-Z0-9]{9}[0-9](?![A-Z0-9])");

	/** What lines about securities say, whichever bank writes them. */
	private static final Pattern OF_SECURITIES = Pattern.compile(
		"WERTPAPIER|\\bWP\\b|DEPOT|\\bORDER|SPARPLAN|DIVIDENDE|AUSSCH(Ü|UE)TTUNG|KUPON|ERTR(Ä|AE)GNIS|\\bISIN\\b|\\bWKN\\b|SECURIT|DIVIDEND|\\bCOUPON|\\bSHARES?\\b");

	/** What names of securities have in common. */
	private static final Set<String> COMMON = Set.of("INC", "CORP", "PLC", "LTD", "ETF", "UCITS", "FONDS", "FUND", "ACC", "DIST", "THE", "EUR", "USD");

	/** What names the class of the security. What follows is not found in the line of an account. */
	private static final Set<String> CLASSES = Set.of("REG", "REGISTERED", "SHARES", "INHABER", "INH", "BEARER", "NAMENS", "VORZUGS", "VORZUGSAKTIEN", "STAMMAKTIEN", "STAMM",
		"AKTIE", "AKTIEN", "ANTEILE", "AANDELEN", "ACTIONS");

	private static final int NAMED = 0;

	private static final int ABOUT_SECURITIES = 2;

	/** From here on, a line is only a choice for a person. */
	private static final int ASKED = 4;

	private SettlementMatching() {
		// Static utility.
	}

	/**
	 * A settlement that waits for its money.
	 *
	 * @param from
	 *        The day of the trade, the first one the money can move.
	 * @param day
	 *        The day the money is to move.
	 * @param reference
	 *        The number of the order, if stated.
	 */
	record Settlement(long cents, LocalDate from, LocalDate day, String isin, String wkn, String name, String reference, String bank) {

		private String identity() {
			return cents + "/" + day + "/" + isin + "/" + wkn + "/" + name;
		}

	}

	/**
	 * A line of the account.
	 *
	 * @param party
	 *        Who was paid or has paid, as the bank writes it.
	 * @param text
	 *        All else it says.
	 * @param isOpen
	 *        Whether nobody has said yet what it is for.
	 */
	record Money(long cents, LocalDate day, String party, String text, boolean isOpen) {

		private String identity() {
			return cents + "/" + day + "/" + BookingTexts.normalize(party) + "/" + BookingTexts.normalize(text) + "/" + isOpen;
		}

	}

	/**
	 * What was decided for a settlement.
	 *
	 * @param line
	 *        The index of its line, or a negative number.
	 * @param choices
	 *        The lines a person has to choose from, if several are possible or the only one does not look like it.
	 */
	record Decision(int line, List<Integer> choices) {
		// Pure value.
	}

	/** Decides all settlements of an account together: a line is that of one only. */
	static List<Decision> decide(List<Settlement> settlements, List<Money> lines) {
		int[][] ranks = new int[settlements.size()][lines.size()];
		int[][] clear = new int[settlements.size()][lines.size()];
		for (int n = 0; n < settlements.size(); n++) {
			for (int m = 0; m < lines.size(); m++) {
				ranks[n][m] = rank(settlements.get(n), lines.get(m));
				clear[n][m] = ranks[n][m] < ASKED ? ranks[n][m] : -1;
			}
		}
		int[] decided = HandMatching.assign(settlements.stream().map(Settlement::identity).toList(), lines.stream().map(Money::identity).toList(), clear);
		Set<Integer> taken = new LinkedHashSet<>();
		Arrays.stream(decided).filter(line -> line >= 0).forEach(line -> taken.add(Integer.valueOf(line)));
		List<Decision> result = new ArrayList<>();
		for (int n = 0; n < decided.length; n++) {
			List<Integer> choices = new ArrayList<>();
			for (int m = 0; decided[n] < 0 && m < lines.size(); m++) {
				boolean isPossible = decided[n] == LineMatching.UNDECIDED ? clear[n][m] >= 0 : ranks[n][m] >= 0;
				if (isPossible && !taken.contains(Integer.valueOf(m))) {
					choices.add(Integer.valueOf(m));
				}
			}
			result.add(new Decision(decided[n] >= 0 ? decided[n] : -1, choices));
		}
		return result;
	}

	private static int rank(Settlement settlement, Money line) {
		if (settlement.cents() != line.cents() || line.day() == null || line.day().isBefore(settlement.from())
			|| Math.abs(line.day().toEpochDay() - settlement.day().toEpochDay()) > MAX_DAYS) {
			return -1;
		}
		String text = ((line.party() == null ? "" : line.party()) + "\n" + (line.text() == null ? "" : line.text())).toUpperCase(Locale.ROOT);
		int day = line.day().equals(settlement.day()) ? 0 : 1;
		if (names(settlement, text)) {
			return (line.isOpen() ? NAMED : ASKED) + day;
		}
		if (namesOther(settlement, text)) {
			return -1;
		}
		if (OF_SECURITIES.matcher(text).find() || hasWord(text, settlement.bank()) || line.party() == null || line.party().isBlank()) {
			return (line.isOpen() ? ABOUT_SECURITIES : ASKED) + day;
		}
		return line.isOpen() ? ASKED + day : -1;
	}

	private static boolean names(Settlement settlement, String text) {
		return hasWord(text, settlement.isin()) || hasWord(text, settlement.wkn()) || hasWord(text, settlement.reference()) || hasName(text, settlement.name());
	}

	private static boolean namesOther(Settlement settlement, String text) {
		Matcher matcher = ISIN.matcher(text);
		while (matcher.find()) {
			if (ValueParsers.isinValid(matcher.group()) && !matcher.group().equals(settlement.isin())) {
				return true;
			}
		}
		return false;
	}

	/** Whether the text in capitals has the word, which is none of less than three letters. */
	static boolean hasWord(String text, String word) {
		String searched = word == null ? "" : word.strip().toUpperCase(Locale.ROOT);
		return searched.length() >= 3 && Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(searched) + "(?![\\p{L}\\p{N}])").matcher(text).find();
	}

	/** Banks cut names and write them differently: the first two words that tell the security from others have to be there. */
	private static boolean hasName(String text, String name) {
		List<String> words = Arrays.stream((name == null ? "" : name).toUpperCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
			.takeWhile(word -> !CLASSES.contains(word)).filter(word -> word.length() >= 3 && !COMMON.contains(word)).limit(2).toList();
		return !words.isEmpty() && words.stream().allMatch(word -> hasWord(text, word));
	}

}
