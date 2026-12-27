/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
/**
 * Reads electronic invoices: XRechnung and other invoices of EN 16931 as XML files (UBL and CII), and
 * the data in PDF files (ZUGFeRD, Factur-X).
 *
 * <p>
 * This package knows nothing of documents, areas and their filing: it makes the values of an
 * {@link de.haumacher.scriniarius.invoice.Invoice} of a file, and a page a person can read of these.
 * </p>
 */
package de.haumacher.scriniarius.invoice;
