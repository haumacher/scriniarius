/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.xml;

import java.io.ByteArrayInputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.xml.XMLConstants;
import javax.xml.namespace.QName;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

import de.haumacher.scriniarius.xml.XmlException.Reason;

/**
 * An element of an XML document that comes from others, with what can be asked of it.
 *
 * <p>
 * Such a document does no harm: a document type is refused, no entity is resolved, nothing is loaded, and
 * size, depth and number of the elements are limited.
 * </p>
 *
 * <p>
 * A path names elements from here downwards, <code>Party/PartyName/Name</code>. Where the formats differ,
 * <code>A|B</code> stands for whichever is there. The namespaces are not compared: that of the root tells
 * the format.
 * </p>
 */
public final class XmlElement {

	/** The most bytes of a document. An invoice can contain other files. */
	public static final int MAX_SIZE = 50 * 1024 * 1024;

	private static final int MAX_DEPTH = 50;

	/** The most elements of a document. */
	public static final int MAX_ELEMENTS = 500_000;

	/** The most characters of all texts and attributes. */
	private static final int MAX_TEXT = 20_000_000;

	/** How many bytes tell whether a file begins like an XML document. */
	public static final int HEAD = 1024;

	/** What stands for an element that is not there. */
	private static final XmlElement MISSING = new XmlElement("");

	private final String _name;

	private Map<String, String> _attributes = Map.of();

	private List<XmlElement> _children = List.of();

	private String _text = "";

	private XmlElement(String name) {
		_name = name;
	}

	/**
	 * The name of the root element, <code>null</code> if the content does not begin like an XML document.
	 *
	 * <p>
	 * What follows is not looked at: a document that is damaged there is still told.
	 * </p>
	 */
	public static QName root(byte[] content) {
		if (!beginsLikeXml(content)) {
			return null;
		}
		try {
			XMLStreamReader reader = reader(content);
			try {
				while (reader.hasNext()) {
					if (reader.next() == XMLStreamConstants.START_ELEMENT) {
						return reader.getName();
					}
				}
				return null;
			} finally {
				reader.close();
			}
		} catch (XMLStreamException | RuntimeException ex) {
			// Also thrown for an unknown encoding, or a limit of the parser.
			return null;
		}
	}

	/** Whether the first character is that of a tag, in one of the encodings a parser recognizes. */
	public static boolean beginsLikeXml(byte[] content) {
		String start = new String(content, 0, Math.min(content.length, HEAD), encoding(content));
		return start.replace("\uFEFF", "").stripLeading().startsWith("<");
	}

	private static Charset encoding(byte[] content) {
		if (content.length >= 2) {
			int first = content[0] & 0xFF;
			int second = content[1] & 0xFF;
			if (first == 0xFE && second == 0xFF || first == 0 && second != 0) {
				return StandardCharsets.UTF_16BE;
			}
			if (first == 0xFF && second == 0xFE || first != 0 && second == 0) {
				return StandardCharsets.UTF_16LE;
			}
		}
		return StandardCharsets.UTF_8;
	}

	/**
	 * Reads the document.
	 *
	 * @param skipped
	 *        The names of the elements whose text is not needed, e.g. because it is another file.
	 * @return The root element.
	 */
	public static XmlElement parse(byte[] content, Set<String> skipped) throws XmlException {
		if (content.length > MAX_SIZE) {
			throw new XmlException(Reason.TOO_LARGE);
		}
		try {
			XMLStreamReader reader = reader(content);
			try {
				return parse(reader, skipped);
			} finally {
				reader.close();
			}
		} catch (XmlException ex) {
			throw ex;
		} catch (XMLStreamException | RuntimeException ex) {
			throw new XmlException(Reason.DAMAGED, ex);
		}
	}

