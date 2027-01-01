package kniet.capypad.item;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Oracle for the repeat rule. Every expectation is written by hand, never computed by running the rule.
 */
class DuplicateItemRuleTests {

    @Test
    void shouldRepeatOnlySameTextWhenComparedAsText() {
        DuplicateItemRule.Signature matrix = DuplicateItemRule.Signature.ofText("Matrix");

        assertThat(matrix.repeats(DuplicateItemRule.Signature.ofText(" MATRIX ")))
                .isTrue();
        assertThat(matrix.repeats(DuplicateItemRule.Signature.ofText("Matrix 2")))
                .isFalse();
        assertThat(DuplicateItemRule.Signature.ofText("1984").repeats(DuplicateItemRule.Signature.ofText("1984")))
                .isTrue();
        assertThat(DuplicateItemRule.Signature.ofText(" ").repeats(DuplicateItemRule.Signature.ofText(" ")))
                .isFalse();
    }

    static Stream<Arguments> pairs() {
        return Stream.of(
                // Repeats: case, inflection and quantities that do not contradict.
                Arguments.of("mleko", "Mleko", true),
                Arguments.of("mleko", "mleka", true),
                Arguments.of("mleko", "mleko 2l", true),
                Arguments.of("mleko 2l", "mleko 2 l", true),
                Arguments.of("mleko kokosowe", "mleka kokosowego", true),
                Arguments.of("jabłko", "jabłka", true),
                Arguments.of("ryż", "ryżu", true),
                Arguments.of("chleb", "chleba", true),
                Arguments.of("płyn do naczyń", "płynu do naczyń", true),
                Arguments.of("jajka 10 szt", "jajka 10", true),
                Arguments.of("bateria 9V", "bateria", true),
                Arguments.of("pieluchy", "pieluchy 4", true),
                // Polish letters left out still name the same thing.
                Arguments.of("maslo", "masło", true),
                Arguments.of("mydlo", "mydło", true),
                Arguments.of("Mydlo", "mydła", true),
                Arguments.of("zolty ser", "żółty ser", true),
                // Not repeats: other words, other word order, contradicting numbers.
                Arguments.of("mleko", "mleko kokosowe", false),
                Arguments.of("kokosowe mleko", "mleko kokosowe", false),
                Arguments.of("sok jabłkowy", "sok pomarańczowy", false),
                Arguments.of("woda", "woda gazowana", false),
                Arguments.of("chleb i masło", "chleb", false),
                Arguments.of("pieluchy 4", "pieluchy 5", false),
                Arguments.of("mleko 2%", "mleko 3,2%", false),
                Arguments.of("mleko 1l", "mleko 2l", false),
                Arguments.of("2 l", "2 l", false));
    }

    @ParameterizedTest(name = "[{index}] \"{0}\" / \"{1}\" -> {2}")
    @MethodSource("pairs")
    void shouldMatchHandWrittenExpectationWhenComparingTwoContents(String a, String b, boolean expected) {
        assertThat(DuplicateItemRule.isRepeat(a, b)).isEqualTo(expected);
    }

    static Stream<Arguments> symmetricPairs() {
        return Stream.of(
                Arguments.of("mleko", "mleko 2l"),
                Arguments.of("bateria 9V", "bateria"),
                Arguments.of("mleko", "mleko kokosowe"),
                Arguments.of("chleb i masło", "chleb"),
                Arguments.of("mleko 2%", "mleko 3,2%"));
    }

    @ParameterizedTest(name = "[{index}] \"{0}\" / \"{1}\"")
    @MethodSource("symmetricPairs")
    void shouldGiveSameResultWhenSidesAreSwapped(String a, String b) {
        assertThat(DuplicateItemRule.isRepeat(b, a)).isEqualTo(DuplicateItemRule.isRepeat(a, b));
    }
}
