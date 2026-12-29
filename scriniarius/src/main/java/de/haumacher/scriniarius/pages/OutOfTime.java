/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.pages;

/**
 * A page takes too long, or the thread is asked to end.
 *
 * <p>
 * This is no {@link java.io.IOException}, since PDFBox goes on after some of these.
 * </p>
 */
public final class OutOfTime extends RuntimeException {

	private OutOfTime() {
		super("The page takes too long.");
	}

	/**
	 * Fails if the time is over or the thread is interrupted.
	 *
	 * @param deadline
	 *        By {@link System#nanoTime()}.
	 */
	public static void check(long deadline) {
		if (System.nanoTime() - deadline > 0 || Thread.currentThread().isInterrupted()) {
			throw new OutOfTime();
		}
	}

}
