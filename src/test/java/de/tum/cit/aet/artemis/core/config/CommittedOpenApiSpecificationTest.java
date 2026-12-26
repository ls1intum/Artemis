package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.Reader;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.yaml.snakeyaml.Yaml;

import de.tum.cit.aet.artemis.shared.architecture.AbstractArchitectureTest;
import de.tum.cit.aet.artemis.shared.architecture.util.SpecifiedEndpoint;

/**
 * The specification in {@code config/openapi/openapi.yaml} is the input of the generated client. A reference to a schema that is not part of it makes the generator emit an
 * import of a model that does not exist, so every reference of the committed file has to resolve.
 */
class CommittedOpenApiSpecificationTest extends AbstractArchitectureTest {

    private static final Path SPECIFICATION = Path.of("config", "openapi", "openapi.yaml");

    /** The factory methods of {@link ResponseEntity} and the constants of {@link HttpStatus} for the success codes other than 200. */
    private static final Map<String, Integer> SUCCESS_CODES = Map.of("created", 201, "CREATED", 201, "accepted", 202, "ACCEPTED", 202, "noContent", 204, "NO_CONTENT", 204);

    /** Operations that a security filter answers, not a controller. */
    private static final Set<String> OPERATIONS_OF_FILTERS = Set.of("POST /api/lti/public/lti13/auth-login");

    /** Endpoints that use a success code without documenting it, as {@code fully.qualified.SomeResource#method}. This list may only shrink. */
    private static final Set<String> UNDOCUMENTED_SUCCESS_CODES_BASELINE = Set.of("de.tum.cit.aet.artemis.assessment.web.BonusResource#createBonusForExam",
            "de.tum.cit.aet.artemis.assessment.web.ComplaintResource#createComplaint", "de.tum.cit.aet.artemis.assessment.web.ComplaintResponseResource#lockComplaint",
            "de.tum.cit.aet.artemis.assessment.web.PresentationAssessmentResource#createPresentationAssessment",
            "de.tum.cit.aet.artemis.assessment.web.PresentationAssessmentResource#deletePresentationAssessment",
            "de.tum.cit.aet.artemis.assessment.web.PresentationAssessmentResource#deletePresentationAssessmentInstance",
            "de.tum.cit.aet.artemis.assessment.web.RatingResource#createRatingForResult", "de.tum.cit.aet.artemis.assessment.web.ResultResource#createResultForExternalSubmission",
            "de.tum.cit.aet.artemis.assessment.web.TutorEffortResource#calculateTutorEfforts",
            "de.tum.cit.aet.artemis.assessment.web.TutorParticipationResource#initTutorParticipation",
            "de.tum.cit.aet.artemis.hyperion.web.HyperionCodeGenerationResource#getActiveCodeGenerationJob",
            "de.tum.cit.aet.artemis.hyperion.web.HyperionExerciseGenerationResource#generateExercise",
            "de.tum.cit.aet.artemis.hyperion.web.HyperionExerciseGenerationResource#getExerciseGenerationStatus",
            "de.tum.cit.aet.artemis.hyperion.web.HyperionExerciseVariantResource#cancelJob",
            "de.tum.cit.aet.artemis.hyperion.web.HyperionProgrammingVariantResource#generateProgrammingVariant",
            "de.tum.cit.aet.artemis.hyperion.web.HyperionQuizQuestionPoolResource#cancelQuizQuestionPoolBuild",
            "de.tum.cit.aet.artemis.hyperion.web.HyperionQuizQuestionPoolResource#deleteQuizQuestionPoolQuestion",
            "de.tum.cit.aet.artemis.hyperion.web.HyperionQuizQuestionPoolResource#startQuizQuestionPoolBuild",
            "de.tum.cit.aet.artemis.hyperion.web.admin.AdminHyperionGenerationMonitoringResource#cancelGeneration",
            "de.tum.cit.aet.artemis.hyperion.web.admin.AdminHyperionGenerationResource#recoverWedgedSlot",
            "de.tum.cit.aet.artemis.lecture.web.ExerciseUnitResource#createExerciseUnit", "de.tum.cit.aet.artemis.lecture.web.LectureResource#createLectureSeries",
            "de.tum.cit.aet.artemis.lecture.web.LectureResource#importLecture", "de.tum.cit.aet.artemis.lecture.web.OnlineUnitResource#createOnlineUnit",
            "de.tum.cit.aet.artemis.lecture.web.TextUnitResource#createTextUnit", "de.tum.cit.aet.artemis.lecture.web.TumLiveUploadResource#discardUpload",
            "de.tum.cit.aet.artemis.quiz.web.QuizExerciseCreationUpdateResource#createCourseQuizExercise",
            "de.tum.cit.aet.artemis.quiz.web.QuizExerciseCreationUpdateResource#createExamQuizExercise",
            "de.tum.cit.aet.artemis.quiz.web.QuizExerciseDeletionResource#deleteQuizExercise", "de.tum.cit.aet.artemis.tutorialgroup.web.TutorialGroupFreePeriodResource#create",
            "de.tum.cit.aet.artemis.tutorialgroup.web.TutorialGroupFreePeriodResource#delete",
            "de.tum.cit.aet.artemis.tutorialgroup.web.TutorialGroupResource#batchRegisterStudents",
            "de.tum.cit.aet.artemis.tutorialgroup.web.TutorialGroupResource#deleteTutorialGroup",
            "de.tum.cit.aet.artemis.tutorialgroup.web.TutorialGroupResource#deregisterStudent",
            "de.tum.cit.aet.artemis.tutorialgroup.web.TutorialGroupResource#getTutorialGroupSchedule",
            "de.tum.cit.aet.artemis.tutorialgroup.web.TutorialGroupResource#updateTutorialGroup",
            "de.tum.cit.aet.artemis.tutorialgroup.web.TutorialGroupSessionResource#activateSession",
            "de.tum.cit.aet.artemis.tutorialgroup.web.TutorialGroupSessionResource#cancelSession",
            "de.tum.cit.aet.artemis.tutorialgroup.web.TutorialGroupSessionResource#createSession",
            "de.tum.cit.aet.artemis.tutorialgroup.web.TutorialGroupSessionResource#deleteSession",
            "de.tum.cit.aet.artemis.tutorialgroup.web.TutorialGroupsConfigurationResource#create");

