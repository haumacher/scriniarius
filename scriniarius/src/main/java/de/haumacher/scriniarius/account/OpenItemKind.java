/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.stream.Stream;

import com.top_logic.basic.util.ResKey;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.model.TLObject;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.Resources;

/**
 * The kinds of things a person has to decide, listed on the page "Open items".
 *
 * <p>
 * An open item is not stored: it is the object whose state makes it open, and it is gone when that state changes, whoever
 * changes it. A further kind is a further constant here, with its text in {@link I18NConstants}, and a further case with its
 * answers in <code>open-item.view.xml</code>. List, number, filter, access and the functions for scripts follow.
 * </p>
 *
 * <p>
 * What a kind finds must come from an index, such as that of the references to a state: the number of open items is
 * calculated after each change of the archive. A state that is a value and no reference has none. What is calculated, as with
 * contracts, must be bounded and kept until the next change.
 * </p>
 */
enum OpenItemKind {

	/** A payment of which a part is not assigned to an account. */
	PAYMENT("payment", I18NConstants.OPEN_PAYMENT) {
		@Override
		List<TLObject> find() {
			return Payments.allOpen();
		}

		@Override
		List<TLObject> ofArea(PreloadContext context, List<TLObject> found, TLObject area) {
			return inArea(context, found, area);
		}

		@Override
		void preload(PreloadContext context, List<TLObject> items) {
			MetaElementUtil.preloadAttribute(context, items, Payments.DATE);
			PaymentMarks.preload(context, items);
		}

		@Override
		OpenItem describe(TLObject payment, PaymentMarks marks) {
			ContractMatching.Decision<TLObject> contracts = PaymentQuestions.ofContracts(payment);
			InvoicePaymentFunctions.Place place = InvoicePaymentFunctions.place(payment);
			TLObject account = origin(payment);
			String payee = (String) payment.tValueByName(BankRecords.PAYEE);
			String purpose = (String) payment.tValueByName(BankRecords.PURPOSE);
			// Of a payment that is split in part, the rest rarely belongs where the marks say.
			List<TLObject> choices = place != null ? place.book()
				: contracts == null && Payments.assigned(payment).isEmpty() ? PaymentMarkFunctions.sorted(marks.match(payment)) : List.of();
			String details = payee == null ? null : purpose;
			if (place != null && place.book().size() < 2) {
				String invoice = Resources.getInstance().getString(place.message());
				details = details == null ? invoice : invoice + " \u00b7 " + details;
			}
			if (contracts != null && place == null) {
				String question = Resources.getInstance().getString(PaymentContractFunctions.summary(payment, contracts));
				details = details == null ? question : question + " \u00b7 " + details;
			}
			// As the page of the account shows it: what was spent is negative.
			return new OpenItem(this, payment, payee == null ? purpose : payee, details, choices.size() > 1 ? choices : List.of(),
				Long.valueOf(-Payments.open(payment)), account, (Date) payment.tValueByName(Payments.DATE), null);
		}
	},

	/**
	 * A contract that costs something else from a day on or ends, as a letter says ({@link ContractDocuments}). The object is the
	 * dossier of the contract. It comes before the next kind: if it was paid with the new amount already, that is one question.
	 */
	CONTRACT_CHANGE("contractChange", I18NConstants.OPEN_CONTRACT_CHANGE) {
		@Override
		List<TLObject> find() {
			return List.of();
		}

		@Override
		List<TLObject> ofArea(PreloadContext context, List<TLObject> found, TLObject area) {
			return List.copyOf(ContractDocuments.of(area).changes().keySet());
		}

		@Override
		OpenItem describe(TLObject dossier, PaymentMarks marks) {
			ContractLetters.Change<TLObject> change = ContractDocuments.of(Contracts.area(dossier)).changes().get(dossier);
			return new OpenItem(this, dossier, (String) dossier.tValueByName("name"), ContractLetterFunctions.text(dossier, change), List.of(),
				change.due() == null ? null : Long.valueOf(-change.due().cents()), Payments.accountOf(dossier),
				ofDocument(this, change.letters().get(0), null, null).date(), change.letters().get(0));
		}
	},

