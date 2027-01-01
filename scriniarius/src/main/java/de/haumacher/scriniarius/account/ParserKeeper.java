/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Date;
import java.util.List;
import java.util.stream.Stream;

import com.top_logic.basic.util.ResKey;
import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.service.event.Modification;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.TLChangeHandler;
import com.top_logic.model.annotate.TLLifecycleHandler;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.TLContext;
import com.top_logic.util.error.TopLogicException;

/**
 * What holds for the written parsers and the requests for them, whoever changes them.
 *
 * <ul>
 * <li>Whoever asks for a parser is entered at the request: the work is done with this account.</li>
 * <li>A parser begins as a draft, unless an administrator creates it. Its script never changes, so that what was checked is what is used.</li>
 * <li>Only administrators release a parser, and only one that passes all checks with the document it was written for. The
 * access rules say the same for scripts; this also holds for what the application does by itself.</li>
 * <li>With each release, all others for the same document and those connected with it because one replaces another ({@link Parsers#chain(TLObject)}) are
 * switched off: of two that read the same, none would be taken. The documents they have read follow or ask ({@link ParserReplacement}), also if a
 * former parser is released again. At the first release, the document is read again. The others that fit now are found by the reading.</li>
 * <li>A parser is not deleted as long as documents are booked as it has read them and another one is connected with it: without it, nobody knows what has changed.</li>
 * </ul>
 */
public class ParserKeeper implements TLLifecycleHandler, TLChangeHandler {

	@Override
	public void created(TLObject object, CommitActions commitActions) {
		if (!TLModelUtil.qualifiedName(object.tType()).equals(Parsers.TYPE)) {
			Person user = TLContext.currentUser();
			if (user != null) {
				object.tUpdateByName(ParserRequests.REQUESTED_BY, user);
			}
			object.tUpdateByName(ParserRequests.REQUESTED_AT, new Date());
			return;
		}
		Object type = object.tValueByName(Parsers.DOCUMENT_TYPE);
		if (Parsers.isShipped((String) type)
			|| Parsers.all().stream().anyMatch(other -> other != object && type != null && type.equals(other.tValueByName(Parsers.DOCUMENT_TYPE)))) {
			throw new TopLogicException(I18NConstants.ERROR_PARSER_EXISTS__TYPE.fill(type));
		}
		if (Parsers.isIn(object, Parsers.ACTIVE)) {
			release(object);
		}
	}

	@Override
	public void changed(TLObject parser, TLStructuredTypePart attribute, Object oldValue, Object newValue, CommitActions commitActions) {
		switch (attribute.getName()) {
			case Parsers.STATE -> {
				if (newValue == Parsers.state(Parsers.ACTIVE)) {
					release(parser);
				}
			}
			case Parsers.RELEASED_KINDS -> {
				checkKeeper();
				Parsers.queueFailed(parser);
			}
			default -> throw new TopLogicException(I18NConstants.ERROR_PARSER_FIXED);
		}
	}

	private static void release(TLObject parser) {
		checkKeeper();
		TLObject sample = (TLObject) parser.tValueByName(Parsers.SAMPLE);
		// One that was released before is what it was, and its document may be deleted since.
		boolean isNew = !Parsers.isReleased(parser);
		if (isNew) {
			Parsers.releaseKinds(parser, Parsers.checkRelease(parser));
		}
		Parsers.chain(parser).stream().filter(former -> former != parser).forEach(former -> Parsers.takeOver(parser, former));
		Stream.concat(sample == null ? Stream.of() : Parsers.of(sample).stream(), Parsers.chain(parser).stream())
			.filter(former -> former != parser && Parsers.isIn(former, Parsers.ACTIVE)).distinct().forEach(former -> former.tUpdateByName(Parsers.STATE, Parsers.state(Parsers.OFF)));
		ParserReplacement.released(parser);
		if (isNew) {
			Parsers.confirm(parser, sample);
			if (ParserReplacement.isToFollow(sample, parser)) {
				ParserRequests.settle(sample);
			} else {
				Parsers.queue(sample);
			}
		}
		parser.tUpdateByName(Parsers.RELEASED_BY, MetaLabelProvider.INSTANCE.getLabel(TLContext.currentUser()));
		parser.tUpdateByName(Parsers.RELEASED_AT, new Date());
		Parsers.queueFailed(parser);
	}

	/**
	 * Refuses to delete a parser as long as documents are booked as it has read them, if there is another one in its place: what it has read in them is compared with that.
	 * The others stay connected without it.
	 */
	@Override
	public Modification deleting(TLObject object, CommitActions commitActions) {
		if (!TLModelUtil.qualifiedName(object.tType()).equals(Parsers.TYPE)) {
			return Modification.NONE;
		}
		ResKey reason = ParserReplacement.neededBecause(object);
		if (reason != null) {
			throw new TopLogicException(reason);
		}
		List<TLObject> further = Parsers.replacing(object);
		// The first one released takes its place if it was the beginning.
		TLObject former = Parsers.replaced(object) != null ? Parsers.replaced(object)
			: further.stream().filter(Parsers::isReleased).findFirst().orElse(null);
		return () -> further.stream().filter(TLObject::tValid)
			.forEach(parser -> parser.tUpdateByName(Parsers.REPLACES, parser == former || former == null || !former.tValid() ? null : former));
	}

	private static void checkKeeper() {
		if (!Parsers.isKeeper()) {
			throw new TopLogicException(I18NConstants.ERROR_PARSER_ADMINISTRATORS);
		}
	}

}
