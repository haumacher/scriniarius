/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.area;

import java.util.Collection;
import java.util.List;

import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;

/**
 * Checks that everything a reference points to is of the same area as the object that has it. A part of an object, such as a mark of a dossier, is of the area of that object.
 */
public class SameAreaCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject object, TLStructuredTypePart attribute) {
		Object value = object.tValue(attribute);
		Collection<?> targets = value instanceof Collection<?> values ? values : value == null ? List.of() : List.of(value);
		Object area = areaOf(object);
		for (Object target : targets) {
			Object other = ((TLObject) target).tValueByName(AreaKeeper.AREA);
			// What has no area yet is reported for the missing area.
			if (area != null && other != null && other != area) {
				return I18NConstants.ERROR_OTHER_AREA__OBJECT.fill(target);
			}
		}
		return null;
	}

	private static Object areaOf(TLObject object) {
		TLObject owner = object;
		while (owner != null && owner.tType().getPart(AreaKeeper.AREA) == null) {
			owner = owner.tContainer();
		}
		return owner == null ? null : owner.tValueByName(AreaKeeper.AREA);
	}

}
