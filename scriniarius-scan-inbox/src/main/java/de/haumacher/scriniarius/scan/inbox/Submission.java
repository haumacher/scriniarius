package de.haumacher.scriniarius.scan.inbox;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.top_logic.basic.io.binary.BinaryData;

/**
 * A scan on its way from a device to the application: the pages received so far.
 *
 * <p>
 * A submission lives in the memory of the {@link ScanInboxService} only. Nothing of it is stored
 * before it is completed.
 * </p>
 */
public class Submission {

	/**
	 * How far a {@link Submission} is.
	 */
	public enum State {
		/** Pages are accepted. */
		OPEN("open"),

		/** The application has the scan. */
		COMPLETED("completed"),

		/** The application could not store the scan. */
		FAILED("failed"),

		/** The device dropped the scan. */
		CANCELLED("cancelled");

		private final String _externalName;

		State(String externalName) {
			_externalName = externalName;
		}

		/** The name of the state in the protocol. */
		public String getExternalName() {
			return _externalName;
		}
	}

	/**
	 * What the application made of a scan.
	 *
	 * @param id
	 *        The identifier of the object.
	 * @param label
	 *        How the object is called.
	 */
	public record Result(String id, String label) {
		// Pure value.
	}

	private record Page(BinaryData data, Integer sheet) {
		// Pure value.
	}

	private final String _id;

	private final String _owner;

	private final String _deviceId;

	private final String _deviceName;

	private final String _target;

	private final String _title;

	private final String _job;

	private final TreeMap<Integer, Page> _pages = new TreeMap<>();

	private long _size;

	private State _state = State.OPEN;

	private List<Result> _results = List.of();

	private String _message;

	private Instant _touched = Instant.now();

	private int _closedPages;

	/**
	 * Creates a {@link Submission}.
	 *
	 * @param id
	 *        The identifier the device names the submission by.
	 * @param owner
	 *        The login name of the account handing the scan in.
	 * @param deviceId
	 *        The identifier of the device handing the scan in.
	 * @param deviceName
	 *        The name of that device.
	 * @param target
	 *        The identifier of the place the scan goes to, <code>null</code> to let the application
	 *        decide.
	 * @param title
	 *        The proposed title, may be <code>null</code>.
	 * @param job
	 *        The identifier of the job the scan answers, <code>null</code> for a scan the device
	 *        started.
	 */
	public Submission(String id, String owner, String deviceId, String deviceName, String target, String title,
			String job) {
		_id = id;
		_owner = owner;
		_deviceId = deviceId;
		_deviceName = deviceName;
		_target = target;
		_title = title;
		_job = job;
	}

	/** The identifier the device names the submission by. */
	public String getId() {
		return _id;
	}

	/** The login name of the account handing the scan in. */
	public String getOwner() {
		return _owner;
	}

	/** The identifier of the device handing the scan in. */
	public String getDeviceId() {
		return _deviceId;
	}

	/** The name of the device handing the scan in. */
	public String getDeviceName() {
		return _deviceName;
	}

	/** The identifier of the place the scan goes to, <code>null</code> to let the application decide. */
	public String getTarget() {
		return _target;
	}

	/** The proposed title, may be <code>null</code>. */
	public String getTitle() {
		return _title;
	}

	/** The identifier of the job the scan answers, <code>null</code> for a scan the device started. */
	public String getJob() {
		return _job;
	}

	/** How far the submission is. */
	public synchronized State getState() {
		return _state;
	}

	/** The number of pages received; after the end of the submission, the number it had then. */
	public synchronized int getPageCount() {
		return _state == State.OPEN ? _pages.size() : _closedPages;
	}

	/** The number of bytes of the pages received. */
	public synchronized long getSize() {
		return _size;
	}

	/** What the application made of the scan; empty before the completion. */
	public synchronized List<Result> getResults() {
		return _results;
	}

	/** Why the application could not store the scan, <code>null</code> unless {@link State#FAILED}. */
	public synchronized String getMessage() {
		return _message;
	}

	/** When the device last sent something for the submission. */
	public synchronized Instant getTouched() {
		return _touched;
	}

	/** Notes that the device sent something for the submission. */
	public synchronized void touch() {
		_touched = Instant.now();
	}

	/**
	 * Stores a page, replacing the page of the same index.
	 *
	 * @param index
	 *        The position of the page in the document, from 0.
	 * @param data
	 *        The page.
	 * @param sheet
	 *        The number of the sheet of paper the page is on, <code>null</code> for a page that is
	 *        a sheet of its own.
	 * @return Whether the submission was open and took the page.
	 */
	public synchronized boolean putPage(int index, BinaryData data, Integer sheet) {
		if (_state != State.OPEN) {
			return false;
		}
		Page before = _pages.put(Integer.valueOf(index), new Page(data, sheet));
		if (before != null) {
			_size -= before.data().getSize();
		}
		_size += data.getSize();
		_touched = Instant.now();
		return true;
	}

	/**
	 * The index of the first page that is missing among the pages 0 to n-1, -1 if none is missing.
	 */
	public synchronized int firstGap() {
		int expected = 0;
		for (Integer index : _pages.keySet()) {
			if (index.intValue() != expected) {
				return expected;
			}
			expected++;
		}
		return -1;
	}

	/**
	 * Whether a page has the given content type.
	 */
	public synchronized boolean hasPageOfType(String contentType) {
		for (Page page : _pages.values()) {
			if (contentType.equals(page.data().getContentType())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The pages in the order of the document, grouped by the sheet of paper they are on: one list
	 * for each sheet, in the order of the first page of the sheet.
	 */
	public synchronized List<List<BinaryData>> sheets() {
		Map<Object, List<BinaryData>> sheets = new LinkedHashMap<>();
		for (Map.Entry<Integer, Page> entry : _pages.entrySet()) {
			Page page = entry.getValue();
			// A page without a sheet number is a sheet of its own: its key equals no other one.
			Object key = page.sheet() == null ? new Object() : page.sheet();
			sheets.computeIfAbsent(key, any -> new ArrayList<>()).add(page.data());
		}
		return new ArrayList<>(sheets.values());
	}

	/**
	 * Ends the submission, unless it is ended already.
	 *
	 * @return Whether the submission was open.
	 */
	public synchronized boolean close(State state, List<Result> results, String message) {
		if (_state != State.OPEN) {
			return false;
		}
		_state = state;
		_results = results == null ? List.of() : List.copyOf(results);
		_message = message;
		_touched = Instant.now();
		// The application has the pages now, or nobody wants them any more.
		_closedPages = _pages.size();
		_pages.clear();
		return true;
	}

}
