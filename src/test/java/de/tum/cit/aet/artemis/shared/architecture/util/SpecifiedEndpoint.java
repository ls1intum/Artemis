package de.tum.cit.aet.artemis.shared.architecture.util;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.core.MethodIntrospector;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;

import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * A REST handler whose path and HTTP method are part of the committed specification {@code config/openapi/openapi.yaml}. Endpoints are matched by path and method, never by
 * operation id.
 *
 * @param operation  the HTTP method and path, for example {@code GET /api/quiz/quiz-exercises/{exerciseId}}
 * @param controller the concrete controller
 * @param handler    the handler method, possibly inherited from a superclass of the controller
 */
public record SpecifiedEndpoint(String operation, Class<?> controller, Method handler) {

    /** Tells the reader of a failure how to bring the committed specification and the generated client up to date. */
    public static final String REGENERATE = "Regenerate the specification and the client as described in documentation/docs/developer/openapi.mdx.";

    private static final Path SPECIFICATION = Path.of("config", "openapi", "openapi.yaml");

    private static final List<String> HTTP_METHODS = Stream.of(RequestMethod.values()).map(method -> method.name().toLowerCase(Locale.ROOT)).toList();

    private static final SortedMap<String, SortedSet<Integer>> SUCCESS_CODES_BY_OPERATION = readSpecification();

    /**
     * @return the 2xx codes in the committed specification, by operation
     */
    public static SortedMap<String, SortedSet<Integer>> successCodesByOperation() {
        return SUCCESS_CODES_BY_OPERATION;
    }

    /**
     * @param classes the classes to search for controllers
     * @return the handlers whose operations are in the specification, sorted by operation
     */
    public static List<SpecifiedEndpoint> in(JavaClasses classes) {
        List<SpecifiedEndpoint> endpoints = new ArrayList<>();
        for (JavaClass javaClass : classes) {
            if (!javaClass.isAnnotatedWith(RestController.class)) {
                continue;
            }
            Class<?> controller = javaClass.reflect();
            RequestMapping prefix = AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class);
            Map<Method, RequestMapping> handlers = MethodIntrospector.selectMethods(controller,
                    (Method method) -> AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class));
            handlers.forEach((handler, mapping) -> operations(prefix, mapping).filter(SUCCESS_CODES_BY_OPERATION::containsKey)
                    .forEach(operation -> endpoints.add(new SpecifiedEndpoint(operation, controller, handler))));
        }
        endpoints.sort(Comparator.comparing(SpecifiedEndpoint::operation).thenComparing(SpecifiedEndpoint::name));
        return endpoints;
    }

    /**
     * @return the handler as {@code fully.qualified.Controller#method}
     */
    public String name() {
        return controller.getName() + "#" + handler.getName();
    }

    /**
     * The 2xx codes that springdoc documents. As soon as there is one {@link ApiResponse}, springdoc no longer adds 200 itself. A {@code @ResponseStatus} is always added.
     *
     * @return the documented 2xx codes
     */
    public SortedSet<Integer> documentedSuccessCodes() {
        Operation operation = AnnotatedElementUtils.findMergedAnnotation(handler, Operation.class);
        List<String> annotated = Stream.concat(
                Stream.of(handler, handler.getDeclaringClass()).flatMap(element -> AnnotatedElementUtils.findMergedRepeatableAnnotations(element, ApiResponse.class).stream()),
                operation == null ? Stream.empty() : Stream.of(operation.responses())).map(ApiResponse::responseCode).toList();
        SortedSet<Integer> codes = successCodes(annotated.stream());
        ResponseStatus status = Stream.of(handler, controller).map(element -> AnnotatedElementUtils.findMergedAnnotation(element, ResponseStatus.class)).filter(Objects::nonNull)
                .findFirst().orElse(null);
        if (status != null) {
            codes.add(status.code().value());
        }
        else if (annotated.isEmpty()) {
            codes.add(HttpStatus.OK.value());
        }
        return codes;
    }

    private static Stream<String> operations(RequestMapping controllerMapping, RequestMapping mapping) {
        String[] prefixes = controllerMapping == null || controllerMapping.path().length == 0 ? new String[] { "" } : controllerMapping.path();
        String[] paths = mapping.path().length == 0 ? new String[] { "" } : mapping.path();
        return Stream.of(prefixes).flatMap(prefix -> Stream.of(paths).map(path -> "/" + prefix + "/" + path))
                // A path variable with a pattern, {name:regex}, is documented as {name}.
                .map(path -> path.replaceAll("/+", "/").replaceAll("\\{([^}:]+):[^}]*}", "{$1}").replaceAll("(.)/$", "$1"))
                // The specification lists QUERY as post, because OpenAPI 3.1 does not know it.
                .flatMap(path -> Stream.of(mapping.method()).map(method -> (method == RequestMethod.QUERY ? RequestMethod.POST : method).name() + " " + path)).distinct();
    }

    private static SortedMap<String, SortedSet<Integer>> readSpecification() {
        SortedMap<String, SortedSet<Integer>> codes = new TreeMap<>();
        JsonNode specification = YAMLMapper.builder().build().readTree(SPECIFICATION.toFile());
        specification.path("paths").properties()
                .forEach(path -> path.getValue().properties().stream().filter(operation -> HTTP_METHODS.contains(operation.getKey())).forEach(operation -> codes
                        .put(operation.getKey().toUpperCase(Locale.ROOT) + " " + path.getKey(), successCodes(operation.getValue().path("responses").propertyNames().stream()))));
        return codes;
    }

    /** The range {@code 2XX} does not say which codes are returned. It is no number, so it fails here. */
    private static SortedSet<Integer> successCodes(Stream<String> responseCodes) {
        return responseCodes.filter(code -> code.startsWith("2")).map(Integer::valueOf).collect(Collectors.toCollection(TreeSet::new));
    }
}
