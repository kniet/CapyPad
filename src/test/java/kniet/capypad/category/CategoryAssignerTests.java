package kniet.capypad.category;

import static org.assertj.core.api.Assertions.assertThat;

import kniet.capypad.note.NoteType;
import org.junit.jupiter.api.Test;

class CategoryAssignerTests {

    private final CategoryAssigner assigner = new CategoryAssigner();

    @Test
    void shouldAssignDairyWhenShoppingItemIsMilkWithQuantity() {
        assertThat(assigner.assign(NoteType.SHOPPING, "mleko 2l")).isEqualTo(Category.DAIRY);
    }

    @Test
    void shouldAssignDairyWhenShoppingItemIsCapitalisedPlural() {
        assertThat(assigner.assign(NoteType.SHOPPING, "Jajka")).isEqualTo(Category.DAIRY);
    }

    @Test
    void shouldAssignProduceWhenShoppingItemIsInflectedVegetable() {
        assertThat(assigner.assign(NoteType.SHOPPING, "pomidory")).isEqualTo(Category.PRODUCE);
    }

    @Test
    void shouldAssignChemicalsWhenShoppingItemIsToiletPaper() {
        assertThat(assigner.assign(NoteType.SHOPPING, "papier toaletowy")).isEqualTo(Category.CHEMICALS_HYGIENE);
    }

    @Test
    void shouldPreferPhraseWhenPhraseContainsShorterKeyword() {
        assertThat(assigner.assign(NoteType.SHOPPING, "mleko kokosowe")).isEqualTo(Category.DRY_GOODS);
    }

    @Test
    void shouldPreferPhraseWhenFirstWordAloneBelongsToOtherShoppingCategory() {
        assertThat(assigner.assign(NoteType.SHOPPING, "woda micelarna")).isEqualTo(Category.CHEMICALS_HYGIENE);
    }

    @Test
    void shouldPreferPhraseWhenFirstWordAloneBelongsToOtherPackingCategory() {
        assertThat(assigner.assign(NoteType.PACKING, "karty do gry")).isEqualTo(Category.GEAR);
    }

    @Test
    void shouldAssignElectronicsWhenPackingItemIsPhoneCharger() {
        assertThat(assigner.assign(NoteType.PACKING, "ładowarka do telefonu")).isEqualTo(Category.ELECTRONICS);
    }

    @Test
    void shouldAssignElectronicsWhenPackingItemIsUnknownToMorfologik() {
        assertThat(assigner.assign(NoteType.PACKING, "powerbank")).isEqualTo(Category.ELECTRONICS);
    }

    @Test
    void shouldNotAssignPackingCategoryWhenChargerIsOnShoppingNote() {
        assertThat(assigner.assign(NoteType.SHOPPING, "ładowarka")).isEqualTo(Category.OTHER);
    }

    @Test
    void shouldAssignOtherWhenMilkIsOnPackingNote() {
        assertThat(assigner.assign(NoteType.PACKING, "mleko")).isEqualTo(Category.OTHER);
    }

    @Test
    void shouldAssignOtherWhenWordIsUnknown() {
        assertThat(assigner.assign(NoteType.SHOPPING, "xyzzy")).isEqualTo(Category.OTHER);
    }

    @Test
    void shouldAssignOtherWhenContentHasNoMeaningfulWords() {
        assertThat(assigner.assign(NoteType.SHOPPING, "2 l")).isEqualTo(Category.OTHER);
    }

    @Test
    void shouldAssignPhraseCategoryWhenPackingItemIsFirstWordOfPhrase() {
        assertThat(assigner.assign(NoteType.PACKING, "szczotka")).isEqualTo(Category.COSMETICS);
        assertThat(assigner.assign(NoteType.PACKING, "Szczotkę")).isEqualTo(Category.COSMETICS);
        assertThat(assigner.assign(NoteType.PACKING, "maszynka")).isEqualTo(Category.COSMETICS);
        assertThat(assigner.assign(NoteType.PACKING, "suszarka")).isEqualTo(Category.ELECTRONICS);
        assertThat(assigner.assign(NoteType.PACKING, "strój")).isEqualTo(Category.CLOTHES);
    }

    @Test
    void shouldAssignPhraseCategoryWhenShoppingItemIsFirstWordOfPhrase() {
        assertThat(assigner.assign(NoteType.SHOPPING, "płyn")).isEqualTo(Category.CHEMICALS_HYGIENE);
        assertThat(assigner.assign(NoteType.SHOPPING, "folia")).isEqualTo(Category.CHEMICALS_HYGIENE);
    }

    @Test
    void shouldAssignPhraseCategoryWhenFirstWordOfPhraseComesWithOtherWords() {
        assertThat(assigner.assign(NoteType.PACKING, "mała szczotka")).isEqualTo(Category.COSMETICS);
    }

    @Test
    void shouldPreferWholeKeywordWhenContentAlsoHoldsFirstWordOfPhrase() {
        // "buty" is a whole clothes keyword, so it beats "szczotka" as the first word of "szczotka do włosów".
        assertThat(assigner.assign(NoteType.PACKING, "szczotka do butów")).isEqualTo(Category.CLOTHES);
    }

