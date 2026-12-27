/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;

import com.top_logic.base.services.simpleajax.HTMLFragment;
import com.top_logic.basic.config.DefaultInstantiationContext;
import com.top_logic.basic.io.FileUtilities;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.xml.TagWriter;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.basic.DefaultDisplayContext;
import com.top_logic.layout.react.DefaultReactContext;
import com.top_logic.layout.react.control.ErrorSink;
import com.top_logic.layout.react.servlet.SSEUpdateQueue;
import com.top_logic.layout.react.window.ReactWindowRegistry;
import com.top_logic.layout.view.DefaultViewContext;
import com.top_logic.layout.view.ViewContext;
import com.top_logic.layout.view.ViewLoader;
import com.top_logic.layout.view.channel.DefaultViewChannel;
import com.top_logic.layout.view.channel.ViewChannel;
import com.top_logic.layout.view.command.UploadCommand;
import com.top_logic.layout.view.command.ViewCommand;
import com.top_logic.layout.view.command.ViewCommandModel;
import com.top_logic.layout.view.command.ViewExecutabilityRules;
import com.top_logic.layout.view.command.ViewUploadCommandModel;
import com.top_logic.model.TLObject;
import com.top_logic.util.TLContextManager;

import de.haumacher.scriniarius.invoice.InvoiceSamples;
import de.haumacher.scriniarius.office.OfficeSamples;

/**
 * The command <i>Upload</i> above the list of documents, run as its view configures it.
 */
public class TestUpload extends BasicTestCase {

	private static final String PDF = "application/pdf";

	private static final String WORD = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

	private static final String REFUSED = FilingFixture.REFUSED;

	private static final String TITLE = "$d.get(`scriniarius:Document#name`)";

	private static final String DOSSIERS =
		"$d.get(`scriniarius:Document#dossiers`).map(x -> $x.get(`scriniarius:Dossier#name`)).join(\", \")";

	private Person _user;

	private Locale _language = Locale.ENGLISH;

	/** What the user was told, one entry for each message. */
	private final List<String> _errors = new ArrayList<>();

	private final ViewChannel _selection = new DefaultViewChannel("selection");

	@Override
	protected void setUp() throws Exception {
		super.setUp();
		_user = FilingFixture.account("upload-test-user");
		HistoryUtils.updateSessionRevision();
		FilingFixture.clearArchive();
	}

	/** A PDF and an image become pending documents of the user, called like the file without its extension. */
	public void testUpload() throws Exception {
		upload(null, file("invoice.pdf", PDF, "One"), file("Photo 1.2.JPG", "image/jpeg", "Two"));

		assertEquals(List.of(), _errors);
		assertEquals(List.of("Photo 1.2", "invoice"), documents(TITLE));
		assertEquals(List.of(_user, _user), documents("$d.get(`scriniarius:Document#owner`)"));
		assertEquals(List.of("", ""), documents(DOSSIERS));
		assertEquals(List.of(Boolean.TRUE, Boolean.TRUE),
			documents("$d.get(`scriniarius:Document#filingState`) == `scriniarius:FilingState#pending`"));
		assertEquals("The last one is shown.", "Photo 1.2", ((TLObject) _selection.get()).tValueByName("name"));
	}

	/** Office and text files are accepted by the file dialog and kept as they are, whatever the browser says of them. */
	public void testOfficeFiles() throws Exception {
		Path directory = Files.createTempDirectory("test-upload-office");
		OfficeSamples.configure(OfficeSamples.program(directory, FilingFixture.pdf("Converted")).toString(), 60_000);
		try {
			String accepted = command().getAccept();
			for (String extension : OfficeSamples.EXTENSIONS) {
				assertTrue(extension, List.of(accepted.split(",")).contains("." + extension));
				upload(null, BinaryDataFactory.createBinaryData(OfficeSamples.file(extension, "Zebra"), "", extension + "." + extension));
			}
			assertEquals(List.of(), _errors);
			assertEquals(OfficeSamples.EXTENSIONS.stream().sorted().toList(), documents(TITLE));
		} finally {
			OfficeSamples.configureDefault();
			FileUtilities.deleteR(directory.toFile());
		}
	}

	/** An XRechnung is accepted by the file dialog, whatever the browser says of it. */
	public void testElectronicInvoice() throws Exception {
		assertTrue(List.of(command().getAccept().split(",")).contains(".xml"));
		upload(null, file("bill.xml", "text/xml", InvoiceSamples.text(InvoiceSamples.UBL)),
			file("other.xml", "text/xml", "<note/>"));

		assertError("other.xml", REFUSED);
		assertEquals(List.of("bill"), documents(TITLE));
	}

	/** In the selected dossier the document stays. */
	public void testUploadToDossier() throws Exception {
		upload(dossier("Letters"), file("letter.pdf", PDF, "One"));

		assertEquals(List.of(), _errors);
		assertEquals(List.of("Letters"), documents(DOSSIERS));
	}

	/** What only looks like a Word file is refused, and does not keep the others out. */
	public void testOtherTypes() throws Exception {
		upload(null, file("a.pdf", PDF, "One"), file("note.docx", WORD, "Two"), file("c.pdf", PDF, "Three"));

		assertError("note.docx", REFUSED);
		assertEquals(List.of("a", "c"), documents(TITLE));

		_errors.clear();
		upload(null, file("xrechnung.xml", "application/xml", "Four"));
		assertError("xrechnung.xml", REFUSED);
		assertEquals(List.of("a", "c"), documents(TITLE));
	}

