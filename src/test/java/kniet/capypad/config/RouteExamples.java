package kniet.capypad.config;

import java.net.URI;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import kniet.capypad.category.Category;
import kniet.capypad.item.ItemService;
import kniet.capypad.note.NoteService;
import kniet.capypad.note.NoteType;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.json.JsonMapper;

/**
 * One example per key of {@link RouteCatalog}: how to build a real request for it and which bodies to send. The
 * sweeps send these, so a route answers each of them as it would a real person, not an empty shot.
 *
 * <p>Every variant is marked {@link Validity#VALID} or {@link Validity#INVALID}. On a route with an unsafe method,
 * a valid variant sent by a member changes the database; that is what makes "nothing changed" mean something when
 * the same variant comes from anyone else. A route with a safe method has exactly one variant
 * without a body, marked valid because the request is well formed; it is not expected to change anything.
 *
 * <p>The examples assume the fixture the path variables point at: a note of type {@link #NOTE_TYPE} for
 * {@code {noteId}} and an item of that note for {@code {itemId}}, whose content is not {@code chleb razowy} and whose
 * category was not set by hand to {@code FROZEN} and which is not ticked off, so the valid edit variants change the
 * item. The note is not
 * shared, and its owner has a partner, so the valid sharing variant changes it. Carol ({@code carol@example.com}, on
 * the allow-list of the test profile) has logged in, so she has a {@code users} row, and cannot reach
 * {@code {noteId}}; {@code alice@example.com} (also on the allow-list, so her real tokens are accepted) is the address
 * of the owner who sends the positive controls to her own note; {@code allowed@example.com} is on the allow-list but
 * has no {@code users} row.
 *
 * <p>A {@linkplain Example#isPublic() public} route answers without a token. The only one, the login, needs a Google ID
 * token signed by Google to succeed, which a fixed body cannot carry, so its variants are all invalid.
 *
 * <p>A new route in {@link RouteCatalog} without an entry here makes the consistency test in
 * {@link AnonymousAccessSweepTests} red; add the entry to {@link #EXAMPLES}.
 */
final class RouteExamples {

