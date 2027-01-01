/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.area;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.TLChangeHandler;
import com.top_logic.model.annotate.TLLifecycleHandler;
import com.top_logic.model.security.ModelAccessRights;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.tool.boundsec.simple.SimpleBoundCommandGroup;
import com.top_logic.util.TLContext;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.account.ParserRequests;

/**
 * Keeps the objects of an area together, whoever changes them: a form, the filing, a file manager
 * or a script of the assistant.
 *
 * <ul>
 * <li>Nothing is put into an area the current user has no access to. The access rules alone do not
 * say so: they decide on an object by the area it was in before the transaction, and not at all on a
 * new one.</li>
 * <li>A new sub-dossier belongs to the area of the dossier above it, a new account to that of its dossier.</li>
 * <li>A document that changes the area leaves behind what belongs to the former one, also the payments it is the
 * invoice of. These keep what they are booked on, as if the document was deleted.</li>
 * <li>Everything else stays in its area.</li>
 * </ul>
 *
 * <p>
 * That the things an object refers to are of its area is checked by {@link SameAreaCheck}.
 * </p>
 */
public class AreaKeeper implements TLLifecycleHandler, TLChangeHandler {

	/** The reference of an object to its area. */
	static final String AREA = "area";

	private static final String PARENT = "parent";

	private static final String DUPLICATE_OF = "duplicateOf";

	/** Only an account has one of its own besides its area. */
	private static final String CURRENCY = "currency";

	/** The references of a document that stay within its area. */
	private static final List<String> BOUND = List.of("dossiers", "filedDossiers", "correspondent", "tags", DUPLICATE_OF);

	@Override
	public void created(TLObject object, CommitActions commitActions) {
		TLObject area = areaOf(object);
		if (area == null && object.tType().getPart(PARENT) != null) {
			area = areaAbove(object);
			object.tUpdateByName(AREA, area);
		} else if (area == null && object.tType().getPart(CURRENCY) != null) {
			area = areaAbove(object.tContainer());
			object.tUpdateByName(AREA, area);
		}
		checkAccess(area);
	}

	/** The area of the next dossier above that has one: those created together may all still be without. */
	private static TLObject areaAbove(TLObject dossier) {
		Set<TLObject> seen = new HashSet<>();
		for (TLObject above = dossier; above != null && seen.add(above); above = (TLObject) above.tValueByName(PARENT)) {
			TLObject area = areaOf(above);
			if (area != null) {
				return area;
			}
		}
		return null;
	}

	@Override
	public void changed(TLObject object, TLStructuredTypePart attribute, Object oldValue, Object newValue,
			CommitActions commitActions) {
		TLObject area = (TLObject) newValue;
		checkAccess(area);
		if (oldValue == null) {
			return;
		}
		if (object.tType().getPart(DUPLICATE_OF) == null) {
			throw new TopLogicException(I18NConstants.ERROR_AREA_FIXED__OBJECT.fill(object));
		}
		leaveBehind(object, area);
	}

	/** Removes what refers across the areas, from the document and to it. */
	private static void leaveBehind(TLObject document, TLObject area) {
		for (String name : BOUND) {
			Object value = document.tValueByName(name);
			if (value instanceof Collection<?> targets) {
				List<?> remaining = targets.stream().filter(target -> areaOf((TLObject) target) == area).toList();
				if (remaining.size() < targets.size()) {
					document.tUpdateByName(name, remaining);
				}
			} else if (value != null && areaOf((TLObject) value) != area) {
				document.tUpdateByName(name, null);
			}
		}
		TLReference duplicateOf = (TLReference) document.tType().getPart(DUPLICATE_OF);
		for (TLObject duplicate : List.copyOf(document.tReferers(duplicateOf))) {
			if (areaOf(duplicate) != area) {
				duplicate.tUpdate(duplicateOf, null);
			}
		}
		TLReference invoice = (TLReference) TLModelUtil.findPart("scriniarius:Payment#invoice");
		for (TLObject payment : List.copyOf(document.tReferers(invoice))) {
			if (areaOf(payment) != area) {
				payment.tUpdate(invoice, null);
			}
		}
		ParserRequests.leaveArea(document);
	}

	private static TLObject areaOf(TLObject object) {
		return (TLObject) object.tValueByName(AREA);
	}

	private static void checkAccess(TLObject area) {
		Person user = TLContext.currentUser();
		// Without a user, the application itself is at work, e.g. a migration. A missing area is
		// reported as every missing mandatory value.
		if (user == null || area == null) {
			return;
		}
		if (!ModelAccessRights.getInstance().isAllowed(user, area, SimpleBoundCommandGroup.WRITE)) {
			throw new TopLogicException(I18NConstants.ERROR_NO_ACCESS_TO_AREA);
		}
	}

}
