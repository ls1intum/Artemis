package de.tum.cit.aet.artemis.core.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.HandlerMapping;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * The committed OpenAPI specification, from which the client is generated, as JSON Schema.
 * <p>
 * {@link RequestUtilService} passes every response of an integration test to {@link #assertValidResponse}, so a test fails when the server sends something else than the
 * specification promises.
 * <p>
 * Under {@code oneOf} a payload must match exactly one branch, so branches that overlap make valid data fail. The validator ignores the OpenAPI {@code discriminator} keyword,
 * so it cannot hide an overlap by picking a branch by name.
 */
public final class OpenApiSpecification {

    private static final String SPECIFICATION_IRI = "https://artemis.invalid/openapi.json";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public static final JsonNode SPECIFICATION = new YAMLMapper().readTree(Path.of("config", "openapi", "openapi.yaml").toFile());

    private static final SchemaRegistry REGISTRY = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12,
            builder -> builder.schemas(Map.of(SPECIFICATION_IRI, JSON.writeValueAsString(SPECIFICATION))));

    private static final Map<String, Schema> SCHEMAS = new ConcurrentHashMap<>();

    private OpenApiSpecification() {
    }

    /**
     * Validates a payload against the schema at the given JSON pointer of the specification.
     *
     * @param schemaPointer the JSON pointer of the schema
     * @param payload       the payload to validate
     * @return the validation errors, empty if the payload is valid
     */
    public static List<Error> validate(String schemaPointer, JsonNode payload) {
        return SCHEMAS.computeIfAbsent(schemaPointer, OpenApiSpecification::readSchema).validate(payload);
    }

    private static Schema readSchema(String schemaPointer) {
        JsonNode schemaNode = SPECIFICATION.at(schemaPointer);
        assertThat(schemaNode.isMissingNode()).as("the specification contains %s", schemaPointer).isFalse();
        // The schema is read out of the document, so its references to the components are made absolute to point back into it.
        String schemaJson = schemaNode.toString().replace("\"#/components/", "\"" + SPECIFICATION_IRI + "#/components/");
        SchemaLocation location = SchemaLocation.of("https://artemis.invalid/schema-" + SCHEMAS.size() + "-" + Integer.toHexString(schemaPointer.hashCode()) + ".json");
        return REGISTRY.getSchema(location, JSON.readTree(schemaJson));
    }

    /**
     * Asserts that a payload is valid against the schema at the given JSON pointer of the specification.
     *
     * @param schemaPointer the JSON pointer of the schema
     * @param payload       the payload to validate
     */
    public static void assertValid(String schemaPointer, JsonNode payload) {
        assertThat(validate(schemaPointer, payload)).as("%s is valid against %s", payload, schemaPointer).isEmpty();
    }

    /**
     * Asserts that a successful response is valid against the specification of its endpoint: a JSON body matches the schema, and an empty body is documented. Endpoints that are
     * not part of the specification are skipped.
     *
     * @param result the answered request
     */
    static void assertValidResponse(MvcResult result) throws Exception {
        MockHttpServletResponse response = result.getResponse();
        Object pattern = result.getRequest().getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        if (pattern == null || !HttpStatus.valueOf(response.getStatus()).is2xxSuccessful()) {
            return;
        }
        // Spring keeps the regular expression of a path variable in the pattern, the specification only has the name of the variable.
        String path = pattern.toString().replaceAll("\\{(\\w+):[^{}]*}", "{$1}");
        // The specification lists QUERY as post, because OpenAPI 3.1 does not know it.
        String method = HttpMethod.QUERY.matches(result.getRequest().getMethod()) ? HttpMethod.POST.name() : result.getRequest().getMethod();
        String endpoint = "/paths/" + path.replace("~", "~0").replace("/", "~1") + "/" + method.toLowerCase(Locale.ROOT);
        String schemaPointer = responseSchema(endpoint, response.getStatus());
        if (schemaPointer == null) {
            return;
        }
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        if (body.isBlank()) {
            assertThat(validate(schemaPointer, JSON.nullNode())).as("""
                    %s %s answers %s without a body, but config/openapi/openapi.yaml promises one, so the generated client would not expect null.
                    Annotate the handler with @NullableSuccessBody, or document the 204 with @ApiResponse, and generate the specification and the client again.""",
                    result.getRequest().getMethod(), pattern, response.getStatus()).isEmpty();
        }
        else if (response.getContentType() != null && MediaType.parseMediaType(response.getContentType()).isCompatibleWith(MediaType.APPLICATION_JSON)) {
            assertThat(validate(schemaPointer, JSON.readTree(body))).as("""
                    The response of %s %s does not match config/openapi/openapi.yaml, so the generated client would misread it.
                    Correct the annotations of the DTO (for example @Nullable for a value that can be missing) and generate the specification and the client again.""",
                    result.getRequest().getMethod(), pattern).isEmpty();
        }
    }

    /**
     * springdoc declares 200 for a handler without an {@code @ApiResponse}, also when it answers with another success code. The body is the same, so its schema is used then.
     *
     * @return the JSON pointer of the schema, or null if the response is documented without a JSON body or not at all
     */
    private static String responseSchema(String endpoint, int status) {
        boolean statusIsDeclared = !SPECIFICATION.at(endpoint + "/responses/" + status).isMissingNode();
        String pointer = endpoint + "/responses/" + (statusIsDeclared ? status : HttpStatus.OK.value()) + "/content/application~1json/schema";
        return SPECIFICATION.at(pointer).isMissingNode() ? null : pointer;
    }
}
