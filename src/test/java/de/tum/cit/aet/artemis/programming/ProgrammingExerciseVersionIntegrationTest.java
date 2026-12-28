package de.tum.cit.aet.artemis.programming;

import static de.tum.cit.aet.artemis.exercise.util.ExerciseVersionUtilService.zonedDateTimeBiPredicate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.node.ObjectNode;

import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseVersion;
import de.tum.cit.aet.artemis.exercise.dto.versioning.ExerciseSnapshotDTO;
import de.tum.cit.aet.artemis.exercise.dto.versioning.ExerciseVersionMetadataDTO;
import de.tum.cit.aet.artemis.exercise.dto.versioning.ProgrammingExerciseSnapshotDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseVersionTestRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseVersionService;
import de.tum.cit.aet.artemis.exercise.util.ExerciseFactory;
import de.tum.cit.aet.artemis.exercise.util.ExerciseVersionUtilService;
import de.tum.cit.aet.artemis.programming.domain.AuxiliaryRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.domain.build.BuildPhaseCondition;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.LockRepositoryPolicy;
import de.tum.cit.aet.artemis.programming.dto.BuildPhaseDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildPlanPhasesDTO;
import de.tum.cit.aet.artemis.programming.dto.CreateProgrammingExerciseDTO;
import de.tum.cit.aet.artemis.programming.dto.ImportProgrammingExerciseRequestDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseResetOptionsDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseTestCaseDTO;
import de.tum.cit.aet.artemis.programming.dto.SubmissionPolicyDTO;
import de.tum.cit.aet.artemis.programming.dto.UpdateProgrammingExerciseDTO;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestCaseTestRepository;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseImportTestService;
import de.tum.cit.aet.artemis.programming.util.ProgrammingRequests;

/**
 * Integration tests for exercise versioning on ProgrammingExercise operations.
 */
class ProgrammingExerciseVersionIntegrationTest extends AbstractProgrammingIntegrationLocalCILocalVCTestBase {

    private static final String TEST_PREFIX = "progexversion";

    @Autowired
    private ExerciseVersionUtilService exerciseVersionUtilService;

    @Autowired
    private ProgrammingExerciseImportTestService programmingExerciseImportTestService;

    @Autowired
    private ExerciseVersionService exerciseVersionService;

    @Autowired
    private ProgrammingExerciseTestCaseTestRepository programmingExerciseTestCaseRepository;

    @Autowired
    private ExerciseVersionTestRepository exerciseVersionRepository;

    @Autowired
    private GradingCriterionRepository gradingCriterionRepository;

    private Course course;

    private ProgrammingExercise programmingExercise;

    @Override
    protected String getTestPrefix() {
        return TEST_PREFIX;
    }

