/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.util.List;
import java.util.Map;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.ai.core.security.ReadFilter;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;

/**
 * Test for the access to the passkeys, with which users sign in: a passkey is seen by the user it
 * belongs to and by administrators only, although every user sees the accounts.
 */
@SuppressWarnings("javadoc")
public class TestPasskeys extends BasicTestCase {

	private static final String PHONE = "Phone of Anna";

	private static final String KEY = "Security key of Ben";

	/** The year in which the passkeys of this test were created and last used. */
	private static final String DATE = "1999";

	private static final String LABELS = "map(p -> $p.get(`tl.security.passkey:Passkey#label`))";

	private static final String ALL = "all(`tl.security.passkey:Passkey`)." + LABELS;

	private static final String DATES = "all(`tl.security.passkey:Passkey`).flatMap(p -> [$p.get(`tl.security.passkey:Passkey#createdAt`), $p.get(`tl.security.passkey:Passkey#lastUsed`)])";

	/** The ways of the assistant and of a client of the MCP endpoint to all passkeys. */
	private static final List<String> QUERIES = List.of(
		ALL,
		"all(`tl.security.passkey:Passkey`)",
		DATES,
		"all(`tl.accounts:Person`).flatMap(a -> $a.get(`tl.accounts:Person#passkeys`))",
		"all(`tl.accounts:Person`).flatMap(a -> $a.get(`tl.accounts:Person#passkeys`))." + LABELS);

	private Person _anna;

	private Person _ben;

