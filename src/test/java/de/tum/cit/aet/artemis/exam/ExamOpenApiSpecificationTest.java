package de.tum.cit.aet.artemis.exam;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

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
 * Under {@code oneOf} a payload must match exactly one branch. Branches that overlap make valid data fail, so each polymorphic exam schema
 * either tells its branches apart by a single discriminator value per branch, or uses {@code anyOf} where two projections overlap on
 * purpose. The validator ignores the OpenAPI {@code discriminator} keyword, so it cannot hide an overlap by picking a branch by name.
 */
class ExamOpenApiSpecificationTest {

    private static final Path SPECIFICATION = Path.of("config", "openapi", "openapi.yaml");

    private static final String SPECIFICATION_IRI = "https://artemis.invalid/openapi.json";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final String GET_EXAM_RESPONSE = "/paths/~1api~1exam~1courses~1{courseId}~1exams~1{examId}/get/responses/200/content/application~1json/schema";

    private static final String LIVE_EVENTS_RESPONSE = "/paths/~1api~1exam~1courses~1{courseId}~1exams~1{examId}~1student-exams~1live-events/get/responses/200/content/application~1json/schema";

    private static final String SUBMISSION = "/components/schemas/SubmitExamSubmission";

    private static final String QUIZ_QUESTION = "/components/schemas/QuizQuestionForExam";

    private static JsonNode specification;

    private static SchemaRegistry registry;

    @BeforeAll
    static void loadSpecification() throws IOException {
        specification = new YAMLMapper().readTree(Files.readString(SPECIFICATION));
        String specificationJson = JSON.writeValueAsString(specification);
        registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12, builder -> builder.schemas(Map.of(SPECIFICATION_IRI, specificationJson)));
    }

    private static Stream<Arguments> validPayloads() {
        return Stream.of(Arguments.of("scalar exam", GET_EXAM_RESPONSE, "{\"id\":1,\"title\":\"Exam\",\"examMode\":\"REAL\",\"channelName\":\"exam-1\"}"),
                Arguments.of("detailed exam", GET_EXAM_RESPONSE, detailedExam()),
                Arguments.of("text submission", SUBMISSION, "{\"id\":4,\"submissionExerciseType\":\"text\",\"text\":\"My answer\"}"),
                Arguments.of("modeling submission", SUBMISSION, "{\"id\":4,\"submissionExerciseType\":\"modeling\",\"model\":\"{}\"}"),
                Arguments.of("quiz submission", SUBMISSION, "{\"id\":4,\"submissionExerciseType\":\"quiz\"}"),
                Arguments.of("programming submission", SUBMISSION, "{\"id\":4,\"submissionExerciseType\":\"programming\"}"),
                Arguments.of("file upload submission", SUBMISSION, "{\"id\":4,\"submissionExerciseType\":\"file-upload\"}"),
                Arguments.of("live events", LIVE_EVENTS_RESPONSE,
                        """
                                [{"eventType":"examWideAnnouncement","id":1,"createdDate":"2026-01-01T10:00:00Z","text":"Read task 2 again"},
                                 {"eventType":"examAttendanceCheck","id":2,"createdDate":"2026-01-01T10:00:00Z","text":"Show your ID"},
                                 {"eventType":"workingTimeUpdate","id":3,"createdDate":"2026-01-01T10:00:00Z","newWorkingTime":3600,"oldWorkingTime":3000,"courseWide":true},
                                 {"eventType":"problemStatementUpdate","id":4,"createdDate":"2026-01-01T10:00:00Z","text":"Fixed a typo","problemStatement":"New","exerciseId":5,"exerciseName":"Task"}]"""),
                Arguments.of("quiz question without solution", QUIZ_QUESTION,
                        "{\"id\":1,\"type\":\"multiple-choice\",\"title\":\"Q\",\"answerOptions\":[{\"id\":2,\"text\":\"A\"}]}"),
                Arguments.of("quiz question with solution", QUIZ_QUESTION,
                        "{\"id\":1,\"type\":\"multiple-choice\",\"title\":\"Q\",\"explanation\":\"Because\",\"answerOptions\":[{\"id\":2,\"text\":\"A\",\"isCorrect\":true}]}"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("validPayloads")
    void acceptsValidPayload(String description, String schemaPointer, String payload) {
        assertThat(validate(schemaPointer, payload)).as(description).isEmpty();
    }

    private static Stream<Arguments> invalidPayloads() {
        return Stream.of(Arguments.of("submission of an unknown type", SUBMISSION, "{\"id\":4,\"submissionExerciseType\":\"essay\",\"text\":\"My answer\"}"),
                Arguments.of("submission without a type", SUBMISSION, "{\"id\":4,\"text\":\"My answer\"}"),
                Arguments.of("live event of an unknown type", LIVE_EVENTS_RESPONSE, "[{\"eventType\":\"examEnded\",\"id\":1,\"createdDate\":\"2026-01-01T10:00:00Z\"}]"),
                Arguments.of("live event without a type", LIVE_EVENTS_RESPONSE, "[{\"id\":1,\"createdDate\":\"2026-01-01T10:00:00Z\",\"text\":\"Hello\"}]"),
                Arguments.of("quiz question of an unknown type", QUIZ_QUESTION, "{\"id\":1,\"type\":\"essay\",\"title\":\"Q\"}"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidPayloads")
    void rejectsInvalidPayload(String description, String schemaPointer, String payload) {
        assertThat(validate(schemaPointer, payload)).as(description).isNotEmpty();
    }

    /**
     * The detailed exam response that {@link ExamDtoWireContractIntegrationTest} pins, with its placeholders filled in.
     */
    private static String detailedExam() {
        return ExamDtoWireContractIntegrationTest.DETAILED_EXAM_JSON.replace("\"<id>\"", "1").replace("<date>", "2026-01-01T10:00:00Z").replace("<text>", "Text");
    }

    private static List<Error> validate(String schemaPointer, String payload) {
        JsonNode schemaNode = specification.at(schemaPointer);
        assertThat(schemaNode.isMissingNode()).as("the specification contains %s", schemaPointer).isFalse();
        // The schema is read out of the document, so its references to the components are made absolute to point back into it.
        String schemaJson = schemaNode.toString().replace("\"#/components/", "\"" + SPECIFICATION_IRI + "#/components/");
        SchemaLocation location = SchemaLocation.of("https://artemis.invalid/schema-" + Integer.toHexString(schemaPointer.hashCode()) + ".json");
        Schema schema = registry.getSchema(location, JSON.readTree(schemaJson));
        return schema.validate(JSON.readTree(payload));
    }
}
