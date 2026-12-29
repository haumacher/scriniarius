/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.pages;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.contentstream.operator.OperatorName;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.filter.FilterFactory;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.rendering.PageDrawer;
import org.apache.pdfbox.rendering.PageDrawerParameters;

/**
 * Draws the pages of a PDF, within bounds of the memory it takes.
 *
 * <p>
 * The PDF may come from anybody, and a few bytes of it may unpack to gigabytes. PDFBox unpacks a
 * stream into the memory whatever its size. Each one is therefore unpacked here first without
 * keeping the result, and a page that exceeds a bound is not drawn.
 * </p>
 */
public final class PageRenderer extends PDFRenderer {

	/** The most bytes a picture of a page, or everything else on it together, may have unpacked. */
	private static final long MAX_UNPACKED = 128L * 1024 * 1024;

	/** The most points of a picture of a page: more than a sheet of A3 scanned with 600 dpi. */
	private static final long MAX_PIXELS = 80_000_000;

	private static final COSName EMBEDDED_FILE = COSName.getPDFName("FS");

	/** What was unpacked before, e.g. a font all pages use. */
	private final Set<COSBase> _checked = Collections.newSetFromMap(new IdentityHashMap<>());

	private long _unpacked;

	/** When to give up a page, by {@link System#nanoTime()}; <code>null</code> for no limit. */
	private Long _deadline;

	/** Creates a {@link PageRenderer} for the pages of the given PDF. */
	public PageRenderer(PDDocument document) {
		super(document);
		// A large picture is reduced while it is read.
		setSubsamplingAllowed(true);
	}

	/** The page upright as a viewer shows it, its longer side as given. */
	BufferedImage draw(int index, int side) throws IOException {
		PDPage page = document.getPage(index);
		check(page);
		PDRectangle size = page.getCropBox();
		return renderImage(index, side / Math.max(size.getWidth(), size.getHeight()), ImageType.RGB);
	}

	/**
	 * The page upright in shades of gray.
	 *
	 * @param dpi
	 *        The resolution.
	 * @param deadline
	 *        When to give up, by {@link System#nanoTime()}.
	 */
	BufferedImage drawGray(int index, float dpi, long deadline) throws IOException {
		check(document.getPage(index));
		_deadline = Long.valueOf(deadline);
		try {
			return renderImage(index, dpi / 72, ImageType.GRAY);
		} finally {
			_deadline = null;
		}
	}

	/**
	 * Fails if the page exceeds a bound. To be called before anything else unpacks the page, also to read
	 * its text.
	 */
	public void check(PDPage page) throws IOException {
		try {
			check(page.getCOSObject());
		} catch (IOException | RuntimeException ex) {
			// Another page may use the same.
			_checked.clear();
			throw ex;
		}
	}

	/** Unpacks what the page consists of, except for pictures: these are checked when they are drawn. */
	private void check(COSDictionary page) throws IOException {
		_unpacked = 0;
		Deque<COSBase> open = new ArrayDeque<>();
		for (COSName name : List.of(COSName.CONTENTS, COSName.RESOURCES, COSName.ANNOTS)) {
			add(open, name == COSName.RESOURCES ? new PDPage(page).getResources() == null ? null
				: new PDPage(page).getResources().getCOSObject() : page.getDictionaryObject(name));
		}
		while (!open.isEmpty()) {
			COSBase next = open.pop();
			if (next instanceof COSArray array) {
				array.forEach(value -> add(open, value));
			} else if (next instanceof COSDictionary dictionary) {
				COSBase type = dictionary.getDictionaryObject(COSName.TYPE);
				if (COSName.PAGE.equals(type) || COSName.PAGES.equals(type)) {
					// An annotation refers to its page.
					continue;
				}
				if (dictionary instanceof COSStream stream
					&& !COSName.IMAGE.equals(stream.getDictionaryObject(COSName.SUBTYPE))) {
					try (InputStream in = stream.createRawInputStream()) {
						unpack(stream, in);
					}
				}
				for (COSName name : dictionary.keySet()) {
					if (!COSName.PARENT.equals(name) && !EMBEDDED_FILE.equals(name)) {
						add(open, dictionary.getItem(name));
					}
				}
			}
		}
	}

	private void add(Deque<COSBase> open, COSBase value) {
		COSBase object = value instanceof COSObject reference ? reference.getObject() : value;
		if ((object instanceof COSArray || object instanceof COSDictionary) && _checked.add(object)) {
			open.push(object);
		}
	}

