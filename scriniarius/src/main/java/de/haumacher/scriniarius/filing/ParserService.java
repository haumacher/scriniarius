/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import static de.haumacher.scriniarius.filing.Archive.*;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import com.top_logic.base.administration.MaintenanceWindowManager;
import com.top_logic.basic.Logger;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.module.ConfiguredManagedClass;
import com.top_logic.basic.module.ServiceDependencies;
import com.top_logic.basic.module.TypedRuntimeModule;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.dom.Expr;
import com.top_logic.model.search.expr.query.QueryExecutor;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.account.ParserRequests;
import de.haumacher.scriniarius.account.ParserRequests.Tried;
import de.haumacher.scriniarius.account.ParserRequests.Work;
import de.haumacher.scriniarius.bank.parser.DraftException;
import de.haumacher.scriniarius.bank.parser.DraftException.Reason;
import de.haumacher.scriniarius.bank.parser.FormFiller;
import de.haumacher.scriniarius.bank.parser.FormFiller.Filled;
import de.haumacher.scriniarius.bank.parser.ParserDrafter;
import de.haumacher.scriniarius.bank.parser.ParserDrafter.Draft;
import de.haumacher.scriniarius.bank.parser.WrittenParser;
import de.haumacher.scriniarius.bank.parser.result.DocumentKind;

/**
 * Has the language model write the parsers and fill in the forms somebody has asked for, one after the other.
 *
 * <p>
 * The queue are the requests ({@link ParserRequests}), which also tell how far the work is. One that was cut off by a stop
 * of the application is begun anew. The language model is asked with the account that has asked for it.
 * </p>
 *
 * <p>
 * The reading of the documents does not wait for this: it has a thread of its own.
 * </p>
 */
@ServiceDependencies({
	// Active as long as this service: when both are stopped in the maintenance window, no step begins in between.
	MaintenanceWindowManager.Module.class,
	ModelService.Module.class,
	PersistencyLayer.Module.class,
	PersonManager.Module.class,
})
@Label("Writing of parsers")
public class ParserService extends ConfiguredManagedClass<ParserService.Config> {

	/** Name of the thread that has the parsers written. */
	public static final String THREAD = "parser-writing";

	/** After what time a step that failed is tried again, in milliseconds. */
	private static final long RETRY_INTERVAL = 60 * 1000L;

	/** The model has used up its output for thinking or has said nothing: {@link ParserDrafter} asks once more, for less. */
	private static final List<ResKey> NO_ANSWER = List.of(
		com.top_logic.ai.core.scripting.I18NConstants.ERROR_OUTPUT_LIMIT_REACHED__TOKENS.fill(null).plain(),
		com.top_logic.ai.core.scripting.I18NConstants.ERROR_MODEL_OUTPUT_LIMIT_REACHED.plain(),
		com.top_logic.ai.core.scripting.I18NConstants.ERROR_RUN_WITHOUT_ANSWER__REASON.fill(null).plain());

	/**
	 * Configuration options for {@link ParserService}.
	 */
	public interface Config extends ConfiguredManagedClass.Config<ParserService> {

		/**
		 * Asks the language model: a TL-Script function <code>messages -&gt; format -&gt; ...</code>, run outside a transaction. The format
		 * of the answer is that of <code>aiChat</code>, and nothing if the answer is a text. The result is
		 * a dictionary with the <code>answer</code>, or with the message of a failure as <code>error</code>.
		 */
		@Name("ask")
		@Mandatory
		Expr getAsk();

	}

	/** The parser is not wanted any more, or the application stops. */
	private static final class CutOff extends RuntimeException {
		CutOff() {
			super("The work is cut off.");
		}
	}

	private final BackgroundLoop _loop = new BackgroundLoop(THREAD, ParserService.class, () -> RETRY_INTERVAL, this::step);

	/** Compiled when it is first needed: the model must be loaded. Used by the thread of the service only. */
	private QueryExecutor _ask;

	/**
	 * Creates a {@link ParserService} from configuration.
	 */
	public ParserService(InstantiationContext context, Config config) {
		super(context, config);
	}

	@Override
	protected void startUp() {
		super.startUp();
		_loop.startWhenRunning();
	}

	@Override
	protected void shutDown() {
		_loop.stop();
		super.shutDown();
	}

	/** The step of the {@link BackgroundLoop}. */
	private long step() {
		TLObject request = changing(administrator(), () -> {
			// There is only this thread: what is being written here was cut off.
			List<TLObject> cutOff = ParserRequests.writing();
			if (!cutOff.isEmpty()) {
				inTransaction(I18NConstants.TX_WRITING_PARSER, () -> cutOff.forEach(ParserRequests::cutOff));
			}
			return ParserRequests.waiting().stream().findFirst().orElse(null);
		});
		if (request == null) {
			return BackgroundLoop.IDLE_TIME;
		}
		Work work;
		try {
			work = changing(administrator(), () -> {
				Work[] result = new Work[1];
				inTransaction(I18NConstants.TX_WRITING_PARSER, () -> result[0] = ParserRequests.begin(request));
				return result[0];
			});
		} catch (Error ex) {
			// The next one would never have its turn.
			log(ex);
			changing(administrator(), () -> {
				inTransaction(I18NConstants.TX_WRITING_PARSER, () -> ParserRequests.fail(request, null));
				return null;
			});
			return 0;
		}
		if (work != null) {
			write(request, work);
		}
		return 0;
	}

