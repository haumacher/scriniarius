/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

import com.top_logic.basic.config.ConfigurationException;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.model.TLModel;
import com.top_logic.model.search.expr.Access;
import com.top_logic.model.search.expr.All;
import com.top_logic.model.search.expr.AssociationNavigation;
import com.top_logic.model.search.expr.GenericMethod;
import com.top_logic.model.search.expr.KBQuery;
import com.top_logic.model.search.expr.Referers;
import com.top_logic.model.search.expr.SearchExpression;
import com.top_logic.model.search.expr.Update;
import com.top_logic.model.search.expr.config.ExprFormat;
import com.top_logic.model.search.expr.config.SearchBuilder;
import com.top_logic.model.search.expr.config.dom.Expr;
import com.top_logic.model.search.expr.query.QueryExecutor;
import com.top_logic.model.search.expr.visit.DefaultDescendingVisitor;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.bank.parser.DocumentParseException.Reason;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;
import de.haumacher.scriniarius.bank.parser.result.FormReader;
import de.haumacher.scriniarius.bank.parser.result.MalformedResultException;
import de.haumacher.scriniarius.bank.parser.result.ParseResult;
import de.haumacher.scriniarius.bank.parser.result.ParseResultReader;

/**
 * Parses the content of a bank document with the parser script of its document type.
 *
 * <p>
 * A parser is one TL-Script expression per document type: a function of the {@link DocumentText}
 * (a PDF with pages or a text file such as a CSV export)
 * that returns a dictionary of the structure {@link ParseResultReader} validates, or a {@link FormScript} with one
 * expression for each entry of the form of a kind of document, as {@link ScriptSource#form} says. The parser only
 * extracts; it books nothing. To find out which
 * parser fits, see {@link BankDocuments}.
 * </p>
 *
 * <p>
 * Scripts are free of side effects and deterministic by construction: a script is rejected with
 * {@link Reason#INVALID_SCRIPT} unless every function it calls is either a parser block of
 * {@link ParserFunctions} or one of the {@link #ALLOWED_BUILTINS pure built-in functions}, and it
 * must not contain an assignment to an attribute, a search for objects or an attribute access. On
 * top, every called function must be declared side-effect free to the TL-Script engine. The only
 * input of a script is the content of the document.
 * </p>
 *
 * <p>
 * Compiling a script needs the model and the knowledge base: the calling thread must have an
 * interaction context, as a session thread has.
 * </p>
 */
public class DocumentParser {

	/**
	 * Provider of the parser scripts.
	 */
	public interface ScriptSource {

		/**
		 * The text of the parser script for the given document type.
		 *
		 * @return The TL-Script source, <code>null</code> if there is no parser for the type.
		 */
		String script(String documentType) throws IOException;

		/**
		 * The kind of the documents whose form the script fills in, <code>null</code> if it returns a whole result.
		 */
		default DocumentKind form(String documentType) {
			return null;
		}
	}

	/**
	 * The built-in TL-Script functions a parser script may call besides the parser blocks: pure
	 * functions on texts, numbers, lists and dictionaries. Everything else (creating, changing,
	 * deleting and searching objects, the session, the current user, time, random values, logging,
	 * files) is not available to a parser script.
	 */
	public static final Set<String> ALLOWED_BUILTINS = Set.of(
		// Lists and dictionaries.
		"list", "concat", "map", "flatMap", "flatten", "reduce", "sort", "reverse", "size", "count",
		"isEmpty", "firstElement", "lastElement", "elementAt", "elementIndex", "subList", "sum", "min", "max",
		"average", "toList", "toSet", "union", "intersection", "containsElement", "containsAll", "containsSome",
		"singleElement", "indexBy", "groupBy", "keySet", "values", "getKey", "getValue",
		"newStruct", "structType",
		"transpose", "comparator", "compare", "desc",
		// Texts.
		"toString", "toLowerCase", "toUpperCase", "trim", "trimStart", "trimEnd", "split", "join",
		"subString", "length", "stringContains", "stringStartsWith", "stringEndsWith", "regex", "regexSearch",
		"regexReplace", "regexGroup", "regexStart", "regexEnd", "isStringEqual", "isStringGreater",
		// Logic and numbers.
		"if", "ifElse", "equals", "isEqual", "isGreater", "gt", "ge", "lt", "le", "isFloatEqual",
		"isFloatGreater", "toBoolean", "round", "ceil", "floor", "mathAbs", "mathMin", "mathMax", "mathPow",
		"mathSqrt");