    @Test
    void everySchemaReferenceOfTheCommittedSpecificationResolves() throws IOException {
        Map<String, Object> specification;
        try (Reader reader = Files.newBufferedReader(SPECIFICATION)) {
            specification = new Yaml().load(reader);
        }
        Map<?, ?> components = (Map<?, ?>) specification.get("components");
        Set<String> declaredSchemas = new TreeSet<>();
        for (Object name : ((Map<?, ?>) components.get("schemas")).keySet()) {
            declaredSchemas.add(String.valueOf(name));
        }

        Set<String> referencedSchemas = new TreeSet<>();
        collectSchemaReferences(specification, referencedSchemas);

        assertThat(declaredSchemas).isNotEmpty();
        assertThat(referencedSchemas).as("schemas that are referenced but not declared in components.schemas").isSubsetOf(declaredSchemas);
    }

    /**
     * A handler whose success codes were changed without regenerating the file leaves the generated client stale. Handlers that share a path and differ in their request parameters
     * are one operation in the file, which lists the codes of all of them.
     */
    @Test
    void everyOperationListsTheDocumentedSuccessCodesOfItsHandlers() {
        Map<String, SortedSet<Integer>> documentedCodes = new TreeMap<>();
        for (SpecifiedEndpoint endpoint : SpecifiedEndpoint.in(productionClasses)) {
            documentedCodes.computeIfAbsent(endpoint.operation(), _ -> new TreeSet<>()).addAll(endpoint.documentedSuccessCodes());
        }

        List<String> differences = new ArrayList<>();
        SpecifiedEndpoint.successCodesByOperation().forEach((operation, specifiedCodes) -> {
            if (OPERATIONS_OF_FILTERS.contains(operation)) {
                return;
            }
            if (!documentedCodes.containsKey(operation)) {
                differences.add("%s: no handler has this HTTP method and path".formatted(operation));
            }
            else if (!specifiedCodes.equals(documentedCodes.get(operation))) {
                differences.add("%s: the file lists %s, the handler documents %s".formatted(operation, specifiedCodes, documentedCodes.get(operation)));
            }
        });
        assertThat(SpecifiedEndpoint.successCodesByOperation()).isNotEmpty();
        assertThat(differences).as("operations of %s that differ from their handler. %s", SPECIFICATION, SpecifiedEndpoint.REGENERATE).isEmpty();
    }

