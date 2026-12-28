package kniet.capypad.access;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.stereotype.Component;

/**
 * Turns a valid token of the app into a login only while its person may still use the app
 * ({@link UserService#hasAccess}). A token whose address has left the allow-list, or whose person has no
 * {@code users} row, is refused like an invalid one: the request answers 401 before any controller runs.
 */
@Component
public class AccessCheckingJwtConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private static final Logger LOG = LoggerFactory.getLogger(AccessCheckingJwtConverter.class);

    private final JwtAuthenticationConverter delegate = new JwtAuthenticationConverter();
    private final UserService userService;

    public AccessCheckingJwtConverter(UserService userService) {
        this.userService = userService;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        if (!userService.hasAccess(jwt.getSubject())) {
            LOG.warn("Token refused: no access any more for sub {}", jwt.getSubject());
            throw new InvalidBearerTokenException("No access");
        }
        return delegate.convert(jwt);
    }
}
