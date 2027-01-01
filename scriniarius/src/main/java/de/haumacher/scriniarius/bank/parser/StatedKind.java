/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import de.haumacher.scriniarius.bank.parser.PrintedLines.Cell;
import de.haumacher.scriniarius.bank.parser.PrintedLines.Line;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;

/**
 * What a settlement says itself about what has happened, in the words German and English have for it.
 *
 * <p>
 * A written parser is made for documents of one kind, and the signs of all amounts follow from this kind. Whether a document is of this
 * kind nobody knows but the document: a bank prints a purchase and a sale below the same title, with the same labels. So what it says is
 * compared with the kind, for each settlement by itself. One that says something else, two things at once or nothing is not booked.
 * </p>
 *
 * <p>
 * Only words anybody uses for buying, selling, receiving an income and cancelling are known here, no titles of the forms of a bank. They
 * count where they are printed apart, as in a title or beside a label: in a sentence, a bank explains what may happen. A title in larger
 * letters counts more than the rest of the page.
 * </p>
 */
final class StatedKind {

	/** What happens with the money and the units. */
	private enum Event {

		PURCHASE("a purchase"), SALE("a sale"), INCOME("an income"), TAX("a tax without an income");

		private final String _name;

		Event(String name) {
			_name = name;
		}

		@Override
		public String toString() {
			return _name;
		}
	}

	/**
	 * What is wrong with what a settlement says.
	 *
	 * @param problem
	 *        For the author of the parser. It may quote the document.
	 * @param isOther
	 *        Whether the settlement clearly is something else, so that the parser is not one for it.
	 */
	record Objection(String problem, boolean isOther) {
		// Pure data.
	}

	/** What may follow the word for a transaction in the name of a document. */
	private static final String DOCUMENT = "(?:s?(?:abrechnung|abwicklung|anzeige|auftrag|beleg|best\u00e4tigung|buchung|gutschrift|mitteilung|order|zahlung)(?:en)?)?";

	private static final Pattern PURCHASE = word("(?!ein|vor|r\u00fcck)\\p{L}*(?<!ver|r\u00fcck|ein|vor)(?:kauf|k\u00e4ufe)" + DOCUMENT + "|gekauft|erwerb|zeichnung|purchases?|purchased|buy|bought|subscription");

	private static final Pattern SALE = word("\\p{L}*(?:verkauf|verk\u00e4ufe|r\u00fcckkauf|r\u00fcckk\u00e4ufe)" + DOCUMENT
		+ "|verkauft|ver\u00e4u\u00dferung|(?:anteil)?r\u00fcck(?:gabe|nahme|zahlung)" + DOCUMENT + "|tilgung|sales?|sell|sold|redemption|redeemed|repayment");

	/** An income that is the reason of a document. */
	private static final Pattern INCOME = word("\\p{L}*dividenden?" + DOCUMENT + "|\\p{L}*aussch\u00fcttung(?:en)?" + DOCUMENT
		+ "|(?:ertr\u00e4gnis|ertrag|ertr\u00e4ge|zins|kupon|coupon)(?:s|en)?(?:abrechnung|aussch\u00fcttung|gutschrift|mitteilung|zahlung)(?:en)?|dividends?|distributions?");

	/** The same words also name a part of a price, as the interest a buyer pays. */
	private static final Pattern WEAK_INCOME = word("ertrag|ertr\u00e4ge|ertr\u00e4gnisse?|zinsen|zinsertrag|zinsertr\u00e4ge|kupons?|coupons?|interest|income");

	private static final Pattern TAX = word("vorabpauschalen?" + DOCUMENT + "|advance (?:lump[- ]sum )?tax(?:ation)?");

	/** The first half of two words with the same end. */
	private static final Pattern BUY_AND = Pattern.compile("(?i)(?<!\\p{L})an-\\s*(?:/|&|und|oder|u\\.)");

