/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.program;

/**
 * A thread whose programs can be ended from outside.
 *
 * <p>
 * An interrupt would do that as well, but it might come while the thread is using the database, and then it closes
 * the files an embedded database has open.
 * </p>
 */
public final class ProgramThread extends Thread {

	private Process _process;

	private boolean _ended;

	/**
	 * Creates a {@link ProgramThread}.
	 */
	public ProgramThread(Runnable task, String name) {
		super(task, name);
	}

	/**
	 * Ends the program the thread is waiting for, if there is one, and lets it start no other. In the thread,
	 * {@link ProgramDirectory#run} fails with an {@link InterruptedException}.
	 */
	public synchronized void endPrograms() {
		_ended = true;
		if (_process != null) {
			_process.destroyForcibly();
		}
	}

	/** @param process <code>null</code>, if the thread waits for none any more. */
	private synchronized void setProcess(Process process) {
		_process = process;
		if (_ended && process != null) {
			process.destroyForcibly();
		}
	}

	private synchronized boolean isEnded() {
		return _ended;
	}

	/** Tells the current thread for what it waits. */
	static void waitsFor(Process process) {
		if (Thread.currentThread() instanceof ProgramThread thread) {
			thread.setProcess(process);
		}
	}

	/** Fails if the programs of the current thread have been ended. */
	static void check() throws InterruptedException {
		if (Thread.currentThread() instanceof ProgramThread thread && thread.isEnded()) {
			throw new InterruptedException("The programs of the thread have been ended.");
		}
	}

}
