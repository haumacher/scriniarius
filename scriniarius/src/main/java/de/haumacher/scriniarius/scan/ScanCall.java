/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.scan;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import com.top_logic.basic.thread.CancelScope;
import com.top_logic.util.error.TopLogicException;

/**
 * A running call of the scan program.
 *
 * <p>
 * Closing the call ends the program, if it still runs.
 * </p>
 */
class ScanCall implements AutoCloseable {

	private final File _errors;

	private final Process _process;

	/**
	 * Starts the scan program.
	 *
	 * @param command
	 *        The program and its arguments.
	 * @param output
	 *        Where the output of the program goes to.
	 */
	ScanCall(List<String> command, ProcessBuilder.Redirect output) throws IOException {
		_errors = File.createTempFile("scan", ".log");
		try {
			_process = new ProcessBuilder(command)
				.redirectOutput(output)
				.redirectError(_errors)
				.start();
		} catch (IOException ex) {
			Files.deleteIfExists(_errors.toPath());
			throw new TopLogicException(
				I18NConstants.ERROR_SCAN_NOT_STARTED__COMMAND_MSG.fill(command.get(0), ex.getMessage()), ex);
		}
	}

	/**
	 * Waits for the end of the program and fails with what it reported, if it failed or delivered
	 * nothing.
	 *
	 * <p>
	 * In a job that is cancelled, the wait ends at once.
	 * </p>
	 *
	 * @param timeoutMillis
	 *        The time after which the program is given up.
	 * @param timeoutSeconds
	 *        The time to name in the message, if the program is given up.
	 */
	void await(long timeoutMillis, int timeoutSeconds, BooleanSupplier delivered) throws IOException {
		try {
			boolean ended =
				CancelScope.runInterruptibly(() -> _process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS));
			if (!ended) {
				throw new TopLogicException(I18NConstants.ERROR_SCAN_TIMEOUT__SECONDS.fill(timeoutSeconds));
			}
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new TopLogicException(I18NConstants.ERROR_SCAN_FAILED__MSG.fill(ex.getMessage()), ex);
		}
		if (_process.exitValue() != 0 || !delivered.getAsBoolean()) {
			String message = text(_errors).trim();
			throw new TopLogicException(I18NConstants.ERROR_SCAN_FAILED__MSG.fill(message));
		}
	}

	/**
	 * What the program printed into the given file.
	 *
	 * <p>
	 * It contains names as the devices report them. One that is not in UTF-8 must not make all the
	 * others unreadable, so what cannot be read is replaced.
	 * </p>
	 */
	static String text(File output) throws IOException {
		return new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8);
	}

	@Override
	public void close() throws IOException {
		if (_process.isAlive()) {
			// What the program started itself would go on without it.
			_process.descendants().forEach(ProcessHandle::destroyForcibly);
			_process.destroyForcibly();
		}
		Files.deleteIfExists(_errors.toPath());
	}

}
