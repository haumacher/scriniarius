/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.pages;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * How the pages of a file are arranged while they are edited.
 *
 * <p>
 * An arrangement is never changed; each operation gives a new one, or the same if it changes
 * nothing. A page is addressed by its number in the original file, from 1.
 * </p>
 */
final class PageArrangement {

	/**
	 * A page in its place.
	 *
	 * @param page
	 *        The number the page has in the original file.
	 * @param rotation
	 *        By how many degrees it is turned clockwise: 0, 90, 180 or 270.
	 * @param first
	 *        Whether a new document begins with it.
	 */
	private record Place(int page, int rotation, boolean first) {
		Place first(boolean value) {
			return new Place(page, rotation, value);
		}
	}

	/** How many pages the original file has. */
	private final int _count;

	private final List<Place> _places;

	private PageArrangement(int count, List<Place> places) {
		_count = count;
		_places = List.copyOf(places);
	}

	/** The pages as they are. */
	static PageArrangement original(int count) {
		List<Place> places = new ArrayList<>(count);
		for (int page = 1; page <= count; page++) {
			places.add(new Place(page, 0, page == 1));
		}
		return new PageArrangement(count, places);
	}

	PageArrangement turn(int page) {
		return with(page, place -> new Place(page, (place.rotation() + 90) % 360, place.first()));
	}

	/** Lets a new document begin with the page, or no longer. */
	PageArrangement split(int page) {
		return position(page) <= 0 ? this : with(page, place -> place.first(!place.first()));
	}

	PageArrangement delete(int page) {
		if (!canLeave(page)) {
			return this;
		}
		List<Place> places = new ArrayList<>(_places);
		int position = position(page);
		if (places.remove(position).first()) {
			// The next one leads its document from now on.
			places.set(position, places.get(position).first(true));
		}
		return new PageArrangement(_count, places);
	}

	/** Whether another page stays in the document of this one when it leaves. */
	boolean canLeave(int page) {
		int position = position(page);
		return position >= 0 && !(_places.get(position).first() && endsBefore(position + 1));
	}

	private boolean endsBefore(int position) {
		return position >= _places.size() || _places.get(position).first();
	}

	boolean canMoveEarlier(int page) {
		int position = position(page);
		return position > 0 && (!_places.get(position).first() || canLeave(page));
	}

	boolean canMoveLater(int page) {
		int position = position(page);
		return position >= 0 && position < _places.size() - 1 && (!endsBefore(position + 1) || canLeave(page));
	}

	/**
	 * Moves the page before the one it follows. The first page of a document becomes the last one of
	 * the document before.
	 */
	PageArrangement earlier(int page) {
		if (!canMoveEarlier(page)) {
			return this;
		}
		int position = position(page);
		List<Place> places = new ArrayList<>(_places);
		Place moved = places.get(position);
		if (moved.first()) {
			places.set(position, moved.first(false));
			places.set(position + 1, places.get(position + 1).first(true));
		} else {
			swap(places, position - 1);
		}
		return new PageArrangement(_count, places);
	}

	/**
	 * Moves the page behind the one that follows. The last page of a document becomes the first one of
	 * the next.
	 */
	PageArrangement later(int page) {
		if (!canMoveLater(page)) {
			return this;
		}
		int position = position(page);
		List<Place> places = new ArrayList<>(_places);
		if (endsBefore(position + 1)) {
			places.set(position, places.get(position).first(true));
			places.set(position + 1, places.get(position + 1).first(false));
		} else {
			swap(places, position);
		}
		return new PageArrangement(_count, places);
	}

	/** Swaps two pages of one document. */
	private static void swap(List<Place> places, int position) {
		Place one = places.get(position);
		Place other = places.get(position + 1);
		places.set(position, other.first(one.first()));
		places.set(position + 1, one.first(false));
	}

	private PageArrangement with(int page, UnaryOperator<Place> change) {
		int position = position(page);
		if (position < 0) {
			return this;
		}
		List<Place> places = new ArrayList<>(_places);
		places.set(position, change.apply(places.get(position)));
		return new PageArrangement(_count, places);
	}

	private int position(int page) {
		for (int n = 0; n < _places.size(); n++) {
			if (_places.get(n).page() == page) {
				return n;
			}
		}
		return -1;
	}

	/** The numbers of the pages in their order. */
	List<Integer> pages() {
		return _places.stream().map(Place::page).toList();
	}

	int rotation(int page) {
		int position = position(page);
		return position < 0 ? 0 : _places.get(position).rotation();
	}

	/** Whether a new document begins with the page. */
	boolean isSplit(int page) {
		int position = position(page);
		return position > 0 && _places.get(position).first();
	}

	/** The number of the document the page is in, from 1. */
	int part(int page) {
		return (int) _places.subList(0, position(page) + 1).stream().filter(Place::first).count();
	}

	/** The number of the page in its document, from 1. */
	int number(int page) {
		int position = position(page);
		int start = position;
		while (start > 0 && !_places.get(start).first()) {
			start--;
		}
		return position - start + 1;
	}

	int partCount() {
		return (int) _places.stream().filter(Place::first).count();
	}

	int deletedCount() {
		return _count - _places.size();
	}

	boolean isChanged() {
		return !equals(original(_count));
	}

	/** The pages of each document. */
	List<List<PageFile.Page>> parts() {
		List<List<PageFile.Page>> result = new ArrayList<>();
		for (Place place : _places) {
			if (place.first()) {
				result.add(new ArrayList<>());
			}
			result.get(result.size() - 1).add(new PageFile.Page(place.page() - 1, place.rotation()));
		}
		return result;
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof PageArrangement arrangement && arrangement._count == _count
			&& arrangement._places.equals(_places);
	}

	@Override
	public int hashCode() {
		return _places.hashCode();
	}

}
