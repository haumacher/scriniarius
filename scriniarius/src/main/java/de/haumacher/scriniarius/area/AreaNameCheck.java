/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.area;

import com.top_logic.basic.col.CloseableIterator;
import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLFormObjectBase;
import com.top_logic.model.TLInstanceAccess;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.webdav.WebDavService;

/**
 * Checks that the name of an area can be the name of its folder in a file manager and on the
 * server, where names differing only in case are the same.
 */
public class AreaNameCheck implements ConstraintCheck {

	@Override
	public ResKey check(TLObject object, TLStructuredTypePart attribute) {
		String name = (String) object.tValue(attribute);
		if (name == null) {
			return null;
		}
		if (!WebDavService.isFolderName(name)) {
			return I18NConstants.ERROR_NO_FOLDER_NAME;
		}
		return isTaken(name, TLFormObjectBase.editedObject(object), attribute) ? I18NConstants.ERROR_NAME_TAKEN : null;
	}

	private static boolean isTaken(String name, TLObject area, TLStructuredTypePart attribute) {
		TLInstanceAccess access = ModelService.getApplicationModel().getQuery(TLInstanceAccess.class);
		try (CloseableIterator<TLObject> areas = access.getAllInstances((TLClass) attribute.getOwner())) {
			while (areas.hasNext()) {
				TLObject other = areas.next();
				if (other != area && name.equalsIgnoreCase((String) other.tValue(attribute))) {
					return true;
				}
			}
		}
		return false;
	}

}
