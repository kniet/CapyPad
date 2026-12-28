package kniet.capypad.note;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class UserTextTests {

    @Test
    void shouldTrimNoBreakSpacesWhenTextSurroundedByThem() {
        assertThat(UserText.trim("\u00A0 mleko\u202F\u2007")).isEqualTo("mleko");
    }

    @Test
    void shouldKeepInnerSpacesWhenTrimming() {
        assertThat(UserText.trim("  pasta do zębów\t")).isEqualTo("pasta do zębów");
    }

    @Test
    void shouldReturnEmptyStringWhenTextNull() {
        assertThat(UserText.trim(null)).isEmpty();
    }

    @Test
    void shouldDetectControlCharacterWhenTextContainsNul() {
        assertThat(UserText.containsControlCharacter("mle\u0000ko")).isTrue();
    }

    @Test
    void shouldDetectControlCharacterWhenTextContainsTab() {
        assertThat(UserText.containsControlCharacter("mle\tko")).isTrue();
    }

    @Test
    void shouldDetectControlCharacterWhenTextContainsZeroWidthSpace() {
        assertThat(UserText.containsControlCharacter("mle\u200Bko")).isTrue();
    }

    @Test
    void shouldAcceptTextWhenEmojiSequenceUsesZeroWidthJoiner() {
        assertThat(UserText.containsControlCharacter("Wyjazd 👨\u200D👩\u200D👧"))
                .isFalse();
    }

    @Test
    void shouldAcceptTextWhenItHoldsOnlyPrintableCharacters() {
        assertThat(UserText.containsControlCharacter("mleko 2l")).isFalse();
    }
}
