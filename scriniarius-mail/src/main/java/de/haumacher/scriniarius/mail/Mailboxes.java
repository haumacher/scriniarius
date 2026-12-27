/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.mail;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.top_logic.basic.IdentifierUtil;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.util.Resources;
import com.top_logic.util.error.TopLogicException;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.mail.MailServer.Encryption;

/**
 * The objects of the type <code>mailbox:Mailbox</code>.
 *
 * <p>
 * No access rights are checked here, that is up to the caller.
 * </p>
 */
final class Mailboxes {

	private static final String TYPE = "mailbox:Mailbox";

	private static final String ENCRYPTION_TYPE = "mailbox:Encryption";

	static final String NAME = "name";

	static final String SERVER = "server";

	static final String PORT = "port";

	static final String ENCRYPTION = "encryption";

	static final String LOGIN = "login";

	static final String FOLDER = "folder";

	static final String TARGET = "target";

	private static final String FILE_KINDS = "fileKinds";

	private static final String FILE_KIND_TYPE = "mailbox:FileKind";

	private static final String PROCESSED_FOLDER = "processedFolder";

	private static final String NOT_TAKEN_FOLDER = "notTakenFolder";

	private static final String PROBLEM = "problem";

	/** A host name or an address, without a port and without a protocol in front. */
	private static final Pattern VALID_SERVER = Pattern.compile("[\\p{L}\\p{N}.-]{1,253}|[0-9A-Fa-f:.]{2,45}");

	/** Held while a mailbox is stored, so that no folder is taken twice. */
	private static final Object STORING = new Object();

	/**
	 * What a check needs to know of a mailbox.
	 */
	record Data(TLObject mailbox, String id, String name, MailServer server, String folder, String processedFolder,
			String notTakenFolder, TLObject target, Set<FileKind> kinds) {
		// Only data.
	}

	private Mailboxes() {
		// No instances.
	}

	/** All mailboxes. */
	static List<TLObject> all() {
		TLClass type = (TLClass) TLModelUtil.findType(TYPE);
		List<TLObject> result = new ArrayList<>();
		try (var mailboxes = MetaElementUtil.iterateDirectInstances(type, TLObject.class)) {
			while (mailboxes.hasNext()) {
				result.add(mailboxes.next());
			}
		}
		return result;
	}

	/** Whether the object is a mailbox that is not deleted. */
	static boolean isMailbox(Object object) {
		return object instanceof TLObject mailbox && mailbox.tValid() && mailbox.tType() != null
			&& TYPE.equals(TLModelUtil.qualifiedName(mailbox.tType()));
	}

	/** The name that tells the mailbox from the others as long as the application runs, and later. */
	static String id(TLObject mailbox) {
		return IdentifierUtil.toExternalForm(mailbox.tIdLocal());
	}

	static Data data(TLObject mailbox) {
		Set<FileKind> kinds = kinds(mailbox);
		return new Data(mailbox, id(mailbox), text(mailbox, NAME), server(mailbox), text(mailbox, FOLDER),
			text(mailbox, PROCESSED_FOLDER), text(mailbox, NOT_TAKEN_FOLDER), (TLObject) mailbox.tValueByName(TARGET),
			kinds.isEmpty() ? FileKind.DEFAULT : kinds);
	}

	/** The server of a mailbox, or of the settings for one; <code>null</code> if something is missing. */
	static MailServer server(TLObject object) {
		String server = text(object, SERVER);
		Object port = object.tValueByName(PORT);
		String login = text(object, LOGIN);
		if (server == null || port == null || login == null
			|| !(single(object.tValueByName(ENCRYPTION)) instanceof TLClassifier encryption)) {
			return null;
		}
		return new MailServer(server.strip().toLowerCase(Locale.ROOT), ((Number) port).intValue(),
			Encryption.valueOf(encryption.getName()), login.strip());
	}

