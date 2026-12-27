/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.activation.DataSource;
import jakarta.mail.BodyPart;
import jakarta.mail.MessagingException;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.ContentType;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import jakarta.mail.internet.MimePart;
import jakarta.mail.internet.MimeUtility;
import jakarta.mail.internet.SharedInputStream;
import jakarta.mail.util.SharedByteArrayInputStream;

import com.top_logic.basic.Logger;

/**
 * Finds the attachments of a mail, those of attached mails included.
 *
 * <p>
 * What belongs to the text of the mail is none: the text itself, and an image an HTML text refers to,
 * such as the logo in a signature. That a mail says "inline" of a part tells nothing, since some mail
 * programs do so with every PDF.
 * </p>
 *
 * <p>
 * A mail comes from anybody, so there are limits, see {@link TooMuch}. Nothing is decoded before all
 * attachments are found.
 * </p>
 */
final class MailAttachments {

	/** Levels of parts within parts and mails within mails. */
	static final int MAX_DEPTH = 12;

	/** Parts of a mail of whatever kind. */
	static final int MAX_PARTS = 1000;

	/** Attachments of a mail. */
	static final int MAX_ATTACHMENTS = 100;

	/** Bytes of the header of a mail or a part. */
	static final int MAX_HEADER = 512 * 1024;

	/** Bytes of an HTML text that are searched for images. */
	private static final int MAX_HTML = 8 * 1024 * 1024;

	/** The most characters of a name. */
	static final int MAX_NAME_LENGTH = 150;

	/** An image in an HTML text: the identifier after "cid:" up to what ends the address. */
	private static final Pattern REFERENCE = Pattern.compile("(?i)\\bcid:([^\"'\\s<>)]+)");

	private static final Pattern CHARACTER_REFERENCE = Pattern.compile("&(?:#(\\d{1,6})|#[xX]([0-9a-fA-F]{1,5})|amp);");

	/**
	 * An attachment.
	 *
	 * @param name
	 *        The name of the file, <code>null</code> if the mail has none.
	 * @param part
	 *        The part of the mail with the content.
	 */
	record Attachment(String name, Part part) {

		/** The content of the file. */
		byte[] read() throws IOException, MessagingException {
			try (InputStream in = part.getInputStream()) {
				return in.readAllBytes();
			}
		}
	}

	/**
	 * The mail is larger or more deeply nested than any mail a person sends.
	 */
	static final class TooMuch extends MessagingException {

		TooMuch(String what) {
			super(what);
		}
	}

	/** The image a mail or an attached mail has in its text, and its other parts. */
	private static final class Level {

		private final Set<String> _references = new HashSet<>();

		private final List<Part> _candidates = new ArrayList<>();
	}

	private final Session _session;

	private final List<Attachment> _result = new ArrayList<>();

	private int _parts;

	private MailAttachments(Session session) {
		_session = session;
	}

	/**
	 * The attachments of the given mail, in its order. Their content can be read as long as the given
	 * stream is open.
	 *
	 * @param mail
	 *        The mail as it was sent.
	 * @throws MessagingException
	 *         If the mail is damaged or {@link TooMuch}.
	 */
	static List<Attachment> find(InputStream mail) throws MessagingException, IOException {
		Session session = Session.getInstance(new java.util.Properties());
		MailAttachments search = new MailAttachments(session);
		search.addMessage(mail, 0);
		return search._result;
	}

	private void addMessage(InputStream in, int depth) throws MessagingException, IOException {
		InputStream mail = in instanceof SharedInputStream ? in : new SharedByteArrayInputStream(in.readAllBytes());
		checkHeader(mail);
		MimeMessage message = new MimeMessage(_session, mail);
		Level level = new Level();
		add(message, level, depth);
		for (Part part : level._candidates) {
			if (!isReferenced(part, level._references)) {
				if (_result.size() == MAX_ATTACHMENTS) {
					throw new TooMuch("Too many attachments");
				}
				_result.add(new Attachment(name(part), part));
			}
		}
	}

	private void add(Part part, Level level, int depth) throws MessagingException, IOException {
		if (depth > MAX_DEPTH) {
			throw new TooMuch("Too deeply nested");
		}
		String type = type(part);
		if (type.startsWith("multipart/")) {
			Multipart parts = new Multipart(part.getDataHandler().getDataSource());
			int count = parts.getCount();
			for (int n = 0; n < count; n++) {
				BodyPart child = parts.getBodyPart(n);
				try {
					add(child, level, depth + 1);
				} catch (TooMuch ex) {
					throw ex;
				} catch (MessagingException | IOException ex) {
					// The other parts are of use all the same.
					Logger.info("A part of a mail is damaged: " + ImapConnection.location(ex), MailAttachments.class);
				}
			}
		} else if (type.equals("message/rfc822") || type.equals("message/global")) {
			addMessage(part.getInputStream(), depth + 1);
		} else if (isText(part, type)) {
			if (type.equals("text/html")) {
				addReferences(part, level._references);
			}
		} else {
			level._candidates.add(part);
		}
	}

	/** Counts the parts of a mail and looks at their headers before these are read. */
	private final class Multipart extends MimeMultipart {

		Multipart(DataSource source) throws MessagingException {
			super(source);
		}

		@Override
		protected MimeBodyPart createMimeBodyPart(InputStream in) throws MessagingException {
			if (++_parts > MAX_PARTS) {
				throw new TooMuch("Too many parts");
			}
			try {
				checkHeader(in);
			} catch (IOException ex) {
				throw new MessagingException("Damaged part", ex);
			}
			return super.createMimeBodyPart(in);
		}
	}

