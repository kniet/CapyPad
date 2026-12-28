package kniet.capypad.access;

import java.time.Instant;

/**
 * A bearer token of the app, to send as {@code Authorization: Bearer <token>}.
 *
 * @param token the signed JWT
 * @param expiresAt when the token stops being accepted; the app logs in again after that
 */
public record TokenResponse(String token, Instant expiresAt) {}
