/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedPosting;

/**
 * What the bank states about a posting, and what the payment takes from it.
 *
 * <p>
 * The payment has a date, a payee and a purpose of its own. They follow what the bank states until a person changes them:
 * whatever differs from what was taken over stays.
 * </p>
 */
final class BankValues {

	/** The attributes of a posting with what the bank states. */
	static final List<String> ATTRIBUTES = attributes();

	/** What a payment takes over. */
	static final List<String> OF_PAYMENT = List.of(Payments.DATE, BankRecords.PAYEE, BankRecords.PURPOSE);

	private record Taken(Date date, String payee, String purpose) {
		// Pure value.
	}

	private BankValues() {
		// Static utility.
	}

	private static List<String> attributes() {
		List<String> result = new ArrayList<>(ProposedPosting.BANK_ATTRIBUTES.keySet());
		result.add(BankRecords.FEE);
		return List.copyOf(result);
	}

	/** The values of a new posting and its payment. */
	static void initialize(TLObject payment, TLObject posting, BankLine line) {
		merge(posting, line, true);
		takeOver(payment, posting, Days.stored(line.day()));
	}

	/**
	 * Gives a new payment what the bank states about its posting.
	 *
	 * @param date
	 *        The date if the bank states none.
	 */
	static void takeOver(TLObject payment, TLObject posting, Object date) {
		Taken taken = taken(posting);
		payment.tUpdateByName(Payments.DATE, taken.date() == null ? date : taken.date());
		payment.tUpdateByName(BankRecords.PAYEE, taken.payee());
		payment.tUpdateByName(BankRecords.PURPOSE, taken.purpose());
	}

	/**
	 * Adds what a further document, or a repeated import, states about the posting.
	 *
	 * @param anew
	 *        Whether it is the line the posting was read from at first.
	 */
	static void add(TLObject posting, BankLine line, boolean anew) {
		Taken before = taken(posting);
		merge(posting, line, anew);
		follow(posting, before, taken(posting));
	}

	/**
	 * Gives the posting what its remaining sources state, after one was removed: each is a line of the form of its document. If
	 * there is no such line, e.g. of a document of a former version no parser reads any more, the values stay.
	 *
	 * @param documents
	 *        The lines of the documents looked at so far.
	 */
	static void restate(TLObject posting, Map<TLObject, Map<String, BankLine>> documents) {
		List<BankLine> lines = new ArrayList<>();
		for (TLObject source : BankRecords.sources(posting)) {
			BankLine line = documents.computeIfAbsent(BankRecords.document(source), BankValues::lines).get(BankRecords.key(source));
			if (line == null) {
				return;
			}
			lines.add(line);
		}
		Taken before = taken(posting);
		Map<String, Object> values = new HashMap<>();
		for (int n = 0; n < lines.size(); n++) {
			merge(values, lines.get(n), n == 0);
		}
		ATTRIBUTES.forEach(name -> BankRecords.update(posting, name, values.get(name)));
		if (!lines.isEmpty()) {
			follow(posting, before, taken(posting));
		}
	}

	/**
	 * Has a posting and its payment follow what a document says otherwise since another parser reads it. What a person has changed stays. If another document states the posting, too,
	 * and says something else, both stay.
	 *
	 * @param source
	 *        The line of the document.
	 * @param documents
	 *        What the documents looked at so far say.
	 * @return Whether the posting follows.
	 */
	static boolean follow(TLObject source, BankLine before, BankLine now, Map<TLObject, Map<String, BankLine>> documents) {
		TLObject posting = source.tContainer();
		if (posting == null || Payments.isPayment(posting)) {
			return false;
		}
		Map<String, Object> former = values(before);
		Map<String, Object> stated = values(now);
		List<String> changed = ATTRIBUTES.stream().filter(name -> !Objects.equals(former.get(name), stated.get(name))).toList();
		for (TLObject other : BankRecords.sources(posting)) {
			if (other != source) {
				BankLine line = documents.computeIfAbsent(BankRecords.document(other), BankValues::statements).get(BankRecords.key(other));
				Map<String, Object> values = line == null ? null : values(line);
				if (values == null || changed.stream().anyMatch(name -> isOther(values.get(name), stated.get(name)))) {
					return false;
				}
			}
		}
		Taken taken = taken(posting);
		changed.forEach(name -> correct(posting, name, former.get(name), stated.get(name)));
		TLObject payment = posting.tContainer();
		if (!Payments.isAssigned(posting) && payment != null && BankRecords.isFromDocument(payment)) {
			Taken current = taken(posting);
			correct(payment, Payments.DATE, taken.date() == null ? Days.stored(before.day()) : taken.date(), current.date() == null ? Days.stored(now.day()) : current.date());
			correct(payment, BankRecords.PAYEE, taken.payee(), current.payee());
			correct(payment, BankRecords.PURPOSE, taken.purpose(), current.purpose());
		}
		return true;
	}

	/** Changes the value if it is the one that was read before. */
	static void correct(TLObject object, String attribute, Object before, Object now) {
		if (Objects.equals(before, object.tValueByName(attribute))) {
			BankRecords.update(object, attribute, now);
		}
	}

	private static Map<String, Object> values(BankLine line) {
		Map<String, Object> result = new HashMap<>();
		merge(result, line, true);
		return result;
	}

	/** Whether another document says something else than what is read now. That it cuts a text is none. */
	private static boolean isOther(Object value, Object stated) {
		return value != null && !value.equals(stated) && !(value instanceof String text && stated instanceof String other && BookingTexts.moreComplete(text, other) != null);
	}

