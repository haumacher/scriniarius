/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import static de.haumacher.scriniarius.filing.Archive.*;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.top_logic.base.administration.MaintenanceWindowManager;
import com.top_logic.basic.Logger;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Format;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.config.annotation.defaults.FormattedDefault;
import com.top_logic.basic.config.format.MillisFormat;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.module.ConfiguredManagedClass;
import com.top_logic.basic.module.ServiceDependencies;
import com.top_logic.basic.module.TypedRuntimeModule;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.dom.Expr;
import com.top_logic.model.search.expr.query.QueryExecutor;
import com.top_logic.util.Resources;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.account.BankImport;
import de.haumacher.scriniarius.account.ParserReplacement;
import de.haumacher.scriniarius.account.Parsers;
import de.haumacher.scriniarius.invoice.Invoices;
import de.haumacher.scriniarius.office.OfficeConverter;
import de.haumacher.scriniarius.office.OfficeFailure;

/**
 * Reads and files the documents that wait for it, one after the other: with a parser or the language model.
 *
 * <p>
 * The queue is the state of the documents: whatever is <code>pending</code> waits, whoever has set
 * that state, and the one waiting longest is read first. While it is read, a document has the state
 * <code>reading</code>. There is no other list of what is to be done, so nothing is lost by a stop
 * of the application, and everybody can see what is going on.
 * </p>
 *
 * <p>
 * If a document is made <code>pending</code> while it is read, e.g. since it got a further page, it
 * is read once more. A person can halt the reading: then the document being read is finished, and
 * no further one is begun until the reading is resumed, also after a restart.
 * </p>
 *
 * <p>
 * An office file or an electronic invoice in XML is turned into a PDF file before it is read: the
 * original is there from the beginning, the PDF file follows in a transaction of its own. If the
 * document has another original by then, the PDF file is dropped. The files are also converted while
 * the reading is halted or the language model does not answer: with its PDF file, a document can be
 * found by its text. If the server cannot convert files at all, no document fails either: the office
 * files wait and are tried from time to time, while the other documents are read.
 * </p>
 *
 * <p>
 * If the reading fails, a tiny question to the language model tells whether the document is to
 * blame. If the model does not answer that either, no document fails: they stay pending, the reason
 * is stored at the archive, and the reading goes on by itself once the model answers.
 * </p>
 *
 * <p>
 * A document of a bank is read by a parser, without the language model. While the model does not answer, each waiting
 * document is therefore tried with the parsers, so that a statement does not wait behind the documents only the model can
 * read. A document that was read when there was no parser for it is queued again once there is one.
 * </p>
 *
 * <p>
 * When nothing is waiting, the documents are taken up that a former version has read without storing
 * their numbers.
 * </p>
 */
@ServiceDependencies({
	// Active as long as this service: when both are stopped in the maintenance window, no step begins in between.
	MaintenanceWindowManager.Module.class,
	ModelService.Module.class,
	PersistencyLayer.Module.class,
	PersonManager.Module.class,
})
@Label("Reading of the documents")
public class ReadingService extends ConfiguredManagedClass<ReadingService.Config> {

	/** Name of the state of a document that waits. */
	static final String PENDING = "pending";

	/** Name of the state of the document that is being read. */
	static final String READING = "reading";

	/** Name of the thread that reads. */
	public static final String THREAD = "document-reading";

	/** Name of the state of a document whose reading has failed. */
	static final String FAILED = "failed";

	private static final String FILING_STATE = "filingState";

	private static final String FILING_MESSAGE = "filingMessage";

	private static final String QUEUED_AT = "queuedAt";

	/** Attribute of the archive: whether a person has halted the reading. */
	static final String HALTED = "readingHalted";

	/** Attribute of the archive: why the language model does not answer. */
	static final String PROBLEM = "readingProblem";

	/** Attribute of the archive: why the server cannot convert office files. */
	static final String CONVERSION_PROBLEM = "conversionProblem";

	private static final String FILE = "file";

	private static final String ORIGINAL = "original";

	/** How often storing a result is tried: a person may change the document at the same moment. */
	private static final int STORE_ATTEMPTS = 3;

