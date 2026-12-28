package kniet.capypad.config;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.ServletException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import kniet.capypad.item.ItemService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.DelegatingServletInputStream;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestSizeFilterTests {

    private static final int LIMIT = RequestSizeFilter.MAX_BODY_BYTES;

    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private final MockFilterChain chain = new MockFilterChain();

    @Test
    void shouldPassBodyOnWhenDeclaredLengthIsAtLimit() throws Exception {
        filter(declared(new byte[LIMIT]));

        assertThat(chain.getRequest().getInputStream().readAllBytes()).hasSize(LIMIT);
    }

    @Test
    void shouldRefuseWithoutReadingWhenDeclaredLengthIsOverLimit() throws Exception {
        MockHttpServletRequest request = declared(new byte[LIMIT + 1]);

        filter(request);

        assertRefused();
        assertThat(request.getInputStream().available()).isEqualTo(LIMIT + 1);
    }

    @Test
    void shouldPassWholeBodyOnWhenUndeclaredBodyIsAtLimit() throws Exception {
        byte[] body = new byte[LIMIT];
        body[0] = 1;
        body[LIMIT - 1] = 2;

        filter(undeclared(new ByteArrayInputStream(body)));

        assertThat(chain.getRequest().getInputStream().readAllBytes()).isEqualTo(body);
    }

    @Test
    void shouldStopReadingRightAfterLimitWhenUndeclaredBodyIsOverIt() throws Exception {
        ByteArrayInputStream body = new ByteArrayInputStream(new byte[10 * LIMIT]);

        filter(undeclared(body));

        assertRefused();
        assertThat(body.available()).isEqualTo(9 * LIMIT - 1);
    }

    @Test
    void shouldPassOnWhenRequestHasNoBody() throws Exception {
        filter(undeclared(InputStream.nullInputStream()));

        assertThat(chain.getRequest().getInputStream().readAllBytes()).isEmpty();
    }

    @Test
    void shouldHoldLongestTextItemServiceSplitsWhenEveryCharacterTakesThreeBytes() {
        // ItemService.MAX_BATCH_LENGTH, which is not visible here.
        int longestText = 4 * ItemService.MAX_LINES_PER_BATCH * (ItemService.MAX_CONTENT_LENGTH + 2);

        assertThat(3 * longestText + "{\"content\":\"\",\"merge\":false,\"autoCategories\":false}".length())
                .isLessThan(LIMIT);
    }

    private void filter(MockHttpServletRequest request) throws ServletException, IOException {
        new RequestSizeFilter().doFilter(request, response, chain);
    }

    private void assertRefused() throws IOException {
        assertThat(chain.getRequest()).isNull();
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getContentAsString()).contains("\"code\":\"REQUEST_TOO_LARGE\"");
    }

    private static MockHttpServletRequest declared(byte[] body) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/auth/google");
        request.setContent(body);
        return request;
    }

    /** The mock answers -1 for the length of a request without content, as Tomcat does for a chunked one. */
    private static MockHttpServletRequest undeclared(InputStream body) {
        return new MockHttpServletRequest("POST", "/api/auth/google") {
            @Override
            public DelegatingServletInputStream getInputStream() {
                return new DelegatingServletInputStream(body);
            }
        };
    }
}
