/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.time.YearMonth;
import java.util.List;

import com.top_logic.basic.config.AbstractConfiguredInstance;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.layout.form.model.FieldModel;
import com.top_logic.layout.react.ReactContext;
import com.top_logic.layout.react.control.ReactControl;
import com.top_logic.layout.react.control.form.ReactDatePickerControl;
import com.top_logic.layout.react.field.FieldSpec;
import com.top_logic.layout.react.field.ReactFieldControlProvider;

import de.haumacher.scriniarius.bank.parser.ValueParsers;

/**
 * {@link ReactFieldControlProvider} for the first or the last day of a period. A month may be entered as the document prints it: <code>March 2031</code> or <code>3/2031</code>.
 */
@Label("Day of a period")
public class PeriodDayControlProvider extends AbstractConfiguredInstance<PeriodDayControlProvider.Config> implements ReactFieldControlProvider {

	/**
	 * Configuration options for {@link PeriodDayControlProvider}.
	 */
	public interface Config extends PolymorphicConfiguration<PeriodDayControlProvider> {

		/** Whether a month stands for its last day. Otherwise, it is the first one. */
		@Name("last")
		boolean isLast();

	}

	/**
	 * Creates a {@link PeriodDayControlProvider} from configuration.
	 */
	public PeriodDayControlProvider(InstantiationContext context, Config config) {
		super(context, config);
	}

	@Override
	public ReactControl createControl(ReactContext context, FieldSpec field, FieldModel model) {
		return new ReactDatePickerControl(context, model, field.getDateKind(), field.getDateFormat()) {
			@Override
			protected void applyRawClientValue(Object rawValue) {
				super.applyRawClientValue(rawValue instanceof String text ? dayOf(text, getConfig().isLast()) : rawValue);
			}
		};
	}

	/** The day in ISO form if the text has months only, otherwise the text. */
	static String dayOf(String text, boolean isLast) {
		List<YearMonth> months = ValueParsers.daysIn(text, null).isEmpty() ? ValueParsers.monthsIn(text) : List.of();
		return months.isEmpty() ? text : String.valueOf(isLast ? months.get(months.size() - 1).atEndOfMonth() : months.get(0).atDay(1));
	}

}
