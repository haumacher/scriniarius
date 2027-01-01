/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.account.BankForm.Charge;
import de.haumacher.scriniarius.account.BankForm.Settlement;
import de.haumacher.scriniarius.bank.parser.DocumentChecks;
import de.haumacher.scriniarius.bank.parser.FormFiller;
import de.haumacher.scriniarius.bank.parser.FormFiller.Filled;
import de.haumacher.scriniarius.bank.parser.FormReading;
import de.haumacher.scriniarius.bank.parser.FormReading.Entry;
import de.haumacher.scriniarius.bank.parser.result.CheckResult;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.FormReader;
import de.haumacher.scriniarius.bank.parser.result.FormReader.Form;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ProposedSnapshotPosition;
import de.haumacher.scriniarius.filing.FilingFunctions;
import de.haumacher.scriniarius.filing.TextFunctions;

/**
 * Forms of bank documents a language model has filled in without a parser ({@link FormFiller}), since somebody has asked for it.
 *
 * <p>
 * Such a form is the one of the document (<code>Document#bankDocument</code>) as any other, but its <code>origin</code> says that it is only proposed. Nothing is booked from it
 * until a person who may change the document has compared it, corrected what is wrong, and confirmed it. From then on it is the decision of this person: to read the same file
 * again changes nothing and costs nothing, and a parser that reads it later only takes its place if it reads the same, or if somebody decides that.
 * </p>
 */
final class FilledForms {

	/** Of the form of a document: who has filled it in if it was no parser, a <code>scriniarius:FormOrigin</code>. */
	static final String ORIGIN = "origin";

	private static final String PROPOSED = "proposed";

	private static final String CONFIRMED = "confirmed";

	private static final String PARSER_STATE = "parserState";

	/** What a statement may be, or a table. */
	private static final List<DocumentKind> STATEMENTS = List.of(DocumentKind.ACCOUNT_STATEMENT, DocumentKind.ACCOUNT_EXPORT, DocumentKind.DEPOT_STATEMENT,
		DocumentKind.DEPOT_VALUATION, DocumentKind.HOLDING);

	/** What a settlement of securities may be. */
	private static final List<DocumentKind> SETTLEMENTS = List.of(DocumentKind.PURCHASE, DocumentKind.SALE, DocumentKind.DIVIDEND, DocumentKind.DISTRIBUTION, DocumentKind.INTEREST,
		DocumentKind.ADVANCE_TAX, DocumentKind.HOLDING_CHANGE);

	/** The entries of a line with the attributes that store them, without its day and its amount. */
	private static final Map<String, String> OF_LINE = FormReader.attributesOfLine();

	/**
	 * What a form says that a person is about to confirm.
	 *
	 * @param problems
	 *        Why it cannot be booked, empty if it can.
	 */
	private record Completed(BankForm form, List<ResKey> problems) {
		// Pure data.
	}

	private FilledForms() {
		// Static utility.
	}

	/** Whether a language model has filled in the form, whether it is confirmed or not. */
	static boolean isFilledIn(TLObject part) {
		return part != null && part.tValueByName(ORIGIN) != null;
	}

	/** Whether the form waits for a person. */
	static boolean isProposed(TLObject part) {
		return part != null && part.tValueByName(ORIGIN) == origin(PROPOSED);
	}

	/** Whether a person has confirmed what the language model has filled in. */
	static boolean isConfirmed(TLObject part) {
		return part != null && part.tValueByName(ORIGIN) == origin(CONFIRMED);
	}

	private static TLObject origin(String name) {
		return (TLObject) TLModelUtil.resolveQualifiedName("scriniarius:FormOrigin#" + name);
	}

	/** The documents of all areas whose form waits for a person. */
	static List<TLObject> proposed() {
		TLReference reference = (TLReference) ((TLClass) TLModelUtil.findType("scriniarius:BankDocument")).getPartOrFail(ORIGIN);
		return Payments.objects(origin(PROPOSED).tReferers(reference)).stream().map(TLObject::tContainer).filter(Objects::nonNull).toList();
	}

