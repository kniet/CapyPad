package kniet.capypad.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How much one person may store, and how often the AI model may be asked, so that no account can exhaust the memory,
 * the disk or the provider quota everyone shares.
 *
 * @param itemsPerNote items of one note, ticked off or not; 1000 when not set
 * @param notesPerOwner notes one person owns; 200 when not set
 * @param correctionsPerPerson category corrections stored for one person, of both note types; 2000 when not set
 * @param aiCallsPerPairPerDay items of one pair, or of a person without a partner, the AI model is asked about in a
 *     day; 300 when not set
 * @param aiCallsPerDay items of everyone the AI model is asked about in a day; 1000 when not set
 */
@ConfigurationProperties("capypad.limits")
public record LimitProperties(
        @DefaultValue("1000") int itemsPerNote,
        @DefaultValue("200") int notesPerOwner,
        @DefaultValue("2000") int correctionsPerPerson,
        @DefaultValue("300") int aiCallsPerPairPerDay,
        @DefaultValue("1000") int aiCallsPerDay) {

    public LimitProperties {
        if (itemsPerNote < 1
                || notesPerOwner < 1
                || correctionsPerPerson < 1
                || aiCallsPerPairPerDay < 1
                || aiCallsPerDay < 1) {
            throw new IllegalStateException("The capypad.limits values must be positive");
        }
    }
}
