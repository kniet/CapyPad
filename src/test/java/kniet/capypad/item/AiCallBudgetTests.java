package kniet.capypad.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.util.Set;
import kniet.capypad.config.LimitProperties;
import kniet.capypad.item.AiCallBudget.Decision;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AiCallBudgetTests {

    private static final Set<Long> PAIR = Set.of(1L, 2L);
    private static final Set<Long> OTHER = Set.of(3L);

    private final Clock clock = mock(Clock.class);

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(Instant.parse("2026-01-01T23:59:00Z"));
    }

    @Test
    void shouldRefusePairButNotOthersWhenPairSpentItsDay() {
        AiCallBudget budget = budget(2, 10);

        assertThat(ask(budget, PAIR)).isEqualTo(Decision.GRANTED);
        assertThat(ask(budget, PAIR)).isEqualTo(Decision.GRANTED);

        assertThat(ask(budget, PAIR)).isEqualTo(Decision.PAIR_DAY_SPENT);
        assertThat(ask(budget, OTHER)).isEqualTo(Decision.GRANTED);
    }

    @Test
    void shouldKeepCountOfPersonWhenPairSplitsOrChanges() {
        AiCallBudget budget = budget(1, 10);
        ask(budget, PAIR);

        assertThat(ask(budget, Set.of(1L))).isEqualTo(Decision.PAIR_DAY_SPENT);
        assertThat(ask(budget, Set.of(2L))).isEqualTo(Decision.PAIR_DAY_SPENT);
        assertThat(ask(budget, Set.of(2L, 3L))).isEqualTo(Decision.PAIR_DAY_SPENT);
        assertThat(ask(budget, OTHER)).isEqualTo(Decision.GRANTED);
    }

    @Test
    void shouldRefuseEveryoneWhenDayIsSpentAndStartAnewNextDay() {
        AiCallBudget budget = budget(1, 2);
        ask(budget, PAIR);
        ask(budget, OTHER);

        assertThat(ask(budget, Set.of(4L))).isEqualTo(Decision.DAY_SPENT);

        when(clock.instant()).thenReturn(Instant.parse("2026-01-02T00:00:00Z"));
        assertThat(ask(budget, PAIR)).isEqualTo(Decision.GRANTED);
        assertThat(ask(budget, Set.of(4L))).isEqualTo(Decision.GRANTED);
    }

    @Test
    void shouldRefusePairWhenTooManyOfItsItemsWait() {
        AiCallBudget budget = budget(1000, 1000);
        for (int i = 0; i < AiCallBudget.MAX_PENDING_PER_PAIR; i++) {
            assertThat(budget.take(PAIR)).isEqualTo(Decision.GRANTED);
        }

        assertThat(budget.take(PAIR)).isEqualTo(Decision.PAIR_QUEUE_FULL);
        assertThat(budget.take(OTHER)).isEqualTo(Decision.GRANTED);

        budget.finished(PAIR);
        assertThat(budget.take(PAIR)).isEqualTo(Decision.GRANTED);
    }

    @Test
    void shouldNotCountItemWhenGivenBack() {
        AiCallBudget budget = budget(1, 1);
        assertThat(budget.take(PAIR)).isEqualTo(Decision.GRANTED);

        budget.giveBack(PAIR);

        assertThat(ask(budget, PAIR)).isEqualTo(Decision.GRANTED);
        assertThat(ask(budget, PAIR)).isEqualTo(Decision.PAIR_DAY_SPENT);
    }

    /** Takes and, when granted, finishes at once, so nothing waits. */
    private static Decision ask(AiCallBudget budget, Set<Long> people) {
        Decision decision = budget.take(people);
        if (decision == Decision.GRANTED) {
            budget.finished(people);
        }
        return decision;
    }

    private AiCallBudget budget(int perPair, int total) {
        return new AiCallBudget(new LimitProperties(1000, 200, 2000, perPair, total), clock);
    }
}