	/** What the document may be by the kind it has in the archive. Empty if there is no form for it. */
	private static List<DocumentKind> kinds(TLObject document) {
		return ParserNeed.isStatement(document) ? STATEMENTS : ParserNeed.isSettlement(document) ? SETTLEMENTS : List.of();
	}

	/** Whether the form of the document could be filled in at all: there is one for its kind, and no parser reads it. */
	static boolean hasForm(TLObject document) {
		return !kinds(document).isEmpty() && !ParserRequests.isRead(document);
	}

	/** Why the language model cannot fill in the form of the document, <code>null</code> if it can. */
	static ResKey refusal(TLObject document) {
		BinaryData file = BankImport.file(document);
		if (file == null) {
			return I18NConstants.REFUSED_NO_FILE;
		}
		if (kinds(document).isEmpty()) {
			return I18NConstants.REFUSED_NO_FORM;
		}
		String type = String.valueOf(file.getContentType());
		if (!type.equals(ParserRequests.PDF) && !type.startsWith("image/") && !type.startsWith("text/plain") && !ParserNeed.isTable(file)) {
			return I18NConstants.REFUSED_FORM_FORMAT;
		}
		ResKey busy = ParserRequests.busy(document);
		if (busy != null) {
			return busy;
		}
		TLObject part = BankRecords.part(document);
		if (isFilledIn(part) && BankImport.isSameFile(document)) {
			return isProposed(part) ? I18NConstants.REFUSED_PROPOSED : I18NConstants.REFUSED_CONFIRMED;
		}
		if (ParserRequests.isRead(document)) {
			return I18NConstants.REFUSED_READ;
		}
		if (BankImport.isAnyBooked(document)) {
			return I18NConstants.REFUSED_BOOKED;
		}
		if (Parsers.draftOf(document) != null) {
			return I18NConstants.REFUSED_WRITTEN;
		}
		if (!FilingFunctions.hasModel()) {
			return I18NConstants.REFUSED_NO_MODEL_FOR_FORM;
		}
		if (String.valueOf(file.getContentType()).startsWith("image/") || ParserRequests.PDF.equals(file.getContentType()) && ParserRequests.hasNoText(document)) {
			if (!(document.tValueByName("fullText") instanceof String text) || text.isBlank()) {
				return I18NConstants.REFUSED_NOT_COPIED;
			}
			if (!sees(file)) {
				return I18NConstants.REFUSED_NOT_SEEN;
			}
		}
		return null;
	}

