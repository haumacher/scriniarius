/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.invoice;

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

/**
 * An element of the XML data of an invoice, with what can be asked of it.
 *
 * <p>
 * The data comes from others: a document type is refused, no entity is resolved, nothing is loaded, and
 * size, depth and number of the elements are limited.
 * </p>
 *
 * <p>
 * A path names elements from here downwards, <code>Party/PartyName/Name</code>. Where the formats differ,
 * <code>A|B</code> stands for whichever is there. The namespaces are not compared: that of the root tells
 * the format.
 * </p>
 */
final class InvoiceXml {

	/** The most bytes of the data. An invoice can contain other files. */
	static final int MAX_SIZE = 50 * 1024 * 1024;

	private static final int MAX_DEPTH = 50;

	static final int MAX_ELEMENTS = 500_000;

	/** The most characters of all texts and attributes. */
	private static final int MAX_TEXT = 20_000_000;

	/** How many bytes tell whether a file begins like an XML document. */
	static final int HEAD = 1024;

	/** The elements with the content of another file, which is not needed. */
	private static final Set<String> FILES = Set.of("EmbeddedDocumentBinaryObject", "AttachmentBinaryObject", "IncludedObject");

	/** What stands for an element that is not there. */
	private static final InvoiceXml MISSING = new InvoiceXml("");

	private final String _name;

	private Map<String, String> _attributes = Map.of();

	private List<InvoiceXml> _children = List.of();

	private String _text = "";

	private InvoiceXml(String name) {
		_name = name;
	}

	/**
	 * The name of the root element, <code>null</code> if the content does not begin like an XML document.
	 *
	 * <p>
	 * What follows is not looked at: a document that is damaged there is still told.
	 * </p>
	 */
	static QName root(byte[] content) {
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
	static boolean beginsLikeXml(byte[] content) {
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
	 * @return The root element.
	 */
	static InvoiceXml parse(byte[] content) throws InvoiceException {
		if (content.length > MAX_SIZE) {
			throw new InvoiceException(I18NConstants.ERROR_TOO_LARGE);
		}
		try {
			XMLStreamReader reader = reader(content);
			try {
				return parse(reader);
			} finally {
				reader.close();
			}
		} catch (InvoiceException ex) {
			throw ex;
		} catch (XMLStreamException | RuntimeException ex) {
			throw new InvoiceException(I18NConstants.ERROR_DAMAGED, ex);
		}
	}

	private static InvoiceXml parse(XMLStreamReader reader) throws XMLStreamException {
		InvoiceXml result = null;
		List<InvoiceXml> open = new ArrayList<>();
		StringBuilder text = new StringBuilder();
		int elements = 0;
		long length = 0;
		while (reader.hasNext()) {
			switch (reader.next()) {
				case XMLStreamConstants.DTD:
					throw new InvoiceException(I18NConstants.ERROR_DOCUMENT_TYPE);
				case XMLStreamConstants.ENTITY_REFERENCE:
					// Nothing defines it without a document type.
					throw new InvoiceException(I18NConstants.ERROR_DAMAGED);
				case XMLStreamConstants.START_ELEMENT:
					if (++elements > MAX_ELEMENTS || open.size() == MAX_DEPTH) {
						throw new InvoiceException(I18NConstants.ERROR_TOO_LARGE);
					}
					InvoiceXml element = new InvoiceXml(reader.getLocalName());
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
					if (!open.isEmpty() && !FILES.contains(open.get(open.size() - 1)._name)) {
						text.append(reader.getTextCharacters(), reader.getTextStart(), reader.getTextLength());
						length += reader.getTextLength();
					}
					break;
				case XMLStreamConstants.END_ELEMENT:
					InvoiceXml closed = open.remove(open.size() - 1);
					if (closed._children.isEmpty()) {
						closed._text = text.toString().strip();
					}
					text.setLength(0);
					break;
				default:
					break;
			}
			if (length > MAX_TEXT) {
				throw new InvoiceException(I18NConstants.ERROR_TOO_LARGE);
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

	private void add(InvoiceXml child) {
		if (_children.isEmpty()) {
			_children = new ArrayList<>(4);
		}
		_children.add(child);
	}

	/** Whether there is such an element. */
	boolean exists() {
		return this != MISSING;
	}

	/** The first element at the given path; if there is none, one without any content. */
	InvoiceXml at(String path) {
		List<InvoiceXml> all = all(path);
		return all.isEmpty() ? MISSING : all.get(0);
	}

	/** All elements at the given path. */
	List<InvoiceXml> all(String path) {
		List<InvoiceXml> result = List.of(this);
		for (String step : path.split("/")) {
			List<String> names = List.of(step.split("\\|"));
			result = result.stream().flatMap(element -> element._children.stream())
				.filter(child -> names.contains(child._name)).toList();
		}
		return result;
	}

	/** The text of this element, <code>null</code> if there is none. */
	String text() {
		return _text.isEmpty() ? null : _text;
	}

	/** The first text at the given path, <code>null</code> if there is none. */
	String text(String path) {
		List<String> texts = texts(path);
		return texts.isEmpty() ? null : texts.get(0);
	}

	/** All texts at the given path. */
	List<String> texts(String path) {
		return all(path).stream().map(InvoiceXml::text).filter(text -> text != null).toList();
	}

	/** The value of the attribute, <code>null</code> if there is none. */
	String attribute(String name) {
		String value = _attributes.get(name);
		return value == null || value.isBlank() ? null : value.strip();
	}

}