	/** The one waiting longest first; those without a time have waited since before there was one. */
	private static final Comparator<TLObject> QUEUE = Comparator
		.comparing((TLObject document) -> (Date) document.tValueByName(QUEUED_AT),
			Comparator.nullsFirst(Comparator.naturalOrder()))
		.thenComparingLong(document -> document.tHandle().getCreateCommitNumber())
		.thenComparing(document -> document.tIdLocal());

	/**
	 * Configuration options for {@link ReadingService}.
	 */
	public interface Config extends ConfiguredManagedClass.Config<ReadingService> {

		/** @see #getRetryInterval() */
		String RETRY_INTERVAL = "retry-interval";

		/** @see #getMaxRetryInterval() */
		String MAX_RETRY_INTERVAL = "max-retry-interval";

		/**
		 * Reads a document: a TL-Script function <code>document -&gt; ...</code>, run outside a
		 * transaction. Its result is a dictionary; if the reading has failed, <code>error</code> in it
		 * is the message, and <code>tooLarge</code> tells that a further attempt is of no use.
		 */
		@Name("read")
		@Mandatory
		Expr getRead();

		/**
		 * Reads a document without the language model: a TL-Script function <code>document -&gt; ...</code> like
		 * <i>Read</i>, run outside a transaction. Its result is <code>null</code> if only the model can read the
		 * document.
		 */
		@Name("read-by-parser")
		@Mandatory
		Expr getReadByParser();

		/**
		 * Makes the PDF file of an electronic invoice in XML: a TL-Script function
		 * <code>original -&gt; name -&gt; ...</code>, run outside a transaction, with the name for the
		 * PDF file. Its result is a dictionary with the <code>file</code> or, if there is none, the message
		 * as <code>error</code>. Office files are converted by LibreOffice instead.
		 */
		@Name("convert")
		@Mandatory
		Expr getConvert();

		/**
		 * Stores the result of <i>Read</i> and gives the document its next state: a TL-Script
		 * function <code>document -&gt; reading -&gt; ...</code>, run in a transaction. It is not
		 * called if the document was deleted or made pending meanwhile.
		 */
		@Name("store")
		@Mandatory
		Expr getStore();

		/**
		 * Asks the language model something small: a TL-Script expression without parameters
		 * resulting in the reason why the model does not answer, <code>null</code> if it does.
		 */
		@Name("check")
		@Mandatory
		Expr getCheck();

		/**
		 * Has the document itself follow what the corrected parser of its bank says, after this was booked: a TL-Script function
		 * <code>document -&gt; before -&gt; now -&gt; ...</code>, run in a transaction. Both are what
		 * <code>scriniariusReadBankDocument</code> gives, the first one <code>null</code> if it cannot be told any more.
		 */
		@Name("follow")
		@Mandatory
		Expr getFollow();

		/**
		 * Reads the numbers of a document from its stored text: a TL-Script function
		 * <code>document -&gt; ...</code>, run outside a transaction.
		 */
		@Name("read-numbers")
		@Mandatory
		Expr getReadNumbers();

		/**
		 * Stores the result of <i>Read numbers</i>: a TL-Script function
		 * <code>document -&gt; numbers -&gt; ...</code>, run in a transaction.
		 */
		@Name("store-numbers")
		@Mandatory
		Expr getStoreNumbers();

		/**
		 * After what time a language model that does not answer is asked again, and a server that
		 * cannot convert office files tries it again. The time doubles with each further attempt.
		 */
		@Name(RETRY_INTERVAL)
		@Format(MillisFormat.class)
		@FormattedDefault("1min")
		long getRetryInterval();

		/**
		 * The longest time between two such attempts.
		 */
		@Name(MAX_RETRY_INTERVAL)
		@Format(MillisFormat.class)
		@FormattedDefault("30min")
		long getMaxRetryInterval();

	}

	/** What is to be done next. */
	private enum Kind {
		/** Nothing before a commit or the given time. */
		WAIT,

		/** Ask whether the language model answers again. */
		CHECK,

		/** Read the document if that needs no language model, which does not answer now. */
		PARSE,

		/** Have the document read again if a parser fits it now, although none did when it was read. */
		RETRY,

		/** Only make the PDF file of the document, which cannot be read now. */
		CONVERT,

		/** Read the document. */
		READ,

