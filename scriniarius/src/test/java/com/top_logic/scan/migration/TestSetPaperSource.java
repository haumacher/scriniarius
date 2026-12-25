/*
 * Copyright (c) 2026 Business Operation Systems GmbH. All Rights Reserved
 */
package com.top_logic.scan.migration;

import java.util.List;

import junit.framework.Test;
import junit.framework.TestCase;

import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;

import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.model.ModelService;

/**
 * Test for {@link SetPaperSource}.
 */
public class TestSetPaperSource extends TestCase {

	public void testPaperSource() {
		assertEquals("Glass", SetPaperSource.paperSource(null));
		assertEquals("Glass", SetPaperSource.paperSource(""));
		assertEquals("Feeder", SetPaperSource.paperSource("ADF"));
		assertEquals("Feeder", SetPaperSource.paperSource("Automatic Document Feeder"));
		assertEquals("FeederBothSides", SetPaperSource.paperSource("ADF Duplex"));
	}

	public void testConvertsScanners() {
		ThreadContext.inSystemContext(TestSetPaperSource.class, TestSetPaperSource::convertScanners);
	}

	private static void convertScanners() {
		TLObject glass;
		TLObject bothSides;
		TLObject contradicting;
		TLObject converted;
		try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction()) {
			glass = former(null, null);
			bothSides = former("ADF Duplex", Boolean.TRUE);
			contradicting = former("ADF", Boolean.TRUE);
			converted = former(null, null);
			converted.tUpdateByName("source", TLModelUtil.findPart("scan:PaperSource#Feeder"));
			converted.tUpdateByName("paperSize", TLModelUtil.findPart("scan:PaperSize#A5"));

			// In the same transaction: a scanner without the new, mandatory attributes cannot be stored.
			for (TLObject scanner : List.of(glass, bothSides, contradicting, converted)) {
				SetPaperSource.convert(scanner);
			}
			tx.commit();
		}

		assertSettings("Glass", "A4", glass);
		assertSettings("FeederBothSides", "A4", bothSides);
		assertSettings("Feeder", "A4", contradicting);
		assertSettings("Feeder", "A5", converted);
	}

	/** A scanner as it was set up before: with the former attributes, without the new ones. */
	private static TLObject former(String feeder, Boolean duplex) {
		TLClass type = (TLClass) TLModelUtil.findType("scan:ScannerProfile");
		TLObject result = ModelService.getInstance().getFactory().createObject(type);
		result.tUpdateByName("name", "Scanner " + feeder);
		result.tUpdateByName("source", null);
		result.tUpdateByName("paperSize", null);
		result.tUpdateByName("feeder", feeder);
		result.tUpdateByName("duplex", duplex);
		return result;
	}

	private static void assertSettings(String source, String paperSize, TLObject scanner) {
		assertEquals(source, ((TLClassifier) scanner.tValueByName("source")).getName());
		assertEquals(paperSize, ((TLClassifier) scanner.tValueByName("paperSize")).getName());
		assertNull(scanner.tValueByName("feeder"));
		assertNull(scanner.tValueByName("duplex"));
	}

	/** The tests on the services of the model. */
	public static Test suite() {
		return KBSetup.getSingleKBTest(
			ServiceTestSetup.createSetup(TestSetPaperSource.class, ModelService.Module.INSTANCE));
	}

}
