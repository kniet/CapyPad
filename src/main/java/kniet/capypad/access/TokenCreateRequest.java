package kniet.capypad.access;

/**
 * A login: the ID token the native Google Sign-In returned to the app.
 *
 * @param idToken the Google ID token, a JWT
 */
public record TokenCreateRequest(String idToken) {}
