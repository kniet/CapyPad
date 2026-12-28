package kniet.capypad.category;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CorrectionKeyTests {

    @Test
    void shouldGiveSameKeyWhenContentIsAnotherFormOfSameWord() {
        assertThat(CorrectionKey.of("Mleka")).isEqualTo(CorrectionKey.of("Mleko"));
        assertThat(CorrectionKey.of("pomidorów")).isEqualTo(CorrectionKey.of("Pomidor"));
        assertThat(CorrectionKey.of("Jajka")).isEqualTo(CorrectionKey.of("jajko"));
    }

    @Test
    void shouldLowerCaseAndDropDiacriticsWhenContentHasThem() {
        assertThat(CorrectionKey.of("Żółty Ser")).isEqualTo(CorrectionKey.of("zolty ser"));
        assertThat(CorrectionKey.of("ŁADOWARKA")).isEqualTo("ladowarka");
    }

    @Test
    void shouldIgnoreQuantitiesAndSpacingWhenContentHasThem() {
        assertThat(CorrectionKey.of("  Mleko \t 2 l ")).isEqualTo(CorrectionKey.of("mleko"));
    }

    @Test
    void shouldKeepWordOrderWhenContentHasSeveralWords() {
        assertThat(CorrectionKey.of("mleko owsiane")).isNotEqualTo(CorrectionKey.of("owsiane mleko"));
    }

    @Test
    void shouldNotTolerateTyposWhenContentIsMisspelt() {
        assertThat(CorrectionKey.of("mlekp")).isNotEqualTo(CorrectionKey.of("mleko"));
    }

    @Test
    void shouldFallBackToTypedFormWhenContentHasNoMeaningfulWords() {
        assertThat(CorrectionKey.of(" 2  L ")).isEqualTo("2 l");
    }

    @Test
    void shouldBeEmptyWhenContentIsBlank() {
        assertThat(CorrectionKey.of("   ")).isEmpty();
    }
}
