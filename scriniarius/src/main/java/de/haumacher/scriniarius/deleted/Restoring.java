/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.scriniarius.deleted;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import com.top_logic.basic.io.StreamUtilities;
import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.util.ResKey;
import com.top_logic.element.changelog.ChangeLogBuilder;
import com.top_logic.element.changelog.ChangeSetReverter;
import com.top_logic.element.changelog.model.Change;
import com.top_logic.element.changelog.model.ChangeSet;
import com.top_logic.element.changelog.model.Creation;
import com.top_logic.element.changelog.model.Deletion;
import com.top_logic.element.changelog.model.Modification;
import com.top_logic.element.changelog.model.Update;
import com.top_logic.element.changelog.model.trans.TransientChangeSet;
import com.top_logic.element.changelog.model.trans.TransientUpdate;
import com.top_logic.knowledge.service.HistoryUtils;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Revision;
import com.top_logic.knowledge.wrap.WrapperHistoryUtils;
import com.top_logic.layout.provider.MetaLabelProvider;
import com.top_logic.model.ModelKind;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.util.TLModelUtil;
import com.top_logic.tool.boundsec.simple.SimpleBoundCommandGroup;
import com.top_logic.util.Resources;
import com.top_logic.util.error.TopLogicException;
import com.top_logic.util.model.ModelService;

import de.haumacher.scriniarius.account.BankImport;
import de.haumacher.scriniarius.filing.DocumentQueries;

/**
 * Reverts the change that has deleted a document.
 *
 * <p>
 * The change is reverted as a whole: what was deleted together comes back together. That is possible only for a change
 * that deletes documents and other things of the archive and does nothing else. What it had to change for that is
 * accepted, for example that a document loses the tag that is deleted.
 * </p>
 *
 * <p>
 * What a document of a bank states is not reverted, but booked again by the form it had: other documents may have stated the same bookings
 * meanwhile. What was assigned by hand to the payments that went with it does not come back.
 * </p>
 *
 * <p>
 * What has happened to the archive since is left as it is: a reference to something that is gone stays empty, and a value
 * somebody has set meanwhile stays.
 * </p>
 */
public class Restoring {

	/** What belongs to the archive of an area. */
	private static final Set<String> RESTORABLE =
		Set.of("scriniarius:Document", "scriniarius:DocumentNumber", "scriniarius:DocumentValue", "scriniarius:Dossier",
			"scriniarius:Account", "scriniarius:Contract", "scriniarius:ContractStep", "scriniarius:Portfolio", "scriniarius:ParserRequest", "scriniarius:ParserRound", "scriniarius:ParserTrial", "scriniarius:ParserConfirmation",
			"scriniarius:Mark", "scriniarius:Correspondent", "scriniarius:Tag");

	/** What is stored about the content of a document of a bank. */
	private static final Set<String> STATED =
		Set.of("scriniarius:BankDocument", "scriniarius:AccountStatement", "scriniarius:SecuritiesDocument", "scriniarius:PortfolioStatement", "scriniarius:StatementLine",
			"scriniarius:UndecidedLine", "scriniarius:Settlement", "scriniarius:SettlementExecution", "scriniarius:SettlementCharge", "scriniarius:StatedPosition",
			"scriniarius:PostingSource");

	private static final String PAYMENT = "scriniarius:Payment";

	private static final String POSTING = "scriniarius:Posting";

	private static final String DOSSIERS = "dossiers";

	private static final String FILING_STATE = "filingState";

	private static final String DUPLICATE_OF = "duplicateOf";

	private static final String FINGERPRINT = "fingerprint";

	/** What a user would miss at a document. */
	private static final List<String> SHOWN = List.of(DOSSIERS, "correspondent", "kind", "tags");

	/** The entry of the document, <code>null</code> if there is none any more. */
	private final TLObject _entry;

	/** The deletions to revert, with the objects as they were before. */
	private final List<Deletion> _deletions = new ArrayList<>();

	/** The entries that go with the restored documents. */
	private final List<Creation> _entries = new ArrayList<>();

	/** What else was changed because of the deletions. */
	private final List<Update> _updates = new ArrayList<>();

	/** The identities of all objects that were deleted. */
	private final Set<Object> _deleted = new HashSet<>();

	Restoring(TLObject entry) {
		_entry = entry;
	}

	/** What restoring does, see {@link DeletedDocuments#restoreEffect(TLObject)}. */
	Map<String, Object> effect() {
		return effect(analyze());
	}

