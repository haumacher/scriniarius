/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import com.top_logic.basic.Logger;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Format;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.config.annotation.defaults.FormattedDefault;
import com.top_logic.basic.config.format.MillisFormat;
import com.top_logic.basic.module.ConfiguredManagedClass;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.basic.module.ServiceDependencies;
import com.top_logic.basic.module.TypedRuntimeModule;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.service.UpdateListener;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.dom.Expr;
import com.top_logic.model.search.expr.query.QueryExecutor;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContextManager;
import com.top_logic.util.model.ModelService;

/**
 * Lets the language model read and file the documents that wait for it, one after the other.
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
 * If the reading fails, a tiny question to the language model tells whether the document is to
 * blame. If the model does not answer that either, no document fails: they stay pending, the reason
 * is stored at the archive, and the reading goes on by itself once the model answers.
 * </p>
 *
 * <p>
 * When nothing is waiting, the documents are taken up that a former version has read without storing
 * their numbers.
 * </p>
 */
@ServiceDependencies({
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

	private static final String FAILED = "failed";

	private static final String FILING_STATE = "filingState";

	private static final String FILING_MESSAGE = "filingMessage";

	private static final String QUEUED_AT = "queuedAt";

	/** Attribute of the archive: whether a person has halted the reading. */
	static final String HALTED = "readingHalted";

	/** Attribute of the archive: why the language model does not answer. */
	static final String PROBLEM = "readingProblem";

	/** Commits wake the thread; this is only for the case that one was missed. In milliseconds. */
	private static final long IDLE_TIME = 5 * 60 * 1000L;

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
		 * After what time a language model that does not answer is asked again. The time doubles with
		 * each further attempt.
		 */
		@Name(RETRY_INTERVAL)
		@Format(MillisFormat.class)
		@FormattedDefault("1min")
		long getRetryInterval();

		/**
		 * The longest time between two attempts to reach the language model.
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

		/** Read the document. */
		READ,

		/** Read the numbers of the document. */
		NUMBERS;
	}

	private record Step(Kind kind, TLObject document, long time) {
		// Pure data.
	}

	private final Runnable _start = this::start;

	private final Semaphore _wake = new Semaphore(0);

	private final UpdateListener _onCommit = (sender, event) -> _wake.release();

	private Thread _thread;

	private volatile boolean _stopped;

	// The rest is used by the thread of the service only.

	/** The documents whose numbers are still to be read, <code>null</code> before the first look. */
	private Deque<TLObject> _withoutNumbers;

	/** Whether {@link #_retryAt} belongs to the stored problem. */
	private boolean _problemKnown;

	private long _retryAt;

	private long _retryInterval;

	private QueryExecutor _read;

	private QueryExecutor _store;

	private QueryExecutor _check;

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
		ModuleUtil.INSTANCE.whenRunning(_start);
	}

	private synchronized void start() {
		if (_stopped || _thread != null) {
			return;
		}
		kb().addUpdateListener(_onCommit);
		_thread = new Thread(this::run, THREAD);
		_thread.setDaemon(true);
		_thread.start();
	}

	@Override
	protected void shutDown() {
		ModuleUtil.INSTANCE.cancelWhenRunning(_start);
		synchronized (this) {
			_stopped = true;
			if (_thread != null) {
				kb().removeUpdateListener(_onCommit);
				// Otherwise the stop would wait for the language model, which may take many minutes.
				_thread.interrupt();
			}
		}
		super.shutDown();
	}

	// ---------------------------------------------------------------------------------------------
	// The loop
	// ---------------------------------------------------------------------------------------------

	private void run() {
		boolean logged = false;
		while (!_stopped) {
			long pause;
			// Whatever is thrown: an exception leaving this method would end the reading for good.
			try {
				pause = step();
				logged = false;
			} catch (Throwable ex) {
				if (_stopped) {
					Logger.info("The stop has cut off the reading of a document.", ReadingService.class);
					return;
				}
				if (!logged) {
					Logger.error("The reading of the documents failed. It is tried again.", ex, ReadingService.class);
					logged = true;
				}
				pause = Math.max(1, getConfig().getRetryInterval());
			}
			if (pause > 0) {
				try {
					_wake.tryAcquire(pause, TimeUnit.MILLISECONDS);
				} catch (InterruptedException ex) {
					// The loop ends if the service is stopped.
				}
			}
		}
	}

	/** @return How long to wait before the next step, in milliseconds, unless something is committed. */
	private long step() {
		// What is committed from here on may not be seen by the step any more.
		_wake.drainPermits();
		Step step = asRoot(this::next);
		switch (step.kind()) {
			case WAIT:
				return step.time();
			case CHECK:
				String problem = check();
				if (!_stopped) {
					asRoot(() -> storeProblem(problem));
				}
				return 0;
			case READ:
				read(step.document());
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

		TLObject archive = archive();
		if (Boolean.TRUE.equals(archive.tValueByName(HALTED))) {
			return new Step(Kind.WAIT, null, IDLE_TIME);
		}

		if (archive.tValueByName(PROBLEM) == null) {
			// The person who resumes the reading clears the problem to have it tried at once.
			_problemKnown = false;
		} else if (!_problemKnown) {
			// From before the start.
			return new Step(Kind.CHECK, null, 0);
		} else {
			long pause = _retryAt - System.currentTimeMillis();
			return pause > 0 ? new Step(Kind.WAIT, null, pause) : new Step(Kind.CHECK, null, 0);
		}

		List<TLObject> waiting = DocumentQueries.inState(PENDING);
		if (!waiting.isEmpty()) {
			TLObject document = Collections.min(waiting, QUEUE);
			inTransaction(I18NConstants.TX_READING, () -> setState(document, READING));
			return new Step(Kind.READ, document, 0);
		}

		if (_withoutNumbers == null) {
			_withoutNumbers = new ArrayDeque<>(DocumentQueries.withoutNumbers());
		}
		TLObject document = _withoutNumbers.poll();
		return document == null ? new Step(Kind.WAIT, null, IDLE_TIME) : new Step(Kind.NUMBERS, document, 0);
	}

	private void read(TLObject document) {
		Person account = asRoot(() -> reader(document));
		if (account == null) {
			return;
		}

		Object reading = null;
		for (int attempt = 1; attempt <= 2; attempt++) {
			reading = inContext(account, () -> readScript().execute(document));
			if (_stopped) {
				// What comes out of a reading that is cut off is no result.
				return;
			}
			if (!(reading instanceof Map<?, ?> result) || result.get("error") == null
				|| Boolean.TRUE.equals(result.get("tooLarge"))) {
				break;
			}
			String problem = check();
			if (_stopped) {
				return;
			}
			if (problem != null) {
				// The next step makes the document pending again, which keeps its place.
				asRoot(() -> storeProblem(problem));
				return;
			}
			if (!asRoot(() -> Boolean.valueOf(isReading(document))).booleanValue()) {
				return;
			}
		}
		store(account, document, reading);
	}

	private void store(Person account, TLObject document, Object reading) {
		for (int attempt = 1;; attempt++) {
			try {
				// In a session of its own, which sees what a person changed while the document was read.
				inContext(account, () -> {
					if (isReading(document)) {
						inTransaction(I18NConstants.TX_FILED, () -> storeScript().execute(document, reading));
					}
					return null;
				});
				return;
			} catch (RuntimeException ex) {
				if (_stopped) {
					return;
				}
				if (attempt == STORE_ATTEMPTS) {
					Logger.error("Storing what was read in a document failed.", ex, ReadingService.class);
					break;
				}
			}
		}
		asRoot(() -> {
			if (isReading(document)) {
				inTransaction(I18NConstants.TX_FILED, () -> {
					setState(document, FAILED);
					document.tUpdateByName(FILING_MESSAGE,
						Resources.getInstance().getString(I18NConstants.ERROR_NOT_STORED));
				});
			}
			return null;
		});
	}

	private void readNumbers(TLObject document) {
		Person account = asRoot(() -> reader(document));
		if (account == null) {
			return;
		}
		try {
			Object numbers = inContext(account, () -> readNumbersScript().execute(document));
			if (_stopped) {
				return;
			}
			inContext(account, () -> {
				if (document.tValid()) {
					inTransaction(I18NConstants.TX_NUMBERS, () -> storeNumbersScript().execute(document, numbers));
				}
				return null;
			});
		} catch (RuntimeException ex) {
			if (_stopped) {
				return;
			}
			String problem = check();
			if (_stopped) {
				return;
			}
			if (problem == null) {
				// Tried again after the next start. Whoever needs the numbers before gets them then.
				Logger.warn("The numbers of a document could not be read: " + ex.getMessage(), ReadingService.class);
			} else {
				_withoutNumbers.addFirst(document);
				asRoot(() -> storeProblem(problem));
			}
		}
	}

	private String check() {
		Object problem = asRoot(() -> checkScript().execute());
		return problem == null ? null : problem.toString();
	}

	private Void storeProblem(String problem) {
		if (problem == null) {
			_problemKnown = false;
		} else {
			_retryInterval = _problemKnown ? Math.min(2 * _retryInterval, getConfig().getMaxRetryInterval())
				: getConfig().getRetryInterval();
			_retryAt = System.currentTimeMillis() + _retryInterval;
			_problemKnown = true;
		}
		TLObject archive = archive();
		if (problem == null || !problem.equals(archive.tValueByName(PROBLEM))) {
			if (problem != null) {
				Logger.warn("The language model does not answer, the documents wait: " + problem, ReadingService.class);
			}
			inTransaction(I18NConstants.TX_PROBLEM, () -> archive.tUpdateByName(PROBLEM, problem));
		}
		return null;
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
		Person root = root();
		return document.tValueByName("owner") instanceof Person owner
			&& inContext(owner, () -> Boolean.valueOf(!DocumentQueries.discoverable(List.of(document)).isEmpty()))
				.booleanValue() ? owner : root;
	}

	private static boolean isReading(TLObject document) {
		return document.tValid() && document.tValueByName(FILING_STATE) == DocumentQueries.state(READING);
	}

	private static void setState(TLObject document, String state) {
		document.tUpdateByName(FILING_STATE, DocumentQueries.state(state));
	}

	/** What all users share. */
	static TLObject archive() {
		return (TLObject) TLModelUtil.resolveQualifiedName("scriniarius#ROOT");
	}

	private static KnowledgeBase kb() {
		return PersistencyLayer.getKnowledgeBase();
	}

	private static void inTransaction(ResKey message, Runnable change) {
		try (Transaction tx = kb().beginTransaction(message)) {
			change.run();
			tx.commit();
		}
	}

	private static Person root() {
		return ThreadContext.inSystemContext(ReadingService.class, () -> PersonManager.getManager().getRoot());
	}

	private static <T> T asRoot(Supplier<T> action) {
		return inContext(root(), action);
	}

	/** Runs the action in a session of its own, which sees everything committed before. */
	private static <T> T inContext(Person account, Supplier<T> action) {
		return TLContextManager.inPersonContext(account, action::get);
	}

	// The scripts are compiled when they are first needed: the model they name must be loaded.

	private QueryExecutor readScript() {
		return _read != null ? _read : (_read = QueryExecutor.compile(getConfig().getRead()));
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
