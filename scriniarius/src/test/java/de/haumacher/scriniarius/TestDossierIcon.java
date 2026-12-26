/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.Flavor;
import com.top_logic.layout.basic.ThemeImage;
import com.top_logic.layout.provider.MetaResourceProvider;
import com.top_logic.model.TLObject;

/**
 * A dossier is displayed with the icon chosen for it.
 */
public class TestDossierIcon extends BasicTestCase {

	private Person _user;

	private TLObject _area;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("dossier-icon-test-user");
		FilingFixture.clearArchive();
		_area = FilingFixture.area();
	}

	/** Without an icon of its own, a dossier is a folder. */
	public void testFolderWithoutIcon() {
		TLObject dossier = dossier(null);

		assertEquals(ThemeImage.icon("css:bi bi-folder"), icon(dossier, Flavor.DEFAULT));
		assertEquals(ThemeImage.icon("css:bi bi-folder"), icon(dossier, Flavor.EXPANDED));
	}

	/** The icon chosen is shown for the closed as well as for the expanded node; a cleared one is none. */
	public void testChosenIcon() {
		ThemeImage lightning = ThemeImage.icon("css:bi bi-lightning");
		TLObject dossier = dossier(lightning);

		assertEquals(lightning, icon(dossier, Flavor.DEFAULT));
		assertEquals(lightning, icon(dossier, Flavor.EXPANDED));

		FilingFixture.change(_user, "dossier -> $dossier.set(`scriniarius:Dossier#icon`, null)", dossier);
		HistoryUtils.updateSessionRevision();
		assertEquals(ThemeImage.icon("css:bi bi-folder"), icon(dossier, Flavor.DEFAULT));
	}

	private static ThemeImage icon(TLObject dossier, Flavor flavor) {
		return MetaResourceProvider.INSTANCE.getImage(dossier, flavor);
	}

	private TLObject dossier(ThemeImage icon) {
		return (TLObject) FilingFixture.change(_user, """
			area -> icon -> {
			  dossier = new(`scriniarius:Dossier`);
			  $dossier.set(`scriniarius:Dossier#area`, $area);
			  $dossier.set(`scriniarius:Dossier#name`, "Electricity");
			  $dossier.set(`scriniarius:Dossier#icon`, $icon);
			  $dossier;
			}""", _area, icon);
	}

	/** The services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestDossierIcon.class);
	}
}
