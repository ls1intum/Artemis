package de.tum.cit.aet.artemis.exam;

import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.GET_EXAM_RESPONSE;
import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.LIVE_EVENTS_RESPONSE;
import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.QUIZ_QUESTION;
import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.SPECIFICATION;
import static de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification.SUBMISSION;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;

import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaFieldAccess;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.exam.util.ExamOpenApiSpecification;

/**
 * Checks the polymorphic exam schemas of the committed OpenAPI specification. The integration tests validate the real exam payloads
 * against it; this test covers what they cannot: a programming submission, which none of them hands in, payloads the specification must
 * reject, and the richer projection that a payload of the plainer one would not miss. It also compares the declared success codes with the
 * controllers.
 */
class ExamOpenApiSpecificationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Map<String, HttpStatus> RESPONSE_BUILDERS = Map.of("ok", HttpStatus.OK, "created", HttpStatus.CREATED, "accepted", HttpStatus.ACCEPTED, "noContent",
            HttpStatus.NO_CONTENT);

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

    /**
     * A client that validates responses reports a failure when the server answers with a success code that the specification does not list, even though the request
     * worked. springdoc lists 200 for every handler without an {@code @ApiResponse}, so a handler that answers with another code has to declare it.
     */
    @Test
    void declaresTheSuccessCodesOfTheControllers() {
        Map<String, Set<Integer>> answered = new TreeMap<>();
        for (JavaClass resource : new ClassFileImporter().importPackages("de.tum.cit.aet.artemis.exam.web")) {
            String tag = resource.getSimpleName().replaceAll("Resource$", "").replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase(Locale.ROOT);
            resource.getMethods().stream().filter(method -> method.isMetaAnnotatedWith(RequestMapping.class))
                    .forEach(method -> answered.put(tag + " " + method.getName(), successCodes(method)));
        }

        Map<String, Set<Integer>> declared = new TreeMap<>();
        SPECIFICATION.path("paths").properties().stream().filter(path -> path.getKey().startsWith("/api/exam/")).flatMap(path -> path.getValue().valueStream())
                .forEach(operation -> {
                    // The operation id is <ApiClass>_<handlerMethod>, see OpenAPIConfiguration#apiClassOperationIdCustomizer.
                    String operationId = operation.path("operationId").asString();
                    String handler = operationId.substring(operationId.indexOf('_') + 1);
                    Set<Integer> codes = new TreeSet<>(operation.path("responses").propertyStream().map(response -> Integer.valueOf(response.getKey())).toList());
                    codes.removeIf(code -> !HttpStatus.valueOf(code).is2xxSuccessful());
                    declared.put(operation.path("tags").path(0).asString() + " " + handler, codes);
                });

        assertThat(declared).as("success codes in the specification against the ones the exam controllers answer with").containsExactlyInAnyOrderEntriesOf(answered);
    }

    /**
     * Reads the success codes a handler answers with from its use of {@link ResponseEntity} and {@link HttpStatus}, including a helper of the same class it calls.
     */
    private static Set<Integer> successCodes(JavaMethod handler) {
        Stream<JavaCodeUnit> helpers = handler.getMethodCallsFromSelf().stream().filter(call -> call.getTargetOwner().equals(handler.getOwner()))
                .flatMap(call -> call.getTarget().resolveMember().stream());
        return Stream.concat(Stream.of(handler), helpers).flatMap(codeUnit -> codeUnit.getAccessesFromSelf().stream()).map(ExamOpenApiSpecificationTest::statusOf)
                .filter(status -> status != null && status.is2xxSuccessful()).map(HttpStatus::value).collect(Collectors.toCollection(TreeSet::new));
    }

    private static HttpStatus statusOf(JavaAccess<?> access) {
        if (access.getTargetOwner().isEquivalentTo(ResponseEntity.class)) {
            return RESPONSE_BUILDERS.get(access.getName());
        }
        return access instanceof JavaFieldAccess && access.getTargetOwner().isEquivalentTo(HttpStatus.class) ? HttpStatus.valueOf(access.getName()) : null;
    }
}
