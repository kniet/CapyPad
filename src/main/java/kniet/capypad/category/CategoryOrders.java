package kniet.capypad.category;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import kniet.capypad.note.NoteType;

/**
 * The stored form of a category order, the names joined by commas, and the rules of reading and accepting one.
 */
final class CategoryOrders {

    private static final String SEPARATOR = ",";

    private CategoryOrders() {}

    /**
     * The order of the categories of {@code type} that {@code stored} describes. Names that are unknown, of another
     * type or repeated are skipped, so an order stored before the category set changed still reads; categories it
     * misses follow at the end in their default order. Nothing stored gives the default order.
     */
    static List<Category> parse(NoteType type, String stored) {
        List<Category> defaults = Category.forType(type);
        Set<Category> order = new LinkedHashSet<>();
        if (stored != null) {
            for (String name : stored.split(SEPARATOR)) {
                defaults.stream()
                        .filter(category -> category.name().equals(name.trim()))
                        .findFirst()
                        .ifPresent(order::add);
            }
        }
        order.addAll(defaults);
        return List.copyOf(order);
    }

    static String format(List<Category> order) {
        return order.stream().map(Category::name).collect(Collectors.joining(SEPARATOR));
    }

    /** Whether {@code order} holds every category of {@code type} exactly once, and nothing else. */
    static boolean isPermutation(NoteType type, List<Category> order) {
        if (order == null || order.stream().anyMatch(Objects::isNull)) {
            return false;
        }
        List<Category> defaults = Category.forType(type);
        return order.size() == defaults.size() && Set.copyOf(defaults).equals(Set.copyOf(order));
    }
}