		/** Read the texts of a document that a parser of a former version has booked, see {@link Parsers#withoutTexts()}. */
		TEXTS,

		/** Read a document of a bank once more that a parser has read which another one has replaced, see {@link ParserReplacement}. */
		REPLACED,

		/** Read what a document of a bank says that a former version has booked without storing it. */
		FORM,

		/** Read the numbers of the document. */
		NUMBERS;
	}

	private record Step(Kind kind, TLObject document, long time) {
		// Pure data.
	}

	/**
	 * Something the documents wait for, whose reason is stored at the archive for all to see.
	 */
	private class Outage {

		private final String _attribute;

		/** Whether {@link #_retryAt} belongs to the stored reason. */
		private boolean _known;

		private long _retryAt;

		private long _retryInterval;

		Outage(String attribute) {
			_attribute = attribute;
		}

		/**
		 * How long to wait before the next attempt, in milliseconds: 0 or less if it is due, also for
		 * a reason from before the start.
		 */
		long pause() {
			if (reason() == null) {
				// The person who resumes the reading clears the reason to have it tried at once.
				_known = false;
			}
			return _known ? _retryAt - System.currentTimeMillis() : 0;
		}

		Object reason() {
			return Archive.root().tValueByName(_attribute);
		}

		/** @param reason <code>null</code> if it is over. */
		Void store(String reason) {
			if (reason == null) {
				_known = false;
			} else {
				_retryInterval = _known ? Math.min(2 * _retryInterval, getConfig().getMaxRetryInterval())
					: getConfig().getRetryInterval();
				_retryAt = System.currentTimeMillis() + _retryInterval;
				_known = true;
			}
			if (!Objects.equals(reason, reason())) {
				if (reason != null) {
					Logger.warn("Documents wait (" + _attribute + "): " + reason, ReadingService.class);
				}
				inTransaction(I18NConstants.TX_PROBLEM, () -> Archive.root().tUpdateByName(_attribute, reason));
			}
			return null;
		}
	}

	private final BackgroundLoop _loop =
		new BackgroundLoop(THREAD, ReadingService.class, () -> getConfig().getRetryInterval(), this::step);

	// The rest is used by the thread of the service only.

	/** The documents of banks of a former version that have no form yet, <code>null</code> before the first look. */
	private Deque<TLObject> _withoutForm;

	/** The documents read by parsers that were replaced since, each of which is tried once for the same {@link #_replacing}. */
	private Deque<TLObject> _replaced;

	/** The state of the parsers {@link #_replaced} was made for. */
	private Object _replacing;

	/** The documents that stay as a former parser has read them, as far as they may follow since something was confirmed. Each is tried once for the same {@link #_confirmed}. */
	private Deque<TLObject> _kept;

	/** What was confirmed when {@link #_kept} was made, <code>null</code> before the first look. */
	private Object _confirmed;

	/** The documents whose texts are still to be read for their parsers, <code>null</code> before the first look. */
	private Deque<TLObject> _withoutTexts;

	/** The documents whose numbers are still to be read, <code>null</code> before the first look. */
	private Deque<TLObject> _withoutNumbers;

	/** The language model does not answer. */
	private final Outage _model = new Outage(PROBLEM);

	/** The server cannot convert office files. */
	private final Outage _conversion = new Outage(CONVERSION_PROBLEM);

	/**
	 * The waiting documents that only the language model can read, with the state of the file that was tried and the written
	 * parsers in use. After a start, which may bring further shipped ones, they are tried again.
	 */
	private final Map<TLObject, List<Object>> _onlyForModel = new HashMap<>();

	/** As {@link #_onlyForModel}, for the documents that were read without a parser that fits. */
	private final Map<TLObject, List<Object>> _withoutParser = new HashMap<>();

	private QueryExecutor _read;

	private QueryExecutor _readByParser;

	private QueryExecutor _convert;

	private QueryExecutor _store;

	private QueryExecutor _check;

	private QueryExecutor _follow;

	private QueryExecutor _readNumbers;

	private QueryExecutor _storeNumbers;

	/**
	 * Creates a {@link ReadingService} from configuration.
	 */
	public ReadingService(InstantiationContext context, Config config) {
		super(context, config);
	}

	@Override
	protected void startUp() {
		super.startUp();
		// The reading needs services that start after this one.
		_loop.startWhenRunning();
	}

