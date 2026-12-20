package de.haumacher.scriniarius.scan.inbox;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import com.top_logic.base.discovery.DiscoveryContext;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.element.accesstoken.AccessTokens;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;
import com.top_logic.util.Resources;
import com.top_logic.util.TLContext;
import com.top_logic.util.error.TopLogicException;

/**
 * TL-Script functions of the scan inbox: scanning with a scanner of a connected device, and
 * connecting a device.
 *
 * <p>
 * They act for the account that runs the script.
 * </p>
 */
@ScriptPrefix("scanInbox")
public class ScanInboxFunctions extends TLScriptFunctions {

	/** Key of the address of the endpoint in the result of {@link #invitation(Boolean)}. */
	public static final String ENDPOINT_KEY = "endpoint";

	/** Key of the connect link in the result of {@link #invitation(Boolean)}. */
	public static final String LINK_KEY = "link";

	/** Key of the access token in the result of {@link #invitation(Boolean)}. */
	public static final String TOKEN_KEY = "token";

	/** Key of the QR code in the result of {@link #invitation(Boolean)}. */
	public static final String QR_KEY = "qr";

	private static final int QR_SIZE = 320;

	private static final int DEFAULT_RESOLUTION = 300;

	private static final String DEFAULT_MODE = "color";

	/**
	 * Scans with a scanner of a device of the current user, and waits for the pages.
	 *
	 * <p>
	 * The scan app on the device must be open: it fetches the request, scans and sends the pages.
	 * The function fails with a message for the user if the device does not answer within half a
	 * minute, cannot scan, or does not deliver the pages in time.
	 * </p>
	 *
	 * <p>
	 * Example: <code>scanInboxScan($scanner, true, true, 300, "gray")</code>
	 * </p>
	 *
	 * @param scanner
	 *        The <code>tl.scan.inbox:DeviceScanner</code> to scan with.
	 * @param feeder
	 *        Whether all sheets lying in the document feeder are scanned. Without a value, the page
	 *        on the glass plate is scanned.
	 * @param duplex
	 *        Whether both sides of a sheet are scanned.
	 * @param resolution
	 *        The resolution in dots per inch. Without a value, 300.
	 * @param mode
	 *        <code>color</code>, <code>gray</code> or <code>lineart</code>. Without a value,
	 *        <code>color</code>.
	 * @return A list with one entry for each sheet: the list of its pages as pictures, two pages
	 *         for a sheet scanned on both sides.
	 */
	@Label("Scan with a scanner of a device")
	public static List<List<BinaryData>> scan(@Mandatory TLObject scanner, Boolean feeder, Boolean duplex,
			Double resolution, String mode) {
		return service().scan(account(), scanner, Boolean.TRUE.equals(feeder), Boolean.TRUE.equals(duplex),
			resolution == null ? DEFAULT_RESOLUTION : resolution.intValue(),
			mode == null || mode.isBlank() ? DEFAULT_MODE : mode.strip().toLowerCase());
	}

	/**
	 * Whether the scan app is open on a device right now, so that a scan asked for is answered.
	 *
	 * <p>
	 * Example: <code>$scanner.get(`tl.scan.inbox:DeviceScanner#device`).scanInboxPresent()</code>
	 * </p>
	 *
	 * @param device
	 *        The <code>tl.scan.inbox:Device</code>.
	 * @return Whether the device asked for scan requests within the last minute.
	 */
	@Label("Whether a scan device is there")
	@SideEffectFree
	public static boolean present(TLObject device) {
		ScanInboxService service = ScanInboxService.getInstance();
		return device != null && service != null && service.isPresent(device);
	}

	/**
	 * The address a scan app connects to: the endpoint of the scan inbox of this application.
	 *
	 * <p>
	 * Example: <code>scanInboxEndpoint()</code>
	 * </p>
	 *
	 * @return The address, e.g. <code>https://host/app/scan</code>.
	 */
	@Label("Address of the scan inbox")
	@SideEffectFree
	public static String endpoint() {
		return DiscoveryContext.current().url(ScanInboxService.ENDPOINT);
	}

	/**
	 * What a person needs to connect the app <code>ScanMe</code> with their account: the address of the scan
	 * inbox, and a link that connects the app when it is opened on the device, also as QR code.
	 *
	 * <p>
	 * With a token, the function creates a personal access token of the current user that allows
	 * to hand in scans and puts it into the link: the app is connected at once. The token is
	 * shown this one time only; the user revokes it among the connected applications of the
	 * settings. Without a token, the app asks the user to sign in.
	 * </p>
	 *
	 * <p>
	 * Example: <code>scanInboxInvitation(true)["link"]</code>
	 * </p>
	 *
	 * @param withToken
	 *        Whether an access token is created and put into the link.
	 * @return A dictionary with <code>endpoint</code> (the address of the scan inbox),
	 *         <code>link</code> (the connect link), <code>qr</code> (the link as QR code, a PNG
	 *         picture) and <code>token</code> (the created token, or <code>null</code>).
	 */
	@Label("Invitation for a scan app")
	public static Map<String, Object> invitation(Boolean withToken) {
		String endpoint = endpoint();
		String token = null;
		if (Boolean.TRUE.equals(withToken)) {
			// Makes sure the inbox runs before a token for it exists.
			service();
			String date = DateFormat.getDateInstance(DateFormat.MEDIUM, TLContext.getLocale()).format(new Date());
			String name = Resources.getInstance().getString(I18NConstants.TOKEN_NAME__DATE.fill(date));
			token = AccessTokens.create(account(), name, null, List.of(ScanInboxService.SUBMIT_PERMISSION), null)
				.plain();
		}
		StringBuilder link = new StringBuilder(ScanInboxService.CONNECT_LINK_PREFIX);
		link.append("?url=").append(URLEncoder.encode(endpoint, StandardCharsets.UTF_8));
		if (token != null) {
			link.append("&token=").append(URLEncoder.encode(token, StandardCharsets.UTF_8));
		}

		Map<String, Object> result = new LinkedHashMap<>();
		result.put(ENDPOINT_KEY, endpoint);
		result.put(LINK_KEY, link.toString());
		result.put(TOKEN_KEY, token);
		result.put(QR_KEY, qrCode(link.toString()));
		return result;
	}

	private static BinaryData qrCode(String text) {
		try {
			BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, QR_SIZE, QR_SIZE,
				Map.of(EncodeHintType.MARGIN, Integer.valueOf(2)));
			ByteArrayOutputStream buffer = new ByteArrayOutputStream();
			MatrixToImageWriter.writeToStream(matrix, "PNG", buffer);
			return BinaryDataFactory.createBinaryData(buffer.toByteArray(), "image/png", "connect.png");
		} catch (WriterException | IOException ex) {
			throw new TopLogicException(I18NConstants.ERROR_QR_CODE, ex);
		}
	}

	private static ScanInboxService service() {
		ScanInboxService service = ScanInboxService.getInstance();
		if (service == null) {
			throw new TopLogicException(I18NConstants.ERROR_INBOX_OFF);
		}
		return service;
	}

	private static Person account() {
		Person account = TLContext.currentUser();
		if (account == null) {
			throw new TopLogicException(I18NConstants.ERROR_NO_ACCOUNT);
		}
		return account;
	}

}
