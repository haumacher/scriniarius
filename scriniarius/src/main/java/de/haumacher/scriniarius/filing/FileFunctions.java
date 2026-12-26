/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.io.binary.BinaryDataSource;
import com.top_logic.basic.io.binary.BinaryDataSourceProxy;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;

/**
 * TL-Script functions for the files of documents.
 */
@ScriptPrefix("scriniarius")
public class FileFunctions extends TLScriptFunctions {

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
		int dot = name.lastIndexOf('.');
		int end = dot <= 0 ? name.length() : dot;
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
