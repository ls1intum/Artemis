package de.tum.cit.aet.artemis.atlas.learningpath;

import static de.tum.cit.aet.artemis.atlas.learningpath.util.LearningObjectFactory.navigationObject;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.util.LinkedMultiValueMap;

import tools.jackson.core.type.TypeReference;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.atlas.AbstractAtlasIntegrationTest;
import de.tum.cit.aet.artemis.atlas.domain.LearningObject;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLectureUnitLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyRelation;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.domain.competency.RelationType;
import de.tum.cit.aet.artemis.atlas.domain.profile.CourseLearnerProfile;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyGraphNodeDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyImportOptionsDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyNameDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyProgressForLearningPathDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyRelationDTO;
import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyRequestDTO;
import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyResponseDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathAverageProgressDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathCompetencyGraphDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathHealthDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathInformationDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationObjectDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationOverviewDTO;
import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyProgressService;
import de.tum.cit.aet.artemis.atlas.service.learningpath.LearningPathService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

class LearningPathIntegrationTest extends AbstractAtlasIntegrationTest {

    private static final String TEST_PREFIX = "learningpathintegration";

    private static final String OTHER_PREFIX = TEST_PREFIX + "other";

    @Autowired
    private LearningPathService learningPathService;

    private Course course;

    private Competency[] competencies;

    private TextExercise textExercise;

    private TextUnit textUnit;

    private Lecture lecture;

    private static final int NUMBER_OF_STUDENTS = 5;

    private static final String STUDENT1_OF_COURSE = TEST_PREFIX + "student1";

    private static final String STUDENT2_OF_COURSE = TEST_PREFIX + "student2";

    private static final String TUTOR_OF_COURSE = TEST_PREFIX + "tutor1";

    private static final String EDITOR_OF_COURSE = TEST_PREFIX + "editor1";

    private static final String INSTRUCTOR_OF_COURSE = TEST_PREFIX + "instructor1";

    private static final String NOT_STUDENT_OF_COURSE = OTHER_PREFIX + "student1337";

    private static final String NOT_INSTRUCTOR_OF_COURSE = OTHER_PREFIX + "instructor1337";

    @BeforeEach
    void setupTestScenario() throws Exception {
        userUtilService.addUsers(TEST_PREFIX, NUMBER_OF_STUDENTS, 1, 1, 1);

        learnerProfileUtilService.createLearnerProfilesForUsers(TEST_PREFIX);

        // Course must be created BEFORE outsider users are saved so that enrollPrefixedUsersInCourse
        // (called inside createEnrolledCourse) does not pick them up.
        course = courseUtilService.createEnrolledCourse(TEST_PREFIX);

        // Add users that are not in the course (created AFTER enrollment so they stay unenrolled)
        userUtilService.createAndSaveUser(NOT_STUDENT_OF_COURSE);
        userUtilService.createAndSaveUser(NOT_INSTRUCTOR_OF_COURSE);
        competencies = competencyUtilService.createCompetencies(course, 5);

        // set threshold to 60, 70, 80, 90 and 100 respectively
        for (int i = 0; i < competencies.length; i++) {
            competencies[i] = competencyUtilService.updateMasteryThreshold(competencies[i], 60 + i * 10);
        }

        for (int i = 1; i < competencies.length; i++) {
            var relation = new CompetencyRelation();
            relation.setHeadCompetency(competencies[i - 1]);
            relation.setTailCompetency(competencies[i]);
            relation.setType(RelationType.EXTENDS);
            competencyRelationRepository.save(relation);
        }

        lecture = new Lecture();
        lecture.setDescription("Test Lecture");
        lecture.setCourse(course);
        lectureRepository.save(lecture);

        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();

        textUnit = createAndLinkTextUnit(lecture, student, competencies[0], true);
        textExercise = createAndLinkTextExercise(competencies[1], false);
    }

    private ZonedDateTime now() {
        return ZonedDateTime.now();
    }

    private ZonedDateTime past(long days) {
        return now().minusDays(days);
    }

    private ZonedDateTime future(long days) {
        return now().plusDays(days);
    }

    private void testAllPreAuthorize() throws Exception {
        request.put("/api/atlas/courses/" + course.getId() + "/learning-paths/enable", null, HttpStatus.FORBIDDEN);
        request.put("/api/atlas/courses/" + course.getId() + "/learning-paths/generate-missing", null, HttpStatus.FORBIDDEN);
        final var search = pageableSearchUtilService.configureSearch("");
        request.getSearchResult("/api/atlas/courses/" + course.getId() + "/learning-paths", HttpStatus.FORBIDDEN, LearningPathInformationDTO.class,
                pageableSearchUtilService.searchMapping(search));
        request.get("/api/atlas/courses/" + course.getId() + "/learning-path-health", HttpStatus.FORBIDDEN, LearningPathHealthDTO.class);
        request.get("/api/atlas/courses/" + course.getId() + "/learning-path/average-progress", HttpStatus.FORBIDDEN, LearningPathAverageProgressDTO.class);
        request.get("/api/atlas/courses/" + course.getId() + "/learning-path/competency-instructor-graph", HttpStatus.FORBIDDEN, LearningPathCompetencyGraphDTO.class);
    }

    /**
     * Performs the request and returns the raw response, so that a test can check what is on the wire: an absent body, a header or an omitted field.
     */
    private MockHttpServletResponse performRaw(MockHttpServletRequestBuilder requestBuilder, HttpStatus expectedStatus) throws Exception {
        return request.performMvcRequest(requestBuilder).andExpect(status().is(expectedStatus.value())).andReturn().getResponse();
    }

    private Map<String, Object> readJsonObject(MockHttpServletResponse response) throws Exception {
        return request.getObjectMapper().readValue(response.getContentAsString(), new TypeReference<>() {
        });
    }

    private void enableLearningPathsRESTCall(Course course) throws Exception {
        request.put("/api/atlas/courses/" + course.getId() + "/learning-paths/enable", null, HttpStatus.OK);
    }

    private void assertAverageProgress(long courseId, HttpStatus status, Double expectedAverage) throws Exception {
        var response = request.get("/api/atlas/courses/" + courseId + "/learning-path/average-progress", status, LearningPathAverageProgressDTO.class);
        if (expectedAverage == null) {
            assertThat(response).isNull();
        }
        else {
            assertThat(response).isNotNull();
            assertThat(response.averageProgress()).isEqualTo(expectedAverage);
        }
    }

    private CourseCompetencyResponseDTO createCompetencyRESTCall() throws Exception {
        var competencyToCreate = new CourseCompetencyRequestDTO(null, "CompetencyToCreateTitle", null, null, 42, null, false);
        return request.postWithResponseBody("/api/atlas/courses/" + course.getId() + "/competencies", competencyToCreate, CourseCompetencyResponseDTO.class, HttpStatus.CREATED);
    }

