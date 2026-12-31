/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.top_logic.basic.util.ResKey;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.objects.KnowledgeItem.State;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.model.export.PreloadContext;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.Resources;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.filing.TypeQueries;

import static com.top_logic.knowledge.search.ExpressionFactory.*;

/**
 * The portfolios of an area and their securities. The rules are kept by {@link PortfolioKeeper}, {@link PortfolioCheck} and
 * {@link SecurityCheck}.
 *
 * <p>
 * A portfolio is a dossier with a {@link #PORTFOLIO}. A security is the account of a dossier anywhere below it, with an
 * {@link #ISIN} or a {@link #WKN}: its postings count units besides the money.
 * </p>
 */
final class Portfolios {

	static final String PORTFOLIO = "portfolio";

	static final String NUMBER = "number";

	static final String INCOME = "income";

	static final String FEES = "fees";

	static final String TAXES = "taxes";

	/** The references of a portfolio to the dossiers for what a settlement has besides the security. */
	static final List<String> CATEGORIES = List.of(INCOME, FEES, TAXES);

	static final String ISIN = "isin";

	static final String WKN = "wkn";

	static final String QUANTITY = "quantity";

	static final String PRICE = "price";

	/** The security a posting on another account is for. */
	static final String SECURITY = "security";

	static final String MOVEMENT = "movement";

	static final String SPLIT = "split";

	static final String TRANSFER = "transfer";

	static final String NAME = "name";

	static final String PARENT = "parent";

	/** What a security is kept in: the parsers convert all amounts. */
	static final String CURRENCY = "EUR";

	private static final String TYPE = "scriniarius:Portfolio";

	private Portfolios() {
		// Static utility.
	}

	/** What makes the dossier a portfolio, <code>null</code> if it is none. */
	static TLObject portfolio(TLObject dossier) {
		return (TLObject) dossier.tValueByName(PORTFOLIO);
	}

	static boolean isSecurity(TLObject account) {
		return account != null && (account.tValueByName(ISIN) != null || account.tValueByName(WKN) != null);
	}

	/** Whether the posting is one of a trade or an income: it is on a security, or for one. */
	static boolean isOfSecurity(TLObject posting) {
		return posting.tValueByName(QUANTITY) != null || posting.tValueByName(SECURITY) != null;
	}

	/** The security the posting is on or for, <code>null</code> if it has nothing to do with any. */
	static TLObject securityOf(TLObject posting) {
		return posting.tValueByName(QUANTITY) != null ? Payments.account(posting) : (TLObject) posting.tValueByName(SECURITY);
	}

	/** How the units of the posting came or went, <code>null</code> for a trade. */
	static String movement(TLObject posting) {
		return posting.tValueByName(MOVEMENT) instanceof TLClassifier movement ? movement.getName() : null;
	}

	static TLObject movementNamed(String name) {
		return name == null ? null : (TLObject) TLModelUtil.resolveQualifiedName("scriniarius:HoldingChange#" + name);
	}

	/** The dossier of the portfolio the given one is in, or is itself, <code>null</code> if there is none. */
	static TLObject above(TLObject dossier) {
		Set<TLObject> seen = new HashSet<>();
		for (TLObject above = dossier; above != null && above.tValid() && seen.add(above); above = (TLObject) above.tValueByName(PARENT)) {
			if (portfolio(above) != null) {
				return above;
			}
		}
		return null;
	}

	/** The dossiers of all portfolios of the area. The database selects them: there are few. */
	static List<TLObject> ofArea(TLObject area) {
		Set<TLObject> found = new LinkedHashSet<>();
		PersistencyLayer.getKnowledgeBase().search(queryResolved(TypeQueries.allOfType((TLClass) TLModelUtil.findType(TYPE)), TLObject.class))
			.stream().filter(TLObject::tValid).map(TLObject::tContainer).filter(Objects::nonNull).forEach(found::add);
		// It does not know those of the running transaction.
		List<TLObject> dossiers = area.tReferers(Payments.part("scriniarius:Dossier", Payments.AREA)).stream().map(TLObject.class::cast).toList();
		try (PreloadContext context = new PreloadContext()) {
			MetaElementUtil.preloadAttribute(context, dossiers, PORTFOLIO);
			dossiers.stream().filter(dossier -> portfolio(dossier) != null && portfolio(dossier).tHandle().getState() != State.PERSISTENT).forEach(found::add);
		}
		return found.stream().filter(dossier -> dossier.tValid() && dossier.tValueByName(Payments.AREA) == area && portfolio(dossier) != null).toList();
	}