	private static final Pattern CANCELLED = Pattern.compile("(?i)(?<!\\p{L})(?:storno(?!geb\u00fchr|entgelt|kosten|frist)\\p{L}*|stornier(?:t|te|ten|ung|ungen)|cancell?ed|cancellations?|reversals?|reversed)(?!\\p{L})",
		Pattern.UNICODE_CASE);

	/** A sentence that tells what was done. */
	private static final Pattern WAS_CANCELLED = Pattern.compile("(?i)(?<!\\p{L})(?:storniert|stornieren wir|cancell?ed|reversed)(?!\\p{L})", Pattern.UNICODE_CASE);

	/** What says that something has not happened or only may. */
	private static final Pattern NOT_DONE = Pattern.compile("(?i)(?<!\\p{L})(?:nicht|kein\\p{L}*|ohne|kann|k\u00f6nnen|k\u00f6nnte\\p{L}*|darf|d\u00fcrfen|m\u00f6glich|wenn|falls|sofern|sollte\\p{L}*|bis|not?|without|may|can|cannot|could|if|unless|until)(?!\\p{L})",
		Pattern.UNICODE_CASE);

	private static final Pattern SENTENCES = Pattern.compile("(?<=[.!?])\\s+(?=\\p{Lu})");

	/** Units that come, by themselves or for a credit. */
	private static final Pattern IN = word("(?:depot)?(?:eingang|zugang|einbuchung|einlieferung|zubuchung|zuteilung|gutschrift)|eingebucht|eingeliefert|zugeteilt|gutgeschrieben|erhalten|gunsten|deposit|deposited|received|receipt|incoming|credit|credited");

	private static final Pattern OUT = word("(?:depot)?(?:ausgang|abgang|ausbuchung|auslieferung|abbuchung|belastung)|ausgebucht|ausgeliefert|abgebucht|belastet|lasten|withdrawal|withdrawn|delivered|outgoing|debit|debited");

	/** The customer pays. */
	private static final Pattern PAID = word("zu(?: ihren| deinen| unseren)? lasten|belastung|belastet|belasten|debit|debited");

	private static final Pattern RECEIVED = word("zu(?: ihren| deinen| unseren)? gunsten|gutschrift|gutgeschrieben|credit|credited");

	/** How much larger the letters of a title are than those of the text. */
	private static final double LARGER = 1.15;

	private static final int MAX_QUOTED = 60;

	private final DocumentKind _kind;

	/** The names of the securities: one may have any word. */
	private final Collection<String> _names;

	/** The texts that are printed apart and say what has happened. */
	private final List<String> _said = new ArrayList<>();

	private StatedKind(DocumentKind kind, Collection<String> names) {
		_kind = kind;
		_names = names.stream().filter(Objects::nonNull).map(StatedKind::normalized).filter(name -> !name.isEmpty()).toList();
	}

