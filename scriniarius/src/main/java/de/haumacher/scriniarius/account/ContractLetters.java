/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import de.haumacher.scriniarius.account.PaymentPlan.Due;
import de.haumacher.scriniarius.account.PaymentPlan.Interval;

/**
 * Compares what letters say about contracts with the contracts that are entered: which contract is missing, and which one costs
 * something else or ends. Nothing of it is stored, and what does not matter for the answer is not reported.
 *
 * <p>
 * A letter is about the contract with its partner and its number. If one of the two has no number, it is about the one in whose
 * dossier the letter lies, or about the only one of the partner. With several, nobody can tell, and nothing is said.
 * </p>
 *
 * <p>
 * Of several letters about the same day, the newest one holds. What a person has answered is not asked again when another
 * letter says the same.
 * </p>
 *
 * @param <D>
 *        The type of a document and of a dossier.
 */
final class ContractLetters<D> {

	/** What a person has said about a letter. */
	enum Answer {

		NONE,

		/** What it says is taken over, or not. */
		SETTLED,

		/** There will be no contract. */
		DECLINED

	}

	/**
	 * What a letter says about a contract. Each value but the document, its day and the partner may be <code>null</code>.
	 *
	 * @param day
	 *        The day of the letter.
	 * @param from
	 *        From when on the amount is paid.
	 * @param end
	 *        The last day of the contract.
	 * @param dossiers
	 *        Where the letter lies.
	 */
	record Letter<D>(D document, LocalDate day, D partner, String number, Long cents, String currency, Interval interval, LocalDate from, LocalDate end,
			Collection<D> dossiers, Answer answer) {

		/** Whether it says enough to enter a contract. */
		private boolean isComplete() {
			return cents != null && interval != null;
		}

		private LocalDate begin() {
			return from == null ? day : from;
		}

		private boolean isOpen() {
			return answer == Answer.NONE;
		}

	}

	/** A contract that is entered. The partner and the number may be <code>null</code>. */
	record Contract<D>(D dossier, D partner, String number, String currency, PaymentPlan plan) {
		// Pure value.
	}

	/**
	 * A contract that is not entered.
	 *
	 * @param letter
	 *        The newest letter that says what is to be paid.
	 * @param number
	 *        The number any of the letters names.
	 * @param end
	 *        The end the newest letter that has one states.
	 * @param letters
	 *        All letters about it, the newest first.
	 */
	record Missing<D>(Letter<D> letter, String number, LocalDate end, List<D> letters) {
		// Pure value.
	}

	/**
	 * What changes with a contract.
	 *
	 * @param due
	 *        The first payment with the new amount, <code>null</code> if only the end is new.
	 * @param planned
	 *        What is expected on that day by now, <code>null</code> with <code>due</code>.
	 * @param end
	 *        The new last day, <code>null</code> if it stays.
	 * @param letters
	 *        The letters that say so, the newest first.
	 */
	record Change<D>(Due due, Due planned, LocalDate end, List<D> letters) {
		// Pure value.
	}

	/** The order in which letters hold, the newest first. */
	private static <D> Comparator<Letter<D>> newestFirst() {
		return Comparator.comparing((Letter<D> letter) -> letter.day()).reversed();
	}

	private final List<Letter<D>> _letters;

	private final Map<D, List<Contract<D>>> _byPartner = new LinkedHashMap<>();

	/** The letters about each contract, the newest first. */
	private final Map<Contract<D>, List<Letter<D>>> _about = new LinkedHashMap<>();

	/** The letters about no contract that is entered, the newest first. */
	private final List<Letter<D>> _others = new ArrayList<>();

	/**
	 * Finds out which letter is about which contract.
	 *
	 * @param letters
	 *        The letters, of the same day in the order of their arrival, the last one first.
	 */
	ContractLetters(Collection<Letter<D>> letters, Collection<Contract<D>> contracts) {
		_letters = letters.stream().filter(letter -> letter.partner() != null).sorted(newestFirst()).toList();
		contracts.stream().filter(contract -> contract.partner() != null).forEach(contract -> _byPartner.computeIfAbsent(contract.partner(), x -> new ArrayList<>()).add(contract));
		for (Letter<D> letter : _letters) {
			List<Contract<D>> possible = about(letter);
			if (possible.isEmpty()) {
				_others.add(letter);
			} else if (possible.size() == 1) {
				_about.computeIfAbsent(possible.get(0), x -> new ArrayList<>()).add(letter);
			}
		}
	}