	private final ScriptSource _scripts;

	/**
	 * Creates a {@link DocumentParser}.
	 *
	 * @param scripts
	 *        The parser scripts to use.
	 */
	public DocumentParser(ScriptSource scripts) {
		_scripts = scripts;
	}

	/**
	 * The parser using the scripts shipped with the application, see {@link ParserScripts}.
	 */
	public static DocumentParser getInstance() {
		return new DocumentParser(ParserScripts.INSTANCE);
	}

	/**
	 * Whether there is a parser script for the given document type.
	 */
	public boolean hasParser(String documentType) throws DocumentParseException {
		return load(documentType) != null;
	}

	/**
	 * The version identifier of the parser script for the given document type: a hash of the script
	 * text. It is the same as long as the script is unchanged, and it is the
	 * {@link ParseResult#parserVersion()} of the results the script produces.
	 *
	 * @throws DocumentParseException
	 *         With {@link Reason#UNKNOWN_DOCUMENT_TYPE}, if there is no parser for the type.
	 */
	public String parserVersion(String documentType) throws DocumentParseException {
		return version(script(documentType));
	}

	/**
	 * Parses the given PDF with the parser script for the given document type.
	 *
	 * @param documentType
	 *        The document type, e.g. <code>ING:Wertpapierabrechnung</code>.
	 * @param pdf
	 *        The content of the PDF file.
	 * @return What the script extracted. A failed plausibility check is part of the result, not a
	 *         failure of this method.
	 * @throws DocumentParseException
	 *         If there is no result: see {@link Reason} for the cases.
	 */
	public ParseResult parse(String documentType, byte[] pdf) throws DocumentParseException {
		// Fail for an unknown type before looking at the content.
		String script = script(documentType);
		DocumentText text;
		try {
			text = DocumentText.load(pdf);
		} catch (IOException ex) {
			throw new DocumentParseException(Reason.UNREADABLE_DOCUMENT, documentType,
				"The document is no readable PDF: " + ex.getMessage(), ex);
		}
		return parse(documentType, script, text);
	}

	/**
	 * Parses a document of any supported format with the parser script for the given document type.
	 *
	 * <p>
	 * The content is read as PDF, if it has the PDF header or the file name ends with
	 * <code>.pdf</code>; otherwise it is handed to the script as text file (e.g. a CSV export), which
	 * the script decodes in the charset of the bank.
	 * </p>
	 *
	 * @param documentType
	 *        The document type, e.g. <code>ING:Umsatzanzeige</code>.
	 * @param content
	 *        The content of the file.
	 * @param fileName
	 *        The name of the file, <code>null</code> if unknown.
	 * @return What the script extracted, see {@link #parse(String, byte[])}.
	 * @throws DocumentParseException
	 *         If there is no result: see {@link Reason} for the cases. A document of another format
	 *         than the script reads fails with {@link Reason#EVALUATION_FAILED}.
	 */
	public ParseResult parse(String documentType, byte[] content, String fileName) throws DocumentParseException {
		// Fail for an unknown type before looking at the content.
		String script = script(documentType);
		DocumentText text;
		try {
			text = DocumentText.read(content, fileName);
		} catch (IOException ex) {
			throw new DocumentParseException(Reason.UNREADABLE_DOCUMENT, documentType,
				"The document is no readable PDF: " + ex.getMessage(), ex);
		}
		return parse(documentType, script, text);
	}

