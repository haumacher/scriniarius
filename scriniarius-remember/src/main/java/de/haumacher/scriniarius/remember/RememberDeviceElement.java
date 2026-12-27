/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.remember;

import com.top_logic.basic.CalledByReflection;
import com.top_logic.basic.col.TypedAnnotatable;
import com.top_logic.basic.col.TypedAnnotatable.Property;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.TagName;
import com.top_logic.basic.config.annotation.defaults.ClassDefault;
import com.top_logic.basic.thread.ThreadContextManager;
import com.top_logic.layout.form.model.AbstractFieldModel;
import com.top_logic.layout.form.model.FieldModel;
import com.top_logic.layout.form.model.FieldModelListener;
import com.top_logic.layout.react.control.IReactControl;
import com.top_logic.layout.react.control.form.ReactCheckboxControl;
import com.top_logic.layout.react.control.layout.ReactFormFieldChromeControl;
import com.top_logic.layout.view.UIElement;
import com.top_logic.layout.view.ViewContext;
import com.top_logic.layout.react.control.layout.LabelPosition;
import com.top_logic.util.Resources;

/**
 * The checkbox "Stay signed in on this device" of the login form.
 *
 * <p>
 * The choice is kept by the window, not by the form: it counts for the login with a password as well
 * as for the one with a passkey, which does not submit the form.
 * </p>
 */
public class RememberDeviceElement implements UIElement {

	/** Whether the device is remembered when the user logs in, a property of the window. */
	private static final Property<Boolean> CHOSEN =
		TypedAnnotatable.property(Boolean.class, "rememberDevice", Boolean.FALSE);

	/**
	 * Configuration of a {@link RememberDeviceElement}.
	 */
	@TagName("remember-device")
	public interface Config extends UIElement.Config {

		@Override
		@ClassDefault(RememberDeviceElement.class)
		Class<? extends UIElement> getImplementationClass();
	}

	private final String _cssClass;

	/**
	 * Creates a {@link RememberDeviceElement} from configuration.
	 */
	@CalledByReflection
	public RememberDeviceElement(InstantiationContext context, Config config) {
		_cssClass = config.getCssClass();
	}

	@Override
	public IReactControl createControl(ViewContext context) {
		// The form is displayed anew, so what was chosen in a former one is gone.
		choose(false);

		String label = Resources.getInstance().getString(I18NConstants.STAY_SIGNED_IN);
		AbstractFieldModel model = new AbstractFieldModel(Boolean.FALSE);
		model.addListener(new FieldModelListener() {
			@Override
			public void onValueChanged(FieldModel source, Object oldValue, Object newValue) {
				choose(Boolean.TRUE.equals(newValue));
			}

			@Override
			public void onEditabilityChanged(FieldModel source, boolean editable) {
				// Always editable.
			}

			@Override
			public void onValidationChanged(FieldModel source) {
				// Nothing to check.
			}
		});
		ReactFormFieldChromeControl result =
			new ReactFormFieldChromeControl(context, label, new ReactCheckboxControl(context, model));
		result.setLabelPosition(LabelPosition.AFTER);
		result.setCssClass(_cssClass);
		return result;
	}

	private static void choose(boolean remember) {
		TypedAnnotatable window = ThreadContextManager.getSubSession();
		if (window != null) {
			window.set(CHOSEN, Boolean.valueOf(remember));
		}
	}

	/** Whether the user of the current window wants to stay signed in on this device. */
	static boolean isChosen() {
		TypedAnnotatable window = ThreadContextManager.getSubSession();
		return window != null && window.get(CHOSEN).booleanValue();
	}

}