	/** The dossiers of the portfolios with the number: at most one, unless a script has just written a second one. */
	static List<TLObject> withNumber(TLObject area, String number) {
		return ofArea(area).stream().filter(dossier -> normalize(number).equals(normalize(portfolio(dossier).tValueByName(NUMBER)))).toList();
	}

	/** Banks write the same number with and without blanks. */
	static String normalize(Object number) {
		return number == null ? "" : number.toString().replaceAll("[\\s\\u00a0]+", "").toUpperCase(Locale.ROOT);
	}

	/**
	 * The securities of the portfolio, in no order.
	 *
	 * <p>
	 * It takes one look at the accounts of the area, whatever is booked on them.
	 * </p>
	 */
	static List<TLObject> securities(TLObject dossier) {
		return securitiesOfArea((TLObject) dossier.tValueByName(Payments.AREA)).stream().filter(account -> above(account.tContainer()) == dossier).toList();
	}

	static List<TLObject> securitiesOfArea(TLObject area) {
		if (area == null) {
			return List.of();
		}
		try (PreloadContext context = new PreloadContext()) {
			List<TLObject> accounts = Payments.objects(area.tReferers(Payments.accountArea()));
			MetaElementUtil.preloadAttribute(context, accounts, ISIN);
			MetaElementUtil.preloadAttribute(context, accounts, WKN);
			List<TLObject> result = accounts.stream().filter(Portfolios::isSecurity).toList();
			MetaElementUtil.reversePreloadAttribute(context, result, Payments.part("scriniarius:Dossier", Payments.ACCOUNT));
			return result.stream().filter(account -> account.tContainer() != null).toList();
		}
	}

	/** The security of the portfolio with the ISIN, or else with the WKN, <code>null</code> if there is none. */
	static TLObject find(Collection<TLObject> securities, String isin, String wkn) {
		TLObject result = isin == null ? null : securities.stream().filter(account -> isin.equals(account.tValueByName(ISIN))).findFirst().orElse(null);
		return result != null || wkn == null ? result : securities.stream()
			.filter(account -> wkn.equals(account.tValueByName(WKN)) && (isin == null || account.tValueByName(ISIN) == null)).findFirst().orElse(null);
	}

	/** Creates a security directly below the portfolio. A dossier that is there with its name and has no account is taken. */
	static TLObject createSecurity(TLObject dossier, String isin, String wkn, String name) {
		String known = name == null || name.isBlank() ? isin == null ? wkn : isin : name.strip().replaceAll("\\s+", " ");
		TLObject own = child(dossier, known);
		TLObject account = Payments.createAccount(own, CURRENCY);
		account.tUpdateByName(ISIN, isin);
		account.tUpdateByName(WKN, wkn);
		account.tUpdateByName(Loans.HAS_BALANCE, Boolean.TRUE);
		return account;
	}

	/**
	 * The account for the income, the fees or the taxes of the portfolio. The first time, a dossier for it is created directly below
	 * the portfolio.
	 */
	static TLObject category(TLObject dossier, String category) {
		TLObject portfolio = portfolio(dossier);
		TLObject result = (TLObject) portfolio.tValueByName(category);
		if (result == null || !result.tValid()) {
			result = child(dossier, Resources.getInstance().getString(name(category)));
			portfolio.tUpdateByName(category, result);
		}
		return Payments.accountOf(result) == null ? Payments.createAccount(result, CURRENCY) : Payments.accountOf(result);
	}

	/** The accounts for the income, the fees and the taxes of the portfolio a security is in. One may be for several of them. */
	static Map<String, TLObject> categories(TLObject security) {
		TLObject dossier = above(security.tContainer());
		Map<String, TLObject> result = new HashMap<>();
		if (dossier != null) {
			for (String category : CATEGORIES) {
				TLObject chosen = (TLObject) portfolio(dossier).tValueByName(category);
				result.put(category, chosen == null ? null : Payments.accountOf(chosen));
			}
		}
		return result;
	}

