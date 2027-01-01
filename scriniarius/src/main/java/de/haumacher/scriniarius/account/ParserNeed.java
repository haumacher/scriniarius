/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.Resources;

/**
 * Documents that a parser should read, but none can.
 *
 * <p>
 * That no parser fits is only known when a document is read. It is stored then (<code>Document#parserState</code>), so that a
 * document read before this was asked for is no open item.
 * </p>
 */
final class ParserNeed {

	/** The names of the kinds the parsers read, as the archive is delivered with them. An administrator may rename them. */
	private static final Set<String> KINDS = Set.of("statement", "securities settlement");

	private static final Set<String> STATEMENT = Set.of("statement");

	private static final Set<String> SETTLEMENT = Set.of("securities settlement");

	private static final String TABLE = "text/csv";

	private ParserNeed() {
		// Static utility.
	}

	/** The documents of all areas for which nobody has decided yet that they need no parser. */
	static List<TLObject> missing() {
		TLObject state = (TLObject) TLModelUtil.resolveQualifiedName("scriniarius:ParserState#missing");
		TLReference reference = (TLReference) ((TLClass) TLModelUtil.findType("scriniarius:Document")).getPartOrFail("parserState");
		return state.tReferers(reference).stream().map(TLObject.class::cast).toList();
	}

	/**
	 * Whether the document is still one a parser should read: a person may have given it another kind since. One somebody has
	 * asked for a parser for is one in any case.
	 */
	static boolean isNeeded(TLObject document) {
		if (document.tValueByName(ParserRequests.PARSER_REQUEST) != null) {
			return true;
		}
		// What a person has or will have confirmed is the form of the document without a parser.
		return !FilledForms.isFilledIn(BankRecords.part(document)) && (isOfKind(document, KINDS) || hasTable(document));
	}

	/** Whether the document lists what was paid to and by others: a statement by its kind, or a table. */
	static boolean isStatement(TLObject document) {
		return isOfKind(document, STATEMENT) || hasTable(document);
	}

	/** Whether the document is the settlement of something about securities by its kind. */
	static boolean isSettlement(TLObject document) {
		return isOfKind(document, SETTLEMENT);
	}

	private static boolean isOfKind(TLObject document, Set<String> kinds) {
		TLObject kind = (TLObject) document.tValueByName("kind");
		return kind != null && kind.tValueByName("name") instanceof ResKey name
			&& kinds.contains(Resources.getInstance(Locale.ENGLISH).getString(name).strip().toLowerCase(Locale.ROOT));
	}

	private static boolean hasTable(TLObject document) {
		return document.tValueByName("file") instanceof BinaryData file && isTable(file);
	}

	static boolean isTable(BinaryData file) {
		String type = file.getContentType();
		String name = file.getName();
		return type != null && type.toLowerCase(Locale.ROOT).startsWith(TABLE) || name != null && name.strip().toLowerCase(Locale.ROOT).endsWith(".csv");
	}

}