    @Test
    void shouldAssignOtherWhenFirstWordStartsPhrasesOfDifferentCategories() {
        // "woda toaletowa" is cosmetics, "woda utleniona" is first aid.
        assertThat(assigner.assign(NoteType.PACKING, "woda")).isEqualTo(Category.OTHER);
    }

    @Test
    void shouldPreferWholeKeywordWhenWordIsAlsoFirstWordOfPhrase() {
        // "karta pamięci" is electronics, but "karta" on its own is documents.
        assertThat(assigner.assign(NoteType.PACKING, "karta")).isEqualTo(Category.DOCUMENTS);
    }

    @Test
    void shouldNotUseFirstWordOfPhraseFromOtherNoteType() {
        // "szczotka do włosów" is only a packing keyword.
        assertThat(assigner.assign(NoteType.SHOPPING, "szczotka")).isEqualTo(Category.OTHER);
    }

    @Test
    void shouldTolerateOneTypoWhenWordHasFiveToSevenLetters() {
        assertThat(assigner.assign(NoteType.SHOPPING, "mlekp")).isEqualTo(Category.DAIRY);
        assertThat(assigner.assign(NoteType.SHOPPING, "chlep")).isEqualTo(Category.BAKERY);
        // A swap of two neighbouring letters counts as one typo.
        assertThat(assigner.assign(NoteType.SHOPPING, "jogrut")).isEqualTo(Category.DAIRY);
    }

    @Test
    void shouldTolerateTwoTyposWhenWordHasEightOrMoreLetters() {
        assertThat(assigner.assign(NoteType.SHOPPING, "pomidorry")).isEqualTo(Category.PRODUCE);
    }

    @Test
    void shouldNotTreatKnownWordAsTypoWhenItIsCloseToKeyword() {
        // Two letters away from "papryka", but a word of its own that the dictionary knows: not a typo.
        assertThat(assigner.assign(NoteType.SHOPPING, "paprykarz")).isNotEqualTo(Category.PRODUCE);
    }

    @Test
    void shouldIgnoreMissingDiacriticsWhenCountingTypos() {
        assertThat(assigner.assign(NoteType.SHOPPING, "jablka")).isEqualTo(Category.PRODUCE);
    }

    @Test
    void shouldNotTolerateTyposWhenWordHasFourLettersOrFewer() {
        assertThat(assigner.assign(NoteType.SHOPPING, "kasa")).isEqualTo(Category.OTHER);
        assertThat(assigner.assign(NoteType.SHOPPING, "sej")).isEqualTo(Category.OTHER);
        assertThat(assigner.assign(NoteType.SHOPPING, "rok")).isEqualTo(Category.OTHER);
    }

    @Test
    void shouldNotTolerateSecondTypoWhenWordHasFiveToSevenLetters() {
        assertThat(assigner.assign(NoteType.SHOPPING, "mlakp")).isEqualTo(Category.OTHER);
    }

    @Test
    void shouldPreferExactMatchWhenAnotherKeywordIsOneTypoAway() {
        // "cebula" is an exact keyword; no fuzzy neighbour may win over it.
        assertThat(assigner.assign(NoteType.SHOPPING, "cebula")).isEqualTo(Category.PRODUCE);
        assertThat(assigner.assign(NoteType.PACKING, "szczotka")).isEqualTo(Category.COSMETICS);
    }

    @Test
    void shouldMatchPhraseWhenOneOfItsWordsHasTypo() {
        assertThat(assigner.assign(NoteType.SHOPPING, "mlekp kokosowe")).isEqualTo(Category.DRY_GOODS);
    }

    @Test
    void shouldPreferEarliestMatchWhenTwoKeywordsHaveSameLength() {
        assertThat(assigner.assign(NoteType.SHOPPING, "ser i szynka")).isEqualTo(Category.DAIRY);
        assertThat(assigner.assign(NoteType.SHOPPING, "szynka i ser")).isEqualTo(Category.MEAT_FISH);
    }

    @Test
    void shouldAssignDrinksWhenShoppingItemIsCoffeeOrTea() {
        assertThat(assigner.assign(NoteType.SHOPPING, "kawa")).isEqualTo(Category.DRINKS);
        assertThat(assigner.assign(NoteType.SHOPPING, "Herbata")).isEqualTo(Category.DRINKS);
        assertThat(assigner.assign(NoteType.SHOPPING, "kawy")).isEqualTo(Category.DRINKS);
    }

    @Test
    void shouldAssignChemicalsWhenSoapIsTypedWithoutPolishLetters() {
        assertThat(assigner.assign(NoteType.SHOPPING, "mydlo")).isEqualTo(Category.CHEMICALS_HYGIENE);
        assertThat(assigner.assign(NoteType.SHOPPING, "Mydlo")).isEqualTo(Category.CHEMICALS_HYGIENE);
    }
}
