/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.apache.pdfbox.pdmodel.PDDocument;

import com.top_logic.ai.core.pdf.PdfDocuments;
import com.top_logic.ai.core.pdf.PdfException;

import de.haumacher.scriniarius.pages.PageRenderer;

/**
 * The text runs of the pages of a PDF, each page read when it is asked for and only once.
 *
 * <p>
 * The PDF may come from anybody: the number of its pages, what a page unpacks to, its characters and the
 * time are limited. Other than the text for the search, the text for a parser is complete or there is
 * none: a statement without its last pages would be read wrongly.
 * </p>
 */
final class PdfPages implements AutoCloseable {

	/**
	 * The most pages of a document. A yearly statement of a busy account has some dozens; a book need not be
	 * read to know that it comes from no bank.
	 */
	static final int MAX_PAGES = 200;

	/**
	 * How long the pages of a document may take altogether. The 200 pages take about a second; the documents
	 * behind it wait meanwhile.
	 */
	private static final long MAX_NANOS = TimeUnit.SECONDS.toNanos(60);

	/** How long a single page may take: a few bytes can make a page of endless content. */
	private static final long MAX_PAGE_NANOS = TimeUnit.SECONDS.toNanos(10);

	private final PDDocument _document;

	private final PageRenderer _limits;

	private final int _count;

	private final long _deadline = System.nanoTime() + MAX_NANOS;

	private final List<PageText> _pages = new ArrayList<>();

	private PdfPages(PDDocument document) throws IOException {
		_document = document;
		_limits = new PageRenderer(document);
		_count = document.getNumberOfPages();
		if (_count > MAX_PAGES) {
			throw new IOException("It has " + _count + " pages, more than " + MAX_PAGES + ".");
		}
	}

	/**
	 * Opens a PDF.
	 *
	 * @throws IOException
	 *         If it is damaged, asks for a password or has too many pages.
	 */
	static PdfPages open(byte[] pdf) throws IOException {
		PDDocument document = null;
		try {
			document = PdfDocuments.load(pdf);
			PdfPages result = new PdfPages(document);
			document = null;
			return result;
		} catch (PdfException | RuntimeException | StackOverflowError ex) {
			// PDFBox is not prepared for every damage.
			throw new IOException(ex.getMessage() == null ? ex.toString() : ex.getMessage(), ex);
		} finally {
			if (document != null) {
				document.close();
			}
		}
	}

	/** The number of pages. */
	int count() {
		return _count;
	}

	/**
	 * The first pages.
	 *
	 * @param limit
	 *        How many at most.
	 * @throws IOException
	 *         If one of them cannot be read, or exceeds a limit.
	 */
	List<PageText> first(int limit) throws IOException {
		int needed = Math.min(limit, _count);
		while (_pages.size() < needed) {
			int index = _pages.size();
			try {
				_limits.check(_document.getPage(index));
				long pageDeadline = System.nanoTime() + MAX_PAGE_NANOS;
				_pages.add(PageText.of(_document, index, pageDeadline - _deadline > 0 ? _deadline : pageDeadline));
			} catch (IOException | RuntimeException | StackOverflowError ex) {
				throw new IOException("Page " + (index + 1) + " cannot be read: " + ex.getMessage(), ex);
			}
		}
		return List.copyOf(_pages.subList(0, needed));
	}

	/** All pages, see {@link #first(int)}. */
	List<PageText> all() throws IOException {
		return first(_count);
	}

	@Override
	public void close() throws IOException {
		_document.close();
	}
}
