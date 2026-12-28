/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.io.HashingInputStream;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.basic.io.binary.BinaryDataSource;
import com.top_logic.basic.io.binary.BinaryDataSourceProxy;
import com.top_logic.basic.io.blob.BlobBinaryData;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.SideEffectFree;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;

/**
 * TL-Script functions for the files of documents.
 */
@ScriptPrefix("scriniarius")
public class FileFunctions extends TLScriptFunctions {

	/** The extension of a file name, as the file access (WebDAV) sees it. */
	private static final Pattern EXTENSION = Pattern.compile("(?<=.)\\.[A-Za-z0-9]{1,16}$");

	/**
	 * Whether the application can read a file: a PDF file, an image in one of the formats JPEG, PNG, GIF,
	 * TIFF, WebP, HEIC and BMP, an office or text file (<code>scriniariusIsOfficeFile</code>), or an
	 * electronic invoice in XML (<code>invoiceIsXml</code>).
	 *
	 * <p>
	 * The content has to be what the file claims to be. This function alone decides what is given to the
	 * language model. Any other file is stored as it is.
	 * </p>
	 *
	 * @param file
	 *        The file.
	 */
	@Label("Whether a file can be read")
	@SideEffectFree
	public static boolean isReadable(@Mandatory BinaryData file) {
		return ReadableFiles.isReadable(file);
	}

	/**
	 * A file as it becomes the file of a document: a PDF file or an image that states no type or another one
	 * gets the content type it really has, and the extension of that type if its name has none. Its content
	 * stays, and every other file stays as it is.
	 *
	 * @param file
	 *        The file.
	 */
	@Label("File with the content type it has")
	@SideEffectFree
	public static BinaryData storedFile(@Mandatory BinaryData file) throws IOException {
		String type = ReadableFiles.displayType(file);
		if (type == null) {
			return file;
		}
		String name = file.getName();
		boolean named = name == null || EXTENSION.matcher(name).find();
		if (named && ReadableFiles.isStated(file, type)) {
			return file;
		}
		try (InputStream in = file.getStream()) {
			return BinaryDataFactory.createBinaryData(in.readAllBytes(), type,
				named ? name : name + ReadableFiles.extension(type));
		}
	}

	/**
	 * Whether a file has no content.
	 *
	 * @param file
	 *        The file.
	 */
	@Label("Whether a file is empty")
	@SideEffectFree
	public static boolean isEmptyFile(@Mandatory BinaryData file) throws IOException {
		try (InputStream in = file.getStream()) {
			return in.read() < 0;
		}
	}

	/**
	 * The SHA-256 hash of the content of a file: a text no other file has, not even one of the same size.
	 * A file that is stored outside of the database is not read for it.
	 *
	 * @param file
	 *        The file.
	 */
	@Label("Hash of a file")
	@SideEffectFree
	public static String fileHash(@Mandatory BinaryData file) throws IOException {
		if (file instanceof BlobBinaryData stored) {
			return stored.getHash();
		}
		try (HashingInputStream in = HashingInputStream.sha256(file.getStream())) {
			in.transferTo(OutputStream.nullOutputStream());
			return in.getHash();
		}
	}

	/**
	 * The given files with names that differ, to be put into one folder or archive.
	 *
	 * <p>
	 * Of several files of the same name the first keeps it, the others are counted:
	 * <code>tax.pdf</code>, <code>tax (2).pdf</code>. Names that differ only in case are the same, as
	 * they are to Windows and macOS. A counted name is never the name of another given file.
	 * </p>
	 *
	 * @param files
	 *        The files, in the order in which they get their names.
	 * @return The files in the same order.
	 */
	@Label("Files with distinct names")
	public static List<BinaryDataSource> distinctNames(@Mandatory Collection<BinaryDataSource> files) {
		Set<String> given = new HashSet<>();
		for (BinaryDataSource file : files) {
			given.add(key(file.getName()));
		}

		Set<String> used = new HashSet<>();
		List<BinaryDataSource> result = new ArrayList<>(files.size());
		for (BinaryDataSource file : files) {
			String name = file.getName();
			if (used.add(key(name))) {
				result.add(file);
				continue;
			}
			int number = 2;
			String counted = counted(name, number);
			while (given.contains(key(counted)) || !used.add(key(counted))) {
				counted = counted(name, ++number);
			}
			result.add(named(file, counted));
		}
		return result;
	}

	private static String key(String name) {
		return name.toLowerCase(Locale.ROOT);
	}

	private static String counted(String name, int number) {
		Matcher extension = EXTENSION.matcher(name);
		int end = extension.find() ? extension.start() : name.length();
		return name.substring(0, end) + " (" + number + ")" + name.substring(end);
	}

	private static BinaryDataSource named(BinaryDataSource file, String name) {
		return new BinaryDataSourceProxy(file) {
			@Override
			public String getName() {
				return name;
			}
		};
	}

}