    private CourseCompetencyResponseDTO importCompetencyRESTCall() throws Exception {
        final var course2 = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        final var competencyToImport = competencyUtilService.createCompetency(course2);
        CompetencyImportOptionsDTO importOptions = new CompetencyImportOptionsDTO(Set.of(competencyToImport.getId()), Optional.empty(), false, false, false, Optional.empty(),
                false);
        return request.postWithResponseBody("/api/atlas/courses/" + course.getId() + "/competencies/import", importOptions, CourseCompetencyResponseDTO.class, HttpStatus.CREATED);
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testAll_asStudent() throws Exception {
        this.testAllPreAuthorize();
        request.get("/api/atlas/courses/" + course.getId() + "/learning-path/me", HttpStatus.BAD_REQUEST, LearningPathDTO.class);
    }

    @Test
    @WithMockUser(username = TUTOR_OF_COURSE, roles = "USER")
    void testAll_asTutor() throws Exception {
        this.testAllPreAuthorize();
    }

    @Test
    @WithMockUser(username = EDITOR_OF_COURSE, roles = "USER")
    void testAll_asEditor() throws Exception {
        this.testAllPreAuthorize();
    }

    @ParameterizedTest
    @ValueSource(ints = { 500, 1000 })
    @EnabledIfEnvironmentVariable(named = "ARTEMIS_RUN_READ_BENCHMARKS", matches = "true")
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void benchmarkLearningPathSetup(int students) {
        String prefix = TEST_PREFIX + "setup" + students;
        userUtilService.addUsers(prefix, students, 0, 0, 1);
        var seed = courseUtilService.addEnrolledEmptyCourse(prefix);
        competencyUtilService.createCompetencies(seed, 5);
        var target = courseRepository.findWithEagerCompetenciesAndPrerequisitesByIdElseThrow(seed.getId());
        for (int iteration = 0; iteration < 5; iteration++) {
            queryInterceptor.startQueryCount();
            long start = System.nanoTime();
            learningPathService.generateLearningPaths(target);
            long elapsed = System.nanoTime() - start;
            var statements = queryInterceptor.getStatements();
            var reads = statements.stream().filter(sql -> sql.startsWith("select ")).count();
            LoggerFactory.getLogger(LearningPathIntegrationTest.class).info("PATH_SETUP,{},{},{},{},{}", students, iteration, statements.size(), reads, elapsed);
            assertThat(reads).isLessThanOrEqualTo(iteration == 0 ? 5 : 3);
            assertThat(learningPathRepository.findPathUserIds(target.getId())).hasSize(students);
            assertThat(courseLearnerProfileRepository.countByCourseId(target.getId())).isEqualTo(students);
        }
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testEnableLearningPaths() throws Exception {
        final var response = performRaw(put("/api/atlas/courses/" + course.getId() + "/learning-paths/enable"), HttpStatus.OK);
        assertThat(response.getContentAsString()).as("enable has no response body").isEmpty();
        final var updatedCourse = courseRepository.findWithEagerLearningPathsByIdElseThrow(course.getId());
        assertThat(updatedCourse.getLearningPathsEnabled()).as("should enable LearningPaths").isTrue();
        assertThat(updatedCourse.getLearningPaths()).isNotNull();
        assertThat(updatedCourse.getLearningPaths()).as("should create LearningPath for each student").hasSize(NUMBER_OF_STUDENTS);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testEnableLearningPathsKeepsCourseSettingsThatWereSavedMeanwhile() {
        final var courseReadBefore = courseRepository.findWithEagerCompetenciesAndPrerequisitesByIdElseThrow(course.getId());
        final var courseSavedMeanwhile = courseRepository.findByIdElseThrow(course.getId());
        courseSavedMeanwhile.setTitle("Title saved meanwhile");
        courseRepository.save(courseSavedMeanwhile);

        learningPathService.enableLearningPathsForCourse(courseReadBefore);

        final var updatedCourse = courseRepository.findByIdElseThrow(course.getId());
        assertThat(updatedCourse.getLearningPathsEnabled()).isTrue();
        assertThat(updatedCourse.getTitle()).isEqualTo("Title saved meanwhile");
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testEnableLearningPathsWithNoCompetencies() throws Exception {
        var courseWithoutCompetencies = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        enableLearningPathsRESTCall(courseWithoutCompetencies);
        final var updatedCourse = courseRepository.findWithEagerLearningPathsByIdElseThrow(courseWithoutCompetencies.getId());
        assertThat(updatedCourse.getLearningPathsEnabled()).as("should enable LearningPaths").isTrue();
        assertThat(updatedCourse.getLearningPaths()).isNotNull();
        assertThat(updatedCourse.getLearningPaths()).as("should create LearningPath for each student").hasSize(NUMBER_OF_STUDENTS);
        updatedCourse.getLearningPaths().forEach(lp -> assertThat(lp.getProgress()).as("LearningPath (id={}) should have no progress", lp.getId()).isEqualTo(0));
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testEnableLearningPathsAlreadyEnabled() throws Exception {
        course.setLearningPathsEnabled(true);
        courseRepository.save(course);
        request.put("/api/atlas/courses/" + course.getId() + "/learning-paths/enable", null, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testGenerateMissingLearningPathsForCourse() throws Exception {
        course.setLearningPathsEnabled(true);
        courseRepository.save(course);
        final var students = userTestRepository.getStudents(course);
        students.stream().map(User::getId).map(userTestRepository::findWithLearningPathsByIdElseThrow).forEach(learningPathUtilService::deleteLearningPaths);
        var student = userTestRepository.findOneByLogin(STUDENT2_OF_COURSE).orElseThrow();
        competencyProgressUtilService.createCompetencyProgress(competencies[0], student, 60, 1);
        competencyProgressUtilService.createCompetencyProgress(competencies[1], student, 69, 1);
        queryInterceptor.startQueryCount();
        final var response = performRaw(put("/api/atlas/courses/" + course.getId() + "/learning-paths/generate-missing"), HttpStatus.OK);
        assertThat(response.getContentAsString()).as("generate-missing has no response body").isEmpty();
        // The mastery is read only by the one update after the insert. An earlier read would miss a result that arrives in between.
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from competency_user ")).singleElement().asString().startsWith("update learning_path ");
        var path = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        assertThat(path.getProgress()).isEqualTo(20);
        var profile = courseLearnerProfileRepository.findByUserIdAndCourseId(student.getId(), course.getId()).orElseThrow();
        profile.setAimForGradeOrBonus(5);
        courseLearnerProfileRepository.save(profile);
        queryInterceptor.startQueryCount();
        learningPathService.generateLearningPaths(course);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.startsWith("select ")).hasSize(3);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.startsWith("insert ") || sql.startsWith("update "));
        assertThat(courseLearnerProfileRepository.findPreferences(student.getId(), course.getId()).orElseThrow().aimForGradeOrBonus()).isEqualTo(5);
        assertThat(learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId()).getId()).isEqualTo(path.getId());
        students.forEach(user -> {
            user = userTestRepository.findWithLearningPathsByIdElseThrow(user.getId());
            assertThat(user.getLearningPaths()).hasSize(1);
        });

    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testGenerateMissingLearningPathsForCourseNotEnabled() throws Exception {
        request.put("/api/atlas/courses/" + course.getId() + "/learning-paths/generate-missing", null, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = NOT_STUDENT_OF_COURSE, roles = "USER")
    void testGenerateLearningPathOnEnrollment() throws Exception {
        course.setEnrollmentEnabled(true);
        course.setEnrollmentStartDate(past(1));
        course.setEnrollmentEndDate(future(1));
        course = courseRepository.save(course);
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);

        request.postWithResponseBody("/api/course/courses/" + course.getId() + "/enroll", null, Set.class, HttpStatus.OK);
        final var user = userTestRepository.findOneWithLearningPathsByLogin(NOT_STUDENT_OF_COURSE).orElseThrow();

        assertThat(user.getLearningPaths()).isNotNull();
        assertThat(user.getLearningPaths()).as("should create LearningPath for student").hasSize(1);
        assertThat(courseLearnerProfileRepository.findByUserIdAndCourseId(user.getId(), course.getId())).as("should create a course learner profile for the student").isPresent();
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testGetLearningPathsOnPageForCourseLearningPathsDisabled() throws Exception {
        final var search = pageableSearchUtilService.configureSearch("");
        request.getSearchResult("/api/atlas/courses/" + course.getId() + "/learning-paths", HttpStatus.BAD_REQUEST, LearningPathInformationDTO.class,
                pageableSearchUtilService.searchMapping(search));
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testGetLearningPathsOnPageForCourseEmpty() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var search = pageableSearchUtilService.configureSearch(STUDENT1_OF_COURSE + "SuffixThatAllowsTheResultToBeEmpty");
        final var result = request.getSearchResult("/api/atlas/courses/" + course.getId() + "/learning-paths", HttpStatus.OK, LearningPathInformationDTO.class,
                pageableSearchUtilService.searchMapping(search));
        assertThat(result.getResultsOnPage()).isNullOrEmpty();

        // The typed helper restores an empty list; on the wire the empty results are omitted and the page count is 0.
        final var params = pageableSearchUtilService.searchMapping(search);
        final var builder = get("/api/atlas/courses/" + course.getId() + "/learning-paths").queryParams(params);
        final var page = readJsonObject(performRaw(builder, HttpStatus.OK));
        assertThat(page).doesNotContainKey("resultsOnPage").containsEntry("numberOfPages", 0);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testGetLearningPathsOnPageWithFlatQueryParameters() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        // These are the five flat query parameters the generated client sends.
        final var params = new LinkedMultiValueMap<String, String>();
        params.add("page", "1");
        params.add("pageSize", "2");
        params.add("sortedColumn", "USER_LOGIN");
        params.add("sortingOrder", "ASCENDING");
        params.add("searchTerm", TEST_PREFIX + "student");
        final var result = request.getSearchResult("/api/atlas/courses/" + course.getId() + "/learning-paths", HttpStatus.OK, LearningPathInformationDTO.class, params);

        assertThat(result.getNumberOfPages()).isEqualTo(3);
        assertThat(result.getResultsOnPage()).extracting(information -> information.user().login()).containsExactly(STUDENT1_OF_COURSE, STUDENT2_OF_COURSE);

        params.set("page", "3");
        params.set("sortingOrder", "DESCENDING");
        final var lastPage = request.getSearchResult("/api/atlas/courses/" + course.getId() + "/learning-paths", HttpStatus.OK, LearningPathInformationDTO.class, params);
        assertThat(lastPage.getResultsOnPage()).extracting(information -> information.user().login()).containsExactly(STUDENT1_OF_COURSE);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testGetLearningPathsOnPageForCourseExactlyStudent() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var search = pageableSearchUtilService.configureSearch(STUDENT1_OF_COURSE);
        final var result = request.getSearchResult("/api/atlas/courses/" + course.getId() + "/learning-paths", HttpStatus.OK, LearningPathInformationDTO.class,
                pageableSearchUtilService.searchMapping(search));
        var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        var path = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        assertThat(result.getResultsOnPage()).singleElement().satisfies(info -> {
            assertThat(info.id()).isEqualTo(path.getId());
            assertThat(info.user().login()).isEqualTo(student.getLogin());
            assertThat(info.user().name()).isEqualTo(student.getName());
            assertThat(info.progress()).isEqualTo(path.getProgress());
        });
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void searchProjectsTheRequestedPageAndCountsAllMatches() {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        var page = assertThatDb(() -> learningPathRepository.findInformationByLoginOrNameInCourse("STUDENT", course.getId(), PageRequest.of(1, 2, Sort.by("user.login"))))
                .hasBeenCalledTimes(2);
        assertThat(page.getTotalElements()).isEqualTo(NUMBER_OF_STUDENTS);
        assertThat(page.getTotalPages()).isEqualTo(3);
        assertThat(page.getContent()).extracting(info -> info.user().login()).containsExactly(TEST_PREFIX + "student3", TEST_PREFIX + "student4");
    }

    private static Stream<Arguments> addCompetencyToLearningPathsOnCreateAndImportCompetencyTestProvider() {
        final Function<LearningPathIntegrationTest, CourseCompetencyResponseDTO> createCall = (reference) -> {
            try {
                return reference.createCompetencyRESTCall();
            }
            catch (Exception e) {
                throw new RuntimeException(e);
            }
        };
        final Function<LearningPathIntegrationTest, CourseCompetencyResponseDTO> importCall = (reference) -> {
            try {
                return reference.importCompetencyRESTCall();
            }
            catch (Exception e) {
                throw new RuntimeException(e);
            }
        };
        return Stream.of(Arguments.of(createCall), Arguments.of(importCall));
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    @MethodSource("addCompetencyToLearningPathsOnCreateAndImportCompetencyTestProvider")
    void addCompetencyToLearningPaths(Function<LearningPathIntegrationTest, CourseCompetencyResponseDTO> restCall) {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);

        final var newCompetency = restCall.apply(this);

        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        assertThat(learningPathRepository.findByCourseIdAndUserId(course.getId(), student.getId())).isPresent();
        final var learningPathCompetencies = courseCompetencyRepository.findAllForCourse(course.getId());
        assertThat(learningPathCompetencies).as("should contain new competency").extracting(CourseCompetency::getId).contains(newCompetency.id());
        assertThat(learningPathCompetencies).as("should not remove old competencies").hasSize(competencies.length + 1);
        final var oldCompetencies = Set.of(competencies[0], competencies[1], competencies[2], competencies[3], competencies[4]);
        assertThat(learningPathCompetencies).as("should not remove old competencies").containsAll(oldCompetencies);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testUpdateLearningPathProgress() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);

        // add competency with completed learning unit
        createCompetencyRESTCall();

        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        assertThat(learningPath.getProgress()).as("contains no completed competency").isEqualTo(0);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testGetAverageProgressForCourse_successfulCalculation() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);

        var students = userTestRepository.getStudents(course);
        int[] progresses = { 20, 40, 60, 80, 100 };
        int i = 0;
        for (User student : students) {
            var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
            learningPath.setProgress(progresses[i++]);
            learningPathRepository.save(learningPath);
        }

        double expectedAverage = Arrays.stream(progresses).average().orElse(0);
        assertAverageProgress(course.getId(), HttpStatus.OK, expectedAverage);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void averageProgressOnlyCountsEnrolledStudentsOnce() {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        var first = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        userUtilService.enrollUserInCourse(first, course, CourseRole.EDITOR);
        var path = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), first.getId());
        path.setProgress(50);
        learningPathRepository.save(path);
        var deleted = userTestRepository.findOneByLogin(STUDENT2_OF_COURSE).orElseThrow();
        deleted.setDeleted(true);
        userTestRepository.save(deleted);
        userUtilService.removeUserFromAllCourses(userTestRepository.findOneByLogin(TEST_PREFIX + "student3").orElseThrow());

        var average = assertThatDb(() -> learningPathService.getAverageProgressForCourse(course.getId())).hasBeenCalledTimes(1);
        assertThat(average).isEqualTo(new LearningPathAverageProgressDTO(course.getId(), 16.67, 3));
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testGetAverageProgressForCourse_emptyCalculation() throws Exception {
        course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        assertAverageProgress(course.getId(), HttpStatus.OK, 0.0);
        assertAverageProgress(99999L, HttpStatus.FORBIDDEN, null);
    }

    /**
     * This only tests if the end point successfully retrieves the health status. The correctness of the health status is tested in LearningPathServiceTest.
     *
     * @throws Exception the request failed
     * @see LearningPathServiceTest
     */
    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testGetHealthStatusForCourse() throws Exception {
        request.get("/api/atlas/courses/" + course.getId() + "/learning-path-health", HttpStatus.OK, LearningPathHealthDTO.class);
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetLearningPath() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        var response = request.get("/api/atlas/learning-paths/" + learningPath.getId(), HttpStatus.OK, LearningPathInformationDTO.class);

        assertThat(response).isNotNull();
        assertThat(response.id()).isEqualTo(learningPath.getId());
        assertThat(response.progress()).isEqualTo(learningPath.getProgress());
        assertThat(response.user()).isNotNull();
        assertThat(response.user().login()).isEqualTo(student.getLogin());
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetLearningPathCompetencyGraphOfOtherUser() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var otherStudent = userTestRepository.findOneByLogin(STUDENT2_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), otherStudent.getId());
        request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/competency-graph", HttpStatus.FORBIDDEN, LearningPathCompetencyGraphDTO.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void instructorViewingStudentPathSeesTheOwnersProgress() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        var instructor = userTestRepository.findOneByLogin(INSTRUCTOR_OF_COURSE).orElseThrow();
        var path = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        competencyProgressUtilService.createCompetencyProgress(competencies[0], student, 30, 1);
        competencyProgressUtilService.createCompetencyProgress(competencies[0], instructor, 100, 1);

        var graph = request.get("/api/atlas/learning-paths/" + path.getId() + "/competency-graph", HttpStatus.OK, LearningPathCompetencyGraphDTO.class);

        assertThat(graph.nodes()).filteredOn(node -> node.id().equals(competencies[0].getId().toString())).extracting(CompetencyGraphNodeDTO::value).containsExactly(50.0);
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void studentGraphIncludesPrerequisitesWithoutLoadingOtherStudentsProgress() {
        var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        var other = userTestRepository.findOneByLogin(STUDENT2_OF_COURSE).orElseThrow();
        var prerequisite = prerequisiteUtilService.createPrerequisite(course);
        competencyProgressUtilService.createCompetencyProgress(prerequisite, student, 21, 1);
        competencyProgressUtilService.createCompetencyProgress(competencies[0], other, 100, 1);

        var graph = assertThatDb(() -> learningPathService.generateLearningPathCompetencyGraph(course.getId(), student.getId())).hasBeenCalledTimes(2);
        assertThat(graph.nodes()).hasSize(6).allSatisfy(node -> {
            assertThat(node.valueType()).isEqualTo(CompetencyGraphNodeDTO.CompetencyNodeValueType.MASTERY_PROGRESS);
            assertThat(node.value()).isEqualTo(node.id().equals(prerequisite.getId().toString()) ? 50.0 : 0.0);
        });
        assertThat(graph.edges()).hasSize(4);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void instructorGraphAveragesOnlyPositiveProgressOfStudents() throws Exception {
        var first = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        var second = userTestRepository.findOneByLogin(STUDENT2_OF_COURSE).orElseThrow();
        var instructor = userTestRepository.findOneByLogin(INSTRUCTOR_OF_COURSE).orElseThrow();
        userUtilService.enrollUserInCourse(first, course, CourseRole.EDITOR);
        competencyProgressUtilService.createCompetencyProgress(competencies[0], first, 30, 0.5);
        competencyProgressUtilService.createCompetencyProgress(competencies[0], second, 45, 1);
        competencyProgressUtilService.createCompetencyProgress(competencies[0], instructor, 100, 1);
        competencyProgressUtilService.createCompetencyProgress(competencies[0], userTestRepository.findOneByLogin(TEST_PREFIX + "student3").orElseThrow(), 0, 1);
        competencyProgressUtilService.createCompetencyProgress(competencies[1], first, 100, 1);

        var graph = assertThatDb(() -> learningPathService.generateLearningPathCompetencyInstructorGraph(course.getId())).hasBeenCalledTimes(2);
        assertThat(graph.nodes()).hasSize(5).allMatch(node -> node.valueType() == CompetencyGraphNodeDTO.CompetencyNodeValueType.AVERAGE_MASTERY_PROGRESS);
        assertThat(graph.nodes()).filteredOn(node -> node.id().equals(competencies[0].getId().toString())).extracting(CompetencyGraphNodeDTO::value).containsExactly(0.5);
        assertThat(graph.nodes()).filteredOn(node -> node.id().equals(competencies[1].getId().toString())).extracting(CompetencyGraphNodeDTO::value).containsExactly(1.0);
        assertThat(graph.nodes()).filteredOn(node -> node.id().equals(competencies[2].getId().toString())).extracting(CompetencyGraphNodeDTO::value).containsExactly(0.0);
        var response = request.get("/api/atlas/courses/" + course.getId() + "/learning-path/competency-instructor-graph", HttpStatus.OK, LearningPathCompetencyGraphDTO.class);
        assertThat(response).isEqualTo(graph);
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetLearningPathCompetencyGraph() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());

        Arrays.stream(competencies).forEach(competency -> competencyProgressService.updateCompetencyProgress(competency, student));

        LearningPathCompetencyGraphDTO response = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/competency-graph", HttpStatus.OK,
                LearningPathCompetencyGraphDTO.class);

        assertThat(response).isNotNull();
        assertThat(response.nodes().stream().map(CompetencyGraphNodeDTO::id))
                .containsExactlyInAnyOrderElementsOf(Arrays.stream(competencies).map(Competency::getId).map(Object::toString).toList());
        assertThat(response.nodes()).allMatch(nodeDTO -> {
            var progress = competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(Long.parseLong(nodeDTO.id()), student.getId());
            var masteryProgress = CompetencyProgressService.calculateMasteryProgress(progress.getProgress(), progress.getConfidence(),
                    progress.getCompetency().getMasteryThreshold());
            return Objects.equals(nodeDTO.value(), Math.floor(masteryProgress * 100))
                    && Objects.equals(nodeDTO.valueType(), CompetencyGraphNodeDTO.CompetencyNodeValueType.MASTERY_PROGRESS);
        });

        Set<CompetencyRelation> relations = competencyRelationRepository.findAllWithHeadAndTailByCourseId(course.getId());
        assertThat(response.edges()).hasSameSizeAs(relations);
        assertThat(response.edges()).allMatch(relationDTO -> relations.stream().anyMatch(relation -> relation.getId() == Long.parseLong(relationDTO.id())
                && relation.getTailCompetency().getId() == Long.parseLong(relationDTO.target()) && relation.getHeadCompetency().getId() == Long.parseLong(relationDTO.source())));
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testGetLearningPathCompetencyInstructorGraph() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);

        final var response = request.get("/api/atlas/courses/" + course.getId() + "/learning-path/competency-instructor-graph", HttpStatus.OK,
                LearningPathCompetencyGraphDTO.class);

        assertThat(response.nodes()).extracting(CompetencyGraphNodeDTO::id)
                .containsExactlyInAnyOrderElementsOf(Arrays.stream(competencies).map(Competency::getId).map(Object::toString).toList());
        assertThat(response.nodes()).allSatisfy(node -> {
            assertThat(node.value()).isNotNull();
            assertThat(node.valueType()).isEqualTo(CompetencyGraphNodeDTO.CompetencyNodeValueType.AVERAGE_MASTERY_PROGRESS);
        });
        assertThat(response.edges()).hasSize(competencies.length - 1).allSatisfy(edge -> assertThat(edge.relationType()).isEqualTo(RelationType.EXTENDS));
    }

    @Test
    @WithMockUser(username = NOT_INSTRUCTOR_OF_COURSE, roles = "USER")
    void testGetLearningPathCompetencyInstructorGraphAsInstructorOfOtherCourse() throws Exception {
        request.get("/api/atlas/courses/" + course.getId() + "/learning-path/competency-instructor-graph", HttpStatus.FORBIDDEN, LearningPathCompetencyGraphDTO.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testGetLearningPathCompetencyGraphAsInstructor() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());

        final var response = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/competency-graph", HttpStatus.OK, LearningPathCompetencyGraphDTO.class);

        assertThat(response.nodes()).hasSize(competencies.length)
                .allSatisfy(node -> assertThat(node.valueType()).isEqualTo(CompetencyGraphNodeDTO.CompetencyNodeValueType.MASTERY_PROGRESS));
    }

    @Nested
    class GetLearningPath {

        @Test
        @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
        void shouldReturnExisting() throws Exception {
            course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
            final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
            final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
            final var result = request.get("/api/atlas/courses/" + course.getId() + "/learning-path/me", HttpStatus.OK, LearningPathDTO.class);
            assertThat(result).isEqualTo(LearningPathDTO.of(learningPath));
        }

        @Test
        @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
        void shouldReturnNotFoundIfNotExists() throws Exception {
            course.setLearningPathsEnabled(true);
            course = courseRepository.save(course);
            var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
            student = userTestRepository.findWithLearningPathsByIdElseThrow(student.getId());
            learningPathRepository.deleteAll(student.getLearningPaths());
            request.get("/api/atlas/courses/" + course.getId() + "/learning-path/me", HttpStatus.NOT_FOUND, LearningPathDTO.class);
        }
    }

    @Nested
    class GenerateLearningPath {

        @Test
        @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
        void shouldReturnForbiddenIfNotEnabled() throws Exception {
            request.postWithResponseBody("/api/atlas/courses/" + course.getId() + "/learning-path", null, LearningPathDTO.class, HttpStatus.BAD_REQUEST);
        }

        @Test
        @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
        void shouldReturnBadRequestIfAlreadyExists() throws Exception {
            course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
            request.postWithResponseBody("/api/atlas/courses/" + course.getId() + "/learning-path", null, LearningPathDTO.class, HttpStatus.CONFLICT);
        }

        @Test
        @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
        void shouldGenerateLearningPath() throws Exception {
            course.setLearningPathsEnabled(true);
            course = courseRepository.save(course);
            final var rawResponse = performRaw(post("/api/atlas/courses/" + course.getId() + "/learning-path"), HttpStatus.CREATED);
            final var response = request.getObjectMapper().readValue(rawResponse.getContentAsString(), LearningPathDTO.class);
            assertThat(rawResponse.getHeader(HttpHeaders.LOCATION)).isEqualTo("/api/atlas/learning-paths/" + response.id());
            assertThat(readJsonObject(rawResponse)).containsOnlyKeys("id", "startedByStudent", "progress").containsEntry("startedByStudent", false);
            assertThat(response).isNotNull();
            final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
            final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
            assertThat(learningPath).isNotNull();
        }
    }

    @Nested
    class StartLearningPath {

        @BeforeEach
        void setup() {
            course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        }

        @Test
        @WithMockUser(username = STUDENT2_OF_COURSE, roles = "USER")
        void shouldReturnForbiddenIfNotOwn() throws Exception {
            final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
            final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
            request.patch("/api/atlas/learning-paths/" + learningPath.getId() + "/start", null, HttpStatus.FORBIDDEN);
        }

        @Test
        @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
        void shouldReturnBadRequestIfAlreadyStarted() throws Exception {
            final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
            final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
            learningPath.setStartedByStudent(true);
            learningPathRepository.save(learningPath);
            request.patch("/api/atlas/learning-paths/" + learningPath.getId() + "/start", null, HttpStatus.CONFLICT);
        }

        @Test
        @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
        void shouldStartLearningPath() throws Exception {
            final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
            final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
            queryInterceptor.startQueryCount();
            final var response = performRaw(patch("/api/atlas/learning-paths/" + learningPath.getId() + "/start"), HttpStatus.NO_CONTENT);
            assertThat(response.getContentAsString()).as("start has no response body").isEmpty();
            final var updatedLearningPath = learningPathRepository.findByIdElseThrow(learningPath.getId());
            assertThat(updatedLearningPath.isStartedByStudent()).isTrue();
            assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.startsWith("update learning_path ")).singleElement().asString().contains("started_by_student")
                    .doesNotContain("progress");
        }

        @Test
        @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
        void progressRefreshWritesOnlyProgressSoItCannotUndoAConcurrentStart() {
            var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
            var path = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
            path.setProgress(70);
            learningPathRepository.save(path);

            queryInterceptor.startQueryCount();
            learningPathRepository.refreshProgress(course.getId(), Set.of(student.getId()));

            assertThat(learningPathRepository.findByIdElseThrow(path.getId()).getProgress()).isZero();
            assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.startsWith("update learning_path ")).singleElement().asString().contains("progress")
                    .doesNotContain("started_by_student");
        }
    }

    @Test
    @WithMockUser(username = STUDENT2_OF_COURSE, roles = "USER")
    void testGetCompetencyProgressForLearningPathByOtherStudent() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/competency-progress", HttpStatus.FORBIDDEN, Set.class);
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetCompetencyProgressForLearningPathByOwner() throws Exception {
        testGetCompetencyProgressForLearningPath();
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_OF_COURSE, roles = "USER")
    void testGetCompetencyProgressForLearningPathByInstructor() throws Exception {
        testGetCompetencyProgressForLearningPath();
    }

    @Test
    void recommendationEdgesIncludeIncomingMatchesButExcludeIncomingPrerequisites() {
        var match = new CompetencyRelation();
        match.setTailCompetency(competencies[4]);
        match.setHeadCompetency(competencies[1]);
        match.setType(RelationType.MATCHES);
        competencyRelationRepository.save(match);

        var edges = competencyRelationRepository.findForRecommendations(Set.of(competencies[1].getId()));
        assertThat(edges).extracting(CompetencyRelationDTO::tailCompetencyId).containsExactlyInAnyOrder(competencies[1].getId(), competencies[4].getId());
        assertThat(edges).extracting(CompetencyRelationDTO::relationType).containsExactlyInAnyOrder(RelationType.EXTENDS, RelationType.MATCHES);
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetLearningPathNavigation() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.getUserWithAuthorities(STUDENT1_OF_COURSE);
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());

        competencyProgressService.updateProgressByLearningObjectSync(textUnit, Set.of(student));

        final var result = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/navigation", HttpStatus.OK, LearningPathNavigationDTO.class);

        verifyNavigationResult(result, textUnit, textExercise, null);
        assertThat(result.progress()).isEqualTo(20);
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetLearningPathNavigationWithGradedAndPracticeParticipation() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.getUserWithAuthorities(STUDENT1_OF_COURSE);
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());

