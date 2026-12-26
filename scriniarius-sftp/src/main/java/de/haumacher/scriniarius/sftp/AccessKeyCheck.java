/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.sftp;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;
import com.top_logic.util.error.TopLogicException;

/**
 * Checks that the entered text is a public key a device can sign in with, unless it signs in with a
 * password.
 */
public class AccessKeyCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject object, TLStructuredTypePart attribute) {
		if (!SftpAccesses.signsInWithKey(object)) {
			return null;
		}
		try {
			PublicKeys.parse((String) object.tValue(attribute));
			return null;
		} catch (TopLogicException ex) {
			return ex.getErrorKey();
		}
	}

}
