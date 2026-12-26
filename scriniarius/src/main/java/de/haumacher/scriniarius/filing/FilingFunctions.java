/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;

import org.apache.pdfbox.pdmodel.PDDocument;

import com.top_logic.ai.core.agent.AgentRuntimeService;
import com.top_logic.ai.core.pdf.PdfDocuments;
import com.top_logic.ai.core.pdf.PdfException;
import com.top_logic.ai.core.pdf.PdfPageText;
import com.top_logic.ai.core.provider.PdfInput;
import com.top_logic.ai.core.tools.perception.BinaryPerception;
import com.top_logic.ai.core.tools.perception.Modality;
import com.top_logic.ai.core.tools.perception.ModelPerception;
import com.top_logic.ai.core.tools.perception.PerceptionSupport;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;

/**
 * TL-Script functions for the filing of documents by the language model.
 */
@ScriptPrefix("scriniarius")
public class FilingFunctions extends TLScriptFunctions {

	/**
	 * Whether the default language model can see what is in a file.
	 *
	 * <p>
	 * A model that reads no images sees nothing of a picture and nothing of a PDF without text, such
	 * as a scan. The answer is <code>false</code> only if the model catalog says that the model
	 * reads no images: a model the catalog does not know has to be asked.
	 * </p>
	 *
	 * @param file
	 *        The file the model is to read.
	 */
	@Label("Whether the language model sees the content of a file")
	public static boolean modelSees(@Mandatory BinaryData file) throws IOException {
		return sees(ModelPerception.forModel(AgentRuntimeService.getInstance().defaultTarget().model()), file);
	}

	/** Whether the given model may see what is in the file. */
	static boolean sees(ModelPerception model, BinaryData file) throws IOException {
		// The file is looked into only if the answer depends on it.
		if (model.support(Modality.IMAGE) != PerceptionSupport.UNSUPPORTED) {
			return true;
		}
		byte[] content;
		try (InputStream in = file.getStream()) {
			content = in.readAllBytes();
		}
		String type = BinaryPerception.resolveContentType(content, file.getContentType()).toLowerCase(Locale.ROOT);
		if (type.startsWith("image/")) {
			return false;
		}
		if (PdfDocuments.isPdf(type, content)) {
			// A provider that does not convert the PDF may read its pages for the model.
			boolean sentAsFile = model.pdfInput() != PdfInput.CONVERT
				&& model.support(Modality.PDF) != PerceptionSupport.UNSUPPORTED;
			return sentAsFile || hasText(content);
		}
		return true;
	}

	private static boolean hasText(byte[] pdf) throws IOException {
		try (PDDocument document = PdfDocuments.load(pdf)) {
			List<String> pages = PdfPageText.read(document, Integer.MAX_VALUE, 1);
			return pages.stream().anyMatch(text -> !text.isBlank());
		} catch (PdfException ex) {
			// A file that cannot be opened is no scan. The model is told so and says that it read nothing.
			return true;
		}
	}
}
