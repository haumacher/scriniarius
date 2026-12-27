/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.DocumentBuilderFactory;

import junit.framework.Test;

import org.w3c.dom.NodeList;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.io.binary.BinaryDataSource;
import com.top_logic.knowledge.wrap.person.Person;

/**
 * The command that exports the documents of a dossier as archive, with the script of its view.
 */
public class TestArchive extends BasicTestCase {

	private static final File VIEW = new File("src/main/webapp/WEB-INF/views/scriniarius/document-list.view.xml");

	private Person _user;

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("archive-test-user");
		FilingFixture.clearArchive();
	}

	/** Files of the same name are counted, each with its own content. */
	public void testSameName() throws Exception {
		assertEquals(List.of("tax.pdf=a", "tax (2).pdf=b", "letter.pdf=c", "tax (3).pdf=d"),
			export("tax.pdf", "tax.pdf", "letter.pdf", "tax.pdf"));
	}

	/** Names that differ only in case are the same file to Windows. */
	public void testNameInOtherCase() throws Exception {
		assertEquals(List.of("Tax.pdf=a", "tax (2).PDF=b"), export("Tax.pdf", "tax.PDF"));
	}

	/** A counted name does not meet the name of another file, whether it comes before or after. */
	public void testCountedNameExists() throws Exception {
		assertEquals(List.of("tax.pdf=a", "tax (3).pdf=b", "Tax (2).pdf=c", "tax (2) (2).pdf=d"),
			export("tax.pdf", "tax.pdf", "Tax (2).pdf", "tax (2).pdf"));
	}

	/** A name without extension, and one that is nothing else. */
	public void testNameWithoutExtension() throws Exception {
		assertEquals(List.of("scan=a", "scan (2)=b", ".pdf=c", ".pdf (2)=d"), export("scan", "scan", ".pdf", ".pdf"));
	}

	/** The archive holds the documents of the dossier and of those below it, each once; one without a file is left out. */
	public void testSubDossiers() throws Exception {
		Object dossier = FilingFixture.change(_user, """
			area -> files -> {
				top = new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, "Taxes");
				sub = new(`scriniarius:Dossier`)..set(`scriniarius:Dossier#area`, $area)..set(`scriniarius:Dossier#name`, "2026")..set(`scriniarius:Dossier#parent`, $top);
				add = name -> file -> dossiers -> new(`scriniarius:Document`)
					..set(`scriniarius:Document#area`, $area)
					..set(`scriniarius:Document#name`, $name)
					..set(`scriniarius:Document#file`, $file)
					..set(`scriniarius:Document#dossiers`, $dossiers);
				$add("a", $files[0], [$top]);
				$add("b", $files[1], [$sub]);
				$add("c", $files[2], [$top, $sub]);
				$add("d", $files[3], []);
				$add("e", null, [$top]);
				$top;
			}""", FilingFixture.area(), files("top.pdf", "sub.pdf", "both.pdf", "other.pdf"));

		List<String> entries = entries("Taxes.zip", FilingFixture.eval(_user, "dossier -> " + script(), dossier));
		assertEquals(3, entries.size());
		assertEquals(Set.of("top.pdf=a", "sub.pdf=b", "both.pdf=c"), Set.copyOf(entries));
	}

	/** A dossier without files gives an empty archive. */
	public void testNoFiles() throws Exception {
		Object dossier = FilingFixture.eval(_user, "new(`scriniarius:Dossier`, transient: true)..set(`scriniarius:Dossier#name`, \"Taxes\")");
		assertEquals(List.of(), entries("Taxes.zip", FilingFixture.eval(_user, "dossier -> " + script(), dossier)));
	}

	/** Files of the given names, whose contents are "a", "b", and so on. */
	private static List<Object> files(String... names) {
		List<Object> files = new ArrayList<>();
		for (String name : names) {
			byte[] content = { (byte) ('a' + files.size()) };
			files.add(BinaryDataFactory.createBinaryData(content, "application/pdf", name));
		}
		return files;
	}

	/** The entries of an archive of files with the given names, in this order. */
	private List<String> export(String... names) throws Exception {
		return entries("Names.zip", FilingFixture.eval(_user,
			"files -> zipArchive(name: \"Names.zip\", entries: scriniariusDistinctNames($files))", files(names)));
	}

	private static List<String> entries(String name, Object result) throws Exception {
		BinaryDataSource archive = (BinaryDataSource) result;
		assertEquals(name, archive.getName());

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		archive.deliverTo(out);
		List<String> entries = new ArrayList<>();
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()))) {
			for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
				entries.add(entry.getName() + "=" + new String(zip.readAllBytes(), StandardCharsets.UTF_8));
			}
		}
		return entries;
	}

	private static String script() throws Exception {
		NodeList functions =
			DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(VIEW).getElementsByTagName("function");
		for (int n = 0; n < functions.getLength(); n++) {
			String script = functions.item(n).getTextContent();
			if (script.contains("zipArchive")) {
				return script;
			}
		}
		throw new AssertionError("No export in " + VIEW);
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestArchive.class);
	}

}