	/** Unpacks a stream without keeping the result. */
	private void unpack(COSDictionary stream, InputStream packed) throws IOException {
		List<COSName> filters = filters(stream);
		InputStream in = packed;
		for (int n = 0; n < filters.size(); n++) {
			COSName filter = filters.get(n);
			if (isJpeg(filter)) {
				checkJpeg(in);
				return;
			}
			if (COSName.JPX_DECODE.equals(filter) || COSName.JBIG2_DECODE.equals(filter)) {
				// Not drawn: there is no reader for them.
				return;
			}
			boolean last = n == filters.size() - 1;
			ByteArrayOutputStream out = last ? null : new ByteArrayOutputStream();
			FilterFactory.INSTANCE.getFilter(filter).decode(in, new Bounded(out), stream, n);
			if (!last) {
				in = new ByteArrayInputStream(out.toByteArray());
			}
		}
	}

	/** The size a JPEG has need not be the one the PDF names. */
	private static void checkJpeg(InputStream jpeg) throws IOException {
		try (ImageInputStream in = ImageIO.createImageInputStream(jpeg)) {
			ImageReader reader = ImageIO.getImageReadersByFormatName("jpeg").next();
			try {
				reader.setInput(in);
				checkPixels(reader.getWidth(0), reader.getHeight(0));
			} finally {
				reader.dispose();
			}
		}
	}

	private static void checkPixels(long width, long height) throws IOException {
		if (width * height > MAX_PIXELS) {
			throw new IOException("Picture too large to be drawn: " + width + " x " + height);
		}
	}

	private static List<COSName> filters(COSDictionary stream) {
		COSBase filter = stream.getDictionaryObject(COSName.FILTER, COSName.F);
		List<COSName> result = new ArrayList<>();
		if (filter instanceof COSName name) {
			result.add(name);
		} else if (filter instanceof COSArray array) {
			for (int n = 0; n < array.size(); n++) {
				if (array.getObject(n) instanceof COSName name) {
					result.add(name);
				}
			}
		}
		return result;
	}

	private static boolean isJpeg(COSName filter) {
		return COSName.DCT_DECODE.equals(filter) || COSName.DCT_DECODE_ABBREVIATION.equals(filter);
	}

	private void checkPicture(COSDictionary picture, InputStream packed) throws IOException {
		long before = _unpacked;
		_unpacked = 0;
		try {
			checkPixels(picture.getInt(COSName.WIDTH, COSName.W, 0), picture.getInt(COSName.HEIGHT, COSName.H, 0));
			unpack(picture, packed);
		} finally {
			_unpacked = before;
		}
	}

	private void checkPicture(COSStream picture) throws IOException {
		if (_checked.contains(picture)) {
			return;
		}
		try (InputStream in = picture.createRawInputStream()) {
			checkPicture(picture, in);
		}
		_checked.add(picture);
		for (COSName mask : List.of(COSName.SMASK, COSName.MASK)) {
			if (picture.getDictionaryObject(mask) instanceof COSStream stream) {
				checkPicture(stream);
			}
		}
	}

	@Override
	protected PageDrawer createPageDrawer(PageDrawerParameters parameters) throws IOException {
		PageDrawer result = new PageDrawer(parameters) {
			@Override
			public void drawImage(PDImage image) throws IOException {
				if (image.getCOSObject() instanceof COSStream stream) {
					checkPicture(stream);
				}
				super.drawImage(image);
			}

			@Override
			protected void processOperator(Operator operator, List<COSBase> operands) throws IOException {
				if (_deadline != null) {
					OutOfTime.check(_deadline.longValue());
				}
				if (OperatorName.BEGIN_INLINE_IMAGE.equals(operator.getName()) && operator.getImageData() != null) {
					checkPicture(operator.getImageParameters(), new ByteArrayInputStream(operator.getImageData()));
				}
				super.processOperator(operator, operands);
			}
		};
		result.setAnnotationFilter(getAnnotationsFilter());
		return result;
	}

	/** Counts what is written to it, and fails when it is too much. */
	private final class Bounded extends OutputStream {

		private final OutputStream _out;

		Bounded(OutputStream out) {
			_out = out;
		}

		@Override
		public void write(int value) throws IOException {
			count(1);
			if (_out != null) {
				_out.write(value);
			}
		}

		@Override
		public void write(byte[] data, int offset, int length) throws IOException {
			count(length);
			if (_out != null) {
				_out.write(data, offset, length);
			}
		}

		private void count(int length) throws IOException {
			_unpacked += length;
			if (_unpacked > MAX_UNPACKED) {
				throw new IOException("Page too large to be drawn.");
			}
		}
	}

}
