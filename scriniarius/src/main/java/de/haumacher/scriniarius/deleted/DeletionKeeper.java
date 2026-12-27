/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.deleted;

import java.util.Date;

import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.service.event.Modification;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLObject;
import com.top_logic.model.annotate.TLLifecycleHandler;
import com.top_logic.util.TLContext;
import com.top_logic.util.model.ModelService;

/**
 * Stores an entry in the list of deleted documents with each deletion of a document, whoever deletes it: the
 * application, a file manager, the assistant or a script.
 *
 * <p>
 * The name of the user is stored as text, since the account may be deleted later.
 * </p>
 */
public class DeletionKeeper implements TLLifecycleHandler {

	@Override
	public Modification deleting(TLObject document, CommitActions commitActions) {
		TLObject area = (TLObject) document.tValueByName(DeletedDocuments.AREA);
		if (area == null) {
			return Modification.NONE;
		}
		Object name = document.tValueByName(DeletedDocuments.NAME);
		Object documentDate = document.tValueByName(DeletedDocuments.DOCUMENT_DATE);
		Person user = TLContext.currentUser();
		String deletedBy = user == null ? null : MetaLabelProvider.INSTANCE.getLabel(user);
		return () -> {
			// What is deleted together with its area has nowhere to come back to.
			if (!area.tValid()) {
				return;
			}
			TLObject entry = ModelService.getInstance().getFactory().createObject(DeletedDocuments.type());
			entry.tUpdateByName(DeletedDocuments.AREA, area);
			entry.tUpdateByName(DeletedDocuments.NAME, name);
			entry.tUpdateByName(DeletedDocuments.DOCUMENT_DATE, documentDate);
			entry.tUpdateByName(DeletedDocuments.DELETED_BY, deletedBy);
			entry.tUpdateByName(DeletedDocuments.DELETED_AT, new Date());
		};
	}

}
