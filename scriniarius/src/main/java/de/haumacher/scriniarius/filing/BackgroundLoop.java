/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import com.top_logic.basic.Logger;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.UpdateListener;

/**
 * A thread that works through what is to be done to the documents, step by step.
 *
 * <p>
 * It has no list of its own: each step looks into the archive. A commit wakes the thread, since it
 * may bring new work.
 * </p>
 */
final class BackgroundLoop {

	/** Commits wake the thread; this is only for the case that one was missed. In milliseconds. */
	static final long IDLE_TIME = 5 * 60 * 1000L;

	private final String _name;

	private final Class<?> _owner;

	private final LongSupplier _step;

	private final LongSupplier _failurePause;

	private final Runnable _start = this::start;

	private final Semaphore _wake = new Semaphore(0);

	private final UpdateListener _onCommit = (sender, event) -> _wake.release();

	private KnowledgeBase _kb;

	private Thread _thread;

	private volatile boolean _stopped;

	/**
	 * Creates a {@link BackgroundLoop}.
	 *
	 * @param name
	 *        The name of the thread.
	 * @param owner
	 *        What failures are logged for.
	 * @param failurePause
	 *        How long to wait after a step that failed, in milliseconds.
	 * @param step
	 *        Does the next step, and tells how long to wait before the one after it, in milliseconds,
	 *        unless something is committed.
	 */
	BackgroundLoop(String name, Class<?> owner, LongSupplier failurePause, LongSupplier step) {
		_name = name;
		_owner = owner;
		_failurePause = failurePause;
		_step = step;
	}

	/** Starts the thread once all services are running. */
	void startWhenRunning() {
		ModuleUtil.INSTANCE.whenRunning(_start);
	}

	private synchronized void start() {
		if (_stopped || _thread != null) {
			return;
		}
		_kb = Archive.kb();
		_kb.addUpdateListener(_onCommit);
		_thread = new Thread(this::run, _name);
		_thread.setDaemon(true);
		_thread.start();
	}

	/** Cuts off the current step: the stop does not wait for it, which might take many minutes. */
	void stop() {
		ModuleUtil.INSTANCE.cancelWhenRunning(_start);
		synchronized (this) {
			_stopped = true;
			if (_thread != null) {
				_kb.removeUpdateListener(_onCommit);
				_thread.interrupt();
			}
		}
	}

	/** Whether the thread is to end: what comes out of a step that is cut off is no result. */
	boolean isStopped() {
		return _stopped;
	}

	private void run() {
		boolean logged = false;
		while (!_stopped) {
			long pause;
			// Whatever is thrown: an exception leaving this method would end the work for good.
			try {
				// What is committed from here on may not be seen by the step any more.
				_wake.drainPermits();
				pause = _step.getAsLong();
				logged = false;
			} catch (Throwable ex) {
				if (_stopped) {
					Logger.info("The stop has cut off '" + _name + "'.", _owner);
					return;
				}
				if (!logged) {
					Logger.error("A step of '" + _name + "' failed. It is tried again.", ex, _owner);
					logged = true;
				}
				pause = Math.max(1, _failurePause.getAsLong());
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

}