	/**
	 * Parses the given document text with the parser script for the given document type.
	 *
	 * @see #parse(String, byte[])
	 */
	public ParseResult parse(String documentType, DocumentText text) throws DocumentParseException {
		return parse(documentType, script(documentType), text);
	}

	/**
	 * What a document says, with the form a script has filled in, <code>null</code> if it returns a whole result.
	 */
	record Parsed(ParseResult result, FormReading form) {
		// Pure data.
	}

	private ParseResult parse(String documentType, String script, DocumentText text) throws DocumentParseException {
		return parsed(documentType, script, text).result();
	}

	/** Like {@link #parse(String, DocumentText)}. */
	Parsed parsed(String documentType, DocumentText text) throws DocumentParseException {
		return parsed(documentType, script(documentType), text);
	}

	private Parsed parsed(String documentType, String script, DocumentText text)
			throws DocumentParseException {
		DocumentKind form = _scripts.form(documentType);
		if (form != null) {
			FormReading reading = FormScript.of(script).read(text, form);
			if (!reading.fits()) {
				throw new DocumentParseException(Reason.EVALUATION_FAILED, documentType,
					"The document does not fit the parser for '" + documentType + "': " + String.join("; ", reading.problems()), null);
			}
			return new Parsed(result(documentType, script, text, reading), reading);
		}

		QueryExecutor executor = compile(documentType, script);
		Object value;
		try {
			value = executor.execute(text);
		} catch (RuntimeException | StackOverflowError ex) {
			throw new DocumentParseException(Reason.EVALUATION_FAILED, documentType,
				"The document does not fit the parser for '" + documentType + "': " + rootMessage(ex), ex);
		}

		try {
			ParseResult result = ParseResultReader.read(documentType, version(script), value);
			// A failed check of the script stops the document already, and it names the cause better.
			return new Parsed(result.allChecksPassed() ? result.withChecks(DocumentChecks.failures(text, result)) : result, null);
		} catch (MalformedResultException ex) {
			throw new DocumentParseException(Reason.MALFORMED_RESULT, documentType,
				"The parser for '" + documentType + "' returned a malformed result: " + ex.getMessage(), ex);
		}
	}

	/** What the document says by the form a script has filled in, also if some of its entries could not be read. */
	static ParseResult result(String documentType, String script, DocumentText text, FormReading reading) {
		ParseResult result = FormReader.read(documentType, version(script), reading);
		if (reading.leftBehind() != null) {
			result = result.withChecks(List.of(DocumentChecks.leftBehind(reading.leftBehind())));
		}
		return result.withChecks(result.allChecksPassed() ? DocumentChecks.failures(text, result) : DocumentChecks.wrongIdentifiers(result));
	}

	private String script(String documentType) throws DocumentParseException {
		String script = load(documentType);
		if (script == null) {
			throw new DocumentParseException(Reason.UNKNOWN_DOCUMENT_TYPE, documentType,
				"There is no parser for the document type '" + documentType + "'.", null);
		}
		return script;
	}

	private String load(String documentType) throws DocumentParseException {
		try {
			return _scripts.script(documentType);
		} catch (IOException ex) {
			throw new DocumentParseException(Reason.INVALID_SCRIPT, documentType,
				"The parser for '" + documentType + "' cannot be read: " + ex.getMessage(), ex);
		}
	}

	private static QueryExecutor compile(String documentType, String script) throws DocumentParseException {
		try {
			return compile(script);
		} catch (IllegalArgumentException ex) {
			throw invalidScript(documentType, ex.getMessage(), ex);
		}
	}