	/**
	 * A contract that was paid with another amount than its plan says. The object is the dossier of the contract, so that there
	 * is one item for each, however many payments differ. It is not taken from an index: the payments of the last time are
	 * compared with the plans, see {@link ContractPayments#differing}.
	 */
	CONTRACT_DIFFERS("contractDiffers", I18NConstants.OPEN_CONTRACT_DIFFERS) {
		@Override
		List<TLObject> find() {
			return List.of();
		}

		@Override
		List<TLObject> ofArea(PreloadContext context, List<TLObject> found, TLObject area) {
			return List.copyOf(ContractPayments.differing(area, Days.of(new Date())).keySet());
		}

		@Override
		OpenItem describe(TLObject dossier, PaymentMarks marks) {
			ExpectedPayments.Difference<TLObject> difference = ContractPayments.differing(Contracts.area(dossier), Days.of(new Date())).get(dossier);
			TLObject payment = difference.payment();
			return new OpenItem(this, dossier, (String) dossier.tValueByName("name"),
				Resources.getInstance().getString(I18NConstants.AMOUNT_INSTEAD__PAID_EXPECTED.fill(PaymentContractFunctions.money(difference.cents(), dossier),
					PaymentContractFunctions.money(difference.due().cents(), dossier))),
				List.of(), Long.valueOf(-difference.cents()), origin(payment), (Date) payment.tValueByName(Payments.DATE), null, payment);
		}
	},

	/** A letter about a contract that is not entered. The object is the newest letter that says what is to be paid. */
	NEW_CONTRACT("newContract", I18NConstants.OPEN_NEW_CONTRACT) {
		@Override
		List<TLObject> find() {
			return List.of();
		}

		@Override
		List<TLObject> ofArea(PreloadContext context, List<TLObject> found, TLObject area) {
			return List.copyOf(ContractDocuments.of(area).missing().keySet());
		}

		@Override
		OpenItem describe(TLObject document, PaymentMarks marks) {
			ContractLetters.Missing<TLObject> missing = ContractDocuments.of((TLObject) document.tValueByName(Payments.AREA)).missing().get(document);
			return new OpenItem(this, document, PaymentMarks.names(missing.letter().partner()).get(0), ContractLetterFunctions.summary(missing), List.of(), null, null,
				ofDocument(this, document, null, null).date(), document);
		}
	},

	/** A bill that deducts other advance payments than were paid on its contract, as statements show. */
	BILL_DIFFERS("billDiffers", I18NConstants.OPEN_BILL_DIFFERS) {
		@Override
		List<TLObject> find() {
			return List.of();
		}

		@Override
		List<TLObject> ofArea(PreloadContext context, List<TLObject> found, TLObject area) {
			return List.copyOf(ContractDocuments.differing(area).keySet());
		}

		@Override
		OpenItem describe(TLObject document, PaymentMarks marks) {
			ContractPayments.Advance advance = ContractDocuments.differing((TLObject) document.tValueByName(Payments.AREA)).get(document);
			TLObject dossier = advance.bill().dossier();
			return ofDocument(this, document, Resources.getInstance().getString(I18NConstants.ADVANCE_INSTEAD__PAID_AMOUNT.fill(PaymentContractFunctions.money(advance.paid(), dossier),
				PaymentContractFunctions.money(advance.bill().cents(), dossier))), Payments.accountOf(dossier));
		}
	},

	/**
	 * A statement of a lender with another interest or another remaining debt than calculated ({@link Loans}). The object is the
	 * document. Of each loan there is one at most, and only loans a document states something about are calculated.
	 */
	LOAN_DIFFERS("loanDiffers", I18NConstants.OPEN_LOAN_DIFFERS) {
		@Override
		List<TLObject> find() {
			return List.of();
		}

		@Override
		List<TLObject> ofArea(PreloadContext context, List<TLObject> found, TLObject area) {
			return Loans.asked(area);
		}

		@Override
		OpenItem describe(TLObject document, PaymentMarks marks) {
			TLObject loan = Loans.loanOf(document);
			TLObject account = Payments.accountOf(loan);
			return ofDocument(this, document, LoanFunctions.differences(Loans.compared(document, loan), account.tValueByName(Payments.CURRENCY)), account);
		}
	},