	/** Restores the document within the current transaction, see {@link DeletedDocuments#restore(TLObject)}. */
	Map<String, Object> restore() {
		ChangeSet change = analyze();
		Map<String, Object> effect = effect(change);
		if (effect.get("refusal") instanceof ResKey refusal) {
			throw new TopLogicException(refusal);
		}
		List<ResKey> problems = ChangeSetReverter.revertAll(List.of(toRevert(change))).stream()
			.filter(problem -> !isExpected(problem)).toList();
		if (!problems.isEmpty()) {
			Resources resources = Resources.getInstance();
			throw new TopLogicException(I18NConstants.ERROR_CONFLICT__PROBLEMS
				.fill(problems.stream().map(resources::getString).collect(Collectors.joining(" "))));
		}
		documents().forEach(Restoring::adjust);
		return effect;
	}

	private Map<String, Object> effect(ChangeSet change) {
		Map<String, Object> result = new HashMap<>();
		ResKey refusal = refusal(change);
		result.put("refusal", refusal);
		if (refusal == null) {
			int number = documents().size();
			result.put("number", Integer.valueOf(number));
			result.put("message", message(number));
		}
		return result;
	}

	/** The change that has deleted the document, <code>null</code> if it is not known any more. */
	private ChangeSet analyze() {
		if (_entry == null) {
			return null;
		}
		Revision revision = HistoryUtils.getRevision(DeletedDocuments.revision(_entry).longValue());
		Collection<ChangeSet> changes =
			new ChangeLogBuilder(PersistencyLayer.getKnowledgeBase(), ModelService.getApplicationModel())
				.setStartRev(revision).setStopRev(revision).build();
		if (changes.isEmpty()) {
			return null;
		}
		ChangeSet result = changes.iterator().next();
		for (Change change : result.getChanges()) {
			if (change instanceof Deletion) {
				_deleted.add(identity(change.getObject()));
			}
		}
		return result;
	}

	/** Why the change cannot be reverted, <code>null</code> if it can. */
	private ResKey refusal(ChangeSet change) {
		if (change == null) {
			return I18NConstants.ERROR_NOT_THERE;
		}
		boolean other = false;
		Set<TLObject> areas = new HashSet<>();
		for (Change part : change.getChanges()) {
			TLObject object = part.getObject();
			if (part instanceof Creation creation && isOfType(object, DeletedDocuments.TYPE)) {
				if (WrapperHistoryUtils.getCurrent(object) != null) {
					_entries.add(creation);
				}
			} else if (isBooking(part)) {
				// The document is booked again.
				continue;
			} else if (part instanceof Deletion deletion && isRestorable(object)) {
				TLObject area = WrapperHistoryUtils.getCurrent(areaOf(object));
				// An area that was deleted meanwhile has taken along what was deleted in it.
				if (area != null) {
					areas.add(area);
					if (lostDefinition(object) == null) {
						_deletions.add(deletion);
					}
				}
			} else if (part instanceof Update update && isConsequence(update)) {
				_updates.add(update);
			} else {
				other = true;
			}
		}
		// First, so that nobody learns of a change in an area without access to it.
		for (TLObject area : areas) {
			if (!DeletedDocuments.mayAccess(area, SimpleBoundCommandGroup.WRITE)) {
				return I18NConstants.ERROR_NO_ACCESS;
			}
		}
		return other ? I18NConstants.ERROR_OTHER_CHANGES : fileThere();
	}

	/** The refusal for a document whose file was added to its area again. */
	private ResKey fileThere() {
		Map<TLObject, Map<String, List<BinaryData>>> filesByArea = new HashMap<>();
		for (TLObject document : documents()) {
			BinaryData file = addedFile(document);
			if (file != null) {
				Object stored = document.tValueByName(FINGERPRINT);
				filesByArea.computeIfAbsent(WrapperHistoryUtils.getCurrent(areaOf(document)), x -> new HashMap<>())
					.computeIfAbsent(stored == null ? fingerprint(file) : (String) stored, x -> new ArrayList<>()).add(file);
			}
		}
		for (Map.Entry<TLObject, Map<String, List<BinaryData>>> entry : filesByArea.entrySet()) {
			Map<String, List<BinaryData>> files = entry.getValue();
			for (TLObject present : DocumentQueries.withFingerprints(entry.getKey(), files.keySet(), false)) {
				BinaryData file = addedFile(present);
				if (file != null && files.get(present.tValueByName(FINGERPRINT)).stream().anyMatch(other -> sameContent(file, other))) {
					return I18NConstants.ERROR_FILE_THERE__DOCUMENT.fill(label(present));
				}
			}
		}
		return null;
	}

	/** As the function <code>scriniariusAddedFile</code>. */
	private static BinaryData addedFile(TLObject document) {
		Object original = document.tValueByName("original");
		return (BinaryData) (original == null ? document.tValueByName("file") : original);
	}

