package kniet.capypad.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The origins the app's WebView loads from, which may call the API from the browser side: {@code https://localhost}
 * on Android, {@code capacitor://localhost} on iOS and {@code http://localhost:4200} under {@code ng serve}.
 *
 * @param allowedOrigins exact origins; none when not set, which refuses every cross-origin call
 */
@ConfigurationProperties("capypad.cors")
public record CorsProperties(List<String> allowedOrigins) {

    public CorsProperties {
        allowedOrigins = allowedOrigins == null
                ? List.of()
                : List.copyOf(allowedOrigins.stream()
                        .map(String::trim)
                        .filter(origin -> !origin.isEmpty())
                        .toList());
    }
}
