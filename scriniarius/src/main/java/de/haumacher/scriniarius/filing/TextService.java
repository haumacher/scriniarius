/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import static de.haumacher.scriniarius.filing.Archive.*;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import com.top_logic.base.administration.MaintenanceWindowManager;
import com.top_logic.ai.core.agent.AgentRuntimeService;
import com.top_logic.ai.core.provider.LLMProviderService;
import com.top_logic.ai.core.provider.ModelRef;
import com.top_logic.basic.Logger;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Format;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.config.annotation.defaults.FormattedDefault;
import com.top_logic.basic.config.annotation.defaults.StringDefault;
import com.top_logic.basic.config.format.MillisFormat;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.module.ConfiguredManagedClass;
import com.top_logic.basic.module.ServiceDependencies;
import com.top_logic.basic.module.TypedRuntimeModule;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.model.TLObject;
import com.top_logic.util.Resources;
import com.top_logic.util.error.TopLogicException;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.pages.PageTexts;
import de.haumacher.scriniarius.text.Tesseract;

/**
 * Makes every document findable by the text of its file, without the language model.
 *
 * <p>
 * The text a PDF contains becomes <code>fileText</code>, whether or not a model reads the document.
 * The text of the pages that contain none, e.g. scanned ones, is recognized by {@link Tesseract} and
 * becomes <code>recognizedText</code>, but only while no model reads the document: none is set up, it
 * does not answer, or the reading of the document has failed. Once the model has read the document,
 * the recognized text is removed.
 * </p>
 *
 * <p>
 * What is to be done says the attribute <code>textState</code> of the documents. It is set when the
 * file of a document changes, and empty for a document that is done, so that finding the work does
 * not take a look at the whole archive.
 * </p>
 *
 * <p>
 * Taking the texts and recognizing them are two threads: the first takes a moment for a file, the
 * second seconds for each page. Neither waits for the reading.
 * </p>
 */
@ServiceDependencies({
	// Active as long as this service: when both are stopped in the maintenance window, no step begins in between.
	MaintenanceWindowManager.Module.class,
	ModelService.Module.class,
	PersistencyLayer.Module.class,
	PersonManager.Module.class,
})
@Label("Text of the files")
public class TextService extends ConfiguredManagedClass<TextService.Config> {

	/** Name of the thread that takes the text the files contain. */
	public static final String TEXT_THREAD = "document-text";

	/** Name of the thread that recognizes text. */
	public static final String RECOGNITION_THREAD = "text-recognition";

	/** The text of the file is to be taken. No model has read this file. */
	private static final String PENDING = "pending";

	/** The text of the file is to be taken. The model has read this file. */
	private static final String KNOWN = "known";

	/** The file has pages without text, and no model has read it. */
	private static final String SCAN = "scan";

	private static final String TEXT_STATE = "textState";

	private static final String FILE_TEXT = "fileText";

	private static final String RECOGNIZED_TEXT = "recognizedText";

	private static final String FILE = "file";

	/** How many documents get their text in one transaction. */
	private static final int BATCH = 50;

	/** After what time the texts taken so far are stored, so that a new document is found soon. */
	private static final long BATCH_NANOS = TimeUnit.SECONDS.toNanos(2);

	/** How many pages of a file are recognized. */
	private static final int MAX_PAGES = 500;

	/** How long the recognition of a file may take. */
	private static final long MAX_FILE_NANOS = TimeUnit.MINUTES.toNanos(30);

	/** After what time a failed step or a missing language is tried again. */
	private static final long RETRY_INTERVAL = TimeUnit.MINUTES.toMillis(1);

	private static final PageTexts.Found NOTHING = new PageTexts.Found(null, List.of());

	private static final Comparator<TLObject> NEWEST = Comparator
		.comparingLong((TLObject document) -> document.tHandle().getCreateCommitNumber()).reversed()
		.thenComparing(document -> document.tIdLocal());

	/**
	 * Configuration options for {@link TextService}.
	 */
	public interface Config extends ConfiguredManagedClass.Config<TextService> {

		/**
		 * The program that recognizes the text of scans, Tesseract: a name looked up in the search path
		 * of the server, or an absolute path. Without it, scans are found by their text once the language
		 * model has read them.
		 */
		@Name("program")
		@StringDefault("tesseract")
		String getProgram();

		/**
		 * The languages and scripts to recognize, as Tesseract names them, joined by <code>+</code>, e.g.
		 * <code>Latin+Greek</code>. <code>Latin</code> are all languages written in Latin letters. The data
		 * of each has to be installed. Every further one takes more time.
		 */
		@Name("languages")
		@StringDefault("Latin")
		String getLanguages();

