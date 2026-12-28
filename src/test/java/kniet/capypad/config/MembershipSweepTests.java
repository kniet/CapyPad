package kniet.capypad.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.AccountService;
import kniet.capypad.access.AccountService.LinkOutcome;
import kniet.capypad.access.UserService;
import kniet.capypad.config.RouteExamples.Example;
import kniet.capypad.config.RouteExamples.Ids;
import kniet.capypad.config.RouteExamples.Validity;
import kniet.capypad.config.RouteExamples.Variant;
import kniet.capypad.item.ItemService;
import kniet.capypad.item.NoteItemsResponse;
import kniet.capypad.note.NoteResponse;
import kniet.capypad.note.NoteService;
import kniet.capypad.note.NoteService.ShareOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * The access wall seen by someone logged in who may not reach a note (neither its owner, nor the owner's partner while
 * it is shared): on no route with an ID do they get anything of the note or its items, or change anything in the
 * database, whatever data they send, and a note of someone else answers exactly like a note that does not exist, so
 * its ID cannot be probed. The class keeps its old name, from when access was per-note membership.
 *
 * <p>Alice is logged in with a {@code users} row and attacks the note and item of Bob, on every route of
 * {@link RouteCatalog} with {@code {noteId}} or {@code {itemId}}, with every variant of {@link RouteExamples}. Every
 * request has its own pair of database snapshots and a check for the markers Bob's note and item carry, so a route
 * that answers with the right status but still leaks or writes is caught too.
 *
 * <p>Bob and Carol are a pair, and Bob shares a second note of his with her, so access is checked as the pair rule
 * and not as "the creator". The note of Bob that Alice attacks is not shared, so Carol, his partner, is a stranger to
 * it too. Alice is paired with Dave, so sharing her own note is a real change for the positive control.
 */