	@Override
	protected void shutDown() {
		_loop.stop();
		super.shutDown();
	}

	private boolean stopped() {
		return _loop.isStopped();
	}

	/** The step of the {@link BackgroundLoop}. */
	private long step() {
		Step step = changing(administrator(), this::next);
		switch (step.kind()) {
			case WAIT:
				return step.time();
			case CHECK:
				String problem = check();
				if (!stopped()) {
					asRoot(() -> _model.store(problem));
				}
				return 0;
			case PARSE:
				parse(step.document());
				return 0;
			case RETRY:
				retry(step.document());
				return 0;
			case CONVERT:
				convert(step.document());
				return 0;
			case READ:
				read(step.document());
				return 0;
			case TEXTS:
				readTexts(step.document());
				return 0;
			case REPLACED:
				readReplaced(step.document());
				return 0;
			case FORM:
				readForm(step.document());
				return 0;
			case NUMBERS:
				readNumbers(step.document());
				return 0;
		}
		throw new IllegalStateException(step.kind().name());
	}

	private Step next() {
		// There is only this thread: what is being read here was cut off, or its result was no longer wanted.
		List<TLObject> cutOff = DocumentQueries.inState(READING);
		if (!cutOff.isEmpty()) {
			inTransaction(I18NConstants.TX_READING, () -> cutOff.forEach(document -> setState(document, PENDING)));
		}

		// Before any other document: without them, a parser would ask about what it has always booked.
		if (_withoutTexts == null) {
			_withoutTexts = new ArrayDeque<>(Parsers.withoutTexts());
		}
		TLObject booked = _withoutTexts.poll();
		if (booked != null) {
			return new Step(Kind.TEXTS, booked, 0);
		}
		// Neither: until they say what the new parser reads, the lines of another document that states the same would be booked once more.
		TLObject replaced = nextReplaced();
		if (replaced != null) {
			return new Step(Kind.REPLACED, replaced, 0);
		}

		boolean halted = Boolean.TRUE.equals(Archive.root().tValueByName(HALTED));
		long modelPause = _model.pause();
		boolean silent = _model.reason() != null;
		if (!halted && silent && modelPause <= 0) {
			return new Step(Kind.CHECK, null, 0);
		}

		List<TLObject> waiting = DocumentQueries.inState(PENDING);
		long idle = BackgroundLoop.IDLE_TIME;
		long conversionPause = _conversion.pause();
		if (_conversion.reason() != null) {
			List<TLObject> readable = waiting.stream().filter(document -> !needsOffice(document)).toList();
			if (readable.size() == waiting.size()) {
				// Nobody waits for it any more.
				_conversion.store(null);
			} else if (conversionPause > 0) {
				waiting = readable;
				idle = Math.min(idle, conversionPause);
			}
		}
		Object parsers = Parsers.stamp();
		if (!halted) {
			// Only what a person has not decided yet and what has failed. Each is tried once.
			Set<TLObject> unread = Parsers.unread();
			_withoutParser.keySet().retainAll(unread);
			for (TLObject document : unread) {
				List<Object> tried = file(document, parsers);
				if (!tried.equals(_withoutParser.put(document, tried))) {
					return new Step(Kind.RETRY, document, 0);
				}
			}
		}
		_onlyForModel.keySet().retainAll(waiting);
		if (!halted && silent) {
			List<TLObject> untried = waiting.stream().filter(document -> !file(document, parsers).equals(_onlyForModel.get(document))).toList();
			if (!untried.isEmpty()) {
				return new Step(Kind.PARSE, Collections.min(untried, QUEUE), 0);
			}
		}
		if (halted || silent) {
			// Nothing is read, but a document is found by its text as soon as it has a PDF file.
			List<TLObject> unconverted = waiting.stream().filter(ReadingService::isUnconverted).toList();
			if (!unconverted.isEmpty()) {
				return new Step(Kind.CONVERT, Collections.min(unconverted, QUEUE), 0);
			}
			Step ofBank = nextOfBank();
			return ofBank == null ? new Step(Kind.WAIT, null, halted ? idle : Math.min(idle, modelPause)) : ofBank;
		}
		if (!waiting.isEmpty()) {
			TLObject document = Collections.min(waiting, QUEUE);
			inTransaction(I18NConstants.TX_READING, () -> setState(document, READING));
			return new Step(Kind.READ, document, 0);
		}

		Step ofBank = nextOfBank();
		if (ofBank != null) {
			return ofBank;
		}
		if (_withoutNumbers == null) {
			_withoutNumbers = new ArrayDeque<>(DocumentQueries.withoutNumbers());
		}
		TLObject document = _withoutNumbers.poll();
		return document == null ? new Step(Kind.WAIT, null, idle) : new Step(Kind.NUMBERS, document, 0);
	}