		/**
		 * The directory with the data of the languages, empty for the one Tesseract knows by itself.
		 */
		@Name("data-directory")
		String getDataDirectory();

		/**
		 * How long the recognition of a page may take. A page that takes longer is left out.
		 */
		@Name("page-time-limit")
		@Format(MillisFormat.class)
		@FormattedDefault("60s")
		long getPageTimeLimit();

	}

	/** The file of a document at the moment it was looked at. */
	private record Source(TLObject document, BinaryData file, byte[] content) {
		// Pure data.
	}

	private record Taken(Source source, PageTexts.Found found) {
		// Pure data.
	}

	/**
	 * Documents left out until the next start or their next change, since something is wrong with
	 * them that is no matter of their file. Used by a single thread.
	 */
	private static class Skipped {

		private final Map<TLObject, Long> _documents = new HashMap<>();

		void add(TLObject document) {
			_documents.put(document, asRoot(() -> document.tValid() ? revision(document) : null));
		}

		boolean contains(TLObject document) {
			Long revision = _documents.get(document);
			return revision != null && revision.equals(revision(document));
		}

		private static Long revision(TLObject document) {
			return Long.valueOf(document.tHandle().getLastUpdate());
		}
	}

	private final BackgroundLoop _texts =
		new BackgroundLoop(TEXT_THREAD, TextService.class, () -> RETRY_INTERVAL, this::takeTexts);

	private final BackgroundLoop _recognition =
		new BackgroundLoop(RECOGNITION_THREAD, TextService.class, () -> RETRY_INTERVAL, this::recognizeNext);

	private final Tesseract _tesseract;

	/** Why no text can be recognized, <code>null</code> if it can. */
	private volatile ResKey _problem;

	// Used by the thread that takes the texts only.

	private final Skipped _withoutText = new Skipped();

	// The rest is used by the thread that recognizes text only.

	private final Skipped _unrecognized = new Skipped();

	private boolean _checked;

	private long _retryAt;

	/**
	 * Creates a {@link TextService} from configuration.
	 */
	public TextService(InstantiationContext context, Config config) {
		super(context, config);
		_tesseract = new Tesseract(config.getProgram(), config.getDataDirectory(), config.getLanguages());
	}

	@Override
	protected void startUp() {
		super.startUp();
		_texts.startWhenRunning();
		_recognition.startWhenRunning();
	}

	@Override
	protected void shutDown() {
		_texts.stop();
		_recognition.stop();
		super.shutDown();
	}

	/**
	 * Why no text can be recognized in scans, <code>null</code> if it can. A problem found before is
	 * looked at again, since it may be solved.
	 */
	ResKey problem() {
		ResKey known = _problem;
		if (known == null) {
			return null;
		}
		try {
			ResKey problem = _tesseract.problem();
			return problem != null || !isFailing(known) ? problem : known;
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			return known;
		}
	}

	private static boolean isFailing(ResKey problem) {
		return de.haumacher.scriniarius.text.I18NConstants.PROBLEM_FAILING.equals(problem);
	}

	// ---------------------------------------------------------------------------------------------
	// The text the files contain
	// ---------------------------------------------------------------------------------------------

	/** A step of the thread that takes the texts. */
	private long takeTexts() {
		List<TLObject> documents = asRoot(() -> {
			// A document that is new to the archive before those that can be found already.
			List<TLObject> result = new ArrayList<>(waiting(PENDING, _withoutText));
			if (result.size() < BATCH) {
				result.addAll(waiting(KNOWN, _withoutText));
			}
			return result.subList(0, Math.min(BATCH, result.size()));
		});
		if (documents.isEmpty()) {
			return BackgroundLoop.IDLE_TIME;
		}

		long end = System.nanoTime() + BATCH_NANOS;
		List<Taken> taken = new ArrayList<>();
		for (TLObject document : documents) {
			Source source = source(document, _withoutText, PENDING, KNOWN);
			if (source != null) {
				PageTexts.Found found = find(source);
				if (_texts.isStopped()) {
					return 0;
				}
				taken.add(new Taken(source, found));
			}
			if (System.nanoTime() - end > 0) {
				break;
			}
		}
		store(taken);
		return 0;
	}

	private static PageTexts.Found find(Source source) {
		if (source.file() == null) {
			return NOTHING;
		}
		try (PageTexts texts = PageTexts.open(source.file().getContentType(), source.content())) {
			return texts.find();
		} catch (IOException ex) {
			Logger.info("The text of a file cannot be taken. " + ex.getMessage(), TextService.class);
			return NOTHING;
		}
	}

