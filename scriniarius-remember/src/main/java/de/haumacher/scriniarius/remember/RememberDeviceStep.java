/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.remember;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.top_logic.basic.CalledByReflection;
import com.top_logic.basic.config.AbstractConfiguredInstance;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.annotation.TagName;
import com.top_logic.basic.config.annotation.defaults.ClassDefault;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.DisplayContext;
import com.top_logic.layout.basic.DefaultDisplayContext;
import com.top_logic.layout.react.ReactContext;
import com.top_logic.layout.view.login.LoginFlow;
import com.top_logic.layout.view.login.LoginStep;

/**
 * The step of the login that remembers the device, if the user has chosen it
 * ({@link RememberDeviceElement}). It asks for nothing and has no dialog.
 *
 * <p>
 * Otherwise the device is forgotten, if it was remembered before: it would sign in the former user
 * once the session of the new one ends.
 * </p>
 */
public class RememberDeviceStep extends AbstractConfiguredInstance<RememberDeviceStep.Config<?>> implements LoginStep {

	/**
	 * Configuration of a {@link RememberDeviceStep}.
	 */
	@TagName("remember-device-step")
	public interface Config<I extends RememberDeviceStep> extends LoginStep.Config<I> {

		@Override
		@ClassDefault(RememberDeviceStep.class)
		Class<? extends I> getImplementationClass();
	}

	/**
	 * Creates a {@link RememberDeviceStep} from configuration.
	 */
	@CalledByReflection
	public RememberDeviceStep(InstantiationContext context, Config<?> config) {
		super(context, config);
	}

	@Override
	public boolean appliesTo(LoginFlow flow) {
		return RememberDeviceElement.isChosen()
			|| DeviceCookie.read(DefaultDisplayContext.getDisplayContext().asRequest()) != null;
	}

	@Override
	public void start(ReactContext context, LoginFlow flow) {
		DisplayContext display = DefaultDisplayContext.getDisplayContext();
		update(display.asRequest(), display.asResponse(), flow.getAccount(), RememberDeviceElement.isChosen());
		LoginFlow.finish(context, RememberDeviceStep.class, flow.getAccount());
	}

	/** Forgets what the device was remembered for, and remembers it for the given account if wanted. */
	public static void update(HttpServletRequest request, HttpServletResponse response, Person account, boolean remember) {
		String former = DeviceCookie.read(request);
		// The window still belongs to the anonymous user, who may do nothing of this.
		String key = ThreadContext.inSystemContext(RememberDeviceStep.class, () -> {
			if (former != null) {
				RememberedDevices.forget(former);
			}
			return remember
				? RememberedDevices.remember(account, DeviceNames.of(request.getHeader("User-Agent")))
				: null;
		});
		if (key != null) {
			DeviceCookie.write(request, response, key, RememberedDevices.unusedDays());
		} else if (former != null) {
			DeviceCookie.clear(request, response);
		}
	}

}