	/**
	 * The next document that has to follow the parser that is used instead of the one that has read it, <code>null</code> if there is none. Which ones are left is stored, so
	 * that this goes on after a start.
	 */
	private TLObject nextReplaced() {
		Object parsers = ParserReplacement.stamp();
		if (!parsers.equals(_replacing)) {
			_replacing = parsers;
			_replaced = new ArrayDeque<>(ParserReplacement.outdated());
		}
		return _replaced.poll();
	}

	/** The next document that stays as a former parser has read it and may follow now, since somebody has confirmed something. <code>null</code> if there is none. */
	private TLObject nextKept() {
		Object confirmed = ParserReplacement.confirmations();
		if (!confirmed.equals(_confirmed)) {
			_kept = new ArrayDeque<>(ParserReplacement.unconfirmed(_confirmed == null));
			_confirmed = confirmed;
		}
		return _kept.poll();
	}

	/**
	 * The next document of a bank that is read again when no other one waits, <code>null</code> if there is none: one that may follow its new parser now, or one a former version has
	 * booked that has no form yet. Which ones are left is stored, too.
	 */
	private Step nextOfBank() {
		TLObject kept = nextKept();
		if (kept != null) {
			return new Step(Kind.REPLACED, kept, 0);
		}
		if (_withoutForm == null) {
			_withoutForm = new ArrayDeque<>(BankImport.withoutForm());
		}
		TLObject withoutForm = _withoutForm.poll();
		return withoutForm == null ? null : new Step(Kind.FORM, withoutForm, 0);
	}

	/** Makes the PDF file of a document that waits, and leaves it waiting. */
	private void convert(TLObject document) {
		Person account = asRoot(() -> reader(document));
		if (account != null) {
			convert(account, document, PENDING);
		}
	}

	/** Reads and files a waiting document if a parser fits it, and leaves it waiting otherwise. */
	private void parse(TLObject document) {
		Person account = asRoot(() -> reader(document));
		if (account == null) {
			return;
		}
		List<Object> file = asRoot(() -> file(document, Parsers.stamp()));
		Object reading = null;
		try {
			reading = inContext(account, () -> readByParserScript().execute(document));
		} catch (RuntimeException ex) {
			// The others must not wait behind it. Once the model answers, it is tried again.
			Logger.error("Document " + document.tIdLocal() + " could not be tried with the parsers.", ex, ReadingService.class);
		}
		if (stopped()) {
			return;
		}
		if (reading == null) {
			_onlyForModel.put(document, file);
		} else {
			store(account, document, PENDING, reading);
		}
	}

	/** Queues a document that was read without a parser if one fits it now. */
	private void retry(TLObject document) {
		boolean fits = asRoot(() -> Boolean.valueOf(document.tValid() && Parsers.fits(document))).booleanValue();
		if (!fits || stopped()) {
			return;
		}
		changing(administrator(), () -> {
			if (document.tValid()) {
				inTransaction(I18NConstants.TX_READ_AGAIN, () -> Parsers.queue(document));
			}
			return null;
		});
	}

	/**
	 * What decides whether a parser fits a document: its file and the parsers. The files themselves are not compared, that
	 * would load them.
	 */
	private static List<Object> file(TLObject document, Object parsers) {
		return Arrays.asList(document.tValueByName("fingerprint"), document.tValueByName("fileChanged"), parsers);
	}

