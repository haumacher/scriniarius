/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.provider.ScriptedModel.Reply;
import com.top_logic.ai.core.provider.ScriptedProvider;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

import de.haumacher.scriniarius.webdav.WebDavService;

/**
 * A stop of the application cuts off the reading of documents, whoever started it. The documents
 * still pending are read after the next start.
 */
public class TestResumeFiling extends BasicTestCase {

	private static final String DESCRIPTION =
		"{\"title\": \"Read by the model\", \"kind\": \"letter\", \"text\": \"Some text\"}";

	private static final String ASSIGNMENT = "{\"tags\": [], \"persons\": []}";

	private Person _anna;

	private TLObject _area;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		stop();
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
		_anna = FilingFixture.account("resume-test-anna");
		_area = FilingFixture.area("Home of Anna", _anna);
	}

	@Override
	protected void tearDown() throws Exception {
		ModuleUtil.INSTANCE.setApplicationServices(null);
		if (!WebDavService.Module.INSTANCE.isActive()) {
			ModuleUtil.INSTANCE.startUp(WebDavService.Module.INSTANCE);
		}
		super.tearDown();
	}

	/** Every pending document is read, in the area of its own; what is settled is left alone. */
	public void testPendingDocumentsAreRead() throws Exception {
		AtomicInteger described = new AtomicInteger();
		ScriptedProvider.install((request, turn) -> {
			if (request.tools().isEmpty() && !request.messages().toString().contains(ASSIGNMENT)) {
				described.incrementAndGet();
				return Reply.text(DESCRIPTION);
			}
			return Reply.text(ASSIGNMENT);
		});
		TLObject first = document("First", "pending");
		TLObject second = document("Second", "pending");
		TLObject failed = document("Failed", "failed");
		TLObject unmatched = document("Unmatched", "unmatched");

		start();

		awaitState(first, "unmatched");
		awaitState(second, "unmatched");
		assertEquals("Read by the model", name(first));
		assertEquals("Read by the model", name(second));
		assertEquals("failed", state(failed));
		assertEquals("Failed", name(failed));
		assertEquals("Unmatched", name(unmatched));
		assertEquals("Only the pending ones are read.", 2, described.get());
	}

	/** A reading that is cut off is no failed one: the document stays pending and is read after the start. */
	public void testStopWhileReading() throws Exception {
		CountDownLatch reading = new CountDownLatch(1);
		CountDownLatch never = new CountDownLatch(1);
		ScriptedProvider.install((request, turn) -> {
			reading.countDown();
			try {
				never.await();
			} catch (InterruptedException ex) {
				throw new IllegalStateException("The connection was closed.", ex);
			}
			return Reply.text(DESCRIPTION);
		});
		TLObject document = document("Scan", "pending");
		start();
		assertTrue("The reading has begun.", reading.await(20, TimeUnit.SECONDS));

		stop();
		awaitNoThread();
		assertEquals("pending", state(document));
		assertEquals("Scan", name(document));

		ScriptedProvider.install((request, turn) -> Reply.text(
			request.tools().isEmpty() && !request.messages().toString().contains(ASSIGNMENT) ? DESCRIPTION : ASSIGNMENT));
		start();
		awaitState(document, "unmatched");
		assertEquals("Read by the model", name(document));
	}

	private TLObject document(String name, String state) {
		TLObject result = (TLObject) FilingFixture.change(_anna, """
			area -> name -> state -> {
			  document = new(`scriniarius:Document`);
			  $document.set(`scriniarius:Document#area`, $area);
			  $document.set(`scriniarius:Document#name`, $name);
			  $document.set(`scriniarius:Document#file`,
			    binary(name: "scan.txt", data: $name, contentType: "text/plain", encoding: "utf-8"));
			  $document.set(`scriniarius:Document#filingState`, {
			    "pending": `scriniarius:FilingState#pending`,
			    "failed": `scriniarius:FilingState#failed`,
			    "unmatched": `scriniarius:FilingState#unmatched`
			  }[$state]);
			  $document;
			}""", _area, name, state);
		FilingFixture.pause();
		return result;
	}

	/** As an application starts its services: only then the service takes up the work. */
	private static void start() throws Exception {
		ModuleUtil.INSTANCE.startApplicationServices(List.of(WebDavService.Module.INSTANCE));
	}

	private static void stop() {
		ModuleUtil.INSTANCE.setApplicationServices(null);
		if (WebDavService.Module.INSTANCE.isActive()) {
			ModuleUtil.INSTANCE.shutDown(WebDavService.Module.INSTANCE);
		}
	}

	private static void awaitNoThread() throws InterruptedException {
		for (Thread thread : Thread.getAllStackTraces().keySet()) {
			if (thread.getName().equals("webdav-process")) {
				thread.join(20_000);
				assertFalse("The thread has ended.", thread.isAlive());
			}
		}
	}

	private static void awaitState(TLObject document, String expected) throws InterruptedException {
		long end = System.currentTimeMillis() + 20_000;
		while (!expected.equals(state(document))) {
			assertTrue("Is " + state(document) + ", not " + expected, System.currentTimeMillis() < end);
			Thread.sleep(10);
		}
	}

	private static Object state(TLObject document) {
		return eval("doc -> $doc.get(`scriniarius:Document#filingState`).get(`tl.model:TLClassifier#name`)", document);
	}

	private static Object name(TLObject document) {
		return eval("doc -> $doc.get(`scriniarius:Document#name`)", document);
	}

	/** Evaluates in the current state: the documents are changed by another thread. */
	private static Object eval(String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(FilingFixture.root(), script, arguments);
	}

	/** The services of the filing, and the file access. */
	public static Test suite() {
		return FilingFixture.suite(TestResumeFiling.class, WebDavService.Module.INSTANCE);
	}
}