    /** The type of the note that {@code {noteId}} points at; the valid category variant belongs to it. */
    static final NoteType NOTE_TYPE = NoteType.SHOPPING;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Map<String, Example> EXAMPLES = examples(
            publicRoute(
                    "POST /api/auth/google",
                    invalid("missing token", Map.of()),
                    invalid("blank token", Map.of("idToken", " ")),
                    invalid("not a JWT", Map.of("idToken", "not-a-jwt"))),
            get("GET /api/notes"),
            unsafe(
                    "POST /api/notes",
                    valid("type and name", Map.of("type", NOTE_TYPE.name(), "name", "Sweep")),
                    invalid("missing type", Map.of("name", "Sweep")),
                    invalid("unknown type", Map.of("type", "GROCERIES", "name", "Sweep")),
                    invalid(
                            "name too long",
                            Map.of("type", NOTE_TYPE.name(), "name", "x".repeat(NoteService.MAX_NAME_LENGTH + 1))),
                    invalid("control character", Map.of("type", NOTE_TYPE.name(), "name", "Zak\u0000upy"))),
            get("GET /api/notes/{noteId}"),
            unsafe(
                    "PATCH /api/notes/{noteId}",
                    valid("new name", Map.of("name", "Zmieniona nazwa")),
                    invalid("blank", Map.of("name", " ")),
                    invalid("name too long", Map.of("name", "x".repeat(NoteService.MAX_NAME_LENGTH + 1))),
                    invalid("control character", Map.of("name", "Zak\u0000upy"))),
            // Takes no body, so there is nothing to send wrong: the only refusal is the 404 the membership sweep
            // checks. The variant deletes the whole fixture note with its items; every positive control already meets
            // a fresh fixture.
            unsafe("DELETE /api/notes/{noteId}", valid("no body", null)),
            get("GET /api/notes/{noteId}/items"),
            unsafe(
                    "POST /api/notes/{noteId}/items",
                    // Merging off, so the lines are stored even when an earlier request stored the same ones.
                    valid("two lines, merging off", Map.of("content", "mleko\nchleb", "merge", false)),
                    invalid("empty", Map.of("content", " \n ")),
                    invalid("line too long", Map.of("content", "x".repeat(ItemService.MAX_CONTENT_LENGTH + 1))),
                    invalid("too many lines", Map.of("content", "mleko\n".repeat(ItemService.MAX_LINES_PER_BATCH + 1))),
                    invalid("control character", Map.of("content", "mleko\n\nse\tr")),
                    invalid("category of the other note type", Map.of("content", "mleko", "category", "ELECTRONICS"))),
            // Takes no body, like the delete of a note; the fixture's item goes with it.
            unsafe("DELETE /api/notes/{noteId}/items", valid("no body", null)),
            // Previews without changing anything; the app sends the line in the query, which a missing one reads as
            // blank.
            get("GET /api/notes/{noteId}/items/preview"),
            // A POST that changes nothing. It has no invalid variant: any text, a blank one too, has a preview.
            readOnly("POST /api/notes/{noteId}/items/preview", valid("one line", Map.of("content", "xyzzy"))),
            unsafe(
                    "POST /api/notes/{noteId}/items/restore",
                    // A restore is never checked for repeats, so it changes the database each time.
                    valid(
                            "ticked item of the note type",
                            Map.of("content", "Mleko", "category", "DAIRY", "done", true)),
                    invalid("blank content", Map.of("content", " ", "category", "DAIRY")),
                    invalid("category of the other note type", Map.of("content", "Mleko", "category", "ELECTRONICS")),
                    invalid("missing category", Map.of("content", "Mleko"))),
            unsafe(
                    "PATCH /api/notes/{noteId}/items/{itemId}",
                    valid(
                            "new content and category of the note type",
                            Map.of("content", "chleb razowy", "category", "FROZEN")),
                    // The content variants carry a valid category, and the category variants valid content, so each
                    // is refused for the one thing it gets wrong.
                    // The fixture's item is not ticked off, so ticking it changes the database.
                    valid("tick off", Map.of("done", true)),
                    invalid("blank content", Map.of("content", " ", "category", "FROZEN")),
                    invalid(
                            "content too long",
                            Map.of("content", "x".repeat(ItemService.MAX_CONTENT_LENGTH + 1), "category", "FROZEN")),
                    invalid("control character", Map.of("content", "chleb\traz", "category", "FROZEN")),
                    invalid(
                            "category of the other note type",
                            Map.of("content", "chleb razowy", "category", "ELECTRONICS")),
                    invalid("unknown category", Map.of("content", "chleb razowy", "category", "GROCERIES")),
                    invalid("missing category", Map.of("content", "chleb razowy")),
                    invalid("nothing to change", Map.of())),
            // Takes no body, like the delete of a note. The variant deletes the fixture's item, so every positive
            // control needs a fresh fixture.
            unsafe("DELETE /api/notes/{noteId}/items/{itemId}", valid("no body", null)),
            unsafe(
                    "PUT /api/notes/{noteId}/sharing",
                    valid("share with the partner", Map.of("shared", true)),
                    invalid("missing flag", Map.of())),
            get("GET /api/category-orders"),
            unsafe(
                    "PUT /api/category-orders",
                    // The design order turned around, which no fixture holds, so the variant changes the database.
                    valid(
                            "every packing category reversed",
                            Map.of("type", NoteType.PACKING.name(), "categories", reversed(NoteType.PACKING))),
                    invalid("missing type", Map.of("categories", reversed(NoteType.PACKING))),
                    invalid(
                            "category missing",
                            Map.of("type", NoteType.PACKING.name(), "categories", List.of("OTHER", "GEAR"))),
                    invalid(
                            "categories of the other type",
                            Map.of("type", NoteType.SHOPPING.name(), "categories", reversed(NoteType.PACKING)))),
            get("GET /api/account"),
            unsafe(
                    "PATCH /api/account",
                    valid("fox", Map.of("avatar", "FOX")),
                    invalid("missing avatar", Map.of()),
                    invalid("unknown avatar", Map.of("avatar", "DOG"))),
            unsafe(
                    "PUT /api/account/partner",
                    valid("registered allowed person", Map.of("email", "carol@example.com")),
                    invalid("empty", Map.of("email", " ")),
                    invalid("not on allow-list", Map.of("email", "stranger@example.com")),
                    invalid("allowed without account", Map.of("email", "allowed@example.com")),
                    invalid("own address", Map.of("email", "alice@example.com"))),
            // Takes no body; without a partner it changes nothing and still answers 204.
            unsafe("DELETE /api/account/partner", valid("no body", null)),
            // Takes no body: the visit is recorded at the current instant, later than any the fixture holds.
            unsafe("POST /api/notes/{noteId}/visits", valid("no body", null)));

    private RouteExamples() {}

    /** Every example by its catalog key, sorted by key. */
    static Map<String, Example> all() {
        return EXAMPLES;
    }

    /** The example of {@code key}; fails when there is none, so a sweep never skips a route silently. */
    static Example forKey(String key) {
        Example example = EXAMPLES.get(key);
        if (example == null) {
            throw new IllegalStateException("No example for route " + key + "; add one to RouteExamples");
        }
        return example;
    }

    /** Whether a variant is expected to be accepted by the route. */
    enum Validity {
        VALID,
        INVALID
    }

    /** The IDs the path variables are filled with: a note and an item of that note. */
    record Ids(long noteId, long itemId) {}

    /**
     * A named JSON body sent with the request.
     *
     * @param body the body, or {@code null} for a request without one
     */
    record Variant(String name, Validity validity, String body) {

        /** A variant whose body is {@code fields} as a JSON object, or without a body when it is {@code null}. */
        static Variant of(String name, Validity validity, Map<String, ?> fields) {
            return new Variant(name, validity, fields == null ? null : JSON.writeValueAsString(new TreeMap<>(fields)));
        }

