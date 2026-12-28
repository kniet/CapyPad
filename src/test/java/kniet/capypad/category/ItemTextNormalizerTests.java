package kniet.capypad.category;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ItemTextNormalizerTests {

    @Test
    void shouldGiveSameResultWhenOnlyCaseAndInflectionDiffer() {
        assertThat(ItemTextNormalizer.normalize("Mleka")).isEqualTo(ItemTextNormalizer.normalize("mleko"));
    }

    @Test
    void shouldDropQuantityWhenContentCarriesAmountAndUnit() {
        assertThat(ItemTextNormalizer.normalize("mleko 2l")).isEqualTo(List.of(Set.of("mleko")));
        assertThat(ItemTextNormalizer.normalize("2 l mleka")).isEqualTo(List.of(Set.of("mleko")));
    }

    @Test
    void shouldFoldCompatibilityFormsWhenContentUsesFullWidthCharacters() {
        assertThat(ItemTextNormalizer.normalize("２ｌ mleka")).isEqualTo(List.of(Set.of("mleko")));
    }

    @Test
    void shouldKeepTwoWordsWhenAdjectiveFollowsNoun() {
        assertThat(ItemTextNormalizer.normalize("mleko kokosowe")).hasSize(2);
    }

    @Test
    void shouldKeepOneWordWhenWordContainsHyphen() {
        assertThat(ItemTextNormalizer.normalize("coca-cola")).hasSize(1);
    }

    @Test
    void shouldTellWordsKnownToDictionaryFromUnknownOnes() {
        // "paprykarz" is a word of its own, not a misspelt "papryka"; "pomidorry" is no word at all.
        assertThat(ItemTextNormalizer.words("paprykarz pomidorry"))
                .containsExactly(
                        new ItemTextNormalizer.Word(Set.of("paprykarz"), true),
                        new ItemTextNormalizer.Word(Set.of("pomidorry"), false));
    }

    @Test
    void shouldStripHyphensWhenTheyEdgeAWord() {
        assertThat(ItemTextNormalizer.normalize("- mleko -")).isEqualTo(List.of(Set.of("mleko")));
    }

    @Test
    void shouldPreferNounLemmasWhenWordAlsoHasVerbReading() {
        assertThat(ItemTextNormalizer.normalize("sól"))
                .singleElement()
                .satisfies(lemmas -> assertThat(lemmas).contains("sól").doesNotContain("solić"));
    }

    @Test
    void shouldUseWordItselfWhenDictionaryDoesNotKnowIt() {
        assertThat(ItemTextNormalizer.normalize("powerbank")).isEqualTo(List.of(Set.of("powerbank")));
    }

    @Test
    void shouldReturnEmptyListWhenContentHasOnlyQuantity() {
        assertThat(ItemTextNormalizer.normalize("2 l")).isEmpty();
    }

    @Test
    void shouldDropUnitWordsWhenTheyStandAlone() {
        assertThat(ItemTextNormalizer.normalize("jajka 10 szt")).isEqualTo(List.of(Set.of("jajko")));
        assertThat(ItemTextNormalizer.normalize("masło x2")).isEqualTo(List.of(Set.of("masło")));
    }

    @Test
    void shouldFoldPolishLettersWhenNormalizingFolded() {
        assertThat(ItemTextNormalizer.normalizeFolded("Mydło 2 szt")).isEqualTo(List.of(Set.of("mydlo")));
        assertThat(ItemTextNormalizer.normalizeFolded("żółty ser")).isEqualTo(List.of(Set.of("zolty"), Set.of("ser")));
    }
}
