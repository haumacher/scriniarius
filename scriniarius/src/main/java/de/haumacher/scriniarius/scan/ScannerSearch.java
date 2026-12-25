/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.scan;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import com.top_logic.basic.StringServices;
import com.top_logic.util.error.TopLogicException;

/**
 * Asks the scan program which scanners there are and what they offer.
 */
class ScannerSearch {

	/** A scanner that answered. */
	record Answer(String device, String options) {
		// Only values.
	}

	private final String _program;

	private final int _timeoutSeconds;

	/**
	 * Creates a {@link ScannerSearch}.
	 *
	 * @param program
	 *        The program <code>scanimage</code>.
	 * @param timeoutSeconds
	 *        The time after which a question is given up.
	 */
	ScannerSearch(String program, int timeoutSeconds) {
		_program = program;
		_timeoutSeconds = timeoutSeconds;
	}

	/** The scanners in the network and at the machine. */
	List<FoundScanner> find() throws IOException {
		try (Question question = new Question(findCommand())) {
			// Without a scanner, the program prints nothing and does not fail.
			return FoundScanner.parse(question.answer(true));
		}
	}

	/** What the given scanner offers, as <code>scanimage --all-options</code> prints it. */
	String options(String device) throws IOException {
		try (Question question = new Question(optionsCommand(device))) {
			return question.answer(false);
		}
	}

	/**
	 * Looks for a scanner at an IP address or host name.
	 *
	 * <p>
	 * All ways to reach it are tried at the same time, but the first in the order of
	 * {@link ScannerAddress#devices(String)} is taken, not the fastest.
	 * </p>
	 */
	Answer at(String address) throws IOException {
		List<String> devices = ScannerAddress.devices(address);
		List<Question> questions = new ArrayList<>();
		try {
			for (String device : devices) {
				questions.add(new Question(optionsCommand(device)));
			}
			for (int n = 0; n < devices.size(); n++) {
				try {
					return new Answer(devices.get(n), questions.get(n).answer(false));
				} catch (TopLogicException ex) {
					// Nobody answers this way.
				}
			}
			throw new TopLogicException(I18NConstants.ERROR_NO_SCANNER_AT__ADDRESS.fill(address));
		} finally {
			for (Question question : questions) {
				question.close();
			}
		}
	}

	List<String> findCommand() {
		return List.of(_program, "-f", FoundScanner.FORMAT);
	}

	List<String> optionsCommand(String device) {
		List<String> command = new ArrayList<>();
		command.add(_program);
		if (!StringServices.isEmpty(device)) {
			command.add("--device-name=" + ScanFunctions.plain(device));
		}
		command.add("--all-options");
		return command;
	}

	/** A call of the scan program whose output is of interest. */
	private class Question implements AutoCloseable {

		private final File _output = File.createTempFile("scan", ".txt");

		private final ScanCall _call;

		private final long _end = System.nanoTime() + TimeUnit.SECONDS.toNanos(_timeoutSeconds);

		Question(List<String> command) throws IOException {
			try {
				_call = new ScanCall(command, ProcessBuilder.Redirect.to(_output));
			} catch (IOException | RuntimeException ex) {
				Files.deleteIfExists(_output.toPath());
				throw ex;
			}
		}

		/**
		 * Waits for the output, no longer than the timeout after the start.
		 *
		 * @param mayBeEmpty
		 *        Whether an empty output is an answer, and not a failure.
		 */
		String answer(boolean mayBeEmpty) throws IOException {
			long rest = Math.max(0, TimeUnit.NANOSECONDS.toMillis(_end - System.nanoTime()));
			_call.await(rest, _timeoutSeconds, () -> mayBeEmpty || _output.length() > 0);
			return ScanCall.text(_output);
		}

		@Override
		public void close() throws IOException {
			try {
				_call.close();
			} finally {
				Files.deleteIfExists(_output.toPath());
			}
		}
	}

}
