/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.account;

import java.util.Date;
import java.util.stream.Stream;

import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.wrap.person.Person;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.TLChangeHandler;
import com.top_logic.model.annotate.TLLifecycleHandler;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.TLContext;
import com.top_logic.util.error.TopLogicException;

import de.haumacher.scriniarius.bank.parser.result.ParseResult;

/**
 * What holds for the written parsers and the requests for them, whoever changes them.
 *
 * <ul>
 * <li>Whoever asks for a parser is entered at the request: the work is done with this account.</li>
 * <li>A parser begins as a draft, unless an administrator creates it. Its script never changes, so that what was checked is what is used.</li>
 * <li>Only administrators release a parser, and only one that passes all checks with the document it was written for. The
 * access rules say the same for scripts; this also holds for what the application does by itself.</li>
 * <li>With the release, a former parser for the same document is switched off, and the document is read again. The others that
 * fit now are found by the reading.</li>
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
		// One that was released before is what it was, and its document may be deleted since.
		if (parser.tValueByName(Parsers.RELEASED_AT) == null) {
			ParseResult result = Parsers.checkRelease(parser);
			Parsers.releaseKinds(parser, result);
			TLObject sample = (TLObject) parser.tValueByName(Parsers.SAMPLE);
			Parsers.confirm(parser, sample);
			TLObject replaced = Parsers.replaced(parser);
			if (replaced != null) {
				Parsers.takeOver(parser, replaced);
			}
			Stream.concat(Parsers.of(sample).stream(), Parsers.withReplaced(parser).stream()).filter(former -> former != parser && Parsers.isIn(former, Parsers.ACTIVE))
				.forEach(former -> former.tUpdateByName(Parsers.STATE, Parsers.state(Parsers.OFF)));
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

	private static void checkKeeper() {
		if (!Parsers.isKeeper()) {
			throw new TopLogicException(I18NConstants.ERROR_PARSER_ADMINISTRATORS);
		}
	}

}
