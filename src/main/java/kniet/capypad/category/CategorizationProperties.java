package kniet.capypad.category;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The third categorization layer, the language model asked about items the corrections and the dictionary leave in
 * {@link Category#OTHER}. Any provider with an OpenAI-compatible chat completions endpoint will do: Cloudflare Workers
 * AI, or a self-hosted model such as Ollama. It is optional: without a base URL the layer is off and nothing is sent
 * anywhere.
 *
 * @param aiBaseUrl the address {@code /chat/completions} is appended to ({@code CAPYPAD_AI_BASE_URL}); blank or an
 *     unresolved placeholder turns the layer off
 * @param aiApiKey the bearer token ({@code CAPYPAD_AI_API_KEY}); blank for a model that needs none
 * @param aiModel the model asked ({@code CAPYPAD_AI_MODEL}); {@value #DEFAULT_MODEL} when not set
 * @param aiTimeout how long to wait to connect and for the answer; 30 seconds when not set, as the default model reasons first
 */
@ConfigurationProperties("capypad.categorization")
public record CategorizationProperties(String aiBaseUrl, String aiApiKey, String aiModel, Duration aiTimeout) {

    static final String DEFAULT_MODEL = "@cf/google/gemma-4-26b-a4b-it";
    static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);

    public CategorizationProperties {
        aiBaseUrl = valueOrBlank(aiBaseUrl).replaceAll("/+$", "");
        aiApiKey = valueOrBlank(aiApiKey);
        aiModel = valueOrBlank(aiModel);
        aiModel = aiModel.isEmpty() ? DEFAULT_MODEL : aiModel;
        aiTimeout = aiTimeout == null ? DEFAULT_TIMEOUT : aiTimeout;
        if (!aiBaseUrl.isEmpty() && !isHttpUrl(aiBaseUrl)) {
            // Without the value: it may hold an account ID.
            throw new IllegalStateException("capypad.categorization.ai-base-url must be an http or https URL");
        }
        if (aiTimeout.isZero() || aiTimeout.isNegative()) {
            throw new IllegalStateException("capypad.categorization.ai-timeout must be positive");
        }
    }

    /** Whether a base URL is set, so the layer is on. */
    public boolean aiEnabled() {
        return !aiBaseUrl.isEmpty();
    }

    /** Leaves the key and the address out, so the properties can show up in a log or a failure report. */
    @Override
    public String toString() {
        return "CategorizationProperties[aiBaseUrl=" + masked(aiBaseUrl) + ", aiApiKey=" + masked(aiApiKey)
                + ", aiModel=" + aiModel + ", aiTimeout=" + aiTimeout + "]";
    }

    private static String valueOrBlank(String value) {
        return value == null || value.strip().startsWith("${") ? "" : value.strip();
    }

    private static boolean isHttpUrl(String value) {
        try {
            URI uri = URI.create(value);
            return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null;
        } catch (IllegalArgumentException notUri) {
            return false;
        }
    }

    private static String masked(String value) {
        return value.isEmpty() ? "" : "***";
    }
}
