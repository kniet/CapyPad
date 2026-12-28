package kniet.capypad.category;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TyposTests {

    @Test
    void shouldAllowNoTypoWhenWordHasFourLettersOrFewer() {
        assertThat(Typos.allowed(1)).isZero();
        assertThat(Typos.allowed(4)).isZero();
    }

    @Test
    void shouldAllowOneTypoWhenWordHasFiveToSevenLetters() {
        assertThat(Typos.allowed(5)).isEqualTo(1);
        assertThat(Typos.allowed(7)).isEqualTo(1);
    }

    @Test
    void shouldAllowTwoTyposWhenWordHasEightOrMoreLetters() {
        assertThat(Typos.allowed(8)).isEqualTo(2);
        assertThat(Typos.allowed(20)).isEqualTo(2);
    }

    @Test
    void shouldCountSwapOfNeighbouringLettersAsOneTypo() {
        assertThat(Typos.distance("jogrut", "jogurt", 2)).isEqualTo(1);
    }

    @Test
    void shouldCountInsertionDeletionAndSubstitutionAsOneTypoEach() {
        assertThat(Typos.distance("pomidorry", "pomidor", 2)).isEqualTo(2);
        assertThat(Typos.distance("mlko", "mleko", 2)).isEqualTo(1);
        assertThat(Typos.distance("mlekp", "mleko", 2)).isEqualTo(1);
        assertThat(Typos.distance("mleko", "mleko", 0)).isZero();
    }

    @Test
    void shouldReportTooFarWhenDistanceExceedsLimit() {
        assertThat(Typos.distance("mlakp", "mleko", 1)).isEqualTo(Typos.TOO_FAR);
        assertThat(Typos.distance("ser", "serwetki", 2)).isEqualTo(Typos.TOO_FAR);
    }

    @Test
    void shouldDropDiacriticsAndBarredLWhenFolding() {
        assertThat(Typos.fold("Jabłko")).isEqualTo("jablko");
        assertThat(Typos.fold("żółć")).isEqualTo("zolc");
    }
}