	private void read(TLObject document) {
		Person account = asRoot(() -> reader(document));
		if (account == null || !convert(account, document, READING)) {
			return;
		}

		Object reading = null;
		for (int attempt = 1; attempt <= 2; attempt++) {
			reading = inContext(account, () -> readScript().execute(document));
			if (stopped()) {
				// What comes out of a reading that is cut off is no result.
				return;
			}
			if (!(reading instanceof Map<?, ?> result) || result.get("error") == null
				|| Boolean.TRUE.equals(result.get("tooLarge"))) {
				break;
			}
			String problem = check();
			if (stopped()) {
				return;
			}
			if (problem != null) {
				// The next step makes the document pending again, which keeps its place.
				asRoot(() -> _model.store(problem));
				return;
			}
			if (!asRoot(() -> Boolean.valueOf(isReading(document))).booleanValue()) {
				return;
			}
		}
		store(account, document, READING, reading);
	}

	/**
	 * Turns the original of the document into a PDF file, if it has none yet.
	 *
	 * @param state
	 *        The state the document has meanwhile. In any other, the result is dropped.
	 * @return Whether the document can be read.
	 */
	private boolean convert(Person account, TLObject document, String state) {
		BinaryData original =
			asRoot(() -> isIn(state, document) && isUnconverted(document) ? (BinaryData) document.tValueByName(ORIGINAL) : null);
		if (original == null) {
			return true;
		}
		return Invoices.XML_TYPE.equals(original.getContentType()) ? convertInvoice(account, document, state, original)
			: convertOffice(account, document, state, original);
	}

	private boolean convertInvoice(Person account, TLObject document, String state, BinaryData original) {
		Object result = inContext(account, () -> convertScript().execute(original, OfficeConverter.pdfName(original.getName())));
		if (stopped()) {
			return false;
		}
		Map<?, ?> made = (Map<?, ?>) result;
		if (made.get("file") instanceof BinaryData pdf) {
			return changing(account, () -> storeConversion(document, state, original, () -> document.tUpdateByName(FILE, pdf)))
				.booleanValue();
		}
		changing(account, () -> storeConversion(document, state, original, () -> {
			setState(document, FAILED);
			document.tUpdateByName(FILING_MESSAGE, String.valueOf(made.get("error")));
		}));
		return false;
	}

	private boolean convertOffice(Person account, TLObject document, String state, BinaryData original) {
		Locale language = inContext(account, () -> Resources.getInstance().getLocale());
		BinaryData pdf;
		try {
			// The storage can only be read in a session, which is not kept open for the conversion.
			byte[] content = asRoot(() -> content(original));
			if (content == null) {
				throw OfficeFailure.unreadable();
			}
			pdf = new OfficeConverter(language).toPdf(
				BinaryDataFactory.createBinaryData(content, original.getContentType(), original.getName()));
		} catch (InterruptedException ex) {
			// The service is stopped. The next start makes the document pending again.
			return false;
		} catch (OfficeFailure ex) {
			if (stopped()) {
				return false;
			}
			if (ex.isOfServer()) {
				// The next step makes the document pending again, which keeps its place.
				asRoot(() -> _conversion.store(Resources.getInstance().getString(ex.getReason())));
			} else {
				changing(account, () -> storeConversion(document, state, original, () -> {
					setState(document, FAILED);
					document.tUpdateByName(FILING_MESSAGE, Resources.getInstance().getString(ex.getReason()));
				}));
			}
			return false;
		}
		if (stopped()) {
			return false;
		}
		asRoot(() -> _conversion.store(null));
		return changing(account, () -> storeConversion(document, state, original, () -> document.tUpdateByName(FILE, pdf)))
			.booleanValue();
	}

	/** @return <code>null</code> if the storage does not have the file. */
	private static byte[] content(BinaryData file) {
		try (InputStream in = file.getStream()) {
			return in.readAllBytes();
		} catch (IOException | RuntimeException ex) {
			Logger.error("The original of a document cannot be read from the storage.", ex, ReadingService.class);
			return null;
		}
	}

	/**
	 * Stores what came of the conversion, unless the document has another original meanwhile.
	 *
	 * @return Whether it was stored. If not, the next step makes the document pending again.
	 */
	private static Boolean storeConversion(TLObject document, String state, BinaryData original, Runnable change) {
		if (!isIn(state, document) || !isUnconverted(document) || !original.equals(document.tValueByName(ORIGINAL))) {
			return Boolean.FALSE;
		}
		inTransaction(I18NConstants.TX_CONVERTED, change);
		return Boolean.TRUE;
	}