	private void store(List<Taken> taken) {
		if (taken.isEmpty()) {
			return;
		}
		try {
			changing(administrator(), () -> {
				inTransaction(I18NConstants.TX_TEXT, () -> taken.forEach(TextService::store));
				return null;
			});
		} catch (RuntimeException ex) {
			// One of them is to blame, or a person has changed one at the same moment.
			for (Taken one : taken) {
				if (_texts.isStopped()) {
					return;
				}
				try {
					changing(administrator(), () -> {
						inTransaction(I18NConstants.TX_TEXT, () -> store(one));
						return null;
					});
				} catch (RuntimeException failure) {
					Logger.error("The text of a document could not be stored.", failure, TextService.class);
					_withoutText.add(one.source().document());
				}
			}
		}
	}

	private static void store(Taken taken) {
		TLObject document = taken.source().document();
		// The state may have changed meanwhile: the model has read the file.
		boolean unread = isIn(PENDING, document);
		if (!unread && !isIn(KNOWN, document) || !hasFile(document, taken.source())) {
			return;
		}
		document.tUpdateByName(FILE_TEXT, taken.found().text());
		setState(document, unread && !taken.found().withoutText().isEmpty() ? SCAN : null);
	}

	// ---------------------------------------------------------------------------------------------
	// Recognized text
	// ---------------------------------------------------------------------------------------------

	/** A step of the thread that recognizes text. */
	private long recognizeNext() {
		try {
			if (!_checked) {
				// The log is to say it from the start, not only when a scan waits.
				setProblem(_tesseract.problem());
				_checked = true;
			}
			TLObject document = asRoot(() -> {
				List<TLObject> scans = waiting(SCAN, _unrecognized);
				boolean silent = !scans.isEmpty() && isModelSilent();
				return scans.stream().filter(scan -> isUnattended(scan, silent)).findFirst().orElse(null);
			});
			if (document == null) {
				return BackgroundLoop.IDLE_TIME;
			}
			long pause = _problem == null ? 0 : _retryAt - System.currentTimeMillis();
			if (pause > 0) {
				return pause;
			}
			ResKey problem = _tesseract.problem();
			if (problem == null && isFailing(_problem) && !_tesseract.works()) {
				problem = _problem;
			}
			setProblem(problem);
			if (problem == null) {
				recognize(document);
			}
			return 0;
		} catch (InterruptedException ex) {
			// The service is stopped. The document still waits after the next start.
			return 0;
		}
	}

	private void setProblem(ResKey problem) {
		_retryAt = System.currentTimeMillis() + RETRY_INTERVAL;
		if (Objects.equals(problem, _problem)) {
			return;
		}
		_problem = problem;
		if (problem == null) {
			Logger.info("Text is recognized in scans again.", TextService.class);
			return;
		}
		String message = asRoot(() -> Resources.getInstance(Locale.ENGLISH).getString(problem));
		if (_tesseract.isInstalled()) {
			Logger.warn(message, TextService.class);
		} else {
			Logger.info(message, TextService.class);
		}
	}

	private void recognize(TLObject document) throws InterruptedException {
		Source source = source(document, _unrecognized, SCAN);
		if (source == null) {
			return;
		}
		StringBuilder text = new StringBuilder();
		try (PageTexts pages = PageTexts.open(source.file().getContentType(), source.content())) {
			List<Integer> withoutText = pages.find().withoutText();
			long end = System.nanoTime() + MAX_FILE_NANOS;
			for (int page : withoutText.subList(0, Math.min(MAX_PAGES, withoutText.size()))) {
				if (!asRoot(() -> Boolean.valueOf(isIn(SCAN, document) && isUnattended(document))).booleanValue()) {
					// The model takes over, or there is another file.
					return;
				}
				if (System.nanoTime() - end > 0) {
					Logger.info("The text of a scan is recognized up to page " + page + " only.", TextService.class);
					break;
				}
				if (!recognize(pages, page, text)) {
					return;
				}
			}
		} catch (IOException ex) {
			Logger.info("The text of a scan cannot be recognized. " + ex.getMessage(), TextService.class);
		}
		if (_recognition.isStopped()) {
			return;
		}

		String recognized = text.isEmpty() ? null : text.toString();
		try {
			changing(administrator(), () -> {
				if (isIn(SCAN, document) && isUnattended(document) && hasFile(document, source)) {
					inTransaction(I18NConstants.TX_RECOGNIZED, () -> {
						document.tUpdateByName(RECOGNIZED_TEXT, recognized);
						setState(document, null);
					});
				}
				return null;
			});
		} catch (RuntimeException ex) {
			Logger.error("The recognized text of a document could not be stored.", ex, TextService.class);
			_unrecognized.add(document);
		}
	}

