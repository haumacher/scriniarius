/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.kind;

import java.util.Collection;

import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.TLChangeHandler;
import com.top_logic.knowledge.service.CommitActions;

/**
 * Deletes a value that is taken out of its kind, and with it what the documents have of it: nobody could see or delete
 * it any more.
 */
public class RemovedValues implements TLChangeHandler {

	@Override
	public void changed(TLObject object, TLStructuredTypePart attribute, Object oldValue, Object newValue,
			CommitActions commitActions) {
		for (Object element : (Collection<?>) oldValue) {
			TLObject value = (TLObject) element;
			if (value.tValid() && value.tContainer() == null) {
				value.tDelete();
			}
		}
	}

}
