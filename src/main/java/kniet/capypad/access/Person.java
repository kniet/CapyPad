package kniet.capypad.access;

/** The name a person is shown by, by the rule every response about people follows. */
final class Person {

    private Person() {}

    /**
     * The display name, or the e-mail address when the name has nothing but blanks, no-break spaces included: the
     * rule the note package applies through {@code UserText.trim}, repeated here because {@code access} does not
     * depend on {@code note}.
     */
    static String nameOf(User user) {
        String displayName = user.getDisplayName();
        boolean blank = displayName == null
                || displayName.codePoints().allMatch(cp -> Character.isWhitespace(cp) || Character.isSpaceChar(cp));
        return blank ? user.getEmail() : displayName;
    }
}
