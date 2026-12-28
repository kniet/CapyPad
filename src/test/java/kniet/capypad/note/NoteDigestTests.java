package kniet.capypad.note;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import kniet.capypad.note.NoteDigest.Entry;
import org.junit.jupiter.api.Test;

class NoteDigestTests {

    @Test
    void shouldCountAllAndOpenItemsWhenSomeAreDone() {
        NoteDigest digest =
                NoteDigest.of(List.of(new Entry("mleko", false), new Entry("chleb", true), new Entry("ser", false)));

        assertThat(digest.itemCount()).isEqualTo(3);
        assertThat(digest.openCount()).isEqualTo(2);
    }

    @Test
    void shouldPreviewFirstThreeOpenItemsInListOrder() {
        NoteDigest digest = NoteDigest.of(List.of(
                new Entry("mleko", true),
                new Entry("chleb", false),
                new Entry("ser", false),
                new Entry("jajka", true),
                new Entry("masło", false),
                new Entry("woda", false)));

        assertThat(digest.preview()).containsExactly("chleb", "ser", "masło");
    }

    @Test
    void shouldKeepEveryContentForSearchWhetherDoneOrNot() {
        NoteDigest digest = NoteDigest.of(List.of(new Entry("mleko", true), new Entry("chleb", false)));

        assertThat(digest.contents()).containsExactly("mleko", "chleb");
    }

    @Test
    void shouldPreviewNothingWhenAllItemsDone() {
        NoteDigest digest = NoteDigest.of(List.of(new Entry("mleko", true)));

        assertThat(digest.openCount()).isZero();
        assertThat(digest.preview()).isEmpty();
    }

    @Test
    void shouldBeEmptyWhenNoteHasNoItems() {
        assertThat(NoteDigest.EMPTY.itemCount()).isZero();
        assertThat(NoteDigest.EMPTY.openCount()).isZero();
        assertThat(NoteDigest.EMPTY.preview()).isEmpty();
        assertThat(NoteDigest.EMPTY.contents()).isEmpty();
    }
}
