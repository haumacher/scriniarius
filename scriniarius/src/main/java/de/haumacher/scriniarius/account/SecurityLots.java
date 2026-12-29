/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.haumacher.scriniarius.account.SecuritySheet.Line;
import de.haumacher.scriniarius.account.YearlyGains.Exchange;
import de.haumacher.scriniarius.account.YearlyGains.Position;

/**
 * Which purchases the units of the securities of a portfolio come from, and what each sale has brought: {@link Lots}, fed with the lines of the
 * {@link SecuritySheet}. Pure arithmetic without access to the archive.
 *
 * <p>
 * What a purchase cost contains its fees, what a sale brought is without them. Taxes are not looked at. Units that came in an exchange within the
 * portfolio take over the purchases of those that were given for them. The key of each lot and each sale is its {@link Line}.
 * </p>
 */
final class SecurityLots {

	private SecurityLots() {
		// Static utility.
	}

	/** The lots of each security. All securities of the portfolio are needed for the exchanges between them. */
	static <S, K> Map<S, Lots> of(Map<S, Position<K>> positions) {
		Map<S, Lots> result = new LinkedHashMap<>();
		Map<S, Integer> next = new HashMap<>();
		Set<K> expected = new HashSet<>();
		Map<K, List<Lots.Slice>> given = new HashMap<>();
		positions.forEach((security, position) -> {
			result.put(security, new Lots());
			next.put(security, Integer.valueOf(0));
			position.lines().stream().filter(line -> line.event() != null && line.quantity() < 0).forEach(line -> expected.add(line.event().key()));
		});
		boolean isForced = false;
		boolean isDone;
		do {
			boolean isProgress = false;
			isDone = true;
			for (Map.Entry<S, Position<K>> entry : positions.entrySet()) {
				List<Line<K>> lines = entry.getValue().lines();
				int index = next.get(entry.getKey()).intValue();
				while (index < lines.size()) {
					Line<K> line = lines.get(index);
					Exchange<K> exchange = line.event() == null || line.quantity() < 0 ? null : entry.getValue().exchanges().get(line.event().key());
					boolean isWaiting = exchange != null && expected.contains(exchange.other()) && !given.containsKey(exchange.other());
					if (isWaiting && !isForced) {
						break;
					}
					// Two that wait for each other: nobody can say what came first.
					isForced = false;
					book(result.get(entry.getKey()), line, entry.getValue(), exchange == null ? null : given.get(exchange.other()), given);
					isProgress = true;
					index++;
				}
				next.put(entry.getKey(), Integer.valueOf(index));
				isDone &= index == lines.size();
			}
			isForced = !isProgress;
		} while (!isDone);
		return result;
	}

	private static <K> void book(Lots lots, Line<K> line, Position<K> position, List<Lots.Slice> received, Map<K, List<Lots.Slice>> given) {
		if (line.event() == null) {
			if (line.quantity() > 0) {
				lots.open(line, line.day(), line.quantity(), line.cost());
			} else {
				lots.transferOut(line, line.day(), -line.quantity(), 0);
			}
			return;
		}
		double cost = line.event().cost();
		switch (line.event().movement()) {
			case SPLIT -> lots.split(line, line.day(), line.quantity());
			case TRADE -> {
				double withFee = cost + position.fee(line.event().key());
				if (line.quantity() > 0) {
					lots.open(line, line.day(), line.quantity(), withFee);
				} else {
					lots.sell(line, line.day(), -line.quantity(), -withFee);
				}
			}
			case TRANSFER -> {
				if (line.quantity() < 0) {
					lots.transferOut(line, line.day(), -line.quantity(), 0);
					given.put(line.event().key(), lots.slices(line));
				} else if (Double.isNaN(cost) && received != null && !received.isEmpty()) {
					lots.inherit(line, line.quantity(), received, 0);
				} else {
					lots.open(line, line.day(), line.quantity(), cost);
				}
			}
		}
	}

}