	private static XmlElement parse(XMLStreamReader reader, Set<String> skipped) throws XMLStreamException {
		XmlElement result = null;
		List<XmlElement> open = new ArrayList<>();
		StringBuilder text = new StringBuilder();
		int elements = 0;
		long length = 0;
		while (reader.hasNext()) {
			switch (reader.next()) {
				case XMLStreamConstants.DTD:
					throw new XmlException(Reason.DOCUMENT_TYPE);
				case XMLStreamConstants.ENTITY_REFERENCE:
					// Nothing defines it without a document type.
					throw new XmlException(Reason.DAMAGED);
				case XMLStreamConstants.START_ELEMENT:
					if (++elements > MAX_ELEMENTS || open.size() == MAX_DEPTH) {
						throw new XmlException(Reason.TOO_LARGE);
					}
					XmlElement element = new XmlElement(reader.getLocalName());
					length += element.readAttributes(reader);
					if (open.isEmpty()) {
						result = element;
					} else {
						open.get(open.size() - 1).add(element);
					}
					open.add(element);
					// The text between two elements is only what makes the file look nice.
					text.setLength(0);
					break;
				case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA, XMLStreamConstants.SPACE:
					if (!open.isEmpty() && !skipped.contains(open.get(open.size() - 1)._name)) {
						text.append(reader.getTextCharacters(), reader.getTextStart(), reader.getTextLength());
						length += reader.getTextLength();
					}
					break;
				case XMLStreamConstants.END_ELEMENT:
					XmlElement closed = open.remove(open.size() - 1);
					if (closed._children.isEmpty()) {
						closed._text = text.toString().strip();
					}
					text.setLength(0);
					break;
				default:
					break;
			}
			if (length > MAX_TEXT) {
				throw new XmlException(Reason.TOO_LARGE);
			}
		}
		return result;
	}

	private static XMLStreamReader reader(byte[] content) throws XMLStreamException {
		// Not any other parser on the class path, which may have other settings.
		XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
		factory.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, Boolean.TRUE);
		factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
		factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
		factory.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, Boolean.FALSE);
		factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
		factory.setXMLResolver((publicId, systemId, base, namespace) -> new ByteArrayInputStream(new byte[0]));
		factory.setXMLReporter((message, type, information, location) -> {
			// Not to the console.
		});
		return factory.createXMLStreamReader(new ByteArrayInputStream(content));
	}

	private long readAttributes(XMLStreamReader reader) {
		long length = 0;
		int count = reader.getAttributeCount();
		if (count > 0) {
			_attributes = new HashMap<>();
			for (int n = 0; n < count; n++) {
				String value = reader.getAttributeValue(n);
				length += value.length();
				_attributes.put(reader.getAttributeLocalName(n), value);
			}
		}
		return length;
	}

	private void add(XmlElement child) {
		if (_children.isEmpty()) {
			_children = new ArrayList<>(4);
		}
		_children.add(child);
	}

	/** Whether there is such an element. */
	public boolean exists() {
		return this != MISSING;
	}

	/** The first element at the given path; if there is none, one without any content. */
	public XmlElement at(String path) {
		List<XmlElement> all = all(path);
		return all.isEmpty() ? MISSING : all.get(0);
	}

	/** All elements at the given path. */
	public List<XmlElement> all(String path) {
		List<XmlElement> result = List.of(this);
		for (String step : path.split("/")) {
			List<String> names = List.of(step.split("\\|"));
			result = result.stream().flatMap(element -> element._children.stream())
				.filter(child -> names.contains(child._name)).toList();
		}
		return result;
	}

	/** The text of this element, <code>null</code> if there is none. */
	public String text() {
		return _text.isEmpty() ? null : _text;
	}

	/** The first text at the given path, <code>null</code> if there is none. */
	public String text(String path) {
		List<String> texts = texts(path);
		return texts.isEmpty() ? null : texts.get(0);
	}

	/** All texts at the given path. */
	public List<String> texts(String path) {
		return all(path).stream().map(XmlElement::text).filter(text -> text != null).toList();
	}

	/** The value of the attribute, <code>null</code> if there is none. */
	public String attribute(String name) {
		String value = _attributes.get(name);
		return value == null || value.isBlank() ? null : value.strip();
	}

}