	/** Reads up to the first empty line, without moving the given stream. */
	private static void checkHeader(InputStream in) throws IOException, MessagingException {
		if (!(in instanceof SharedInputStream shared)) {
			throw new IOException("Not shared");
		}
		try (InputStream header = new BufferedInputStream(shared.newStream(shared.getPosition(), -1))) {
			int lineLength = 0;
			for (int n = 0; n < MAX_HEADER; n++) {
				int c = header.read();
				if (c < 0) {
					return;
				}
				if (c == '\n') {
					if (lineLength == 0) {
						return;
					}
					lineLength = 0;
				} else if (c != '\r') {
					lineLength++;
				}
			}
			throw new TooMuch("Header too large");
		}
	}

	/** The type a part states, in lower case. */
	private static String type(Part part) throws MessagingException {
		try {
			return new ContentType(part.getContentType()).getBaseType().toLowerCase(java.util.Locale.ROOT);
		} catch (jakarta.mail.internet.ParseException ex) {
			// Something, as the content tells.
			return FileTypes.UNKNOWN;
		}
	}

	/** Whether the part is what the reader of the mail sees as its text. */
	private static boolean isText(Part part, String type) throws MessagingException {
		if (!type.equals("text/plain") && !type.equals("text/html")) {
			return false;
		}
		String[] disposition = part.getHeader("Content-Disposition");
		boolean attached = disposition != null && disposition[0].strip().toLowerCase(java.util.Locale.ROOT).startsWith("attachment");
		return !attached && name(part) == null;
	}

	/** Adds the identifiers of the images the HTML text shows. */
	private static void addReferences(Part part, Set<String> result) throws MessagingException {
		byte[] content;
		try (InputStream in = part.getInputStream()) {
			content = in.readNBytes(MAX_HTML);
		} catch (IOException ex) {
			// Then no image is known to belong to the text.
			return;
		}
		Matcher matcher = REFERENCE.matcher(new String(content, charset(part)));
		while (matcher.find()) {
			String reference = decodeCharacters(matcher.group(1));
			result.add(reference);
			try {
				result.add(URLDecoder.decode(reference.replace("+", "%2B"), StandardCharsets.UTF_8));
			} catch (IllegalArgumentException ex) {
				// Not encoded.
			}
		}
	}

	private static Charset charset(Part part) {
		try {
			String name = new ContentType(part.getContentType()).getParameter("charset");
			if (name != null) {
				return Charset.forName(MimeUtility.javaCharset(name));
			}
		} catch (MessagingException | IllegalArgumentException ex) {
			// As if there were none.
		}
		return StandardCharsets.ISO_8859_1;
	}

	private static String decodeCharacters(String html) {
		return CHARACTER_REFERENCE.matcher(html).replaceAll(match -> {
			int c = match.group(1) != null ? Integer.parseInt(match.group(1))
				: match.group(2) != null ? Integer.parseInt(match.group(2), 16) : '&';
			return Matcher.quoteReplacement(Character.isValidCodePoint(c) ? Character.toString(c) : "");
		});
	}

	/** Whether the part is an image the text of its mail shows. */
	private static boolean isReferenced(Part part, Set<String> references) throws MessagingException {
		if (references.isEmpty() || !(part instanceof MimePart mimePart)) {
			return false;
		}
		String id = mimePart.getContentID();
		if (id == null || !references.contains(id.strip().replaceAll("^<|>$", ""))) {
			return false;
		}
		// Only an image is part of a text. A PDF is always taken, whatever refers to it.
		try (InputStream in = part.getInputStream()) {
			return FileTypes.contentType("", in.readNBytes(1024)).startsWith("image/");
		} catch (IOException ex) {
			return false;
		}
	}

	/** The name of the file, <code>null</code> if there is none. */
	private static String name(Part part) {
		String name;
		try {
			name = part.getFileName();
		} catch (MessagingException ex) {
			return null;
		}
		if (name == null) {
			return null;
		}
		return clean(decode(name));
	}

	/** The name with encoded words, or unencoded characters, resolved. */
	private static String decode(String name) {
		if (name.chars().anyMatch(c -> c >= 0x80) && name.chars().allMatch(c -> c <= 0xFF)) {
			try {
				// Not allowed, but common.
				return StandardCharsets.UTF_8.newDecoder()
					.decode(ByteBuffer.wrap(name.getBytes(StandardCharsets.ISO_8859_1))).toString();
			} catch (CharacterCodingException ex) {
				return name;
			}
		}
		try {
			return MimeUtility.decodeText(name);
		} catch (java.io.UnsupportedEncodingException | RuntimeException ex) {
			return name;
		}
	}

	/**
	 * The given name without a path and without characters that are not to be seen, <code>null</code>
	 * if nothing is left.
	 */
	static String clean(String name) {
		String result = name.replaceAll("[\\p{Cc}\\p{Cf}\\p{Cs}\\p{Zl}\\p{Zp}]+", " ");
		result = result.substring(Math.max(result.lastIndexOf('/'), result.lastIndexOf('\\')) + 1);
		result = result.replaceAll("[:*?\"<>|]", "_").replaceAll("^[.\\s]+", "").strip();
		if (result.length() > MAX_NAME_LENGTH) {
			int dot = result.lastIndexOf('.');
			String extension = dot > 0 && result.length() - dot <= 17 ? result.substring(dot) : "";
			int end = MAX_NAME_LENGTH - extension.length();
			if (Character.isHighSurrogate(result.charAt(end - 1))) {
				end--;
			}
			result = result.substring(0, end) + extension;
		}
		return result.isEmpty() ? null : result;
	}

}