	/**
	 * Files the document.
	 *
	 * @param state
	 *        The state the document has meanwhile. In any other, the result is dropped.
	 */
	private void store(Person account, TLObject document, String state, Object reading) {
		for (int attempt = 1;; attempt++) {
			try {
				// In a session of its own, which sees what a person changed while the document was read.
				changing(account, () -> {
					if (isIn(state, document)) {
						if (document.tValueByName("bankDocument") != null) {
							// It was booked before, and may be one that is to be tried once more together with others.
							_replacing = null;
						}
						inTransaction(I18NConstants.TX_FILED, () -> storeScript().execute(document, reading));
					}
					return null;
				});
				return;
			} catch (RuntimeException ex) {
				if (stopped()) {
					return;
				}
				if (attempt == STORE_ATTEMPTS) {
					Logger.error("Storing what was read in document " + document.tIdLocal() + " failed.", ex, ReadingService.class);
					break;
				}
			}
		}
		changing(administrator(), () -> {
			if (isIn(state, document)) {
				inTransaction(I18NConstants.TX_FILED, () -> {
					setState(document, FAILED);
					document.tUpdateByName(FILING_MESSAGE,
						Resources.getInstance().getString(I18NConstants.ERROR_NOT_STORED));
				});
			}
			return null;
		});
	}

	/** Stores the texts of a document for the parser that has booked it. */
	private void readTexts(TLObject document) {
		try {
			Map<TLObject, String> read = asRoot(() -> document.tValid() ? Parsers.readTexts(document) : Map.of());
			if (stopped()) {
				return;
			}
			changing(administrator(), () -> {
				inTransaction(I18NConstants.TX_TEXTS, () -> Parsers.storeTexts(read));
				return null;
			});
		} catch (RuntimeException ex) {
			if (!stopped()) {
				// Tried again after the next start. Until then, the parser may ask about a document like this one.
				Logger.warn("The texts of document " + document.tIdLocal() + " could not be stored.", ex, ReadingService.class);
			}
		}
	}

	/** Has what is booked from a document follow the parser that has replaced the one that has read it, and all that state the same bookings. That needs no language model. */
	private void readReplaced(TLObject document) {
		List<TLObject> documents = new ArrayList<>(List.of(document));
		try {
			Person account = asRoot(() -> reader(document));
			ParserReplacement.Together together = asRoot(() -> document.tValid() ? ParserReplacement.read(document) : null);
			if (together == null || stopped()) {
				return;
			}
			documents.addAll(together.readings().keySet());
			if (account == null) {
				keepReplaced(documents);
				return;
			}
			// What it is called was given in the language of this account.
			changing(account, () -> {
				inTransaction(I18NConstants.TX_REPLACED,
					() -> ParserReplacement.store(together).forEach((other, reading) -> followScript().execute(other, reading.before(), reading.now())));
				return null;
			});
		} catch (RuntimeException ex) {
			if (!stopped()) {
				// Tried again after the next start. Until then, all stay as they were booked.
				Logger.warn("Document " + document.tIdLocal() + " could not be booked as its new parser reads it.", ex, ReadingService.class);
				keepReplaced(documents);
			}
		}
	}

	private void keepReplaced(List<TLObject> documents) {
		changing(administrator(), () -> {
			inTransaction(I18NConstants.TX_REPLACED, () -> documents.stream().filter(TLObject::tValid).forEach(ParserReplacement::failed));
			return null;
		});
	}

	/** Gives a document of a bank its form. That needs no language model. */
	private void readForm(TLObject document) {
		try {
			Object read = asRoot(() -> document.tValid() ? BankImport.readAgain(document) : null);
			if (stopped()) {
				return;
			}
			changing(administrator(), () -> {
				if (document.tValid()) {
					inTransaction(I18NConstants.TX_FORM, () -> BankImport.complete(document, read));
				}
				return null;
			});
		} catch (RuntimeException ex) {
			if (!stopped()) {
				// Tried again after the next start. Until then, it is read whenever it is booked.
				Logger.warn("What document " + document.tIdLocal() + " says could not be stored.", ex, ReadingService.class);
			}
		}
	}

