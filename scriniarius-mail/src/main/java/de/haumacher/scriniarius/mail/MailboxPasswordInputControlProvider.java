/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.util.LinkedHashSet;
import java.util.Set;

import com.top_logic.base.security.util.Password;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.layout.form.model.FieldModel;
import com.top_logic.layout.react.ReactContext;
import com.top_logic.layout.react.control.ReactControl;
import com.top_logic.layout.react.control.form.MappedFieldModel;
import com.top_logic.layout.react.control.form.ReactConcealedPasswordInputControl;
import com.top_logic.layout.react.control.form.ReactFormFieldControl;
import com.top_logic.layout.react.field.FieldSpec;
import com.top_logic.layout.react.field.ReactFieldControlProvider;
import com.top_logic.layout.view.form.PasswordInputControlProvider;

/**
 * The input for the password of a mailbox: it takes a password from the browser of the administrator
 * only, and tells nobody more than whether there is one.
 *
 * <p>
 * An agent that operates the page is not offered the input, and the recorder of scripts does not keep
 * it.
 * </p>
 */
@Label("Mailbox password input")
public class MailboxPasswordInputControlProvider implements ReactFieldControlProvider {

	@Override
	public ReactControl createControl(ReactContext context, FieldSpec field, FieldModel model) {
		return new PasswordControl(context, new MappedFieldModel(model,
			password -> password == null ? null : Boolean.TRUE,
			text -> text == null || ((String) text).isEmpty() ? null : Password.fromPlainText((String) text)));
	}

	@Override
	public String previewText(FieldSpec field, Object value) {
		return value == null ? "" : PasswordInputControlProvider.MASK;
	}

	private static final class PasswordControl extends ReactConcealedPasswordInputControl {

		private static final Set<String> INPUT_COMMANDS = Set.of(ReactFormFieldControl.CMD_VALUE_CHANGED,
			ReactFormFieldControl.COMMIT_COMMAND, ReactFormFieldControl.SUBMIT_COMMAND);

		PasswordControl(ReactContext context, FieldModel model) {
			super(context, model);
		}

		@Override
		protected boolean acceptsClientValue() {
			return isClientDispatch() && super.acceptsClientValue();
		}

		@Override
		protected Set<String> scriptingHiddenCommands() {
			Set<String> result = new LinkedHashSet<>(super.scriptingHiddenCommands());
			result.addAll(INPUT_COMMANDS);
			return result;
		}
	}

}
