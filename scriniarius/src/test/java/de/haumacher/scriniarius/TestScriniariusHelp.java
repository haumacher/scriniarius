/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import junit.framework.Test;

import test.com.top_logic.layout.view.TestHelpPages;

/**
 * Checks the help of the application: each page has a description, each link leads somewhere, and
 * each view with the attribute <code>help</code> names a page.
 */
public class TestScriniariusHelp {

	/** The tests of the help pages in each language. */
	public static Test suite() {
		return TestHelpPages.suite(TestScriniariusHelp.class);
	}

}