	private void readNumbers(TLObject document) {
		Person account = asRoot(() -> reader(document));
		if (account == null) {
			return;
		}
		try {
			Object numbers = inContext(account, () -> readNumbersScript().execute(document));
			if (stopped()) {
				return;
			}
			changing(account, () -> {
				if (document.tValid()) {
					inTransaction(I18NConstants.TX_NUMBERS, () -> storeNumbersScript().execute(document, numbers));
				}
				return null;
			});
		} catch (RuntimeException ex) {
			if (stopped()) {
				return;
			}
			String problem = check();
			if (stopped()) {
				return;
			}
			if (problem == null) {
				// Tried again after the next start. Whoever needs the numbers before gets them then.
				Logger.warn("The numbers of document " + document.tIdLocal() + " could not be read: " + ex.getMessage(), ReadingService.class);
			} else {
				_withoutNumbers.addFirst(document);
				asRoot(() -> _model.store(problem));
			}
		}
	}

	private String check() {
		Object problem = asRoot(() -> checkScript().execute());
		return problem == null ? null : problem.toString();
	}

	// ---------------------------------------------------------------------------------------------
	// Access to the archive
	// ---------------------------------------------------------------------------------------------

	/**
	 * The account to read the document with: the one that added it, as long as it may see it,
	 * otherwise the administrator. <code>null</code> if the document is deleted.
	 */
	private static Person reader(TLObject document) {
		if (!document.tValid()) {
			return null;
		}
		return document.tValueByName("owner") instanceof Person owner
			&& inContext(owner, () -> Boolean.valueOf(!DocumentQueries.discoverable(List.of(document)).isEmpty()))
				.booleanValue() ? owner : administrator();
	}

	private static boolean isReading(TLObject document) {
		return isIn(READING, document);
	}

	private static boolean isIn(String state, TLObject document) {
		return document.tValid() && document.tValueByName(FILING_STATE) == DocumentQueries.state(state);
	}

	/** Whether there is an original, but no PDF file made of it yet. */
	private static boolean isUnconverted(TLObject document) {
		return document.tValueByName(FILE) == null && document.tValueByName(ORIGINAL) != null;
	}

	/** Whether the document can only be read once LibreOffice has converted its original. */
	private static boolean needsOffice(TLObject document) {
		return isUnconverted(document)
			&& !Invoices.XML_TYPE.equals(((BinaryData) document.tValueByName(ORIGINAL)).getContentType());
	}

	private static void setState(TLObject document, String state) {
		document.tUpdateByName(FILING_STATE, DocumentQueries.state(state));
	}

	// The scripts are compiled when they are first needed: the model they name must be loaded.

	private QueryExecutor readScript() {
		return _read != null ? _read : (_read = QueryExecutor.compile(getConfig().getRead()));
	}

	private QueryExecutor readByParserScript() {
		return _readByParser != null ? _readByParser : (_readByParser = QueryExecutor.compile(getConfig().getReadByParser()));
	}

	private QueryExecutor convertScript() {
		return _convert != null ? _convert : (_convert = QueryExecutor.compile(getConfig().getConvert()));
	}

	private QueryExecutor storeScript() {
		return _store != null ? _store : (_store = QueryExecutor.compile(getConfig().getStore()));
	}

	private QueryExecutor checkScript() {
		return _check != null ? _check : (_check = QueryExecutor.compile(getConfig().getCheck()));
	}

	private QueryExecutor readNumbersScript() {
		return _readNumbers != null ? _readNumbers
			: (_readNumbers = QueryExecutor.compile(getConfig().getReadNumbers()));
	}

	private QueryExecutor followScript() {
		return _follow != null ? _follow : (_follow = QueryExecutor.compile(getConfig().getFollow()));
	}

	private QueryExecutor storeNumbersScript() {
		return _storeNumbers != null ? _storeNumbers
			: (_storeNumbers = QueryExecutor.compile(getConfig().getStoreNumbers()));
	}

	/**
	 * Module of the {@link ReadingService}.
	 */
	public static final class Module extends TypedRuntimeModule<ReadingService> {

		/** Singleton for this module. */
		public static final Module INSTANCE = new Module();

		private Module() {
			// Singleton constructor.
		}

		@Override
		public Class<ReadingService> getImplementation() {
			return ReadingService.class;
		}
	}
}
