/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.sftp;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLFormObjectBase;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;

/**
 * Checks that a name is a login name and that no other access has it, see
 * {@link SftpAccesses#checkName(TLObject, String)}.
 */
public class AccessNameCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject object, TLStructuredTypePart attribute) {
		return SftpAccesses.checkName(TLFormObjectBase.editedObject(object), (String) object.tValue(attribute));
	}

}