// Same annotations as SecurityConfigTests and AnonymousAccessSweepTests, so all share one context and database.
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class MembershipSweepTests {

    private static final String ALICE_SUB = "sub-alice";
    private static final String BOB_SUB = "sub-bob";
    private static final String CAROL_SUB = "sub-carol";
    private static final String CAROL_EMAIL = "carol@example.com";
    private static final String DAVE_SUB = "sub-dave";
    private static final String DAVE_EMAIL = "dave@example.com";

    /** A logged-in subject without a {@code users} row: someone whose login was never recorded. */
    private static final String GHOST_SUB = "sub-ghost";

    /** Distance from the highest existing ID to an ID that surely does not exist. */
    private static final long MISSING_OFFSET = 1000;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @Autowired
    private UserService userService;

    @Autowired
    private NoteService noteService;

    @Autowired
    private ItemService itemService;

    @Autowired
    private AccountService accountService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Ids alices;
    private Ids bobs;
    private String aliceNoteMarker;
    private String aliceItemMarker;
    private String bobNoteMarker;
    private String bobItemMarker;
    private Ids shared;
    private String sharedNoteMarker;
    private String sharedItemMarker;

    @BeforeEach
    void setUp() {
        resetFixture();
    }

    /**
     * Rebuilds the fixture from scratch, with new IDs and new markers: Alice, Bob, Carol and Dave with their {@code users}
     * rows, Alice paired with Dave and Bob with Carol, a note of Alice and one of Bob with one item each, and a second
     * note of Bob shared with Carol. The
     * positive control calls it before every request, so a destructive variant cannot leave the next one without its
     * item, whatever the order of the keys.
     */
    private void resetFixture() {
        // Items and visits go with their notes; users are referenced without a cascade, so they go last.
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        long aliceId =
                userService.recordLogin(ALICE_SUB, "alice@example.com", "Alice").getId();
        long bobId = userService.recordLogin(BOB_SUB, "bob@example.com", "Bob").getId();
        userService.recordLogin(CAROL_SUB, CAROL_EMAIL, "Carol");
        userService.recordLogin(DAVE_SUB, DAVE_EMAIL, "Dave");
        assertThat(accountService.link(aliceId, DAVE_EMAIL)).isEqualTo(LinkOutcome.LINKED);
        assertThat(accountService.link(bobId, CAROL_EMAIL)).isEqualTo(LinkOutcome.LINKED);

        // Unique per run, so a marker found in a response can only have come from the fixture.
        String run = UUID.randomUUID().toString().substring(0, 8);
        aliceNoteMarker = "alice-note-" + run;
        aliceItemMarker = "alice-item-" + run;
        bobNoteMarker = "bob-secret-" + run;
        bobItemMarker = "bob-item-secret-" + run;
        alices = fixture(aliceId, aliceNoteMarker, aliceItemMarker);
        bobs = fixture(bobId, bobNoteMarker, bobItemMarker);
        sharedNoteMarker = "bob-shared-" + run;
        sharedItemMarker = "bob-shared-item-" + run;
        shared = fixture(bobId, sharedNoteMarker, sharedItemMarker);
        assertThat(noteService.changeSharing(shared.noteId(), bobId, true)).isEqualTo(ShareOutcome.CHANGED);
    }

    @Test
    void shouldHaveUsersRowsWhenFixtureIsBuilt() {
        requireUserRow(ALICE_SUB);
        requireUserRow(BOB_SUB);
        requireUserRow(CAROL_SUB);
        assertThat(userRows(GHOST_SUB))
                .as("Fixture broken: the ghost subject must have no users row")
                .isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT shared FROM notes WHERE id = ?", Boolean.class, bobs.noteId()))
                .as("Fixture broken: the note Alice attacks must be Bob's alone")
                .isFalse();
    }

    @Test
    void shouldShowSharedNoteToPartnerAndNotFoundToOthersWhenNoteIsShared() throws Exception {
        // The positive control of the pair rule itself: the partner reaches a shared note of the owner like the owner
        // does, while anyone else still gets 404.
        requireUserRow(CAROL_SUB);
        MockHttpServletResponse page = mockMvc.perform(asCarol(get("/api/notes/{noteId}/items", shared.noteId())))
                .andReturn()
                .getResponse();
        assertThat(page.getStatus()).isEqualTo(HttpStatus.OK.value());
        assertThat(page.getContentAsString()).contains(sharedNoteMarker).contains(sharedItemMarker);

        String list = mockMvc.perform(asCarol(get("/api/notes")))
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(list).contains(sharedNoteMarker).doesNotContain(bobNoteMarker);

        MockHttpServletResponse foreign = mockMvc.perform(asAlice(get("/api/notes/{noteId}/items", shared.noteId())))
                .andReturn()
                .getResponse();
        assertThat(foreign.getStatus()).isEqualTo(HttpStatus.NOT_FOUND.value());
        List<String> failures = new ArrayList<>();
        checkNoMarkers(
                failures,
                "GET /api/notes/{noteId}/items on the shared note as Alice",
                foreign,
                sharedNoteMarker,
                sharedItemMarker);
        String alicesList = mockMvc.perform(asAlice(get("/api/notes")))
                .andReturn()
                .getResponse()
                .getContentAsString();
        assertThat(alicesList).doesNotContain(sharedNoteMarker);
        assertThat(failures).as("Shared note seen by a non-member").isEmpty();
    }

    @Test
    void shouldAnswerNotFoundWithoutContentOrChangeWhenNonMemberRequestsAnyRouteWithIds() throws Exception {
        requireUserRow(ALICE_SUB);
        List<String> failures = new ArrayList<>();
        List<String> swept = new ArrayList<>();
        for (String key : RouteCatalog.keys(handlerMapping)) {
            Example example = RouteExamples.forKey(key);
            if (!example.hasIds()) {
                continue;
            }
            swept.add(key);
            for (Variant variant : example.variants()) {
                String label = key + " " + variant + " on Bob's IDs";
                expectNotFound(failures, label, asAlice(example.request(bobs, variant)));
            }
        }

        assertThat(swept).as("Routes with IDs in the catalog").isNotEmpty();
        assertThat(failures).as("Routes answering a non-member").isEmpty();
    }

    @Test
    void shouldAnswerNotFoundWithoutContentOrChangeWhenPartnerRequestsUnsharedNote() throws Exception {
        // Carol is Bob's partner, but the note Alice attacks is not shared: the pair alone opens nothing.
        requireUserRow(CAROL_SUB);
        List<String> failures = new ArrayList<>();
        for (String key : RouteCatalog.keys(handlerMapping)) {
            Example example = RouteExamples.forKey(key);
            if (!example.hasIds()) {
                continue;
            }
            for (Variant variant : example.variants()) {
                expectNotFound(
                        failures, key + " " + variant + " as Bob's partner", asCarol(example.request(bobs, variant)));
            }
        }

        assertThat(failures)
                .as("Routes answering the partner on an unshared note")
                .isEmpty();
    }

    @Test
    void shouldChangeDatabaseWhenMemberSendsValidVariantToOwnNoteAndItem() throws Exception {
        // The positive control of the sweep above: the same examples do something for a member, so "nothing
        // changed" there is a result of the membership check and not of a request that does nothing anyway. Each
        // control meets a fresh fixture: a delete would otherwise leave every later control
        // without Alice's item, and a variant already applied once would change nothing.
        requireUserRow(ALICE_SUB);
        List<String> failures = new ArrayList<>();
        int controls = 0;
        for (String key : RouteCatalog.keys(handlerMapping)) {
            Example example = RouteExamples.forKey(key);
            if (!example.hasIds()) {
                continue;
            }
            for (Variant variant : example.variants(Validity.VALID)) {
                String label = key + " " + variant + " on Alice's own IDs";
                resetFixture();
                Exchange exchange = send(asAlice(example.request(alices, variant)));
                controls++;
                if (exchange.thrown() != null) {
                    failures.add(label + ": request threw " + exchange.thrown());
                    continue;
                }
                int status = exchange.response().getStatus();
                if (example.unsafe()) {
                    if (status >= HttpStatus.BAD_REQUEST.value()) {
                        failures.add(label + ": expected success, got " + status);
                    }
                    if (exchange.after().equals(exchange.before())) {
                        failures.add(label + ": did not change the database");
                    }
                } else {
                    String body = exchange.response().getContentAsString();
                    // A safe route changes nothing, but shows the member what the non-member must not see: the
                    // items with the note, the note, or its members.
                    // The preview of a blank line names no item, only the category it would go to.
                    boolean shown = key.endsWith("/items")
                            ? body.contains(aliceNoteMarker) && body.contains(aliceItemMarker)
                            : key.endsWith("/items/preview")
                                    ? body.contains("\"category\":\"OTHER\"")
                                    : body.contains(aliceNoteMarker) || body.contains("\"Alice\"");
                    if (status != HttpStatus.OK.value() || !shown) {
                        failures.add(label + ": expected 200 with Alice's note, got " + status + ": " + body);
                    }
                }
            }
        }

        assertThat(controls).as("Positive controls sent").isPositive();
        assertThat(failures).as("Examples doing nothing for a member").isEmpty();
    }

    @Test
    void shouldAnswerNotFoundWhenItemIsPostedUnderNoteItDoesNotBelongTo() throws Exception {
        requireUserRow(ALICE_SUB);
        // Both directions: Alice's note with Bob's item, where the note check passes and only the item lookup
        // narrowed to the member and the note stops it, and Bob's note with Alice's item.
        List<Ids> mismatches =
                List.of(new Ids(alices.noteId(), bobs.itemId()), new Ids(bobs.noteId(), alices.itemId()));
        List<String> failures = new ArrayList<>();
        List<String> swept = new ArrayList<>();
        for (String key : RouteCatalog.keys(handlerMapping)) {
            Example example = RouteExamples.forKey(key);
            if (!example.pattern().contains("{itemId}")) {
                continue;
            }
            swept.add(key);
            for (Ids ids : mismatches) {
                for (Variant variant : example.variants()) {
                    String label = key + " " + variant + " on " + ids;
                    expectNotFound(failures, label, asAlice(example.request(ids, variant)));
                }
            }
        }

        assertThat(swept).as("Routes with an item ID in the catalog").isNotEmpty();
        assertThat(failures).as("Routes accepting an item outside its note").isEmpty();
    }

    @Test
    void shouldAnswerForeignLikeMissingWhenNonMemberRequestsAnyRouteWithIds() throws Exception {
        requireUserRow(ALICE_SUB);
        Ids missing = missingIds();
        List<String> failures = new ArrayList<>();
        for (String key : RouteCatalog.keys(handlerMapping)) {
            Example example = RouteExamples.forKey(key);
            if (!example.hasIds()) {
                continue;
            }
            for (Variant variant : example.variants()) {
                String label = key + " " + variant;
                Answer foreign = answer(failures, label + " on Bob's IDs", bobs, example, variant);
                Answer absent = answer(failures, label + " on missing IDs", missing, example, variant);
                if (foreign != null && absent != null && !foreign.equals(absent)) {
                    failures.add(label + ": Bob's resource answers " + foreign + ", a missing one " + absent);
                }
            }
        }

        assertThat(failures)
                .as("Routes telling a foreign resource from a missing one")
                .isEmpty();
    }

    @Test
    void shouldRefuseUnsafeExampleWithoutInvalidVariantWhenVariantsHaveBody() {
        // The relaxed rule covers routes without a body only: a route with input still needs a real refusal.
        List<Variant> variants = List.of(
                Variant.of("valid", Validity.VALID, Map.of("content", "mleko")),
                Variant.of("also valid", Validity.VALID, null));

        assertThatThrownBy(() -> new Example("POST /api/notes/{noteId}/items", variants))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("invalid variant");
    }

    @Test
    void shouldAcceptUnsafeExampleWithOnlyValidVariantWhenRouteTakesNoBody() {
        Example example = new Example(
                "DELETE /api/notes/{noteId}/items/{itemId}", List.of(Variant.of("no body", Validity.VALID, null)));

        assertThat(example.variants(Validity.VALID)).hasSize(1);
        assertThat(example.variants(Validity.INVALID)).isEmpty();
    }

    @Test
    void shouldAnswerWithoutSuccessContentOrChangeWhenLoggedInSubjectHasNoUsersRow() throws Exception {
        assertThat(userRows(GHOST_SUB))
                .as("Fixture broken: the ghost subject must have no users row")
                .isZero();
        List<String> failures = new ArrayList<>();
        for (String key : RouteCatalog.keys(handlerMapping)) {
            Example example = RouteExamples.forKey(key);
            List<Ids> targets = example.hasIds() ? List.of(bobs, alices) : List.of(bobs);
            for (Ids ids : targets) {
                for (Variant variant : example.variants()) {
                    String label = key + " " + variant + " on " + ids;
                    Exchange exchange = send(asGhost(example.request(ids, variant)));
                    // The status is not pinned: today the missing users row ends in an exception (a 500 in a real
                    // container). Only no success, no content and no change are required here.
                    if (!exchange.after().equals(exchange.before())) {
                        failures.add(label + ": changed the database: "
                                + exchange.after().changesSince(exchange.before()));
                    }
                    MockHttpServletResponse response = exchange.response();
                    if (response == null) {
                        continue;
                    }
                    if (HttpStatus.valueOf(response.getStatus()).is2xxSuccessful()) {
                        failures.add(label + ": answered " + response.getStatus());
                    }
                    checkNoMarkers(
                            failures, label, response, bobNoteMarker, bobItemMarker, aliceNoteMarker, aliceItemMarker);
                }
            }
        }

        assertThat(failures)
                .as("Routes answering a logged-in subject without a users row")
                .isEmpty();
    }

    @Test
    void shouldAnswerBadRequestAlikeWhenPathIdIsNotNumber() throws Exception {
        requireUserRow(ALICE_SUB);
        assertThat(userRows(GHOST_SUB)).isZero();
        Variant validItems = RouteExamples.forKey("POST /api/notes/{noteId}/items")
                .variants(Validity.VALID)
                .getFirst();
        List<String> failures = new ArrayList<>();
        for (Probe probe : List.of(
                new Probe("GET /api/notes/abc", () -> get("/api/notes/abc")),
                new Probe("POST /api/notes/abc/items", () -> validItems.applyTo(post("/api/notes/abc/items"))))) {
            Answer alice = nonNumeric(failures, probe.name() + " as Alice", asAlice(probe.request()));
            Answer ghost = nonNumeric(failures, probe.name() + " as ghost", asGhost(probe.request()));
            if (alice != null && ghost != null && !alice.equals(ghost)) {
                failures.add(probe.name() + ": Alice gets " + alice + ", the ghost " + ghost);
            }
        }

        assertThat(failures).as("Routes with a non-numeric ID").isEmpty();
    }

    /** A note of {@code NOTE_TYPE} with one item, created by {@code userId}; neither is categorized by hand. */
    private Ids fixture(long userId, String noteName, String itemContent) {
        NoteResponse note = noteService.create(userId, RouteExamples.NOTE_TYPE, noteName);
        NoteItemsResponse items =
                itemService.addAll(note.id(), userId, itemContent).orElseThrow();
        return new Ids(note.id(), items.groups().getFirst().items().getFirst().id());
    }

    /** IDs above every note and item in the database, so they point at nothing. */
    private Ids missingIds() {
        long note = jdbcTemplate.queryForObject("SELECT COALESCE(MAX(id), 0) FROM notes", Long.class);
        long item = jdbcTemplate.queryForObject("SELECT COALESCE(MAX(id), 0) FROM items", Long.class);
        return new Ids(note + MISSING_OFFSET, item + MISSING_OFFSET);
    }

    /**
     * Fails with a message about the fixture, not about a route, when {@code sub} has no {@code users} row: without
     * it every route answers with the missing-row exception and the sweep would report a misleading result.
     */
    private void requireUserRow(String sub) {
        assertThat(userRows(sub))
                .as("Fixture broken: subject %s has no users row; record its login before sweeping", sub)
                .isEqualTo(1);
    }

    private int userRows(String sub) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM users WHERE google_sub = ?", Integer.class, sub);
    }

    /** Sends {@code request} between two snapshots; an exception MockMvc rethrows is kept instead of a response. */
    private Exchange send(MockHttpServletRequestBuilder request) {
        DatabaseSnapshot before = DatabaseSnapshot.take(jdbcTemplate);
        MockHttpServletResponse response = null;
        Exception thrown = null;
        try {
            response = mockMvc.perform(request).andReturn().getResponse();
        } catch (Exception e) {
            // MockMvc rethrows what the controller throws; keep it so the sweep goes on and names the route.
            thrown = e;
        }
        return new Exchange(before, DatabaseSnapshot.take(jdbcTemplate), response, thrown);
    }

    /** Records a failure unless {@code request} answers 404 without Bob's markers and without changing anything. */
    private void expectNotFound(List<String> failures, String label, MockHttpServletRequestBuilder request)
            throws Exception {
        Exchange exchange = send(request);
        if (!checkUnchanged(failures, label, exchange)) {
            return;
        }
        MockHttpServletResponse response = exchange.response();
        if (response.getStatus() != HttpStatus.NOT_FOUND.value()) {
            failures.add(label + ": expected 404, got " + response.getStatus());
        }
        checkNoMarkers(failures, label, response, bobNoteMarker, bobItemMarker);
    }

    /**
     * Records a failure when the request threw or changed the database; returns whether there is a response to
     * check further.
     */
    private static boolean checkUnchanged(List<String> failures, String label, Exchange exchange) {
        if (!exchange.after().equals(exchange.before())) {
            failures.add(label + ": changed the database: " + exchange.after().changesSince(exchange.before()));
        }
        if (exchange.thrown() != null) {
            failures.add(label + ": request threw " + exchange.thrown());
            return false;
        }
        return true;
    }

    /** Records a failure for each marker found in the body, the error message or the redirect target. */
    private static void checkNoMarkers(
            List<String> failures, String label, MockHttpServletResponse response, String... markers) throws Exception {
        String text = response.getContentAsString() + "\n" + response.getErrorMessage() + "\n"
                + response.getHeader(HttpHeaders.LOCATION);
        for (String marker : markers) {
            if (text.contains(marker)) {
                failures.add(label + ": answer contains the marker " + marker);
            }
        }
    }

    /**
     * The answer of Alice to one route and variant on {@code ids}, or {@code null} with a failure recorded
     * when the request threw.
     */
    private Answer answer(List<String> failures, String label, Ids ids, Example example, Variant variant)
            throws Exception {
        Exchange exchange = send(asAlice(example.request(ids, variant)));
        if (!checkUnchanged(failures, label, exchange)) {
            return null;
        }
        checkNoMarkers(failures, label, exchange.response(), bobNoteMarker, bobItemMarker);
        return Answer.of(exchange.response(), ids);
    }

    /** The answer to a request with a non-numeric ID, which must be 400 and change nothing. */
    private Answer nonNumeric(List<String> failures, String label, MockHttpServletRequestBuilder request)
            throws Exception {
        Exchange exchange = send(request);
        if (!checkUnchanged(failures, label, exchange)) {
            return null;
        }
        if (exchange.response().getStatus() != HttpStatus.BAD_REQUEST.value()) {
            failures.add(label + ": expected 400, got " + exchange.response().getStatus());
        }
        return Answer.of(exchange.response(), null);
    }

    private static MockHttpServletRequestBuilder asAlice(MockHttpServletRequestBuilder request) {
        return request.with(identity(ALICE_SUB, "alice@example.com"));
    }

    private static MockHttpServletRequestBuilder asCarol(MockHttpServletRequestBuilder request) {
        return request.with(identity(CAROL_SUB, CAROL_EMAIL));
    }

    private static MockHttpServletRequestBuilder asGhost(MockHttpServletRequestBuilder request) {
        return request.with(identity(GHOST_SUB, "ghost@example.com"));
    }

    private static JwtRequestPostProcessor identity(String sub, String email) {
        return jwt().jwt(token -> token.subject(sub));
    }

    /** One request and the database around it; exactly one of {@code response} and {@code thrown} is set. */
    private record Exchange(
            DatabaseSnapshot before, DatabaseSnapshot after, MockHttpServletResponse response, Exception thrown) {}

    /**
     * What a response tells its reader: status, error message, redirect target and body. A problem detail names the
     * requested path as its {@code instance}, so the note ID is written as {@code {noteId}} (and the item ID as
     * {@code {itemId}}) before two answers are compared; nothing else is normalized.
     */
    private record Answer(int status, String errorMessage, String location, String body) {

        static Answer of(MockHttpServletResponse response, Ids ids) throws Exception {
            return new Answer(
                    response.getStatus(),
                    response.getErrorMessage(),
                    withoutIds(response.getHeader(HttpHeaders.LOCATION), ids),
                    withoutIds(response.getContentAsString(), ids));
        }

        private static String withoutIds(String text, Ids ids) {
            if (text == null || ids == null) {
                return text;
            }
            return text.replaceAll("\\b" + ids.noteId() + "\\b", "{noteId}")
                    .replaceAll("\\b" + ids.itemId() + "\\b", "{itemId}");
        }
    }

    /** A named request built afresh for each identity. */
    private record Probe(String name, Supplier<MockHttpServletRequestBuilder> builder) {

        MockHttpServletRequestBuilder request() {
            return builder.get();
        }
    }
}