	private void write(TLObject request, Work begun) {
		Work work = begun;
		DraftException failure;
		try {
			if (work.file() == null) {
				throw new DraftException(Reason.UNREADABLE);
			}
			Person account = work.account() == null ? administrator() : work.account();
			if (begun.form() != null) {
				Filled filled = inContext(account, () -> new FormFiller(this::ask, ParserRequests::problems).fill(begun.form(), begun.calls(),
					call -> change(request, begun, () -> ParserRequests.round(request, call))));
				change(request, begun, () -> ParserRequests.store(request, begun, filled));
				return;
			}
			Work full = inContext(account, begun::withSimilar);
			work = full;
			Draft draft = inContext(account, () -> new ParserDrafter(messages -> ask(messages, null), written -> ParserRequests.fitsOther(written, full), ParserRequests::problems,
				ParserRequests.archive(full, this::checkRunning))
				.draft(full.file(), full.order(), progress(request, full)));
			List<Tried> others = inContext(account, () -> ParserRequests.tryOthers(draft, full, this::checkRunning));
			change(request, full, () -> ParserRequests.store(request, full, draft, others));
			return;
		} catch (CutOff ex) {
			return;
		} catch (DraftException ex) {
			failure = ex;
		} catch (RuntimeException | Error ex) {
			// Never tried again by itself: it would fail for ever, and the language model costs something each time.
			log(ex);
			failure = null;
		}
		DraftException reason = failure;
		try {
			change(request, work, () -> ParserRequests.fail(request, reason));
		} catch (CutOff ex) {
			// Nobody wants to know.
		}
	}

	/** Stores each step at once, so that everybody sees what is going on. */
	private ParserDrafter.Progress progress(TLObject request, Work work) {
		return new ParserDrafter.Progress() {
			@Override
			public void kind(DocumentKind kind) {
				change(request, work, () -> ParserRequests.kind(request, kind));
			}

			@Override
			public void round(int round) {
				change(request, work, () -> ParserRequests.round(request, round));
			}

			@Override
			public void shown(int documents) {
				change(request, work, () -> ParserRequests.shown(request, documents));
			}

			@Override
			public void tried(int round, WrittenParser parser, Collection<String> leftOut, List<ResKey> reasons) {
				change(request, work, () -> ParserRequests.tried(request, round, parser, leftOut, reasons));
			}

			@Override
			public void taken(int round, WrittenParser parser, Collection<String> leftOut) {
				change(request, work, () -> ParserRequests.taken(request, round, parser, leftOut));
			}
		};
	}

	private void checkRunning() {
		if (_loop.isStopped()) {
			throw new CutOff();
		}
	}

	/** The message may quote the document, its class and place do not. */
	private static void log(Throwable ex) {
		StackTraceElement[] trace = ex.getStackTrace();
		Logger.error("Writing a parser or filling in a form failed: " + ex.getClass().getName() + (trace.length == 0 ? "" : " at " + trace[0]), ParserService.class);
	}

	/**
	 * Stores something about the request in a session of its own, which sees what has changed meanwhile.
	 *
	 * @throws CutOff
	 *         If the request is not wanted any more, or the document has another file: then it has begun anew, or for a form, it has ended.
	 */
	private void change(TLObject request, Work work, Runnable change) {
		checkRunning();
		boolean done = changing(administrator(), () -> {
			// The context this one is within may have begun before the change.
			HistoryUtils.updateSessionRevision();
			if (!ParserRequests.isWanted(request, work)) {
				return Boolean.FALSE;
			}
			boolean unchanged = ParserRequests.isUnchanged(work);
			inTransaction(I18NConstants.TX_WRITING_PARSER, unchanged ? change : () -> ParserRequests.fileChanged(request));
			return Boolean.valueOf(unchanged);
		}).booleanValue();
		if (!done) {
			throw new CutOff();
		}
	}

	private String ask(List<Map<String, Object>> messages, Map<String, Object> format) {
		if (_ask == null) {
			_ask = QueryExecutor.compile(getConfig().getAsk());
		}
		Map<?, ?> result = (Map<?, ?>) _ask.execute(messages, format);
		if (_loop.isStopped()) {
			// What comes out of a request that is cut off is no answer.
			throw new CutOff();
		}
		Object error = result.get("error");
		if (error == null) {
			return (String) result.get("answer");
		}
		ResKey kind = error instanceof ResKey key ? key.plain() : null;
		if (NO_ANSWER.contains(kind)) {
			return "";
		}
		// What the provider says may quote the request.
		Logger.warn("The language model has not answered to the request for a parser or a form: " + (kind == null ? "unknown failure" : kind.getKey()), ParserService.class);
		throw new DraftException(com.top_logic.ai.core.scripting.I18NConstants.ERROR_CONTEXT_WINDOW_FULL.plain().equals(kind) ? Reason.TOO_LONG : Reason.NO_MODEL);
	}

	/**
	 * Module of the {@link ParserService}.
	 */
	public static final class Module extends TypedRuntimeModule<ParserService> {

		/** Singleton for this module. */
		public static final Module INSTANCE = new Module();

		private Module() {
			// Singleton constructor.
		}

		@Override
		public Class<ParserService> getImplementation() {
			return ParserService.class;
		}
	}
}
