package kniet.capypad.item;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import kniet.capypad.config.LimitProperties;
import org.springframework.stereotype.Service;

/**
 * How many items the AI model may be asked about: per pair and in total in a day ({@link LimitProperties}), and how
 * many of one pair may wait or run at once, so that one pair can neither spend the provider quota of everyone nor
 * fill the queue they share.
 *
 * <p>The counters live in memory only: a restart of the app, which every update is, starts them at zero, so on such a
 * day the model can be asked more often. The limits hold for one instance of the app. A day is a UTC day.
 *
 * <p>Every item counts for both people of a pair, and a pair is out of budget as soon as either of them is, so
 * splitting and linking again gives nobody a new budget.
 */
@Service
class AiCallBudget {

    /** Most items of one pair that wait or run at once: half of the shared queue, two full adds. */
    static final int MAX_PENDING_PER_PAIR = ItemAutoCategorizer.QUEUE_CAPACITY / 2;

    private final LimitProperties limits;
    private final Clock clock;

    private final Map<Long, Integer> askedToday = new HashMap<>();
    private final Map<Long, Integer> pending = new HashMap<>();
    private int totalToday;
    private LocalDate day;

    AiCallBudget(LimitProperties limits, Clock clock) {
        this.limits = limits;
        this.clock = clock;
    }

    /** Whether one more item may go to the model, and otherwise why not. */
    enum Decision {
        /** Counted; the caller must call {@link #finished} or {@link #giveBack}. */
        GRANTED,
        /** The pair has used up its day. */
        PAIR_DAY_SPENT,
        /** Everyone together has used up the day. */
        DAY_SPENT,
        /** Too many items of the pair already wait. */
        PAIR_QUEUE_FULL
    }

    /** Counts one item of the pair, when it may still go to the model. */
    synchronized Decision take(Set<Long> people) {
        startNewDay();
        if (reached(askedToday, people, limits.aiCallsPerPairPerDay())) {
            return Decision.PAIR_DAY_SPENT;
        }
        if (totalToday >= limits.aiCallsPerDay()) {
            return Decision.DAY_SPENT;
        }
        if (reached(pending, people, MAX_PENDING_PER_PAIR)) {
            return Decision.PAIR_QUEUE_FULL;
        }
        totalToday++;
        people.forEach(personId -> {
            askedToday.merge(personId, 1, Integer::sum);
            pending.merge(personId, 1, Integer::sum);
        });
        return Decision.GRANTED;
    }

    /** The model has answered about a granted item, or failed to: it no longer waits, but stays counted. */
    synchronized void finished(Set<Long> people) {
        people.forEach(personId -> decrement(pending, personId));
    }

    /** A granted item never went to the model: nothing of it stays counted. */
    synchronized void giveBack(Set<Long> people) {
        finished(people);
        totalToday = Math.max(0, totalToday - 1);
        people.forEach(personId -> decrement(askedToday, personId));
    }

    private void startNewDay() {
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        if (!today.equals(day)) {
            day = today;
            totalToday = 0;
            askedToday.clear();
        }
    }

    private static boolean reached(Map<Long, Integer> counts, Set<Long> people, int limit) {
        return people.stream().anyMatch(personId -> counts.getOrDefault(personId, 0) >= limit);
    }

    private static void decrement(Map<Long, Integer> counts, long personId) {
        counts.computeIfPresent(personId, (id, count) -> count > 1 ? count - 1 : null);
    }
}
