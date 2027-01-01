package kniet.capypad.item;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import kniet.capypad.category.Category;
import kniet.capypad.category.CategoryCorrectionService;
import kniet.capypad.category.CategoryOrderService;
import kniet.capypad.category.CategoryResponse;
import kniet.capypad.config.ApiProblemException;
import kniet.capypad.config.LimitProperties;
import kniet.capypad.note.NoteResponse;
import kniet.capypad.note.NoteService;
import kniet.capypad.note.NoteType;
import kniet.capypad.note.PersonResponse;
import kniet.capypad.note.UserText;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Adds items to a note, merging lines that repeat an item when asked, previews an add, lists items grouped by category, edits
 * their content and category, and deletes and restores them, on behalf of the people who may reach the note.
 * Access and the note type come from {@link NoteService#findFor}, and for a change from
 * {@link NoteService#findForChange}, which also holds the note; the category is assigned by
 * {@link CategoryCorrectionService} synchronously, in the transaction that stores the item: the person's correction
 * for the content first, the dictionary rule otherwise.
 */
@Service
public class ItemService {

    /** Longest item content allowed, after trimming; the column limit of {@link Item#MAX_CONTENT_LENGTH}. */
    public static final int MAX_CONTENT_LENGTH = Item.MAX_CONTENT_LENGTH;

    /** Most items one submission may add. */
    public static final int MAX_LINES_PER_BATCH = 50;

    /**
     * Longest raw submission that is split into lines at all: {@link #MAX_LINES_PER_BATCH} full lines with their
     * line breaks, four times over to leave room for blank lines and padding. A longer text is refused as
     * {@link ItemBatchProblem#TOO_MANY_LINES} before it is split, so a huge post costs no per-line work.
     */
    static final int MAX_BATCH_LENGTH = 4 * MAX_LINES_PER_BATCH * (MAX_CONTENT_LENGTH + 2);

    private final NoteService noteService;
    private final ItemRepository itemRepository;
    private final CategoryCorrectionService categoryCorrectionService;
    private final CategoryOrderService categoryOrderService;
    private final ApplicationEventPublisher events;
    private final LimitProperties limits;
    private final Clock clock;

    /**
     * Package-private on purpose, like {@code ItemController}: SpotBugs takes {@link NoteService#delete} for a
     * mutator by its name and would report a public constructor storing the service as exposing internal state
     * (EI_EXPOSE_REP2).
     */
    ItemService(
            NoteService noteService,
            ItemRepository itemRepository,
            CategoryCorrectionService categoryCorrectionService,
            CategoryOrderService categoryOrderService,
            ApplicationEventPublisher events,
            LimitProperties limits,
            Clock clock) {
        this.noteService = noteService;
        this.itemRepository = itemRepository;
        this.categoryCorrectionService = categoryCorrectionService;
        this.categoryOrderService = categoryOrderService;
        this.events = events;
        this.limits = limits;
        this.clock = clock;
    }

    /** Why a submission is refused; the controller maps each one to a field message. */
    enum ItemBatchProblem {
        EMPTY,
        TOO_MANY_LINES,
        TOO_LONG,
        CONTROL_CHARACTER
    }

    /**
     * A refused submission.
     *
     * @param lineNumber the 1-based line the problem is on, counting blank lines too; 0 for a problem of the whole
     *     submission ({@link ItemBatchProblem#EMPTY}, {@link ItemBatchProblem#TOO_MANY_LINES})
     */
    record BatchProblem(ItemBatchProblem kind, int lineNumber) {}

    /**
     * What is wrong with a submission, or empty when every line can be stored. Each line is trimmed by
     * {@link UserText#trim(String)} and blank lines are skipped. Problems of the whole submission come first; of the
     * line problems the first line wins, and on one line a too long content wins over a control character.
     */
    static Optional<BatchProblem> batchProblem(String rawText) {
        return split(rawText).problem();
    }

    /** The submission split into trimmed lines once, with what is wrong with it. */
    private static Batch split(String rawText) {
        if (rawText != null && rawText.length() > MAX_BATCH_LENGTH) {
            return new Batch(List.of(), Optional.of(new BatchProblem(ItemBatchProblem.TOO_MANY_LINES, 0)));
        }
        List<String> lines = trimmedLines(rawText);
        return new Batch(lines, problemIn(lines));
    }

    private static Optional<BatchProblem> problemIn(List<String> lines) {
        int itemCount = 0;
        BatchProblem lineProblem = null;
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index);
            if (line.isEmpty()) {
                continue;
            }
            itemCount++;
            // A problem of the whole submission wins over any line problem, so there is no need to read further.
            if (itemCount > MAX_LINES_PER_BATCH) {
                return Optional.of(new BatchProblem(ItemBatchProblem.TOO_MANY_LINES, 0));
            }
            if (lineProblem == null) {
                lineProblem = lineProblem(line, index + 1);
            }
        }
        if (itemCount == 0) {
            return Optional.of(new BatchProblem(ItemBatchProblem.EMPTY, 0));
        }
        return Optional.ofNullable(lineProblem);
    }

    /**
     * What is wrong with the content of one item, or empty when it can be stored. The content is trimmed by
     * {@link UserText#trim(String)} and checked like a line of a submission, with a line break inside it counting as
     * a control character; the problem carries line number 0.
     */
    static Optional<BatchProblem> contentProblem(String rawContent) {
        String trimmed = UserText.trim(rawContent);
        if (trimmed.isEmpty()) {
            return Optional.of(new BatchProblem(ItemBatchProblem.EMPTY, 0));
        }
        return Optional.ofNullable(lineProblem(trimmed, 0));
    }

    private static BatchProblem lineProblem(String trimmedLine, int lineNumber) {
        if (trimmedLine.length() > MAX_CONTENT_LENGTH) {
            return new BatchProblem(ItemBatchProblem.TOO_LONG, lineNumber);
        }
        // A tab inside the line is a control character too, as in a note name.
        if (UserText.containsControlCharacter(trimmedLine)) {
            return new BatchProblem(ItemBatchProblem.CONTROL_CHARACTER, lineNumber);
        }
        return null;
    }

    /** Every line of the submission, blank ones included, each trimmed; {@code null} gives one blank line. */
    private static List<String> trimmedLines(String rawText) {
        List<String> lines = new ArrayList<>();
        String text = rawText == null ? "" : rawText;
        for (String line : text.split("\\R", -1)) {
            lines.add(UserText.trim(line));
        }
        return lines;
    }

    /** A submission's trimmed lines, blank ones included, and its problem, if any. */
    private record Batch(List<String> lines, Optional<BatchProblem> problem) {

        Batch {
            lines = List.copyOf(lines);
        }
    }

    /**
     * Adds one item per non-blank line, in line order, each with the category the rule assigns within the note type,
     * without merging repeats: every line is stored, even one that repeats an item of the note. The same as
     * {@link #add} with merging off and automatic categories on.
     *
     * @return the note with all its items, or empty, with nothing stored, when the person may not reach the note
     * @throws IllegalArgumentException when {@link #batchProblem(String)} refuses the submission
     */
    @Transactional
    public Optional<NoteItemsResponse> addAll(long noteId, long userId, String rawText) {
        return add(noteId, userId, rawText, false, true).map(ItemAddResult::items);
    }

    /**
     * Adds a submission of one item per non-blank line, in line order. All items of one submission share one creation
     * instant.
     *
     * <p>With {@code merge}, a line that repeats an item ({@link DuplicateItemRule}) adds nothing: the first item of
     * the note in list order that it repeats, an item stored earlier by the same submission included, takes its place,
     * and comes back onto the list when it was ticked off. Without it every line is stored.
     *
     * <p>With {@code autoCategories} the rule assigns each new item's category within the note type; without it every
     * new item goes to {@link Category#OTHER}. The items automatic categories leave in {@link Category#OTHER} for lack
     * of a correction or a dictionary match are published as {@link ItemsLeftInOther}, for the model to place after
     * the commit ({@link ItemAutoCategorizer}).
     *
     * <p>A submission that stores an item or brings one back is a change of the note; one that only merges into items
     * already on the list is not.
     *
     * @return the note after the add with what was added and what was merged, or empty, with nothing stored, when the
     *     person may not reach the note
     * @throws IllegalArgumentException when {@link #batchProblem(String)} refuses the submission
     * @throws ApiProblemException 409, with nothing stored, when the note would get more than
     *     {@link LimitProperties#itemsPerNote} items; a merged line adds none
     */
    @Transactional
    public Optional<ItemAddResult> add(
            long noteId, long userId, String rawText, boolean merge, boolean autoCategories) {
        return add(noteId, userId, rawText, merge, autoCategories, null);
    }

    /**
     * Adds a submission as {@link #add(long, long, String, boolean, boolean)} does, with every new item in the category
     * {@code picked} by the person, when given. A line then repeats only an item of that category: a film and the book
     * it was made from may both be on the list.
     *
     * @throws IllegalArgumentException also when {@code picked} is not in the category set of the note type
     */
    @Transactional
    public Optional<ItemAddResult> add(
            long noteId, long userId, String rawText, boolean merge, boolean autoCategories, Category picked) {
        Batch batch = validated(rawText);
        // Both people adding the same line at once must not both miss the other's item, nor cross the limit together:
        // adds to a note go one at a time, each reading the items the previous one stored.
        Optional<NoteResponse> found = noteService.findForChange(noteId, userId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        NoteType type = found.get().type();
        requireCategoryOf(type, picked);
        long itemCount = itemRepository.countByNoteId(noteId);
        // Normalized once per call; items stored below join this list, after the items already in the note.
        List<CheckedItem> known = new ArrayList<>();
        if (merge) {
            for (Item item : itemRepository.findAllVisible(noteId, userId)) {
                known.add(new CheckedItem(item, signatureOf(type, item.getContent())));
            }
        }
        List<Long> added = new ArrayList<>();
        Map<Long, ItemMergeResponse> merged = new LinkedHashMap<>();
        List<ItemsLeftInOther.Entry> leftInOther = new ArrayList<>();
        boolean changed = false;
        Instant now = Instant.now(clock);
        for (String line : batch.lines()) {
            if (line.isEmpty()) {
                continue;
            }
            DuplicateItemRule.Signature signature = signatureOf(type, line);
            Optional<CheckedItem> repeated = merge ? firstRepeated(known, signature, picked) : Optional.empty();
            if (repeated.isPresent()) {
                Item item = repeated.get().item();
                boolean restored = item.isDone();
                if (restored) {
                    item.setDone(false);
                    changed = true;
                }
                merged.merge(
                        item.getId(),
                        new ItemMergeResponse(item.getId(), item.getContent(), restored),
                        (first, later) -> first.restored() ? first : later);
                continue;
            }
            // Rolls back what the earlier lines stored or brought back.
            requireRoomForItem(itemCount);
            itemCount++;
            Item created;
            if (picked != null) {
                created = Item.categorized(noteId, line, picked, userId, now);
            } else {
                Category category =
                        autoCategories ? categoryCorrectionService.categorize(userId, type, line) : Category.OTHER;
                created = new Item(noteId, line, category, userId, now);
            }
            // Saved one by one, so the identity is there for a later line that repeats this one.
            Item item = itemRepository.save(created);
            added.add(item.getId());
            known.add(new CheckedItem(item, signature));
            // Inne chosen by hand is an answer too; only Inne for lack of one goes to the model.
            if (autoCategories
                    && picked == null
                    && type.namesThings()
                    && item.getCategory() == Category.OTHER
                    && !categoryCorrectionService.remembers(userId, type, line)) {
                leftInOther.add(new ItemsLeftInOther.Entry(item.getId(), line));
            }
            changed = true;
        }
        if (changed) {
            noteService.recordChange(noteId, userId);
        }
        if (!leftInOther.isEmpty()) {
            events.publishEvent(new ItemsLeftInOther(
                    noteId, type, noteService.authorsFor(noteId, userId).keySet(), leftInOther));
        }
        return Optional.of(new ItemAddResult(grouped(found.get(), userId), added, List.copyOf(merged.values())));
    }

    /** How items of a list of {@code type} are compared for repeats. */
    private static DuplicateItemRule.Signature signatureOf(NoteType type, String content) {
        return type.namesThings()
                ? DuplicateItemRule.Signature.of(content)
                : DuplicateItemRule.Signature.ofText(content);
    }

    private static void requireCategoryOf(NoteType type, Category category) {
        if (category != null && !category.belongsTo(type)) {
            throw new IllegalArgumentException(category + " does not belong to " + type);
        }
    }

    /** The preview with no category picked, see {@link #preview(long, long, String, Category)}. */
    @Transactional(readOnly = true)
    public Optional<ItemPreviewResponse> preview(long noteId, long userId, String rawContent) {
        return preview(noteId, userId, rawContent, null);
    }

    /**
     * The category {@code rawContent} would get on the note, the one {@code picked} or else the rule's, and the item it would merge into, for the hint
     * above the field. Content longer than an item may be is cut to that length; blank content gets
     * {@link Category#OTHER} and repeats nothing.
     *
     * @return the preview, or empty when the person may not reach the note
     * @throws IllegalArgumentException when {@code picked} is not in the category set of the note type
     */
    @Transactional(readOnly = true)
    public Optional<ItemPreviewResponse> preview(long noteId, long userId, String rawContent, Category picked) {
        Optional<NoteResponse> found = noteService.findFor(noteId, userId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        String content = UserText.trim(rawContent == null ? "" : rawContent);
        if (content.length() > MAX_CONTENT_LENGTH) {
            content = content.substring(0, MAX_CONTENT_LENGTH);
        }
        NoteType type = found.get().type();
        requireCategoryOf(type, picked);
        Category category = picked != null ? picked : categoryCorrectionService.categorize(userId, type, content);
        DuplicateItemRule.Signature signature = signatureOf(type, content);
        ItemPreviewResponse.Duplicate duplicate = itemRepository.findAllVisible(noteId, userId).stream()
                .filter(item -> picked == null || item.getCategory() == picked)
                .filter(item -> signatureOf(type, item.getContent()).repeats(signature))
                .findFirst()
                .map(item -> new ItemPreviewResponse.Duplicate(item.getId(), item.getContent(), item.isDone()))
                .orElse(null);
        return Optional.of(new ItemPreviewResponse(category, duplicate));
    }

    /**
     * Brings a deleted item back, as the undo of a delete: a new item with the content, category and state it had.
     * The category counts as set by the user when it is not the one the rule would assign, so a later edit of the
     * content keeps it as before. The content is not checked for repeats, and the item joins the end of its group.
     *
     * @return the note with all its items, or empty, with nothing stored, when the person may not reach the note
     * @throws IllegalArgumentException when {@link #contentProblem(String)} refuses the content or the category is
     *     not in the category set of the note type
     * @throws ApiProblemException 409, with nothing stored, when the note already has
     *     {@link LimitProperties#itemsPerNote} items
     */
    @Transactional
    public Optional<NoteItemsResponse> restore(
            long noteId, long userId, String rawContent, Category category, boolean done) {
        Objects.requireNonNull(category, "category");
        contentProblem(rawContent).ifPresent(problem -> {
            throw new IllegalArgumentException("Content refused: " + problem);
        });
        String content = UserText.trim(rawContent);
        Optional<NoteResponse> found = noteService.findForChange(noteId, userId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        NoteType type = found.get().type();
        if (!category.belongsTo(type)) {
            throw new IllegalArgumentException(category + " does not belong to " + type);
        }
        requireRoomForItem(itemRepository.countByNoteId(noteId));
        boolean setByUser = category != categoryCorrectionService.categorize(userId, type, content);
        itemRepository.save(Item.restored(noteId, content, category, setByUser, done, userId, Instant.now(clock)));
        noteService.recordChange(noteId, userId);
        return Optional.of(grouped(found.get(), userId));
    }

    private void requireRoomForItem(long itemCount) {
        if (itemCount >= limits.itemsPerNote()) {
            throw ApiProblemException.refused(
                    HttpStatus.CONFLICT,
                    "ITEM_LIMIT",
                    "Lista może mieć najwyżej " + limits.itemsPerNote() + " pozycji.");
        }
    }

    /** The submission split into lines, or an exception when {@link #batchProblem(String)} refuses it. */
    private static Batch validated(String rawText) {
        Batch batch = split(rawText);
        batch.problem().ifPresent(problem -> {
            throw new IllegalArgumentException("Items refused: " + problem);
        });
        return batch;
    }

    private static Optional<CheckedItem> firstRepeated(
            List<CheckedItem> candidates, DuplicateItemRule.Signature signature, Category picked) {
        return candidates.stream()
                .filter(candidate -> picked == null || candidate.item().getCategory() == picked)
                .filter(candidate -> candidate.signature().repeats(signature))
                .findFirst();
    }

    /** An item with its normalized form, for the repeat check. */
    private record CheckedItem(Item item, DuplicateItemRule.Signature signature) {}

    /** The note with its items grouped by category, or empty when the person may not reach the note. */
    @Transactional(readOnly = true)
    public Optional<NoteItemsResponse> listFor(long noteId, long userId) {
        return noteService.findFor(noteId, userId).map(note -> grouped(note, userId));
    }

    /**
     * Stores the edited content, trimmed, and the category chosen for an item. The chosen category is compared with
     * the one the item is shown under:
     *
     * <ul>
     *   <li>another category is stored as set by the user, whether the content changed or not;
     *   <li>with the same category and changed content, a category the user set stays as it is, and a category the
     *       rule assigned is assigned by the rule again, for the new content;
     *   <li>with the same category and the same content nothing changes.
     * </ul>
     *
     * <p>Another category is also remembered as a correction for the content after the edit
     * ({@link CategoryCorrectionService#remember}), so later items with that content get it: those of both people when
     * the note is shared, those of this person alone when it is private.
     *
     * <p>When the content changed, the person is recorded as the one who last changed it, and the item's icon moves to
     * them; a new category alone moves nothing.
     *
     * <p>The content counts as changed when the trimmed content differs from the stored one exactly, case included, so
     * padding alone changes nothing. Repeats are not checked.
     *
     * <p>The content is checked before access, as in {@link #addAll}: a caller that must not tell a note out of reach
     * from a refused content, like {@code ItemController}, resolves access itself before it calls this method.
     *
     * @return the note with all its items after the edit, or empty, with nothing changed, when the person may not
     *     reach the note or the item does not belong to that note
     * @throws IllegalArgumentException when {@link #contentProblem(String)} refuses the content or the category is
     *     not in the category set of the note type
     */
    @Transactional
    public Optional<NoteItemsResponse> edit(long noteId, long itemId, long userId, String rawContent, Category chosen) {
        return edit(noteId, itemId, userId, rawContent, chosen, null);
    }

    /**
     * Edits the item as {@link #edit(long, long, long, String, Category)} does and, when {@code done} is given, ticks it
     * off or back on, all in one transaction: either everything is stored or nothing, and it counts as one change of
     * the note.
     */
    @Transactional
    public Optional<NoteItemsResponse> edit(
            long noteId, long itemId, long userId, String rawContent, Category chosen, Boolean done) {
        Objects.requireNonNull(chosen, "chosen");
        contentProblem(rawContent).ifPresent(problem -> {
            throw new IllegalArgumentException("Content refused: " + problem);
        });
        String content = UserText.trim(rawContent);
        Optional<NoteResponse> found = noteService.findForChange(noteId, userId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        NoteResponse note = found.get();
        if (!chosen.belongsTo(note.type())) {
            throw new IllegalArgumentException(chosen + " does not belong to " + note.type());
        }
        Optional<Item> foundItem = itemRepository.findByIdVisible(itemId, noteId, userId);
        if (foundItem.isEmpty()) {
            return Optional.empty();
        }
        Item item = foundItem.get();
        boolean contentChanged = !content.equals(item.getContent());
        // The managed entity is flushed by dirty checking, before the list query below reads the items.
        boolean categoryChanged = chosen != shownCategory(item, note.type());
        if (categoryChanged) {
            item.revise(content, chosen, true);
            // Choosing another category teaches the app: the next item with this content goes there too.
            categoryCorrectionService.remember(userId, note.type(), content, chosen, note.shared());
        } else if (contentChanged && item.isCategorySetByUser()) {
            item.revise(content, item.getCategory(), true);
        } else if (contentChanged) {
            item.revise(content, categoryCorrectionService.categorize(userId, note.type(), content), false);
        }
        // The icon of the item follows whoever wrote its current text; a new category alone does not move it.
        if (contentChanged) {
            item.recordContentEditBy(userId);
        }
        boolean doneChanged = done != null && done != item.isDone();
        if (doneChanged) {
            item.setDone(done);
        }
        // Saving the item as it was is no change, so the partner's badge stays off.
        if (contentChanged || categoryChanged || doneChanged) {
            noteService.recordChange(noteId, userId);
        }
        return Optional.of(grouped(note, userId));
    }

    /**
     * Ticks the item off, or back on. Setting the state the item already has changes nothing, so the partner's badge
     * stays off and the version stays.
     *
     * @return the note with all its items, or empty, with nothing changed, when the person may not reach the note or
     *     the item does not belong to that note
     */
    @Transactional
    public Optional<NoteItemsResponse> setDone(long noteId, long itemId, long userId, boolean done) {
        Optional<NoteResponse> found = noteService.findForChange(noteId, userId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Optional<Item> item = itemRepository.findByIdVisible(itemId, noteId, userId);
        if (item.isEmpty()) {
            return Optional.empty();
        }
        if (item.get().isDone() != done) {
            item.get().setDone(done);
            noteService.recordChange(noteId, userId);
        }
        return Optional.of(grouped(found.get(), userId));
    }

    /**
     * The version of what {@link #listFor} would answer now, without reading the items: the version of the note, the
     * category order of the pair and the people of the note. Empty when the person may not reach the note.
     */
    @Transactional(readOnly = true)
    public Optional<String> versionFor(long noteId, long userId) {
        return noteService.findFor(noteId, userId).flatMap(note -> noteService
                .versionOf(noteId, userId)
                .map(version -> versionOf(
                        version,
                        categoryOrderService.orderFor(userId, note.type()),
                        noteService.authorsFor(noteId, userId))));
    }

    /**
     * The note version with fingerprints of what the answer shows and no change of the note moves: the category order,
     * and the people with their names and avatars, which linking, splitting and the settings of either person change.
     */
    private static String versionOf(long noteVersion, List<Category> order, Map<Long, PersonResponse> people) {
        String names = order.stream().map(Category::name).collect(Collectors.joining(","));
        // Sorted, because the map comes in no order; an enum hashes differently after a restart, its name does not.
        String persons = people.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> entry.getKey() + ":" + entry.getValue().avatar().name() + ":"
                        + entry.getValue().name())
                .collect(Collectors.joining("\n"));
        return noteVersion + "-" + Integer.toHexString(names.hashCode()) + "-"
                + Integer.toHexString(persons.hashCode());
    }

    /**
     * Deletes an item of the note.
     *
     * @return the note with its remaining items, or empty, with nothing deleted, when the person may not reach
     *     the note or the item does not belong to that note
     */
    @Transactional
    public Optional<NoteItemsResponse> delete(long noteId, long itemId, long userId) {
        Optional<NoteResponse> found = noteService.findForChange(noteId, userId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Optional<Item> item = itemRepository.findByIdVisible(itemId, noteId, userId);
        if (item.isEmpty()) {
            return Optional.empty();
        }
        // Flushed before the list query below reads the items, so the deleted one is not among them.
        itemRepository.delete(item.get());
        noteService.recordChange(noteId, userId);
        return Optional.of(grouped(found.get(), userId));
    }

    /**
     * Deletes every item of the note, ticked off or not, for both people at once; the note itself stays. Clearing an
     * empty note changes nothing, so the partner's badge stays off and the version stays.
     *
     * @return the note without items, or empty, with nothing deleted, when the person may not reach the note
     */
    @Transactional
    public Optional<NoteItemsResponse> clear(long noteId, long userId) {
        Optional<NoteResponse> found = noteService.findForChange(noteId, userId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        if (itemRepository.deleteAllOf(noteId) > 0) {
            noteService.recordChange(noteId, userId);
        }
        return Optional.of(grouped(found.get(), userId));
    }

    /**
     * The category an item is shown under: its stored category, or other when that is outside the set of the
     * note type, so the item stays visible and can be edited.
     */
    private static Category shownCategory(Item item, NoteType type) {
        return item.getCategory().belongsTo(type) ? item.getCategory() : Category.OTHER;
    }

    /**
     * Groups the note's items in the category order of the pair, leaving out empty groups; a group keeps repository order. An
     * item is shown under {@link #shownCategory}, with the person who wrote its current content.
     */
    private NoteItemsResponse grouped(NoteResponse note, long userId) {
        // The version is read before the items, so a change made in between leaves it older than what is shown:
        // the next poll then answers in full rather than 304, and no change is missed.
        List<Category> categories = categoryOrderService.orderFor(userId, note.type());
        long noteVersion = noteService.versionOf(note.id(), userId).orElse(0L);
        Map<Long, PersonResponse> authors = noteService.authorsFor(note.id(), userId);
        String version = versionOf(noteVersion, categories, authors);
        Map<Category, List<ItemResponse>> itemsByCategory = new EnumMap<>(Category.class);
        for (Item item : itemRepository.findAllVisible(note.id(), userId)) {
            Category shown = shownCategory(item, note.type());
            itemsByCategory
                    .computeIfAbsent(shown, category -> new ArrayList<>())
                    .add(ItemResponse.from(item, shown, authors.get(item.getContentAuthor())));
        }
        List<ItemGroupResponse> groups = categories.stream()
                .filter(itemsByCategory::containsKey)
                .map(category -> new ItemGroupResponse(category, itemsByCategory.get(category)))
                .toList();
        List<PersonResponse> people = authors.values().stream()
                .sorted(Comparator.comparing(person -> !person.owner()))
                .toList();
        return new NoteItemsResponse(
                note,
                version,
                people,
                groups,
                categories.stream().map(CategoryResponse::of).toList());
    }
}
