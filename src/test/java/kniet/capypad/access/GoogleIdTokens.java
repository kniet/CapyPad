package kniet.capypad.access;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Stands in for Google in tests: an RSA key of its own that signs ID tokens as Google would, and a
 * {@link GoogleIdTokenVerifier} that checks that key instead of fetching Google's. Everything but the key is the real
 * verifier.
 */
final class GoogleIdTokens {

    static final String ISSUER = "https://accounts.google.com";
    static final String CLIENT_ID = "test-client-id";

    private static final String KEY_ID = "test-key";

    private final RSAPublicKey publicKey;
    private final RSAKey key;

    GoogleIdTokens() {
        KeyPair pair = rsaKeyPair();
        this.publicKey = (RSAPublicKey) pair.getPublic();
        this.key = new RSAKey.Builder(publicKey)
                .privateKey((RSAPrivateKey) pair.getPrivate())
                .keyID(KEY_ID)
                .build();
    }

    /** The key set as Google publishes it at its address. */
    String publishedKeys() {
        return new JWKSet(key).toString();
    }

    /** A verifier that trusts this fake Google, for the given client IDs. */
    GoogleIdTokenVerifier verifier(List<String> clientIds) {
        return new GoogleIdTokenVerifier(
                NimbusJwtDecoder.withPublicKey(publicKey).build(), clientIds);
    }

    /** The claims of a fresh, valid ID token for {@link #CLIENT_ID}; a {@code null} e-mail leaves the claim out. */
    static Map<String, Object> claims(String subject, String email, boolean emailVerified) {
        Instant now = Instant.now();
        Map<String, Object> claims = new HashMap<>();
        claims.put("iss", ISSUER);
        claims.put("aud", CLIENT_ID);
        claims.put("sub", subject);
        claims.put("iat", now);
        claims.put("exp", now.plusSeconds(3600));
        claims.put("email_verified", emailVerified);
        claims.put("name", "Name of " + subject);
        if (email != null) {
            claims.put("email", email);
        }
        return claims;
    }

    /** An ID token with these claims, signed RS256 with the key of this fake Google. */
    String sign(Map<String, Object> claims) {
        return sign(claims, KEY_ID);
    }

    /** The same, naming {@code keyId} as the key, which need not be a key this fake Google publishes. */
    String sign(Map<String, Object> claims, String keyId) {
        JwtClaimsSet.Builder builder = JwtClaimsSet.builder();
        claims.forEach(builder::claim);
        // The encoder signs only with a key of the named ID.
        RSAKey named = new RSAKey.Builder(key).keyID(keyId).build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(named)))
                .encode(JwtEncoderParameters.from(
                        JwsHeader.with(SignatureAlgorithm.RS256).keyId(keyId).build(), builder.build()))
                .getTokenValue();
    }

    private static KeyPair rsaKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
