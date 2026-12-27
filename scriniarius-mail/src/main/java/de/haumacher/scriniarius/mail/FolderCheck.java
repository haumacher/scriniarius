/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLFormObjectBase;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;

/**
 * Checks that no other mailbox takes the mails of the same folder, for a mailbox and for the settings
 * of one.
 */
public class FolderCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject object, TLStructuredTypePart attribute) {
		TLObject edited = TLFormObjectBase.editedObject(object);
		TLObject self = Mailboxes.isMailbox(edited) ? edited : MailboxSettings.mailbox(object);
		return Mailboxes.checkFolder(self, Mailboxes.server(object), (String) object.tValue(attribute));
	}

}