	/** As the function <code>scriniariusFingerprint</code>. */
	private static String fingerprint(BinaryData file) {
		try (InputStream in = file.getStream()) {
			String content = Base64.getEncoder().encodeToString(StreamUtilities.readStreamContents(in));
			return content.length() + ":" + content.substring(Math.max(0, content.length() - 80));
		} catch (IOException ex) {
			throw new RuntimeException(ex);
		}
	}

	/** Whether both files have the same bytes. */
	public static boolean sameContent(BinaryData first, BinaryData second) {
		try (InputStream a = first.getStream(); InputStream b = second.getStream()) {
			return StreamUtilities.equalsStreamContents(a, b);
		} catch (IOException ex) {
			throw new RuntimeException(ex);
		}
	}

	/** What comes back besides the document itself, and without what; <code>null</code> if there is nothing to say. */
	private ResKey message(int number) {
		Set<String> missing = new LinkedHashSet<>();
		for (TLObject document : documents()) {
			for (String name : SHOWN) {
				for (TLObject target : objects(document.tValueByName(name))) {
					if (WrapperHistoryUtils.getCurrent(target) == null && !_deleted.contains(identity(target))) {
						missing.add(label(target));
					}
				}
			}
			for (TLObject value : objects(document.tValueByName("values"))) {
				TLObject lost = lostDefinition(value);
				if (lost != null) {
					missing.add(label(lost));
				}
			}
		}
		String names = String.join(", ", missing);
		if (number == 1) {
			return missing.isEmpty() ? null : I18NConstants.WITHOUT__NAMES.fill(names);
		}
		ResKey together = I18NConstants.TOGETHER__NUMBER.fill(Integer.valueOf(number));
		if (missing.isEmpty()) {
			return together;
		}
		Resources resources = Resources.getInstance();
		return ResKey.text(resources.getString(together) + "\n" + resources.getString(I18NConstants.ALL_WITHOUT__NAMES.fill(names)));
	}

	/** What the value of a document was for, if its kind does not have that any more: deleting it deletes the values, too. */
	private static TLObject lostDefinition(TLObject object) {
		if (!isOfType(object, "scriniarius:DocumentValue")) {
			return null;
		}
		TLObject definition = (TLObject) object.tValueByName("definition");
		return WrapperHistoryUtils.getCurrent(definition) == null ? definition : null;
	}

	/** Whether the change follows from the bookings of a document of a bank. */
	private boolean isBooking(Change change) {
		TLObject object = change.getObject();
		if (STATED.contains(TLModelUtil.qualifiedName(object.tType()))) {
			return true;
		}
		TLObject payment = isOfType(object, POSTING) ? object.tContainer() : object;
		// The interest of a loan is booked again by itself, also if it was from another statement meanwhile.
		if (payment != null && isOfType(payment, PAYMENT) && BankImport.isLoanInterest(payment)) {
			return true;
		}
		if (change instanceof Deletion) {
			return payment != null && isOfType(payment, PAYMENT)
				&& (_deleted.contains(identity(payment)) ? BankImport.wentWith(payment, this::isDeleted)
					: payment != object && BankImport.wentOutOf(payment, object, this::isDeleted));
		}
		return change instanceof Update update && (isOfType(object, POSTING) || isOfType(object, PAYMENT))
			&& update.getModifications().stream().map(Modification::getPart)
				.allMatch(part -> part.isDerived() || BankImport.isStated(part.getName()) || BankImport.isOfSettlement(update.getOldObject(), part.getName()));
	}

	private boolean isDeleted(TLObject object) {
		return _deleted.contains(identity(object));
	}

	private static boolean isRestorable(TLObject object) {
		return RESTORABLE.contains(TLModelUtil.qualifiedName(object.tType()));
	}

	private static boolean isOfType(TLObject object, String type) {
		return type.equals(TLModelUtil.qualifiedName(object.tType()));
	}

	/**
	 * Whether the object has lost nothing but references to deleted objects. The filing state follows from the loss of the
	 * dossiers, see the change handler of the document.
	 */
	private boolean isConsequence(Update update) {
		boolean lostDossiers = false;
		boolean state = false;
		for (Modification modification : update.getModifications()) {
			TLStructuredTypePart part = modification.getPart();
			if (part.isDerived()) {
				continue;
			}
			if (part.getName().equals(FILING_STATE)) {
				state = true;
				continue;
			}
			if (part.getModelKind() != ModelKind.REFERENCE) {
				return false;
			}
			Set<Object> before = identities(modification.getOldValue());
			Set<Object> after = identities(modification.getNewValue());
			if (!before.containsAll(after)) {
				return false;
			}
			before.removeAll(after);
			if (!_deleted.containsAll(before)) {
				return false;
			}
			lostDossiers |= part.getName().equals(DOSSIERS);
		}
		return lostDossiers || !state;
	}

