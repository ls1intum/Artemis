package de.tum.cit.aet.artemis.programming;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.ZonedDateTime;
import java.time.chrono.ChronoZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;

import tools.jackson.databind.node.ObjectNode;

import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRepository;
import de.tum.cit.aet.artemis.atlas.test_repository.CompetencyExerciseLinkTestRepository;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseDefaultConfigurationsRepository;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.domain.StaticCodeAnalysisCategory;
import de.tum.cit.aet.artemis.programming.domain.build.BuildPhaseCondition;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.LockRepositoryPolicy;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPenaltyPolicy;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;
import de.tum.cit.aet.artemis.programming.dto.BuildContainerDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildPhaseDTO;
import de.tum.cit.aet.artemis.programming.dto.BuildPlanPhasesDTO;
import de.tum.cit.aet.artemis.programming.dto.ImportProgrammingExerciseRequestDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseCourseDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseExamGroupDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseListItemDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseResponseDTO;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.SubmissionPolicyRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTaskTestRepository;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;

class ProgrammingExerciseServiceIntegrationTest extends AbstractProgrammingIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "progexserviceintegration";

    private static final String BASE_RESOURCE = "/api/programming/programming-exercises";

    private Course additionalEmptyCourse;

    private ProgrammingExercise programmingExercise;

    @Autowired
    private GradingCriterionRepository gradingCriterionRepository;

    @Autowired
    private ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository;

    @Autowired
    private ProgrammingExerciseTaskTestRepository programmingExerciseTaskTestRepository;

    @Autowired
    private ExerciseDefaultConfigurationsRepository exerciseDefaultConfigurationsRepository;

    @Autowired
    private CompetencyRepository competencyRepository;

    @Autowired
    private CompetencyExerciseLinkTestRepository competencyExerciseLinkRepository;

    @Autowired
    private TeamAssignmentConfigRepository teamAssignmentConfigRepository;

    @Autowired
    private PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository;

    @Autowired
    private SubmissionPolicyRepository submissionPolicyRepository;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 0, 1);
        userUtilService.addInstructor(TEST_PREFIX + "other" + "instructor42");
        additionalEmptyCourse = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        var course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndTestCases(TEST_PREFIX);
        programmingExercise = ExerciseUtilService.getFirstExerciseWithType(course, ProgrammingExercise.class);
        // Needed, as we need the test cases for the next steps
        programmingExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(programmingExercise);
        programmingExerciseUtilService.addTasksToProgrammingExercise(programmingExercise);
        programmingExerciseUtilService.addStaticCodeAnalysisCategoriesToProgrammingExercise(programmingExercise);

        // Load again to fetch changes to statement and hints while keeping eager refs
        programmingExercise = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(programmingExercise);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importProgrammingExerciseBasis_baseReferencesGotCloned() {
        // Re-fetch the imported exercise with all references eagerly initialized instead of relying on lazy proxies:
        // the import runs without an open session, so a returned lazy collection could not be read here.
        final var newlyImported = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(importExerciseBase());

        assertThat(newlyImported.getId()).isNotEqualTo(programmingExercise.getId());
        assertThat(newlyImported).isNotSameAs(programmingExercise);
        assertThat(newlyImported.getTemplateParticipation().getId()).isNotEqualTo(programmingExercise.getTemplateParticipation().getId());
        assertThat(newlyImported.getSolutionParticipation().getId()).isNotEqualTo(programmingExercise.getSolutionParticipation().getId());
        assertThat(newlyImported.getProgrammingLanguage()).isEqualTo(programmingExercise.getProgrammingLanguage());
        assertThat(newlyImported.getProjectKey()).isNotEqualTo(programmingExercise.getProjectKey());
        assertThat(newlyImported.getSolutionBuildPlanId()).isNotEqualTo(programmingExercise.getSolutionBuildPlanId());
        assertThat(newlyImported.getTemplateBuildPlanId()).isNotEqualTo(programmingExercise.getTemplateBuildPlanId());
        assertThat(programmingExerciseUtilService.buildConfigOf(newlyImported).hasSequentialTestRuns())
                .isEqualTo(programmingExerciseUtilService.buildConfigOf(programmingExercise).hasSequentialTestRuns());
        assertThat(newlyImported.isAllowOnlineEditor()).isEqualTo(programmingExercise.isAllowOnlineEditor());
        // Student-facing data is not copied, so these collections are empty on the imported exercise.
        assertThat(newlyImported.getTutorParticipations()).isEmpty();
        assertThat(newlyImported.getExampleParticipations()).isEmpty();
        assertThat(newlyImported.getStudentParticipations()).isEmpty();
        final var newTestCaseIDs = newlyImported.getTestCases().stream().map(ProgrammingExerciseTestCase::getId).collect(Collectors.toSet());
        assertThat(newlyImported.getTestCases()).hasSameSizeAs(programmingExercise.getTestCases());
        assertThat(programmingExercise.getTestCases()).noneMatch(testCase -> newTestCaseIDs.contains(testCase.getId()));
        assertThat(programmingExercise.getTestCases()).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id", "exercise", "tasks")
                .containsExactlyInAnyOrderElementsOf(newlyImported.getTestCases());
        final var newStaticCodeAnalysisCategoriesIDs = newlyImported.getStaticCodeAnalysisCategories().stream().map(StaticCodeAnalysisCategory::getId).collect(Collectors.toSet());
        assertThat(newlyImported.getStaticCodeAnalysisCategories()).hasSameSizeAs(programmingExercise.getStaticCodeAnalysisCategories());
        assertThat(programmingExercise.getStaticCodeAnalysisCategories()).noneMatch(category -> newStaticCodeAnalysisCategoriesIDs.contains(category.getId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importProgrammingExerciseBasis_givesTheImportItsOwnMetisConfiguration() {
        final var imported = importExerciseBase();

        // The import goes to the configuration repositories directly rather than through ExerciseConfigurationService.initialize, so it has to give the new
        // exercise its permanent Metis configuration itself.
        assertThat(imported.getId()).isNotEqualTo(programmingExercise.getId());
        assertThat(exerciseDefaultConfigurationsRepository.hasMetisExerciseConfig(imported.getId())).isTrue();
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @MethodSource("submissionPolicyProvider")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importProgrammingExerciseBasisWithSubmissionPolicy(SubmissionPolicy submissionPolicy) {
        final var imported = importExerciseBaseWithSubmissionPolicy(submissionPolicy);
        final var storedPolicy = submissionPolicyRepository.findByProgrammingExerciseId(imported.getId());
        assertThat(storedPolicy).isNotNull().hasSameClassAs(submissionPolicy);
        assertThat(storedPolicy.getSubmissionLimit()).isEqualTo(5);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void importExercise_tutor_forbidden() throws Exception {
        final var toBeImported = createToBeImported();
        request.post("/api/programming/programming-exercises/import?sourceExerciseId=" + programmingExercise.getId(), ImportProgrammingExerciseRequestDTO.of(toBeImported, null),
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void importExercise_student_forbidden() throws Exception {
        final var toBeImported = createToBeImported();
        request.post("/api/programming/programming-exercises/import?sourceExerciseId=" + programmingExercise.getId(), ImportProgrammingExerciseRequestDTO.of(toBeImported, null),
                HttpStatus.FORBIDDEN);
    }

    /**
     * Exercise archives exported by older Artemis versions carry fields the current model no longer has. The import
     * request record ignores them, so the request must fail on the source exercise, never on the payload.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importExercise_payloadWithUnknownFields_isTolerated() throws Exception {
        ObjectNode body = objectMapper.valueToTree(ImportProgrammingExerciseRequestDTO.of(createToBeImported(), null));
        body.put("removedLegacyProperty", "legacy value");
        body.putArray("removedLegacyCollection").add("legacy element");
        body.putObject("removedLegacyObject").put("nested", 1);
        String rawBody = objectMapper.writeValueAsString(body);

        // A payload the record could not parse would fail before any handler code runs and carry no error key.
        request.performMvcRequest(post(BASE_RESOURCE + "/import").queryParam("sourceExerciseId", "-1").contentType(MediaType.APPLICATION_JSON).content(rawBody))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("invalidSourceExerciseId"));

        // The same payload binds far enough to pass every settings validation and to resolve the target course; only
        // the source exercise is missing.
        request.performMvcRequest(
                post(BASE_RESOURCE + "/import").queryParam("sourceExerciseId", String.valueOf(Integer.MAX_VALUE)).contentType(MediaType.APPLICATION_JSON).content(rawBody))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importUsesTargetCoursePointPrecision() throws Exception {
        additionalEmptyCourse.setAccuracyOfScores(2);
        courseRepository.saveAndFlush(additionalEmptyCourse);
        var exercise = createToBeImported();
        exercise.setMaxPoints(10.125);
        exercise.setBonusPoints(0.25);

        var url = BASE_RESOURCE + "/import?sourceExerciseId=" + programmingExercise.getId();
        request.performMvcRequest(
                post(url).contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(ImportProgrammingExerciseRequestDTO.of(exercise, null))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("pointPrecisionExceeded"));

        exercise.setMaxPoints(10.25);
        exercise.setBonusPoints(0.125);
        request.performMvcRequest(
                post(url).contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(ImportProgrammingExerciseRequestDTO.of(exercise, null))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorKey").value("pointPrecisionExceeded"));

        exercise.setBonusPoints(0.25);
        var imported = request.postWithResponseBody(url, ImportProgrammingExerciseRequestDTO.of(exercise, null), ProgrammingExerciseResponseDTO.class, HttpStatus.OK);
        assertThat(imported.maxPoints()).isEqualTo(10.25);
        assertThat(imported.bonusPoints()).isEqualTo(0.25);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "other" + "instructor42", roles = "USER")
    void testInstructorGetsResultsOnlyFromOwningCourses() throws Exception {
        final var search = pageableSearchUtilService.configureSearch("");
        final var result = request.getSearchResult(BASE_RESOURCE, HttpStatus.OK, ProgrammingExerciseListItemDTO.class, pageableSearchUtilService.searchMapping(search));
        assertThat(result.getResultsOnPage()).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testInstructorGetsResultsFromOwningCoursesNotEmpty() throws Exception {
        final var search = pageableSearchUtilService.configureSearch("Programming");
        final var result = request.getSearchResult(BASE_RESOURCE, HttpStatus.OK, ProgrammingExerciseListItemDTO.class, pageableSearchUtilService.searchMapping(search));
        assertThat(result.getResultsOnPage()).isNotEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testInstructorSearchTermMatchesId() throws Exception {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 0, 1);
        testSearchTermMatchesId();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testAdminSearchTermMatchesId() throws Exception {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 0, 1);
        testSearchTermMatchesId();
    }

    private void testSearchTermMatchesId() throws Exception {
        final Course course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        final var now = ZonedDateTime.now();
        ProgrammingExercise exercise = ProgrammingExerciseFactory.generateProgrammingExercise(now.minusDays(1), now.minusHours(2), course);
        exercise.setTitle("LoremIpsum");
        exercise = programmingExerciseRepository.save(exercise);
        var exerciseId = exercise.getId();

        final var searchTerm = pageableSearchUtilService.configureSearch(exerciseId.toString());
        final var searchResult = request.getSearchResult(BASE_RESOURCE, HttpStatus.OK, ProgrammingExerciseListItemDTO.class, pageableSearchUtilService.searchMapping(searchTerm));
        assertThat(searchResult.getResultsOnPage().stream().filter(listItem -> Objects.equals(listItem.id(), exerciseId))).hasSize(1);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCourseAndExamFiltersAsInstructor(boolean withSCA) throws Exception {
        testCourseAndExamFilters(withSCA, "testCourseAndExamFiltersAsInstructor" + withSCA);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCourseAndExamFiltersAsAdmin(boolean withSCA) throws Exception {
        testCourseAndExamFilters(withSCA, "testCourseAndExamFiltersAsAdmin" + withSCA);
    }

    private void testCourseAndExamFilters(boolean withSCA, String programmingExerciseTitle) throws Exception {
        programmingExerciseUtilService.addEnrolledCourseWithNamedProgrammingExerciseAndTestCases(programmingExerciseTitle, withSCA, TEST_PREFIX);
        programmingExerciseUtilService.addEnrolledCourseExamExerciseGroupWithOneProgrammingExercise(programmingExerciseTitle + "-Morpork", programmingExerciseTitle + "Morpork",
                TEST_PREFIX);
        exerciseIntegrationTestService.testCourseAndExamFilters("/api/programming/programming-exercises", programmingExerciseTitle);
        testSCAFilter(programmingExerciseTitle, withSCA);
    }

    private void testSCAFilter(String searchTerm, boolean expectSca) throws Exception {
        var search = pageableSearchUtilService.configureSearch(searchTerm);
        var filters = pageableSearchUtilService.searchMapping(search);

        // We should get both exercises when we don't filter for SCA only (other endpoint)
        var result = request.getSearchResult("/api/programming/programming-exercises", HttpStatus.OK, ProgrammingExerciseListItemDTO.class, filters);
        assertThat(result.getResultsOnPage()).hasSize(2);

        filters = pageableSearchUtilService.searchMapping(search);
        filters.add("programmingLanguage", "JAVA");

        // The exam exercise is always created with SCA deactivated
        // expectSca true -> 1 result, false -> 0 results
        result = request.getSearchResult("/api/programming/programming-exercises/with-sca", HttpStatus.OK, ProgrammingExerciseListItemDTO.class, filters);
        assertThat(result.getResultsOnPage()).hasSize(expectSca ? 1 : 0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSearchProgrammingExercisesWithProperSearchTerm() throws Exception {
        programmingExerciseUtilService.addEnrolledCourseWithNamedProgrammingExerciseAndTestCases("Java JDK13", TEST_PREFIX);
        programmingExerciseUtilService.addEnrolledCourseWithNamedProgrammingExerciseAndTestCases("Python", TEST_PREFIX);
        programmingExerciseUtilService.addEnrolledCourseWithNamedProgrammingExerciseAndTestCases("Java JDK12", TEST_PREFIX);
        final var searchPython = pageableSearchUtilService.configureSearch("Python");
        final var resultPython = request.getSearchResult(BASE_RESOURCE, HttpStatus.OK, ProgrammingExerciseListItemDTO.class, pageableSearchUtilService.searchMapping(searchPython));
        assertThat(resultPython.getResultsOnPage()).hasSize(1);

        final var searchJava = pageableSearchUtilService.configureSearch("Java");
        final var resultJava = request.getSearchResult(BASE_RESOURCE, HttpStatus.OK, ProgrammingExerciseListItemDTO.class, pageableSearchUtilService.searchMapping(searchJava));
        assertThat(resultJava.getResultsOnPage()).hasSize(2);

        final var searchSwift = pageableSearchUtilService.configureSearch("Swift");
        final var resultSwift = request.getSearchResult(BASE_RESOURCE, HttpStatus.OK, ProgrammingExerciseListItemDTO.class, pageableSearchUtilService.searchMapping(searchSwift));
        assertThat(resultSwift.getResultsOnPage()).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testAdminGetsResultsFromAllCourses() throws Exception {
        // Use unique name for exercise to not query exercises from other tests
        var title = "testAdminGetsResultsFromAllCourses-Programming";
        programmingExercise.setTitle(title);
        programmingExerciseRepository.save(programmingExercise);

        var otherCourse = courseUtilService.addCourseWithExercise("Programming");
        var otherProgrammingExercise = ExerciseUtilService.getFirstExerciseWithType(otherCourse, ProgrammingExercise.class);
        otherProgrammingExercise.setTitle(title);
        programmingExerciseRepository.save(otherProgrammingExercise);

        final var search = pageableSearchUtilService.configureSearch(title);
        final var result = request.getSearchResult(BASE_RESOURCE, HttpStatus.OK, ProgrammingExerciseListItemDTO.class, pageableSearchUtilService.searchMapping(search));
        assertThat(result.getResultsOnPage()).hasSize(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testSearchResultsCarryTheImportTableFieldSet() throws Exception {
        var title = "importTableFieldSet-Programming";
        programmingExercise.setTitle(title);
        programmingExerciseRepository.save(programmingExercise);
        var examExercise = programmingExerciseUtilService.addEnrolledCourseExamExerciseGroupWithOneProgrammingExercise(title + "Exam", "IMPTBLEX", false, TEST_PREFIX);

        final var search = pageableSearchUtilService.configureSearch(title);
        final var result = request.getSearchResult(BASE_RESOURCE, HttpStatus.OK, ProgrammingExerciseListItemDTO.class, pageableSearchUtilService.searchMapping(search));

        var courseItem = result.getResultsOnPage().stream().filter(item -> programmingExercise.getId().equals(item.id())).findFirst().orElseThrow();
        assertThat(courseItem.type()).isEqualTo("programming");
        assertThat(courseItem.title()).isEqualTo(title);
        assertThat(courseItem.programmingLanguage()).isEqualTo(programmingExercise.getProgrammingLanguage());
        // The import table shows no exam checkmark and falls back to course.title for a course exercise.
        assertThat(courseItem.exerciseGroup()).isNull();
        assertThat(courseItem.course()).isNotNull();
        assertThat(courseItem.course().title()).isEqualTo(programmingExercise.getCourseViaExerciseGroupOrCourseMember().getTitle());

        var examItem = result.getResultsOnPage().stream().filter(item -> examExercise.getId().equals(item.id())).findFirst().orElseThrow();
        // The exam checkmark is derived from the presence of exerciseGroup, the course column from exam.course.title.
        assertThat(examItem.exerciseGroup()).isNotNull();
        assertThat(examItem.exerciseGroup().exam()).isNotNull();
        assertThat(examItem.exerciseGroup().exam().course()).isNotNull();
        assertThat(examItem.exerciseGroup().exam().course().title()).isEqualTo(examExercise.getExerciseGroup().getExam().getCourse().getTitle());

        // The query fills the course and the exam exactly like the mapping of the entities.
        var storedCourse = programmingExerciseRepository.findWithEagerCourseAndExamById(programmingExercise.getId()).orElseThrow().getCourseViaExerciseGroupOrCourseMember();
        assertSameFields(courseItem.course(), ProgrammingExerciseCourseDTO.of(storedCourse));
        var storedGroup = programmingExerciseRepository.findWithEagerCourseAndExamById(examExercise.getId()).orElseThrow().getExerciseGroup();
        assertSameFields(examItem.exerciseGroup(), ProgrammingExerciseExamGroupDTO.of(storedGroup));
    }

    private static void assertSameFields(Object actual, Object expected) {
        assertThat(actual).usingRecursiveComparison().withEqualsForType(ChronoZonedDateTime::isEqual, ZonedDateTime.class).isEqualTo(expected);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testNoBuildPlanAccessSecretForImportedExercise() {
        var importedExercise = programmingExerciseImportBasicService.importProgrammingExerciseBasis(programmingExercise, sourceBuildConfig(), createToBeImported(), null, null,
                ExerciseSettingsDTO.NONE);
        assertThat(programmingExerciseUtilService.buildConfigOf(programmingExercise).getBuildPlanAccessSecret())
                .isEqualTo(programmingExerciseUtilService.buildConfigOf(importedExercise).getBuildPlanAccessSecret()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importProgrammingExerciseBasis_initializesOmittedTestCasesAndTasks() {
        var toBeImported = createToBeImported();
        toBeImported.setTestCases(null);
        toBeImported.setTasks(null);

        var imported = programmingExerciseImportBasicService.importProgrammingExerciseBasis(programmingExercise, sourceBuildConfig(), toBeImported, null, null,
                ExerciseSettingsDTO.NONE);
        var stored = programmingExerciseUtilService.loadProgrammingExerciseWithEagerReferences(imported);

        assertThat(stored.getTestCases()).hasSameSizeAs(programmingExercise.getTestCases());
        assertThat(programmingExerciseTaskTestRepository.findByExerciseId(imported.getId())).hasSameSizeAs(programmingExercise.getTasks());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importProgrammingExerciseBasis_keepsTheClassOfTestCases() {
        programmingExercise.getTestCases().forEach(testCase -> testCase.setTestClass("de.tum.Outer$Inner"));

        var imported = programmingExerciseImportBasicService.importProgrammingExerciseBasis(programmingExercise, sourceBuildConfig(), createToBeImported(), null, null,
                ExerciseSettingsDTO.NONE);

        assertThat(testCaseRepository.findByExerciseId(imported.getId())).hasSameSizeAs(programmingExercise.getTestCases())
                .allSatisfy(testCase -> assertThat(testCase.getTestClass()).isEqualTo("de.tum.Outer$Inner"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDifferentBuildPlanAccessSecretForImportedExercise() {
        programmingExerciseUtilService.addBuildPlanAndSecretToProgrammingExercise(programmingExercise, "text");
        var importedExercise = programmingExerciseImportBasicService.importProgrammingExerciseBasis(programmingExercise, sourceBuildConfig(), createToBeImported(), null, null,
                ExerciseSettingsDTO.NONE);
        assertThat(programmingExerciseUtilService.buildConfigOf(programmingExercise).getBuildPlanAccessSecret()).isNotNull()
                .isNotEqualTo(programmingExerciseUtilService.buildConfigOf(importedExercise).getBuildPlanAccessSecret());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importProgrammingExerciseBasis_rejectsInvalidAutomaticallyComputedBuildAndTestDateBeforePersistence() throws Exception {
        long exerciseCountBeforeImport = programmingExerciseRepository.count();
        ZonedDateTime dueDate = ZonedDateTime.now().plusDays(7);
        var toBeImported = createToBeImported();
        toBeImported.setDueDate(dueDate);
        toBeImported.setAssessmentDueDate(dueDate.plusMinutes(10));
        toBeImported.setBuildAndTestStudentSubmissionsAfterDueDate(null);
        var phase = new BuildPhaseDTO("test", "echo test", BuildPhaseCondition.AFTER_DUE_DATE, false, List.of("build/test-results/*.xml"));
        var newBuildConfig = ProgrammingExerciseFactory.generateDefaultBuildConfig();
        newBuildConfig.setBuildPlanConfiguration(new BuildPlanPhasesDTO(List.of(phase), "ghcr.io/example-image").toBuildPlanConfiguration());

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> programmingExerciseImportBasicService.importProgrammingExerciseBasis(programmingExercise,
                sourceBuildConfig(), toBeImported, newBuildConfig, null, ExerciseSettingsDTO.NONE));

        assertThat(toBeImported.getId()).isNull();
        assertThat(programmingExerciseRepository.count()).isEqualTo(exerciseCountBeforeImport);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importProgrammingExerciseBasis_rejectsAnInvalidContainerPlanBeforePersistence(boolean suppliedByTheImport) {
        long exerciseCountBeforeImport = programmingExerciseRepository.count();
        var phase = new BuildPhaseDTO("test", "echo test", BuildPhaseCondition.ALWAYS, false, List.of());
        var container = new BuildContainerDTO("review_duplicate", null, List.of(phase));
        String planWithDuplicateContainers = new BuildPlanPhasesDTO(null, null, List.of(container, container)).toBuildPlanConfiguration();
        var toBeImported = createToBeImported();
        var source = sourceBuildConfig();
        ProgrammingExerciseBuildConfig newBuildConfig = null;
        if (suppliedByTheImport) {
            newBuildConfig = ProgrammingExerciseFactory.generateDefaultBuildConfig();
            newBuildConfig.setBuildPlanConfiguration(planWithDuplicateContainers);
        }
        else {
            source.setBuildPlanConfiguration(planWithDuplicateContainers);
        }
        var suppliedBuildConfig = newBuildConfig;

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> programmingExerciseImportBasicService.importProgrammingExerciseBasis(programmingExercise, source,
                toBeImported, suppliedBuildConfig, null, ExerciseSettingsDTO.NONE))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("duplicateBuildContainerName"));

        assertThat(toBeImported.getId()).isNull();
        assertThat(programmingExerciseRepository.count()).isEqualTo(exerciseCountBeforeImport);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importProgrammingExerciseBasis_deletedSelectedCompetencyLeavesNoRows(boolean competencyFromAnotherCourse) {
        var selected = competencyUtilService.createCompetency(competencyFromAnotherCourse ? programmingExercise.getCourseViaExerciseGroupOrCourseMember() : additionalEmptyCourse);
        var valid = competencyUtilService.createCompetency(additionalEmptyCourse);
        var policy = new LockRepositoryPolicy();
        policy.setSubmissionLimit(5);
        policy.setActive(true);
        var destination = createToBeImported();
        destination.setCompetencyLinks(new HashSet<>(Set.of(new CompetencyExerciseLink(valid, destination, 1), new CompetencyExerciseLink(selected, destination, 2))));
        competencyRepository.deleteById(selected.getId());
        long exercisesBefore = programmingExerciseRepository.count();
        long buildConfigsBefore = programmingExerciseBuildConfigRepository.count();
        long teamConfigsBefore = teamAssignmentConfigRepository.count();
        long plagiarismConfigsBefore = plagiarismDetectionConfigRepository.count();
        long policiesBefore = submissionPolicyRepository.count();
        long linksBefore = competencyExerciseLinkRepository.count();

        assertThatExceptionOfType(EntityNotFoundException.class).isThrownBy(() -> programmingExerciseImportBasicService.importProgrammingExerciseBasis(programmingExercise,
                sourceBuildConfig(), destination, null, policy, ExerciseSettingsDTO.NONE));

        assertThat(programmingExerciseRepository.count()).as("no incomplete exercise").isEqualTo(exercisesBefore);
        assertThat(programmingExerciseBuildConfigRepository.count()).as("no build configuration").isEqualTo(buildConfigsBefore);
        assertThat(teamAssignmentConfigRepository.count()).as("no team configuration").isEqualTo(teamConfigsBefore);
        assertThat(plagiarismDetectionConfigRepository.count()).as("no plagiarism configuration").isEqualTo(plagiarismConfigsBefore);
        assertThat(submissionPolicyRepository.count()).as("no submission policy").isEqualTo(policiesBefore);
        assertThat(competencyExerciseLinkRepository.count()).as("no partial competency links").isEqualTo(linksBefore);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importProgrammingExerciseBasis_keepsSelectedTargetLinksAndSkipsOtherCourses() {
        var sourceCompetency = competencyUtilService.createCompetency(programmingExercise.getCourseViaExerciseGroupOrCourseMember());
        var sourceLink = competencyExerciseLinkRepository.save(new CompetencyExerciseLink(sourceCompetency, programmingExercise, 1));
        programmingExercise.setCompetencyLinks(new HashSet<>(Set.of(sourceLink)));
        var otherCourseCompetency = competencyUtilService.createCompetency(programmingExercise.getCourseViaExerciseGroupOrCourseMember());
        var selected = competencyUtilService.createCompetency(additionalEmptyCourse);
        var secondSelected = competencyUtilService.createCompetency(additionalEmptyCourse);
        var destination = createToBeImported();
        var inferredLink = new CompetencyExerciseLink(selected, destination, 2.5);
        inferredLink.setGeneratedByAi(true);
        destination.setCompetencyLinks(new HashSet<>(
                Set.of(inferredLink, new CompetencyExerciseLink(secondSelected, destination, 0.5), new CompetencyExerciseLink(otherCourseCompetency, destination, 3))));

        var imported = programmingExerciseImportBasicService.importProgrammingExerciseBasis(programmingExercise, sourceBuildConfig(), destination, null, null,
                ExerciseSettingsDTO.NONE);

        var links = competencyExerciseLinkRepository.findByExerciseIdWithCompetency(imported.getId());
        assertThat(links).extracting(link -> link.getCompetency().getId()).containsExactlyInAnyOrder(selected.getId(), secondSelected.getId());
        assertThat(links).allSatisfy(link -> {
            assertThat(link.getExercise().getId()).isEqualTo(imported.getId());
            assertThat(link.getWeight()).isEqualTo(link.getCompetency().getId().equals(selected.getId()) ? 2.5 : 0.5);
            assertThat(link.isGeneratedByAi()).isEqualTo(link.getCompetency().getId().equals(selected.getId()));
        });
        assertThat(competencyExerciseLinkRepository.findByExerciseIdWithCompetency(programmingExercise.getId())).singleElement()
                .satisfies(link -> assertThat(link.getCompetency().getId()).isEqualTo(sourceCompetency.getId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void findForCreationById_assemblesTheCompleteGraphFromItsSeparateQueries() {
        // findForCreationById combines three queries: the main graph plus one each for the grading criteria (with their
        // structured instructions) and the competency links, which would otherwise multiply the main query's result set.
        // Creation and import return its result without an open session, so every part has to be initialized here -
        // dropping one of the extra lookups makes the corresponding assertion fail with a LazyInitializationException.
        gradingCriterionRepository.saveAll(exerciseUtilService.addGradingInstructionsToExercise(programmingExercise));
        var expectedCriteria = gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(programmingExercise.getId());
        assertThat(expectedCriteria).as("precondition: the exercise has grading criteria").isNotEmpty();
        assertThat(expectedCriteria).as("precondition: the criteria carry structured instructions").anyMatch(criterion -> !criterion.getStructuredGradingInstructions().isEmpty());

        var loaded = programmingExerciseRepository.findForCreationByIdElseThrow(programmingExercise.getId());

        assertThat(loaded.getGradingCriteria()).hasSameSizeAs(expectedCriteria);
        assertThat(loaded.getGradingCriteria()).as("the nested grading instructions are initialized as well")
                .anyMatch(criterion -> !criterion.getStructuredGradingInstructions().isEmpty());
        // The Atlas competency import adds to this collection after the import returns, so it must be readable.
        assertThat(loaded.getCompetencyLinks()).isNotNull();
        // The main graph is still part of the same result.
        assertThat(loaded.getTemplateParticipation()).isNotNull();
        assertThat(loaded.getSolutionParticipation()).isNotNull();
        assertThat(loaded.getCategories()).isNotNull();
        assertThat(loaded.getAuxiliaryRepositories()).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importProgrammingExerciseBasis_doesNotRollBackWhenItFailsPartway() {
        // The import deliberately runs without a surrounding transaction, so a failure partway does NOT roll back what was
        // already written - the caller (e.g. ExamImportService) reports such an exercise as incomplete instead. Pin that
        // documented trade-off: re-introducing @Transactional would roll the exercise back and fail this test, forcing a
        // conscious decision rather than a silent behavior change.
        doThrow(new RuntimeException("simulated failure while setting up the solution participation")).when(programmingExerciseParticipationService)
                .setupInitialSolutionParticipation(any());

        final var toBeImported = createToBeImported();
        assertThatExceptionOfType(RuntimeException.class).isThrownBy(() -> programmingExerciseImportBasicService.importProgrammingExerciseBasis(programmingExercise,
                sourceBuildConfig(), toBeImported, null, null, ExerciseSettingsDTO.NONE)).withMessageContaining("simulated failure");

        // The exercise is persisted before the participations are set up, so it survives the failure.
        assertThat(toBeImported.getId()).as("the new exercise was persisted before the failure").isNotNull();
        assertThat(programmingExerciseRepository.findById(toBeImported.getId())).as("the partially imported exercise is not rolled back").isPresent();
        // The source exercise must not be affected by the failed import.
        assertThat(programmingExerciseRepository.findById(programmingExercise.getId())).isPresent();
    }

    private ProgrammingExercise importExerciseBase() {
        final var toBeImported = createToBeImported();
        return programmingExerciseImportBasicService.importProgrammingExerciseBasis(programmingExercise, sourceBuildConfig(), toBeImported, null, null, ExerciseSettingsDTO.NONE);
    }

    private ProgrammingExercise importExerciseBaseWithSubmissionPolicy(SubmissionPolicy submissionPolicy) {
        return programmingExerciseImportBasicService.importProgrammingExerciseBasis(programmingExercise, sourceBuildConfig(), createToBeImported(), null, submissionPolicy,
                ExerciseSettingsDTO.NONE);
    }

    private ProgrammingExercise createToBeImported() {
        return ProgrammingExerciseFactory.generateToBeImportedProgrammingExercise("Test", "TST", programmingExercise, additionalEmptyCourse);
    }

    /**
     * Reads the stored configuration of the exercise the imports in this test copy from.
     *
     * @return the source exercise's build configuration
     */
    private ProgrammingExerciseBuildConfig sourceBuildConfig() {
        return programmingExerciseUtilService.buildConfigOf(programmingExercise);
    }

    private static Stream<SubmissionPolicy> submissionPolicyProvider() {
        var lockRepoPolicy = new LockRepositoryPolicy();
        lockRepoPolicy.setSubmissionLimit(5);
        lockRepoPolicy.setActive(true);

        var submissionPenaltyPolicy = new SubmissionPenaltyPolicy();
        submissionPenaltyPolicy.setSubmissionLimit(5);
        submissionPenaltyPolicy.setExceedingPenalty(3.0);
        submissionPenaltyPolicy.setActive(true);

        return Stream.of(lockRepoPolicy, submissionPenaltyPolicy);
    }

}