        participationUtilService.createAndSaveParticipationForExercise(textExercise, STUDENT1_OF_COURSE);
        participationUtilService.createAndSavePracticeParticipationForExercise(textExercise, STUDENT1_OF_COURSE);

        competencyProgressService.updateProgressByLearningObjectSync(textUnit, Set.of(student));

        queryInterceptor.startQueryCount();
        final var result = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/navigation", HttpStatus.OK, LearningPathNavigationDTO.class);

        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from jhi_user ") || sql.contains(" from lecture ") || sql.contains(" from course "));
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains("competency_exercise") && sql.contains("competency_lecture_unit"));
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" competency_exercise ")).hasSize(1);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from competency_lecture_unit ")).hasSize(1);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains("competency_relation") || sql.contains("transitive_closure")).hasSize(1);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" competency_user ")).hasSize(1);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" lecture_unit_user ")).hasSize(1);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from course_learner_profile ")).singleElement()
                .satisfies(sql -> assertThat(sql).contains("aim_for_grade_or_bonus", "time_investment", "repetition_intensity").doesNotContain(" join course "));
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from learner_profile "));
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from participation ") && sql.contains("initialization_date"));
        verifyNavigationResult(result, textUnit, textExercise, null);
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetLearningPathNavigationForAllPreferences() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.getUserWithAuthorities(STUDENT1_OF_COURSE);
        createAndLinkTextUnit(lecture, student, competencies[2], false);
        createAndLinkTextExercise(competencies[3], false);
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());

        // Every combination of the three preferences from 0 to 5. The request only reads, so all combinations share one course.
        for (int combination = 0; combination < 6 * 6 * 6; combination++) {
            int aimForGradeOrBonus = combination / 36;
            int timeInvestment = combination / 6 % 6;
            int repetitionIntensity = combination % 6;
            CourseLearnerProfile learnerProfile = courseLearnerProfileRepository.findByUserIdAndCourseId(student.getId(), course.getId()).orElseThrow();
            learnerProfile.setAimForGradeOrBonus(aimForGradeOrBonus);
            learnerProfile.setTimeInvestment(timeInvestment);
            learnerProfile.setRepetitionIntensity(repetitionIntensity);
            courseLearnerProfileRepository.save(learnerProfile);

            final var result = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/navigation", HttpStatus.OK, LearningPathNavigationDTO.class);

            assertThat(result).as("aimForGradeOrBonus = %d, timeInvestment = %d, repetitionIntensity = %d", aimForGradeOrBonus, timeInvestment, repetitionIntensity)
                    .satisfies(navigation -> {
                        assertThat(navigation.predecessorLearningObject()).isNotNull();
                        assertThat(navigation.currentLearningObject()).isNotNull();
                        assertThat(navigation.successorLearningObject()).isNotNull();

                        assertThat(navigation.predecessorLearningObject().completed()).isTrue();
                        assertThat(navigation.currentLearningObject().completed()).isFalse();
                        assertThat(navigation.successorLearningObject().completed()).isFalse();
                    });
        }
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetLearningPathNavigationEmptyCompetencies() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());

        textExercise.setCompetencyLinks(Set.of());
        textExercise = exerciseRepository.save(textExercise);

        TextUnit secondTextUnit = createAndLinkTextUnit(lecture, student, competencies[2], false);
        TextUnit thirdTextUnit = createAndLinkTextUnit(lecture, student, competencies[4], false);

        var result = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/navigation", HttpStatus.OK, LearningPathNavigationDTO.class);
        verifyNavigationResult(result, textUnit, secondTextUnit, thirdTextUnit);

        lectureUnitService.setLectureUnitCompletion(secondTextUnit.getId(), student.getId(), true);
        result = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/navigation", HttpStatus.OK, LearningPathNavigationDTO.class);
        verifyNavigationResult(result, secondTextUnit, thirdTextUnit, null);

        lectureUnitService.setLectureUnitCompletion(thirdTextUnit.getId(), student.getId(), true);
        result = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/navigation", HttpStatus.OK, LearningPathNavigationDTO.class);
        verifyNavigationResult(result, thirdTextUnit, null, null);
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetLearningPathNavigationWithAllCompetenciesMastered() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        textExercise.setCompetencyLinks(Set.of());
        textExercise = exerciseRepository.save(textExercise);
        for (Competency competency : competencies) {
            competencyProgressUtilService.createCompetencyProgress(competency, student, 100, 1);
        }

        final var finished = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/navigation", HttpStatus.OK, LearningPathNavigationDTO.class);
        verifyNavigationResult(finished, textUnit, null, null);

        // A finished path still lets the student open its items again
        final var recap = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/relative-navigation?learningObjectId=" + textUnit.getId() + "&learningObjectType="
                + LearningPathNavigationObjectDTO.LearningObjectType.LECTURE + "&competencyId=" + competencies[0].getId(), HttpStatus.OK, LearningPathNavigationDTO.class);
        verifyNavigationResult(recap, null, textUnit, null);
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetLearningPathNavigationMultipleLearningObjects() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());

        TextUnit secondTextUnit = createAndLinkTextUnit(lecture, student, competencies[0], false);
        TextUnit thirdTextUnit = createAndLinkTextUnit(lecture, student, competencies[0], false);

        var result = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/navigation", HttpStatus.OK, LearningPathNavigationDTO.class);
        verifyNavigationResult(result, List.of(textUnit), List.of(secondTextUnit, thirdTextUnit), List.of(secondTextUnit, thirdTextUnit));
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetLearningPathNavigationDoesNotLeakUnreleasedLearningObjects() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());

        textExercise.setCompetencyLinks(Set.of());
        textExercise = exerciseRepository.save(textExercise);

        TextUnit secondTextUnit = createAndLinkTextUnit(lecture, student, competencies[1], false);
        secondTextUnit.setReleaseDate(ZonedDateTime.now().plusDays(1));
        lectureUnitRepository.save(secondTextUnit);
        TextUnit thirdTextUnit = createAndLinkTextUnit(lecture, student, competencies[2], false);
        TextUnit fourthTextUnit = createAndLinkTextUnit(lecture, student, competencies[3], false);
        fourthTextUnit.setReleaseDate(ZonedDateTime.now().plusDays(1));
        lectureUnitRepository.save(fourthTextUnit);
        TextUnit fifthTextUnit = createAndLinkTextUnit(lecture, student, competencies[4], false);

        var result = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/navigation", HttpStatus.OK, LearningPathNavigationDTO.class);
        verifyNavigationResult(result, textUnit, thirdTextUnit, fifthTextUnit);
    }

    private LearningPathNavigationObjectDTO.LearningObjectType getLearningObjectType(LearningObject learningObject) {
        return switch (learningObject) {
            case LectureUnit ignored -> LearningPathNavigationObjectDTO.LearningObjectType.LECTURE;
            case Exercise ignored -> LearningPathNavigationObjectDTO.LearningObjectType.EXERCISE;
            default -> throw new IllegalArgumentException("Learning object must be either LectureUnit or Exercise");
        };
    }

    private void verifyNavigationResult(LearningPathNavigationDTO result, LearningObject expectedPredecessor, LearningObject expectedCurrent, LearningObject expectedSuccessor) {
        verifyNavigationObjectResult(expectedPredecessor, result.predecessorLearningObject());
        verifyNavigationObjectResult(expectedCurrent, result.currentLearningObject());
        verifyNavigationObjectResult(expectedSuccessor, result.successorLearningObject());
    }

    private void verifyNavigationObjectResult(LearningObject expectedObject, LearningPathNavigationObjectDTO actualObject) {
        if (expectedObject == null) {
            assertThat(actualObject).isNull();
        }
        else {
            assertThat(actualObject).isNotNull();
            assertThat(actualObject.type()).isEqualTo(getLearningObjectType(expectedObject));
            assertThat(actualObject.id()).isEqualTo(expectedObject.getId());
        }
    }

    private void verifyNavigationResult(LearningPathNavigationDTO result, List<LearningObject> expectedPredecessors, List<LearningObject> expectedCurrents,
            List<LearningObject> expectedSuccessors) {
        verifyNavigationObjectResult(expectedPredecessors, result.predecessorLearningObject());
        verifyNavigationObjectResult(expectedCurrents, result.currentLearningObject());
        verifyNavigationObjectResult(expectedSuccessors, result.successorLearningObject());
    }

    private void verifyNavigationObjectResult(List<LearningObject> expectedObjects, LearningPathNavigationObjectDTO actualObject) {
        if (expectedObjects.isEmpty()) {
            assertThat(actualObject).isNull();
        }
        else {
            assertThat(actualObject).isNotNull();
            assertThat(expectedObjects).anyMatch(expectedObject -> actualObject.type() == getLearningObjectType(expectedObject));
            assertThat(expectedObjects).anyMatch(expectedObject -> actualObject.id() == expectedObject.getId());
        }
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetRelativeLearningPathNavigation() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        final var result = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/relative-navigation?learningObjectId=" + textUnit.getId() + "&learningObjectType="
                + LearningPathNavigationObjectDTO.LearningObjectType.LECTURE + "&competencyId=" + competencies[0].getId(), HttpStatus.OK, LearningPathNavigationDTO.class);

        verifyNavigationResult(result, null, textUnit, textExercise);

        assertThat(result.progress()).isEqualTo(learningPath.getProgress());
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetRelativeLearningPathNavigationFromMasteredCompetency() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        competencyProgressUtilService.createCompetencyProgress(competencies[0], student, 100, 1);

        final var result = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/relative-navigation?learningObjectId=" + textUnit.getId() + "&learningObjectType="
                + LearningPathNavigationObjectDTO.LearningObjectType.LECTURE + "&competencyId=" + competencies[0].getId(), HttpStatus.OK, LearningPathNavigationDTO.class);

        verifyNavigationResult(result, null, textUnit, textExercise);
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetRelativeLearningPathNavigationForCompetencyOfAnotherCourse_badRequest() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        final var otherCompetency = competencyUtilService.createCompetency(courseUtilService.createEnrolledCourse(TEST_PREFIX));

        request.get(
                "/api/atlas/learning-paths/" + learningPath.getId() + "/relative-navigation?learningObjectId=" + textUnit.getId() + "&learningObjectType="
                        + LearningPathNavigationObjectDTO.LearningObjectType.LECTURE + "&competencyId=" + otherCompetency.getId(),
                HttpStatus.BAD_REQUEST, LearningPathNavigationDTO.class);
    }

    private static Stream<Arguments> relativeNavigationRepeatedTestProvider() {
        // null: the parameter is not sent, so the server uses its default (false)
        return Stream.of(Arguments.of((Boolean) null, false), Arguments.of(false, false), Arguments.of(true, true));
    }

    @ParameterizedTest(name = "repeatedTest={0}")
    @MethodSource("relativeNavigationRepeatedTestProvider")
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetRelativeLearningPathNavigationForExercise(Boolean repeatedTest, boolean expectedRepeatedTest) throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        final var params = new LinkedMultiValueMap<String, String>();
        params.add("learningObjectId", String.valueOf(textExercise.getId()));
        params.add("learningObjectType", LearningPathNavigationObjectDTO.LearningObjectType.EXERCISE.name());
        params.add("competencyId", String.valueOf(competencies[1].getId()));
        if (repeatedTest != null) {
            params.add("repeatedTest", repeatedTest.toString());
        }

        final var result = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/relative-navigation", HttpStatus.OK, LearningPathNavigationDTO.class, params);

        assertThat(result.currentLearningObject()).isNotNull();
        assertThat(result.currentLearningObject().id()).isEqualTo(textExercise.getId());
        assertThat(result.currentLearningObject().type()).isEqualTo(LearningPathNavigationObjectDTO.LearningObjectType.EXERCISE);
        assertThat(result.currentLearningObject().competencyId()).isEqualTo(competencies[1].getId());
        assertThat(result.currentLearningObject().repeatedTest()).isEqualTo(expectedRepeatedTest);
    }

    @Test
    @WithMockUser(username = STUDENT2_OF_COURSE, roles = "USER")
    void testGetLearningPathNavigationForOtherStudent() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/navigation", HttpStatus.FORBIDDEN, LearningPathNavigationDTO.class);
    }

    @ParameterizedTest
    @CsvSource({ "75, false", "80, true" })
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testNavigationOverviewWithRatedExercise(int score, boolean completed) throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        var participation = participationUtilService.createAndSaveParticipationForExercise(textExercise, STUDENT1_OF_COURSE);
        participationUtilService.createSubmissionAndResult(participation, score, true);

        queryInterceptor.startQueryCount();
        var overview = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/navigation-overview", HttpStatus.OK, LearningPathNavigationOverviewDTO.class);

        assertThat(overview.learningObjects())
                .anyMatch(item -> item.type() == LearningPathNavigationObjectDTO.LearningObjectType.EXERCISE && item.id() == textExercise.getId() && item.completed() == completed);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from course "));
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetLearningPathNavigationOverview() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        final var result = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/navigation-overview", HttpStatus.OK, LearningPathNavigationOverviewDTO.class);

        // TODO: currently learning objects connected to more than one competency are provided twice in the learning path
        // TODO: this is not a problem for the navigation overview as the duplicates are filtered out

        assertThat(result.learningObjects()).hasSize(2);
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetLearningPathNavigationOverviewDoesNotCreateMissingCourseLearnerProfile() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        courseLearnerProfileRepository.deleteAllByCourseId(course.getId());

        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());

        final var result = request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/navigation-overview", HttpStatus.OK, LearningPathNavigationOverviewDTO.class);

        assertThat(result.learningObjects()).hasSize(2);
        assertThat(courseLearnerProfileRepository.findByUserIdAndCourseId(student.getId(), course.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = NOT_STUDENT_OF_COURSE, roles = "USER")
    void testGetLearningPathNavigationOverviewForOtherStudent() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        request.get("/api/atlas/learning-paths/" + learningPath.getId() + "/navigation-overview", HttpStatus.FORBIDDEN, LearningPathNavigationOverviewDTO.class);
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetCompetencyOrderForLearningPath() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        final var result = request.getList("/api/atlas/learning-paths/" + learningPath.getId() + "/competencies", HttpStatus.OK, CompetencyNameDTO.class);
        assertThat(result).containsExactlyElementsOf(Arrays.stream(competencies).map(competency -> new CompetencyNameDTO(competency.getId(), competency.getTitle(), 0)).toList());
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetLearningObjectsForCompetencyOfAnotherCourse_badRequest() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        final var otherCompetency = competencyUtilService.createCompetency(courseUtilService.createEnrolledCourse(TEST_PREFIX));

        request.getList("/api/atlas/learning-paths/" + learningPath.getId() + "/competencies/" + otherCompetency.getId() + "/learning-objects", HttpStatus.BAD_REQUEST,
                LearningPathNavigationObjectDTO.class);
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetLearningObjectsForCompetency() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        var result = request.getList("/api/atlas/learning-paths/" + learningPath.getId() + "/competencies/" + competencies[0].getId() + "/learning-objects", HttpStatus.OK,
                LearningPathNavigationObjectDTO.class);

        assertThat(result).containsExactly(navigationObject(textUnit, false, true, competencies[0].getId()));

        result = request.getList("/api/atlas/learning-paths/" + learningPath.getId() + "/competencies/" + competencies[1].getId() + "/learning-objects", HttpStatus.OK,
                LearningPathNavigationObjectDTO.class);

        assertThat(result).containsExactly(navigationObject(textExercise, false, false, competencies[1].getId()));
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void testGetLearningObjectsForCompetencyMultipleObjects() throws Exception {
        assertLearningObjectOrder();
    }

    @ParameterizedTest
    @CsvSource({ "100, 0, 0, Easy;Easy bonus;Without difficulty;Hard", "100, 5, 0.6, Easy bonus;Easy;Hard", "80, 0, 0.6, Easy;Hard", "80, 3, 0.6, Easy bonus;Hard",
            "80, 5, 0.6, Easy bonus;Easy;Hard", "60, 0, 0.9, Easy;Hard", "60, 5, 0.9, Easy bonus;Easy;Hard", "20, 4, 0.6, ''" })
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void learningObjectsOfACompetency_startWithTheCompletedOnesAndContainTheExercisesNeededToMasterIt(int masteryThreshold, int aimForGradeOrBonus, double confidence,
            String expectedExercises) throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        var competency = competencyUtilService.updateMasteryThreshold(competencies[4], masteryThreshold);
        var profile = courseLearnerProfileRepository.findByUserIdAndCourseId(student.getId(), course.getId()).orElseThrow();
        profile.setAimForGradeOrBonus(aimForGradeOrBonus);
        courseLearnerProfileRepository.save(profile);
        competencyProgressUtilService.createCompetencyProgress(competencies[3], student, 40, 0.8);
        if (confidence > 0) {
            competencyProgressUtilService.createCompetencyProgress(competency, student, 10, confidence);
        }
        var completedUnit = createAndLinkTextUnit(lecture, student, competency, true);
        var completedExercise = createAndLinkTextExercise(competency, true);
        var easy = createLinkedExercise(competency, "Easy", DifficultyLevel.EASY, IncludedInOverallScore.INCLUDED_COMPLETELY, 1);
        createLinkedExercise(competency, "Easy bonus", DifficultyLevel.EASY, IncludedInOverallScore.INCLUDED_AS_BONUS, 0.5);
        createLinkedExercise(competency, "Without difficulty", null, IncludedInOverallScore.NOT_INCLUDED, 0.5);
        createLinkedExercise(competency, "Hard", DifficultyLevel.HARD, IncludedInOverallScore.INCLUDED_COMPLETELY, 0.5);
        var unreleasedUnit = lectureUtilService.createTextUnit(lecture);
        unreleasedUnit.setReleaseDate(future(3));
        unreleasedUnit = textUnitRepository.save(unreleasedUnit);
        competencyLectureUnitLinkRepository.save(new CompetencyLectureUnitLink(competency, unreleasedUnit, 0.5));
        var exerciseUnit = lectureUtilService.createExerciseUnit(easy, lecture);
        competencyLectureUnitLinkRepository.save(new CompetencyLectureUnitLink(competency, exerciseUnit, 1));
        String learningPathUrl = "/api/atlas/learning-paths/" + learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId()).getId();

        var learningObjects = request.getList(learningPathUrl + "/competencies/" + competency.getId() + "/learning-objects", HttpStatus.OK, LearningPathNavigationObjectDTO.class);

        long competencyId = competency.getId();
        // a unit without a name on the wire is not released yet
        assertThat(learningObjects).startsWith(navigationObject(completedUnit, false, true, competencyId), navigationObject(completedExercise, false, true, competencyId),
                new LearningPathNavigationObjectDTO(exerciseUnit.getId(), false, "Easy", competencyId, LearningPathNavigationObjectDTO.LearningObjectType.LECTURE, false, false),
                new LearningPathNavigationObjectDTO(unreleasedUnit.getId(), false, null, competencyId, LearningPathNavigationObjectDTO.LearningObjectType.LECTURE, false, true));
        assertThat(learningObjects.stream().skip(4).map(LearningPathNavigationObjectDTO::name).collect(Collectors.joining(";"))).isEqualTo(expectedExercises);
        assertThat(learningObjects.stream().skip(4)).allMatch(object -> object.type() == LearningPathNavigationObjectDTO.LearningObjectType.EXERCISE && !object.completed());
    }

    @Test
    @WithMockUser(username = STUDENT1_OF_COURSE, roles = "USER")
    void learningObjectsOfACompetency_withoutStoredPreferences_haveTheSameOrderAsInTheNavigation() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        var competency = competencyUtilService.updateMasteryThreshold(competencies[4], 80);
        courseLearnerProfileRepository.delete(courseLearnerProfileRepository.findByUserIdAndCourseId(student.getId(), course.getId()).orElseThrow());
        competencyProgressUtilService.createCompetencyProgress(competency, student, 10, 0.6);
        createLinkedExercise(competency, "Easy", DifficultyLevel.EASY, IncludedInOverallScore.INCLUDED_COMPLETELY, 1);
        createLinkedExercise(competency, "Easy bonus", DifficultyLevel.EASY, IncludedInOverallScore.INCLUDED_AS_BONUS, 0.5);
        createLinkedExercise(competency, "Hard", DifficultyLevel.HARD, IncludedInOverallScore.INCLUDED_COMPLETELY, 0.5);
        String url = "/api/atlas/learning-paths/" + learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId()).getId();

        var navigation = request.get(url + "/navigation-overview", HttpStatus.OK, LearningPathNavigationOverviewDTO.class).learningObjects().stream()
                .filter(object -> object.competencyId() == competency.getId()).map(LearningPathNavigationObjectDTO::name).toList();
        var expandedCompetency = request.getList(url + "/competencies/" + competency.getId() + "/learning-objects", HttpStatus.OK, LearningPathNavigationObjectDTO.class).stream()
                .map(LearningPathNavigationObjectDTO::name).toList();

        assertThat(navigation).contains("Easy bonus", "Hard");
        assertThat(expandedCompetency).isEqualTo(navigation);
        assertThat(courseLearnerProfileRepository.findByUserIdAndCourseId(student.getId(), course.getId())).as("reading stores nothing").isEmpty();
    }

    private TextExercise createLinkedExercise(Competency competency, String title, @Nullable DifficultyLevel difficulty, IncludedInOverallScore includedInOverallScore,
            double weight) {
        var exercise = textExerciseUtilService.createIndividualTextExercise(course, past(1), future(1), future(2));
        exercise.setTitle(title);
        exercise.setDifficulty(difficulty);
        exercise.setIncludedInOverallScore(includedInOverallScore);
        exercise = (TextExercise) exerciseRepository.save(exercise);
        competencyExerciseLinkRepository.save(new CompetencyExerciseLink(competency, exercise, weight));
        return exercise;
    }

    private void assertLearningObjectOrder() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());

        List<LearningObject> completedLectureUnits = List.of(createAndLinkTextUnit(lecture, student, competencies[4], true),
                createAndLinkTextUnit(lecture, student, competencies[4], true));
        List<LearningObject> finishedExercises = List.of(createAndLinkTextExercise(competencies[4], true), createAndLinkTextExercise(competencies[4], true),
                createAndLinkTextExercise(competencies[4], true));

        List<LearningObject> uncompletedLectureUnits = List.of(createAndLinkTextUnit(lecture, student, competencies[4], false));
        List<LearningObject> unfinishedExercises = List.of(createAndLinkTextExercise(competencies[4], false), createAndLinkTextExercise(competencies[4], false));

        int a = completedLectureUnits.size();
        int b = completedLectureUnits.size() + finishedExercises.size();
        int c = completedLectureUnits.size() + finishedExercises.size() + uncompletedLectureUnits.size();
        int d = completedLectureUnits.size() + finishedExercises.size() + uncompletedLectureUnits.size() + unfinishedExercises.size();

        queryInterceptor.startQueryCount();
        var result = request.getList("/api/atlas/learning-paths/" + learningPath.getId() + "/competencies/" + competencies[4].getId() + "/learning-objects", HttpStatus.OK,
                LearningPathNavigationObjectDTO.class);

        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains("participant_score")).filteredOn(sql -> sql.contains("join result ")).hasSize(1);
        assertThat(result).hasSize(d);
        assertThat(result.subList(0, a)).containsExactlyInAnyOrderElementsOf(
                completedLectureUnits.stream().map(learningObject -> navigationObject(learningObject, false, true, competencies[4].getId())).toList());
        assertThat(result.subList(a, b)).containsExactlyInAnyOrderElementsOf(
                finishedExercises.stream().map(learningObject -> navigationObject(learningObject, false, true, competencies[4].getId())).toList());
        assertThat(result.subList(b, c)).containsExactlyInAnyOrderElementsOf(
                uncompletedLectureUnits.stream().map(learningObject -> navigationObject(learningObject, false, false, competencies[4].getId())).toList());
        assertThat(result.subList(c, d)).containsExactlyInAnyOrderElementsOf(
                unfinishedExercises.stream().map(learningObject -> navigationObject(learningObject, false, false, competencies[4].getId())).toList());
    }

    void testGetCompetencyProgressForLearningPath() throws Exception {
        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
        final var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
        final var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        queryInterceptor.startQueryCount();
        final var result = request.getList("/api/atlas/learning-paths/" + learningPath.getId() + "/competency-progress", HttpStatus.OK, CompetencyProgressForLearningPathDTO.class);
        assertThat(result).hasSize(5);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.startsWith("update ") || sql.startsWith("insert ") || sql.contains("join result "));
        assertThat(result).filteredOn(row -> row.competencyId() == competencies[1].getId()).singleElement().satisfies(row -> assertThat(row.progress()).isZero());
        assertThat(result).filteredOn(row -> row.competencyId() == competencies[2].getId()).singleElement().satisfies(row -> assertThat(row.progress()).isEqualTo(100));
        assertThat(learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId()).getProgress()).isEqualTo(learningPath.getProgress());
    }

    private TextExercise createAndLinkTextExercise(Competency competency, boolean withAssessment) {
        TextExercise textExercise = textExerciseUtilService.createIndividualTextExercise(course, past(1), future(1), future(2));
        Set<GradingCriterion> gradingCriteria = exerciseUtilService.addGradingInstructionsToExercise(textExercise);
        gradingCriterionRepository.saveAll(gradingCriteria);
        if (withAssessment) {
            var student = userTestRepository.findOneByLogin(STUDENT1_OF_COURSE).orElseThrow();
            var participation = participationUtilService.createAndSaveParticipationForExercise(textExercise, student.getLogin());
            participationUtilService.createSubmissionAndResult(participation, 100, true);
        }
        competencyUtilService.linkExerciseToCompetency(competency, textExercise);

        return textExercise;
    }

    private TextUnit createAndLinkTextUnit(Lecture lecture, User student, Competency competency, boolean completed) {
        TextUnit textUnit = lectureUtilService.createTextUnit(lecture);
        textUnit = (TextUnit) competencyUtilService.linkLectureUnitToCompetency(competency, textUnit);

        if (completed) {
            lectureUnitService.setLectureUnitCompletion(textUnit.getId(), student.getId(), true);
        }

        return textUnit;
    }
}
