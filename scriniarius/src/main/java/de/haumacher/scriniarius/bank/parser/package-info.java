/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
/**
 * Reads the documents of banks without a language model: statements of accounts and depots, settlements
 * and the letters about them.
 *
 * <p>
 * {@link de.haumacher.scriniarius.bank.parser.BankDocuments} is the way in. Each type of document has a
 * parser, a script below <code>WEB-INF/parsers</code> that puts together the building blocks of
 * {@link de.haumacher.scriniarius.bank.parser.ParserFunctions}; the README there tells how to write one.
 * Files in the format CAMT are the same for all banks and read by {@link de.haumacher.scriniarius.bank.parser.CamtReader}.
 * This package knows nothing of the documents and areas of the archive, and books nothing.
 * </p>
 */
package de.haumacher.scriniarius.bank.parser;
