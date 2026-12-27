/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.office;

import com.top_logic.basic.util.ResKey;

/**
 * Why there is no PDF file for an office file.
 */
public class OfficeFailure extends Exception {

	private final ResKey _reason;

	private final boolean _server;

	private OfficeFailure(ResKey reason, boolean server, Throwable cause) {
		super(reason.toString(), cause);
		_reason = reason;
		_server = server;
	}

	/** The file is to blame: a further attempt fails as well. */
	static OfficeFailure ofFile(ResKey reason, Throwable cause) {
		return new OfficeFailure(reason, false, cause);
	}

	/** The server is to blame: once it is put right, the file can be converted. */
	static OfficeFailure ofServer(ResKey reason, Throwable cause) {
		return new OfficeFailure(reason, true, cause);
	}

	/** The storage of the application does not have the file. */
	public static OfficeFailure unreadable() {
		return ofFile(I18NConstants.ERROR_UNREADABLE, null);
	}

	/** The message for the user. */
	public ResKey getReason() {
		return _reason;
	}

	/** Whether the server is to blame, and not the file. */
	public boolean isOfServer() {
		return _server;
	}

}
