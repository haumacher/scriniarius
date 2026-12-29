/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.top_logic.basic.FileManager;

/**
 * The parser scripts shipped with the application.
 *
 * <p>
 * The script for the document type <code>&lt;institution&gt;:&lt;type&gt;</code> is the resource
 * <code>/WEB-INF/parsers/&lt;institution&gt;/&lt;type&gt;.tlscript</code> (UTF-8), e.g.
 * <code>ING:Wertpapierabrechnung</code> is parsed by
 * <code>/WEB-INF/parsers/ING/Wertpapierabrechnung.tlscript</code>. The scripts are part of the
 * deployed application and change by redeploy only. Beside each script is its
 * {@link DocumentSignature}, with the suffix {@link #SIGNATURE_SUFFIX}.
 * </p>
 */
public final class ParserScripts implements DocumentParser.ScriptSource {

	/**
	 * The resource folder of the parser scripts.
	 */
	public static final String FOLDER = "/WEB-INF/parsers/";

	/**
	 * The file name suffix of a parser script.
	 */
	public static final String SUFFIX = ".tlscript";

	/** The file name suffix of the {@link DocumentSignature} of a script. */
	static final String SIGNATURE_SUFFIX = ".signature";

	/**
	 * The scripts shipped with the application.
	 */
	public static final ParserScripts INSTANCE = new ParserScripts();

	private static final String NAME = "[\\p{L}\\p{N}](?:[\\p{L}\\p{N}_-]|\\.(?!\\.))*";

	private static final Pattern DOCUMENT_TYPE = Pattern.compile("(" + NAME + "):(" + NAME + ")");

	private ParserScripts() {
		// Singleton constructor.
	}

	/**
	 * The resource name of the script for the given document type.
	 *
	 * @return The name, <code>null</code> if the document type has not the form
	 *         <code>&lt;institution&gt;:&lt;type&gt;</code> with names of letters, digits,
	 *         <code>_</code>, <code>-</code> and single dots.
	 */
	public static String resourceName(String documentType) {
		if (documentType == null) {
			return null;
		}
		Matcher matcher = DOCUMENT_TYPE.matcher(documentType);
		if (!matcher.matches()) {
			return null;
		}
		return FOLDER + matcher.group(1) + "/" + matcher.group(2) + SUFFIX;
	}

	/**
	 * The document types that have a parser script shipped with the application, in alphabetical
	 * order.
	 */
	public static List<String> documentTypes() {
		Set<String> result = new TreeSet<>();
		FileManager files = FileManager.getInstance();
		for (String folder : files.getResourcePaths(FOLDER)) {
			if (!folder.endsWith("/")) {
				continue;
			}
			String institution = folder.substring(FOLDER.length(), folder.length() - 1);
			for (String file : files.getResourcePaths(folder)) {
				if (!file.endsWith(SUFFIX)) {
					continue;
				}
				String documentType =
					institution + ":" + file.substring(folder.length(), file.length() - SUFFIX.length());
				if (file.equals(resourceName(documentType))) {
					result.add(documentType);
				}
			}
		}
		return List.copyOf(result);
	}

	@Override
	public String script(String documentType) throws IOException {
		String resource = resourceName(documentType);
		return resource == null ? null : content(resource);
	}

	/** The signature of the script for the given document type. */
	DocumentSignature signature(String documentType) throws IOException {
		String script = resourceName(documentType);
		String resource = script.substring(0, script.length() - SUFFIX.length()) + SIGNATURE_SUFFIX;
		String content = content(resource);
		if (content == null) {
			throw new IOException("There is no file " + resource + ".");
		}
		return DocumentSignature.parse(content);
	}

	private static String content(String resource) throws IOException {
		try (InputStream in = FileManager.getInstance().getStreamOrNull(resource)) {
			if (in == null) {
				return null;
			}
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
