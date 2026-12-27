/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.filing;

import java.util.function.Supplier;

import com.top_logic.basic.thread.ThreadContext;
import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.TLContextManager;

/**
 * Access to the archive for what works in the background.
 */
final class Archive {

	/**
	 * Held while the background changes documents: a transaction fails if another one has changed the
	 * same document since its session began, and the reading and the texts are about the same ones.
	 */
	private static final Object CHANGES = new Object();

	private Archive() {
		// Static utility.
	}

	/** What all users share. */
	static TLObject root() {
		return (TLObject) TLModelUtil.resolveQualifiedName("scriniarius#ROOT");
	}

	static KnowledgeBase kb() {
		return PersistencyLayer.getKnowledgeBase();
	}

	/** The account the background works with, unless it does something for another one. */
	static Person administrator() {
		return ThreadContext.inSystemContext(Archive.class, () -> PersonManager.getManager().getRoot());
	}

	static <T> T asRoot(Supplier<T> action) {
		return inContext(administrator(), action);
	}

	/** Runs the action in a session of its own, which sees everything committed before. */
	static <T> T inContext(Person account, Supplier<T> action) {
		return TLContextManager.inPersonContext(account, action::get);
	}

	/**
	 * Like {@link #inContext(Person, Supplier)} for an action that changes documents. It has to be
	 * short.
	 */
	static <T> T changing(Person account, Supplier<T> action) {
		synchronized (CHANGES) {
			return inContext(account, action);
		}
	}

	static void inTransaction(ResKey message, Runnable change) {
		try (Transaction tx = kb().beginTransaction(message)) {
			change.run();
			tx.commit();
		}
	}

}
