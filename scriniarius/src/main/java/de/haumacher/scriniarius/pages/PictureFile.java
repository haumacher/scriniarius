/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.pages;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Iterator;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.util.Matrix;

import com.top_logic.util.error.TopLogicException;

/**
 * Makes pages of a PDF from a picture.
 *
 * <p>
 * A page is as large as the picture fits on a sheet of A4, upright or lying as the picture is. A
 * JPEG is taken over as it is; its page stands as a browser shows the picture, which follows the
 * orientation a camera has noted in the EXIF data.
 * </p>
 */
final class PictureFile {

	/** Every picture but a JPEG has to be decoded, which takes up to four bytes a pixel. */
	private static final int MAX_MEGAPIXELS = 50;

	private static final int MEGAPIXEL = 1_000_000;

	private static final byte[] EXIF = "Exif\0\0".getBytes(StandardCharsets.ISO_8859_1);

	private static final int EXIF_ORIENTATION = 0x0112;

	private PictureFile() {
		// Static utility.
	}

	/**
	 * Fails if no pages can be made of the picture.
	 *
	 * @param type
	 *        The content type to name to the user.
	 */
	static void check(byte[] picture, String type) {
		read(picture, type, reader -> {
			if (isJpeg(picture)) {
				reader.getWidth(0);
				return;
			}
			for (int n = 0, cnt = frames(reader); n < cnt; n++) {
				checkSize(reader, n);
			}
		});
	}

	/** Appends the picture to the document: one page, or one for each picture of a TIFF file. */
	static void append(PDDocument document, byte[] picture, String type) {
		read(picture, type, reader -> {
			if (isJpeg(picture)) {
				append(document, JPEGFactory.createFromByteArray(document, picture), orientation(picture));
				return;
			}
			for (int n = 0, cnt = frames(reader); n < cnt; n++) {
				checkSize(reader, n);
				append(document, LosslessFactory.createFromImage(document, reader.read(n)), 1);
			}
		});
	}

	private interface Use {
		void with(ImageReader reader) throws IOException;
	}

	private static void read(byte[] picture, String type, Use use) {
		try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(picture))) {
			Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
			if (!readers.hasNext()) {
				throw new TopLogicException(I18NConstants.ERROR_OTHER_TYPE__TYPE.fill(type));
			}
			ImageReader reader = readers.next();
			try {
				reader.setInput(in);
				use.with(reader);
			} finally {
				reader.dispose();
			}
		} catch (TopLogicException ex) {
			throw ex;
		} catch (IOException | RuntimeException ex) {
			throw new TopLogicException(I18NConstants.ERROR_DAMAGED, ex);
		}
	}

	/** The pictures of a TIFF file are pages, those of a GIF an animation. */
	private static int frames(ImageReader reader) throws IOException {
		if (!"tif".equalsIgnoreCase(reader.getFormatName()) && !"tiff".equalsIgnoreCase(reader.getFormatName())) {
			return 1;
		}
		int result = reader.getNumImages(true);
		if (result > PageFile.MAX_PAGES) {
			throw new TopLogicException(I18NConstants.ERROR_TOO_MANY_PAGES__MAX.fill(PageFile.MAX_PAGES));
		}
		return result;
	}

	private static void checkSize(ImageReader reader, int index) throws IOException {
		long pixels = (long) reader.getWidth(index) * reader.getHeight(index);
		if (pixels > (long) MAX_MEGAPIXELS * MEGAPIXEL) {
			throw new TopLogicException(
				I18NConstants.ERROR_PICTURE_TOO_LARGE__SIZE_MAX.fill(pixels / MEGAPIXEL, MAX_MEGAPIXELS));
		}
	}

	private static void append(PDDocument document, PDImageXObject image, int orientation) throws IOException {
		boolean lying = orientation >= 5;
		float width = lying ? image.getHeight() : image.getWidth();
		float height = lying ? image.getWidth() : image.getHeight();
		float shortSide = PDRectangle.A4.getWidth();
		float longSide = PDRectangle.A4.getHeight();
		float scale = width > height ? Math.min(longSide / width, shortSide / height)
			: Math.min(shortSide / width, longSide / height);
		PDRectangle size = new PDRectangle(width * scale, height * scale);

		PDPage page = new PDPage(size);
		// Otherwise the page would inherit these from the page tree of the document.
		page.setCropBox(size);
		page.setRotation(0);
		document.addPage(page);
		try (PDPageContentStream content = new PDPageContentStream(document, page)) {
			content.transform(Matrix.getScaleInstance(size.getWidth(), size.getHeight()));
			content.drawImage(image, upright(orientation));
		}
	}

	/** Where the unit square of a picture comes to lie in that of the page, by the values of EXIF. */
	private static Matrix upright(int orientation) {
		return switch (orientation) {
			case 2 -> new Matrix(-1, 0, 0, 1, 1, 0);
			case 3 -> new Matrix(-1, 0, 0, -1, 1, 1);
			case 4 -> new Matrix(1, 0, 0, -1, 0, 1);
			case 5 -> new Matrix(0, -1, -1, 0, 1, 1);
			case 6 -> new Matrix(0, -1, 1, 0, 0, 1);
			case 7 -> new Matrix(0, 1, 1, 0, 0, 0);
			case 8 -> new Matrix(0, 1, -1, 0, 1, 0);
			default -> new Matrix();
		};
	}

	private static boolean isJpeg(byte[] picture) {
		return picture.length > 2 && (picture[0] & 0xFF) == 0xFF && (picture[1] & 0xFF) == 0xD8;
	}

	/** The orientation a JPEG names in its EXIF data, from 1 (as it is stored) to 8. */
	static int orientation(byte[] jpeg) {
		ByteBuffer data = ByteBuffer.wrap(jpeg);
		int pos = 2;
		while (pos + 4 <= jpeg.length && (jpeg[pos] & 0xFF) == 0xFF) {
			int marker = jpeg[pos + 1] & 0xFF;
			if (marker == 0xFF) {
				// A fill byte.
				pos++;
				continue;
			}
			int length = data.getShort(pos + 2) & 0xFFFF;
			if (marker == 0xDA || length < 2) {
				// The picture itself begins.
				break;
			}
			int start = pos + 4;
			int end = Math.min(pos + 2 + length, jpeg.length);
			if (marker == 0xE1 && end - start > EXIF.length
				&& Arrays.equals(jpeg, start, start + EXIF.length, EXIF, 0, EXIF.length)) {
				return exifOrientation(data.slice(start + EXIF.length, end - start - EXIF.length));
			}
			pos += 2 + length;
		}
		return 1;
	}

	private static int exifOrientation(ByteBuffer tiff) {
		try {
			tiff.order(tiff.get(0) == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
			int directory = tiff.getInt(4);
			int entries = tiff.getShort(directory) & 0xFFFF;
			for (int n = 0; n < entries; n++) {
				int entry = directory + 2 + 12 * n;
				if ((tiff.getShort(entry) & 0xFFFF) == EXIF_ORIENTATION) {
					int result = tiff.getShort(entry + 8);
					return result >= 1 && result <= 8 ? result : 1;
				}
			}
		} catch (IndexOutOfBoundsException ex) {
			// Damaged EXIF data say nothing.
		}
		return 1;
	}

}