	/** The attachments to take of a mailbox, or of the settings for one; empty if nothing is said. */
	static Set<FileKind> kinds(TLObject object) {
		Set<FileKind> result = EnumSet.noneOf(FileKind.class);
		if (object.tValueByName(FILE_KINDS) instanceof Collection<?> kinds) {
			for (Object kind : kinds) {
				result.add(FileKind.valueOf(((TLClassifier) kind).getName()));
			}
		}
		return result;
	}

	/** The values of the model for the given kinds, in the order of the model. */
	static List<TLClassifier> classifiers(Set<FileKind> kinds) {
		return kinds.stream().sorted().map(kind -> (TLClassifier) TLModelUtil.findPart(FILE_KIND_TYPE + "#" + kind.name()))
			.toList();
	}

	private static Object single(Object value) {
		return value instanceof Iterable<?> values && values.iterator().hasNext() ? values.iterator().next() : value;
	}

	private static String text(TLObject object, String attribute) {
		String result = (String) object.tValueByName(attribute);
		return result == null || result.isBlank() ? null : result;
	}

	/**
	 * Creates or changes a mailbox.
	 *
	 * @return The mailbox.
	 */
	static TLObject store(MailboxRequest request) {
		MailServer server = request.server();
		ResKey problem = checkServer(server.host());
		if (problem != null) {
			throw new TopLogicException(problem);
		}
		if (hasControl(server.login()) || hasControl(request.name()) || hasControl(request.folder())) {
			throw new TopLogicException(I18NConstants.ERROR_CONTROL_CHARACTERS);
		}
		TLObject existing = request.mailbox();
		String keySecret = MailboxService.getInstance().getKeySecret();
		boolean keepPassword = request.password() == null;
		if (keepPassword) {
			// Tells why this is not possible.
			request.effectivePassword();
		} else {
			MailboxPasswords.ensureKey(keySecret);
		}
		synchronized (STORING) {
			// To see a mailbox that was created since the session looked last.
			HistoryUtils.updateSessionRevision();
			if (existing != null && !isMailbox(existing)) {
				throw new TopLogicException(I18NConstants.ERROR_NO_MAILBOX);
			}
			problem = checkFolder(existing, server, request.folder());
			if (problem != null) {
				throw new TopLogicException(problem);
			}
			ResKey message = existing == null ? I18NConstants.TX_CREATE_MAILBOX__NAME.fill(request.name())
				: I18NConstants.TX_CHANGE_MAILBOX__NAME.fill(request.name());
			try (Transaction tx = PersistencyLayer.getKnowledgeBase().beginTransaction(message)) {
				TLObject mailbox = existing;
				if (mailbox == null) {
					mailbox = ModelService.getInstance().getFactory().createObject((TLClass) TLModelUtil.findType(TYPE));
					mailbox.tUpdateByName(PROCESSED_FOLDER, folderName(I18NConstants.FOLDER_PROCESSED));
					mailbox.tUpdateByName(NOT_TAKEN_FOLDER, folderName(I18NConstants.FOLDER_NOT_TAKEN));
				}
				mailbox.tUpdateByName(NAME, request.name().strip());
				mailbox.tUpdateByName(SERVER, server.host());
				mailbox.tUpdateByName(PORT, Integer.valueOf(server.port()));
				mailbox.tUpdateByName(ENCRYPTION, encryption(server.encryption()));
				mailbox.tUpdateByName(LOGIN, server.login());
				mailbox.tUpdateByName(FOLDER, request.folder());
				mailbox.tUpdateByName(TARGET, request.target());
				mailbox.tUpdateByName(FILE_KINDS, new HashSet<>(classifiers(request.kinds())));
				if (!keepPassword) {
					MailboxPasswords.write(mailbox, server, request.password(), keySecret);
				}
				tx.commit();
				return mailbox;
			}
		}
	}

	private static String folderName(ResKey name) {
		return Resources.getInstance().getString(name);
	}

	static TLClassifier encryption(Encryption encryption) {
		return (TLClassifier) TLModelUtil.findPart(ENCRYPTION_TYPE + "#" + encryption.name());
	}

	private static boolean hasControl(String text) {
		return text.chars().anyMatch(Character::isISOControl);
	}

