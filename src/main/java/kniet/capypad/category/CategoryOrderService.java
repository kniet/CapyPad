package kniet.capypad.category;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import kniet.capypad.note.NoteType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The order of the category groups on the lists of a pair, one per note type, shared by both people: a change is
 * stored for the person and their current partner, and a pair reads the order of its lower user id, so both see the
 * same order from the moment they link. After a split each keeps the last order they shared.
 */
@Service
public class CategoryOrderService {

    private final CategoryOrderRepository categoryOrderRepository;

    CategoryOrderService(CategoryOrderRepository categoryOrderRepository) {
        this.categoryOrderRepository = categoryOrderRepository;
    }

    /** The order the person, and their partner, see on lists of {@code type}; the design's order until changed. */
    @Transactional(readOnly = true)
    public List<Category> orderFor(long userId, NoteType type) {
        Long partnerId = categoryOrderRepository.findPartnerId(userId);
        long anchor = partnerId == null ? userId : Math.min(userId, partnerId);
        return CategoryOrders.parse(
                type,
                categoryOrderRepository.findCategories(anchor, type.name()).orElse(null));
    }

    /**
     * Stores a new order for the person and their partner and answers with it.
     *
     * @throws IllegalArgumentException when {@code order} is not a permutation of the categories of {@code type}
     */
    @Transactional
    public List<Category> change(long userId, NoteType type, List<Category> order) {
        if (!CategoryOrders.isPermutation(type, order)) {
            throw new IllegalArgumentException("Not an order of the categories of " + type + ": " + order);
        }
        String stored = CategoryOrders.format(order);
        Long partnerId = categoryOrderRepository.findPartnerId(userId);
        // By id, so both people changing the order at once do not wait for each other's row.
        Stream.of(userId, partnerId)
                .filter(Objects::nonNull)
                .sorted()
                .forEach(personId -> categoryOrderRepository.store(personId, type.name(), stored));
        return List.copyOf(order);
    }

    /**
     * How many items each category of {@code type} holds on the notes of that type the person can reach, ticked off
     * or not, every category of the type present in the design's order, those without items at 0.
     */
    @Transactional(readOnly = true)
    public Map<Category, Integer> countsFor(long userId, NoteType type) {
        Map<Category, Integer> counts = new LinkedHashMap<>();
        Category.forType(type).forEach(category -> counts.put(category, 0));
        categoryOrderRepository.countItems(userId, type.name()).forEach(row -> {
            Category category = Category.valueOf(row.getCategory());
            if (counts.containsKey(category)) {
                counts.put(category, Math.toIntExact(row.getCount()));
            }
        });
        return counts;
    }
}
