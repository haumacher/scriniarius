/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.List;

import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.TLChangeHandler;
import com.top_logic.model.util.TLModelUtil;

/**
 * Compares the open payments of an area again when the marks of its dossiers change, whoever changes them: the marks of a
 * dossier, the number or the correspondent of a mark, a name of a correspondent, the place of a dossier among the others.
 * The mark of a contract is seen by {@link ContractKeeper}.
 * Payments that are assigned already stay where they are. The rules are in {@link PaymentMarks} and
 * {@link AutomaticAssignment}. That a dossier gets an account is seen by {@link AccountKeeper}.
 */
public class MarkKeeper implements TLChangeHandler {

	private static final List<String> OF_CORRESPONDENT = List.of("scriniarius:Mark#correspondent", "scriniarius:Contract#partner");

	@Override
	public void changed(TLObject object, TLStructuredTypePart attribute, Object oldValue, Object newValue, CommitActions commitActions) {
		if (!object.tValid()) {
			return;
		}
		String type = TLModelUtil.qualifiedName(object.tType());
		if (type.equals("scriniarius:Correspondent")
			&& OF_CORRESPONDENT.stream().allMatch(name -> object.tReferers((TLReference) TLModelUtil.resolveQualifiedName(name)).isEmpty())) {
			// The filing finds further names for correspondents all the time.
			return;
		}
		if (attribute.getName().equals(Portfolios.PARENT)) {
			Portfolios.checkPlace(object);
		}
		TLObject owner = type.equals("scriniarius:Mark") ? object.tContainer() : object;
		if (owner != null) {
			AutomaticAssignment.compareAll((TLObject) owner.tValueByName(Payments.AREA), commitActions);
		}
	}

}
