/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Collection;

import com.top_logic.model.TLObject;
import com.top_logic.util.error.TopLogicException;

/**
 * Amounts of money are stored as decimal numbers with two places, and added and compared as whole cents: 0.10 and 0.20
 * are not 0.30 as floating point numbers.
 */
final class Cents {

	/** Beyond it, a floating point number does not tell the cents any more. */
	private static final double LIMIT = 1e13;

	/** What calculating with floating point numbers may leave, far below a tenth of a cent. */
	private static final double NOISE = 1e-6;

	private Cents() {
		// Static utility.
	}

	/** Whether the amount is a number with at most two decimals. */
	static boolean isExact(double amount) {
		return Math.abs(amount) < LIMIT && Math.abs(amount - toAmount(round(amount))) < Math.max(NOISE, 2 * Math.ulp(amount));
	}

	/** The cents of an amount with at most two decimals, any other is refused. */
	static long of(double amount) {
		if (!isExact(amount)) {
			throw new TopLogicException(I18NConstants.ERROR_NO_CENTS__AMOUNT.fill(Double.valueOf(amount)));
		}
		return round(amount);
	}

	/** The cents next to the amount. */
	static long round(double amount) {
		return Math.round(amount * 100);
	}

	/** The amount of the given cents. */
	static double toAmount(long cents) {
		return cents / 100.0;
	}

	/** The sum of the amounts of the postings. What is no amount is refused by {@link AmountCheck}. */
	static long sum(Collection<TLObject> postings) {
		return postings.stream().mapToLong(Cents::ofPosting).sum();
	}

	/** The amount of the posting, zero without one. */
	static long ofPosting(TLObject posting) {
		return posting.tValueByName(Payments.AMOUNT) instanceof Number amount ? round(amount.doubleValue()) : 0;
	}

}
