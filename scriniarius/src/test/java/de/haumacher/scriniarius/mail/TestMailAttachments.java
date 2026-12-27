/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Objects;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.ModuleTestSetup;
import test.com.top_logic.basic.module.ServiceTestSetup;

import jakarta.mail.MessagingException;

import com.top_logic.basic.mime.MimeTypesModule;

import de.haumacher.scriniarius.mail.MailAttachments.Attachment;

/**
 * Test for {@link MailAttachments} and {@link FileTypes}.
 */
@SuppressWarnings("javadoc")
public class TestMailAttachments extends BasicTestCase {

	private static final String PNG = Base64.getEncoder()
		.encodeToString("\u0089PNG\r\n\u001A\nnot really".getBytes(StandardCharsets.ISO_8859_1));

	private static final String PDF = Base64.getEncoder().encodeToString("%PDF-1.7 not really".getBytes(StandardCharsets.US_ASCII));

	/** Only an image the text refers to belongs to the text, whatever the mail says of the parts. */
	public void testWhatBelongsToTheText() throws Exception {
		String html = "<p>Hello <img src=3D\"cid:logo@example.com\"> <img src=3D'cid:a%2Bb@example.com'>"
			+ " <a href=3D\"cid:bill@example.com\">bill</a></p>";
		String mail = multipart("related",
			"Content-Type: text/html; charset=utf-8\nContent-Transfer-Encoding: quoted-printable\n\n" + html,
			file("image/png", "inline; filename=logo.png", "Content-ID: <logo@example.com>\n", PNG),
			file("image/png", "attachment; filename=badge.png", "Content-ID: <a+b@example.com>\n", PNG),
			file("image/png", "inline; filename=photo.png", "Content-ID: <photo@example.com>\n", PNG),
			file("application/pdf", "inline; filename=bill.pdf", "Content-ID: <bill@example.com>\n", PDF),
			file("image/png", "inline; filename=claims-to-be-an-image.png", "Content-ID: <logo@example.com>\n", PDF));
		assertEquals(List.of("photo.png", "bill.pdf", "claims-to-be-an-image.png"), names(mail));
	}

	/** Without a text that refers to it, an image is an attachment. */
	public void testMailWithoutText() throws Exception {
		assertEquals(List.of("scan.png"), names(file("image/png", "inline; filename=scan.png", "", PNG)));
		assertEquals(List.of(), names("Content-Type: text/plain\n\nHello"));
		assertEquals(List.of(), names("\nHello"));
	}

	/** An image is looked for in the text of its own mail only. */
	public void testAttachedMail() throws Exception {
		String inner = multipart("mixed", "Content-Type: text/html\n\n<img src=\"cid:x\">",
			file("application/pdf", "attachment; filename=inner.pdf", "", PDF),
			file("image/png", "attachment; filename=inner.png", "Content-ID: <x>\n", PNG),
			file("image/png", "attachment; filename=inner-y.png", "Content-ID: <y>\n", PNG));
		String mail = multipart("mixed", "Content-Type: text/html\n\n<img src=\"cid:y\">",
			"Content-Type: message/rfc822\n\n" + inner.replace("BOUNDARY", "INNER"),
			file("image/png", "attachment; filename=outer-x.png", "Content-ID: <x>\n", PNG));
		assertEquals(List.of("inner.pdf", "inner-y.png", "outer-x.png"), names(mail));
	}

	/** Names in all the ways mail programs write them. */
	public void testNames() throws Exception {
		assertEquals("Rechnung für Müller.pdf", name("attachment; filename*=UTF-8''Rechnung%20f%C3%BCr%20M%C3%BCller.pdf"));
		assertEquals("Rechnung für Müller.pdf",
			name("attachment; filename*0*=ISO-8859-1''Rechnung%20f%FCr; filename*1*=%20M%FCller.pdf"));
		assertEquals("Rechnung für Müller.pdf",
			name("attachment; filename=\"=?UTF-8?B?" + base64("Rechnung für Müller.pdf") + "?=\""));
		assertEquals("Rechnung für Müller.pdf", name("attachment; filename=\"=?ISO-8859-1?Q?Rechnung_f=FCr_M=FCller.pdf?=\""));
		assertEquals("Rechnung für Müller.pdf", name("attachment; filename=\"Rechnung für Müller.pdf\""));
		assertEquals("Only at the type.", "bill.pdf",
			names("Content-Type: application/pdf; name=bill.pdf\nContent-Transfer-Encoding: base64\n\n" + PDF).get(0));
		assertNull(name("attachment"));
		assertNull(name("attachment; filename=\"\""));
	}

	/** A name is neither a path nor does it hide anything. */
	public void testHostileNames() {
		assertEquals("passwd", MailAttachments.clean("../../etc/passwd"));
		assertEquals("evil.pdf", MailAttachments.clean("C:\\Windows\\evil.pdf"));
		assertEquals("a b.pdf", MailAttachments.clean("a\r\n\0b.pdf"));
		assertEquals("bill fdp.exe", MailAttachments.clean("bill\u202Efdp.exe"));
		assertEquals("a_b_c.pdf", MailAttachments.clean("a:b*c.pdf"));
		assertEquals("htaccess", MailAttachments.clean(" ..htaccess"));
		assertNull(MailAttachments.clean(".."));
		assertNull(MailAttachments.clean("a/"));
		String clean = MailAttachments.clean("x".repeat(100_000) + ".pdf");
		assertEquals(MailAttachments.MAX_NAME_LENGTH, clean.length());
		assertTrue(clean.endsWith("x.pdf"));
	}

