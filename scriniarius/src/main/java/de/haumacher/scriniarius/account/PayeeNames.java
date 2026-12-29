/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Compares the name of a correspondent with the payee of a payment, and proposes a name for a payee.
 *
 * <p>
 * A name fits if it occurs in the payee as whole words. Case, accents and punctuation do not matter, and neither does the
 * legal form at the end of the name: letters are signed "Musterstrom GmbH", payments go to "MUSTERSTROM". Some banks cut the
 * payee: one of at least {@link #MIN_CUT} characters may also end within a word of the name.
 * </p>
 */
final class PayeeNames {

	/** How many letters a proposed name has at least. */
	static final int MIN_LETTERS = 3;

	/** The length from which on a payee may have been cut by the bank. */
	static final int MIN_CUT = 20;

	/** How many letters of a name a payee must have if it was cut. */
	private static final int MIN_CUT_LETTERS = 12;

	/** What separates the name from the branch, the shop from the payment service. */
	private static final Pattern SEPARATOR = Pattern.compile("[/*|;]+");

	private static final String CUT = "\n";

	private static final Set<String> LEGAL_FORMS = Set.of("GMBH", "GGMBH", "MBH", "AG", "KG", "KGAA", "OHG", "GBR", "UG", "HAFTUNGSBESCHRAENKT", "SE", "EG",
		"EK", "EKFM", "EKFR", "EV", "VVAG", "SARL", "SRL", "SA", "SAS", "SCA", "BV", "NV", "LTD", "LIMITED", "LLC", "INC", "PLC", "CORP");

	/** What stands before the name: how it was paid, and through whom. */
	private static final Set<String> BEFORE = Set.of("KARTENZAHLUNG", "KARTENUMSATZ", "KAUFUMSATZ", "GIROCARD", "DEBITKARTE", "KREDITKARTE", "KARTE", "VISA",
		"MASTERCARD", "MAESTRO", "EC", "ELV", "POS", "SEPA", "LASTSCHRIFT", "PAYPAL", "SUMUP", "ZETTLE", "KLARNA", "AN", "VON", "BEI", "FIRMA");

	/** What stands behind the name on the texts of terminals. */
	private static final Set<String> AFTER = Set.of("SAGT", "DANKE", "DANKT", "VIELEN", "DANK", "FIL", "FILIALE", "TERMINAL", "TID", "NR", "KARTENZAHLUNG",
		"GIROCARD", "KAUFUMSATZ", "ZWEIGNIEDERLASSUNG", "NIEDERLASSUNG");

	private static final Set<String> COUNTRIES = Set.of("DE", "DEU", "GER", "GERMANY", "DEUTSCHLAND");

	private static final Set<String> CITIES = Set.of("AACHEN", "AUGSBURG", "BERLIN", "BIELEFELD", "BOCHUM", "BONN", "BRAUNSCHWEIG", "BREMEN", "CHEMNITZ",
		"DARMSTADT", "DORTMUND", "DRESDEN", "DUISBURG", "DUESSELDORF", "ERFURT", "ERLANGEN", "ESSEN", "FRANKFURT", "FRANKFURT AM MAIN", "FRANKFURT MAIN",
		"FREIBURG", "FUERTH", "GOETTINGEN", "HAGEN", "HALLE", "HAMBURG", "HAMM", "HANNOVER", "HEIDELBERG", "HEILBRONN", "HILDESHEIM", "INGOLSTADT", "JENA",
		"KARLSRUHE", "KASSEL", "KIEL", "KOBLENZ", "KOELN", "KREFELD", "LEIPZIG", "LEVERKUSEN", "LUDWIGSHAFEN", "LUEBECK", "MAGDEBURG", "MAINZ", "MANNHEIM",
		"MOENCHENGLADBACH", "MUENCHEN", "MUENSTER", "NUERNBERG", "OBERHAUSEN", "OFFENBACH", "OLDENBURG", "OSNABRUECK", "PADERBORN", "PFORZHEIM", "POTSDAM",
		"REGENSBURG", "REUTLINGEN", "ROSTOCK", "SAARBRUECKEN", "SCHWERIN", "SIEGEN", "STUTTGART", "TRIER", "TUEBINGEN", "ULM", "WIESBADEN", "WOLFSBURG",
		"WUERZBURG", "WUPPERTAL");

	/** Of these, there is one in each city: it belongs to the name. */
	private static final Set<String> OF_A_CITY = Set.of("STADT", "STADTWERKE", "STADTKASSE", "STADTVERWALTUNG", "LANDESHAUPTSTADT", "HANSESTADT", "GEMEINDE",
		"LANDKREIS", "FINANZAMT", "BEZIRKSAMT", "AMTSGERICHT", "VOLKSBANK", "SPARKASSE", "SPARDA", "UNIVERSITAET", "HOCHSCHULE", "KLINIKUM", "VERKEHRSBETRIEBE",
		"WASSERWERKE", "VOLKSHOCHSCHULE", "VHS", "ZOO", "THEATER", "MESSE", "FLUGHAFEN", "STUDENTENWERK", "MIETERVEREIN");

	/** What says only what sort of company it is. */
	private static final Set<String> SORTS = Set.of("VERSICHERUNG", "VERSICHERUNGEN", "VERSICHERUNGSGESELLSCHAFT", "KRANKENVERSICHERUNG", "LEBENSVERSICHERUNG",
		"INSURANCE", "GESELLSCHAFT");

	private PayeeNames() {
		// Static functions only.
	}

	/** The words of a text as they are compared. */
	static List<String> words(String text) {
		List<String> result = new ArrayList<>();
		if (text == null) {
			return result;
		}
		// Not at the dots above a letter that are written as a character of their own.
		for (String word : text.split("[^\\p{L}\\p{N}\\p{M}]+")) {
			String normal = BookingTexts.normalize(word);
			if (!normal.isEmpty()) {
				result.add(normal);
			}
		}
		return result;
	}

	/**
	 * A name to look for.
	 *
	 * @param atStart
	 *        Whether the payee has to begin with it: of "Muster AG", only "Muster" is left without the legal form, which is
	 *        also the family name of somebody else.
	 */
	record Name(List<String> words, boolean atStart) {
		// Pure value.
	}

	/** What a payee has to have to be the correspondent with this name. */
	static Name name(String name) {
		List<String> words = wordsOfName(name);
		return new Name(words, words.size() == 1 && words(name).size() > 1);
	}

	/** The words of the name without its legal form. */
	private static List<String> wordsOfName(String name) {
		List<String> words = words(name);
		int end = words.size();
		while (end > 0 && (LEGAL_FORMS.contains(words.get(end - 1)) || end > 1 && words.get(end - 1).equals("CO"))) {
			end--;
		}
		return letters(words.subList(0, end)) >= MIN_LETTERS ? words.subList(0, end) : words;
	}

	/**
	 * Whether the name occurs in the payee.
	 *
	 * @param searched
	 *        The {@link #name(String)}.
	 * @param payee
	 *        The {@link #words(String)} of the payee.
	 * @param isCut
	 *        Whether the payee {@link #mayBeCut(String) may be cut}.
	 */
	static boolean occurs(Name searched, List<String> payee, boolean isCut) {
		List<String> name = searched.words();
		if (name.isEmpty()) {
			return false;
		}
		for (int start = 0; start < payee.size(); start++) {
			if (searched.atStart() && start > 0 && !BEFORE.contains(payee.get(start - 1))) {
				return false;
			}
			int length = Math.min(name.size(), payee.size() - start);
			int same = 0;
			while (same < length && payee.get(start + same).equals(name.get(same))) {
				same++;
			}
			if (same == name.size()) {
				return true;
			}
			if (isCut && start + same == payee.size() - 1 && name.get(same).startsWith(payee.get(start + same))
				&& letters(payee.subList(start, payee.size())) >= MIN_CUT_LETTERS) {
				return true;
			}
		}
		return false;
	}

	static boolean occurs(String name, String payee) {
		return occurs(name(name), words(payee), mayBeCut(payee));
	}

	static boolean mayBeCut(String payee) {
		return payee != null && payee.strip().length() >= MIN_CUT;
	}

	/** Whether both are the same name. */
	static boolean isSame(String name, String other) {
		return wordsOfName(name).equals(wordsOfName(other));
	}

	/** The name without its legal form and without the sort of company at its end, as it is called in short: "Musterschutz". */
	static String shortName(String name) {
		List<String> tokens = new ArrayList<>(List.of(name.strip().split("\\s+")));
		while (tokens.size() > 1) {
			List<String> last = words(tokens.get(tokens.size() - 1));
			if (!last.stream().allMatch(word -> LEGAL_FORMS.contains(word) || SORTS.contains(word))) {
				break;
			}
			tokens.remove(tokens.size() - 1);
		}
		return String.join(" ", tokens);
	}

	/** How many letters and digits the name has to be compared by. */
	static int letters(String name) {
		return letters(words(name));
	}

	/** Whether a name has too few letters to be compared by it alone. */
	static boolean isShort(Name name) {
		return letters(name.words()) < MIN_LETTERS;
	}

	private static int letters(List<String> words) {
		return words.stream().mapToInt(String::length).sum();
	}

	/**
	 * The name that is common to all payments to the payee: that of a known correspondent, or else the payee without what
	 * differs from one payment to the next, such as branches, cities and the texts of terminals, and without its legal form
	 * unless only one word is left.
	 *
	 * @param known
	 *        The names of each correspondent, the one it is called by first.
	 * @return <code>null</code> if the payee has not even {@link #MIN_LETTERS} letters.
	 */
	static String propose(String payee, Collection<List<String>> known) {
		if (letters(payee) < MIN_LETTERS) {
			return null;
		}
		List<String> words = words(payee);
		String best = null;
		int most = MIN_LETTERS - 1;
		for (List<String> names : known) {
			for (String name : names) {
				List<String> wanted = wordsOfName(name);
				if (letters(wanted) > most && occurs(name(name), words, mayBeCut(payee))) {
					most = letters(wanted);
					best = names.get(0);
				}
			}
		}
		return best == null ? common(payee) : best;
	}

	private static String common(String payee) {
		List<String> tokens = List.of(SEPARATOR.matcher(payee.strip().replaceAll("\\s+", " ")).replaceAll(" \n ").split("[ \\t\\u00a0]+"));
		List<String> name = new ArrayList<>();
		for (String token : tokens) {
			String word = BookingTexts.normalize(token);
			if (token.equals(CUT) || isNumber(token, word) || AFTER.contains(word)) {
				if (!name.isEmpty()) {
					break;
				}
			} else if (LEGAL_FORMS.contains(BookingTexts.normalize(token.replaceFirst("-.*", ""))) && letters(String.join(" ", name)) >= MIN_LETTERS) {
				if (name.size() == 1) {
					// One word alone says little.
					name.add(token);
				}
				break;
			} else if (word.isEmpty() ? !name.isEmpty() : !name.isEmpty() || !BEFORE.contains(word)) {
				name.add(token);
			}
		}
		withoutPlace(name);
		String result = trim(String.join(" ", name));
		return letters(result) >= MIN_LETTERS ? result : beginning(payee);
	}

	/** Whether the word tells one payment from the next. That of a name such as "3M", "1&1" or "Shop24" does not. */
	private static boolean isNumber(String token, String word) {
		return word.chars().anyMatch(Character::isDigit) && !token.contains("&") && !token.matches("\\p{L}{3,}\\d.*")
			&& (word.length() > MIN_LETTERS || word.chars().allMatch(Character::isDigit));
	}

	private static void withoutPlace(List<String> name) {
		boolean found = true;
		while (found) {
			found = false;
			for (int length = Math.min(3, name.size() - 1); length > 0 && !found; length--) {
				List<String> before = name.subList(0, name.size() - length);
				String place = String.join(" ", words(String.join(" ", name.subList(name.size() - length, name.size()))));
				boolean isPlace = place.isEmpty() || COUNTRIES.contains(place)
					|| CITIES.contains(place) && !OF_A_CITY.contains(BookingTexts.normalize(before.get(before.size() - 1)));
				if (isPlace && letters(String.join(" ", before)) >= MIN_LETTERS) {
					name.subList(before.size(), name.size()).clear();
					found = true;
				}
			}
		}
	}

	private static String trim(String text) {
		return text.replaceAll("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N})]+$", "");
	}

	/** The first words of the payee that have enough letters. */
	private static String beginning(String payee) {
		StringBuilder result = new StringBuilder();
		for (String token : payee.strip().split("\\s+")) {
			result.append(result.isEmpty() ? "" : " ").append(token);
			if (letters(result.toString()) >= MIN_LETTERS) {
				break;
			}
		}
		return result.toString();
	}

}
