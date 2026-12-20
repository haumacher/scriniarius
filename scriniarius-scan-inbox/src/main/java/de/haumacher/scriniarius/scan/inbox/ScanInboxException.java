package de.haumacher.scriniarius.scan.inbox;

import jakarta.servlet.http.HttpServletResponse;

import com.top_logic.basic.util.ResKey;

/**
 * A request the scan inbox refuses, with the status and the error code of the answer.
 */
public class ScanInboxException extends Exception {

	/** Error code of a message that cannot be read, a missing or wrong value. */
	public static final String INVALID_REQUEST = "invalid_request";

	/** Error code of a token that lacks the scope to hand in scans. */
	public static final String INSUFFICIENT_SCOPE = "insufficient_scope";

	/** Error code of a device, submission, job or target that does not exist for the account. */
	public static final String NOT_FOUND = "not_found";

	/** Error code of a device the account did not register, or that was removed. */
	public static final String UNKNOWN_DEVICE = "unknown_device";

	/** Error code of a request that does not fit the state of the submission or job. */
	public static final String CONFLICT = "conflict";

	/** Error code of a page or scan that is too large. */
	public static final String TOO_LARGE = "too_large";

	/** Error code of a page of a content type that is not accepted. */
	public static final String UNSUPPORTED_TYPE = "unsupported_type";

	/** Error code of a scan the application could not store. */
	public static final String FAILED = "failed";

	private final int _status;

	private final String _code;

	private final ResKey _errorKey;

	/**
	 * Creates a {@link ScanInboxException}.
	 *
	 * @param status
	 *        The HTTP status of the answer.
	 * @param code
	 *        The error code of the answer.
	 * @param errorKey
	 *        The message for the person using the client.
	 */
	public ScanInboxException(int status, String code, ResKey errorKey) {
		super(code);
		_status = status;
		_code = code;
		_errorKey = errorKey;
	}

	/** The HTTP status of the answer. */
	public int getStatus() {
		return _status;
	}

	/** The error code of the answer. */
	public String getCode() {
		return _code;
	}

	/** The message for the person using the client. */
	public ResKey getErrorKey() {
		return _errorKey;
	}

	/** A message that cannot be read, a missing or wrong value. */
	public static ScanInboxException invalid(ResKey message) {
		return new ScanInboxException(HttpServletResponse.SC_BAD_REQUEST, INVALID_REQUEST, message);
	}

	/** Something that does not exist for the account. */
	public static ScanInboxException notFound(ResKey message) {
		return new ScanInboxException(HttpServletResponse.SC_NOT_FOUND, NOT_FOUND, message);
	}

	/** A device the account did not register: the client registers it and tries again. */
	public static ScanInboxException unknownDevice(ResKey message) {
		return new ScanInboxException(HttpServletResponse.SC_NOT_FOUND, UNKNOWN_DEVICE, message);
	}

	/** A request that does not fit the state of the submission or job. */
	public static ScanInboxException conflict(ResKey message) {
		return new ScanInboxException(HttpServletResponse.SC_CONFLICT, CONFLICT, message);
	}

	/** A page or scan that is too large. */
	public static ScanInboxException tooLarge(ResKey message) {
		return new ScanInboxException(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE, TOO_LARGE, message);
	}

	/** A scan the application could not store. */
	public static ScanInboxException failed(ResKey message) {
		return new ScanInboxException(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, FAILED, message);
	}

}