	/**
	 * What a posting for a security on another account is.
	 *
	 * <p>
	 * The account tells it, or if that is for several, what the settlement has booked it as. Of what a person has entered on such an account, what
	 * came in is an income, and what was paid a fee.
	 * </p>
	 *
	 * @param accounts
	 *        See {@link #categories}.
	 */
	static String categoryOf(TLObject posting, Map<String, TLObject> accounts) {
		List<String> fitting = fitting(posting, accounts);
		if (fitting.size() == 1) {
			return fitting.get(0);
		}
		List<String> possible = fitting.isEmpty() ? CATEGORIES : fitting;
		return BankRecords.sources(posting).stream().map(BankRecords::key).flatMap(key -> possible.stream().filter(category -> key.contains("/" + category + "/")))
			.findFirst().orElseGet(() -> possible.contains(INCOME) && Cents.ofPosting(posting) < 0 ? INCOME : possible.contains(FEES) ? FEES : possible.get(0));
	}

	/** Whether the account does not tell what the posting is, so that {@link #categoryOf} looks at its sources. */
	static boolean isCategoryUnclear(TLObject posting, Map<String, TLObject> accounts) {
		return fitting(posting, accounts).size() != 1;
	}

	private static List<String> fitting(TLObject posting, Map<String, TLObject> accounts) {
		TLObject account = Payments.account(posting);
		return CATEGORIES.stream().filter(category -> accounts.get(category) == account).toList();
	}

	private static ResKey name(String category) {
		return switch (category) {
			case INCOME -> I18NConstants.PORTFOLIO_INCOME;
			case FEES -> I18NConstants.PORTFOLIO_FEES;
			default -> I18NConstants.PORTFOLIO_TAXES;
		};
	}

	/** The dossier with the name directly below another one that can get an account. */
	private static TLObject child(TLObject dossier, String name) {
		TLObject present = Payments.referers(dossier, Payments.part("scriniarius:Dossier", PARENT)).stream()
			.filter(child -> name.equals(child.tValueByName(NAME)) && Payments.accountOf(child) == null && Contracts.contract(child) == null && portfolio(child) == null)
			.findFirst().orElse(null);
		if (present != null) {
			return present;
		}
		TLObject result = BankRecords.create("Dossier", null);
		// No handler is called for what a handler creates.
		result.tUpdateByName(Payments.AREA, Contracts.area(dossier));
		result.tUpdateByName(NAME, name);
		result.tUpdateByName(PARENT, dossier);
		return result;
	}

	/** The documents about the portfolio, i.e. their parts {@link BankRecords#BANK_DOCUMENT}. */
	static List<TLObject> documents(TLObject dossier) {
		return Payments.objects(dossier.tReferers(documentsPart()));
	}

	static TLReference documentsPart() {
		return Payments.part("scriniarius:SecuritiesDocument", PORTFOLIO);
	}

	/** The postings on other accounts that are for the security. */
	static List<TLObject> about(TLObject security) {
		return Payments.referers(security, Payments.part("scriniarius:Posting", SECURITY));
	}

	/** Refuses a place outside of any portfolio for a security in the dossier or below it. */
	static void checkPlace(TLObject dossier) {
		if (above(dossier) != null) {
			return;
		}
		Set<TLObject> seen = new LinkedHashSet<>(List.of(dossier));
		List<TLObject> next = List.of(dossier);
		while (!next.isEmpty()) {
			for (TLObject child : next) {
				if (isSecurity(Payments.accountOf(child))) {
					throw new TopLogicException(I18NConstants.ERROR_SECURITY_WITHOUT_PORTFOLIO__DOSSIER.fill(child));
				}
			}
			next = next.stream().flatMap(child -> Payments.referers(child, Payments.part("scriniarius:Dossier", PARENT)).stream())
				.filter(child -> portfolio(child) == null && seen.add(child)).toList();
		}
	}

}