	/**
	 * Compiles a script or a part of one.
	 *
	 * @throws IllegalArgumentException
	 *         If it is no TL-Script, or does more than read the document. The message says why.
	 */
	static QueryExecutor compile(String script) {
		SearchExpression expression;
		TLModel model = ModelService.getApplicationModel();
		try {
			Expr expr = script.isBlank() ? null : ExprFormat.INSTANCE.getValue("parser", script);
			if (expr == null) {
				throw new IllegalArgumentException("the script is empty");
			}
			expression = SearchBuilder.toSearchExpression(model, expr);
		} catch (ConfigurationException | RuntimeException ex) {
			throw new IllegalArgumentException(rootMessage(ex), ex);
		}

		List<String> violations = new ArrayList<>();
		expression.visit(SideEffectCheck.INSTANCE, violations);
		if (!violations.isEmpty()) {
			throw new IllegalArgumentException("a parser script only reads the document, it must not use: " + String.join(", ", violations));
		}

		try {
			return QueryExecutor.compile(PersistencyLayer.getKnowledgeBase(), model, expression);
		} catch (RuntimeException ex) {
			throw new IllegalArgumentException(rootMessage(ex), ex);
		}
	}

	private static DocumentParseException invalidScript(String documentType, String problem, Throwable cause) {
		return new DocumentParseException(Reason.INVALID_SCRIPT, documentType,
			"The parser for '" + documentType + "' is invalid: " + problem, cause);
	}

	/**
	 * The message of the block failure that caused the given exception, or else of the innermost
	 * cause.
	 */
	static String rootMessage(Throwable ex) {
		ParseBlockException block = block(ex);
		if (block != null) {
			return block.getMessage();
		}
		Throwable root = ex;
		while (root.getCause() != null && root.getCause() != root) {
			root = root.getCause();
		}
		String message = root.getMessage();
		return message == null ? root.getClass().getSimpleName() : message;
	}

	/** The failure of a block that caused the given exception, <code>null</code> if there is none. */
	static ParseBlockException block(Throwable ex) {
		for (Throwable cause = ex; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
			if (cause instanceof ParseBlockException block) {
				return block;
			}
		}
		return null;
	}

	/**
	 * The version identifier of a script text: its SHA-256 hash, independent of the line separator
	 * the file was checked out with.
	 */
	public static String version(String script) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256")
				.digest(script.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
			return "sha256:" + HexFormat.of().formatHex(hash);
		} catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/**
	 * Collects what a parser script must not contain.
	 */
	private static final class SideEffectCheck extends DefaultDescendingVisitor<Void, List<String>> {

		static final SideEffectCheck INSTANCE = new SideEffectCheck();

		@Override
		public Void visitGenericMethod(GenericMethod expr, List<String> violations) {
			if (!allowed(expr)) {
				violations.add("function '" + expr.getName() + "'");
			}
			return super.visitGenericMethod(expr, violations);
		}

		private static boolean allowed(GenericMethod expr) {
			if (!expr.isSideEffectFree()) {
				return false;
			}
			if (expr.getId() instanceof Method method) {
				return method.getDeclaringClass() == ParserFunctions.class;
			}
			return ALLOWED_BUILTINS.contains(expr.getName());
		}

		@Override
		public Void visitUpdate(Update expr, List<String> violations) {
			violations.add("an assignment to an attribute");
			return super.visitUpdate(expr, violations);
		}

		@Override
		public Void visitAll(All expr, List<String> violations) {
			violations.add("a search for objects ('all')");
			return super.visitAll(expr, violations);
		}

		@Override
		public Void visitKBQuery(KBQuery expr, List<String> violations) {
			violations.add("a database query");
			return super.visitKBQuery(expr, violations);
		}

		@Override
		public Void visitReferers(Referers expr, List<String> violations) {
			violations.add("a search for objects ('referers')");
			return super.visitReferers(expr, violations);
		}

		@Override
		public Void visitAssociationNavigation(AssociationNavigation expr, List<String> violations) {
			violations.add("a navigation in the database");
			return super.visitAssociationNavigation(expr, violations);
		}

		@Override
		public Void visitAccess(Access expr, List<String> violations) {
			violations.add("an attribute access");
			return super.visitAccess(expr, violations);
		}

		@Override
		protected Void combine(Void result1, Void result2) {
			return null;
		}

		@Override
		protected Void none() {
			return null;
		}
	}
}