    /**
     * springdoc documents 200 unless the endpoint declares another code. An endpoint that uses 201, 202 or 204 must therefore document it with {@code @ApiResponse} or
     * {@code @ResponseStatus}. A status that is set in a helper method is not found, and a handler that only compares with such a constant is reported.
     */
    @Test
    void endpointsDocumentTheSuccessCodesTheyUse() {
        Map<String, SortedSet<Integer>> undocumentedCodes = new TreeMap<>();
        for (SpecifiedEndpoint endpoint : SpecifiedEndpoint.in(productionClasses)) {
            SortedSet<Integer> codes = usedSuccessCodes(endpoint.handler());
            codes.removeAll(endpoint.documentedSuccessCodes());
            if (!codes.isEmpty()) {
                undocumentedCodes.put(endpoint.name(), codes);
            }
        }

        List<String> problems = new ArrayList<>();
        undocumentedCodes.forEach((endpoint, codes) -> {
            if (!UNDOCUMENTED_SUCCESS_CODES_BASELINE.contains(endpoint)) {
                problems.add("%s uses %s without documenting it. Declare every success code with @ApiResponse(responseCode = \"...\", description = \"...\"). %s"
                        .formatted(endpoint, codes, SpecifiedEndpoint.REGENERATE));
            }
        });
        UNDOCUMENTED_SUCCESS_CODES_BASELINE.stream().filter(endpoint -> !undocumentedCodes.containsKey(endpoint)).sorted()
                .forEach(endpoint -> problems.add("%s no longer violates the rule. Remove it from UNDOCUMENTED_SUCCESS_CODES_BASELINE.".formatted(endpoint)));
        assertThat(problems).as("success codes of the endpoints in the OpenAPI specification").isEmpty();
    }

    private static SortedSet<Integer> usedSuccessCodes(Method handler) {
        return productionClasses.get(handler.getDeclaringClass()).getMethod(handler.getName(), handler.getParameterTypes()).getAccessesFromSelf().stream()
                .filter(access -> access.getTargetOwner().isEquivalentTo(ResponseEntity.class) || access.getTargetOwner().isEquivalentTo(HttpStatus.class))
                .map(access -> SUCCESS_CODES.get(access.getName())).filter(Objects::nonNull).collect(Collectors.toCollection(TreeSet::new));
    }

    private static void collectSchemaReferences(Object node, Set<String> referencedSchemas) {
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if ("$ref".equals(entry.getKey()) && entry.getValue() instanceof String reference && reference.startsWith(OpenApiSchemaReferences.SCHEMA_REFERENCE_PREFIX)) {
                    referencedSchemas.add(reference.substring(OpenApiSchemaReferences.SCHEMA_REFERENCE_PREFIX.length()));
                }
                else {
                    collectSchemaReferences(entry.getValue(), referencedSchemas);
                }
            }
        }
        else if (node instanceof Iterable<?> items) {
            for (Object item : items) {
                collectSchemaReferences(item, referencedSchemas);
            }
        }
    }
}
