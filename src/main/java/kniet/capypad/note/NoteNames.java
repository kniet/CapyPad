package kniet.capypad.note;

import java.util.Collection;

/**
 * The default note name rule of the design: a name per type, such as "Nowe zakupy", then the same name numbered from 2 ("Nowe
 * zakupy 2", "Nowe zakupy 3", ...) while the name is taken.
 */
final class NoteNames {

    private NoteNames() {}

    /**
     * Returns the first name of the sequence of the type that is not in {@code takenNames}. Names are compared exactly,
     * case included, and a typed name that happens to match a sequence entry occupies it just like a generated one.
     */
    static String defaultName(NoteType type, Collection<String> takenNames) {
        String base = baseName(type);
        if (!takenNames.contains(base)) {
            return base;
        }
        for (int number = 2; ; number++) {
            String candidate = base + " " + number;
            if (!takenNames.contains(candidate)) {
                return candidate;
            }
        }
    }

    private static String baseName(NoteType type) {
        return switch (type) {
            case SHOPPING -> "Nowe zakupy";
            case PACKING -> "Nowy wyjazd";
            case ENTERTAINMENT -> "Nowa rozrywka";
            case TRAVEL -> "Nowe podróże";
            case OTHER -> "Nowa lista";
        };
    }
}
