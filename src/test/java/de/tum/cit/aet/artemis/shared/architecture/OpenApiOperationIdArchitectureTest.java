package de.tum.cit.aet.artemis.shared.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.tngtech.archunit.core.domain.JavaClass;

import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Keeps every method of the generated client named after exactly one operation.
 * <p>
 * An operation id is {@code <ApiClass>_<handlerMethod>} (see {@code OpenAPIConfiguration#apiClassOperationIdCustomizer}), and the client
 * generator drops the prefix in each API class. Handlers of different controllers may therefore share a name. Two operations of one API class
 * with the same handler name still clash: overloads on different paths or HTTP methods, or a handler mapped to several of them. springdoc then
 * appends _1 to one id, and the method names would depend on the order springdoc reads the handlers. Each controller must also have an API class
 * of its own, so that its handler names cannot meet those of another controller. This
 * test reads the controllers that {@code gradle/openapi.gradle} scans, so it fails in the pull request that adds the clash, not when someone
 * regenerates the specification later. {@code pruneOpenApiSpec} rejects a numbered id on regeneration as well.
 */
class OpenApiOperationIdArchitectureTest extends AbstractArchitectureTest {

    private static final Path OPENAPI_GRADLE_SCRIPT = Path.of("gradle", "openapi.gradle");

    @Test
    void everyOperationHasItsOwnHandlerNameInItsApiClass() throws IOException {
        String script = Files.readString(OPENAPI_GRADLE_SCRIPT);
        List<String> scannedPackages = Arrays.asList(property(script, "springdoc\\.packages-to-scan=\" \\+ \\(openApiGroup\\s*\\?\\s*\"[^\"]*\"\\s*:\\s*\"([^\"]+)\"").split(","));
        List<String> excludedPaths = Arrays.asList(property(script, "-Dspringdoc\\.paths-to-exclude=([^\"]+)\"").split(","));
        AntPathMatcher pathMatcher = new AntPathMatcher();

        // springdoc merges handlers on the same path and HTTP method into one operation, hence a set.
        Map<String, Set<String>> operationsById = new TreeMap<>();
        Map<String, Set<String>> controllersByApiClass = new TreeMap<>();
        productionClasses.stream().filter(javaClass -> isScanned(javaClass.getPackageName(), scannedPackages)).filter(javaClass -> javaClass.isAnnotatedWith(RestController.class))
                .filter(javaClass -> !javaClass.isAnnotatedWith(Hidden.class)).map(JavaClass::reflect).forEach(controller -> {
                    // springdoc tags an operation with the controller's @Tag, or else with the controller's name; the tag is the API class.
                    Tag tag = AnnotatedElementUtils.findMergedAnnotation(controller, Tag.class);
                    String apiClass = apiClassName(tag != null ? tag.name() : controller.getSimpleName());
                    controllersByApiClass.computeIfAbsent(apiClass, name -> new TreeSet<>()).add(controller.getName());
                    RequestMapping controllerMapping = AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class);
                    String[] prefixes = controllerMapping == null || controllerMapping.path().length == 0 ? new String[] { "" } : controllerMapping.path();
                    for (Method method : controller.getMethods()) {
                        RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                        Operation operation = AnnotatedElementUtils.findMergedAnnotation(method, Operation.class);
                        if (mapping == null || method.isAnnotationPresent(Hidden.class) || (operation != null && operation.hidden())) {
                            continue;
                        }
                        String handlerName = operation != null && !operation.operationId().isEmpty() ? operation.operationId() : method.getName();
                        String[] paths = mapping.path().length == 0 ? new String[] { "" } : mapping.path();
                        // Without an HTTP method, the handler answers, and springdoc documents, several of them.
                        String[] httpMethods = mapping.method().length == 0 ? new String[] { "every HTTP method of" }
                                : Arrays.stream(mapping.method()).map(Enum::name).toArray(String[]::new);
                        for (String prefix : prefixes) {
                            for (String path : paths) {
                                String fullPath = ("/" + prefix + "/" + path).replaceAll("/+", "/").replaceAll("(.)/$", "$1");
                                if (excludedPaths.stream().noneMatch(excluded -> pathMatcher.match(excluded, fullPath))) {
                                    for (String httpMethod : httpMethods) {
                                        operationsById.computeIfAbsent(apiClass + "." + handlerName, id -> new TreeSet<>())
                                                .add(httpMethod + " " + fullPath + " in " + controller.getSimpleName());
                                    }
                                }
                            }
                        }
                    }
                });

        Map<String, Set<String>> sharedApiClasses = new TreeMap<>(controllersByApiClass);
        sharedApiClasses.values().removeIf(controllers -> controllers.size() == 1);
        assertThat(sharedApiClasses).as("API classes of the generated client that several controllers share, with those controllers. Give each controller"
                + " its own class name, and its own @Tag name if it has one.").isEmpty();

        Map<String, Set<String>> clashes = new TreeMap<>(operationsById);
        clashes.values().removeIf(operations -> operations.size() == 1);
        assertThat(clashes).as("Handler names that would stand for several operations in one API class of the generated client, with those"
                + " operations. Give the handler its own name in its controller, and keep a legacy URL alias out with springdoc.paths-to-exclude in " + OPENAPI_GRADLE_SCRIPT + ".")
                .isEmpty();
    }

    /**
     * The generator names a client class after the words of its tag, whatever separates them, so compare tags by their letters and digits, ignoring case.
     */
    private static String apiClassName(String tag) {
        return tag.replaceAll("[^A-Za-z0-9]", "").toLowerCase(Locale.ROOT);
    }

    private static String property(String script, String regex) {
        Matcher matcher = Pattern.compile(regex).matcher(script);
        assertThat(matcher.find()).as(regex + " in " + OPENAPI_GRADLE_SCRIPT).isTrue();
        return matcher.group(1);
    }

    /**
     * springdoc scans a package and its subpackages.
     */
    private static boolean isScanned(String packageName, List<String> scannedPackages) {
        return scannedPackages.stream().anyMatch(scanned -> packageName.equals(scanned) || packageName.startsWith(scanned + "."));
    }
}
