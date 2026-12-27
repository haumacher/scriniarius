/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.office;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.StringReader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Copies an XML document of an office file without its references to anything outside the file.
 *
 * <p>
 * It is parsed and written anew, so that LibreOffice cannot read it in another way than it was
 * checked. A document type and external entities get lost with that.
 * </p>
 *
 * <p>
 * An OpenDocument file names what it loads in attributes, an Office Open XML file in its
 * relationships (<code>*.rels</code>). Links a reader can follow stay: nothing loads them.
 * </p>
 */
class CleanXml extends DefaultHandler {

	/** The file has a password. */
	static class Protected extends SAXException {
		// The type tells all.
	}

	/** The attributes naming something to load, in OpenDocument, VML, SVG and SpreadsheetML. */
	private static final Set<String> ADDRESSES =
		Set.of("href", "althref", "src", "image-data", "url", "sourceFile", "connection-resource", "datasource");

	/** The elements of links to follow, in OpenDocument and SVG. */
	private static final String LINK = "a";

	/** The elements of links to follow in Office Open XML, which name a relationship. */
	private static final Set<String> LINKS = Set.of("hyperlink", "hlinkClick", "hlinkMouseOver", "hlinkHover");

	/** Put in front of the name of a relationship to follow, so that nothing that is loaded can refer to it. */
	private static final String LINK_PREFIX = "link-";

	/** The elements that run something, left out with their content. */
	private static final Set<String> SCRIPTS = Set.of("event-listeners", "event-listener", "script", "applet");

	/** An address with a scheme, one from the root, and one of Windows. */
	private static final Pattern OUTSIDE = Pattern.compile("^([\\p{L}][\\p{L}\\p{N}+.\\-]*:|[/\\\\]).*", Pattern.DOTALL);

	/** An encoded dot, slash, backslash or colon, which no program writes. */
	private static final Pattern ENCODED = Pattern.compile("%(2e|2f|5c|3a|25)", Pattern.CASE_INSENSITIVE);

