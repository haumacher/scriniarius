/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.kind;

import java.util.HashMap;
import java.util.Map;

import com.top_logic.basic.col.CloseableIterator;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResKey.LiteralKey;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLFormObjectBase;
import com.top_logic.model.TLInstanceAccess;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;
import com.top_logic.util.model.ModelService;

/**
 * Checks that no other kind has a name of this one, in whatever language: the filing finds the kind the language model
 * names among the names of all languages.
 */
public class KindNameCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject object, TLStructuredTypePart attribute) {
		Map<String, String> names = names(object, attribute);
		TLObject kind = TLFormObjectBase.editedObject(object);
		TLInstanceAccess access = ModelService.getApplicationModel().getQuery(TLInstanceAccess.class);
		try (CloseableIterator<TLObject> kinds = access.getAllInstances((TLClass) attribute.getOwner())) {
			while (kinds.hasNext()) {
				TLObject other = kinds.next();
				if (other == kind) {
					continue;
				}
				String taken = taken(names, other, attribute);
				if (taken != null) {
					return I18NConstants.ERROR_NAME_TAKEN__NAME.fill(taken);
				}
			}
		}
		return null;
	}

	/** The one of the given names that the other object has as well, <code>null</code> for none. */
	static String taken(Map<String, String> names, TLObject other, TLStructuredTypePart attribute) {
		return names(other, attribute).keySet().stream().filter(names::containsKey).findFirst().map(names::get).orElse(null);
	}

	/** The names of an object in all languages, by what is compared. */
	static Map<String, String> names(TLObject object, TLStructuredTypePart attribute) {
		Map<String, String> result = new HashMap<>();
		if (object.tValue(attribute) instanceof LiteralKey name) {
			for (String translation : name.getTranslations().values()) {
				if (!translation.isBlank()) {
					result.put(translation.trim().toLowerCase(), translation.trim());
				}
			}
		}
		return result;
	}

}
