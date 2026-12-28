package de.haumacher.scriniarius.webdav;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import jakarta.servlet.http.HttpServletResponse;

import de.haumacher.scriniarius.webdav.WebDavService.Refusal;

/**
 * The conditions a request makes with the headers <code>If-Match</code>, <code>If-None-Match</code>
 * (RFC 9110) and <code>If</code> (RFC 4918).
 */
final class Conditions {

	private static final int MAX_LENGTH = 16 * 1024;

	/**
	 * What the conditions are about.
	 *
	 * @param exists
	 *        Whether there is something.
	 * @param empty
	 *        Whether that is an empty file the client created itself. To <code>If-None-Match</code> it
	 *        is not there, so that a client can create a file and then send the content.
	 * @param etag
	 *        Its entity tag, <code>null</code> if it has none.
	 * @param token
	 *        The token of its lock, <code>null</code> without a lock of the current account.
	 */
	record State(boolean exists, boolean empty, String etag, String token) {
		static final State NOTHING = new State(false, false, null, null);
	}

	/** A condition of the header <code>If</code>: the token of a lock or an entity tag. */
	private record Term(boolean not, boolean tag, String value) {
		boolean holds(State state) {
			// A weak tag promises too little to change a file: it never matches.
			return not != value.equals(tag ? state.etag() : state.token());
		}
	}

	/** Terms that have to hold together, for the resource of the request if none is named. */
	private record Terms(String resource, List<Term> terms) {
		boolean hold(State state) {
			return terms.stream().allMatch(term -> term.holds(state));
		}
	}

	/** Without the header <code>null</code>, empty for <code>*</code>. */
	private final List<String> _match;

	private final List<String> _noneMatch;

	/** The header is fulfilled if one of its lists is; without the header there is none. */
	private final List<Terms> _if;

	/**
	 * Reads the headers, each <code>null</code> if the request does not have it.
	 *
	 * @throws Refusal
	 *         If one is malformed.
	 */
	Conditions(String match, String noneMatch, String condition) {
		_match = match == null ? null : new Reader(match).tags();
		_noneMatch = noneMatch == null ? null : new Reader(noneMatch).tags();
		_if = condition == null ? List.of() : new Reader(condition).lists();
	}

	/** Whether the request proves to hold the lock with the given token. */
	boolean names(String token) {
		return _if.stream().flatMap(list -> list.terms().stream()).anyMatch(term -> !term.tag() && term.value().equals(token));
	}

	/**
	 * Whether the conditions hold.
	 *
	 * <p>
	 * A client that moves a file onto another one can mean either with a tag or token. Both tell
	 * files apart, so a condition is fulfilled by the one it fits.
	 * </p>
	 *
	 * @param source
	 *        What the address of the request names.
	 * @param destination
	 *        What the request puts something onto; the same as the source if it names no other place.
	 * @param resources
	 *        What is found under an address within the header <code>If</code>.
	 */
	boolean hold(State source, State destination, Function<String, State> resources) {
		if (_match != null && !matches(_match, source) && !matches(_match, destination)) {
			return false;
		}
		if (_noneMatch != null) {
			if (_noneMatch.isEmpty() ? destination.exists() && !destination.empty()
				: matchesWeakly(_noneMatch, source) || matchesWeakly(_noneMatch, destination)) {
				return false;
			}
		}
		return _if.isEmpty() || _if.stream().anyMatch(list -> list.resource() == null
			? list.hold(source) || list.hold(destination) : list.hold(resources.apply(list.resource())));
	}

	/** Whether the header <code>If-None-Match</code> says that the client has the file with the given tag already. */
	boolean isKnown(String etag) {
		return _noneMatch != null
			&& (_noneMatch.isEmpty() || matchesWeakly(_noneMatch, new State(true, false, etag, null)));
	}

	private static boolean matches(List<String> tags, State state) {
		return tags.isEmpty() ? state.exists() : state.etag() != null && tags.contains(state.etag());
	}

	private static boolean matchesWeakly(List<String> tags, State state) {
		return state.etag() != null && (tags.contains(state.etag()) || tags.contains("W/" + state.etag()));
	}

	/** Reads the text of a header. */
	private static final class Reader {

		private final String _text;

		private int _pos;

		Reader(String text) {
			if (text.length() > MAX_LENGTH) {
				throw malformed();
			}
			_text = text;
		}

		/** The entity tags, separated by commas; empty for <code>*</code>. */
		List<String> tags() {
			if (_text.strip().equals("*")) {
				return List.of();
			}
			List<String> result = new ArrayList<>();
			do {
				result.add(tag());
			} while (skip(','));
			end();
			return result;
		}

		List<Terms> lists() {
			List<Terms> result = new ArrayList<>();
			String resource = null;
			do {
				if (skip('<')) {
					resource = until('>');
				}
				expect('(');
				List<Term> terms = new ArrayList<>();
				do {
					terms.add(term());
				} while (!skip(')'));
				result.add(new Terms(resource, terms));
			} while (more());
			return result;
		}

		private Term term() {
			more();
			boolean not = _text.regionMatches(true, _pos, "Not", 0, 3);
			if (not) {
				_pos += 3;
			}
			if (skip('<')) {
				return new Term(not, false, until('>'));
			}
			expect('[');
			String tag = tag();
			expect(']');
			return new Term(not, true, tag);
		}

		private String tag() {
			more();
			boolean weak = _text.startsWith("W/", _pos);
			if (weak) {
				_pos += 2;
			}
			if (_pos >= _text.length() || _text.charAt(_pos) != '"') {
				throw malformed();
			}
			_pos++;
			return (weak ? "W/\"" : "\"") + until('"') + '"';
		}

		private String until(char end) {
			int index = _text.indexOf(end, _pos);
			if (index < 0) {
				throw malformed();
			}
			String result = _text.substring(_pos, index);
			_pos = index + 1;
			return result;
		}

		private void expect(char expected) {
			if (!skip(expected)) {
				throw malformed();
			}
		}

		private boolean skip(char expected) {
			if (more() && _text.charAt(_pos) == expected) {
				_pos++;
				return true;
			}
			return false;
		}

		/** Skips white space and tells whether something follows. */
		private boolean more() {
			while (_pos < _text.length() && Character.isWhitespace(_text.charAt(_pos))) {
				_pos++;
			}
			return _pos < _text.length();
		}

		private void end() {
			if (more()) {
				throw malformed();
			}
		}

		private static Refusal malformed() {
			return new Refusal(HttpServletResponse.SC_BAD_REQUEST, I18NConstants.ERROR_MALFORMED_CONDITION);
		}
	}

}
