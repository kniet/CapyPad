package kniet.capypad.category;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import kniet.capypad.note.NoteType;
import org.junit.jupiter.api.Test;

class CategoryTests {

    @Test
    void shouldListShoppingCategoriesInDesignOrderWhenTypeIsShopping() {
        assertThat(Category.forType(NoteType.SHOPPING))
                .containsExactly(
                        Category.PRODUCE,
                        Category.BAKERY,
                        Category.DAIRY,
                        Category.MEAT_FISH,
                        Category.DRY_GOODS,
                        Category.DRINKS,
                        Category.FROZEN,
                        Category.SWEETS_SNACKS,
                        Category.CHEMICALS_HYGIENE,
                        Category.OTHER);
    }

    @Test
    void shouldListPackingCategoriesInDesignOrderWhenTypeIsPacking() {
        assertThat(Category.forType(NoteType.PACKING))
                .containsExactly(
                        Category.DOCUMENTS,
                        Category.CLOTHES,
                        Category.COSMETICS,
                        Category.ELECTRONICS,
                        Category.FIRST_AID,
                        Category.GEAR,
                        Category.OTHER);
    }

    @Test
    void shouldListKindsWhenTypeIsEntertainment() {
        assertThat(Category.forType(NoteType.ENTERTAINMENT))
                .containsExactly(Category.MOVIES, Category.SERIES, Category.BOOKS, Category.GAMES, Category.OTHER);
    }

    @Test
    void shouldListOnlyOtherWhenTypeHasNoCategories() {
        assertThat(Category.forType(NoteType.TRAVEL)).containsExactly(Category.OTHER);
        assertThat(Category.forType(NoteType.OTHER)).containsExactly(Category.OTHER);
    }

    @Test
    void shouldCarryDesignLabelsWhenListingShoppingCategories() {
        assertThat(Category.forType(NoteType.SHOPPING).stream().map(Category::getLabel))
                .containsExactly(
                        "Warzywa i owoce",
                        "Pieczywo",
                        "Nabiał",
                        "Mięso i ryby",
                        "Produkty suche",
                        "Napoje",
                        "Mrożonki",
                        "Słodycze i przekąski",
                        "Chemia i higiena",
                        "Inne");
    }

    @Test
    void shouldCarryDesignLabelsWhenListingPackingCategories() {
        assertThat(Category.forType(NoteType.PACKING).stream().map(Category::getLabel))
                .containsExactly("Dokumenty", "Ubrania", "Kosmetyki", "Elektronika", "Apteczka", "Sprzęt", "Inne");
    }

    @Test
    void shouldCarryDesignHuesWhenCategoryHasColour() {
        assertThat(Category.PRODUCE.getHue()).isEqualTo(145);
        assertThat(Category.DAIRY.getHue()).isEqualTo(235);
        assertThat(Category.CHEMICALS_HYGIENE.getHue()).isEqualTo(295);
        assertThat(Category.DOCUMENTS.getHue()).isEqualTo(60);
        assertThat(Category.COSMETICS.getHue()).isEqualTo(330);
        assertThat(Category.GEAR.getHue()).isEqualTo(145);
    }

    @Test
    void shouldHaveNoHueWhenCategoryIsOther() {
        assertThat(Category.OTHER.getHue()).isNull();
    }

    @Test
    void shouldHaveUniqueLabelsWhenComparingAllCategories() {
        assertThat(Arrays.stream(Category.values()).map(Category::getLabel)).doesNotHaveDuplicates();
    }

    @Test
    void shouldRejectCategoryWhenItBelongsToOtherType() {
        assertThat(Category.DAIRY.belongsTo(NoteType.SHOPPING)).isTrue();
        assertThat(Category.DAIRY.belongsTo(NoteType.PACKING)).isFalse();
        assertThat(Category.ELECTRONICS.belongsTo(NoteType.PACKING)).isTrue();
        assertThat(Category.ELECTRONICS.belongsTo(NoteType.SHOPPING)).isFalse();
    }

    @Test
    void shouldAcceptOtherWhenCheckingEitherType() {
        assertThat(Category.OTHER.belongsTo(NoteType.SHOPPING)).isTrue();
        assertThat(Category.OTHER.belongsTo(NoteType.PACKING)).isTrue();
    }
}
