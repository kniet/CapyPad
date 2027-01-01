package kniet.capypad.category;

import java.util.ArrayList;
import java.util.List;
import kniet.capypad.note.NoteType;

/**
 * The closed, built-in set of item categories of the design. Each constant belongs to one note type, except
 * {@link #OTHER}, which is shared by all and the only one of a type without categories. The declaration order is the default order of the groups on the note page;
 * a pair may reorder them ({@link CategoryOrderService}).
 *
 * <p>The constant name is stored in the database as text, so renaming a constant requires a data migration.
 */
public enum Category {
    PRODUCE("Warzywa i owoce", NoteType.SHOPPING, 145),
    BAKERY("Pieczywo", NoteType.SHOPPING, 75),
    DAIRY("Nabiał", NoteType.SHOPPING, 235),
    MEAT_FISH("Mięso i ryby", NoteType.SHOPPING, 20),
    DRY_GOODS("Produkty suche", NoteType.SHOPPING, 95),
    DRINKS("Napoje", NoteType.SHOPPING, 200),
    FROZEN("Mrożonki", NoteType.SHOPPING, 260),
    SWEETS_SNACKS("Słodycze i przekąski", NoteType.SHOPPING, 340),
    CHEMICALS_HYGIENE("Chemia i higiena", NoteType.SHOPPING, 295),

    DOCUMENTS("Dokumenty", NoteType.PACKING, 60),
    CLOTHES("Ubrania", NoteType.PACKING, 235),
    COSMETICS("Kosmetyki", NoteType.PACKING, 330),
    ELECTRONICS("Elektronika", NoteType.PACKING, 200),
    FIRST_AID("Apteczka", NoteType.PACKING, 20),
    GEAR("Sprzęt", NoteType.PACKING, 145),

    MOVIES("Filmy", NoteType.ENTERTAINMENT, 20),
    SERIES("Seriale", NoteType.ENTERTAINMENT, 260),
    BOOKS("Książki", NoteType.ENTERTAINMENT, 75),
    GAMES("Gry", NoteType.ENTERTAINMENT, 145),

    /** The fallback when the rule recognises nothing; shared by every note type and drawn grey. */
    OTHER("Inne", null, null);

    private final String label;

    /** The note type this category belongs to, or {@code null} for {@link #OTHER}. */
    private final NoteType noteType;

    /** The OKLCH hue of the dot in front of the group, or {@code null} for the grey {@link #OTHER}. */
    private final Integer hue;

    Category(String label, NoteType noteType, Integer hue) {
        this.label = label;
        this.noteType = noteType;
        this.hue = hue;
    }

    /** Polish label shown to the user as the group heading. */
    public String getLabel() {
        return label;
    }

    /** The OKLCH hue of the category's dot, or {@code null} for {@link #OTHER}, which is grey. */
    public Integer getHue() {
        return hue;
    }

    /** Returns the categories of {@code type} in declaration order, with {@link #OTHER} last. */
    public static List<Category> forType(NoteType type) {
        List<Category> categories = new ArrayList<>();
        for (Category category : values()) {
            if (category.noteType == type) {
                categories.add(category);
            }
        }
        categories.add(OTHER);
        return List.copyOf(categories);
    }

    /** Whether this category may be assigned to an item of a note of {@code type}. */
    public boolean belongsTo(NoteType type) {
        return this == OTHER || noteType == type;
    }
}
