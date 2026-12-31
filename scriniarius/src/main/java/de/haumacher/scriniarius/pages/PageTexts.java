/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.pages;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.StringWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.contentstream.operator.OperatorName;
import org.apache.pdfbox.contentstream.operator.state.EmptyGraphicsStackException;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageTree;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.pdfbox.util.Matrix;
import org.apache.pdfbox.util.Vector;

import com.top_logic.ai.core.pdf.PdfDocuments;
import com.top_logic.ai.core.pdf.PdfException;
import com.top_logic.basic.Logger;
import com.top_logic.util.error.TopLogicException;

/**
 * The text a PDF contains, and the pages that contain none, e.g. scanned ones. A picture counts as a
 * PDF made of it.
 *
 * <p>
 * The file may come from anybody. The number of its pages, the length of its text and the time spent
 * on it are limited; what is beyond is left out. A page that cannot be read counts as one without
 * text.
 * </p>
 */
public final class PageTexts implements AutoCloseable {

	/** The most pages that are looked at. */
	private static final int MAX_PAGES = 5000;

	/** The most characters of a file, about 400 pages of a book. */
	private static final int MAX_TEXT = 1_000_000;

	/** The most characters of a page, each of which takes memory with its position. */
	private static final int MAX_PAGE_TEXT = 200_000;

	/** How long the text of a file may take. */
	private static final long MAX_NANOS = TimeUnit.MINUTES.toNanos(2);

	/** How long the text of a single page may take: a few bytes can make a page of endless content. */
	private static final long MAX_PAGE_NANOS = TimeUnit.SECONDS.toNanos(10);

	/**
	 * A page with a picture and fewer letters and digits is a scan with a stamp, a page number or the like.
	 * So is a file with such a page and fewer letters on all others.
	 */
	private static final int FEW_LETTERS = 50;

	/** Resolution of the pages that are drawn: text of 6 points is recognized as well as with more. */
	private static final float DPI = 200;

	/** The most points of a page that is drawn, about a sheet of A2 with {@link #DPI}. */
	private static final float MAX_PIXELS = 16_000_000;

	/** The most points a side of a page has that is drawn. */
	private static final float MAX_SIDE = 20_000;

	/**
	 * What was found in a file.
	 *
	 * @param text
	 *        The text the file contains, <code>null</code> if there is none.
	 * @param withoutText
	 *        The pages whose text only a program can recognize, counted from 0.
	 * @param ownText
	 *        Whether the file has text of its own, all of which was read. Pages that are only a picture or
	 *        empty do not matter beside one with text. Not so if all pages are scans, also with text a
	 *        scanner has recognized, or if the text of a page cannot be read completely.
	 */
	public record Found(String text, List<Integer> withoutText, boolean ownText) {
		// Pure data.
	}

	private final PDDocument _document;

	private final PageRenderer _renderer;

	private PageTexts(PDDocument document) {
		_document = document;
		_renderer = new PageRenderer(document);
	}

	/**
	 * Opens a file.
	 *
	 * @param contentType
	 *        Its content type.
	 * @throws IOException
	 *         If it is neither a PDF nor a picture, is damaged, or asks for a password.
	 */
	public static PageTexts open(String contentType, byte[] content) throws IOException {
		String type = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
		try {
			if (PdfDocuments.isPdf(type, content)) {
				return new PageTexts(PdfDocuments.load(content));
			}
			PDDocument document = new PDDocument();
			try {
				PictureFile.append(document, content, type);
			} catch (RuntimeException | Error ex) {
				document.close();
				throw ex;
			}
			return new PageTexts(document);
		} catch (PdfException | TopLogicException | StackOverflowError ex) {
			throw new IOException("Not readable: " + ex.getMessage(), ex);
		} catch (IOException ex) {
			throw ex;
		} catch (RuntimeException ex) {
			// PDFBox is not prepared for every damage.
			throw new IOException("Damaged.", ex);
		}
	}

	/** What the file contains. */
	public Found find() throws IOException {
		return find(MAX_PAGE_NANOS);
	}

	Found find(long pageNanos) throws IOException {
		Stripper stripper = new Stripper(System.nanoTime() + MAX_NANOS, pageNanos);
		try {
			stripper.writeText(_document, Writer.nullWriter());
		} catch (RuntimeException | StackOverflowError ex) {
			throw new IOException("Damaged.", ex);
		}
		String text = clean(stripper._text.toString());
		return new Found(text.isEmpty() ? null : text, stripper._withoutText, stripper.hasOwnText());
	}

