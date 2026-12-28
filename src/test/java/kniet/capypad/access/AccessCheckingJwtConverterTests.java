package kniet.capypad.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

class AccessCheckingJwtConverterTests {

    private final UserService userService = mock(UserService.class);
    private final AccessCheckingJwtConverter converter = new AccessCheckingJwtConverter(userService);

    @Test
    void shouldAuthenticateAsSubjectWhenPersonStillHasAccess() {
        when(userService.hasAccess("sub-1")).thenReturn(true);

        assertThat(converter.convert(jwt("sub-1"))).satisfies(authentication -> {
            assertThat(authentication.getName()).isEqualTo("sub-1");
            assertThat(authentication.isAuthenticated()).isTrue();
        });
    }

    @Test
    void shouldRefuseTokenWhenPersonHasNoAccessAnyMore() {
        when(userService.hasAccess("sub-1")).thenReturn(false);

        assertThatThrownBy(() -> converter.convert(jwt("sub-1"))).isInstanceOf(InvalidBearerTokenException.class);
    }

    private static Jwt jwt(String subject) {
        return Jwt.withTokenValue("token")
                .header("alg", "HS256")
                .subject(subject)
                .build();
    }
}
