/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.List;
import java.util.Locale;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.base.mail.MailText;
import com.top_logic.basic.config.ApplicationConfig;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;

import de.haumacher.scriniarius.login.MailCodeConfig;
import de.haumacher.scriniarius.login.MailCodeLogin;

/**
 * Signing in with a code sent by e-mail: which account an entry stands for, and what the mail says.
 */
@SuppressWarnings("javadoc")
public class TestMailCodeLogin extends BasicTestCase {

	private Person _anna;

	private Person _ben;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = FilingFixture.account("mail-code-anna");
		_ben = FilingFixture.account("mail-code-ben");
		address(_anna, "anna@example.org");
		address(_ben, null);
	}

	public void testUserName() {
		assertEquals(_anna, MailCodeLogin.findAccount("mail-code-anna"));
		assertEquals(_anna, MailCodeLogin.findAccount(" mail-code-anna "));
		assertNull(MailCodeLogin.findAccount("mail-code-nobody"));
	}

	public void testAddress() {
		assertEquals(_anna, MailCodeLogin.findAccount("anna@example.org"));
		assertEquals(_anna, MailCodeLogin.findAccount(" Anna@Example.org"));
		assertNull(MailCodeLogin.findAccount("anna@example.com"));
		assertNull("Accounts without an address are not found by an empty one.", MailCodeLogin.findAccount(" "));
	}

	/** Nobody can tell which account is meant; the user names still work. */
	public void testSharedAddress() {
		address(_ben, "ANNA@example.org");
		assertNull(MailCodeLogin.findAccount("anna@example.org"));
		assertEquals(_anna, MailCodeLogin.findAccount("mail-code-anna"));
		assertEquals(_ben, MailCodeLogin.findAccount("mail-code-ben"));
	}

	public void testMail() {
		MailText text = ApplicationConfig.getInstance().getConfig(MailCodeConfig.class).getText();
		for (Locale language : List.of(Locale.ENGLISH, Locale.GERMAN)) {
			assertContains("Scriniarius", fill(language, text.getSubject()));
			String body = fill(language, text.getBody());
			assertContains("Scriniarius", body);
			assertContains("<b>012345</b>", body);
		}
	}

	private static String fill(Locale language, ResKey text) {
		return ResourcesModule.getInstance().getBundle(language).getString(ResKey.message(text, "Scriniarius", "012345"));
	}

	private static void address(Person account, String address) {
		FilingFixture.change(FilingFixture.root(),
			"account -> address -> $account.get(`tl.accounts:Person#contact`).set(`Contacts:PersonContact#email`, $address)",
			account, address);
		HistoryUtils.updateSessionRevision();
	}

	public static Test suite() {
		return FilingFixture.suite(TestMailCodeLogin.class);
	}
}
