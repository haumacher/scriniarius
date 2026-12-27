/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.area;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.top_logic.basic.util.ResKey;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.model.TLFormObjectBase;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLReference;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.TLChangeHandler;
import com.top_logic.model.annotate.TLLifecycleHandler;
import com.top_logic.model.annotate.util.ConstraintCheck;
import com.top_logic.model.export.PreloadContext;

/**
 * The further names of a correspondent or a tag, by which the filing knows it as by its name.
 *
 * <p>
 * Names are the same if they differ only in case and in white space around them. As constraint of
 * the name and of the further names, this checks that a further name belongs to one correspondent (or
 * tag) of an area only. As handler of both, it stores no further name that is blank, there twice, or
 * the name itself.
 * </p>
 */
public class OtherNames implements ConstraintCheck, TLLifecycleHandler, TLChangeHandler {

	private static final String NAME = "name";

	private static final String OTHER_NAMES = "otherNames";

	@Override
	public ResKey check(TLObject object, TLStructuredTypePart attribute) {
		TLObject area = (TLObject) object.tValueByName(AreaKeeper.AREA);
		boolean isName = attribute.getName().equals(NAME);
		Map<String, String> names = isName ? byKey(List.of(nameOf(object))) : otherNames(object);
		if (area == null || names.isEmpty()) {
			// What has no area yet is reported for the missing area.
			return null;
		}
		TLObject self = TLFormObjectBase.editedObject(object);
		List<? extends TLObject> others = area.tReferers((TLReference) object.tType().getPart(AreaKeeper.AREA)).stream()
			.filter(other -> other != self && other != object && other.tValid()).toList();
		try (PreloadContext context = new PreloadContext()) {
			// Otherwise each one is read with a query of its own.
			MetaElementUtil.preloadAttribute(context, others, OTHER_NAMES);
			for (TLObject other : others) {
				for (String key : otherNames(other).keySet()) {
					if (names.containsKey(key)) {
						return I18NConstants.ERROR_IS_OTHER_NAME__NAME_OWNER.fill(names.get(key), nameOf(other));
					}
				}
				String taken = isName ? null : names.get(key(nameOf(other)));
				if (taken != null) {
					return I18NConstants.ERROR_IS_NAME__NAME.fill(taken);
				}
			}
		}
		return null;
	}

	@Override
	public void created(TLObject object, CommitActions commitActions) {
		tidy(object);
	}

	@Override
	public void changed(TLObject object, TLStructuredTypePart attribute, Object oldValue, Object newValue,
			CommitActions commitActions) {
		tidy(object);
	}

	private static void tidy(TLObject object) {
		List<String> names = List.copyOf(otherNames(object).values());
		if (!names.equals(object.tValueByName(OTHER_NAMES))) {
			object.tUpdateByName(OTHER_NAMES, names);
		}
	}

	/** The further names without the name itself. */
	private static Map<String, String> otherNames(TLObject object) {
		Map<String, String> result = byKey((Collection<?>) object.tValueByName(OTHER_NAMES));
		result.remove(key(nameOf(object)));
		return result;
	}

	/** The names that are not blank by their {@link #key(String)}, in the order given. */
	private static Map<String, String> byKey(Collection<?> names) {
		Map<String, String> result = new LinkedHashMap<>();
		for (Object name : names) {
			if (name instanceof String text && !text.isBlank()) {
				result.putIfAbsent(key(text), text.trim());
			}
		}
		return result;
	}

	/** What is equal for equal names, as <code>scriniariusNamed</code> compares them. */
	private static String key(String name) {
		return name.trim().toLowerCase(Locale.ROOT);
	}

	private static String nameOf(TLObject object) {
		String name = (String) object.tValueByName(NAME);
		return name == null ? "" : name;
	}

}
