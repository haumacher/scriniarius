/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import com.top_logic.base.administration.MaintenanceWindowManager;
import com.top_logic.basic.Logger;
import com.top_logic.basic.module.ModuleUtil;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.UpdateListener;

import de.haumacher.scriniarius.program.ProgramThread;

/**
 * A thread that works through what is to be done to the documents, step by step.
 *
 * <p>
 * It has no list of its own: each step looks into the archive. A commit wakes the thread, since it
 * may bring new work.
 * </p>
 *
 * <p>
 * In the maintenance window it does nothing: at its end the history may be cut and the services restarted.
 * </p>
 */
final class BackgroundLoop {

	/** Commits wake the thread; this is only for the case that one was missed. In milliseconds. */
	static final long IDLE_TIME = 5 * 60 * 1000L;

	/** How often to look whether the maintenance window has ended, in milliseconds. */
	private static final long MAINTENANCE_PAUSE = 5 * 1000L;

	/** How long a stop waits for the current step, in milliseconds. */
	private static final long STOP_TIME = 5 * 1000L;

	private final String _name;

	private final Class<?> _owner;

	private final LongSupplier _step;

	private final LongSupplier _failurePause;

	private final Runnable _start = this::start;

	private final Semaphore _wake = new Semaphore(0);

	private final UpdateListener _onCommit = (sender, event) -> _wake.release();

	private KnowledgeBase _kb;

	private ProgramThread _thread;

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
		_thread = new ProgramThread(this::run, _name);
		_thread.setDaemon(true);
		_thread.start();
	}

	/**
	 * Lets the current step be the last one.
	 *
	 * <p>
	 * A program the step has started is ended, and what the step is storing at this moment is waited for, but not a
	 * language model, which might take many minutes. Such a step ends by itself, and its result is dropped. The
	 * thread is not interrupted: it
	 * may be using the database, and an interrupt closes the files an embedded database has open. After a
	 * restart of the persistency layer, the application would not come back.
	 * </p>
	 */
	void stop() {
		ModuleUtil.INSTANCE.cancelWhenRunning(_start);
		ProgramThread thread;
		synchronized (this) {
			_stopped = true;
			thread = _thread;
			if (thread == null) {
				return;
			}
			_kb.removeUpdateListener(_onCommit);
		}
		thread.endPrograms();
		_wake.release();
		try {
			thread.join(STOP_TIME);
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * Whether the thread is to end or the application is in the maintenance window: what comes out of a step that is
	 * cut off is no result.
	 */
	boolean isStopped() {
		return _stopped || MaintenanceWindowManager.isMaintenanceActive();
	}

	private void run() {
		boolean logged = false;
		while (!_stopped) {
			long pause;
			// Whatever is thrown: an exception leaving this method would end the work for good.
			try {
				// What is committed from here on may not be seen by the step any more.
				_wake.drainPermits();
				if (isStopped()) {
					pause = MAINTENANCE_PAUSE;
				} else {
					pause = _step.getAsLong();
					logged = false;
				}
			} catch (Throwable ex) {
				if (_stopped) {
					Logger.info("The stop has cut off '" + _name + "'.", _owner);
					return;
				}
				if (isStopped()) {
					Logger.info("The maintenance window has cut off '" + _name + "'.", _owner);
				} else if (!logged) {
					Logger.error("A step of '" + _name + "' failed. It is tried again.", ex, _owner);
					logged = true;
				}
				pause = Math.max(1, _failurePause.getAsLong());
			}
			if (pause > 0 && !_stopped) {
				try {
					_wake.tryAcquire(pause, TimeUnit.MILLISECONDS);
				} catch (InterruptedException ex) {
					// The loop ends if the service is stopped.
				}
			}
		}
	}

}
