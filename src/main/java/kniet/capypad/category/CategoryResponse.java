package kniet.capypad.category;

/**
 * A category as the app draws it.
 *
 * @param id the constant name, which items carry as their category
 * @param hue the OKLCH hue of the dot, or {@code null} for the grey {@link Category#OTHER}
 */
public record CategoryResponse(String id, String name, Integer hue) {

    public static CategoryResponse of(Category category) {
        return new CategoryResponse(category.name(), category.getLabel(), category.getHue());
    }
}
