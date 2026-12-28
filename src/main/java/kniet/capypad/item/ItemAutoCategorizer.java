package kniet.capypad.item;

import jakarta.annotation.PreDestroy;
import kniet.capypad.category.Category;
import kniet.capypad.category.CategoryClassifier;
import kniet.capypad.note.NoteService;
import kniet.capypad.note.NoteType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The third categorization layer, after the add: asks the {@link CategoryClassifier} about the items an add left in
 * {@link Category#OTHER}, a few at a time, on background threads of its own once the add has committed, so neither the
 * add nor its answer waits for the model, and a burst of adds only makes the queue longer. An item moves only while it
 * still exists, is still in {@link Category#OTHER} with the category not picked by a person, and keeps the content the
 * model was asked about; a move steps the note version forward, so a polling app sees it, without lighting up the
 * partner's change badge. {@link AiCallBudget} limits how many items go to the model; the rest stay in Inne.
 */
@Service
public class ItemAutoCategorizer {

    private static final Logger log = LoggerFactory.getLogger(ItemAutoCategorizer.class);

    /** How many items the model is asked about at once, over all lists: it may take seconds to answer. */
    static final int PARALLEL_REQUESTS = 4;

    /** How many items may wait, four full adds; what comes on top of that stays in Inne. */
    static final int QUEUE_CAPACITY = 4 * ItemService.MAX_LINES_PER_BATCH;

    private final CategoryClassifier categoryClassifier;
    private final ItemRepository itemRepository;
    private final NoteService noteService;
    private final AiCallBudget budget;
    private final TransactionTemplate transactionTemplate;
    private final ThreadPoolTaskExecutor executor;

    ItemAutoCategorizer(
            CategoryClassifier categoryClassifier,
            ItemRepository itemRepository,
            NoteService noteService,
            AiCallBudget budget,
            PlatformTransactionManager transactionManager) {
        this.categoryClassifier = categoryClassifier;
        this.itemRepository = itemRepository;
        this.noteService = noteService;
        this.budget = budget;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.executor = executor();
    }

    private static ThreadPoolTaskExecutor executor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("ai-categories-");
        executor.setCorePoolSize(PARALLEL_REQUESTS);
        executor.setMaxPoolSize(PARALLEL_REQUESTS);
        executor.setQueueCapacity(QUEUE_CAPACITY);
        // On shutdown the queue is dropped and running requests are interrupted; this only lets them wind down.
        executor.setAwaitTerminationSeconds(5);
        executor.initialize();
        return executor;
    }

    /** Stops asking; the items not yet moved stay in Inne. */
    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }

    /** Queues the items of the event, in its order, after the add that published it commits; never waits. */
    @TransactionalEventListener
    public void onItemsLeftInOther(ItemsLeftInOther event) {
        if (!categoryClassifier.enabled()) {
            return;
        }
        int queued = 0;
        for (ItemsLeftInOther.Entry entry : event.items()) {
            AiCallBudget.Decision decision = budget.take(event.people());
            if (decision != AiCallBudget.Decision.GRANTED) {
                // Never the content of an item, only how many and why.
                log.warn(
                        "No budget for the AI model ({}); {} items stay in Inne",
                        decision,
                        event.items().size() - queued);
                return;
            }
            if (!queue(event, entry)) {
                budget.giveBack(event.people());
                log.warn(
                        "Too many items wait for the AI model; {} stay in Inne",
                        event.items().size() - queued);
                return;
            }
            queued++;
        }
    }

    /** Queues one item whose budget is taken; false when the queue is full. */
    private boolean queue(ItemsLeftInOther event, ItemsLeftInOther.Entry entry) {
        try {
            executor.execute(() -> {
                try {
                    categorize(event.noteId(), event.type(), entry);
                } finally {
                    budget.finished(event.people());
                }
            });
            return true;
        } catch (TaskRejectedException full) {
            return false;
        }
    }

    /** Asks the model about one item and moves it when the model places it. */
    void categorize(long noteId, NoteType type, ItemsLeftInOther.Entry entry) {
        try {
            categoryClassifier
                    .classify(type, entry.content())
                    .filter(category -> category != Category.OTHER && category.belongsTo(type))
                    .ifPresent(category -> move(noteId, entry, category));
        } catch (RuntimeException failed) {
            log.warn(
                    "Categorizing an item failed ({}); it stays in Inne",
                    failed.getClass().getSimpleName());
        }
    }

    private void move(long noteId, ItemsLeftInOther.Entry entry, Category category) {
        transactionTemplate.executeWithoutResult(status -> {
            // The note before the item, like every change made by hand, so the two never wait for each other.
            noteService.lockForChange(noteId);
            if (itemRepository.moveFromOther(entry.itemId(), entry.content(), category, Category.OTHER) == 1) {
                noteService.bumpVersion(noteId);
            }
        });
    }
}
