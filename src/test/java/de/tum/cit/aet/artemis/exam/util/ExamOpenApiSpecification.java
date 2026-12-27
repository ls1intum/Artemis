package de.tum.cit.aet.artemis.exam.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Validates exam payloads against the committed OpenAPI specification with plain JSON Schema semantics, as a validating client would.
 * <p>
 * Under {@code oneOf} a payload must match exactly one branch, so branches that overlap make valid data fail. The validator ignores the
 * OpenAPI {@code discriminator} keyword, so it cannot hide an overlap by picking a branch by name. Integration tests pass the real
 * responses and request bodies they already produce.
 */
public final class ExamOpenApiSpecification {

    public static final String GET_EXAM_RESPONSE = "/paths/~1api~1exam~1courses~1{courseId}~1exams~1{examId}/get/responses/200/content/application~1json/schema";

    public static final String CONDUCTION_RESPONSE = "/paths/~1api~1exam~1courses~1{courseId}~1exams~1{examId}~1student-exams~1{studentExamId}~1conduction/get/responses/200/content/application~1json/schema";

    public static final String SUMMARY_RESPONSE = "/paths/~1api~1exam~1courses~1{courseId}~1exams~1{examId}~1student-exams~1{studentExamId}~1summary/get/responses/200/content/application~1json/schema";

    public static final String SUBMIT_REQUEST = "/paths/~1api~1exam~1courses~1{courseId}~1exams~1{examId}~1student-exams~1submit/post/requestBody/content/application~1json/schema";

    public static final String LIVE_EVENTS_RESPONSE = "/paths/~1api~1exam~1courses~1{courseId}~1exams~1{examId}~1student-exams~1live-events/get/responses/200/content/application~1json/schema";

    public static final String EXAM_ROOM_OVERVIEW_RESPONSE = "/paths/~1api~1exam~1rooms~1overview/get/responses/200/content/application~1json/schema";

    public static final String SUBMISSION = "/components/schemas/SubmitExamSubmission";

    public static final String QUIZ_QUESTION = "/components/schemas/QuizQuestionForExam";

    public static final String EXAM_WITH_EXERCISE_GROUPS = "/components/schemas/ExamWithExerciseGroups";

    public static final String QUIZ_QUESTION_WITH_SOLUTION = "/components/schemas/QuizQuestionWithSolution";

    public static final String QUIZ_QUESTION_WITHOUT_SOLUTION = "/components/schemas/QuizQuestionWithoutSolution";

    private static final Path SPECIFICATION_PATH = Path.of("config", "openapi", "openapi.yaml");

    private static final String SPECIFICATION_IRI = "https://artemis.invalid/openapi.json";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public static final JsonNode SPECIFICATION = readSpecification();

    private static final SchemaRegistry REGISTRY = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12,
            builder -> builder.schemas(Map.of(SPECIFICATION_IRI, JSON.writeValueAsString(SPECIFICATION))));

    private ExamOpenApiSpecification() {
    }

    private static JsonNode readSpecification() {
        try {
            return new YAMLMapper().readTree(Files.readString(SPECIFICATION_PATH));
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Validates a payload against the schema at the given JSON pointer of the specification.
     *
     * @param schemaPointer the JSON pointer of the schema, e.g. {@link #CONDUCTION_RESPONSE}
     * @param payload       the payload to validate
     * @return the validation errors, empty if the payload is valid
     */
    public static List<Error> validate(String schemaPointer, JsonNode payload) {
        JsonNode schemaNode = SPECIFICATION.at(schemaPointer);
        assertThat(schemaNode.isMissingNode()).as("the specification contains %s", schemaPointer).isFalse();
        // The schema is read out of the document, so its references to the components are made absolute to point back into it.
        String schemaJson = schemaNode.toString().replace("\"#/components/", "\"" + SPECIFICATION_IRI + "#/components/");
        SchemaLocation location = SchemaLocation.of("https://artemis.invalid/schema-" + Integer.toHexString(schemaPointer.hashCode()) + ".json");
        Schema schema = REGISTRY.getSchema(location, JSON.readTree(schemaJson));
        return schema.validate(payload);
    }

    /**
     * Asserts that a payload is valid against the schema at the given JSON pointer of the specification.
     *
     * @param schemaPointer the JSON pointer of the schema, e.g. {@link #CONDUCTION_RESPONSE}
     * @param payload       the payload to validate
     */
    public static void assertValid(String schemaPointer, JsonNode payload) {
        assertThat(validate(schemaPointer, payload)).as("%s is valid against %s", payload, schemaPointer).isEmpty();
    }
}