	/** @return Whether to go on: not so if the server cannot recognize text at all. */
	private boolean recognize(PageTexts pages, int page, StringBuilder text) throws InterruptedException {
		long timeLimit = getConfig().getPageTimeLimit();
		BufferedImage picture;
		try {
			picture = pages.draw(page, timeLimit);
		} catch (IOException ex) {
			Logger.info("Page " + (page + 1) + " of a scan is left out. " + ex.getMessage(), TextService.class);
			return true;
		}
		try {
			String recognized = PageTexts.clean(_tesseract.recognize(picture, pages.dpi(page), timeLimit));
			if (!recognized.isEmpty()) {
				text.append(recognized).append("\n\n");
			}
			return true;
		} catch (IOException ex) {
			if (_tesseract.works()) {
				Logger.info("Page " + (page + 1) + " of a scan is left out. " + ex.getMessage(), TextService.class);
				return true;
			}
			setProblem(de.haumacher.scriniarius.text.I18NConstants.PROBLEM_FAILING);
			return false;
		}
	}

	/** Whether no language model is going to read the document soon. */
	private static boolean isUnattended(TLObject document) {
		return isUnattended(document, isModelSilent());
	}

	private static boolean isUnattended(TLObject document, boolean silent) {
		Object state = document.tValueByName("filingState");
		if (state == DocumentQueries.state(ReadingService.READING)) {
			return false;
		}
		return silent || state == DocumentQueries.state(ReadingService.FAILED);
	}

	/** Whether no document is read, since there is no language model or it does not answer. */
	private static boolean isModelSilent() {
		return root().tValueByName(ReadingService.PROBLEM) != null || !hasModel();
	}

	/** Whether a language model is set up: one is chosen, and its provider has a key. */
	private static boolean hasModel() {
		try {
			ModelRef model = AgentRuntimeService.getInstance().defaultTarget();
			LLMProviderService providers = LLMProviderService.getInstance();
			return providers.isServable(model.model()) && providers.unavailableReason(model) == null;
		} catch (TopLogicException ex) {
			// None is set up.
			return false;
		}
	}

	// ---------------------------------------------------------------------------------------------
	// Access to the archive
	// ---------------------------------------------------------------------------------------------

	private static List<TLObject> waiting(String state, Skipped skipped) {
		return DocumentQueries.inTextState(state).stream().filter(document -> !skipped.contains(document)).sorted(NEWEST)
			.toList();
	}

	/** @return <code>null</code> if there is nothing to do any more, or the storage does not have the file. */
	private static Source source(TLObject document, Skipped skipped, String... states) {
		boolean[] unreadable = { false };
		// The storage can only be read in a session, which is not kept open for the work on the file.
		Source result = asRoot(() -> {
			boolean waiting = false;
			for (String state : states) {
				waiting |= isIn(state, document);
			}
			if (!waiting) {
				return null;
			}
			BinaryData file = (BinaryData) document.tValueByName(FILE);
			if (file == null) {
				return new Source(document, null, null);
			}
			try (InputStream in = file.getStream()) {
				return new Source(document, file, in.readAllBytes());
			} catch (IOException | RuntimeException ex) {
				Logger.error("The file of a document cannot be read from the storage.", ex, TextService.class);
				unreadable[0] = true;
				return null;
			}
		});
		if (unreadable[0]) {
			skipped.add(document);
		}
		return result;
	}

	private static boolean hasFile(TLObject document, Source source) {
		return Objects.equals(source.file(), document.tValueByName(FILE));
	}

	private static boolean isIn(String state, TLObject document) {
		return document.tValid() && document.tValueByName(TEXT_STATE) == DocumentQueries.textState(state);
	}

	private static void setState(TLObject document, String state) {
		document.tUpdateByName(TEXT_STATE, state == null ? null : DocumentQueries.textState(state));
	}

	/**
	 * Module of the {@link TextService}.
	 */
	public static final class Module extends TypedRuntimeModule<TextService> {

		/** Singleton for this module. */
		public static final Module INSTANCE = new Module();

		private Module() {
			// Singleton constructor.
		}

		@Override
		public Class<TextService> getImplementation() {
			return TextService.class;
		}
	}
}
