/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.bank.parser.result;

import java.time.LocalDate;

/**
 * The time a document covers: what tells which statement of an account is missing.
 *
 * @param from
 *        The first day, <code>null</code> if the document does not tell it.
 * @param to
 *        The last day.
 * @param stated
 *        Whether the document prints the period. Otherwise it follows from other dates of it, e.g. from
 *        the date of the old balance, and another document may cover some days before or after it.
 */
public record Period(LocalDate from, LocalDate to, boolean stated) {
	// Pure data.
}