	private static Pattern word(String words) {
		return Pattern.compile("(?<!\\p{L})(?:" + words + ")(?!\\p{L})", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	}

	/**
	 * Compares the settlement with the kind it was taken for.
	 *
	 * @param document
	 *        The whole document.
	 * @param part
	 *        What is printed for this settlement, <code>null</code> if the document has only one.
	 * @param parts
	 *        What is printed for all of them.
	 * @param place
	 *        A text of the document that says it, by the script, <code>null</code> if it gives none.
	 * @param names
	 *        The names of the securities.
	 * @return <code>null</code> if the settlement is of this kind.
	 */
	static Objection objection(DocumentKind kind, PrintedLines document, PrintedLines part, Collection<PrintedLines> parts, String place, Collection<String> names) {
		StatedKind stated = new StatedKind(kind, names);
		Set<Line> inner = Collections.newSetFromMap(new IdentityHashMap<>());
		parts.forEach(other -> inner.addAll(other.lines()));
		Predicate<Line> isCommon = line -> !inner.contains(line);
		String cancelled = stated.cancelled(document, isCommon);
		if (cancelled == null && part != null) {
			cancelled = stated.cancelled(part, line -> true);
		}
		if (cancelled != null) {
			return new Objection("this is a cancellation: '" + quoted(cancelled) + "'. Nothing is booked for it", false);
		}
		Set<Event> own = part == null ? Set.of() : stated.events(part, line -> true, false);
		return stated.compare(own.isEmpty() ? stated.events(document, isCommon, document.isPdf()) : own, place, document);
	}

	/**
	 * What speaks against the kind of a document that was read by a script that says nothing about it: only what is certain.
	 */
	static String contradiction(DocumentKind kind, PrintedLines document, Collection<String> names) {
		Objection objection = kind == DocumentKind.HOLDING_CHANGE ? null : objection(kind, document, null, List.of(), null, names);
		return objection == null || !objection.isOther() && !objection.problem().startsWith("this is") ? null : objection.problem();
	}

	/**
	 * Whether units have come or gone, by a text of the document: a word for it, or a number with a sign.
	 *
	 * @return <code>null</code> if it does not say so, or says both.
	 */
	static Boolean isIn(String text) {
		boolean isIn = IN.matcher(text).find();
		boolean isOut = OUT.matcher(text).find();
		if (isIn || isOut) {
			return isIn && isOut ? null : Boolean.valueOf(isIn);
		}
		List<ValueParsers.Printed> numbers = ValueParsers.printed(text);
		return numbers.size() != 1 || numbers.get(0).mark() == null ? null : Boolean.valueOf(numbers.get(0).value().signum() > 0);
	}

	private Objection compare(Set<Event> said, String place, PrintedLines document) {
		if (_kind == DocumentKind.HOLDING_CHANGE) {
			// What has happened says the movement. Units that were paid are no such thing.
			return said.contains(Event.PURCHASE) || said.contains(Event.SALE) ? other(said) : null;
		}
		Event expected = switch (_kind) {
			case PURCHASE -> Event.PURCHASE;
			case SALE -> Event.SALE;
			case ADVANCE_TAX -> Event.TAX;
			default -> Event.INCOME;
		};
		if (said.size() == 1 && !said.contains(expected)) {
			return other(said);
		}
		if (place != null) {
			Set<Event> there = events(place);
			return there.equals(Set.of(expected)) ? null
				: new Objection("'" + quoted(place) + "' " + (there.isEmpty() ? "does not say what has happened" : "says " + list(there)) + ", but " + expected + " is expected", false);
		}
		if (said.size() == 1) {
			return null;
		}
		if (said.isEmpty() && expected == Event.PURCHASE && isPaid(document)) {
			return null;
		}
		return new Objection("the document has to say that it is " + expected + ", but "
			+ (said.isEmpty() ? "no title and no text beside a label does" : "it also says " + list(said.stream().filter(event -> event != expected).collect(Collectors.toSet())) + " (" + texts() + ")")
			+ ". Add the line transaction: with the function that gives the printed text that says it", false);
	}

	private Objection other(Set<Event> said) {
		return new Objection("this is no " + _kind.scriptName() + ", the document says " + list(said) + ": " + texts(), true);
	}

	private String texts() {
		return _said.stream().distinct().limit(4).map(text -> "'" + quoted(text) + "'").collect(Collectors.joining(", "));
	}

	private static String list(Set<Event> events) {
		return events.stream().sorted().map(Event::toString).collect(Collectors.joining(" and "));
	}

	/** Whether the money goes, by the words for it. They are in sentences, too. */
	private static boolean isPaid(PrintedLines document) {
		String text = document.lines().stream().map(Line::text).collect(Collectors.joining("\n"));
		return PAID.matcher(text).find() && !RECEIVED.matcher(text).find();
	}

	// The words

	/** What the texts say that are printed apart: those in larger letters, or else all. */
	private Set<Event> events(PrintedLines lines, Predicate<Line> isIncluded, boolean hasTitles) {
		double height = hasTitles ? usual(lines.lines()) * LARGER : Double.MAX_VALUE;
		Set<Event> titles = EnumSet.noneOf(Event.class);
		Set<Event> others = EnumSet.noneOf(Event.class);
		List<String> ofTitles = new ArrayList<>();
		lines.texts(isIncluded, (cell, sentence) -> {
			String text = sentence == null ? withoutNames(cell.text()) : "";
			Set<Event> events = events(text);
			if (events.size() != 1) {
				// Two of them are a choice, and not what was chosen.
				return;
			}
			boolean isTitle = cell.parts().get(0).h() >= height;
			(isTitle ? titles : others).addAll(events);
			(isTitle ? ofTitles : _said).add(text);
		});
		if (!titles.isEmpty()) {
			_said.clear();
			_said.addAll(ofTitles);
			return titles;
		}
		if (_kind != DocumentKind.ADVANCE_TAX) {
			// Each fund has such a tax at some time, and a bank also tells how much it was.
			others.remove(Event.TAX);
		} else if (others.contains(Event.TAX)) {
			// It is due since the income of the year was too low.
			others.remove(Event.INCOME);
		}
		return others;
	}

	private Set<Event> events(String text) {
		Set<Event> result = EnumSet.noneOf(Event.class);
		boolean isTrade = _kind == DocumentKind.PURCHASE || _kind == DocumentKind.SALE || _kind == DocumentKind.HOLDING_CHANGE;
		if (PURCHASE.matcher(text).find() || BUY_AND.matcher(text).find()) {
			result.add(Event.PURCHASE);
		}
		if (SALE.matcher(text).find()) {
			result.add(Event.SALE);
		}
		if (INCOME.matcher(text).find() || !isTrade && WEAK_INCOME.matcher(text).find()) {
			result.add(Event.INCOME);
		}
		if (TAX.matcher(text).find()) {
			result.add(Event.TAX);
		}
		return result;
	}

	/** The height most letters have. */
	private static float usual(List<Line> lines) {
		Map<Float, Integer> letters = new TreeMap<>();
		lines.forEach(line -> line.cells().forEach(cell -> letters.merge(Float.valueOf(cell.parts().get(0).h()), Integer.valueOf(cell.text().length()), Integer::sum)));
		return letters.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(Float.valueOf(1)).floatValue();
	}

	/** The text that says that what was settled before is taken back, <code>null</code> if none does. */
	private String cancelled(PrintedLines lines, Predicate<Line> isIncluded) {
		String[] result = new String[1];
		lines.texts(isIncluded, (cell, sentence) -> {
			if (result[0] == null) {
				result[0] = (sentence == null ? Stream.of(withoutNames(cell.text())) : SENTENCES.splitAsStream(sentence))
					.filter(text -> (sentence == null ? CANCELLED : WAS_CANCELLED).matcher(text).find() && !NOT_DONE.matcher(text).find()).findFirst().orElse(null);
			}
		});
		return result[0];
	}

	/** The text without the names of the securities. A part of a long name is one, too. */
	private String withoutNames(String text) {
		String result = text.strip();
		for (String name : _names) {
			String printed = normalized(result);
			if (name.equals(printed) || printed.contains(" ") && name.contains(printed)) {
				return "";
			}
			int begin = result.toLowerCase(Locale.ROOT).indexOf(name);
			if (begin >= 0) {
				result = (result.substring(0, begin) + " " + result.substring(begin + name.length())).strip();
			}
		}
		return result;
	}

	private static String normalized(String text) {
		return text.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").strip();
	}

	private static String quoted(String text) {
		String line = text.replaceAll("\\s+", " ");
		return line.length() <= MAX_QUOTED ? line : line.substring(0, MAX_QUOTED) + "\u2026";
	}

}
