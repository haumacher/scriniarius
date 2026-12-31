/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

import com.top_logic.ai.core.pdf.PdfDocuments;
import com.top_logic.basic.Logger;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.util.ResKey;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;

import de.haumacher.scriniarius.pages.PageTexts;

/**
 * TL-Script functions about the text of the files.
 */
@ScriptPrefix("scriniarius")
public class TextFunctions extends TLScriptFunctions {

	/**
	 * Why the server cannot recognize text in scans, e.g. since the data of a configured language is
	 * not installed. Nothing, if it can.
	 */
	@Label("Why no text is recognized in scans")
	public static ResKey textRecognitionProblem() {
		return TextService.Module.INSTANCE.isActive() ? TextService.Module.INSTANCE.getImplementationInstance().problem()
			: null;
	}

	/**
	 * The text of a PDF file that has text of its own.
	 *
	 * <p>
	 * A page that is only a picture, such as a back with small print, or is empty adds nothing. The result is
	 * nothing if all pages are scans, also with text a scanner has recognized and stored behind the picture, if
	 * the text of a page cannot be read completely, if the file is too long, damaged or protected by a
	 * password, or if it is no PDF.
	 * </p>
	 *
	 * @param file
	 *        The file.
	 */
	@Label("Text of a PDF file that is no scan")
	@SideEffectFree
	public static String ownText(@Mandatory BinaryData file) throws IOException {
		byte[] content;
		try (InputStream in = file.getStream()) {
			content = in.readAllBytes();
		}
		String type = file.getContentType();
		if (!PdfDocuments.isPdf(type == null ? "" : type.toLowerCase(Locale.ROOT), content)) {
			return null;
		}
		try (PageTexts texts = PageTexts.open(type, content)) {
			PageTexts.Found found = texts.find();
			return found.ownText() ? found.text() : null;
		} catch (IOException ex) {
			Logger.info("The text of a file cannot be taken. " + ex.getMessage(), TextFunctions.class);
			return null;
		}
	}

}
