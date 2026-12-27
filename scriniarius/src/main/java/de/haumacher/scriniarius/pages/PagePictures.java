/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.pages;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.SoftReference;
import java.util.List;

import javax.imageio.ImageIO;

import org.apache.pdfbox.pdmodel.PDDocument;

import com.top_logic.basic.Logger;
import com.top_logic.basic.io.binary.AbstractBinaryData;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.util.error.TopLogicException;

/**
 * Small pictures of the pages of a file.
 *
 * <p>
 * A page is drawn when its picture is asked for, together with those that follow, since the file is
 * opened for it. A dialog that shows only the pages scrolled to therefore opens at once, however many
 * there are. One request draws at a time; the others of the same dialog wait.
 * </p>
 */
final class PagePictures {

	/** The longer side of a picture: about twice what is shown, for screens of a high resolution. */
	private static final int SIDE = 320;

	/** How many pages are drawn with the file opened once. */
	private static final int AHEAD = 8;

	private final BinaryData _file;

	private final byte[][] _pictures;

	/** The file as a PDF; read again when the memory was needed. */
	private SoftReference<byte[]> _pdf;

	PagePictures(BinaryData file) throws IOException {
		_file = file;
		byte[] pdf = new PageFile(file).pdf();
		int count = PageFile.count(pdf);
		if (count > PageFile.MAX_PAGES) {
			throw new TopLogicException(I18NConstants.ERROR_TOO_MANY_PAGES__MAX.fill(PageFile.MAX_PAGES));
		}
		_pdf = new SoftReference<>(pdf);
		_pictures = new byte[count][];
	}

	/** The pictures in the order of the pages. */
	List<BinaryData> all() {
		BinaryData[] result = new BinaryData[_pictures.length];
		for (int n = 0; n < result.length; n++) {
			result[n] = new Picture(this, n, 0);
		}
		return List.of(result);
	}

	private synchronized byte[] get(int index) throws IOException {
		if (_pictures[index] == null) {
			draw(index);
		}
		return _pictures[index];
	}

	private void draw(int first) throws IOException {
		byte[] pdf = _pdf.get();
		if (pdf == null) {
			pdf = new PageFile(_file).pdf();
			_pdf = new SoftReference<>(pdf);
		}
		try (PDDocument document = PageFile.load(pdf)) {
			PageRenderer renderer = new PageRenderer(document);
			for (int n = first; n < Math.min(first + AHEAD, _pictures.length); n++) {
				if (_pictures[n] == null) {
					_pictures[n] = jpeg(draw(renderer, n));
				}
			}
		}
	}

	private BufferedImage draw(PageRenderer renderer, int index) {
		try {
			return framed(renderer.draw(index, SIDE));
		} catch (IOException | RuntimeException ex) {
			// The page can be moved and turned nevertheless.
			Logger.info("Page " + (index + 1) + " of '" + _file.getName() + "' cannot be drawn: " + ex.getMessage(),
				PagePictures.class);
			return framed(unknown());
		}
	}

	/** With a thin line around it: a white page is on a white ground. */
	private static BufferedImage framed(BufferedImage image) {
		Graphics2D graphics = image.createGraphics();
		graphics.setColor(Color.LIGHT_GRAY);
		graphics.drawRect(0, 0, image.getWidth() - 1, image.getHeight() - 1);
		graphics.drawRect(1, 1, image.getWidth() - 3, image.getHeight() - 3);
		graphics.dispose();
		return image;
	}

	/** An empty sheet with a question mark. */
	private static BufferedImage unknown() {
		BufferedImage result = new BufferedImage(SIDE * 7 / 10, SIDE, BufferedImage.TYPE_INT_RGB);
		Graphics2D graphics = result.createGraphics();
		graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		graphics.setColor(Color.WHITE);
		graphics.fillRect(0, 0, result.getWidth(), result.getHeight());
		graphics.setColor(Color.GRAY);
		graphics.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, SIDE / 3));
		int width = graphics.getFontMetrics().stringWidth("?");
		graphics.drawString("?", (result.getWidth() - width) / 2, SIDE * 6 / 10);
		graphics.dispose();
		return result;
	}

	private static byte[] jpeg(BufferedImage image) throws IOException {
		ByteArrayOutputStream result = new ByteArrayOutputStream();
		ImageIO.write(image, "jpeg", result);
		return result.toByteArray();
	}

	/** The picture turned clockwise by the given degrees, in addition to what it is turned already. */
	static BinaryData turned(BinaryData picture, int rotation) {
		if (rotation == 0 || !(picture instanceof Picture original)) {
			return picture;
		}
		return new Picture(original._pictures, original._index, original._rotation + rotation);
	}

	private static byte[] turn(byte[] jpeg, int rotation) throws IOException {
		int quarters = Math.floorMod(rotation / 90, 4);
		if (quarters == 0) {
			return jpeg;
		}
		BufferedImage image = ImageIO.read(new ByteArrayInputStream(jpeg));
		int width = image.getWidth();
		int height = image.getHeight();
		boolean lying = quarters != 2;
		BufferedImage result =
			new BufferedImage(lying ? height : width, lying ? width : height, BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				int color = image.getRGB(x, y);
				switch (quarters) {
					case 1 -> result.setRGB(height - 1 - y, x, color);
					case 2 -> result.setRGB(width - 1 - x, height - 1 - y, color);
					default -> result.setRGB(y, width - 1 - x, color);
				}
			}
		}
		return jpeg(result);
	}

	/** The picture of one page. It is the same as another only if it is that object: to compare the content would draw it. */
	private static final class Picture extends AbstractBinaryData {

		final PagePictures _pictures;

		final int _index;

		final int _rotation;

		Picture(PagePictures pictures, int index, int rotation) {
			_pictures = pictures;
			_index = index;
			_rotation = rotation;
		}

		private byte[] content() throws IOException {
			return turn(_pictures.get(_index), _rotation);
		}

		@Override
		public InputStream getStream() throws IOException {
			return new ByteArrayInputStream(content());
		}

		@Override
		public long getSize() {
			// Not known before it is drawn.
			return -1;
		}

		@Override
		public String getContentType() {
			return "image/jpeg";
		}

		@Override
		public String getName() {
			return (_index + 1) + ".jpg";
		}

		@Override
		public boolean equals(Object other) {
			return this == other;
		}

		@Override
		public int hashCode() {
			return System.identityHashCode(this);
		}
	}

}
