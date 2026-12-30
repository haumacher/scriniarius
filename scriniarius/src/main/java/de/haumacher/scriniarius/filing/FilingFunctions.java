/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.pdfbox.pdmodel.PDDocument;

import com.top_logic.ai.core.agent.AgentRuntimeService;
import com.top_logic.ai.core.pdf.PdfDocuments;
import com.top_logic.ai.core.pdf.PdfException;
import com.top_logic.ai.core.pdf.PdfPageText;
import com.top_logic.ai.core.provider.LLMProviderConfig;
import com.top_logic.ai.core.provider.LLMProviderService;
import com.top_logic.ai.core.provider.ModelRef;
import com.top_logic.ai.core.provider.PdfInput;
import com.top_logic.ai.core.scripting.AIScriptFunctions;
import com.top_logic.ai.core.tools.perception.BinaryPerception;
import com.top_logic.ai.core.tools.perception.Modality;
import com.top_logic.ai.core.tools.perception.ModelPerception;
import com.top_logic.ai.core.tools.perception.PerceptionSupport;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.thread.ThreadLocalBinding;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.area.I18NConstants;

/**
 * TL-Script functions for the filing of documents by the language model.
 */
@ScriptPrefix("scriniarius")
public class FilingFunctions extends TLScriptFunctions {

	/**
	 * The area of the document being filed, while the language model is asked about it.
	 *
	 * <p>
	 * The binding reaches the threads the tools of the model run in, and no other run: two documents
	 * of different areas can be filed at the same time.
	 * </p>
	 */
	private static final ThreadLocalBinding<TLObject> AREA = new ThreadLocalBinding<>();

	/**
	 * Asks the language model like <code>aiChat</code>, with tools that answer from the given area only.
	 *
	 * <p>
	 * The model neither learns of the area nor can it name another one: the tools find it with
	 * <code>scriniariusFilingArea</code>.
	 * </p>
	 *
	 * @param area
	 *        The area of the document the model is asked about.
	 * @param messages
	 *        See <code>aiChat</code>.
	 * @param model
	 *        See <code>aiChat</code>.
	 * @param responseFormat
	 *        See <code>aiChat</code>.
	 * @param tools
	 *        See <code>aiChat</code>.
	 * @param maxTokens
	 *        See <code>aiChat</code>.
	 * @return The answer of the model.
	 */
	@Label("Ask the language model about a document of an area")
	public static String chatInArea(@Mandatory TLObject area, @Mandatory List<Object> messages, String model,
			Object responseFormat, Collection<String> tools, Integer maxTokens) {
		try (ThreadLocalBinding<TLObject>.Handle binding = AREA.bind(area)) {
			return AIScriptFunctions.chat(messages, model, responseFormat, tools, maxTokens, null);
		}
	}

	/**
	 * The area of the document that is being filed, for the tools of the filing.
	 *
	 * <p>
	 * Outside of <code>scriniariusChatInArea</code>, this is an error: without an area, a tool would
	 * have to answer from all of them.
	 * </p>
	 */
	@Label("Area of the document being filed")
	public static TLObject filingArea() {
		TLObject area = AREA.get();
		if (area == null) {
			throw new TopLogicException(I18NConstants.ERROR_NO_FILING);
		}
		return area;
	}

	/**
	 * Whether a language model is set up for the filing: a provider that has its key offers the default
	 * model.
	 *
	 * <p>
	 * Whether it answers is not known by that: no request is sent. A provider that is configured without
	 * the models it offers counts as one that has the default model.
	 * </p>
	 */
	@Label("Whether a language model is set up")
	public static boolean hasModel() {
		LLMProviderService service = LLMProviderService.getInstance();
		AgentRuntimeService runtime = AgentRuntimeService.getInstance();
		if (service == null || runtime == null) {
			return false;
		}
		Map<String, LLMProviderConfig> providers = new LinkedHashMap<>();
		for (String name : service.getConfiguredProviderNames()) {
			providers.put(name, service.getProvider(name));
		}
		return isSetUp(runtime.getDefaultModel(), providers);
	}

	/**
	 * Whether one of the given providers can serve the default model, <code>null</code> for the first one there is.
	 *
	 * <p>
	 * The rules are those of {@link LLMProviderService#resolve(ModelRef)}. That is not called, since it asks a
	 * provider without configured models for those it has.
	 * </p>
	 */
	static boolean isSetUp(ModelRef model, Map<String, ? extends LLMProviderConfig> providers) {
		if (model == null) {
			return providers.values().stream().anyMatch(LLMProviderConfig::isAvailable);
		}
		boolean qualified = model.isQualified() && providers.containsKey(model.provider());
		String name = qualified ? model.model() : model.toString();
		Collection<? extends LLMProviderConfig> candidates =
			qualified ? List.of(providers.get(model.provider())) : providers.values();
		List<LLMProviderConfig> offering = new ArrayList<>();
		for (LLMProviderConfig provider : candidates) {
			if (provider.getConfiguredModels().contains(name)) {
				offering.add(provider);
			}
		}
		if (offering.isEmpty()) {
			return candidates.stream()
				.anyMatch(provider -> provider.getConfiguredModels().isEmpty() && provider.isAvailable());
		}
		// A model of several providers has to be named with one.
		return offering.size() == 1 && offering.get(0).isAvailable();
	}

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
