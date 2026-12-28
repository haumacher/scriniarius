/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;

import junit.framework.TestCase;

import com.top_logic.ai.core.provider.LLMProviderConfig;
import com.top_logic.ai.core.provider.ModelRef;

/**
 * When a language model counts as set up. The providers of the tests answer nothing but whether they have their key and
 * the models they are configured with, so anything that would send a request fails.
 */
public class TestModelSetUp extends TestCase {

	private static final ModelRef MODEL = ModelRef.parse("claude");

	private static final ModelRef QUALIFIED = ModelRef.of("a", "claude");

	public void testNoProvider() {
		assertFalse(FilingFunctions.isSetUp(null, Map.of()));
		assertFalse(FilingFunctions.isSetUp(MODEL, Map.of()));
		assertFalse(FilingFunctions.isSetUp(QUALIFIED, Map.of()));
	}

	/** The key may come and go at any time. */
	public void testKey() {
		for (ModelRef model : new ModelRef[] { null, MODEL, QUALIFIED }) {
			assertFalse(FilingFunctions.isSetUp(model, Map.of("a", provider(false, "claude"))));
			assertTrue(FilingFunctions.isSetUp(model, Map.of("a", provider(true, "claude"))));
		}
	}

	/** The key of another provider does not help. */
	public void testModelOfOtherProvider() {
		Map<String, LLMProviderConfig> providers = Map.of("a", provider(false, "claude"), "b", provider(true, "gpt"));

		assertFalse(FilingFunctions.isSetUp(MODEL, providers));
		assertFalse(FilingFunctions.isSetUp(QUALIFIED, providers));
		assertTrue(FilingFunctions.isSetUp(ModelRef.parse("gpt"), providers));
		assertTrue("The first one there is.", FilingFunctions.isSetUp(null, providers));
	}

	public void testModelOfNoProvider() {
		assertFalse(FilingFunctions.isSetUp(ModelRef.parse("gone"), Map.of("a", provider(true, "claude"))));
		assertFalse(FilingFunctions.isSetUp(ModelRef.of("a", "gone"), Map.of("a", provider(true, "claude"))));
	}

	/** A provider without configured models is believed, instead of being asked. */
	public void testUnknownModels() {
		assertTrue(FilingFunctions.isSetUp(MODEL, Map.of("a", provider(true))));
		assertFalse(FilingFunctions.isSetUp(MODEL, Map.of("a", provider(false))));
		assertFalse("The one that names it has no key.",
			FilingFunctions.isSetUp(MODEL, Map.of("a", provider(false, "claude"), "b", provider(true))));
	}

	/** A model of two providers has to be named with one. */
	public void testAmbiguous() {
		Map<String, LLMProviderConfig> providers = Map.of("a", provider(true, "claude"), "b", provider(true, "claude"));

		assertFalse(FilingFunctions.isSetUp(MODEL, providers));
		assertTrue(FilingFunctions.isSetUp(QUALIFIED, providers));
	}

	private static LLMProviderConfig provider(boolean available, String... models) {
		return (LLMProviderConfig) Proxy.newProxyInstance(TestModelSetUp.class.getClassLoader(),
			new Class<?>[] { LLMProviderConfig.class }, (proxy, method, arguments) -> switch (method.getName()) {
				case "isAvailable" -> available;
				case "getConfiguredModels" -> List.of(models);
				default -> throw new AssertionError("Not to be asked: " + method.getName());
			});
	}

}