	private TLObject _phone;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_anna = FilingFixture.account("passkey-test-anna");
		_ben = FilingFixture.account("passkey-test-ben");
		HistoryUtils.updateSessionRevision();
		FilingFixture.change(FilingFixture.root(), "all(`tl.security.passkey:Passkey`).delete()");
		_phone = passkey(_anna, PHONE);
	}

	/** Only the owner and administrators read a passkey, on whatever way. */
	public void testReadByOwnerOnly() {
		assertEquals(List.of(PHONE), eval(_anna, ALL));
		assertEquals(List.of(PHONE), eval(_anna, "account -> $account.get(`tl.accounts:Person#passkeys`)." + LABELS, _anna));
		assertEquals(List.of(PHONE), eval(FilingFixture.root(), ALL));

		assertEquals("The account itself is seen by every user.", _anna.getName(),
			eval(_ben, "account -> $account.get(`tl.accounts:Person#name`)", _anna));
		assertEquals(List.of(), eval(_ben, ALL));
		assertEquals(List.of(), eval(_ben, "account -> $account.get(`tl.accounts:Person#passkeys`)." + LABELS, _anna));
		assertEquals(Integer.valueOf(0), size(_ben, "account -> $account.get(`tl.accounts:Person#passkeys`).size()"));
		assertNotRead(_ben, "label");
		assertNotRead(_ben, "createdAt");
		assertNotRead(_ben, "lastUsed");
	}

	/** Who has a passkey sees this one and no other. */
	public void testOwnPasskeyOnly() {
		passkey(_ben, KEY);
		assertEquals(List.of(PHONE), eval(_anna, ALL));
		assertEquals(List.of(KEY), eval(_ben, ALL));
		assertEquals(List.of(), eval(_ben, "account -> $account.get(`tl.accounts:Person#passkeys`)." + LABELS, _anna));
		assertEquals(set(PHONE, KEY), toSet((List<?>) eval(FilingFixture.root(), ALL)));
	}

	/** The tools of the assistant show a passkey to nobody else either. */
	public void testTools() {
		String id = ReadFilter.idOf(_phone);
		for (Person account : List.of(_anna, FilingFixture.root())) {
			assertContains(PHONE, list(account));
			assertContains(PHONE, instance(account, id));
			assertContains(PHONE, query(account, ALL));
			assertContains(DATE, query(account, DATES));
		}
		assertContains("\"totalCount\":0", list(_ben));
		String foreign = instance(_ben, id);
		assertFalse(foreign, foreign.contains(PHONE) || foreign.contains("createdAt"));
		String accountOfAnna = instance(_ben, ReadFilter.idOf(_anna));
		assertContains(_anna.getName(), accountOfAnna);
		assertFalse(accountOfAnna, accountOfAnna.contains(PHONE) || accountOfAnna.contains(id));
		for (String query : QUERIES) {
			String answer = query(_ben, query);
			assertFalse(answer, answer.startsWith("Error"));
			assertFalse(answer, answer.contains(PHONE) || answer.contains(id) || answer.contains(DATE));
		}
	}

	/** The owner and administrators rename and delete a passkey, others do not. */
	public void testChangedByOwnerOnly() {
		assertRefused(() -> rename(_ben, "Mine now"));
		assertRefused(() -> FilingFixture.change(_ben, "passkey -> $passkey.delete()", _phone));
		assertEquals(List.of(PHONE), eval(_anna, ALL));

		rename(_anna, "Old phone");
		assertEquals(List.of("Old phone"), eval(_anna, ALL));
		rename(FilingFixture.root(), "Lost phone");
		assertEquals(List.of("Lost phone"), eval(_anna, ALL));

		FilingFixture.change(_anna, "passkey -> $passkey.delete()", _phone);
		assertEquals(List.of(), eval(FilingFixture.root(), ALL));
		TLObject other = passkey(_anna, PHONE);
		FilingFixture.change(FilingFixture.root(), "passkey -> $passkey.delete()", other);
		assertEquals(List.of(), eval(FilingFixture.root(), ALL));
	}

	/** Nobody gets into another account by giving it a passkey of his own. */
	public void testNoPasskeyForAnotherAccount() {
		TLObject key = passkey(_ben, KEY);
		String passkeysOfAnna = "all(`tl.accounts:Person`).filter(a -> $a.get(`tl.accounts:Person#name`) == '" + _anna.getName()
			+ "').flatMap(a -> $a.get(`tl.accounts:Person#passkeys`))." + LABELS;

		assertRefused(() -> FilingFixture.change(_ben,
			"account -> key -> $account.add(`tl.accounts:Person#passkeys`, $key)", _anna, key));
		assertRefused(() -> FilingFixture.change(_ben,
			"account -> key -> $account.set(`tl.accounts:Person#passkeys`, [$key])", _anna, key));
		assertRefused(() -> FilingFixture.change(_ben, """
			account -> $account.add(`tl.accounts:Person#passkeys`, new(`tl.security.passkey:Passkey`)
			    ..set(`tl.security.passkey:Passkey#label`, "Planted")
			    ..set(`tl.security.passkey:Passkey#credentialId`, "planted")
			    ..set(`tl.security.passkey:Passkey#publicKey`, "planted")
			    ..set(`tl.security.passkey:Passkey#signatureCount`, 0)
			    ..set(`tl.security.passkey:Passkey#backupEligible`, false)
			    ..set(`tl.security.passkey:Passkey#backedUp`, false)
			    ..set(`tl.security.passkey:Passkey#createdAt`, dateTime(1999, 0, 2, 3, 4, 5)))""", _anna));
		assertRefused(() -> FilingFixture.change(_ben,
			"passkey -> $passkey.set(`tl.security.passkey:Passkey#publicKey`, 'key of Ben')", _phone));

		assertEquals(List.of(PHONE), eval(FilingFixture.root(), passkeysOfAnna));
		assertEquals("key of " + PHONE, eval(FilingFixture.root(),
			"passkey -> $passkey.get(`tl.security.passkey:Passkey#publicKey`)", _phone));
	}

	private void rename(Person account, String name) {
		FilingFixture.change(account, "passkey -> name -> $passkey.set(`tl.security.passkey:Passkey#label`, $name)", _phone, name);
		HistoryUtils.updateSessionRevision();
	}

	/** The object is known to the account, for example from a former session. */
	private void assertNotRead(Person account, String attribute) {
		Object value;
		try {
			value = eval(account, "passkey -> $passkey.get(`tl.security.passkey:Passkey#" + attribute + "`)", _phone);
		} catch (RuntimeException ex) {
			// Refused.
			return;
		}
		assertNull(attribute, value);
	}

	private Object size(Person account, String script) {
		return Integer.valueOf(((Number) eval(account, script, _anna)).intValue());
	}

	/** Gives the account a passkey as the registration stores it, with an invented key. */
	private static TLObject passkey(Person account, String name) {
		TLObject result = (TLObject) FilingFixture.change(FilingFixture.root(), """
			account -> name -> {
			  passkey = new(`tl.security.passkey:Passkey`)
			    ..set(`tl.security.passkey:Passkey#label`, $name)
			    ..set(`tl.security.passkey:Passkey#credentialId`, "id of " + $name)
			    ..set(`tl.security.passkey:Passkey#publicKey`, "key of " + $name)
			    ..set(`tl.security.passkey:Passkey#signatureCount`, 0)
			    ..set(`tl.security.passkey:Passkey#backupEligible`, false)
			    ..set(`tl.security.passkey:Passkey#backedUp`, false)
			    ..set(`tl.security.passkey:Passkey#createdAt`, dateTime(1999, 0, 2, 3, 4, 5))
			    ..set(`tl.security.passkey:Passkey#lastUsed`, dateTime(1999, 0, 3, 3, 4, 5));
			  $account.add(`tl.accounts:Person#passkeys`, $passkey);
			  $passkey;
			}""", account, name);
		HistoryUtils.updateSessionRevision();
		return result;
	}

	private static Object eval(Person account, String script, Object... arguments) {
		HistoryUtils.updateSessionRevision();
		return FilingFixture.eval(account, script, arguments);
	}

	private static String query(Person account, String expression) {
		return tool(account, "model-query.query", Map.of("expression", expression));
	}

	private static String list(Person account) {
		return tool(account, "model-instances.listInstances", Map.of("moduleName", "tl.security.passkey", "typeName", "Passkey",
			"attributes", List.of("label", "createdAt", "lastUsed")));
	}

	private static String instance(Person account, String id) {
		return tool(account, "model-instances.getInstance", Map.of("tids", List.of(id), "raw", Boolean.TRUE));
	}

	/** Calls a tool with the rights of a run of the assistant for the account. */
	private static String tool(Person account, String name, Map<String, Object> arguments) {
		return String.valueOf(eval(account, "tool -> arguments -> aiCallTool($tool, $arguments)", name, arguments));
	}

	private static void assertRefused(Runnable action) {
		try {
			action.run();
		} catch (RuntimeException ex) {
			// Expected.
			return;
		}
		fail("Not refused.");
	}

	public static Test suite() {
		return FilingFixture.suite(TestPasskeys.class);
	}
}
