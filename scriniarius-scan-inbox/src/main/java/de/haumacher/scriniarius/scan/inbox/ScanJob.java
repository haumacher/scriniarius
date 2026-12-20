package de.haumacher.scriniarius.scan.inbox;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.util.ResKey;

/**
 * The request of a person working in the application that a scanner of one of their devices
 * scans.
 *
 * <p>
 * The job waits until the device fetches it, and then until the device hands the pages in as a
 * {@link Submission} or reports that it cannot scan. Whoever asked for the scan waits for
 * {@link #result()}.
 * </p>
 */
public class ScanJob {

	/** Scanning the page lying on the glass plate. */
	public static final String SOURCE_PLATEN = "platen";

	/** Scanning all sheets lying in the document feeder. */
	public static final String SOURCE_FEEDER = "feeder";

	private final String _id;

	private final String _owner;

	private final String _deviceId;

	private final String _deviceName;

	private final String _scannerId;

	private final String _source;

	private final boolean _duplex;

	private final int _resolution;

	private final String _mode;

	private final Instant _created = Instant.now();

	private final CountDownLatch _fetched = new CountDownLatch(1);

	private final CompletableFuture<List<List<BinaryData>>> _result = new CompletableFuture<>();

	private volatile Instant _fetchedAt;

	/**
	 * Creates a {@link ScanJob}.
	 *
	 * @param id
	 *        The identifier the device names the job by.
	 * @param owner
	 *        The login name of the account asking for the scan.
	 * @param deviceId
	 *        The identifier of the device that is to scan.
	 * @param deviceName
	 *        The name of that device.
	 * @param scannerId
	 *        The identifier the device gave the scanner.
	 * @param source
	 *        {@link #SOURCE_PLATEN} or {@link #SOURCE_FEEDER}.
	 * @param duplex
	 *        Whether both sides of a sheet are scanned.
	 * @param resolution
	 *        The resolution in dots per inch.
	 * @param mode
	 *        <code>color</code>, <code>gray</code> or <code>lineart</code>.
	 */
	public ScanJob(String id, String owner, String deviceId, String deviceName, String scannerId, String source,
			boolean duplex, int resolution, String mode) {
		_id = id;
		_owner = owner;
		_deviceId = deviceId;
		_deviceName = deviceName;
		_scannerId = scannerId;
		_source = source;
		_duplex = duplex;
		_resolution = resolution;
		_mode = mode;
	}

	/** The identifier the device names the job by. */
	public String getId() {
		return _id;
	}

	/** The login name of the account asking for the scan. */
	public String getOwner() {
		return _owner;
	}

	/** The identifier of the device that is to scan. */
	public String getDeviceId() {
		return _deviceId;
	}

	/** The name of the device that is to scan. */
	public String getDeviceName() {
		return _deviceName;
	}

	/** The identifier the device gave the scanner. */
	public String getScannerId() {
		return _scannerId;
	}

	/** {@link #SOURCE_PLATEN} or {@link #SOURCE_FEEDER}. */
	public String getSource() {
		return _source;
	}

	/** Whether both sides of a sheet are scanned. */
	public boolean isDuplex() {
		return _duplex;
	}

	/** The resolution in dots per inch. */
	public int getResolution() {
		return _resolution;
	}

	/** <code>color</code>, <code>gray</code> or <code>lineart</code>. */
	public String getMode() {
		return _mode;
	}

	/** When the job was asked for. */
	public Instant getCreated() {
		return _created;
	}

	/** When the device fetched the job, <code>null</code> while it waits. */
	public Instant getFetchedAt() {
		return _fetchedAt;
	}

	/**
	 * Hands the job to the device, unless it is handed out or over already.
	 *
	 * @return Whether the job is the device's now.
	 */
	public synchronized boolean fetch() {
		if (_fetchedAt != null || _result.isDone()) {
			return false;
		}
		_fetchedAt = Instant.now();
		_fetched.countDown();
		return true;
	}

	/** Counted down when the device fetched the job. */
	public CountDownLatch fetched() {
		return _fetched;
	}

	/** Whether the job still waits for its pages. */
	public boolean isOpen() {
		return !_result.isDone();
	}

	/** Whether the job ended without pages. */
	public boolean isFailed() {
		return _result.isCompletedExceptionally();
	}

	/** The sheets the device scanned, each with its pages; fails with a {@link ScanJobFailure}. */
	public CompletableFuture<List<List<BinaryData>>> result() {
		return _result;
	}

	/**
	 * Delivers the scanned sheets.
	 *
	 * @return Whether the job was open.
	 */
	public boolean deliver(List<List<BinaryData>> sheets) {
		return _result.complete(sheets);
	}

	/**
	 * Ends the job without pages.
	 *
	 * @return Whether the job was open.
	 */
	public boolean fail(ResKey reason) {
		return _result.completeExceptionally(new ScanJobFailure(reason));
	}

	/**
	 * Why a {@link ScanJob} ended without pages.
	 */
	public static class ScanJobFailure extends Exception {

		private final ResKey _reason;

		/**
		 * Creates a {@link ScanJobFailure}.
		 */
		public ScanJobFailure(ResKey reason) {
			super(reason.toString());
			_reason = reason;
		}

		/** The message for the person who asked for the scan. */
		public ResKey getReason() {
			return _reason;
		}
	}

}
