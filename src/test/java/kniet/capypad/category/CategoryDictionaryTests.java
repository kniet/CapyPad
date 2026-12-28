package kniet.capypad.category;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kniet.capypad.note.NoteType;
import org.junit.jupiter.api.Test;

class CategoryDictionaryTests {

    private final CategoryAssigner assigner = new CategoryAssigner();

    @Test
    void shouldAssignOwnCategoryWhenKeywordIsItemOnItsOwn() {
        List<String> shadowed = new ArrayList<>();
        for (NoteType type : NoteType.values()) {
            for (Category category : Category.forType(type)) {
                for (String keyword : CategoryDictionary.keywords(category)) {
                    Category assigned = assigner.assign(type, keyword);
                    if (assigned != category) {
                        shadowed.add(type + " \"" + keyword + "\": expected " + category + ", got " + assigned);
                    }
                }
            }
        }
        assertThat(shadowed).isEmpty();
    }

    @Test
    void shouldNotRepeatPatternWhenCategoriesShareNoteType() {
        List<String> repeated = new ArrayList<>();
        for (NoteType type : NoteType.values()) {
            Map<List<Set<String>>, String> seen = new HashMap<>();
            for (Category category : Category.forType(type)) {
                for (String keyword : CategoryDictionary.keywords(category)) {
                    String owner = category + " \"" + keyword + "\"";
                    String previous = seen.putIfAbsent(ItemTextNormalizer.normalize(keyword), owner);
                    if (previous != null) {
                        repeated.add(type + ": " + owner + " repeats " + previous);
                    }
                }
            }
        }
        assertThat(repeated).isEmpty();
    }

    @Test
    void shouldHaveNoKeywordsWhenCategoryIsOther() {
        assertThat(CategoryDictionary.keywords(Category.OTHER)).isEmpty();
    }
}
