package kniet.capypad.category;

import java.util.Arrays;
import java.util.List;
import kniet.capypad.access.UserService;
import kniet.capypad.config.ApiProblemException;
import kniet.capypad.note.NoteType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The order of the category groups the logged-in person and their partner share. The type goes in the body rather
 * than the path, so the route points at no note or item.
 */
@RestController
public class CategoryOrderController {

    static final String TYPE_REQUIRED_MESSAGE = "Wybierz typ listy.";
    static final String ORDER_INVALID_MESSAGE = "Ułóż wszystkie kategorie tego typu listy.";

    private final CategoryOrderService categoryOrderService;
    private final UserService userService;

    CategoryOrderController(CategoryOrderService categoryOrderService, UserService userService) {
        this.categoryOrderService = categoryOrderService;
        this.userService = userService;
    }

    /** The order of each note type that has categories, shopping first. */
    @GetMapping("/api/category-orders")
    public List<CategoryOrderResponse> orders(Authentication authentication) {
        long userId = currentUserId(authentication);
        return Arrays.stream(NoteType.values())
                .filter(type -> Category.forType(type).size() > 1)
                .map(type -> CategoryOrderResponse.of(
                        type,
                        categoryOrderService.orderFor(userId, type),
                        categoryOrderService.countsFor(userId, type)))
                .toList();
    }

    /** Stores a new order; it must hold every category of the type exactly once. */
    @PutMapping("/api/category-orders")
    public CategoryOrderResponse change(
            Authentication authentication, @RequestBody CategoryOrderUpdateRequest request) {
        long userId = currentUserId(authentication);
        // An unknown type binds as null too (spring.jackson.datatype.enum), so it gets the same message.
        if (request.type() == null) {
            throw ApiProblemException.invalid("type", "TYPE_REQUIRED", TYPE_REQUIRED_MESSAGE);
        }
        if (!CategoryOrders.isPermutation(request.type(), request.categories())) {
            throw ApiProblemException.invalid("categories", "ORDER_INVALID", ORDER_INVALID_MESSAGE);
        }
        return CategoryOrderResponse.of(
                request.type(),
                categoryOrderService.change(userId, request.type(), request.categories()),
                categoryOrderService.countsFor(userId, request.type()));
    }

    private long currentUserId(Authentication authentication) {
        return userService.requireIdByGoogleSub(authentication.getName());
    }
}
