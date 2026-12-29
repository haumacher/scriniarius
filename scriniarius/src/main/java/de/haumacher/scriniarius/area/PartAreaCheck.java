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
 * As {@link SameAreaCheck}, for a reference of a part, e.g. of a line of a document: a part is of the area of what it
 * belongs to, and so is a part it refers to.
 */
public class PartAreaCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject object, TLStructuredTypePart attribute) {
		Object value = object.tValue(attribute);
		Collection<?> targets = value instanceof Collection<?> values ? values : value == null ? List.of() : List.of(value);
		TLObject area = areaOf(object);
		for (Object target : targets) {
			TLObject other = areaOf((TLObject) target);
			// What has no area yet is reported for the missing area.
			if (area != null && other != null && other != area) {
				return I18NConstants.ERROR_OTHER_AREA__OBJECT.fill(target);
			}
		}
		return null;
	}

	/** The area of the object, or else of what it is a part of. */
	private static TLObject areaOf(TLObject object) {
		for (TLObject owner = object; owner != null; owner = owner.tContainer()) {
			if (owner.tType().getPart(AreaKeeper.AREA) != null) {
				return (TLObject) owner.tValueByName(AreaKeeper.AREA);
			}
		}
		return null;
	}

}
