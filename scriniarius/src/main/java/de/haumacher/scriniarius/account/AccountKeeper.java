/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.service.event.Modification;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.TLChangeHandler;
import com.top_logic.model.annotate.TLLifecycleHandler;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.util.error.TopLogicException;

/**
 * Keeps accounts and their payments together, whoever changes an account.
 *
 * <ul>
 * <li>An account that is deleted, e.g. with its dossier, takes its postings along. The payments become open. One that
 * was booked on no other account is deleted: nothing would be left of it.</li>
 * <li>An account that is taken out of its dossier is deleted: nobody could see it any more.</li>
 * <li>A payment that stays open is booked on the same line again when the documents that state it are: it remembers them.
 * The documents wait for an account then.</li>
 * <li>The currency of an account stays once something is booked on it, or a contract states amounts in it.</li>
 * <li>The account of a contract stays as long as the contract, and is none of a bank. That of a loan has a balance: the debt.</li>
 * <li>The IBAN is stored in capitals without blanks. The documents of the area that wait for it are booked in the same
 * change.</li>
 * <li>When an account comes, gets an IBAN or goes, the open payments of the area are compared with the marks again, see
 * {@link AutomaticAssignment}.</li>
 * </ul>
 */
public class AccountKeeper implements TLLifecycleHandler, TLChangeHandler {

	@Override
	public void created(TLObject account, CommitActions commitActions) {
		if (account.tContainer() == null) {
			throw new TopLogicException(I18NConstants.ERROR_ACCOUNT_ALONE);
		}
		Contracts.checkAccount(account.tContainer());
		securityChanged(account);
		ibanChanged(account, commitActions);
	}

	/** Banks write the numbers of securities in capitals. A security is something one has. */
	private static void securityChanged(TLObject account) {
		for (String name : List.of(Portfolios.ISIN, Portfolios.WKN)) {
			String number = Portfolios.normalize(account.tValueByName(name));
			BankRecords.update(account, name, number.isEmpty() ? null : number);
		}
		if (Portfolios.isSecurity(account)) {
			BankRecords.update(account, Loans.HAS_BALANCE, Boolean.TRUE);
			Portfolios.checkPlace(account.tContainer());
		}
	}

	private static void ibanChanged(TLObject account, CommitActions commit) {
		BankRecords.update(account, BankRecords.IBAN, IbanCheck.normalize(account.tValueByName(BankRecords.IBAN)));
		TLObject area = (TLObject) account.tValueByName(Payments.AREA);
		if (area != null && account.tValueByName(BankRecords.IBAN) != null) {
			// A document that is booked at the same time does not find the account, see BankImport.
			area.tTouch();
		}
		BankImport.bookWaiting(account);
		if (area != null && account.tValueByName(BankRecords.IBAN) != null) {
			Settlements.match(area);
		}
		AutomaticAssignment.compareAgain(area, commit);
	}

	/** A line of a document that is lost with its posting. */
	private record Line(TLObject payment, TLObject document, String key, Integer number) {

		void remember() {
			if (payment.tValid() && document.tValid()) {
				TLObject source = BankRecords.createSource(payment, document, key);
				source.tUpdateByName(BankRecords.LINE, number);
				BankRecords.append(payment, BankRecords.FORMER_SOURCES, source);
			}
		}

	}

	@Override
	public Modification deleting(TLObject account, CommitActions commitActions) {
		List<TLObject> postings = Payments.ofAccount(account);
		List<TLObject> documents = BankRecords.bookedOn(account);
		// With what a person has deleted of them before: as soon as the account is gone, nothing tells that from what goes with it.
		Map<TLObject, Set<String>> settlements = new HashMap<>();
		Settlements.documentsOn(account).forEach(document -> settlements.put(document, BankImport.keysOfDeleted(document)));
		if (postings.isEmpty() && documents.isEmpty() && settlements.isEmpty()) {
			return Modification.NONE;
		}
		List<TLObject> payments;
		List<Line> lines = new ArrayList<>();
		Set<TLObject> assigned = new HashSet<>();
		try (PreloadContext context = new PreloadContext()) {
			BankRecords.preloadSources(context, postings);
			payments = postings.stream().map(TLObject::tContainer).filter(x -> x != null).distinct().toList();
			payments.stream().filter(payment -> !Payments.assigned(payment).isEmpty()).forEach(assigned::add);
			for (TLObject posting : postings) {
				if (posting.tContainer() != null && !Portfolios.isOfSecurity(posting)) {
					BankRecords.sources(posting).forEach(source -> lines.add(new Line(posting.tContainer(), BankRecords.document(source),
						BankRecords.key(source), (Integer) source.tValueByName(BankRecords.LINE))));
				}
			}
		}
		return () -> {
			// First, so that nothing is left of them for the accounts that stay.
			settlements.forEach((document, deleted) -> {
				if (document.tValid()) {
					Settlements.accountLost(document, deleted);
				}
			});
			payments.stream().filter(TLObject::tValid).forEach(Payments::settle);
			payments.stream().filter(TLObject::tValid).forEach(payment -> AutomaticAssignment.accountLost(payment, assigned.contains(payment)));
			lines.forEach(Line::remember);
			documents.stream().filter(TLObject::tValid).forEach(BankImport::accountLost);
		};
	}

	@Override
	public void changed(TLObject object, TLStructuredTypePart attribute, Object oldValue, Object newValue, CommitActions commitActions) {
		if (attribute.getName().equals(Payments.CURRENCY)) {
			if (!Payments.ofAccount(object).isEmpty()) {
				throw new TopLogicException(I18NConstants.ERROR_CURRENCY_FIXED__ACCOUNT.fill(object));
			}
			if (object.tContainer() != null && Contracts.contract(object.tContainer()) != null) {
				throw new TopLogicException(I18NConstants.ERROR_CURRENCY_OF_CONTRACT__ACCOUNT.fill(object));
			}
			if (object.tContainer() != null && !Loans.withInterestOn(object.tContainer()).isEmpty()) {
				throw new TopLogicException(I18NConstants.ERROR_CURRENCY_OF_INTEREST__ACCOUNT.fill(object));
			}
		} else if (attribute.getName().equals(Loans.HAS_BALANCE)) {
			if (!Boolean.TRUE.equals(newValue) && Portfolios.isSecurity(object)) {
				throw new TopLogicException(I18NConstants.ERROR_BALANCE_OF_SECURITY__DOSSIER.fill(object.tContainer()));
			}
			if (!Boolean.TRUE.equals(newValue) && Loans.isLoan(object.tContainer())) {
				throw new TopLogicException(I18NConstants.ERROR_BALANCE_OF_LOAN__DOSSIER.fill(object.tContainer()));
			}
		} else if (attribute.getName().equals(Portfolios.ISIN) || attribute.getName().equals(Portfolios.WKN)) {
			securityChanged(object);
		} else if (attribute.getName().equals(BankRecords.IBAN)) {
			if (object.tContainer() != null) {
				Contracts.checkAccount(object.tContainer());
			}
			ibanChanged(object, commitActions);
		} else if (oldValue instanceof TLObject account) {
			if (newValue == null && Contracts.contract(object) != null) {
				throw new TopLogicException(I18NConstants.ERROR_ACCOUNT_OF_CONTRACT__DOSSIER.fill(object));
			}
			if (account.tValid() && account.tContainer() == null) {
				account.tDelete();
			}
			// Another one that fits a payment, too, may be the only one now.
			AutomaticAssignment.compareAgain((TLObject) object.tValueByName(Payments.AREA), commitActions);
		}
	}

}