	/** Deletes the mailbox and its password. */
	static void delete(TLObject mailbox) {
		try (Transaction tx = PersistencyLayer.getKnowledgeBase()
			.beginTransaction(I18NConstants.TX_DELETE_MAILBOX__NAME.fill(text(mailbox, NAME)))) {
			mailbox.tDelete();
			tx.commit();
		}
	}

	/**
	 * Records why the last check failed, <code>null</code> if it did not.
	 *
	 * @return Whether that is a change. Otherwise nothing is stored.
	 */
	static boolean setProblem(TLObject mailbox, ResKey problem) {
		ResKey value = problem == null ? null : literal(problem);
		ResKey before = (ResKey) mailbox.tValueByName(PROBLEM);
		if (value == null ? before == null : before != null && literal(before).equals(value)) {
			return false;
		}
		try (Transaction tx = PersistencyLayer.getKnowledgeBase()
			.beginTransaction(I18NConstants.TX_PROBLEM__NAME.fill(text(mailbox, NAME)))) {
			mailbox.tUpdateByName(PROBLEM, value);
			tx.commit();
		}
		return true;
	}

	/** The text in all languages, which is what the database keeps. */
	private static ResKey literal(ResKey key) {
		ResKey.Builder result = ResKey.builder();
		for (Locale locale : ResourcesModule.getInstance().getSupportedLocales()) {
			result.add(locale, Resources.getInstance(locale).getString(key));
		}
		return result.build();
	}

	// ---------------------------------------------------------------------------------------------
	// Checks
	// ---------------------------------------------------------------------------------------------

	/** Why this is no name of a server, <code>null</code> if it is one. */
	static ResKey checkServer(String server) {
		return server == null || VALID_SERVER.matcher(server.strip()).matches() ? null
			: I18NConstants.ERROR_SERVER_NOT_VALID;
	}

	/**
	 * Why the mails cannot be taken from the given folder, <code>null</code> if they can.
	 *
	 * @param self
	 *        The mailbox, <code>null</code> for a new one.
	 */
	static ResKey checkFolder(TLObject self, MailServer server, String folder) {
		if (server == null || folder == null) {
			return null;
		}
		Data own = self != null ? withFolder(data(self), folder)
			: new Data(null, null, null, server, folder, folderName(I18NConstants.FOLDER_PROCESSED),
				folderName(I18NConstants.FOLDER_NOT_TAKEN), null, FileKind.DEFAULT);
		for (TLObject mailbox : all()) {
			if (mailbox == self) {
				continue;
			}
			Data other = data(mailbox);
			if (other.server() == null || !other.server().host().equals(server.host())
				|| !other.server().login().equalsIgnoreCase(server.login())) {
				continue;
			}
			if (sameFolder(folder, other.folder())) {
				return I18NConstants.ERROR_FOLDER_IN_USE__NAME.fill(other.name());
			}
			if (isResultFolder(folder, other)) {
				return I18NConstants.ERROR_RESULT_FOLDER__NAME.fill(other.name());
			}
			if (isResultFolder(other.folder(), own)) {
				return I18NConstants.ERROR_RESULT_FOLDER__NAME.fill(other.name());
			}
		}
		return null;
	}

	private static Data withFolder(Data data, String folder) {
		return new Data(data.mailbox(), data.id(), data.name(), data.server(), folder, data.processedFolder(),
			data.notTakenFolder(), data.target(), data.kinds());
	}

	/** Whether the folder is one the given mailbox puts its mails into. */
	private static boolean isResultFolder(String folder, Data mailbox) {
		for (String name : new String[] { mailbox.processedFolder(), mailbox.notTakenFolder() }) {
			// The separator is the choice of the server and always a single character.
			if (name != null && mailbox.folder() != null && folder.length() == mailbox.folder().length() + 1 + name.length()
				&& folder.endsWith(name) && sameFolder(folder.substring(0, mailbox.folder().length()), mailbox.folder())) {
				return true;
			}
		}
		return false;
	}

	private static boolean sameFolder(String a, String b) {
		return a.equals(b) || (ImapConnection.isInbox(a) && ImapConnection.isInbox(b));
	}

}