	/** The refusal in German. */
	public void testOtherTypeInGerman() throws Exception {
		_language = Locale.GERMAN;
		upload(null, file("note.docx", WORD, "One"));

		assertError("note.docx", "Das Archiv nimmt nur PDF-Dateien, Bilder, Dateien von Word, Excel und PowerPoint (.docx, .xlsx, .pptx), "
			+ "von OpenDocument (.odt, .ods, .odp), Textdateien (.txt) und elektronische Rechnungen (XRechnung, .xml).");
	}

	/** A file the area has is reported with its document, which does not get the selected dossier. */
	public void testSameFileAgain() throws Exception {
		TLObject dossier = dossier("Letters");
		upload(null, file("letter.pdf", PDF, "One"));
		_selection.set(null);

		upload(dossier, file("copy.pdf", PDF, "One"));

		assertError("copy.pdf", "already has this file: letter");
		assertEquals(List.of("letter"), documents(TITLE));
		assertEquals(List.of(""), documents(DOSSIERS));
		assertNull(_selection.get());
	}

	/** The same file twice in one upload is one document. */
	public void testSameFileTwice() throws Exception {
		upload(null, file("a.pdf", PDF, "One"), file("b.pdf", PDF, "One"));

		assertError("b.pdf", "already has this file: a");
		assertEquals(List.of("a"), documents(TITLE));
	}

	private void assertError(String file, String reason) {
		assertEquals(_errors.toString(), 1, _errors.size());
		String error = _errors.get(0);
		assertTrue(error, error.contains(file));
		assertTrue(error, error.contains(reason));
	}

	/** Uploads files in one go, as the button of the command does. */
	private void upload(TLObject dossier, BinaryData... files) throws Exception {
		UploadCommand.Config config = command();
		TLObject area = FilingFixture.area();
		TLContextManager.inPersonContext(_user, () -> {
			ThreadContext.getThreadContext().setCurrentLocale(_language);
			ViewContext context = new DefaultViewContext(new DefaultReactContext("", "upload-test", new SSEUpdateQueue(),
				new ReactWindowRegistry("upload-test"))).withErrorSink(new Messages());
			context.registerChannel("area", channel("area", area));
			context.registerChannel("dossier", channel("dossier", dossier));
			context.registerChannel("selection", _selection);

			DefaultInstantiationContext problems = new DefaultInstantiationContext(TestUpload.class);
			ViewCommand command = problems.getInstance(config);
			problems.checkErrors();
			ViewUploadCommandModel model = (ViewUploadCommandModel) ViewCommandModel.create(context, command, config,
				config.getAs(), ViewExecutabilityRules.build(config, config.getAs(), context));
			model.uploadFiles(context, Arrays.asList(files));
			return null;
		});
		HistoryUtils.updateSessionRevision();
	}

	private static UploadCommand.Config command() throws Exception {
		List<UploadCommand.Config> commands = TestChatDock.find(
			ViewLoader.loadConfig(ViewLoader.VIEW_BASE_PATH + "scriniarius/document-list.view.xml"), UploadCommand.Config.class);
		assertEquals(1, commands.size());
		return commands.get(0);
	}

	private static ViewChannel channel(String name, Object value) {
		ViewChannel result = new DefaultViewChannel(name);
		result.set(value);
		return result;
	}

	private static BinaryData file(String name, String type, String content) {
		return BinaryDataFactory.createBinaryData(content.getBytes(StandardCharsets.UTF_8), type, name);
	}

	private static TLObject dossier(String name) {
		FilingFixture.dossiers(List.of(name));
		HistoryUtils.updateSessionRevision();
		return (TLObject) FilingFixture.eval(FilingFixture.root(),
			"name -> all(`scriniarius:Dossier`).filter(d -> $d.get(`scriniarius:Dossier#name`) == $name).singleElement()", name);
	}

	/** A value of each document, in the order of the titles. */
	private static List<?> documents(String value) {
		HistoryUtils.updateSessionRevision();
		return (List<?>) FilingFixture.eval(FilingFixture.root(),
			"all(`scriniarius:Document`).toList().sort((d -> $d.get(`scriniarius:Document#name`)).comparator()).map(d -> " + value + ")");
	}

	/** Takes the messages for the user. */
	private class Messages implements ErrorSink {
		@Override
		public void showError(HTMLFragment content) {
			StringWriter text = new StringWriter();
			try (TagWriter out = new TagWriter(text)) {
				content.write(DefaultDisplayContext.getDisplayContext(), out);
			} catch (IOException ex) {
				throw new UncheckedIOException(ex);
			}
			_errors.add(text.toString());
		}

		@Override
		public void showWarning(HTMLFragment content) {
			throw new AssertionError("Unexpected warning.");
		}

		@Override
		public void showInfo(HTMLFragment content) {
			throw new AssertionError("Unexpected message.");
		}
	}

	/** The tests on the services of the filing. */
	public static Test suite() {
		return FilingFixture.suite(TestUpload.class);
	}
}
