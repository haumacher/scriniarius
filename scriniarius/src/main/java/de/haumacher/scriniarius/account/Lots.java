/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The lots of one position by the rule "first in, first out": what was acquired first is disposed of
 * first. Pure arithmetic without access to the books; {@link SecuritySheet} feeds it with what is booked and
 * calculated for a security, in the order of the days.
 *
 * <ul>
 * <li>{@link #open An acquisition} (buy, opening balance, transfer in) opens a lot with its quantity
 * and its cost.</li>
 * <li>{@link #sell A sale} consumes the oldest lots. Its gain is its proceeds minus the cost of what
 * it consumed.</li>
 * <li>{@link #transferOut A transfer out} consumes the oldest lots at their cost: no gain but its own
 * costs.</li>
 * <li>{@link #inherit An exchange} moves the lots of the shares given away to the ones received.</li>
 * <li>{@link #split A split} changes the quantity of all open lots by one factor; their cost stays,
 * so the cost per unit changes.</li>
 * <li>{@link #adjust An adjustment} changes the cost of the open lots without changing their
 * quantity (a repayment of capital).</li>
 * </ul>
 *
 * <p>
 * Nothing here fails on books that are incomplete: a disposal of more than the lots hold consumes
 * what is there, counts the rest with a cost of zero and records it as {@link #uncovered()}. A cost
 * nobody knows is {@link Double#NaN}: so is then whatever depends on it, the cost basis as long as something of the
 * lot is left, and the gain of a sale that takes from it.
 * </p>
 */
final class Lots {

	/**
	 * A lot: what one acquisition brought, and what is left of it.
	 *
	 * @param key
	 *        What the caller identifies the acquisition by (its posting).
	 * @param day
	 *        The day of the acquisition.
	 * @param quantity
	 *        The quantity acquired, in the units of today: a later split has changed it.
	 * @param cost
	 *        What the acquired quantity cost, including the costs of the acquisition.
	 * @param remaining
	 *        The quantity that is not disposed of yet.
	 * @param remainingCost
	 *        The cost of the remaining quantity.
	 */
	record Lot(Object key, LocalDate day, double quantity, double cost, double remaining, double remainingCost) {

		/** The cost of one unit of the lot, 0 for a lot without quantity. */
		double unitCost() {
			return quantity == 0 ? 0 : cost / quantity;
		}

		/** Whether something of the lot is left. */
		boolean isOpen() {
			return remaining >= Units.TOLERANCE;
		}
	}

	/**
	 * A disposal: a sale or a transfer out.
	 *
	 * @param key
	 *        What the caller identifies the disposal by (its posting).
	 * @param day
	 *        The day of the disposal.
	 * @param quantity
	 *        The quantity disposed of (positive).
	 * @param proceeds
	 *        What the sale brought after its own costs; for a transfer the cost of what left.
	 * @param cost
	 *        The cost of the lots consumed.
	 * @param gain
	 *        Proceeds minus cost; for a transfer minus its own costs.
	 * @param uncovered
	 *        The part of the quantity no lot was there for; it is contained in the gain with a cost
	 *        of zero.
	 * @param transfer
	 *        Whether the quantity was transferred out instead of sold.
	 */
	record Disposal(Object key, LocalDate day, double quantity, double proceeds, double cost, double gain,
			double uncovered, boolean transfer) {
		// Pure data.
	}

	/**
	 * What a disposal took from one lot.
	 *
	 * @param day
	 *        The day the lot was acquired.
	 * @param quantity
	 *        The quantity taken.
	 * @param cost
	 *        Its cost.
	 */
	record Slice(LocalDate day, double quantity, double cost) {
		// Pure data.
	}

	private static final class Open {
		final Object _key;

		final LocalDate _day;

		double _quantity;

		double _cost;

		double _remaining;

		double _remainingCost;

		Open(Object key, LocalDate day, double quantity, double cost) {
			_key = key;
			_day = day;
			_quantity = quantity;
			_cost = cost;
			_remaining = quantity;
			_remainingCost = cost;
		}

		boolean isOpen() {
			return _remaining >= Units.TOLERANCE;
		}
	}

	private final List<Open> _lots = new ArrayList<>();

	private final List<Disposal> _disposals = new ArrayList<>();

	private final Map<Object, List<Slice>> _slices = new IdentityHashMap<>();

	private double _uncovered;

	/**
	 * An acquisition opens a lot.
	 *
	 * @param quantity
	 *        The quantity acquired (positive).
	 * @param cost
	 *        What it cost, including the costs of the acquisition.
	 */
	void open(Object key, LocalDate day, double quantity, double cost) {
		_lots.add(new Open(key, day, quantity, cost));
	}

	/**
	 * Shares that came in exchange for others take over the lots given away: their days and their
	 * cost, the quantity scaled to what came in. They take their place by the day of the first
	 * acquisition.
	 *
	 * @param quantity
	 *        The quantity that came in (positive).
	 * @param slices
	 *        What was given away for it, not empty.
	 * @param costs
	 *        The costs of the exchange itself, shared by quantity.
	 */
	void inherit(Object key, double quantity, List<Slice> slices, double costs) {
		double given = slices.stream().mapToDouble(Slice::quantity).sum();
		for (Slice slice : slices) {
			double share = slice.quantity() / given;
			Open lot = new Open(key, slice.day(), quantity * share, slice.cost() + costs * share);
			int index = 0;
			while (index < _lots.size() && !after(_lots.get(index)._day, slice.day())) {
				index++;
			}
			_lots.add(index, lot);
		}
	}

	private static boolean after(LocalDate day, LocalDate other) {
		return day != null && other != null && day.isAfter(other);
	}

	/** What the disposal with the given key took from the lots, empty if it took nothing. */
	List<Slice> slices(Object key) {
		return _slices.getOrDefault(key, List.of());
	}

	/**
	 * A sale consumes the oldest lots.
	 *
	 * @param quantity
	 *        The quantity sold (positive).
	 * @param proceeds
	 *        What the sale brought, after its own costs.
	 * @return The disposal with its gain.
	 */
	Disposal sell(Object key, LocalDate day, double quantity, double proceeds) {
		double[] consumed = consume(key, quantity);
		Disposal disposal = new Disposal(key, day, quantity, proceeds, consumed[0], proceeds - consumed[0], consumed[1], false);
		_disposals.add(disposal);
		return disposal;
	}

	/**
	 * A transfer out consumes the oldest lots at their cost.
	 *
	 * @param quantity
	 *        The quantity transferred (positive).
	 * @param costs
	 *        The costs of the transfer itself: its only result.
	 * @return The disposal.
	 */
	Disposal transferOut(Object key, LocalDate day, double quantity, double costs) {
		double[] consumed = consume(key, quantity);
		Disposal disposal = new Disposal(key, day, quantity, consumed[0], consumed[0], -costs, consumed[1], true);
		_disposals.add(disposal);
		return disposal;
	}

	/**
	 * A split (or a merger of shares): the quantity of the position changes by the given quantity
	 * without a payment. The open lots are scaled by one factor, their cost stays.
	 *
	 * @param delta
	 *        The quantity added (positive) or taken (negative).
	 * @return Whether there was a position to split. Without one, an added quantity is a lot without
	 *         cost, and a taken one is uncovered.
	 */
	boolean split(Object key, LocalDate day, double delta) {
		double held = quantity();
		if (held < Units.TOLERANCE || held + delta < -Units.TOLERANCE) {
			if (delta > 0) {
				open(key, day, delta, 0);
			} else {
				consume(key, -delta);
			}
			return false;
		}
		double factor = (held + delta) / held;
		for (Open lot : _lots) {
			if (lot.isOpen()) {
				// The whole lot in the units after the split, so that it stays comparable with what is left.
				lot._quantity *= factor;
				lot._remaining *= factor;
			}
		}
		return true;
	}

	/**
	 * Changes the cost of the open lots, each by its share of the quantity held: a payment that
	 * belongs to the position without changing its quantity.
	 *
	 * @param value
	 *        What was paid (positive: the cost increases) or received (negative).
	 */
	void adjust(Object key, LocalDate day, double value) {
		double held = quantity();
		if (held < Units.TOLERANCE) {
			// Nothing is held: what was received is a gain, what was paid a loss.
			_disposals.add(new Disposal(key, day, 0, -value, 0, -value, 0, false));
			return;
		}
		for (Open lot : _lots) {
			if (lot.isOpen()) {
				double share = value * lot._remaining / held;
				lot._cost += share;
				lot._remainingCost += share;
			}
		}
	}

	/** Consumes the oldest lots; returns the cost consumed and the quantity no lot was there for. */
	private double[] consume(Object key, double quantity) {
		List<Slice> slices = _slices.computeIfAbsent(key, x -> new ArrayList<>());
		double open = quantity;
		double cost = 0;
		for (Open lot : _lots) {
			if (open < Units.TOLERANCE) {
				break;
			}
			if (!lot.isOpen()) {
				continue;
			}
			if (lot._remaining - open < Units.TOLERANCE) {
				// The rest of the lot, with all of its cost: no remainder of a rounding stays behind.
				slices.add(new Slice(lot._day, lot._remaining, lot._remainingCost));
				open -= lot._remaining;
				cost += lot._remainingCost;
				lot._remaining = 0;
				lot._remainingCost = 0;
			} else {
				double part = lot._remainingCost * open / lot._remaining;
				slices.add(new Slice(lot._day, open, part));
				cost += part;
				lot._remaining -= open;
				lot._remainingCost -= part;
				open = 0;
			}
		}
		double uncovered = open < Units.TOLERANCE ? 0 : open;
		_uncovered += uncovered;
		return new double[] { cost, uncovered };
	}

	/** All lots in the order they were opened, also those that are consumed. */
	List<Lot> lots() {
		List<Lot> result = new ArrayList<>();
		for (Open lot : _lots) {
			result.add(new Lot(lot._key, lot._day, lot._quantity, lot._cost, lot.isOpen() ? lot._remaining : 0,
				lot.isOpen() ? lot._remainingCost : 0));
		}
		return result;
	}

	/** All disposals in their order. */
	List<Disposal> disposals() {
		return Collections.unmodifiableList(_disposals);
	}

	/** The quantity the open lots hold. */
	double quantity() {
		double sum = 0;
		for (Open lot : _lots) {
			if (lot.isOpen()) {
				sum += lot._remaining;
			}
		}
		return sum;
	}

	/** The cost of the open lots: the cost basis of the position. */
	double costBasis() {
		double sum = 0;
		for (Open lot : _lots) {
			if (lot.isOpen()) {
				sum += lot._remainingCost;
			}
		}
		return sum;
	}

	/** The quantity that was disposed of without a lot: the books lack an acquisition. */
	double uncovered() {
		return _uncovered;
	}
}