	/** The contract the letter is about, none if it is about one that is not entered, and several if nobody can tell. */
	private List<Contract<D>> about(Letter<D> letter) {
		List<Contract<D>> ofPartner = _byPartner.getOrDefault(letter.partner(), List.of());
		String number = plain(letter.number());
		List<Contract<D>> numbered = number == null ? List.of() : ofPartner.stream().filter(contract -> number.equals(plain(contract.number()))).toList();
		if (numbered.size() == 1) {
			return numbered;
		}
		List<Contract<D>> possible = !numbered.isEmpty() ? numbered : number == null ? ofPartner
			: ofPartner.stream().filter(contract -> plain(contract.number()) == null).toList();
		List<Contract<D>> here = possible.stream().filter(contract -> letter.dossiers().contains(contract.dossier())).toList();
		if (here.size() == 1) {
			return here;
		}
		// A letter of today is not about what has ended long ago, but one about the end may be late.
		return possible.stream().filter(contract -> contract.plan().end() == null || !contract.plan().end().isBefore(letter.begin())
			|| contract.plan().end().equals(letter.end())).toList();
	}

	/** The number without what is written differently in letters and purposes, <code>null</code> without one. */
	static String plain(String number) {
		String result = number == null ? "" : number.replaceAll("[^\\p{L}\\p{N}]", "").toLowerCase(Locale.ROOT);
		return result.isEmpty() ? null : result;
	}

	/** The contract the letter is about, <code>null</code> if there is none or if several are possible. */
	D contract(D document) {
		return _about.entrySet().stream().filter(entry -> entry.getValue().stream().anyMatch(letter -> letter.document().equals(document)))
			.map(entry -> entry.getKey().dossier()).findFirst().orElse(null);
	}

	/** The documents about each contract, by its dossier, the newest first. */
	Map<D, List<D>> about() {
		Map<D, List<D>> result = new LinkedHashMap<>();
		_about.forEach((contract, letters) -> result.put(contract.dossier(), letters.stream().map(Letter::document).toList()));
		return result;
	}

	/**
	 * The contracts letters speak of that are not entered. A contract that is over by today is not worth entering.
	 */
	List<Missing<D>> missing(LocalDate today) {
		Map<D, Map<String, List<Letter<D>>>> byPartner = new LinkedHashMap<>();
		for (Letter<D> letter : _others) {
			byPartner.computeIfAbsent(letter.partner(), x -> new LinkedHashMap<>()).computeIfAbsent(Objects.toString(plain(letter.number()), ""), x -> new ArrayList<>()).add(letter);
		}
		List<Missing<D>> result = new ArrayList<>();
		for (Map<String, List<Letter<D>>> byNumber : byPartner.values()) {
			List<Letter<D>> unnamed = byNumber.remove("");
			if (unnamed != null) {
				if (byNumber.isEmpty()) {
					byNumber.put("", unnamed);
				} else if (byNumber.size() == 1) {
					// The letter without number is about the only one there is.
					byNumber.values().iterator().next().addAll(unnamed);
				}
			}
			for (List<Letter<D>> letters : byNumber.values()) {
				missing(letters.stream().sorted(newestFirst()).toList(), today).ifPresent(result::add);
			}
		}
		return result;
	}

	private Optional<Missing<D>> missing(List<Letter<D>> letters, LocalDate today) {
		if (letters.stream().anyMatch(letter -> letter.answer() == Answer.DECLINED)) {
			return Optional.empty();
		}
		List<Letter<D>> open = letters.stream().filter(Letter::isOpen).toList();
		Letter<D> newest = open.stream().filter(Letter::isComplete).findFirst().orElse(null);
		if (newest == null) {
			return Optional.empty();
		}
		LocalDate end = open.subList(0, open.indexOf(newest) + 1).stream().map(Letter::end).filter(Objects::nonNull).findFirst().orElse(null);
		if (end != null && end.isBefore(today)) {
			return Optional.empty();
		}
		String number = open.stream().map(Letter::number).filter(text -> plain(text) != null).findFirst().orElse(null);
		return Optional.of(new Missing<>(newest, number, end, open.stream().map(Letter::document).toList()));
	}

