/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
/**
 * The deleted documents of an area and their restoring.
 *
 * <p>
 * With each deletion of a document, the {@link de.haumacher.scriniarius.deleted.DeletionKeeper} stores an entry of the
 * type <code>scriniarius:DeletedDocument</code>. The revision that has created the entry is the change
 * {@link de.haumacher.scriniarius.deleted.Restoring} reverts, which removes the entry as well.
 * </p>
 */
package de.haumacher.scriniarius.deleted;