	/** A line of a document of a bank that may be one of several payments that are there. */
	UNDECIDED_LINE("undecidedLine", I18NConstants.OPEN_UNDECIDED_LINE) {
		@Override
		List<TLObject> find() {
			return BankRecords.inState("undecided");
		}

		@Override
		List<TLObject> ofArea(PreloadContext context, List<TLObject> found, TLObject area) {
			return found.stream().filter(part -> isSettled(part.tContainer(), area))
				.flatMap(part -> BankRecords.undecided(part).stream()).toList();
		}

		@Override
		OpenItem describe(TLObject line, PaymentMarks marks) {
			TLObject part = line.tContainer();
			String payee = (String) line.tValueByName("counterparty");
			String purpose = (String) line.tValueByName(BankRecords.PURPOSE);
			return new OpenItem(this, line, payee == null ? purpose : payee, payee == null ? null : purpose, List.of(),
				Long.valueOf(Cents.of(((Number) line.tValueByName(Payments.AMOUNT)).doubleValue())),
				BankRecords.account(part), (Date) line.tValueByName(Payments.DATE), part.tContainer());
		}
	},

	/**
	 * A document of a bank that contradicts itself, cannot be read any more or looks different from those confirmed for its parser, so that it
	 * is not booked.
	 */
	FAILED_DOCUMENT("failedDocument", I18NConstants.OPEN_FAILED_DOCUMENT) {
		@Override
		List<TLObject> find() {
			return BankRecords.inState("failed");
		}

		@Override
		List<TLObject> ofArea(PreloadContext context, List<TLObject> found, TLObject area) {
			// One whose bookings went with an account may ask whether it is booked as it is read now. That is the question then.
			return found.stream().filter(BankRecords::isToBook).filter(part -> !FilledForms.isProposed(part)).filter(part -> !(ParserReplacement.isAsking(part) && BankImport.isAccountLost(part))).map(TLObject::tContainer).filter(document -> isSettled(document, area)).toList();
		}

		@Override
		OpenItem describe(TLObject document, PaymentMarks marks) {
			TLObject part = BankRecords.part(document);
			return ofDocument(this, document, BankProblems.text((String) part.tValueByName("problem")), BankRecords.account(part));
		}
	},

	/** A document that the parser in use reads otherwise than it is booked ({@link ParserReplacement}). */
	READ_DIFFERENTLY("readDifferently", I18NConstants.OPEN_READ_DIFFERENTLY) {
		@Override
		List<TLObject> find() {
			return ParserReplacement.asking();
		}

		@Override
		List<TLObject> ofArea(PreloadContext context, List<TLObject> found, TLObject area) {
			return found.stream().filter(document -> isSettled(document, area)).toList();
		}

		@Override
		OpenItem describe(TLObject document, PaymentMarks marks) {
			return ofDocument(this, document, null, BankRecords.account(BankRecords.part(document)));
		}
	},

	/** A document whose form a language model has filled in without a parser ({@link FilledForms}), and nobody has confirmed it yet. */
	FILLED_FORM("filledForm", I18NConstants.OPEN_FILLED_FORM) {
		@Override
		List<TLObject> find() {
			return FilledForms.proposed();
		}

		@Override
		List<TLObject> ofArea(PreloadContext context, List<TLObject> found, TLObject area) {
			return found.stream().filter(document -> isSettled(document, area)).toList();
		}

		@Override
		OpenItem describe(TLObject document, PaymentMarks marks) {
			return ofDocument(this, document, null, null);
		}
	},