	private static Map<String, BankLine> statements(TLObject document) {
		TLObject part = BankRecords.part(document);
		return part != null && BankForms.type(part).isOfSecurities() ? SecurityImport.lines(BankForms.read(part)) : lines(document);
	}

	private static Map<String, BankLine> lines(TLObject document) {
		TLObject part = BankRecords.part(document);
		ParseResult stated = part == null ? null : BankForms.isFilled(part) ? BankForms.read(part).result() : BankImport.read(document);
		Map<String, BankLine> result = new HashMap<>();
		if (stated != null) {
			BankLine.of(stated).forEach(line -> result.put(line.key(), line));
		}
		return result;
	}

	private static void merge(TLObject posting, BankLine line, boolean anew) {
		Map<String, Object> values = new HashMap<>();
		ATTRIBUTES.forEach(name -> values.put(name, posting.tValueByName(name)));
		merge(values, line, anew);
		ATTRIBUTES.forEach(name -> BankRecords.update(posting, name, values.get(name)));
	}

	/**
	 * A value is never replaced by none. Of two texts that agree, the more complete one stays: some documents cut them.
	 * Where the documents contradict each other, the one the posting was read from at first is right.
	 */
	private static void merge(Map<String, Object> values, BankLine line, boolean anew) {
		for (String name : ATTRIBUTES) {
			Object stated = stored(name.equals(BankRecords.FEE) ? line.fee() : line.posting().bankAttributes().get(name));
			if (stated == null || stated instanceof String text && text.isBlank()) {
				continue;
			}
			Object present = values.get(name);
			String complete = present instanceof String text && stated instanceof String other ? BookingTexts.moreComplete(text, other) : null;
			if (complete != null) {
				values.put(name, complete);
			} else if (present == null || anew) {
				values.put(name, stated);
			}
		}
	}

	static Object stored(Object value) {
		if (value instanceof LocalDate day) {
			return Days.stored(day);
		} else if (value instanceof LocalDateTime time) {
			return Days.stored(time);
		} else if (value instanceof BigDecimal number) {
			return Double.valueOf(number.doubleValue());
		}
		return value;
	}

	/** What a person has written into the payment instead of what the line says. */
	static Set<String> changed(TLObject payment, TLObject line) {
		Taken taken = taken(line);
		Set<String> result = new HashSet<>();
		if (taken.date() != null && !Days.of(taken.date()).equals(Days.of(payment.tValueByName(Payments.DATE)))) {
			result.add(Payments.DATE);
		}
		if (!Objects.equals(taken.payee(), oneLine(payment.tValueByName(BankRecords.PAYEE)))) {
			result.add(BankRecords.PAYEE);
		}
		if (!Objects.equals(taken.purpose(), oneLine(payment.tValueByName(BankRecords.PURPOSE)))) {
			result.add(BankRecords.PURPOSE);
		}
		return result;
	}

	/** What a payment takes over from the posting. */
	private static Taken taken(TLObject posting) {
		Object booked = posting.tValueByName(BankRecords.BOOKING_DATE);
		String purpose = oneLine(posting.tValueByName(BankRecords.PURPOSE));
		return new Taken((Date) (booked == null ? posting.tValueByName(BankRecords.VALUE_DATE) : booked),
			oneLine(posting.tValueByName("counterparty")), purpose == null ? oneLine(posting.tValueByName("bookingText")) : purpose);
	}

	/**
	 * Whether somebody has written another day, payee or purpose than the one the payment has taken over. Of a transfer, either line may have been the one it was taken from.
	 */
	static boolean isChanged(TLObject payment) {
		if (Settlements.isSettled(payment) && Payments.postings(payment).stream().allMatch(Portfolios::isOfSecurity)) {
			return Settlements.isChanged(payment);
		}
		List<Taken> taken = Payments.postings(payment).stream().filter(posting -> !Portfolios.isOfSecurity(posting) && Transfers.isStated(posting)).map(BankValues::taken).toList();
		// Without a line, nobody knows what the payment has said.
		return taken.isEmpty() || taken.stream().noneMatch(line -> line.date() == null || Days.of(line.date()).equals(Days.of(payment.tValueByName(Payments.DATE))))
			|| taken.stream().noneMatch(line -> Objects.equals(line.payee(), oneLine(payment.tValueByName(BankRecords.PAYEE))))
			|| taken.stream().noneMatch(line -> Objects.equals(line.purpose(), oneLine(payment.tValueByName(BankRecords.PURPOSE))));
	}

	private static void follow(TLObject posting, Taken before, Taken now) {
		if (Payments.isAssigned(posting)) {
			// The payment tells what the account the money came from states.
			return;
		}
		TLObject payment = posting.tContainer();
		follow(payment, Payments.DATE, before.date(), now.date());
		follow(payment, BankRecords.PAYEE, before.payee(), now.payee());
		follow(payment, BankRecords.PURPOSE, before.purpose(), now.purpose());
	}

	private static void follow(TLObject payment, String attribute, Object before, Object now) {
		Object present = payment.tValueByName(attribute);
		if (now != null && !now.equals(before) && (before == null ? present == null : before.equals(present))) {
			payment.tUpdateByName(attribute, now);
		}
	}

	/** The banks break their texts into lines of fixed width. */
	private static String oneLine(Object text) {
		return text == null || text.toString().isBlank() ? null : text.toString().strip().replaceAll("\\s+", " ");
	}

}
