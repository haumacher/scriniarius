/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.login;

import java.util.List;
import java.util.Locale;

import com.top_logic.base.accesscontrol.LoginFailuresModule;
import com.top_logic.base.mail.MailSenderService;
import com.top_logic.base.mail.MailText;
import com.top_logic.base.security.device.interfaces.AuthenticationDevice;
import com.top_logic.basic.config.ApplicationConfig;
import com.top_logic.basic.config.SimpleInstantiationContext;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.thread.ThreadContextManager;
import com.top_logic.event.infoservice.InfoService;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.react.ReactContext;
import com.top_logic.layout.view.login.LoginFlow;
import com.top_logic.layout.view.selfservice.CheckVerificationCodeAction;
import com.top_logic.layout.view.selfservice.MailCodeRequest;
import com.top_logic.security.selfservice.invitation.InvitationModule;
import com.top_logic.security.selfservice.invitation.VerificationCode;
import com.top_logic.util.error.TopLogicException;

/**
 * The request of a user to sign in with a code sent by e-mail instead of the password.
 *
 * <p>
 * It is open to the accounts that can reset their password by e-mail, and to no others: whoever reads
 * the mailbox gets no further than with "Forgot password?". The display is the same whether there is
 * such an account or not. For none, the dialog waits for a code that nothing matches.
 * </p>
 */
public class MailCodeLogin implements MailCodeRequest {

	/** Keeps the requests apart from those of a password reset. */
	private static final String THROTTLE_KEY_PREFIX = "login-code:";

	private final String _entry;

	private final Person _account;

	private MailCodeLogin(String entry, Person account) {
		_entry = entry;
		_account = account;
	}

	/**
	 * Mails a code, if there is an account for the entry, and asks for it in place of the top dialog.
	 *
	 * @param entry
	 *        The user name or the e-mail address.
	 * @throws TopLogicException
	 *         If no mail can be sent, or the last request for the entry was a moment ago.
	 */
	public static void requestCode(ReactContext context, String entry) {
		if (!MailSenderService.isConfigured()) {
			throw new TopLogicException(com.top_logic.security.selfservice.I18NConstants.ERROR_MAIL_NOT_CONFIGURED);
		}
		VerificationCode.throttleRequest(throttleKey(entry));

		Person account = findAccount(entry);
		VerificationCode code = new VerificationCode();
		if (account == null || !sendCode(account, code.getCode())) {
			account = null;
			code = VerificationCode.unmatchable();
		}
		CheckVerificationCodeAction.openCodeDialog(context, new MailCodeLogin(entry, account), code);
		InfoService.showInfo(I18NConstants.CODE_SENT);
	}

	/**
	 * The account that can sign in with a mailed code.
	 *
	 * @param entry
	 *        The user name or the e-mail address. A user name comes first.
	 * @return <code>null</code> if there is none, if several accounts share the address, or if the
	 *         password of the account is kept elsewhere.
	 */
	public static Person findAccount(String entry) {
		String name = entry.strip();
		Person account = Person.byName(name);
		if (account == null) {
			List<Person> accounts = Person.allByEMail(name);
			account = accounts.size() == 1 ? accounts.get(0) : null;
		}
		if (account == null) {
			return null;
		}
		AuthenticationDevice device = account.getAuthenticationDevice();
		return device != null && device.allowPwdChange() ? account : null;
	}

	/** Sends the code in the way of the engine's code mails, with a text of its own. */
	private static boolean sendCode(Person account, String code) {
		String address = account.getUser() == null ? null : account.getUser().getEMail();
		if (address == null || address.isEmpty()) {
			return false;
		}
		InvitationModule.Config.CodeMail mail = SimpleInstantiationContext.CREATE_ALWAYS_FAIL_IMMEDIATELY
			.getInstance(InvitationModule.getInstance().getConfig().getResetPasswordMail());
		MailText text = ApplicationConfig.getInstance().getConfig(MailCodeConfig.class).getText();
		Locale language = InvitationModule.accountLanguage(account);
		// Nobody is signed in yet, who could be allowed to send a mail.
		Object sent = ThreadContextManager.getSubSession().withLocale(language,
			() -> ThreadContext.<Object, RuntimeException, RuntimeException> withoutSecurityChecks(
				() -> mail.send(address, InvitationModule.applicationTitle(), code, text.getSubject(), text.getBody())));
		return !Boolean.FALSE.equals(sent);
	}

	/** Another spelling of the same entry is no way around the waiting time. */
	private static String throttleKey(String entry) {
		return THROTTLE_KEY_PREFIX + entry.strip().toLowerCase(Locale.ROOT);
	}

	@Override
	public void sendNewCode(ReactContext context) {
		requestCode(context, _entry);
	}

	/** Goes on like after the password: with the second factor, if the account has one. */
	@Override
	public void codeConfirmed(ReactContext context) {
		if (_account == null) {
			throw new TopLogicException(com.top_logic.security.selfservice.I18NConstants.ERROR_VERIFICATION_CODE_MISMATCH);
		}
		LoginFlow.checkMayLogIn(_account);
		LoginFailuresModule.getInstance().notifyLoginSuccessed(throttleKey(_entry));
		new Flow(_account).begin(context);
	}

	/** The login of an account that has proven itself with its mailbox. */
	static class Flow extends LoginFlow {

		Flow(Person account) {
			super(account);
		}

		/** Never: the mailbox alone would replace both the password and the second factor. */
		@Override
		public boolean allowsSecondFactorReset() {
			return false;
		}
	}

}