	/** A document that is booked by a form somebody has confirmed without a parser ({@link FilledForms}), and that has another file now. Its new form is the question if there is one. */
	CHANGED_FILE("changedFile", I18NConstants.OPEN_CHANGED_FILE) {
		@Override
		List<TLObject> find() {
			return ParserReplacement.changed();
		}

		@Override
		List<TLObject> ofArea(PreloadContext context, List<TLObject> found, TLObject area) {
			return found.stream().filter(document -> isSettled(document, area)).filter(document -> FilledForms.newForm(document) == null).toList();
		}

		@Override
		OpenItem describe(TLObject document, PaymentMarks marks) {
			return ofDocument(this, document, null, BankRecords.account(BankRecords.part(document)));
		}
	},

	/** A document that seems to be one of a bank, but that no parser can read. */
	NO_PARSER("noParser", I18NConstants.OPEN_NO_PARSER) {
		@Override
		List<TLObject> find() {
			return ParserNeed.missing();
		}

		@Override
		List<TLObject> ofArea(PreloadContext context, List<TLObject> found, TLObject area) {
			return found.stream().filter(document -> isSettled(document, area)).filter(ParserNeed::isNeeded).filter(document -> !FilledForms.isProposed(BankRecords.part(document))).toList();
		}

		@Override
		OpenItem describe(TLObject document, PaymentMarks marks) {
			return ofDocument(this, document, null, null);
		}
	};

	private final String _scriptName;

	private final ResKey _label;

	OpenItemKind(String scriptName, ResKey label) {
		_scriptName = scriptName;
		_label = label;
	}

	/** How scripts and views call the kind. */
	String scriptName() {
		return _scriptName;
	}

	/** The kind scripts call by this name, <code>null</code> if there is none. */
	static OpenItemKind named(String scriptName) {
		return Stream.of(values()).filter(kind -> kind.scriptName().equals(scriptName)).findFirst().orElse(null);
	}

	/** What the list calls an item of this kind. */
	ResKey label() {
		return _label;
	}

	/** Where to look for items, in all areas, taken from an index. */
	abstract List<TLObject> find();

	/** The items of the area among what {@link #find()} has found. */
	abstract List<TLObject> ofArea(PreloadContext context, List<TLObject> found, TLObject area);

	/** Loads at once what {@link #describe(TLObject, PaymentMarks)} asks for. A kind that has but a few items need not do that. */
	void preload(PreloadContext context, List<TLObject> items) {
		// Nothing by default.
	}

	/**
	 * What the list shows of an item.
	 *
	 * @param marks
	 *        The marks of the area, <code>null</code> if none of the items is a payment.
	 */
	abstract OpenItem describe(TLObject item, PaymentMarks marks);

	/** The account the money of a payment came from. */
	private static TLObject origin(TLObject payment) {
		List<TLObject> postings = Payments.postings(payment);
		TLObject first = postings.stream().filter(posting -> !Payments.isAssigned(posting)).findFirst().orElse(postings.isEmpty() ? null : postings.get(0));
		return first == null ? null : Payments.account(first);
	}

	private static List<TLObject> inArea(PreloadContext context, Collection<TLObject> objects, TLObject area) {
		List<TLObject> all = List.copyOf(objects);
		MetaElementUtil.preloadAttribute(context, all, Payments.AREA);
		return all.stream().filter(object -> object.tValueByName(Payments.AREA) == area).toList();
	}

	/** Whether the document belongs to the area and is not about to be read: the reading may settle everything. */
	private static boolean isSettled(TLObject document, TLObject area) {
		if (document == null || document.tValueByName(Payments.AREA) != area) {
			return false;
		}
		Object state = document.tValueByName("filingState");
		return state != filingState("pending") && state != filingState("reading");
	}

	private static Object filingState(String name) {
		return TLModelUtil.resolveQualifiedName("scriniarius:FilingState#" + name);
	}

	private static OpenItem ofDocument(OpenItemKind kind, TLObject document, String details, TLObject account) {
		Date date = (Date) document.tValueByName("documentDate");
		return new OpenItem(kind, document, (String) document.tValueByName("name"), details, List.of(), null, account,
			date == null ? (Date) document.tValueByName("added") : date, document);
	}

}
