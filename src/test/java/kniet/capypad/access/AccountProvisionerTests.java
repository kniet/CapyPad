package kniet.capypad.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;

@ExtendWith(OutputCaptureExtension.class)
class AccountProvisionerTests {

    private final UserService userService = mock(UserService.class);
    private final AccountProvisioner provisioner =
            new AccountProvisioner(new AccessProperties(List.of("allowed@example.com")), userService);

    @Test
    void shouldRecordLoginAndReturnUserWhenEmailAllowedAndVerified() {
        User user = new User("sub-1", "allowed@example.com", "Alice", Instant.EPOCH);
        when(userService.recordLogin("sub-1", "Allowed@Example.com", "Alice")).thenReturn(user);

        assertThat(provisioner.provision(new GoogleIdentity("sub-1", "Allowed@Example.com", true, "Alice")))
                .containsSame(user);
    }

    @Test
    void shouldRefuseWithoutRecordingWhenEmailNotVerified() {
        assertThat(provisioner.provision(new GoogleIdentity("sub-1", "allowed@example.com", false, "Alice")))
                .isEmpty();

        verify(userService, never()).recordLogin(any(), any(), any());
    }

    @Test
    void shouldRefuseWithoutRecordingWhenEmailNotAllowed() {
        assertThat(provisioner.provision(new GoogleIdentity("sub-1", "stranger@example.com", true, "Eve")))
                .isEmpty();

        verify(userService, never()).recordLogin(any(), any(), any());
    }

    @Test
    void shouldRefuseWithoutRecordingWhenEmailOnlyStartsWithAllowedAddress() {
        assertThat(provisioner.provision(new GoogleIdentity("sub-1", "allowed@example.com.evil.test", true, "Eve")))
                .isEmpty();

        verify(userService, never()).recordLogin(any(), any(), any());
    }

    @Test
    void shouldRefuseWithoutRecordingWhenEmailMissing() {
        assertThat(provisioner.provision(new GoogleIdentity("sub-1", null, true, "Eve")))
                .isEmpty();

        verify(userService, never()).recordLogin(any(), any(), any());
    }

    @Test
    void shouldLogReasonAndEmailWhenRefused(CapturedOutput output) {
        provisioner.provision(new GoogleIdentity("sub-1", "stranger@example.com", true, "Eve"));
        provisioner.provision(new GoogleIdentity("sub-2", "allowed@example.com", false, "Alice"));

        assertThat(output)
                .contains("Login refused, e-mail not on capypad.access.allowed-emails: stranger@example.com")
                .contains("Login refused, e-mail not verified by Google: allowed@example.com")
                .doesNotContain("Login succeeded");
    }

    @Test
    void shouldLogSuccessWhenLoginRecorded(CapturedOutput output) {
        when(userService.recordLogin(any(), any(), any()))
                .thenReturn(new User("sub-1", "allowed@example.com", "Alice", Instant.EPOCH));

        provisioner.provision(new GoogleIdentity("sub-1", "allowed@example.com", true, "Alice"));

        assertThat(output).contains("Login succeeded for allowed@example.com (sub sub-1)");
    }

    @Test
    void shouldPropagateFailureWhenRecordingLoginFails() {
        when(userService.recordLogin(any(), any(), any())).thenThrow(new DataIntegrityViolationException("dup"));

        assertThatThrownBy(
                        () -> provisioner.provision(new GoogleIdentity("sub-1", "allowed@example.com", true, "Alice")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
