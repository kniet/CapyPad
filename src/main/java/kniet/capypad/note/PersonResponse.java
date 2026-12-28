package kniet.capypad.note;

import kniet.capypad.access.Avatar;

/**
 * A person as a note shows them: the owner and the partner next to a shared note, the author next to an item.
 *
 * @param name the display name, or the e-mail address when the person has no display name
 * @param viewer whether the person is the one looking
 * @param owner whether the person owns the note
 */
public record PersonResponse(String name, Avatar avatar, boolean viewer, boolean owner) {

    static PersonResponse of(String displayName, String email, Avatar avatar, boolean viewer, boolean owner) {
        // A name made of no-break spaces counts as missing, by the same rule as every typed text.
        String name = UserText.trim(displayName).isEmpty() ? email : displayName;
        return new PersonResponse(name, avatar, viewer, owner);
    }
}
