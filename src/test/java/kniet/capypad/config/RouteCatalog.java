package kniet.capypad.config;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * The routes of the application, read from the running context rather than listed by hand, so a new
 * {@code @*Mapping} reaches every sweep without anyone adding its URL.
 *
 * <p>Each route is a key {@code "<METHOD> <pattern>"}, for example {@code "POST /api/notes/{noteId}/items"}. Only handler
 * methods of beans in {@code kniet.capypad} count; framework routes such as {@code /error} are pinned separately by
 * the public set in {@link AnonymousAccessSweepTests}.
 *
 * <p>The catalog refuses a route it cannot describe exactly instead of guessing: a mapping without an explicit HTTP
 * method would answer to any method, and a path variable other than {@link #PATH_VARIABLES} has no fixture to point
 * at. Either one fails with the name of the handler method.
 */
final class RouteCatalog {

    /** The path variables the sweeps know how to fill with the ID of a real note and item. */
    static final Set<String> PATH_VARIABLES = Set.of("noteId", "itemId");

    private static final String APPLICATION_PACKAGE = "kniet.capypad";
    private static final Pattern PATH_VARIABLE = Pattern.compile("\\{([^}]*)}");

    private RouteCatalog() {}

    /**
     * Returns the keys of every application route, sorted.
     *
     * @param handlerMapping the {@code requestMappingHandlerMapping} bean, injected by name
     * @throws IllegalStateException when a route has no explicit HTTP method or an unknown path variable
     */
    static Set<String> keys(RequestMappingHandlerMapping handlerMapping) {
        Set<String> keys = new TreeSet<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry :
                handlerMapping.getHandlerMethods().entrySet()) {
            HandlerMethod handlerMethod = entry.getValue();
            if (!isApplicationHandler(handlerMethod)) {
                continue;
            }
            RequestMappingInfo info = entry.getKey();
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            if (methods.isEmpty()) {
                throw new IllegalStateException("Route of " + handlerMethod
                        + " has no explicit HTTP method; map it with @GetMapping, @PostMapping and the like,"
                        + " so the sweeps know which method to send");
            }
            for (String pattern : info.getPatternValues()) {
                requireKnownPathVariables(pattern, handlerMethod);
                for (RequestMethod method : methods) {
                    keys.add(method.name() + " " + pattern);
                }
            }
        }
        return keys;
    }

    private static boolean isApplicationHandler(HandlerMethod handlerMethod) {
        String packageName = handlerMethod.getBeanType().getPackageName();
        return packageName.equals(APPLICATION_PACKAGE) || packageName.startsWith(APPLICATION_PACKAGE + ".");
    }

    private static void requireKnownPathVariables(String pattern, HandlerMethod handlerMethod) {
        Matcher matcher = PATH_VARIABLE.matcher(pattern);
        while (matcher.find()) {
            String variable = matcher.group(1);
            if (!PATH_VARIABLES.contains(variable)) {
                throw new IllegalStateException("Route " + pattern + " of " + handlerMethod
                        + " has the path variable {" + variable + "}, but the sweeps only know " + PATH_VARIABLES
                        + "; teach RouteExamples and the sweep fixtures what to put there");
            }
        }
    }
}
