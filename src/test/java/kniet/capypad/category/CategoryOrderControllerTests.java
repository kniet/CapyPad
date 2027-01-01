package kniet.capypad.category;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import kniet.capypad.TestcontainersConfiguration;
import kniet.capypad.access.UserService;
import kniet.capypad.item.ItemService;
import kniet.capypad.note.NoteService;
import kniet.capypad.note.NoteType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class CategoryOrderControllerTests {

    private static final String ALICE_SUB = "sub-alice";
    private static final String PACKING_REVERSED =
            "[\"OTHER\",\"GEAR\",\"FIRST_AID\",\"ELECTRONICS\",\"COSMETICS\",\"CLOTHES\",\"DOCUMENTS\"]";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserService userService;

    @Autowired
    private CategoryOrderService categoryOrderService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private NoteService noteService;

    @Autowired
    private ItemService itemService;

    private long aliceId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM notes");
        jdbcTemplate.update("DELETE FROM users");
        aliceId =
                userService.recordLogin(ALICE_SUB, "alice@example.com", "Alice").getId();
    }

    @Test
    void shouldListOrdersOfTypesWithCategoriesWithNamesHuesAndCounts() throws Exception {
        long note = noteService.create(aliceId, NoteType.SHOPPING, "Moja").id();
        itemService.addAll(note, aliceId, "mleko\nser").orElseThrow();

        mockMvc.perform(get("/api/category-orders").with(jwt().jwt(token -> token.subject(ALICE_SUB))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].type").value("SHOPPING"))
                .andExpect(jsonPath("$[0].categories[0].id").value("PRODUCE"))
                .andExpect(jsonPath("$[0].categories[0].name").value("Warzywa i owoce"))
                .andExpect(jsonPath("$[0].categories[0].hue").value(145))
                .andExpect(jsonPath("$[0].categories[9].id").value("OTHER"))
                .andExpect(jsonPath("$[0].categories[9].hue").isEmpty())
                .andExpect(jsonPath("$[1].type").value("PACKING"))
                .andExpect(jsonPath("$[1].categories[0].name").value("Dokumenty"))
                .andExpect(jsonPath("$[2].type").value("ENTERTAINMENT"))
                .andExpect(jsonPath("$[2].categories[0].name").value("Filmy"))
                .andExpect(jsonPath("$[0].counts.DAIRY").value(2))
                .andExpect(jsonPath("$[0].counts.PRODUCE").value(0))
                .andExpect(jsonPath("$[0].counts.OTHER").value(0))
                .andExpect(jsonPath("$[1].counts.GEAR").value(0));
    }

    @Test
    void shouldStoreNewOrderAndAnswerWithIt() throws Exception {
        change("{\"type\":\"PACKING\",\"categories\":" + PACKING_REVERSED + "}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("PACKING"))
                .andExpect(jsonPath("$.categories[0].id").value("OTHER"))
                .andExpect(jsonPath("$.categories[6].id").value("DOCUMENTS"))
                .andExpect(jsonPath("$.counts.DOCUMENTS").value(0));

        assertThat(categoryOrderService.orderFor(aliceId, NoteType.PACKING).getFirst())
                .isEqualTo(Category.OTHER);
    }

    @Test
    void shouldRefuseMissingTypeOrIncompleteOrForeignOrder() throws Exception {
        change("{\"categories\":" + PACKING_REVERSED + "}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TYPE_REQUIRED"));
        change("{\"type\":\"PACKING\",\"categories\":[\"OTHER\",\"GEAR\"]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ORDER_INVALID"))
                .andExpect(jsonPath("$.detail").value(CategoryOrderController.ORDER_INVALID_MESSAGE));
        change("{\"type\":\"SHOPPING\",\"categories\":" + PACKING_REVERSED + "}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ORDER_INVALID"));
        change("{\"type\":\"PACKING\"}").andExpect(status().isBadRequest());

        assertThat(categoryOrderService.orderFor(aliceId, NoteType.PACKING))
                .isEqualTo(Category.forType(NoteType.PACKING));
    }

    private ResultActions change(String body) throws Exception {
        return mockMvc.perform(put("/api/category-orders")
                .with(jwt().jwt(token -> token.subject(ALICE_SUB)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }
}