	private static final Pattern FOLLOWED = Pattern.compile("^(https?|mailto):.*", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

	private static final Pattern INLINE_PICTURE =
		Pattern.compile("^data:image/(png|jpeg|jpg|gif|bmp);.*", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

	/** Characters an address can contain without being changed by them. */
	private static final Pattern IGNORED = Pattern.compile("[\\s\\p{Cntrl}]+");

	private final Writer _out;

	private final boolean _relationships;

	private final Set<String> _leftOut;

	/** How deep the parser is in an element that is left out, 0 outside of it. */
	private int _skipped;

	/** Whether the text of the current element is an address. */
	private boolean _addressText;

	private CleanXml(Writer out, boolean relationships, Set<String> leftOut) {
		_out = out;
		_relationships = relationships;
		_leftOut = leftOut;
	}

	/**
	 * Copies the document.
	 *
	 * @param relationships
	 *        Whether it is one of the lists of relationships in an Office Open XML file.
	 * @param leftOut
	 *        The parts of the file that are not copied.
	 */
	static void copy(InputStream in, OutputStream out, boolean relationships, Set<String> leftOut)
			throws SAXException, IOException {
		Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
		writer.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
		SAXParserFactory factory = SAXParserFactory.newDefaultInstance();
		try {
			// The names are copied as they are, with their prefixes.
			factory.setNamespaceAware(false);
			factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
			factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
			factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
			factory.newSAXParser().parse(in, new CleanXml(writer, relationships, leftOut));
		} catch (ParserConfigurationException ex) {
			throw new IllegalStateException(ex);
		}
		writer.flush();
	}

	@Override
	public InputSource resolveEntity(String publicId, String systemId) {
		return new InputSource(new StringReader(""));
	}

	@Override
	public void fatalError(SAXParseException ex) throws SAXException {
		// Without this, the parser prints it, too.
		throw ex;
	}

	@Override
	public void startElement(String uri, String localName, String name, Attributes attributes) throws SAXException {
		String local = local(name);
		if (local.equals("encryption-data")) {
			throw new Protected();
		}
		if (_skipped > 0 || isLeftOut(local, attributes)) {
			_skipped++;
			return;
		}
		write("<" + name);
		for (int n = 0; n < attributes.getLength(); n++) {
			String attribute = attributes.getQName(n);
			String value = value(local, attribute, attributes.getValue(n), attributes);
			if (value != null) {
				write(" " + attribute + "=\"");
				escape(value, true);
				write("\"");
			}
		}
		write(">");
		_addressText = local.equals("config-item") && attributes.getValue("config:name") != null
			&& attributes.getValue("config:name").toLowerCase(Locale.ROOT).endsWith("url");
	}

	private boolean isLeftOut(String element, Attributes attributes) {
		if (SCRIPTS.contains(element)) {
			return true;
		}
		if (element.equals("file-entry")) {
			return _leftOut.contains(String.valueOf(attributes.getValue("manifest:full-path")));
		}
		if (_relationships && element.equals("Relationship")) {
			return isExternal(attributes) && !isFollowed(attributes);
		}
		return false;
	}

	private static boolean isExternal(Attributes relationship) {
		String mode = relationship.getValue("TargetMode");
		return mode != null && !mode.strip().equals("Internal") || isOutside(relationship.getValue("Target"), true);
	}

	private static boolean isFollowed(Attributes relationship) {
		String type = relationship.getValue("Type");
		String target = relationship.getValue("Target");
		return type != null && type.endsWith("/hyperlink") && target != null
			&& FOLLOWED.matcher(IGNORED.matcher(target).replaceAll("")).matches();
	}

	/** The value of the attribute in the copy, <code>null</code> to leave it out. */
	private String value(String element, String attribute, String value, Attributes all) {
		if (_relationships) {
			return attribute.equals("Id") && isExternal(all) ? LINK_PREFIX + value : value;
		}
		if (attribute.startsWith("xmlns")) {
			return value;
		}
		String local = local(attribute);
		if (LINKS.contains(element) && local.equals("id") && attribute.length() > local.length()) {
			return LINK_PREFIX + value;
		}
		if (!ADDRESSES.contains(local) || !isOutside(value, false)) {
			return value;
		}
		String address = IGNORED.matcher(value).replaceAll("");
		boolean harmless = element.equals(LINK) ? FOLLOWED.matcher(address).matches()
			: INLINE_PICTURE.matcher(address).matches();
		return harmless ? value : null;
	}

	/** Whether the address leads out of the file. */
	private static boolean isOutside(String value, boolean relationship) {
		if (value == null) {
			return false;
		}
		String address = IGNORED.matcher(value).replaceAll("");
		if (address.startsWith("#")) {
			return false;
		}
		// A relationship is relative to its part and names another part of the file: "../media/image1.png",
		// or from the root of the file: "/word/media/image1.png".
		if (relationship) {
			return address.startsWith("//") || address.contains("\\")
				|| !address.startsWith("/") && OUTSIDE.matcher(address).matches();
		}
		return OUTSIDE.matcher(address).matches() || address.contains("..") || ENCODED.matcher(address).find();
	}

	private static String local(String name) {
		return name.substring(name.indexOf(':') + 1);
	}

	@Override
	public void endElement(String uri, String localName, String name) throws SAXException {
		if (_skipped > 0) {
			_skipped--;
			return;
		}
		_addressText = false;
		write("</" + name + ">");
	}

	@Override
	public void characters(char[] text, int start, int length) throws SAXException {
		if (_skipped == 0 && !_addressText) {
			escape(new String(text, start, length), false);
		}
	}

	private void escape(String text, boolean attribute) throws SAXException {
		StringBuilder result = new StringBuilder(text.length() + 16);
		for (int n = 0; n < text.length(); n++) {
			char c = text.charAt(n);
			switch (c) {
				case '&' -> result.append("&amp;");
				case '<' -> result.append("&lt;");
				case '>' -> result.append("&gt;");
				case '"' -> result.append(attribute ? "&quot;" : "\"");
				case '\r' -> result.append("&#13;");
				case '\n' -> result.append(attribute ? "&#10;" : "\n");
				case '\t' -> result.append(attribute ? "&#9;" : "\t");
				default -> result.append(c);
			}
		}
		write(result.toString());
	}

	private void write(String text) throws SAXException {
		try {
			_out.write(text);
		} catch (IOException ex) {
			throw new SAXException(ex);
		}
	}

}
