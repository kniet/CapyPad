package kniet.capypad.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ClientAddressTests {

    @Test
    void shouldKeepAddressWhenItIsOne() {
        assertThat(ClientAddress.forLog("192.0.2.1")).isEqualTo("192.0.2.1");
        assertThat(ClientAddress.forLog("2001:DB8::ffff:192.0.2.1")).isEqualTo("2001:DB8::ffff:192.0.2.1");
    }

    @Test
    void shouldReplaceForeignCharactersWhenAddressForgesLogEntry() {
        assertThat(ClientAddress.forLog("192.0.2.1\r\n\u001b[31m")).isEqualTo("192.0.2.1????31?");
        assertThat(ClientAddress.forLog("1\u2028${x}")).isEqualTo("1?????");
    }

    @Test
    void shouldCutTextWhenItIsLongerThanAnyAddress() {
        assertThat(ClientAddress.forLog("1".repeat(10_000))).hasSize(45);
    }

    @Test
    void shouldSayUnknownWhenThereIsNoAddress() {
        assertThat(ClientAddress.forLog(null)).isEqualTo("unknown");
        assertThat(ClientAddress.forLog(" ")).isEqualTo("unknown");
    }
}