	/** The change without what does not hold any more. */
	private ChangeSet toRevert(ChangeSet change) {
		TransientChangeSet result = new TransientChangeSet();
		result.setRevision(change.getRevision());
		result.setParentRev(change.getParentRev());
		result.setAuthor(change.getAuthor());
		result.setDate(change.getDate());
		result.setMessage(change.getMessage());
		_entries.forEach(result::addChange);
		_deletions.forEach(result::addChange);
		for (Update update : _updates) {
			TLObject current = WrapperHistoryUtils.getCurrent(update.getObject());
			TLObject area = areaOf(update.getOldObject());
			if (current == null || !Objects.equals(identity(area), identity(areaOf(current)))) {
				// Deleted or moved to another area meanwhile.
				continue;
			}
			TransientUpdate remaining = new TransientUpdate();
			remaining.setObject(update.getObject());
			remaining.setOldObject(update.getOldObject());
			update.getModifications().stream().filter(modification -> isUntouched(current, modification))
				.forEach(remaining::addModification);
			if (!remaining.getModifications().isEmpty()) {
				result.addChange(remaining);
			}
		}
		return result;
	}

	/** Whether nobody has set another value since. To several values, the deleted ones are only added again. */
	private static boolean isUntouched(TLObject current, Modification modification) {
		TLStructuredTypePart part = modification.getPart();
		if (part.isMultiple()) {
			return true;
		}
		if (!identities(objects(current.tValue(part))).equals(identities(modification.getNewValue()))) {
			return false;
		}
		// Somebody may have decided meanwhile that it is no duplicate.
		return !part.getName().equals(DUPLICATE_OF) || isInState(current, "duplicate");
	}

	/** Something that is gone, and something that was added meanwhile to several values: both are accepted. */
	private static boolean isExpected(ResKey problem) {
		ResKey plain = problem.plain();
		return plain.equals(com.top_logic.element.changelog.model.I18NConstants.PROBLEM_OBJECTS_NO_LONGER_EXIST__OBJ_PART_MISSING_MERGED.fill(null, null, null, null).plain())
			|| plain.equals(com.top_logic.element.changelog.model.I18NConstants.PROBLEM_VALUE_CHANGED_IN_BETWEEN__OBJ_PART_ORIG_CURR_MERGED.fill(null, null, null, null, null).plain());
	}

	/** Gives a restored document what does not follow from its values before the deletion. */
	private static void adjust(TLObject before) {
		TLObject document = WrapperHistoryUtils.getCurrent(before);
		// Otherwise it would count as added now, and be taken for a duplicate of a later one.
		document.tUpdateByName("addedBefore", (Date) before.tValueByName("added"));
		if (isInState(document, "reading")) {
			document.tUpdateByName(FILING_STATE, state("pending"));
		} else if (isInState(document, "filed") && ((Collection<?>) document.tValueByName(DOSSIERS)).isEmpty()) {
			document.tUpdateByName(FILING_STATE, state("unmatched"));
		}
		if (before.tValueByName("bankDocument") != null) {
			BankImport.restore(document, before);
		}
	}

	private static boolean isInState(TLObject document, String name) {
		return state(name).equals(document.tValueByName(FILING_STATE));
	}

	private static TLObject state(String name) {
		return (TLObject) TLModelUtil.resolveQualifiedName("scriniarius:FilingState#" + name);
	}

	/** The documents to restore, as they were before. */
	private List<TLObject> documents() {
		return _deletions.stream().map(Change::getObject).filter(object -> isOfType(object, "scriniarius:Document")).toList();
	}

	/** The area of the object, or of what it is a part of. */
	private static TLObject areaOf(TLObject object) {
		TLObject owner = object;
		while (owner != null && owner.tType().getPart(DeletedDocuments.AREA) == null) {
			owner = owner.tContainer();
		}
		return owner == null ? null : (TLObject) owner.tValueByName(DeletedDocuments.AREA);
	}

	private static Set<Object> identities(Collection<?> objects) {
		return objects.stream().map(object -> identity((TLObject) object)).collect(Collectors.toCollection(HashSet::new));
	}

	/** What is the same for an object in all revisions. */
	private static Object identity(TLObject object) {
		return object == null ? null : WrapperHistoryUtils.getUnversionedIdentity(object);
	}

	private static List<TLObject> objects(Object value) {
		if (value instanceof Collection<?> values) {
			return values.stream().map(TLObject.class::cast).toList();
		}
		return value == null ? List.of() : List.of((TLObject) value);
	}

	private static String label(TLObject object) {
		return MetaLabelProvider.INSTANCE.getLabel(object);
	}

}
