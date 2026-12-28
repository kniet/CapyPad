package kniet.capypad.category;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import kniet.capypad.note.NoteType;
import org.junit.jupiter.api.Test;

class CategoryOrdersTests {

    @Test
    void shouldGiveDefaultOrderWhenNothingIsStored() {
        assertThat(CategoryOrders.parse(NoteType.PACKING, null)).isEqualTo(Category.forType(NoteType.PACKING));
    }

    @Test
    void shouldKeepStoredOrderWhenItHoldsEveryCategory() {
        List<Category> reversed = new ArrayList<>(Category.forType(NoteType.SHOPPING));
        java.util.Collections.reverse(reversed);

        assertThat(CategoryOrders.parse(NoteType.SHOPPING, CategoryOrders.format(reversed)))
                .isEqualTo(reversed);
    }

    @Test
    void shouldSkipUnknownAndForeignNamesAndAppendMissingWhenStoredOrderIsStale() {
        assertThat(CategoryOrders.parse(NoteType.PACKING, "GEAR,PANTRY,DAIRY,GEAR,OTHER,DOCUMENTS"))
                .containsExactly(
                        Category.GEAR,
                        Category.OTHER,
                        Category.DOCUMENTS,
                        Category.CLOTHES,
                        Category.COSMETICS,
                        Category.ELECTRONICS,
                        Category.FIRST_AID);
    }

    @Test
    void shouldFormatNamesJoinedByCommas() {
        assertThat(CategoryOrders.format(List.of(Category.OTHER, Category.GEAR)))
                .isEqualTo("OTHER,GEAR");
    }

    @Test
    void shouldAcceptOrderWhenItIsPermutationOfTypeCategories() {
        List<Category> shuffled = new ArrayList<>(Category.forType(NoteType.PACKING));
        java.util.Collections.swap(shuffled, 0, shuffled.size() - 1);

        assertThat(CategoryOrders.isPermutation(NoteType.PACKING, shuffled)).isTrue();
    }

    @Test
    void shouldRefuseOrderWhenCategoryIsMissingRepeatedForeignOrNull() {
        List<Category> packing = Category.forType(NoteType.PACKING);
        List<Category> missing = packing.subList(1, packing.size());
        List<Category> repeated = new ArrayList<>(missing);
        repeated.add(packing.get(1));
        List<Category> foreign = new ArrayList<>(missing);
        foreign.add(Category.DAIRY);
        List<Category> withNull = new ArrayList<>(missing);
        withNull.add(null);

        assertThat(CategoryOrders.isPermutation(NoteType.PACKING, missing)).isFalse();
        assertThat(CategoryOrders.isPermutation(NoteType.PACKING, repeated)).isFalse();
        assertThat(CategoryOrders.isPermutation(NoteType.PACKING, foreign)).isFalse();
        assertThat(CategoryOrders.isPermutation(NoteType.PACKING, withNull)).isFalse();
        assertThat(CategoryOrders.isPermutation(NoteType.PACKING, null)).isFalse();
        assertThat(CategoryOrders.isPermutation(NoteType.PACKING, Arrays.asList(Category.values())))
                .isFalse();
    }
}
