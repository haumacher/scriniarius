/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.pages;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import com.top_logic.basic.config.annotation.Label;
import com.top_logic.basic.config.annotation.Mandatory;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataSource;
import com.top_logic.model.search.expr.config.operations.ScriptPrefix;
import com.top_logic.model.search.expr.config.operations.TLScriptFunctions;

/**
 * TL-Script functions for the pages of the file of a document.
 *
 * <p>
 * While pages are edited, an arrangement tells their order, which of them are turned and with which a
 * new document begins. It is a value the functions give and take; the file is not changed before
 * <code>scriniariusPagesArrange</code> makes new files of it.
 * </p>
 */
@ScriptPrefix("scriniariusPages")
public class PageFunctions extends TLScriptFunctions {

	/**
	 * Fails with the reason, if the pages of a file cannot be changed: it is a PDF that is digitally
	 * signed, protected by a password or damaged, or neither a PDF nor a picture that can be read.
	 *
	 * @param file
	 *        A PDF or a picture.
	 * @return The file.
	 */
	@Label("Check whether pages can be changed")
	public static BinaryDataSource check(@Mandatory BinaryDataSource file) throws IOException {
		new PageFile(file.toData()).check();
		return file;
	}

	/**
	 * Small pictures of the pages of a file, in their order. A picture is only made when it is shown.
	 *
	 * @param file
	 *        A PDF, or a picture, which counts as one page.
	 */
	@Label("Pictures of the pages")
	public static List<BinaryData> pictures(@Mandatory BinaryDataSource file) throws IOException {
		return new PagePictures(file.toData()).all();
	}

	/**
	 * A picture of a page as it looks in an arrangement.
	 *
	 * @param picture
	 *        One of the pictures of <code>scriniariusPagesPictures</code>.
	 * @param rotation
	 *        By how many degrees the page is turned clockwise.
	 */
	@Label("Turned picture of a page")
	public static BinaryData turnedPicture(@Mandatory BinaryDataSource picture, int rotation) {
		return PagePictures.turned(picture.toData(), rotation);
	}

	/**
	 * The arrangement of the pages as they are.
	 *
	 * @param count
	 *        The number of pages.
	 */
	@Label("Original arrangement of pages")
	public static Object original(int count) {
		return PageArrangement.original(count);
	}

	/**
	 * The arrangement after one change.
	 *
	 * @param arrangement
	 *        The arrangement before.
	 * @param page
	 *        The page to change, by its number in the original file.
	 * @param change
	 *        <code>turn</code> turns the page clockwise by 90°, <code>delete</code> removes it,
	 *        <code>earlier</code> and <code>later</code> move it by one place, and <code>split</code>
	 *        lets a new document begin with it, or no longer. A change that is not possible leaves the
	 *        arrangement as it is.
	 */
	@Label("Change the arrangement of pages")
	public static Object change(@Mandatory Object arrangement, int page, @Mandatory String change) {
		PageArrangement before = (PageArrangement) arrangement;
		return switch (change) {
			case "turn" -> before.turn(page);
			case "delete" -> before.delete(page);
			case "earlier" -> before.earlier(page);
			case "later" -> before.later(page);
			case "split" -> before.split(page);
			default -> throw new IllegalArgumentException("No change of pages: " + change);
		};
	}

	/**
	 * What an arrangement says as a whole.
	 *
	 * @return <code>pages</code>: the pages in their order, by their numbers in the original file;
	 *         <code>documents</code>: how many documents they make; <code>deleted</code>: how many pages
	 *         are deleted; <code>changed</code>: whether anything differs from the original.
	 */
	@Label("Describe an arrangement of pages")
	public static Map<String, Object> summary(@Mandatory Object arrangement) {
		PageArrangement pages = (PageArrangement) arrangement;
		return Map.of(
			"pages", pages.pages(),
			"documents", pages.partCount(),
			"deleted", pages.deletedCount(),
			"changed", pages.isChanged());
	}

	/**
	 * What an arrangement says about one page.
	 *
	 * @param page
	 *        The page, by its number in the original file.
	 * @return <code>rotation</code>: by how many degrees it is turned; <code>document</code>: the number
	 *         of the document it is in; <code>number</code>: its number in this document;
	 *         <code>split</code>: whether a new document begins with it; <code>canSplit</code>,
	 *         <code>canDelete</code>, <code>canMoveEarlier</code> and <code>canMoveLater</code>: whether
	 *         the change is possible.
	 */
	@Label("Describe a page of an arrangement")
	public static Map<String, Object> page(@Mandatory Object arrangement, int page) {
		PageArrangement pages = (PageArrangement) arrangement;
		return Map.of(
			"rotation", pages.rotation(page),
			"document", pages.part(page),
			"number", pages.number(page),
			"split", pages.isSplit(page),
			"canSplit", !pages.pages().isEmpty() && pages.pages().get(0) != page,
			"canDelete", pages.canLeave(page),
			"canMoveEarlier", pages.canMoveEarlier(page),
			"canMoveLater", pages.canMoveLater(page));
	}

	/**
	 * The files with the pages of a file as they are arranged, one for each document. A picture becomes
	 * a PDF.
	 *
	 * <p>
	 * What belongs to the original file as a whole goes to the first one, e.g. the data of an electronic
	 * invoice.
	 * </p>
	 *
	 * @param file
	 *        The original file, a PDF or a picture.
	 * @param arrangement
	 *        The arrangement of its pages.
	 */
	@Label("Arrange pages")
	public static List<BinaryData> arrange(@Mandatory BinaryDataSource file, @Mandatory Object arrangement)
			throws IOException {
		return new PageFile(file.toData()).arrange(((PageArrangement) arrangement).parts());
	}

	/**
	 * The file with pictures as further pages at its end. A picture becomes a PDF.
	 *
	 * @param file
	 *        A PDF or a picture.
	 * @param pictures
	 *        The pictures, e.g. scanned pages.
	 */
	@Label("Append pages")
	public static BinaryData append(@Mandatory BinaryDataSource file,
			@Mandatory Collection<BinaryDataSource> pictures) throws IOException {
		return new PageFile(file.toData()).append(pictures.stream().map(BinaryDataSource::toData).toList());
	}

}