	/**
	 * Draws a page to have its text recognized.
	 *
	 * @param index
	 *        The page, counted from 0.
	 * @param timeLimit
	 *        After how many milliseconds to give up.
	 */
	public BufferedImage draw(int index, long timeLimit) throws IOException {
		try {
			return _renderer.drawGray(index, dpi(index), System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeLimit));
		} catch (RuntimeException | StackOverflowError ex) {
			throw new IOException("The page cannot be drawn.", ex);
		}
	}

	/** The resolution {@link #draw(int, long)} uses for the page, lower for a very large one. */
	public float dpi(int index) {
		PDRectangle size = _document.getPage(index).getCropBox();
		double inches = (double) size.getWidth() * size.getHeight() / (72 * 72);
		double longSide = Math.max(size.getWidth(), size.getHeight()) / 72;
		return (float) Math.min(DPI, Math.min(Math.sqrt(MAX_PIXELS / inches), MAX_SIDE / longSide));
	}

	/**
	 * A text without the characters a database or the search has no use for, e.g. those of a font that
	 * does not say what its signs mean.
	 */
	public static String clean(String text) {
		StringBuilder result = new StringBuilder(text.length());
		text.codePoints()
			.filter(c -> c == '\n' || c == '\t' || !Character.isISOControl(c) && Character.getType(c) != Character.SURROGATE
				&& Character.getType(c) != Character.PRIVATE_USE && Character.isDefined(c))
			.forEach(result::appendCodePoint);
		return result.toString().strip();
	}

	@Override
	public void close() throws IOException {
		_document.close();
	}

	private final class Stripper extends PDFTextStripper {

		private final StringBuilder _text = new StringBuilder();

		private final List<Integer> _withoutText = new ArrayList<>();

		/** Whether all text was read. */
		private boolean _complete;

		/** The visible letters of the pages that have text of their own. */
		private long _ownLetters;

		/** Whether a page has a picture. */
		private boolean _pictures;

		private final long _deadline;

		private final long _pageNanos;

		private long _pageDeadline;

		private int _letters;

		/** Letters that are not drawn: a scanner stores the text it has recognized that way. */
		private int _invisible;

		/** Signs of which the font does not say what they mean. A few, such as those of a list, are no loss. */
		private int _unknown;

		private int _characters;

		/** Letters that do not lie as the page does. */
		private int _turned;

		private int _rotation;

		private boolean _picture;

		Stripper(long deadline, long pageNanos) throws IOException {
			_deadline = deadline;
			_pageNanos = pageNanos;
		}

		boolean hasOwnText() {
			return _complete && _ownLetters > 0 && (_ownLetters >= FEW_LETTERS || !_pictures);
		}

		@Override
		protected void processPages(PDPageTree pages) throws IOException {
			int all = _document.getNumberOfPages();
			_complete = all > 0 && all <= MAX_PAGES;
			for (int n = 0, cnt = Math.min(MAX_PAGES, all); n < cnt; n++) {
				if (Thread.currentThread().isInterrupted()) {
					throw new InterruptedIOException();
				}
				if (System.nanoTime() - _deadline > 0 || _text.length() >= MAX_TEXT) {
					Logger.info("The text of a file is taken up to page " + n + " of " + cnt + " only.", PageTexts.class);
					_complete = false;
					return;
				}
				process(n);
			}
		}

		private void process(int index) {
			_pageDeadline = System.nanoTime() + _pageNanos;
			StringWriter text = begin(false);
			try {
				PDPage page = _document.getPage(index);
				if (!page.hasContents()) {
					return;
				}
				_renderer.check(page);
				_rotation = page.getRotation();
				processPage(page);
				if (_turned > _letters / 2) {
					// Otherwise each letter would be a line of its own. The other pages keep the order of their
					// content, which does not mix up columns.
					text = begin(true);
					processPage(page);
				}
			} catch (IOException | RuntimeException | StackOverflowError ex) {
				Logger.info("The text of page " + (index + 1) + " of a file cannot be read: " + ex, PageTexts.class);
				_complete = false;
			}
			int visible = _letters - _invisible;
			if (_unknown > visible / 10 || text.getBuffer().length() > MAX_TEXT - _text.length()) {
				_complete = false;
			}
			if (visible >= _invisible && (visible >= FEW_LETTERS || !_picture)) {
				_ownLetters += visible;
			}
			_pictures |= _picture;
			if (_letters == 0 || _letters < FEW_LETTERS && _picture) {
				_withoutText.add(Integer.valueOf(index));
			}
			if (_letters > 0) {
				_text.append(text.getBuffer(), 0, Math.min(text.getBuffer().length(), MAX_TEXT - _text.length()));
				_text.append('\n');
			}
		}

		private StringWriter begin(boolean sort) {
			StringWriter result = new StringWriter();
			output = result;
			setSortByPosition(sort);
			_letters = 0;
			_invisible = 0;
			_unknown = 0;
			_characters = 0;
			_turned = 0;
			_picture = false;
			return result;
		}

		@Override
		protected void processOperator(Operator operator, List<COSBase> operands) throws IOException {
			OutOfTime.check(_pageDeadline);
			String name = operator.getName();
			if (OperatorName.BEGIN_INLINE_IMAGE.equals(name) || OperatorName.DRAW_OBJECT.equals(name) && !operands.isEmpty()
				&& operands.get(0) instanceof COSName object && getResources().isImageXObject(object)) {
				_picture = true;
			}
			super.processOperator(operator, operands);
		}

		@Override
		protected void operatorException(Operator operator, List<COSBase> operands, IOException ex) throws IOException {
			if (!(ex instanceof EmptyGraphicsStackException)) {
				// PDFBox leaves out some operators that fail, and with them the text they have.
				_complete = false;
			}
			super.operatorException(operator, operands, ex);
		}

		@Override
		protected void showGlyph(Matrix matrix, PDFont font, int code, Vector displacement) throws IOException {
			// PDFBox leaves out a sign without a meaning, or takes it for one of the private use area.
			String meaning = font.toUnicode(code);
			if (meaning == null || meaning.codePoints().allMatch(c -> Character.getType(c) == Character.PRIVATE_USE)) {
				_unknown++;
			}
			super.showGlyph(matrix, font, code, displacement);
		}

		@Override
		protected void processTextPosition(TextPosition text) {
			String unicode = text.getUnicode();
			if (unicode == null || _characters >= MAX_PAGE_TEXT) {
				_complete = false;
				return;
			}
			_characters += unicode.length();
			int letters = (int) unicode.codePoints().filter(Character::isLetterOrDigit).count();
			_letters += letters;
			if (getGraphicsState().getTextState().getRenderingMode() == RenderingMode.NEITHER) {
				_invisible += letters;
			}
			if (text.getDir() != _rotation) {
				_turned += letters;
			}
			super.processTextPosition(text);
		}
	}

}
