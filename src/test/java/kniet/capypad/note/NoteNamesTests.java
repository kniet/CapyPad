package kniet.capypad.note;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class NoteNamesTests {

    @Test
    void shouldReturnBaseNameWhenNoNameTaken() {
        assertThat(NoteNames.defaultName(NoteType.SHOPPING, Set.of())).isEqualTo("Nowe zakupy");
        assertThat(NoteNames.defaultName(NoteType.PACKING, Set.of())).isEqualTo("Nowy wyjazd");
        assertThat(NoteNames.defaultName(NoteType.ENTERTAINMENT, Set.of())).isEqualTo("Nowa rozrywka");
        assertThat(NoteNames.defaultName(NoteType.TRAVEL, Set.of())).isEqualTo("Nowe podróże");
        assertThat(NoteNames.defaultName(NoteType.OTHER, Set.of())).isEqualTo("Nowa lista");
    }

    @Test
    void shouldNumberFromTwoWhenBaseNameTaken() {
        assertThat(NoteNames.defaultName(NoteType.SHOPPING, Set.of("Nowe zakupy")))
                .isEqualTo("Nowe zakupy 2");
    }

    @Test
    void shouldFillFirstGapWhenMiddleNumberFree() {
        assertThat(NoteNames.defaultName(NoteType.SHOPPING, Set.of("Nowe zakupy", "Nowe zakupy 3")))
                .isEqualTo("Nowe zakupy 2");
        assertThat(NoteNames.defaultName(NoteType.PACKING, List.of("Nowy wyjazd", "Nowy wyjazd 2", "Nowy wyjazd 4")))
                .isEqualTo("Nowy wyjazd 3");
    }

    @Test
    void shouldReturnBaseNameWhenOnlyOtherTypeNamesTaken() {
        assertThat(NoteNames.defaultName(NoteType.SHOPPING, Set.of("Nowy wyjazd", "Nowy wyjazd 2")))
                .isEqualTo("Nowe zakupy");
    }

    @Test
    void shouldCompareNamesCaseSensitivelyWhenCheckingTaken() {
        assertThat(NoteNames.defaultName(NoteType.SHOPPING, Set.of("nowe zakupy", "NOWE ZAKUPY 2")))
                .isEqualTo("Nowe zakupy");
    }
}
