package kniet.capypad.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuses a request body over {@value #MAX_BODY_BYTES} bytes with 413 before anything reads it. Without it a JSON body
 * has no limit at all, and an anonymous login request could fill the heap.
 *
 * <p>A declared length is enough to decide, because Tomcat never hands over more than was declared. A body without one
 * (chunked) is read here, up to the limit, and passed on from memory.
 */
class RequestSizeFilter extends OncePerRequestFilter {

    /**
     * Holds the longest text {@code ItemService} still splits into lines, 20 400 characters, at the worst case of
     * 3 bytes of UTF-8 per character: 61 200 bytes and the JSON around it. So every too long list a person can paste up
     * to that length still gets the message of the item rules. A Google ID token takes 1-2 KB.
     */
    static final int MAX_BODY_BYTES = 64 * 1024;

    static final String TOO_LARGE_BODY = "{\"type\":\"about:blank\",\"title\":\"Content Too Large\",\"status\":413,"
            + "\"detail\":\"Za dużo danych naraz. Podziel je na mniejsze części.\",\"code\":\"REQUEST_TOO_LARGE\"}";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long declaredLength = request.getContentLengthLong();
        if (declaredLength > MAX_BODY_BYTES) {
            refuse(response);
            return;
        }
        if (declaredLength >= 0) {
            chain.doFilter(request, response);
            return;
        }
        // Ends at once for a request without a body, such as a GET.
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            refuse(response);
            return;
        }
        chain.doFilter(new BufferedBodyRequest(request, body), response);
    }

    private static void refuse(HttpServletResponse response) throws IOException {
        ProblemResponses.write(response, HttpStatus.CONTENT_TOO_LARGE.value(), TOO_LARGE_BODY);
    }

    /** The request with its already read body. Only the stream is replaced: Spring MVC reads JSON through it. */
    private static final class BufferedBodyRequest extends HttpServletRequestWrapper {

        private final ServletInputStream body;

        BufferedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = new BufferedBody(body);
        }

        @Override
        public ServletInputStream getInputStream() {
            return body;
        }
    }

    private static final class BufferedBody extends ServletInputStream {

        private final ByteArrayInputStream bytes;

        BufferedBody(byte[] body) {
            this.bytes = new ByteArrayInputStream(body);
        }

        @Override
        public int read() {
            return bytes.read();
        }

        @Override
        public int read(byte[] target, int offset, int length) {
            return bytes.read(target, offset, length);
        }

        @Override
        public boolean isFinished() {
            return bytes.available() == 0;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(ReadListener listener) {
            throw new UnsupportedOperationException("Bodies are read synchronously");
        }
    }
}