    @BeforeEach
    void initTestCase() throws Exception {
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 1, 1);
        course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        // Arrange: Create a new programming exercise
        ProgrammingExercise newExercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(7), course);

        AuxiliaryRepository auxiliaryRepository = new AuxiliaryRepository();
        auxiliaryRepository.setName("extra");
        auxiliaryRepository.setCheckoutDirectory("extra");
        newExercise.setAuxiliaryRepositories(new LinkedHashSet<>(List.of(auxiliaryRepository)));
        // Set valid build plan phases so that subsequent update requests pass the noBuildPhases validation
        var validPhases = new BuildPlanPhasesDTO(List.of(new BuildPhaseDTO("Compile", "./gradlew testClasses", BuildPhaseCondition.ALWAYS, false, List.of()),
                new BuildPhaseDTO("Test", "./gradlew test", BuildPhaseCondition.ALWAYS, false, List.of("build/test-results/test/*.xml"))), "ubuntu:latest");
        var newBuildConfig = ProgrammingExerciseFactory.generateGradleBuildConfig();
        newBuildConfig.setBuildPlanConfiguration(validPhases.toBuildPlanConfiguration());
        // Act: Create the exercise via setup endpoint
        this.programmingExercise = request.postWithResponseBody("/api/programming/programming-exercises/setup", CreateProgrammingExerciseDTO.of(newExercise, newBuildConfig),
                ProgrammingExercise.class, HttpStatus.CREATED);

        // Assert: Verify operation succeeded
        assertThat(programmingExercise).isNotNull();
        assertThat(programmingExercise.getId()).isNotNull();
        // wait for solution/template/test to build and generate git commits
        await().untilAsserted(() -> {
            ExerciseVersion exerciseVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                    ExerciseType.PROGRAMMING);
            assertThat(exerciseVersion.getExerciseSnapshot().programmingData().solutionParticipation().commitId()).isNotNull();
            assertThat(exerciseVersion.getExerciseSnapshot().programmingData().templateParticipation().commitId()).isNotNull();
            assertThat(exerciseVersion.getExerciseSnapshot().programmingData().testsCommitId()).isNotNull();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateProgrammingExercise_createsExerciseVersion() {
        // Assert: Verify exercise version was created
        exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGenerateTests_createsExerciseVersion() throws Exception {

        ExerciseVersion originalVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                ExerciseType.PROGRAMMING);
        ProgrammingExerciseSnapshotDTO originalSnapshot = originalVersion.getExerciseSnapshot().programmingData();
        final var path = "/api/programming/programming-exercises/" + programmingExercise.getId() + "/generate-tests";
        request.putWithResponseBody(path, null, String.class, HttpStatus.OK);

        await().untilAsserted(() -> {
            ExerciseVersion newExerciseVerion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                    ExerciseType.PROGRAMMING);
            assertThat(newExerciseVerion.getId()).isNotEqualTo(originalVersion.getId());
        });

        ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
        ProgrammingExerciseSnapshotDTO newSnapshot = newVersion.getExerciseSnapshot().programmingData();
        assertThat(newSnapshot).usingRecursiveComparison().withEqualsForType(zonedDateTimeBiPredicate, ZonedDateTime.class).isNotEqualTo(originalSnapshot);

    }

    @ParameterizedTest
    @CsvSource({ "true,false", "false,true", "true,true", "false,false" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReset_createsExerciseVersion(boolean deleteParticipationsSubmissionsAndResults, boolean recreateBuildPlans) throws Exception {

        ExerciseVersion originalVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                ExerciseType.PROGRAMMING);
        ProgrammingExerciseSnapshotDTO originalSnapshot = originalVersion.getExerciseSnapshot().programmingData();
        final var path = "/api/programming/programming-exercises/" + programmingExercise.getId() + (deleteParticipationsSubmissionsAndResults ? "/reset-participations" : "/reset");
        ProgrammingExerciseResetOptionsDTO resetOptions = new ProgrammingExerciseResetOptionsDTO(deleteParticipationsSubmissionsAndResults, recreateBuildPlans);
        request.putWithResponseBody(path, resetOptions, String.class, HttpStatus.OK);

        await().untilAsserted(() -> {
            ExerciseVersion newExerciseVerion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                    ExerciseType.PROGRAMMING);
            if (recreateBuildPlans) {
                assertThat(newExerciseVerion.getId()).isNotEqualTo(originalVersion.getId());
            }
            else {
                assertThat(newExerciseVerion.getId()).isEqualTo(originalVersion.getId());
            }
        });

        if (recreateBuildPlans) {

            ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                    ExerciseType.PROGRAMMING);
            ProgrammingExerciseSnapshotDTO newSnapshot = newVersion.getExerciseSnapshot().programmingData();
            assertThat(newSnapshot).usingRecursiveComparison().withEqualsForType(zonedDateTimeBiPredicate, ZonedDateTime.class).isNotEqualTo(originalSnapshot);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportExercise_createsExerciseVersion() throws Exception {

        ProgrammingExercise exerciseToBeImported = ProgrammingExerciseFactory.generateToBeImportedProgrammingExercise("ImportTitle", "imported", programmingExercise,
                courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX));

        // Create request parameters
        var params = new LinkedMultiValueMap<String, String>();
        params.add("recreateBuildPlans", String.valueOf(true));

        // Import the exercise and load all referenced entities
        var importedExercise = request.postWithResponseBody("/api/programming/programming-exercises/import?sourceExerciseId=" + programmingExercise.getId(),
                ImportProgrammingExerciseRequestDTO.of(exerciseToBeImported, null), ProgrammingExercise.class, params, HttpStatus.OK);

        exerciseVersionUtilService.verifyExerciseVersionCreated(importedExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportExerciseFromFile_createsExerciseVersion() throws Exception {

        String uniqueSuffix = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(Locale.ROOT);
        String newTitle = "TITLE" + uniqueSuffix;
        String newShortName = "SHORT" + uniqueSuffix;

        ProgrammingExerciseImportTestService.ImportFileResult importResult = programmingExerciseImportTestService
                .prepareExerciseImport("test-data/import-from-file/valid-import.zip", exercise -> {
                    String oldTitle = exercise.getTitle();
                    exercise.setTitle(newTitle);
                    exercise.setShortName(newShortName);
                    return oldTitle;
                }, course);

        var importedExercise = importResult.importedExercise();
        exerciseVersionUtilService.verifyExerciseVersionCreated(importedExercise.id(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateProgrammingExerciseTimeline_createsExerciseVersion() throws Exception {

        ExerciseVersion originalVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                ExerciseType.PROGRAMMING);

        ExerciseVersionUtilService.updateExercise(programmingExercise);
        final var endpoint = "/api/programming/programming-exercises/timeline";
        MultiValueMap<String, String> params = new org.springframework.util.LinkedMultiValueMap<>();
        params.add("notificationText", "The notification text");
        request.putWithResponseBodyAndParams(endpoint, ProgrammingRequests.timeline(programmingExercise), ProgrammingExercise.class, HttpStatus.OK, params);

        await().untilAsserted(() -> {
            ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                    ExerciseType.PROGRAMMING);
            assertThat(newVersion.getId()).isNotEqualTo(originalVersion.getId());
            assertThat(newVersion.getExerciseSnapshot()).usingRecursiveComparison().withEqualsForType(zonedDateTimeBiPredicate, ZonedDateTime.class)
                    .isNotEqualTo(originalVersion.getExerciseSnapshot());
        });

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateProgrammingExerciseProblemStatement_createsExerciseVersion() throws Exception {

        ExerciseVersion originalVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                ExerciseType.PROGRAMMING);

        final String newStatement = "This is a new problem statement";

        final var endpoint = "/api/programming/programming-exercises/" + programmingExercise.getId() + "/problem-statement";
        request.patchWithResponseBody(endpoint, newStatement, ProgrammingExercise.class, HttpStatus.OK, MediaType.TEXT_PLAIN);

        ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
        assertThat(newVersion.getId()).isNotEqualTo(originalVersion.getId());
        assertThat(newVersion.getExerciseSnapshot()).usingRecursiveComparison().withEqualsForType(zonedDateTimeBiPredicate, ZonedDateTime.class)
                .isNotEqualTo(originalVersion.getExerciseSnapshot());
        assertThat(newVersion.getExerciseSnapshot().problemStatement()).isNotEqualTo(originalVersion.getExerciseSnapshot().problemStatement());
        assertThat(newVersion.getExerciseSnapshot().problemStatement()).isEqualTo(newStatement);

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createUsesCoursePointPrecision() throws Exception {
        course.setAccuracyOfScores(5);
        courseRepository.saveAndFlush(course);
        var exercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(7), course);
        exercise.setShortName("precision");
        exercise.setTitle("Precision");
        var buildConfig = ProgrammingExerciseFactory.generateGradleBuildConfig();
        var endpoint = "/api/programming/programming-exercises/setup";

        exercise.setMaxPoints(1.123456);
        request.post(endpoint, CreateProgrammingExerciseDTO.of(exercise, buildConfig), HttpStatus.BAD_REQUEST);
        exercise.setMaxPoints(1.12345);
        var created = request.postWithResponseBody(endpoint, CreateProgrammingExerciseDTO.of(exercise, buildConfig), ProgrammingExercise.class, HttpStatus.CREATED);
        assertThat(created.getMaxPoints()).isEqualTo(1.12345);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatesAllowUnchangedLegacyPointsAndValidateEachChangedValue(boolean reEvaluate) throws Exception {
        var updateEndpoint = "/api/programming/programming-exercises";
        var buildConfig = programmingExerciseUtilService.buildConfigOf(programmingExercise);
        course.setAccuracyOfScores(2);
        courseRepository.saveAndFlush(course);
        programmingExercise.setMaxPoints(10.25);
        programmingExercise.setBonusPoints(0.25);
        request.put(updateEndpoint, UpdateProgrammingExerciseDTO.of(programmingExercise, buildConfig), HttpStatus.OK);

        course.setAccuracyOfScores(0);
        courseRepository.saveAndFlush(course);
        var endpoint = updateEndpoint + (reEvaluate ? "/" + programmingExercise.getId() + "/re-evaluate?deleteFeedback=false" : "");

        programmingExercise.setTitle("Retains legacy precision");
        request.put(endpoint, UpdateProgrammingExerciseDTO.of(programmingExercise, buildConfig), HttpStatus.OK);
        var stored = programmingExerciseRepository.findByIdElseThrow(programmingExercise.getId());
        assertThat(stored.getTitle()).isEqualTo("Retains legacy precision");
        assertThat(stored.getMaxPoints()).isEqualTo(10.25);
        assertThat(stored.getBonusPoints()).isEqualTo(0.25);

        programmingExercise.setBonusPoints(0.5);
        request.put(endpoint, UpdateProgrammingExerciseDTO.of(programmingExercise, buildConfig), HttpStatus.BAD_REQUEST);
        programmingExercise.setBonusPoints(0.0);
        programmingExercise.setMaxPoints(11.5);
        request.put(endpoint, UpdateProgrammingExerciseDTO.of(programmingExercise, buildConfig), HttpStatus.BAD_REQUEST);
        programmingExercise.setMaxPoints(11.0);
        request.put(endpoint, UpdateProgrammingExerciseDTO.of(programmingExercise, buildConfig), HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateProgrammingExercise_createsExerciseVersion() throws Exception {

        ExerciseVersion originalVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                ExerciseType.PROGRAMMING);

        ExerciseVersionUtilService.updateExercise(programmingExercise);

        request.putWithResponseBody("/api/programming/programming-exercises",
                de.tum.cit.aet.artemis.programming.dto.UpdateProgrammingExerciseDTO.of(programmingExercise, programmingExerciseUtilService.buildConfigOf(programmingExercise)),
                ProgrammingExercise.class, HttpStatus.OK);

        ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
        assertThat(newVersion.getId()).isNotEqualTo(originalVersion.getId());
        assertThat(newVersion.getExerciseSnapshot()).usingRecursiveComparison().withEqualsForType(zonedDateTimeBiPredicate, ZonedDateTime.class)
                .isNotEqualTo(originalVersion.getExerciseSnapshot());
    }

    /**
     * Regression test for issue #13046: a metadata-only update (e.g. editing just the categories) must never delete the problem statement. The problem statement is owned by the
     * collaborative (Yjs) editor and its dedicated PATCH endpoint, so a blank or absent value in the metadata update reflects an editor whose initial sync has not finished yet and
     * must be treated as "unchanged" rather than wiping the persisted statement. During the race the client sends the field present-but-empty ("problemStatement": ""); the cases
     * below therefore cover the empty string (the real payload), a whitespace-only value, and a completely absent attribute.
     *
     * @param problemStatementValue the value sent for {@code problemStatement} in the request body, or {@code null} to omit the attribute entirely
     */
    @ParameterizedTest(name = "problemStatement=[{0}]")
    @CsvSource(value = { "''", "'   '", "MISSING" }, nullValues = "MISSING")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateProgrammingExercise_blankOrMissingProblemStatement_keepsExistingProblemStatement(String problemStatementValue) throws Exception {
        // Arrange: persist a known, non-empty problem statement via the dedicated endpoint, as the collaborative editor would.
        final String existingStatement = "This problem statement must survive a metadata-only update";
        final var problemStatementEndpoint = "/api/programming/programming-exercises/" + programmingExercise.getId() + "/problem-statement";
        request.patchWithResponseBody(problemStatementEndpoint, existingStatement, ProgrammingExercise.class, HttpStatus.OK, MediaType.TEXT_PLAIN);

        // Act: perform a metadata update (title, points, ...) whose problem statement arrives blank or absent because the editor has not populated it yet (the #13046 race).
        // The body is built as a JSON tree so the problem statement can be sent exactly as the client sends it: present-but-empty (""), whitespace-only, or a missing attribute.
        // Serializing the DTO directly could not express the empty string because @JsonInclude(NON_EMPTY) would drop it.
        ExerciseVersionUtilService.updateExercise(programmingExercise);
        ObjectNode body = (ObjectNode) request.getObjectMapper().valueToTree(
                de.tum.cit.aet.artemis.programming.dto.UpdateProgrammingExerciseDTO.of(programmingExercise, programmingExerciseUtilService.buildConfigOf(programmingExercise)));
        if (problemStatementValue == null) {
            body.remove("problemStatement");
        }
        else {
            body.put("problemStatement", problemStatementValue);
        }
        request.put("/api/programming/programming-exercises", body, HttpStatus.OK);

        // Assert: the metadata update must not have wiped the persisted problem statement.
        ProgrammingExercise reloaded = programmingExerciseRepository.findByIdElseThrow(programmingExercise.getId());
        assertThat(reloaded.getProblemStatement()).as("a metadata-only update must not delete the problem statement (#13046)").isEqualTo(existingStatement);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateAndUpdateProgrammingExercise_createsExerciseVersion() throws Exception {

        ExerciseVersion originalVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                ExerciseType.PROGRAMMING);

        ExerciseVersionUtilService.updateExercise(programmingExercise);
        final var endpoint = "/api/programming/programming-exercises/" + programmingExercise.getId() + "/re-evaluate?deleteFeedback=false";
        request.putWithResponseBody(endpoint,
                de.tum.cit.aet.artemis.programming.dto.UpdateProgrammingExerciseDTO.of(programmingExercise, programmingExerciseUtilService.buildConfigOf(programmingExercise)),
                ProgrammingExercise.class, HttpStatus.OK);

        ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
        assertThat(newVersion.getId()).isNotEqualTo(originalVersion.getId());
        assertThat(newVersion.getExerciseSnapshot()).usingRecursiveComparison().withEqualsForType(zonedDateTimeBiPredicate, ZonedDateTime.class)
                .isNotEqualTo(originalVersion.getExerciseSnapshot());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateAndUpdateProgrammingExercise_removeInstructionOfKeptCriterion() throws Exception {
        GradingCriterion criterion = ExerciseFactory.generateGradingCriterion("criterion");
        criterion.setStructuredGradingInstructions(ExerciseFactory.generateGradingInstructions(criterion, 2, 0));
        criterion.setExercise(programmingExercise);
        gradingCriterionRepository.save(criterion);
        Set<GradingCriterion> storedCriteria = gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(programmingExercise.getId());
        programmingExercise.setGradingCriteria(storedCriteria);
        Set<GradingInstruction> instructions = storedCriteria.iterator().next().getStructuredGradingInstructions();
        instructions.remove(instructions.iterator().next());

        request.putWithResponseBody("/api/programming/programming-exercises/" + programmingExercise.getId() + "/re-evaluate?deleteFeedback=true",
                UpdateProgrammingExerciseDTO.of(programmingExercise, programmingExerciseUtilService.buildConfigOf(programmingExercise)), ProgrammingExercise.class, HttpStatus.OK);

        assertThat(gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(programmingExercise.getId()).iterator().next().getStructuredGradingInstructions())
                .extracting(GradingInstruction::getId).containsExactlyElementsOf(instructions.stream().map(GradingInstruction::getId).toList());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAddSubmissionPolicyProgrammingExercise_createsExerciseVersion() throws Exception {

        ExerciseVersion originalVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                ExerciseType.PROGRAMMING);

        final var endpoint = "/api/programming/programming-exercises/" + programmingExercise.getId() + "/submission-policy";

        var policy = new LockRepositoryPolicy();
        policy.setActive(true);
        policy.setSubmissionLimit(5);

        request.post(endpoint, SubmissionPolicyDTO.of(policy), HttpStatus.CREATED);

        ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
        assertThat(newVersion.getId()).isNotEqualTo(originalVersion.getId());
        assertThat(newVersion.getExerciseSnapshot()).usingRecursiveComparison().withEqualsForType(zonedDateTimeBiPredicate, ZonedDateTime.class)
                .isNotEqualTo(originalVersion.getExerciseSnapshot());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testResetTestCases_createsExerciseVersion() throws Exception {

        ExerciseVersion originalVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                ExerciseType.PROGRAMMING);
        // set up test cases; the helper saves them itself, and this exercise came back from the creation response, so
        // saving it here would merge a graph whose auxiliary repositories no longer name the exercise they belong to
        programmingExerciseUtilService.addTestCasesToProgrammingExercise(programmingExercise);
        exerciseVersionService.createExerciseVersion(programmingExercise);

        final var endpoint = "/api/programming/programming-exercises/" + programmingExercise.getId() + "/test-cases/reset";
        request.patchWithResponseBody(endpoint, "{}", new TypeReference<List<ProgrammingExerciseTestCase>>() {
        }, HttpStatus.OK);

        ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
        assertThat(newVersion.getId()).isNotEqualTo(originalVersion.getId());
        assertThat(newVersion.getExerciseSnapshot()).usingRecursiveComparison().withEqualsForType(zonedDateTimeBiPredicate, ZonedDateTime.class)
                .isNotEqualTo(originalVersion.getExerciseSnapshot());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateTestCases_createsExerciseVersion() throws Exception {

        ExerciseVersion originalVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                ExerciseType.PROGRAMMING);
        // set up test cases; the helper saves them itself, and this exercise came back from the creation response, so
        // saving it here would merge a graph whose auxiliary repositories no longer name the exercise they belong to
        programmingExerciseUtilService.addTestCasesToProgrammingExercise(programmingExercise);
        exerciseVersionService.createExerciseVersion(programmingExercise);

        final var testCases = programmingExerciseTestCaseRepository.findByExerciseId(programmingExercise.getId());
        final var updates = testCases.stream().map(testCase -> new ProgrammingExerciseTestCaseDTO(testCase.getId(), testCase.getId() + 42.0, testCase.getId() + 1.0,
                testCase.getId() + 2.0, Visibility.AFTER_DUE_DATE)).toList();
        final var endpoint = "/programming/programming-exercises/" + programmingExercise.getId() + "/update-test-cases";
        request.patchWithResponseBody("/api" + endpoint, updates, new TypeReference<List<ProgrammingExerciseTestCase>>() {
        }, HttpStatus.OK);

        ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
        assertThat(newVersion.getId()).isNotEqualTo(originalVersion.getId());
        assertThat(newVersion.getExerciseSnapshot()).usingRecursiveComparison().withEqualsForType(zonedDateTimeBiPredicate, ZonedDateTime.class)
                .isNotEqualTo(originalVersion.getExerciseSnapshot());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testVersionCreationOnProcessNewPush_templateRepository() throws Exception {

        ExerciseVersion originalVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                ExerciseType.PROGRAMMING);

        Long templateParticipationId = programmingExercise.getTemplateParticipation().getId();

        request.postWithoutLocation("/api/programming/participations/" + templateParticipationId + "/repository/file?file=Template.java", null, HttpStatus.OK, null);
        request.postWithoutLocation("/api/programming/participations/" + templateParticipationId + "/repository/commit", null, HttpStatus.OK, null);

        await().untilAsserted(() -> {
            ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                    ExerciseType.PROGRAMMING);
            assertThat(originalVersion.getId()).isNotEqualTo(newVersion.getId());
            assertThat(newVersion.getExerciseSnapshot()).isNotNull();
            assertThat(newVersion.getExerciseSnapshot().programmingData()).isNotNull();
            assertThat(originalVersion.getExerciseSnapshot().programmingData().templateParticipation()).usingRecursiveComparison()
                    .isNotEqualTo(newVersion.getExerciseSnapshot().programmingData().templateParticipation());
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testVersionCreationOnProcessNewPush_solutionRepository() throws Exception {

        ExerciseVersion originalVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                ExerciseType.PROGRAMMING);

        Long solutionParticipationId = programmingExercise.getSolutionParticipation().getId();

        request.postWithoutLocation("/api/programming/participations/" + solutionParticipationId + "/repository/file?file=Template.java", null, HttpStatus.OK, null);
        request.postWithoutLocation("/api/programming/participations/" + solutionParticipationId + "/repository/commit", null, HttpStatus.OK, null);

        await().untilAsserted(() -> {
            ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                    ExerciseType.PROGRAMMING);
            assertThat(originalVersion.getId()).isNotEqualTo(newVersion.getId());
            assertThat(newVersion.getExerciseSnapshot()).isNotNull();
            assertThat(newVersion.getExerciseSnapshot().programmingData()).isNotNull();
            assertThat(originalVersion.getExerciseSnapshot().programmingData().solutionParticipation()).usingRecursiveComparison()
                    .isNotEqualTo(newVersion.getExerciseSnapshot().programmingData().solutionParticipation());
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testVersionCreationOnProcessNewPush_auxiliaryRepository() throws Exception {

        ExerciseVersion originalVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                ExerciseType.PROGRAMMING);

        Collection<AuxiliaryRepository> auxiliaryRepositories = programmingExercise.getAuxiliaryRepositories();
        assertThat(auxiliaryRepositories).isNotEmpty();
        Long auxiliaryRepositoryId = auxiliaryRepositories.iterator().next().getId();
        assertThat(auxiliaryRepositoryId).isNotNull();

        request.postWithoutLocation("/api/programming/auxiliary-repositories/" + auxiliaryRepositoryId + "/file?file=Template.java", null, HttpStatus.OK, null);
        request.postWithoutLocation("/api/programming/auxiliary-repositories/" + auxiliaryRepositoryId + "/commit", null, HttpStatus.OK, null);

        await().untilAsserted(() -> {
            ExerciseVersion newVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1",
                    ExerciseType.PROGRAMMING);
            assertThat(originalVersion.getId()).isNotEqualTo(newVersion.getId());
            assertThat(newVersion.getExerciseSnapshot()).isNotNull();
            assertThat(newVersion.getExerciseSnapshot().programmingData()).isNotNull();
            assertThat(originalVersion.getExerciseSnapshot().programmingData().auxiliaryRepositories()).usingRecursiveComparison()
                    .isNotEqualTo(newVersion.getExerciseSnapshot().programmingData().auxiliaryRepositories());
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExerciseVersions_returnsPagedVersionsWithUserInfo() throws Exception {
        ExerciseVersion version1 = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);

        ExerciseVersionUtilService.updateExercise(programmingExercise);
        request.putWithResponseBody("/api/programming/programming-exercises",
                de.tum.cit.aet.artemis.programming.dto.UpdateProgrammingExerciseDTO.of(programmingExercise, programmingExerciseUtilService.buildConfigOf(programmingExercise)),
                ProgrammingExercise.class, HttpStatus.OK);

        ExerciseVersion version2 = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
        assertThat(version2.getId()).isNotEqualTo(version1.getId());

        List<ExerciseVersionMetadataDTO> response = request.get("/api/exercise/exercises/" + programmingExercise.getId() + "/versions?page=0&size=10", HttpStatus.OK,
                new TypeReference<>() {
                });

        assertThat(response).isNotNull();
        assertThat(response).hasSize(2);

        ExerciseVersionMetadataDTO firstVersion = response.get(0);
        ExerciseVersionMetadataDTO secondVersion = response.get(1);

        assertThat(firstVersion.id()).isEqualTo(version2.getId());
        assertThat(secondVersion.id()).isEqualTo(version1.getId());

        assertThat(firstVersion.author()).isNotNull();
        assertThat(firstVersion.author().getLogin()).isEqualTo(TEST_PREFIX + "instructor1");
        assertThat(firstVersion.createdDate()).isNotNull();

        assertThat(secondVersion.author()).isNotNull();
        assertThat(secondVersion.author().getLogin()).isEqualTo(TEST_PREFIX + "instructor1");
        assertThat(secondVersion.createdDate()).isNotNull();

        assertThat(firstVersion.createdDate()).isAfter(secondVersion.createdDate());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExerciseVersions_forbidden_forStudent() throws Exception {
        // `beforeEach` requires instructor access to run
        // Switch to student user and attempt to get snapshot
        userUtilService.changeUser(TEST_PREFIX + "student1");
        request.get("/api/exercise/exercises/" + programmingExercise.getId() + "/versions?page=0&size=10", HttpStatus.FORBIDDEN, ArrayList.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExerciseVersions_forbidden_forInstructorNotInExercise() throws Exception {
        // `beforeEach` requires instructor access to run;
        // Switch to instructor user and attempt to get snapshot
        userUtilService.addInstructor(TEST_PREFIX + "bad_instructor");
        userUtilService.changeUser(TEST_PREFIX + "bad_instructor");
        request.get("/api/exercise/exercises/" + programmingExercise.getId() + "/versions?page=0&size=10", HttpStatus.FORBIDDEN, ArrayList.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExerciseVersions_includesPaginationHeaders() throws Exception {
        ExerciseVersionUtilService.updateExercise(programmingExercise);
        request.putWithResponseBody("/api/programming/programming-exercises",
                de.tum.cit.aet.artemis.programming.dto.UpdateProgrammingExerciseDTO.of(programmingExercise, programmingExerciseUtilService.buildConfigOf(programmingExercise)),
                ProgrammingExercise.class, HttpStatus.OK);
        exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);

        MvcResult mvcResult = request
                .performMvcRequest(MockMvcRequestBuilders.get("/api/exercise/exercises/" + programmingExercise.getId() + "/versions").param("page", "0").param("size", "1"))
                .andExpect(status().isOk()).andReturn();

        var response = mvcResult.getResponse();
        assertThat(response.getHeader("X-Total-Count")).isNotBlank();
        assertThat(response.getHeader(HttpHeaders.LINK)).isNotBlank();

        List<ExerciseVersionMetadataDTO> versions = request.getObjectMapper().readValue(response.getContentAsString(),
                request.getObjectMapper().getTypeFactory().constructCollectionType(List.class, ExerciseVersionMetadataDTO.class));
        assertThat(versions).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExerciseVersions_returnsEmptyPageWhenNoVersions() throws Exception {
        var versionsToDelete = exerciseVersionRepository.findAllByExerciseId(programmingExercise.getId());
        exerciseVersionRepository.deleteAll(versionsToDelete);
        assertThat(exerciseVersionRepository.findAllByExerciseId(programmingExercise.getId())).isEmpty();

        MvcResult mvcResult = request
                .performMvcRequest(MockMvcRequestBuilders.get("/api/exercise/exercises/" + programmingExercise.getId() + "/versions").param("page", "0").param("size", "5"))
                .andExpect(status().isOk()).andReturn();

        var response = mvcResult.getResponse();
        assertThat(response.getHeader("X-Total-Count")).isEqualTo("0");
        assertThat(response.getHeader(HttpHeaders.LINK)).isNotNull();

        List<ExerciseVersionMetadataDTO> versions = request.getObjectMapper().readValue(response.getContentAsString(),
                request.getObjectMapper().getTypeFactory().constructCollectionType(List.class, ExerciseVersionMetadataDTO.class));
        assertThat(versions).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExerciseVersions_forbiddenForUnknownExercise() throws Exception {
        long unknownExerciseId = programmingExercise.getId() + 9999;
        request.get("/api/exercise/exercises/" + unknownExerciseId + "/versions?page=0&size=1", HttpStatus.FORBIDDEN, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExerciseSnapshot_returnsCompleteSnapshotData() throws Exception {
        ExerciseVersion version = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
        ExerciseSnapshotDTO snapshot = request.get("/api/exercise/exercises/" + programmingExercise.getId() + "/versions/" + version.getId(), HttpStatus.OK,
                ExerciseSnapshotDTO.class);

        assertThat(snapshot).isNotNull();
        assertThat(snapshot).usingRecursiveComparison().withEqualsForType(zonedDateTimeBiPredicate, ZonedDateTime.class).isEqualTo(version.getExerciseSnapshot());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExerciseSnapshot_forbidden_forStudent() throws Exception {
        // `beforeEach` requires instructor access to run
        ExerciseVersion version = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
        Long versionId = version.getId();

        // Switch to student user and attempt to get snapshot
        userUtilService.changeUser(TEST_PREFIX + "student1");
        request.get("/api/exercise/exercises/" + programmingExercise.getId() + "/versions/" + versionId, HttpStatus.FORBIDDEN, ExerciseSnapshotDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExerciseSnapshot_forbidden_instructorNotInExercise() throws Exception {
        // `beforeEach` requires instructor access to run
        ExerciseVersion version = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
        Long versionId = version.getId();

        // Switch to instructor user and attempt to get snapshot
        userUtilService.addInstructor(TEST_PREFIX + "bad_instructor");
        userUtilService.changeUser(TEST_PREFIX + "bad_instructor");
        request.get("/api/exercise/exercises/" + programmingExercise.getId() + "/versions/" + versionId, HttpStatus.FORBIDDEN, ExerciseSnapshotDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExerciseSnapshot_forbidden_forTutorWithoutCourseAccess() throws Exception {
        ExerciseVersion version = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
        Long versionId = version.getId();

        userUtilService.changeUser(TEST_PREFIX + "tutor1");
        ExerciseSnapshotDTO tutorSnapshot = request.get("/api/exercise/exercises/" + programmingExercise.getId() + "/versions/" + versionId, HttpStatus.OK,
                ExerciseSnapshotDTO.class);
        assertThat(tutorSnapshot).isNotNull();

        userUtilService.addTeachingAssistant(TEST_PREFIX + "external_tutor");
        userUtilService.changeUser(TEST_PREFIX + "external_tutor");
        request.get("/api/exercise/exercises/" + programmingExercise.getId() + "/versions/" + versionId, HttpStatus.FORBIDDEN, ExerciseSnapshotDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExerciseSnapshot_notFoundForUnknownVersion() throws Exception {
        ExerciseVersion version = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
        long unknownVersionId = version.getId() + 9999;

        request.get("/api/exercise/exercises/" + programmingExercise.getId() + "/versions/" + unknownVersionId, HttpStatus.NOT_FOUND, ExerciseSnapshotDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetExerciseSnapshot_badRequest_wrongExerciseId() throws Exception {
        // `beforeEach` requires instructor access to run
        ExerciseVersion version = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
        Long versionId = version.getId();

        ProgrammingExercise newExercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(7), course);
        newExercise = request.postWithResponseBody("/api/programming/programming-exercises/setup",
                CreateProgrammingExerciseDTO.of(newExercise, ProgrammingExerciseFactory.generateGradleBuildConfig()), ProgrammingExercise.class, HttpStatus.CREATED);

        // attempt to get snapshot with wrong exercise id
        request.get("/api/exercise/exercises/" + newExercise.getId() + "/versions/" + versionId, HttpStatus.BAD_REQUEST, ExerciseSnapshotDTO.class);
    }

    @Autowired
    private de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTaskTestRepository programmingExerciseTaskRepository;

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletingTasksRemovesOnlyExerciseTasksAndRecordsVersion() throws Exception {
        var task = new de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTask();
        task.setTaskName("Task to remove");
        task.setExercise(programmingExercise);
        var testCases = programmingExerciseUtilService.addTestCasesToProgrammingExercise(programmingExercise);
        task.setTestCases(new java.util.HashSet<>(List.of(testCases.getFirst())));
        task = programmingExerciseTaskRepository.saveAndFlush(task);
        Long taskId = task.getId();
        exerciseVersionService.createExerciseVersionSynchronously(programmingExercise, userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"));
        var originalVersion = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
        request.delete("/api/programming/programming-exercises/" + programmingExercise.getId() + "/tasks", HttpStatus.NO_CONTENT);
        assertThat(programmingExerciseTaskRepository.existsById(taskId)).isFalse();
        assertThat(programmingExerciseTestCaseRepository.existsById(testCases.getFirst().getId())).isTrue();
        assertThat(programmingExerciseRepository.existsById(programmingExercise.getId())).isTrue();
        var version = exerciseVersionUtilService.verifyExerciseVersionCreated(programmingExercise.getId(), TEST_PREFIX + "instructor1", ExerciseType.PROGRAMMING);
        assertThat(version.getId()).isNotEqualTo(originalVersion.getId());
    }

}
