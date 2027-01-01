package kniet.capypad.note;

/**
 * The kind of list a note holds; fixed when the note is created. The name is stored in the database as text and sent to
 * the app, so it never changes.
 */
public enum NoteType {
    SHOPPING(true),
    PACKING(true),
    /** Films, series, books and games. */
    ENTERTAINMENT(false),
    /** Places to visit; without categories. */
    TRAVEL(false),
    /** Anything else; without categories. */
    OTHER(false);

    private final boolean namesThings;

    NoteType(boolean namesThings) {
        this.namesThings = namesThings;
    }

    /**
     * Whether an item names an everyday thing, whose words tell its category: the dictionary and the AI model place
     * it, and "mleka 2 l" repeats "mleko". Otherwise an item is a title, a place or a sentence: nothing guesses its
     * category, it never goes to the model, and only the same text repeats it, as "Matrix 2" is not "Matrix".
     */
    public boolean namesThings() {
        return namesThings;
    }
}