        /** Adds the body of this variant to {@code builder}, which may be a request to any route. */
        MockHttpServletRequestBuilder applyTo(MockHttpServletRequestBuilder builder) {
            if (body != null) {
                builder.contentType(MediaType.APPLICATION_JSON).content(body);
            }
            return builder;
        }

        boolean hasBody() {
            return body != null;
        }

        @Override
        public String toString() {
            return validity.name().toLowerCase(Locale.ROOT) + " '" + name + "'";
        }
    }

    /**
     * The example of one route.
     *
     * @param isPublic whether the route answers without a token
     * @param readOnly whether the route changes nothing although its method may; its variants then need no refusal
     */
    record Example(String key, List<Variant> variants, boolean isPublic, boolean readOnly) {

        /** A route behind the login wall. */
        Example(String key, List<Variant> variants) {
            this(key, variants, false, false);
        }

        Example {
            variants = List.copyOf(variants);
            if (isPublic) {
                if (variants.isEmpty() || variants.stream().anyMatch(variant -> variant.validity() == Validity.VALID)) {
                    throw new IllegalArgumentException(
                            key + " is public and needs invalid variants only: a valid one would log someone in");
                }
            }
            boolean safe = isSafe(methodOf(key));
            if (!isPublic
                    && safe
                    && (variants.size() != 1 || variants.getFirst().hasBody())) {
                throw new IllegalArgumentException(
                        key + " has a safe method and needs exactly one variant without" + " a body");
            }
            // An unsafe route needs a valid variant, the positive control, and an invalid one, a real refusal. A route
            // whose variants all go without a body, such as the delete of an item, has no input to get wrong, so it
            // has no natural invalid variant; it may have valid ones only, rather than a made-up refusal. Any other
            // unsafe route still needs both.
            boolean withoutBody = variants.stream().noneMatch(Variant::hasBody);
            if (!isPublic
                    && !readOnly
                    && !safe
                    && (variants.stream().noneMatch(variant -> variant.validity() == Validity.VALID)
                            || (!withoutBody
                                    && variants.stream()
                                            .noneMatch(variant -> variant.validity() == Validity.INVALID)))) {
                throw new IllegalArgumentException(key
                        + " has an unsafe method and needs at least one valid variant, and one invalid variant unless"
                        + " all its variants go without a body");
            }
        }

        HttpMethod method() {
            return methodOf(key);
        }

        String pattern() {
            return key.substring(key.indexOf(' ') + 1);
        }

        /** Whether the route changes something: any method but GET, HEAD, TRACE and OPTIONS, unless read-only. */
        boolean unsafe() {
            return !readOnly && !isSafe(method());
        }

        /** Whether the path points at a note or an item, so membership decides the answer. */
        boolean hasIds() {
            return pattern().contains("{");
        }

        List<Variant> variants(Validity validity) {
            return variants.stream()
                    .filter(variant -> variant.validity() == validity)
                    .toList();
        }

        /** A request to this route with the path variables filled from {@code ids} and the body of variant. */
        MockHttpServletRequestBuilder request(Ids ids, Variant variant) {
            URI uri = UriComponentsBuilder.fromUriString(pattern())
                    .buildAndExpand(Map.of("noteId", ids.noteId(), "itemId", ids.itemId()))
                    .encode()
                    .toUri();
            return variant.applyTo(MockMvcRequestBuilders.request(method(), uri));
        }

        private static HttpMethod methodOf(String key) {
            return HttpMethod.valueOf(key.substring(0, key.indexOf(' ')));
        }

        private static boolean isSafe(HttpMethod method) {
            return HttpMethod.GET.equals(method)
                    || HttpMethod.HEAD.equals(method)
                    || HttpMethod.TRACE.equals(method)
                    || HttpMethod.OPTIONS.equals(method);
        }
    }

    private static Example get(String key) {
        return new Example(key, List.of(Variant.of("no body", Validity.VALID, null)));
    }

    private static Example unsafe(String key, Variant... variants) {
        return new Example(key, Arrays.asList(variants));
    }

    private static Example publicRoute(String key, Variant... variants) {
        return new Example(key, Arrays.asList(variants), true, false);
    }

    /** A route that reads with a method that could change something. */
    private static Example readOnly(String key, Variant... variants) {
        return new Example(key, Arrays.asList(variants), false, true);
    }

    private static Variant valid(String name, Map<String, ?> fields) {
        return Variant.of(name, Validity.VALID, fields);
    }

    private static Variant invalid(String name, Map<String, ?> fields) {
        return Variant.of(name, Validity.INVALID, fields);
    }

    /** The names of the categories of {@code type}, in reverse design order. */
    private static List<String> reversed(NoteType type) {
        List<String> names = new java.util.ArrayList<>(
                Category.forType(type).stream().map(Category::name).toList());
        Collections.reverse(names);
        return names;
    }

    private static Map<String, Example> examples(Example... examples) {
        Map<String, Example> byKey = new TreeMap<>();
        for (Example example : examples) {
            if (byKey.put(example.key(), example) != null) {
                throw new IllegalArgumentException("Two examples for " + example.key());
            }
        }
        return Collections.unmodifiableMap(byKey);
    }
}
