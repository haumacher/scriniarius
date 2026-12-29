/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;

import com.top_logic.basic.CalledByReflection;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.config.annotation.defaults.ClassDefault;
import com.top_logic.basic.config.container.ConfigPart;
import com.top_logic.layout.LabelProvider;
import com.top_logic.layout.react.ReactContext;
import com.top_logic.layout.react.control.ReactControl;
import com.top_logic.layout.react.control.button.ButtonAppearance;
import com.top_logic.layout.react.control.button.ButtonSize;
import com.top_logic.layout.react.control.button.ReactButtonControl;
import com.top_logic.layout.react.control.common.ReactTextControl;
import com.top_logic.layout.react.controlprovider.ReactControlProvider;
import com.top_logic.layout.view.ViewContext;
import com.top_logic.layout.view.channel.ChannelRef;
import com.top_logic.util.Resources;

/**
 * Display of a table cell with an amount of money that opens what it consists of.
 *
 * <p>
 * The value of the cell is an {@link OpeningNumber} (<code>scriniariusOpeningNumber</code>). A click writes what it opens into a channel. Any other number is shown only.
 * </p>
 */
public class NumberButton implements ReactControlProvider, LabelProvider {

	/**
	 * Configuration of {@link NumberButton}.
	 */
	public interface Config extends PolymorphicConfiguration<NumberButton>, ConfigPart {

		/** Configuration name for {@link #getChannel()}. */
		String CHANNEL = "channel";

		@Override
		@ClassDefault(NumberButton.class)
		Class<? extends NumberButton> getImplementationClass();

		/** The name of the channel a click writes what the number opens into. */
		@Name(CHANNEL)
		@Mandatory
		String getChannel();

	}

	private final ChannelRef _channel;

	/**
	 * Creates a {@link NumberButton} from configuration.
	 */
	@CalledByReflection
	public NumberButton(@SuppressWarnings("unused") InstantiationContext context, Config config) {
		_channel = ChannelRef.parse(config.getChannel());
	}

	@Override
	public ReactControl createControl(ReactContext context, Object model) {
		if (!(model instanceof OpeningNumber number)) {
			return new ReactTextControl(context, getLabel(model));
		}
		ReactButtonControl result = new ReactButtonControl(context, getLabel(model), clicked -> ((ViewContext) context).resolveChannel(_channel).set(number.opens()));
		result.setAppearance(ButtonAppearance.LINK);
		result.setSize(ButtonSize.SMALL);
		result.setTooltip(number.tooltip());
		return result;
	}

	@Override
	public String getLabel(Object object) {
		return object instanceof Number number
			? new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Resources.getInstance().getLocale())).format(number.doubleValue()) : "";
	}

}
