/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.office;

import java.io.IOException;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;

import de.haumacher.scriniarius.program.ProgramDirectory;

/**
 * TL-Script functions for the office and text files that become documents by being turned into PDF
 * files.
 */
@ScriptPrefix("scriniarius")
public class OfficeFunctions extends TLScriptFunctions {

	/**
	 * Whether a file is an office or text file, which becomes a document by being turned into a PDF
	 * file.
	 *
	 * <p>
	 * These are the files of Word, Excel and PowerPoint (<code>.docx</code>, <code>.xlsx</code>,
	 * <code>.pptx</code>), of OpenDocument (<code>.odt</code>, <code>.ods</code>, <code>.odp</code>)
	 * and plain text (<code>.txt</code>). Both the name and the content have to say so. A file
	 * protected by a password is one of them, though it cannot be turned into a PDF file.
	 * </p>
	 *
	 * @param file
	 *        The file.
	 */
	@Label("Whether a file is an office file")
	@SideEffectFree
	public static boolean isOfficeFile(@Mandatory BinaryData file) throws IOException {
		return OfficeType.of(file) != null;
	}

	/**
	 * An office file as it is kept: with its content unchanged, the content type it really has, and
	 * the extension of that type.
	 *
	 * @param file
	 *        A file <code>scriniariusIsOfficeFile</code> accepts.
	 */
	@Label("Office file to be kept")
	@SideEffectFree
	public static BinaryData officeFile(@Mandatory BinaryData file) throws IOException {
		OfficeType type = OfficeType.of(file);
		if (type == null) {
			throw new IllegalArgumentException("No office file: " + file.getName());
		}
		String name = file.getName();
		if (!hasExtension(name, type.extension())) {
			name = (hasExtension(name, OfficeType.PDF) ? name.substring(0, name.length() - OfficeType.PDF.length() - 1) : name)
				+ "." + type.extension();
		}
		return BinaryDataFactory.createBinaryData(OfficeType.bytes(file), type.contentType(), name);
	}

	private static boolean hasExtension(String name, String extension) {
		String end = "." + extension;
		return name.regionMatches(true, name.length() - end.length(), end, 0, end.length());
	}

	/**
	 * Whether the server has LibreOffice, which turns the office files into PDF files.
	 */
	@Label("Whether office files can be converted")
	public static boolean officeAvailable() {
		return ProgramDirectory.program(OfficeConfig.getInstance().getProgram()) != null;
	}

}