	private static boolean sees(BinaryData file) {
		try {
			return FilingFunctions.modelSees(file);
		} catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** Whether the file has no text of its own, so that the values can only be searched in what was read from its pages. */
	private static boolean isScan(BinaryData file) {
		String type = String.valueOf(file.getContentType());
		try {
			// As the reading decides it: what a scanner has recognized is no text of the file.
			return type.startsWith("image/") || type.equals(ParserRequests.PDF) && TextFunctions.ownText(file) == null;
		} catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	/** What the language model is asked for. It gets nothing but the file of the document. */
	static FormFiller.Order order(TLObject document, BinaryData file) {
		return new FormFiller.Order(file, kinds(document), file == null || !isScan(file) ? null : document.tValueByName("fullText") instanceof String text ? text : "");
	}

	/**
	 * Stores what the language model has filled in. Nothing is booked.
	 *
	 * @param order
	 *        What it was asked for.
	 * @return Why it is not stored, empty if it is.
	 */
	static List<ResKey> propose(TLObject document, FormFiller.Order order, Filled filled) {
		ParseResult result = filled.result();
		BankForm form = BankForm.of(result);
		List<ResKey> refused = refused(result, form);
		if (!refused.isEmpty()) {
			return refused;
		}
		BankImport.propose(document, form, remarks(order, filled));
		if (result.closingBalance() != null) {
			// Of an export, the form has the balance of its last complete day. Somebody compares it with the one that is printed.
			TLObject part = BankRecords.part(document);
			BankRecords.update(part, "closingDay", Days.stored(result.closingBalance().snapshotDate()));
			BankRecords.update(part, "closingBalance", Double.valueOf(result.closingBalance().totalValue().doubleValue()));
		}
		return List.of();
	}

	/** Why nobody can complete the form. A language model omits lines, so those of an account are only taken if the balances prove them. */
	private static List<ResKey> refused(ParseResult result, BankForm form) {
		List<ResKey> wrong = BankProblems.of(result);
		if (wrong.contains(I18NConstants.CHECK_CURRENCY)) {
			return List.of(I18NConstants.CHECK_CURRENCY);
		}
		if (form.type() != BankForm.Type.ACCOUNT) {
			return List.of();
		}
		List<ResKey> unproven = result.openingBalance() == null || result.closingBalance() == null ? List.of(I18NConstants.NO_FORM_NO_BALANCES) : FormChecks.balances(form);
		return unproven.isEmpty() ? List.of() : Stream.concat(Stream.of(I18NConstants.NO_FORM_UNPROVEN), unproven.stream()).toList();
	}

	/** What a person has to look at, since the document does not confirm it. What is missing or contradicts itself is found again whenever the form is checked. */
	private static List<ResKey> remarks(FormFiller.Order order, Filled filled) {
		List<ResKey> result = new ArrayList<>();
		if (order.readText() != null) {
			result.add(I18NConstants.FORM_OF_SCAN);
		}
		if (!filled.leftOut().isEmpty()) {
			result.add(I18NConstants.FORM_NOT_PRINTED__FIELDS.fill(BankProblems.fields(filled.leftOut())));
		}
		ParseResult read = filled.result();
		List<CheckResult> others = read.failedChecks().stream().filter(check -> check.name().startsWith(FormReader.UNREAD) || check.name().equals(DocumentChecks.COMPLETE)
			|| check.name().equals(FormReader.CONVERSION) || check.name().equals(FormReader.MISSING + FormReader.MOVEMENT) || check.name().equals(FormReader.MISSING + FormReader.TOTAL))
			.toList();
		result.addAll(BankProblems.of(new ParseResult(null, null, read.kind(), null, read.account(), null, null, null, Map.of(), List.of(), List.of(), others)));
		return result;
	}

	/** What keeps the form from being booked as it is now, in the language of the user. <code>null</code> if nothing does. */
	static String problems(TLObject document) {
		TLObject part = BankRecords.part(document);
		return !isProposed(part) ? null : BankImport.isSameFile(document) ? BankProblems.text(BankProblems.stored(completed(part).problems())) : Parsers.text(I18NConstants.ERROR_FORM_OTHER_FILE);
	}

	/** What the document itself does not confirm, in the language of the user. <code>null</code> if there is nothing. */
	static String remarks(TLObject document) {
		TLObject part = BankRecords.part(document);
		return isProposed(part) ? BankProblems.text((String) part.tValueByName(BankImport.FAILED_CHECKS)) : null;
	}

	/** Books the form as it is now. A person has compared it with the document. */
	static void confirm(TLObject document) {
		TLObject part = BankRecords.part(document);
		if (!isProposed(part)) {
			throw new TopLogicException(I18NConstants.ERROR_NO_FORM_TO_CONFIRM);
		}
		ResKey busy = ParserRequests.busy(document);
		if (busy == I18NConstants.REFUSED_QUEUED) {
			throw new TopLogicException(busy);
		}
		if (!BankImport.isSameFile(document)) {
			throw new TopLogicException(I18NConstants.ERROR_FORM_OTHER_FILE);
		}
		Completed completed = completed(part);
		if (!completed.problems().isEmpty()) {
			throw new TopLogicException(BankProblems.sentences(completed.problems()));
		}
		TLObject request = ParserRequests.of(document);
		if (!ParserRequests.isRunning(request) && Parsers.draftOf(document) == null) {
			// Somebody may have asked for a parser, too, for those that come next.
			BankRecords.update(document, PARSER_STATE, null);
			if (request != null) {
				ParserRequests.remove(request);
			}
		}
		BankImport.confirm(document, completed.form());
	}

	/** Notes that a person has confirmed the form. */
	static void confirmed(TLObject part) {
		part.tUpdateByName(ORIGIN, origin(CONFIRMED));
	}

	/** Notes that the form waits for a person. */
	static void proposed(TLObject part) {
		part.tUpdateByName(ORIGIN, origin(PROPOSED));
	}

	/** Gives the form the origin it had before its document was deleted. */
	static void restore(TLObject part, TLObject former) {
		if (former.tValueByName(ORIGIN) instanceof TLClassifier origin) {
			part.tUpdateByName(ORIGIN, origin(origin.getName()));
		}
	}

	/** Removes a form that is not confirmed. The document is again one that no parser reads. */
	static void discard(TLObject document) {
		if (!isProposed(BankRecords.part(document))) {
			throw new TopLogicException(I18NConstants.ERROR_NO_FORM_TO_CONFIRM);
		}
		BankImport.forget(document);
		if (document.tValueByName(PARSER_STATE) == null && ParserNeed.isNeeded(document)) {
			document.tUpdateByName(PARSER_STATE, TLModelUtil.resolveQualifiedName("scriniarius:ParserState#missing"));
		}
		if (BankImport.read(document) != null) {
			// The form was kept from a parser that does not manage the document. Now this one says what is wrong.
			Parsers.queue(document);
		}
	}

	/** The form as a person has left it. */
	private static Completed completed(TLObject part) {
		if (BankRecords.isOfAccount(part)) {
			// Its lines have other keys if somebody has corrected them, so it is made once more of what is written there.
			ParseResult result = FormFiller.result(reading(part));
			BankForm form = BankForm.of(result);
			List<ResKey> problems = new ArrayList<>();
			if (result.openingBalance() == null) {
				problems.add(I18NConstants.CHECK_MISSING__FIELD.fill(I18NConstants.FIELD_OPENING));
			}
			if (result.closingBalance() == null) {
				problems.add(I18NConstants.CHECK_MISSING__FIELD.fill(I18NConstants.FIELD_CLOSING));
			}
			problems.addAll(FormChecks.ofPerson(form));
			problems.addAll(BankProblems.of(result));
			problems.addAll(identifiers(result));
			return new Completed(form, BankProblems.together(problems, List.of()));
		}
		BankForm form = BankForms.read(part);
		List<ResKey> gaps = gaps(form);
		if (!gaps.isEmpty()) {
			// Nothing can be calculated yet.
			return new Completed(form, gaps);
		}
		if (form.type().isOfSecurities()) {
			LocalDate last = form.settlements().stream().map(Settlement::day).filter(Objects::nonNull).max(LocalDate::compareTo).orElse(form.day());
			form = new BankForm(form.type(), form.kind(), null, null, form.bank(), form.account(), last, null, null, List.of(), form.settlementAccount(),
				form.settlements().stream().map(FilledForms::completed).toList(), form.positions(), form.totalValue());
		}
		return new Completed(form, Stream.concat(FormChecks.ofPerson(form).stream(), identifiers(form.result()).stream()).toList());
	}

	/** What no form of a language model lacks, but one a person is changing may. */
	private static List<ResKey> gaps(BankForm form) {
		Set<ResKey> missing = new LinkedHashSet<>();
		for (Settlement settlement : form.settlements()) {
			if (settlement.kind() == null) {
				missing.add(I18NConstants.FIELD_SETTLEMENT_KIND);
			}
			for (Charge charge : settlement.charges()) {
				if (charge.kind() == null) {
					missing.add(I18NConstants.FIELD_CHARGE_KIND);
				}
				if (charge.amount() == null) {
					missing.add(I18NConstants.FIELD_CHARGE);
				}
			}
		}
		for (ProposedSnapshotPosition position : form.positions()) {
			if (position.quantity() == null) {
				missing.add(I18NConstants.FIELD_OF_POSITION__FIELD.fill(I18NConstants.FIELD_QUANTITY));
			}
			if (position.isin() == null && position.wkn() == null && position.name() == null) {
				missing.add(I18NConstants.FIELD_OF_POSITION__FIELD.fill(I18NConstants.FIELD_SECURITY));
			}
		}
		return missing.stream().map(field -> (ResKey) I18NConstants.CHECK_MISSING__FIELD.fill(field)).toList();
	}

	/** That an IBAN or an ISIN has wrong check digits. */
	private static List<ResKey> identifiers(ParseResult result) {
		return DocumentChecks.wrongIdentifiers(result).stream().map(BankProblems::text).toList();
	}

	/** The settlement with what follows from its other values. */
	private static Settlement completed(Settlement settlement) {
		BigDecimal expected = settlement.expectedNet();
		BigDecimal net = settlement.net();
		// Whether the money comes or goes follows from what it is for, and nobody has to write a sign.
		BigDecimal signed = net == null || expected.signum() == 0 ? net : expected.signum() < 0 ? net.abs().negate() : net.abs();
		String name = settlement.units().security() == null ? null : settlement.units().security().name();
		String description = Stream.of(settlement.label(), name).filter(Objects::nonNull).collect(Collectors.joining(" "));
		return new Settlement(settlement.kind(), settlement.label(), description.isEmpty() ? null : description, settlement.day(), settlement.units(), settlement.executions(),
			settlement.charges(), signed, settlement.paymentDay());
	}

	/** What stands in the form of an account, as if it had just been filled in. */
	private static FormReading reading(TLObject part) {
		DocumentKind kind = BankForms.documentKind(part);
		Map<String, Entry> entries = new LinkedHashMap<>();
		put(entries, "bank", part.tValueByName("bank"));
		put(entries, "iban", part.tValueByName(BankRecords.STATED_ACCOUNT));
		put(entries, "accountName", part.tValueByName("accountName"));
		put(entries, "from", Days.of(part.tValueByName("from")));
		put(entries, FormReader.TO, Days.of(part.tValueByName("to")));
		put(entries, FormReader.OPENING, number(part.tValueByName("openingBalance")));
		put(entries, FormReader.CLOSING, number(part.tValueByName("closingBalance")));
		LocalDate completeTo = Days.of(part.tValueByName("completeTo"));
		if (kind == DocumentKind.ACCOUNT_EXPORT && completeTo != null) {
			put(entries, "exportedAt", completeTo.plusDays(1).atStartOfDay());
		}
		List<Map<String, Entry>> lines = Payments.objects(part.tValueByName(BankForms.LINES)).stream().map(line -> {
			Map<String, Entry> row = new LinkedHashMap<>();
			put(row, FormReader.DAY, Days.of(line.tValueByName(Payments.DATE)));
			put(row, "amount", number(line.tValueByName(Payments.AMOUNT)));
			FormReader.mandatoryOf(FormReader.LINES).forEach(name -> row.putIfAbsent(name, new Entry(null, "missing", false)));
			OF_LINE.forEach((name, attribute) -> put(row, name, line.tValueByName(attribute) instanceof Number number ? number(number)
				: line.tValueByName(attribute) instanceof Date day ? Days.of(day) : line.tValueByName(attribute)));
			return row;
		}).toList();
		return FormReading.of(kind, entries, Form.of(kind).entries().contains(FormReader.LINES) ? Map.of(FormReader.LINES, lines) : Map.of());
	}

	private static BigDecimal number(Object value) {
		return value instanceof Number number ? BigDecimal.valueOf(number.doubleValue()) : null;
	}

	private static void put(Map<String, Entry> entries, String name, Object value) {
		if (value != null && !(value instanceof String text && text.isBlank())) {
			entries.put(name, new Entry(value, null, false));
		}
	}

}