	/** What no person sends ends the search early. */
	public void testLimits() throws Exception {
		String deep = file("application/pdf", "attachment; filename=deep.pdf", "", PDF);
		for (int n = 0; n < 200; n++) {
			deep = "Content-Type: message/rfc822\n\n" + deep;
		}
		assertTooMuch(deep);

		String nested = "Content-Type: text/plain\n\nHello";
		for (int n = 0; n < 50; n++) {
			nested = "Content-Type: multipart/mixed; boundary=B" + n + "\n\n--B" + n + "\n" + nested + "\n--B" + n + "--\n";
		}
		assertTooMuch(nested);

		String[] many = new String[MailAttachments.MAX_ATTACHMENTS + 1];
		Arrays.fill(many, file("application/pdf", "attachment; filename=many.pdf", "", PDF));
		assertTooMuch(multipart("mixed", many));
		assertEquals(MailAttachments.MAX_ATTACHMENTS,
			names(multipart("mixed", Arrays.copyOf(many, MailAttachments.MAX_ATTACHMENTS))).size());

		String[] parts = new String[MailAttachments.MAX_PARTS + 1];
		Arrays.fill(parts, "Content-Type: text/plain\n\nx");
		assertTooMuch(multipart("mixed", parts));

		assertTooMuch("X-Long: " + "x".repeat(MailAttachments.MAX_HEADER) + "\n\nHello");
	}

	/** Damaged mails give what can be found or a failure that is caught, but do not hang. */
	public void testDamaged() throws Exception {
		String mail = multipart("mixed", "Content-Type: text/plain\n\nHello",
			file("application/pdf", "attachment; filename=bill.pdf", "", PDF));
		assertEquals("Cut off", List.of("bill.pdf"), names(mail.substring(0, mail.length() - 20)));
		assertEquals("One of the parts", List.of("bill.pdf"), names(multipart("mixed", "Content-Type: multipart/mixed\n\nHello",
			file("application/pdf", "attachment; filename=bill.pdf", "", PDF))));
		byte[] bytes = mail.getBytes(StandardCharsets.ISO_8859_1);
		for (int n = 0; n < bytes.length; n++) {
			byte[] damaged = bytes.clone();
			damaged[n] = (byte) (damaged[n] ^ 0x15);
			try {
				for (Attachment attachment : MailAttachments.find(new ByteArrayInputStream(damaged))) {
					attachment.read();
				}
			} catch (MessagingException | java.io.IOException ex) {
				// The caller knows what to do.
			}
		}
	}

	/** The content decides on the type. */
	public void testTypes() {
		assertEquals("application/pdf", type("bill.bin", "%PDF-1.4"));
		assertEquals("application/pdf", type("bill", "\n\n%PDF-1.4"));
		assertEquals("image/jpeg", type("bill.pdf", "\u00FF\u00D8\u00FF\u00E0"));
		assertEquals("application/octet-stream", type("bill.pdf", "MZ program"));
		assertEquals("What is no picture of the archive keeps the type of its name.", "image/svg+xml", type("drawing.svg", "<svg onload='x'/>"));
		assertEquals(FileKind.Other, FileTypes.kind("drawing.svg", "image/svg+xml", "<svg onload='x'/>".getBytes(StandardCharsets.UTF_8)));
		assertFalse(type("bill.zip", "PK\3\4").startsWith("image/"));

		assertEquals("bill.pdf", FileTypes.withExtension("bill", "application/pdf"));
		assertEquals("bill.pdf", FileTypes.withExtension("bill.pdf", "application/pdf"));
		assertEquals("scan.jpg", FileTypes.withExtension("scan.pdf", "image/jpeg"));
		assertEquals("Version 1.2 of 3.pdf", FileTypes.withExtension("Version 1.2 of 3", "application/pdf"));
	}

	private static String type(String name, String content) {
		return FileTypes.contentType(name, content.getBytes(StandardCharsets.ISO_8859_1));
	}

	private static void assertTooMuch(String mail) throws Exception {
		try {
			names(mail);
			fail("Too much");
		} catch (MailAttachments.TooMuch ex) {
			// Expected.
		}
	}

	private static String name(String disposition) throws Exception {
		List<String> names = names(file("application/pdf", disposition, "", PDF));
		assertEquals(1, names.size());
		return "null".equals(names.get(0)) ? null : names.get(0);
	}

	private static List<String> names(String mail) throws Exception {
		return MailAttachments.find(new ByteArrayInputStream(mail.replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8)))
			.stream().map(attachment -> Objects.toString(attachment.name())).toList();
	}

	private static String base64(String text) {
		return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
	}

	private static String file(String type, String disposition, String headers, String base64) {
		return "Content-Type: " + type + "\nContent-Disposition: " + disposition + "\nContent-Transfer-Encoding: base64\n"
			+ headers + "\n" + base64;
	}

	private static String multipart(String subtype, String... parts) {
		return "Subject: Test\nMIME-Version: 1.0\nContent-Type: multipart/" + subtype + "; boundary=\"BOUNDARY\"\n\n--BOUNDARY\n"
			+ String.join("\n--BOUNDARY\n", parts) + "\n--BOUNDARY--\n";
	}

	public static Test suite() {
		return ModuleTestSetup.setupModule(ServiceTestSetup.createSetup(TestMailAttachments.class, MimeTypesModule.Module.INSTANCE));
	}

}
