/*
 * Copyright (c) 2026 Business Operation Systems GmbH. All Rights Reserved
 */
package com.top_logic.scan.migration;

import com.top_logic.basic.Logger;
import com.top_logic.basic.StringServices;
import com.top_logic.basic.col.CloseableIterator;
import com.top_logic.knowledge.service.migration.StartupAction;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLInstanceAccess;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.model.ModelService;

/**
 * {@link StartupAction} setting where a scanner takes the paper from, and the size of the paper, for
 * the scanners that were set up with the name of a feeder and a mark for scanning both sides.
 *
 * <p>
 * The values of the two former attributes are still stored with the scanner, but no longer part of
 * the model.
 * </p>
 */
public class SetPaperSource implements StartupAction {

	private static final String PROFILE = "scan:ScannerProfile";

	/** Former attribute: the name of the feeder among the sources of the scanner. */
	private static final String FEEDER = "feeder";

	/** Former attribute: whether that feeder scans both sides of a sheet. */
	private static final String DUPLEX = "duplex";

	/** How the sources scanning both sides are called, for example "ADF Duplex". */
	private static final String DUPLEX_SOURCE = "duplex";

	@Override
	public void perform() {
		TLClass type = (TLClass) TLModelUtil.findType(PROFILE);
		TLInstanceAccess access = ModelService.getApplicationModel().getQuery(TLInstanceAccess.class);
		try (CloseableIterator<TLObject> profiles = access.getAllInstances(type)) {
			while (profiles.hasNext()) {
				convert(profiles.next());
			}
		}
	}

	/** Gives the scanner the new settings and removes the values of the former ones. */
	static void convert(TLObject profile) {
		String feeder = (String) profile.tValueByName(FEEDER);
		if (profile.tValueByName("source") == null) {
			String source = paperSource(feeder);
			profile.tUpdateByName("source", TLModelUtil.findPart("scan:PaperSource#" + source));
			Logger.info("The scanner '" + profile.tValueByName("name") + "' takes the paper from: " + source,
				SetPaperSource.class);
		}
		if (profile.tValueByName("paperSize") == null) {
			// A size among the further options of the scanner takes precedence.
			profile.tUpdateByName("paperSize", TLModelUtil.findPart("scan:PaperSize#A4"));
		}
		profile.tUpdateByName(FEEDER, null);
		profile.tUpdateByName(DUPLEX, null);
	}

	/**
	 * The classifier of the paper source for the former name of the feeder.
	 *
	 * <p>
	 * That name was what the scanner was called with. The mark for both sides only told how to put
	 * the pages together and may have contradicted it.
	 * </p>
	 */
	static String paperSource(String feeder) {
		if (StringServices.isEmpty(feeder)) {
			return "Glass";
		}
		return feeder.toLowerCase().contains(DUPLEX_SOURCE) ? "FeederBothSides" : "Feeder";
	}

}
