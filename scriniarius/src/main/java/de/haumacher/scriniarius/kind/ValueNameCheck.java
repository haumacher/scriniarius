/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.kind;

import java.util.Collection;
import java.util.Map;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLFormObjectBase;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;

/**
 * Checks that no other value of the same kind has a name of this one, in whatever language: the filing finds the value
 * the language model names among the names of all languages.
 */
public class ValueNameCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject object, TLStructuredTypePart attribute) {
		TLObject kind = object.tContainer();
		if (kind == null) {
			return null;
		}
		Map<String, String> names = KindNameCheck.names(object, attribute);
		TLObject value = TLFormObjectBase.editedObject(object);
		for (Object element : (Collection<?>) kind.tValueByName("values")) {
			TLObject other = (TLObject) element;
			if (TLFormObjectBase.editedObject(other) != value) {
				String taken = KindNameCheck.taken(names, other, attribute);
				if (taken != null) {
					return I18NConstants.ERROR_VALUE_NAME_TAKEN__NAME.fill(taken);
				}
			}
		}
		return null;
	}

}
