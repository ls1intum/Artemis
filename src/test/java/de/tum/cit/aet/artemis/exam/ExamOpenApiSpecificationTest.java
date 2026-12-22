package de.tum.cit.aet.artemis.exam;

import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.GET_EXAM_RESPONSE;
import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.LIVE_EVENTS_RESPONSE;
import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.QUIZ_QUESTION;
import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.SPECIFICATION;
import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.SUBMISSION;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification;

/**
 * Checks the polymorphic exam schemas of the committed OpenAPI specification. The integration tests validate the real exam payloads
 * against it; this test covers what they cannot: a programming submission, which none of them hands in, payloads the specification must
 * reject, and the richer projection that a payload of the plainer one would not miss.
 */
class ExamOpenApiSpecificationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The conduction responses in the integration tests carry no programming submission, so no real hand-in body does either.
     */
    @Test
    void acceptsProgrammingSubmission() {
        assertThat(ExamOpenApiSpecification.validate(SUBMISSION, JSON.readTree("{\"id\":4,\"submissionExerciseType\":\"programming\"}"))).isEmpty();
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
        assertThat(ExamOpenApiSpecification.validate(schemaPointer, JSON.readTree(payload))).as(description).isNotEmpty();
    }

    private static Stream<Arguments> overlappingProjections() {
        return Stream.of(Arguments.of(GET_EXAM_RESPONSE, new String[] { "#/components/schemas/Exam", "#/components/schemas/ExamWithExerciseGroups" }),
                Arguments.of(QUIZ_QUESTION, new String[] { "#/components/schemas/QuizQuestionWithSolution", "#/components/schemas/QuizQuestionWithoutSolution" }));
    }

    /**
     * The plainer projection accepts extra properties, so a payload of the richer one stays valid if the richer branch is dropped. Only the
     * list of branches itself shows that.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("overlappingProjections")
    void listsBothOverlappingProjections(String schemaPointer, String[] references) {
        JsonNode branches = SPECIFICATION.at(schemaPointer + "/anyOf");
        assertThat(branches.isArray()).as("%s is an anyOf", schemaPointer).isTrue();
        assertThat(branches.valueStream().map(branch -> branch.path("$ref").asString())).as("branches of %s", schemaPointer).containsExactlyInAnyOrder(references);
    }
}