	/** What letters say that a contract does not know yet, by its dossier. */
	Map<D, Change<D>> changes() {
		Map<D, Change<D>> result = new LinkedHashMap<>();
		_about.forEach((contract, letters) -> {
			Change<D> change = change(contract, letters);
			if (change != null) {
				result.put(contract.dossier(), change);
			}
		});
		return result;
	}

	/** An amount a letter states, which is not the one the contract expects from that day on. */
	private record Other<D>(Letter<D> letter, Due due, Due planned) {

		boolean says(Other<D> other) {
			return due.equals(other.due());
		}

	}

	private Change<D> change(Contract<D> contract, List<Letter<D>> letters) {
		Letter<D> ending = ending(contract, letters);
		List<Other<D>> others = letters.stream().map(letter -> other(contract, letter)).filter(Objects::nonNull).toList();
		// The first one first: a later amount is asked for when this one is settled.
		Other<D> next = others.stream().filter(other -> isAsked(other, others, letters, contract)).min(Comparator.comparing(other -> other.due().day())).orElse(null);
		if (next == null) {
			return ending == null ? null : new Change<>(null, null, ending.end(), letters.stream()
				.filter(letter -> letter.isOpen() && ending.end().equals(letter.end())).map(Letter::document).toList());
		}
		return new Change<>(next.due(), next.planned(), next.letter() == ending ? ending.end() : null,
			others.stream().filter(other -> other.letter().isOpen() && other.says(next)).map(other -> other.letter().document()).toList());
	}

	/** Whether nobody has answered this amount, and no newer letter states another one for the same day. */
	private boolean isAsked(Other<D> other, List<Other<D>> others, List<Letter<D>> letters, Contract<D> contract) {
		if (!other.letter().isOpen() || others.stream().anyMatch(earlier -> !earlier.letter().isOpen() && earlier.says(other))) {
			return false;
		}
		return letters.stream().filter(letter -> letter.cents() != null && isComparable(contract, letter)).filter(letter -> other.due().day().equals(first(contract, letter)))
			.findFirst().orElse(null) == other.letter();
	}

	private static <D> boolean isComparable(Contract<D> contract, Letter<D> letter) {
		return letter.currency() == null || contract.currency() == null || letter.currency().equals(contract.currency());
	}

	/** The first day the amount of the letter is due on, <code>null</code> if the letter is older than what the contract knows. */
	private static LocalDate first(Contract<?> contract, Letter<?> letter) {
		PaymentPlan plan = contract.plan();
		PaymentPlan.Step last = plan.steps().get(plan.steps().size() - 1);
		LocalDate begin = letter.begin();
		if (begin.isBefore(last.from())) {
			// "From 1 July" is the debit of 3 July, too.
			boolean isNext = letter.from() != null && begin.plusMonths(last.interval().months()).isAfter(last.from());
			return isNext ? last.from() : null;
		}
		Due due = plan.after(begin.minusDays(1));
		return due == null ? null : due.day();
	}

	private static <D> Other<D> other(Contract<D> contract, Letter<D> letter) {
		if (letter.cents() == null || !isComparable(contract, letter)) {
			return null;
		}
		LocalDate day = first(contract, letter);
		if (day == null || letter.end() != null && letter.end().isBefore(day)) {
			return null;
		}
		Due planned = contract.plan().after(day.minusDays(1));
		Interval interval = letter.interval() == null ? planned.interval() : letter.interval();
		if (letter.cents() * planned.interval().months() == planned.cents() * interval.months()) {
			// The same per year, only stated in another way.
			return null;
		}
		return new Other<>(letter, new Due(day, letter.cents(), interval), planned);
	}

	/** The letter whose end is new for the contract. */
	private static <D> Letter<D> ending(Contract<D> contract, List<Letter<D>> letters) {
		Letter<D> newest = letters.stream().filter(letter -> letter.end() != null).findFirst().orElse(null);
		if (newest == null || newest.end().equals(contract.plan().end()) || newest.end().isBefore(contract.plan().steps().get(contract.plan().steps().size() - 1).from())
			|| letters.stream().anyMatch(letter -> !letter.isOpen() && newest.end().equals(letter.end()))) {
			return null;
		}
		// Whoever writes later what is to be paid after that day goes on with the contract.
		boolean goesOn = letters.subList(0, letters.indexOf(newest)).stream().anyMatch(letter -> letter.cents() != null && letter.begin().isAfter(newest.end()));
		return goesOn || !newest.isOpen() ? null : newest;
	}

}
