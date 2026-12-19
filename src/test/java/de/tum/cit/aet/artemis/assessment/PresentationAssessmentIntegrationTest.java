package de.tum.cit.aet.artemis.assessment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.assessment.domain.PresentationAssessment;
import de.tum.cit.aet.artemis.assessment.domain.PresentationAssessmentInstance;
import de.tum.cit.aet.artemis.assessment.domain.PresentationAssessmentMode;
import de.tum.cit.aet.artemis.assessment.domain.PresentationGradingMethod;
import de.tum.cit.aet.artemis.assessment.dto.PresentationAssessmentDTO;
import de.tum.cit.aet.artemis.assessment.dto.PresentationAssessmentInstanceDTO;
import de.tum.cit.aet.artemis.assessment.dto.PresentationAssessmentInstanceRequestDTO;
import de.tum.cit.aet.artemis.assessment.dto.PresentationAssessmentInstancesBatchCreateDTO;
import de.tum.cit.aet.artemis.assessment.dto.PresentationAssessmentStatisticsDTO;
import de.tum.cit.aet.artemis.assessment.dto.PresentationAssessmentStudentRowDTO;
import de.tum.cit.aet.artemis.assessment.dto.StudentPresentationAssessmentDTO;
import de.tum.cit.aet.artemis.assessment.dto.UserNameAndLoginDTO;
import de.tum.cit.aet.artemis.assessment.repository.PresentationAssessmentInstanceRepository;
import de.tum.cit.aet.artemis.assessment.repository.PresentationAssessmentRepository;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseAvailableTabsDTO;
import de.tum.cit.aet.artemis.course.dto.CourseManagementDTO;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.util.AsyncDeletionTestUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class PresentationAssessmentIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "presentationassessment";

    private static final String BASE_URL = "/api/assessment/courses/";

    private static final ZonedDateTime FIXED_DATE = ZonedDateTime.parse("2026-07-31T13:26:00+02:00");

    @Autowired
    private AsyncDeletionTestUtilService asyncDeletionTestUtilService;

    @Autowired
    private PresentationAssessmentRepository presentationAssessmentRepository;

    @Autowired
    private PresentationAssessmentInstanceRepository presentationAssessmentInstanceRepository;

    @Autowired
    private CourseTestRepository courseRepository;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private FeatureToggleService featureToggleService;

    @Autowired
    private UserTestRepository searchUserRepository;

    private Course course;

    private Course otherCourse;

    private PresentationAssessment presentationAssessment;

    @BeforeEach
    void initTestCase() {
        featureToggleService.enableFeature(Feature.PresentationAssessments);
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 1, 1);
        course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        otherCourse = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        courseUtilService.setPresentationAssessmentsEnabled(course, true);
        courseUtilService.setPresentationAssessmentsEnabled(otherCourse, true);

        presentationAssessment = new PresentationAssessment();
        presentationAssessment.setCourse(course);
        presentationAssessment.setTitle("Initial presentation");
        presentationAssessment.setDescription("Initial description");
        presentationAssessment.setGradingMethod(PresentationGradingMethod.SCORE);
        presentationAssessment.setMaxPoints(20.0);
        presentationAssessment = presentationAssessmentRepository.save(presentationAssessment);
    }

    @AfterEach
    void resetPresentationAssessmentFeature() {
        featureToggleService.disableFeature(Feature.PresentationAssessments);
    }

    @Test
    void studentSearch_shouldMatchCaseInsensitiveLoginPrefixesWithConsistentCounts() {
        var pageable = PageRequest.of(0, 10);
        var roles = Set.of(CourseRole.STUDENT);
        long firstStudentId = userUtilService.getUserByLogin(TEST_PREFIX + "student1").getId();
        long secondStudentId = userUtilService.getUserByLogin(TEST_PREFIX + "student2").getId();
        String prefix = "PRESENTATIONASSESSMENTstudent";

        assertThat(searchUserRepository.findUserIdsByLoginOrNameInCourseWithRoles(prefix, course.getId(), roles, pageable)).containsExactlyInAnyOrder(firstStudentId,
                secondStudentId);
        assertThat(searchUserRepository.countUsersByLoginOrNameInCourseWithRoles(prefix, course.getId(), roles)).isEqualTo(2);
        assertThat(searchUserRepository.findUserIdsByLoginOrNameInCourseWithRolesNotUserId(prefix, course.getId(), roles, firstStudentId, pageable))
                .containsExactly(secondStudentId);
        assertThat(searchUserRepository.countUsersByLoginOrNameInCourseWithRolesNotUserId(prefix, course.getId(), roles, firstStudentId)).isEqualTo(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createPresentationAssessment_shouldCreatePresentationAssessment() throws Exception {
        PresentationAssessmentDTO dto = new PresentationAssessmentDTO(null, "Final presentation", "Course-level presentation assessment", PresentationGradingMethod.SCORE, 30.125,
                null, null, null);

        PresentationAssessmentDTO result = request.postWithResponseBody(getBaseUrl(course), dto, PresentationAssessmentDTO.class, HttpStatus.CREATED);

        assertThat(result.id()).isNotNull();
        assertThat(result.title()).isEqualTo(dto.title());
        assertThat(result.description()).isEqualTo(dto.description());
        assertThat(result.maxPoints()).isEqualTo(dto.maxPoints());
        assertThat(result.courseId()).isEqualTo(course.getId());
        assertThat(presentationAssessmentRepository.findOneByIdAndCourseId(result.id(), course.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createPresentationAssessment_withCourseExercise_shouldLinkExercise() throws Exception {
        var exercise = textExerciseUtilService.createIndividualTextExercise(course, FIXED_DATE.minusDays(1), FIXED_DATE.plusDays(7), FIXED_DATE.plusDays(14));
        PresentationAssessmentDTO dto = new PresentationAssessmentDTO(null, "Exercise presentation", "Presentation for an exercise", PresentationGradingMethod.SCORE, 30.0,
                course.getId(), exercise.getId(), null);

        PresentationAssessmentDTO result = request.postWithResponseBody(getBaseUrl(course), dto, PresentationAssessmentDTO.class, HttpStatus.CREATED);

        assertThat(result.exerciseId()).isEqualTo(exercise.getId());
        assertThat(result.exerciseTitle()).isEqualTo(exercise.getTitle());
        PresentationAssessment storedAssessment = presentationAssessmentRepository.findOneByIdAndCourseId(result.id(), course.getId()).orElseThrow();
        assertThat(storedAssessment.getExercise().getId()).isEqualTo(exercise.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void createPresentationAssessment_asStudent_shouldReturnForbidden() throws Exception {
        PresentationAssessmentDTO dto = new PresentationAssessmentDTO(null, "Final presentation", "Course-level presentation assessment", PresentationGradingMethod.SCORE, 30.0,
                null, null, null);

        request.postWithResponseBody(getBaseUrl(course), dto, PresentationAssessmentDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createPresentationAssessment_withInvalidRequestData_shouldReturnBadRequest() throws Exception {
        request.postWithResponseBody(getBaseUrl(course),
                new PresentationAssessmentDTO(null, " ", "Course-level presentation assessment", PresentationGradingMethod.SCORE, 30.0, null, null, null),
                PresentationAssessmentDTO.class, HttpStatus.BAD_REQUEST);
        request.postWithResponseBody(getBaseUrl(course),
                new PresentationAssessmentDTO(null, "Final presentation", "Course-level presentation assessment", PresentationGradingMethod.SCORE, 0.0, null, null, null),
                PresentationAssessmentDTO.class, HttpStatus.BAD_REQUEST);
        request.postWithResponseBody(getBaseUrl(course), new PresentationAssessmentDTO(null, "Final presentation", "Course-level presentation assessment",
                PresentationGradingMethod.SCORE, 30.0, otherCourse.getId(), null, null), PresentationAssessmentDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createPresentationAssessment_withExerciseOfAnotherCourse_shouldReturnBadRequest() throws Exception {
        var otherCourseExercise = textExerciseUtilService.createIndividualTextExercise(otherCourse, FIXED_DATE.minusDays(1), FIXED_DATE.plusDays(7), FIXED_DATE.plusDays(14));
        long assessmentsBeforeRequest = presentationAssessmentRepository.count();
        PresentationAssessmentDTO dto = new PresentationAssessmentDTO(null, "Exercise presentation", null, PresentationGradingMethod.SCORE, 30.0, course.getId(),
                otherCourseExercise.getId(), null);

        request.postWithResponseBody(getBaseUrl(course), dto, PresentationAssessmentDTO.class, HttpStatus.BAD_REQUEST);

        assertThat(presentationAssessmentRepository.count()).isEqualTo(assessmentsBeforeRequest);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createPresentationAssessment_withExamExercise_shouldReturnBadRequest() throws Exception {
        Exam exam = examUtilService.addExamWithExerciseGroup(course, true);
        var examExercise = textExerciseUtilService.createTextExerciseForExam(exam.getExerciseGroups().getFirst());
        long assessmentsBeforeRequest = presentationAssessmentRepository.count();
        PresentationAssessmentDTO dto = new PresentationAssessmentDTO(null, "Exam presentation", null, PresentationGradingMethod.SCORE, 30.0, course.getId(), examExercise.getId(),
                null);

        request.postWithResponseBody(getBaseUrl(course), dto, PresentationAssessmentDTO.class, HttpStatus.BAD_REQUEST);

        assertThat(presentationAssessmentRepository.count()).isEqualTo(assessmentsBeforeRequest);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createPresentationAssessment_withNonExistingExercise_shouldReturnNotFound() throws Exception {
        long assessmentsBeforeRequest = presentationAssessmentRepository.count();
        PresentationAssessmentDTO dto = new PresentationAssessmentDTO(null, "Exercise presentation", null, PresentationGradingMethod.SCORE, 30.0, course.getId(), Long.MAX_VALUE,
                null);

        request.postWithResponseBody(getBaseUrl(course), dto, PresentationAssessmentDTO.class, HttpStatus.NOT_FOUND);

        assertThat(presentationAssessmentRepository.count()).isEqualTo(assessmentsBeforeRequest);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getPresentationAssessments_shouldReturnCoursePresentationAssessments() throws Exception {
        PresentationAssessment otherPresentationAssessment = new PresentationAssessment();
        otherPresentationAssessment.setCourse(otherCourse);
        otherPresentationAssessment.setTitle("Other presentation");
        otherPresentationAssessment.setGradingMethod(PresentationGradingMethod.SCORE);
        otherPresentationAssessment.setMaxPoints(10.0);
        presentationAssessmentRepository.save(otherPresentationAssessment);

        var exercise = textExerciseUtilService.createIndividualTextExercise(course, FIXED_DATE.minusDays(1), FIXED_DATE.plusDays(7), FIXED_DATE.plusDays(14));
        presentationAssessment.setExercise(exercise);
        presentationAssessmentRepository.save(presentationAssessment);

        PresentationAssessmentInstance instance = new PresentationAssessmentInstance();
        instance.setPresentationAssessment(presentationAssessment);
        instance.setStudent(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        instance.setPresentationDate(FIXED_DATE.plusDays(14));
        instance.setLanguage("en");
        instance.setMode(PresentationAssessmentMode.IN_PERSON);
        presentationAssessmentInstanceRepository.save(instance);

        List<PresentationAssessmentDTO> result = request.getList(getBaseUrl(course), HttpStatus.OK, PresentationAssessmentDTO.class);

        assertThat(result).extracting(PresentationAssessmentDTO::id).containsExactly(presentationAssessment.getId());
        PresentationAssessmentDTO definition = result.getFirst();
        assertThat(definition.title()).isEqualTo(presentationAssessment.getTitle());
        assertThat(definition.description()).isEqualTo(presentationAssessment.getDescription());
        assertThat(definition.maxPoints()).isEqualTo(presentationAssessment.getMaxPoints());
        assertThat(definition.courseId()).isEqualTo(course.getId());
        assertThat(definition.exerciseId()).isEqualTo(exercise.getId());
        assertThat(definition.exerciseTitle()).isEqualTo(exercise.getTitle());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getPresentationAssessmentStudentRows_shouldReturnDistinctPagesWithTotalCount() throws Exception {
        PresentationAssessmentInstancesBatchCreateDTO dto = new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE.plusDays(14), null, null,
                List.of(TEST_PREFIX + "student1", TEST_PREFIX + "student2"), "en", PresentationAssessmentMode.IN_PERSON, "Room 1", null, null, null, currentUserLogin());
        request.postListWithResponseBody(getInstancesUrl(course, presentationAssessment), dto, PresentationAssessmentInstanceDTO.class, HttpStatus.OK);

        var firstPageResult = request
                .performMvcRequest(MockMvcRequestBuilders.get(getBaseUrl(course) + "/student-rows").param("assessmentId", presentationAssessment.getId().toString())
                        .param("page", "0").param("size", "1").param("sortField", "studentLogin").param("direction", "ASC"))
                .andExpect(status().isOk()).andReturn();
        List<PresentationAssessmentStudentRowDTO> firstPage = request.getObjectMapper().readValue(firstPageResult.getResponse().getContentAsString(),
                request.getObjectMapper().getTypeFactory().constructCollectionType(List.class, PresentationAssessmentStudentRowDTO.class));

        var secondPageResult = request
                .performMvcRequest(MockMvcRequestBuilders.get(getBaseUrl(course) + "/student-rows").param("assessmentId", presentationAssessment.getId().toString())
                        .param("page", "1").param("size", "1").param("sortField", "studentLogin").param("direction", "ASC"))
                .andExpect(status().isOk()).andReturn();
        List<PresentationAssessmentStudentRowDTO> secondPage = request.getObjectMapper().readValue(secondPageResult.getResponse().getContentAsString(),
                request.getObjectMapper().getTypeFactory().constructCollectionType(List.class, PresentationAssessmentStudentRowDTO.class));

        assertThat(firstPageResult.getResponse().getHeader("X-Total-Count")).isEqualTo("2");
        assertThat(firstPage).singleElement().satisfies(row -> assertThat(row.instance().student().login()).isEqualTo(TEST_PREFIX + "student1"));
        assertThat(secondPageResult.getResponse().getHeader("X-Total-Count")).isEqualTo("2");
        assertThat(secondPage).singleElement().satisfies(row -> assertThat(row.instance().student().login()).isEqualTo(TEST_PREFIX + "student2"));
        assertThat(firstPage.getFirst().instance().id()).isNotEqualTo(secondPage.getFirst().instance().id());
    }

    @ParameterizedTest
    @CsvSource({ "-1, 20", "0, 0", "0, 101" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getPresentationAssessmentStudentRows_withInvalidPagination_shouldReturnBadRequest(int page, int size) throws Exception {
        request.performMvcRequest(MockMvcRequestBuilders.get(getBaseUrl(course) + "/student-rows").param("page", Integer.toString(page)).param("size", Integer.toString(size)))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getPresentationAssessmentStudentRows_withMaximumPageSize_shouldReturnOk() throws Exception {
        request.performMvcRequest(MockMvcRequestBuilders.get(getBaseUrl(course) + "/student-rows").param("page", "0").param("size", "100")).andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = { "email", "student.login", "id", "resultPoints" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getPresentationAssessmentStudentRows_withUnsupportedSortField_shouldReturnBadRequest(String sortField) throws Exception {
        request.performMvcRequest(MockMvcRequestBuilders.get(getBaseUrl(course) + "/student-rows").param("sortField", sortField)).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessment_shouldUpdatePresentationAssessment() throws Exception {
        var originalExercise = textExerciseUtilService.createIndividualTextExercise(course, FIXED_DATE.minusDays(1), FIXED_DATE.plusDays(7), FIXED_DATE.plusDays(14));
        var replacementExercise = textExerciseUtilService.createIndividualTextExercise(course, FIXED_DATE.minusDays(1), FIXED_DATE.plusDays(8), FIXED_DATE.plusDays(15));
        presentationAssessment.setExercise(originalExercise);
        presentationAssessment = presentationAssessmentRepository.save(presentationAssessment);
        PresentationAssessmentInstance instance = new PresentationAssessmentInstance();
        instance.setPresentationAssessment(presentationAssessment);
        instance.setPresentationDate(FIXED_DATE.plusDays(7));
        instance.setResultPoints(17.5);
        instance.setLanguage("en");
        instance.setMode(PresentationAssessmentMode.IN_PERSON);
        instance.setStudent(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        instance = presentationAssessmentInstanceRepository.save(instance);
        PresentationAssessmentDTO dto = new PresentationAssessmentDTO(presentationAssessment.getId(), "Updated presentation", "Updated description",
                PresentationGradingMethod.SCORE, 25.5, course.getId(), replacementExercise.getId(), null);

        PresentationAssessmentDTO response = request.putWithResponseBody(getAssessmentUrl(course, presentationAssessment), dto, PresentationAssessmentDTO.class, HttpStatus.OK);

        assertThat(response.id()).isEqualTo(presentationAssessment.getId());
        assertThat(response.title()).isEqualTo(dto.title());
        assertThat(response.description()).isEqualTo(dto.description());
        assertThat(response.maxPoints()).isEqualTo(dto.maxPoints());
        assertThat(response.courseId()).isEqualTo(course.getId());
        assertThat(response.exerciseId()).isEqualTo(replacementExercise.getId());
        assertThat(response.exerciseTitle()).isEqualTo(replacementExercise.getTitle());

        PresentationAssessment updatedAssessment = presentationAssessmentRepository.findByIdElseThrow(presentationAssessment.getId());
        assertThat(updatedAssessment.getTitle()).isEqualTo(dto.title());
        assertThat(updatedAssessment.getDescription()).isEqualTo(dto.description());
        assertThat(updatedAssessment.getMaxPoints()).isEqualTo(dto.maxPoints());
        assertThat(updatedAssessment.getExercise().getId()).isEqualTo(replacementExercise.getId());
        assertThat(presentationAssessmentInstanceRepository.findByIdElseThrow(instance.getId()).getPresentationAssessment().getId()).isEqualTo(presentationAssessment.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessment_withMismatchedId_shouldReturnBadRequest() throws Exception {
        PresentationAssessmentDTO dto = new PresentationAssessmentDTO(presentationAssessment.getId() + 1, "Updated presentation", "Updated description",
                PresentationGradingMethod.SCORE, 25.0, course.getId(), null, null);

        request.putWithResponseBody(getAssessmentUrl(course, presentationAssessment), dto, PresentationAssessmentDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    void updateInstance_afterConcurrentMaximumReduction_shouldRejectStaleWrite() {
        PresentationAssessmentInstance instance = new PresentationAssessmentInstance();
        instance.setPresentationAssessment(presentationAssessment);
        instance.setPresentationDate(FIXED_DATE);
        instance.setResultPoints(5.0);
        instance.setLanguage("en");
        instance.setMode(PresentationAssessmentMode.IN_PERSON);
        instance.setStudent(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        instance = presentationAssessmentInstanceRepository.save(instance);

        long assessmentId = presentationAssessment.getId();
        long courseId = course.getId();

        // Both operations read and validate before either operation writes.
        PresentationAssessment maximumUpdate = presentationAssessmentRepository.findByIdElseThrow(assessmentId);
        PresentationAssessment instanceUpdate = presentationAssessmentRepository.findByIdElseThrow(assessmentId);

        double highestResult = presentationAssessmentInstanceRepository.findHighestResultPointsByPresentationAssessmentId(assessmentId).orElse(0.0);

        assertThat(highestResult).isLessThanOrEqualTo(10.0);
        assertThat(instanceUpdate.getMaxPoints()).isGreaterThanOrEqualTo(18.0);
        assertThat(instanceUpdate.getVersion()).isEqualTo(maximumUpdate.getVersion());

        int updated = presentationAssessmentRepository.updateIfVersionMatches(assessmentId, courseId, maximumUpdate.getVersion(), maximumUpdate.getTitle(),
                maximumUpdate.getDescription(), 10.0, null);

        assertThat(updated).isEqualTo(1);

        instance.setResultPoints(18.0);
        PresentationAssessmentInstance staleInstance = instance;

        assertThatThrownBy(() -> presentationAssessmentRepository.updateInstanceIfVersionMatches(courseId, assessmentId, instanceUpdate.getVersion(), staleInstance, null))
                .isInstanceOf(ConflictException.class);

        PresentationAssessment storedAssessment = presentationAssessmentRepository.findByIdElseThrow(assessmentId);

        assertThat(storedAssessment.getMaxPoints()).isEqualTo(10.0);
        assertThat(storedAssessment.getVersion()).isEqualTo(maximumUpdate.getVersion() + 1);
        assertThat(presentationAssessmentInstanceRepository.findByIdElseThrow(instance.getId()).getResultPoints()).isEqualTo(5.0);
    }

    @Test
    void updateMaximum_afterConcurrentInstanceUpdate_shouldRejectStaleWrite() {
        PresentationAssessmentInstance instance = new PresentationAssessmentInstance();
        instance.setPresentationAssessment(presentationAssessment);
        instance.setPresentationDate(FIXED_DATE);
        instance.setResultPoints(5.0);
        instance.setLanguage("en");
        instance.setMode(PresentationAssessmentMode.IN_PERSON);
        instance.setStudent(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        instance = presentationAssessmentInstanceRepository.save(instance);

        long assessmentId = presentationAssessment.getId();
        long courseId = course.getId();

        // Both operations read and validate before either operation writes.
        PresentationAssessment maximumUpdate = presentationAssessmentRepository.findByIdElseThrow(assessmentId);
        PresentationAssessment instanceUpdate = presentationAssessmentRepository.findByIdElseThrow(assessmentId);

        double highestResult = presentationAssessmentInstanceRepository.findHighestResultPointsByPresentationAssessmentId(assessmentId).orElse(0.0);

        assertThat(highestResult).isLessThanOrEqualTo(10.0);
        assertThat(instanceUpdate.getMaxPoints()).isGreaterThanOrEqualTo(18.0);
        assertThat(instanceUpdate.getVersion()).isEqualTo(maximumUpdate.getVersion());

        instance.setResultPoints(18.0);
        presentationAssessmentRepository.updateInstanceIfVersionMatches(courseId, assessmentId, instanceUpdate.getVersion(), instance, null);

        int updated = presentationAssessmentRepository.updateIfVersionMatches(assessmentId, courseId, maximumUpdate.getVersion(), maximumUpdate.getTitle(),
                maximumUpdate.getDescription(), 10.0, null);

        assertThat(updated).isZero();

        PresentationAssessment storedAssessment = presentationAssessmentRepository.findByIdElseThrow(assessmentId);

        assertThat(storedAssessment.getMaxPoints()).isEqualTo(20.0);
        assertThat(storedAssessment.getVersion()).isEqualTo(maximumUpdate.getVersion() + 1);
        assertThat(presentationAssessmentInstanceRepository.findByIdElseThrow(instance.getId()).getResultPoints()).isEqualTo(18.0);
    }

    @Test
    void updateInstance_afterConcurrentDeletion_shouldRejectStaleWrite() {
        PresentationAssessmentInstance instance = saveInstanceForStudent1();
        long assessmentId = presentationAssessment.getId();
        long courseId = course.getId();

        // Both operations read the version before either operation writes.
        long versionReadByDeletion = presentationAssessmentRepository.findByIdElseThrow(assessmentId).getVersion();
        long versionReadByUpdate = presentationAssessmentRepository.findByIdElseThrow(assessmentId).getVersion();

        presentationAssessmentRepository.deleteInstanceIfVersionMatches(courseId, assessmentId, versionReadByDeletion, instance);
        instance.setResultPoints(18.0);
        PresentationAssessmentInstance staleInstance = instance;

        assertThatThrownBy(() -> presentationAssessmentRepository.updateInstanceIfVersionMatches(courseId, assessmentId, versionReadByUpdate, staleInstance, null))
                .isInstanceOf(ConflictException.class);
        assertThat(presentationAssessmentInstanceRepository.findById(instance.getId())).isEmpty();
    }

    @Test
    void deleteInstance_afterConcurrentUpdate_shouldRejectStaleDeletion() {
        PresentationAssessmentInstance instance = saveInstanceForStudent1();
        long assessmentId = presentationAssessment.getId();
        long courseId = course.getId();

        // Both operations read the version before either operation writes.
        long versionReadByUpdate = presentationAssessmentRepository.findByIdElseThrow(assessmentId).getVersion();
        long versionReadByDeletion = presentationAssessmentRepository.findByIdElseThrow(assessmentId).getVersion();

        instance.setResultPoints(18.0);
        presentationAssessmentRepository.updateInstanceIfVersionMatches(courseId, assessmentId, versionReadByUpdate, instance, null);
        PresentationAssessmentInstance updatedInstance = instance;

        assertThatThrownBy(() -> presentationAssessmentRepository.deleteInstanceIfVersionMatches(courseId, assessmentId, versionReadByDeletion, updatedInstance))
                .isInstanceOf(ConflictException.class);
        assertThat(presentationAssessmentInstanceRepository.findByIdElseThrow(instance.getId()).getResultPoints()).isEqualTo(18.0);
    }

    /** Stores an instance of the setup presentation for student1 with 5 points directly, like the other concurrency tests. */
    private PresentationAssessmentInstance saveInstanceForStudent1() {
        return saveInstanceForStudent("student1");
    }

    private PresentationAssessmentInstance saveInstanceForStudent(String studentSuffix) {
        PresentationAssessmentInstance instance = new PresentationAssessmentInstance();
        instance.setPresentationAssessment(presentationAssessment);
        instance.setPresentationDate(FIXED_DATE);
        instance.setResultPoints(5.0);
        instance.setLanguage("en");
        instance.setMode(PresentationAssessmentMode.IN_PERSON);
        instance.setStudent(userUtilService.getUserByLogin(TEST_PREFIX + studentSuffix));
        return presentationAssessmentInstanceRepository.save(instance);
    }

    @Test
    void createInstances_afterConcurrentMaximumReduction_shouldRejectStaleWrite() {
        long assessmentId = presentationAssessment.getId();
        long courseId = course.getId();

        PresentationAssessment batchAssessment = presentationAssessmentRepository.findByIdElseThrow(assessmentId);
        long expectedVersion = batchAssessment.getVersion();

        assertThat(batchAssessment.getMaxPoints()).isGreaterThanOrEqualTo(18.0);

        List<PresentationAssessmentInstance> instances = List.of("student1", "student2").stream().map(studentSuffix -> {
            PresentationAssessmentInstance instance = new PresentationAssessmentInstance();
            instance.setPresentationAssessment(batchAssessment);
            instance.setPresentationDate(FIXED_DATE);
            instance.setResultPoints(18.0);
            instance.setLanguage("en");
            instance.setMode(PresentationAssessmentMode.IN_PERSON);
            instance.setStudent(userUtilService.getUserByLogin(TEST_PREFIX + studentSuffix));
            return instance;
        }).toList();

        long instancesBeforeWrite = presentationAssessmentInstanceRepository.count();

        int updated = presentationAssessmentRepository.updateIfVersionMatches(assessmentId, courseId, expectedVersion, batchAssessment.getTitle(), batchAssessment.getDescription(),
                10.0, null);

        assertThat(updated).isEqualTo(1);

        assertThatThrownBy(() -> presentationAssessmentRepository.createInstancesIfVersionMatches(courseId, assessmentId, expectedVersion, instances, List.of()))
                .isInstanceOf(ConflictException.class);

        assertThat(presentationAssessmentInstanceRepository.count()).isEqualTo(instancesBeforeWrite);

        PresentationAssessment storedAssessment = presentationAssessmentRepository.findByIdElseThrow(assessmentId);

        assertThat(storedAssessment.getMaxPoints()).isEqualTo(10.0);
        assertThat(storedAssessment.getVersion()).isEqualTo(expectedVersion + 1);
    }

    @Test
    void createInstances_whenPersistenceFails_shouldRollBackVersionAndInstances() {
        long assessmentId = presentationAssessment.getId();
        long courseId = course.getId();

        PresentationAssessment assessment = presentationAssessmentRepository.findByIdElseThrow(assessmentId);
        long originalVersion = assessment.getVersion();
        long originalInstanceCount = presentationAssessmentInstanceRepository.count();

        PresentationAssessmentInstance validInstance = new PresentationAssessmentInstance();
        validInstance.setPresentationAssessment(assessment);
        validInstance.setPresentationDate(FIXED_DATE);
        validInstance.setResultPoints(5.0);
        validInstance.setLanguage("en");
        validInstance.setMode(PresentationAssessmentMode.IN_PERSON);
        validInstance.setStudent(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));

        PresentationAssessmentInstance invalidInstance = new PresentationAssessmentInstance();
        invalidInstance.setPresentationAssessment(assessment);
        invalidInstance.setPresentationDate(FIXED_DATE);
        invalidInstance.setResultPoints(5.0);
        invalidInstance.setLanguage("en");
        invalidInstance.setMode(PresentationAssessmentMode.IN_PERSON);
        // Deliberately missing the required student to trigger a persistence failure.

        assertThatThrownBy(
                () -> presentationAssessmentRepository.createInstancesIfVersionMatches(courseId, assessmentId, originalVersion, List.of(validInstance, invalidInstance), List.of()))
                .isInstanceOf(DataIntegrityViolationException.class);

        PresentationAssessment storedAssessment = presentationAssessmentRepository.findByIdElseThrow(assessmentId);

        assertThat(storedAssessment.getVersion()).isEqualTo(originalVersion);
        assertThat(presentationAssessmentInstanceRepository.count()).isEqualTo(originalInstanceCount);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessment_belowExistingResult_shouldReturnBadRequest() throws Exception {
        PresentationAssessmentInstance instance = new PresentationAssessmentInstance();
        instance.setPresentationAssessment(presentationAssessment);
        instance.setPresentationDate(FIXED_DATE.plusDays(7));
        instance.setResultPoints(18.0);
        instance.setLanguage("en");
        instance.setMode(PresentationAssessmentMode.IN_PERSON);
        instance.setStudent(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        presentationAssessmentInstanceRepository.save(instance);
        PresentationAssessmentDTO dto = new PresentationAssessmentDTO(presentationAssessment.getId(), "Updated presentation", "Updated description",
                PresentationGradingMethod.SCORE, 10.0, course.getId(), null, null);

        request.put(getAssessmentUrl(course, presentationAssessment), dto, HttpStatus.BAD_REQUEST);

        PresentationAssessment storedAssessment = presentationAssessmentRepository.findByIdElseThrow(presentationAssessment.getId());
        assertThat(storedAssessment.getMaxPoints()).isEqualTo(20.0);
        assertThat(storedAssessment.getTitle()).isEqualTo("Initial presentation");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessment_withMismatchedCourseId_shouldReturnBadRequest() throws Exception {
        PresentationAssessmentDTO dto = new PresentationAssessmentDTO(presentationAssessment.getId(), "Updated presentation", "Updated description",
                PresentationGradingMethod.SCORE, 25.0, otherCourse.getId(), null, null);

        request.putWithResponseBody(getAssessmentUrl(course, presentationAssessment), dto, PresentationAssessmentDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessment_viaUrlOfAnotherCourse_shouldReturnNotFound() throws Exception {
        PresentationAssessmentDTO dto = new PresentationAssessmentDTO(presentationAssessment.getId(), "Updated presentation", "Updated description",
                PresentationGradingMethod.SCORE, 25.0, otherCourse.getId(), null, null);

        request.putWithResponseBody(getAssessmentUrl(otherCourse, presentationAssessment), dto, PresentationAssessmentDTO.class, HttpStatus.NOT_FOUND);

        PresentationAssessment storedAssessment = presentationAssessmentRepository.findByIdElseThrow(presentationAssessment.getId());
        assertThat(storedAssessment.getTitle()).isEqualTo("Initial presentation");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletePresentationAssessment_shouldDeletePresentationAssessment() throws Exception {
        request.delete(getAssessmentUrl(course, presentationAssessment), HttpStatus.NO_CONTENT);

        Optional<PresentationAssessment> deletedAssessment = presentationAssessmentRepository.findById(presentationAssessment.getId());
        assertThat(deletedAssessment).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletePresentationAssessment_withInstances_shouldDeleteOnlyItsOwnInstances() throws Exception {
        PresentationAssessmentInstanceDTO first = createSearchInstance(presentationAssessment, "student1", 5.0);
        PresentationAssessmentInstanceDTO second = createSearchInstance(presentationAssessment, "student2", null);
        PresentationAssessment otherAssessment = createSearchAssessment("Other presentation", false);
        PresentationAssessmentInstanceDTO otherInstance = createSearchInstance(otherAssessment, "student1", 7.0);

        request.delete(getAssessmentUrl(course, presentationAssessment), HttpStatus.NO_CONTENT);

        assertThat(presentationAssessmentRepository.findById(presentationAssessment.getId())).isEmpty();
        assertThat(presentationAssessmentInstanceRepository.findById(first.id())).isEmpty();
        assertThat(presentationAssessmentInstanceRepository.findById(second.id())).isEmpty();
        assertThat(presentationAssessmentRepository.findById(otherAssessment.getId())).isPresent();
        assertThat(presentationAssessmentInstanceRepository.findById(otherInstance.id())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteExercise_linkedToPresentationAssessment_shouldKeepThePresentationAsStandalone() throws Exception {
        PresentationAssessment linkedAssessment = createSearchAssessment("Linked presentation", true);
        long exerciseId = linkedAssessment.getExercise().getId();

        request.delete("/api/text/text-exercises/" + exerciseId, HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExerciseDeletion(exerciseId);

        PresentationAssessment reloaded = presentationAssessmentRepository.findById(linkedAssessment.getId()).orElseThrow();
        assertThat(reloaded.getExercise()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getPresentationAssessments_withFeatureDisabled_shouldReturnForbidden() throws Exception {
        featureToggleService.disableFeature(Feature.PresentationAssessments);

        request.getList(getBaseUrl(course), HttpStatus.FORBIDDEN, PresentationAssessmentDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getPresentationAssessments_withCourseSettingDisabled_shouldReturnForbidden() throws Exception {
        courseUtilService.setPresentationAssessmentsEnabled(course, false);

        request.getList(getBaseUrl(course), HttpStatus.FORBIDDEN, PresentationAssessmentDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getPresentationsForStudent_shouldReturnOnlyPresentationsOfTheStudentInTheCourse() throws Exception {
        PresentationAssessmentInstance ownInstance = saveInstanceForStudent1();
        ownInstance.setRemark("Clear structure, speak a bit slower");
        presentationAssessmentInstanceRepository.save(ownInstance);
        saveInstanceForStudent("student2");

        List<StudentPresentationAssessmentDTO> result = request.getList(getBaseUrl(course) + "/for-student", HttpStatus.OK, StudentPresentationAssessmentDTO.class);

        assertThat(result).singleElement().satisfies(presentation -> {
            assertThat(presentation.instanceId()).isEqualTo(ownInstance.getId());
            assertThat(presentation.presentationAssessment().id()).isEqualTo(presentationAssessment.getId());
            assertThat(presentation.presentationAssessment().title()).isEqualTo(presentationAssessment.getTitle());
            assertThat(presentation.presentationAssessment().maxPoints()).isEqualTo(presentationAssessment.getMaxPoints());
            assertThat(presentation.resultPoints()).isEqualTo(ownInstance.getResultPoints());
            assertThat(presentation.mode()).isEqualTo(PresentationAssessmentMode.IN_PERSON);
            assertThat(presentation.remark()).isEqualTo("Clear structure, speak a bit slower");
        });
        assertThat(request.getList(getBaseUrl(otherCourse) + "/for-student", HttpStatus.OK, StudentPresentationAssessmentDTO.class)).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getPresentationsForStudent_withFeatureDisabled_shouldReturnForbidden() throws Exception {
        featureToggleService.disableFeature(Feature.PresentationAssessments);

        request.getList(getBaseUrl(course) + "/for-student", HttpStatus.FORBIDDEN, StudentPresentationAssessmentDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getPresentationsForStudent_withCourseSettingDisabled_shouldReturnForbidden() throws Exception {
        courseUtilService.setPresentationAssessmentsEnabled(course, false);

        request.getList(getBaseUrl(course) + "/for-student", HttpStatus.FORBIDDEN, StudentPresentationAssessmentDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getAvailableTabs_shouldOfferPresentationsOnlyWhileEnabled() throws Exception {
        String availableTabsUrl = "/api/course/courses/" + course.getId() + "/available-tabs";
        assertThat(request.get(availableTabsUrl, HttpStatus.OK, CourseAvailableTabsDTO.class).presentations()).isTrue();

        featureToggleService.disableFeature(Feature.PresentationAssessments);
        assertThat(request.get(availableTabsUrl, HttpStatus.OK, CourseAvailableTabsDTO.class).presentations()).isFalse();

        featureToggleService.enableFeature(Feature.PresentationAssessments);
        courseUtilService.setPresentationAssessmentsEnabled(course, false);
        assertThat(request.get(availableTabsUrl, HttpStatus.OK, CourseAvailableTabsDTO.class).presentations()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getCourse_asTutor_shouldTellThatPresentationAssessmentsAreEnabled() throws Exception {
        CourseManagementDTO loadedCourse = request.get("/api/course/courses/" + course.getId() + "/for-tutor", HttpStatus.OK, CourseManagementDTO.class);

        assertThat(loadedCourse.presentationAssessmentsEnabled()).isTrue();
        assertThat(loadedCourse.courseConfiguration()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void getCourse_asEditor_shouldTellThatPresentationAssessmentsAreEnabled() throws Exception {
        CourseManagementDTO loadedCourse = request.get("/api/course/courses/" + course.getId() + "/for-tutor", HttpStatus.OK, CourseManagementDTO.class);

        assertThat(loadedCourse.presentationAssessmentsEnabled()).isTrue();
        assertThat(loadedCourse.courseConfiguration()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getCourse_asTutor_shouldTellThatPresentationAssessmentsAreDisabled() throws Exception {
        courseUtilService.setPresentationAssessmentsEnabled(course, false);

        CourseManagementDTO loadedCourse = request.get("/api/course/courses/" + course.getId() + "/for-tutor", HttpStatus.OK, CourseManagementDTO.class);

        assertThat(loadedCourse.presentationAssessmentsEnabled()).isFalse();
    }

    @Test
    void deleteCourse_withPresentationAssessment_shouldCascadeDeletePresentationAssessment() {
        Long presentationAssessmentId = presentationAssessment.getId();

        courseRepository.delete(course);
        courseRepository.flush();

        assertThat(courseRepository.findById(course.getId())).isEmpty();
        assertThat(presentationAssessmentRepository.findById(presentationAssessmentId)).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletePresentationAssessment_viaUrlOfAnotherCourse_shouldReturnNotFound() throws Exception {
        request.delete(getAssessmentUrl(otherCourse, presentationAssessment), HttpStatus.NOT_FOUND);

        assertThat(presentationAssessmentRepository.findById(presentationAssessment.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void presentationAssessmentWriteRequests_asStudent_shouldReturnForbidden() throws Exception {
        PresentationAssessmentDTO dto = new PresentationAssessmentDTO(presentationAssessment.getId(), "Updated presentation", "Updated description",
                PresentationGradingMethod.SCORE, 25.0, course.getId(), null, null);

        request.putWithResponseBody(getAssessmentUrl(course, presentationAssessment), dto, PresentationAssessmentDTO.class, HttpStatus.FORBIDDEN);
        request.delete(getAssessmentUrl(course, presentationAssessment), HttpStatus.FORBIDDEN);

        assertThat(presentationAssessmentRepository.findById(presentationAssessment.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void presentationAssessmentReadRequests_asStudent_shouldReturnForbidden() throws Exception {
        request.getList(getBaseUrl(course), HttpStatus.FORBIDDEN, PresentationAssessmentDTO.class);
        request.getList(getBaseUrl(course) + "/student-rows", HttpStatus.FORBIDDEN, PresentationAssessmentStudentRowDTO.class);
        request.get(getBaseUrl(course) + "/statistics", HttpStatus.FORBIDDEN, PresentationAssessmentStatisticsDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void presentationAssessmentReadRequests_asTutor_shouldReturnOk() throws Exception {
        List<PresentationAssessmentDTO> assessments = request.getList(getBaseUrl(course), HttpStatus.OK, PresentationAssessmentDTO.class);
        request.getList(getBaseUrl(course) + "/student-rows", HttpStatus.OK, PresentationAssessmentStudentRowDTO.class);
        request.get(getBaseUrl(course) + "/statistics", HttpStatus.OK, PresentationAssessmentStatisticsDTO.class);

        assertThat(assessments).extracting(PresentationAssessmentDTO::id).contains(presentationAssessment.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void assignAndGradeStudent_asTutor_shouldSucceed() throws Exception {
        PresentationAssessmentInstanceDTO instance = createSearchInstance(presentationAssessment, "student1", null);
        PresentationAssessmentInstanceRequestDTO gradeDto = new PresentationAssessmentInstanceRequestDTO(instance.id(), instance.presentationDate(), 15.0, null,
                instance.student().login(), instance.language(), instance.mode(), instance.location(), null, "Graded by a tutor", null, currentUserLogin());

        PresentationAssessmentInstanceDTO graded = request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + instance.id(), gradeDto,
                PresentationAssessmentInstanceDTO.class, HttpStatus.OK);

        assertThat(graded.resultPoints()).isEqualTo(15.0);
        PresentationAssessmentInstance stored = presentationAssessmentInstanceRepository.findByIdElseThrow(instance.id());
        assertThat(stored.getResultPoints()).isEqualTo(15.0);
        assertThat(stored.getRemark()).isEqualTo("Graded by a tutor");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void presentationChanges_asTutor_shouldReturnForbidden() throws Exception {
        PresentationAssessmentDTO newAssessment = new PresentationAssessmentDTO(null, "Tutor presentation", null, PresentationGradingMethod.SCORE, 10.0, course.getId(), null,
                null);
        PresentationAssessmentDTO changedAssessment = new PresentationAssessmentDTO(presentationAssessment.getId(), "Updated presentation", null, PresentationGradingMethod.SCORE,
                25.0, course.getId(), null, null);
        long assessmentsBeforeRequests = presentationAssessmentRepository.count();

        request.postWithResponseBody(getBaseUrl(course), newAssessment, PresentationAssessmentDTO.class, HttpStatus.FORBIDDEN);
        request.putWithResponseBody(getAssessmentUrl(course, presentationAssessment), changedAssessment, PresentationAssessmentDTO.class, HttpStatus.FORBIDDEN);
        request.delete(getAssessmentUrl(course, presentationAssessment), HttpStatus.FORBIDDEN);

        assertThat(presentationAssessmentRepository.count()).isEqualTo(assessmentsBeforeRequests);
        assertThat(presentationAssessmentRepository.findByIdElseThrow(presentationAssessment.getId()).getTitle()).isEqualTo("Initial presentation");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void deletePresentationAssessmentInstance_asTutor_shouldReturnForbidden() throws Exception {
        PresentationAssessmentInstanceDTO instance = createSearchInstance(presentationAssessment, "student1", null);

        request.delete(getInstancesUrl(course, presentationAssessment) + "/" + instance.id(), HttpStatus.FORBIDDEN);

        assertThat(presentationAssessmentInstanceRepository.findById(instance.id())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void presentationChanges_asEditor_shouldSucceed() throws Exception {
        PresentationAssessmentDTO created = request.postWithResponseBody(getBaseUrl(course),
                new PresentationAssessmentDTO(null, "Editor presentation", null, PresentationGradingMethod.SCORE, 10.0, course.getId(), null, null),
                PresentationAssessmentDTO.class, HttpStatus.CREATED);
        PresentationAssessmentDTO updated = request.putWithResponseBody(getBaseUrl(course) + "/" + created.id(),
                new PresentationAssessmentDTO(created.id(), "Renamed presentation", null, PresentationGradingMethod.SCORE, 12.0, course.getId(), null, null),
                PresentationAssessmentDTO.class, HttpStatus.OK);

        assertThat(updated.title()).isEqualTo("Renamed presentation");
        assertThat(presentationAssessmentRepository.findByIdElseThrow(created.id()).getMaxPoints()).isEqualTo(12.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void deletePresentationAssessmentInstance_asEditor_shouldSucceed() throws Exception {
        PresentationAssessmentInstanceDTO instance = createSearchInstance(presentationAssessment, "student1", null);

        request.delete(getInstancesUrl(course, presentationAssessment) + "/" + instance.id(), HttpStatus.NO_CONTENT);

        assertThat(presentationAssessmentInstanceRepository.findById(instance.id())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void deletePresentationAssessmentInstance_asEditorForInstanceOfAnotherAssessor_shouldReturnForbidden() throws Exception {
        PresentationAssessmentInstance instance = saveInstanceWithAssessor("student1", "tutor1");

        request.delete(getInstancesUrl(course, presentationAssessment) + "/" + instance.getId(), HttpStatus.FORBIDDEN);

        assertThat(presentationAssessmentInstanceRepository.findById(instance.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void deletePresentationAssessment_asEditor_shouldReturnForbidden() throws Exception {
        request.delete(getAssessmentUrl(course, presentationAssessment), HttpStatus.FORBIDDEN);

        assertThat(presentationAssessmentRepository.findById(presentationAssessment.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createPresentationAssessmentInstance_withoutStudentLogin_shouldReturnBadRequest() throws Exception {
        long instancesBeforeRequest = presentationAssessmentInstanceRepository.count();
        PresentationAssessmentInstancesBatchCreateDTO dto = new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE.plusDays(14), null, null, List.of(" "), "en",
                PresentationAssessmentMode.IN_PERSON, "Room 1", null, null, null, currentUserLogin());

        request.post(getInstancesUrl(course, presentationAssessment), dto, HttpStatus.BAD_REQUEST);

        assertThat(presentationAssessmentInstanceRepository.count()).isEqualTo(instancesBeforeRequest);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createPresentationAssessmentInstance_withInvalidRequestData_shouldReturnBadRequest() throws Exception {
        long instancesBeforeRequest = presentationAssessmentInstanceRepository.count();
        request.post(getInstancesUrl(course, presentationAssessment), new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE.plusDays(14), null, null,
                List.of(TEST_PREFIX + "student1"), "", PresentationAssessmentMode.IN_PERSON, "Room 1", null, null, null, currentUserLogin()), HttpStatus.BAD_REQUEST);
        request.post(getInstancesUrl(course, presentationAssessment), new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE.plusDays(14), null, null,
                List.of(TEST_PREFIX + "student1"), "en", null, "Room 1", null, null, null, currentUserLogin()), HttpStatus.BAD_REQUEST);

        assertThat(presentationAssessmentInstanceRepository.count()).isEqualTo(instancesBeforeRequest);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createPresentationAssessmentInstance_withDuplicateTrimmedLoginAndResult_shouldCreateSingleAssignment() throws Exception {
        List<PresentationAssessmentInstanceDTO> instancesBeforeRequest = request
                .getList(getBaseUrl(course) + "/student-rows?assessmentId=" + presentationAssessment.getId(), HttpStatus.OK, PresentationAssessmentStudentRowDTO.class).stream()
                .map(PresentationAssessmentStudentRowDTO::instance).toList();
        PresentationAssessmentInstancesBatchCreateDTO dto = new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE.plusDays(14), 15.5, null,
                List.of(TEST_PREFIX + "student1", " " + TEST_PREFIX + "student1 "), "en", PresentationAssessmentMode.IN_PERSON, "Room 1", null, null, null, currentUserLogin());

        List<PresentationAssessmentInstanceDTO> results = request.postListWithResponseBody(getInstancesUrl(course, presentationAssessment), dto,
                PresentationAssessmentInstanceDTO.class, HttpStatus.OK);
        assertThat(results).hasSize(1);
        PresentationAssessmentInstanceDTO result = results.getFirst();

        assertThat(result.student().login()).isEqualTo(TEST_PREFIX + "student1");
        assertThat(result.resultPoints()).isEqualTo(15.5);
        assertThat(result.student()).isNotNull().satisfies(student -> {
            assertThat(student.login()).isEqualTo(TEST_PREFIX + "student1");
            assertThat(student.email()).isNotBlank();
        });
        List<PresentationAssessmentInstanceDTO> persistedInstances = request
                .getList(getBaseUrl(course) + "/student-rows?assessmentId=" + presentationAssessment.getId(), HttpStatus.OK, PresentationAssessmentStudentRowDTO.class).stream()
                .map(PresentationAssessmentStudentRowDTO::instance).toList();
        assertThat(persistedInstances).hasSize(instancesBeforeRequest.size() + 1);
        assertThat(persistedInstances).filteredOn(instance -> instance.id().equals(result.id())).singleElement()
                .satisfies(instance -> assertThat(instance.student().login()).isEqualTo(TEST_PREFIX + "student1"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessmentInstance_shouldUpdateIndividualResult() throws Exception {
        PresentationAssessmentInstanceDTO individual = createSearchInstance(presentationAssessment, "student1", null);
        PresentationAssessmentInstanceRequestDTO updateDto = new PresentationAssessmentInstanceRequestDTO(individual.id(), individual.presentationDate(), 12.5, null,
                individual.student().login(), individual.language(), PresentationAssessmentMode.ONLINE, individual.location(), "https://example.org/presentation", "Updated result",
                null, currentUserLogin());

        PresentationAssessmentInstanceDTO updated = request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + individual.id(), updateDto,
                PresentationAssessmentInstanceDTO.class, HttpStatus.OK);

        assertThat(updated.id()).isEqualTo(individual.id());
        assertThat(updated.student().login()).isEqualTo(TEST_PREFIX + "student1");
        assertThat(updated.resultPoints()).isEqualTo(12.5);
        assertThat(updated.remark()).isEqualTo("Updated result");
        assertThat(updated.mode()).isEqualTo(PresentationAssessmentMode.ONLINE);
        assertThat(updated.location()).isNull();
        assertThat(updated.meetingLink()).isEqualTo("https://example.org/presentation");

        PresentationAssessmentInstance stored = presentationAssessmentInstanceRepository.findByIdElseThrow(individual.id());
        assertThat(stored.getResultPoints()).isEqualTo(12.5);
        assertThat(stored.getRemark()).isEqualTo("Updated result");
        assertThat(stored.getMode()).isEqualTo(PresentationAssessmentMode.ONLINE);
        assertThat(stored.getLocation()).isNull();
        assertThat(stored.getMeetingLink()).isEqualTo("https://example.org/presentation");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessmentInstance_afterStudentLeftCourse_shouldStillRecordResult() throws Exception {
        PresentationAssessmentInstanceDTO individual = createSearchInstance(presentationAssessment, "student1", null);
        userUtilService.unenrollUserFromCourse(userUtilService.getUserByLogin(TEST_PREFIX + "student1"), course);
        PresentationAssessmentInstanceRequestDTO updateDto = new PresentationAssessmentInstanceRequestDTO(individual.id(), individual.presentationDate(), 9.0, null,
                individual.student().login(), individual.language(), individual.mode(), individual.location(), null, "Graded after the student left", null, currentUserLogin());

        PresentationAssessmentInstanceDTO updated = request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + individual.id(), updateDto,
                PresentationAssessmentInstanceDTO.class, HttpStatus.OK);

        assertThat(updated.student().login()).isEqualTo(TEST_PREFIX + "student1");
        assertThat(updated.resultPoints()).isEqualTo(9.0);
        PresentationAssessmentInstance stored = presentationAssessmentInstanceRepository.findByIdElseThrow(individual.id());
        assertThat(stored.getResultPoints()).isEqualTo(9.0);
        assertThat(stored.getRemark()).isEqualTo("Graded after the student left");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessmentInstance_toStudentOutsideCourse_shouldReturnBadRequest() throws Exception {
        PresentationAssessmentInstanceDTO individual = createSearchInstance(presentationAssessment, "student1", null);
        userUtilService.unenrollUserFromCourse(userUtilService.getUserByLogin(TEST_PREFIX + "student2"), course);
        PresentationAssessmentInstanceRequestDTO updateDto = new PresentationAssessmentInstanceRequestDTO(individual.id(), individual.presentationDate(), null, null,
                TEST_PREFIX + "student2", individual.language(), individual.mode(), individual.location(), null, null, null, currentUserLogin());

        request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + individual.id(), updateDto, PresentationAssessmentInstanceDTO.class,
                HttpStatus.BAD_REQUEST);

        PresentationAssessmentInstance stored = presentationAssessmentInstanceRepository
                .findByIdAndPresentationAssessmentIdAndPresentationAssessmentCourseId(individual.id(), presentationAssessment.getId(), course.getId()).orElseThrow();
        assertThat(stored.getStudent().getLogin()).isEqualTo(TEST_PREFIX + "student1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletePresentationAssessmentInstance_shouldDeleteOnlyThatInstance() throws Exception {
        PresentationAssessmentInstanceDTO first = createSearchInstance(presentationAssessment, "student1", null);
        PresentationAssessmentInstanceDTO second = createSearchInstance(presentationAssessment, "student2", null);

        request.delete(getInstancesUrl(course, presentationAssessment) + "/" + first.id(), HttpStatus.NO_CONTENT);

        assertThat(presentationAssessmentInstanceRepository.findById(first.id())).isEmpty();
        assertThat(presentationAssessmentInstanceRepository.findById(second.id())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletePresentationAssessmentInstance_withWrongAssessment_shouldReturnNotFound() throws Exception {
        PresentationAssessmentInstanceDTO instance = createSearchInstance(presentationAssessment, "student1", null);
        PresentationAssessment otherAssessment = createSearchAssessment("Other presentation", false);

        request.delete(getInstancesUrl(course, otherAssessment) + "/" + instance.id(), HttpStatus.NOT_FOUND);

        assertThat(presentationAssessmentInstanceRepository.findById(instance.id())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessmentInstance_withWrongAssessment_shouldReturnNotFound() throws Exception {
        PresentationAssessmentInstanceDTO instance = createSearchInstance(presentationAssessment, "student1", 5.0);
        PresentationAssessment otherAssessment = createSearchAssessment("Other presentation", false);
        PresentationAssessmentInstanceRequestDTO updateDto = new PresentationAssessmentInstanceRequestDTO(instance.id(), instance.presentationDate(), 10.0, null,
                instance.student().login(), instance.language(), instance.mode(), instance.location(), null, null, null, currentUserLogin());

        request.putWithResponseBody(getInstancesUrl(course, otherAssessment) + "/" + instance.id(), updateDto, PresentationAssessmentInstanceDTO.class, HttpStatus.NOT_FOUND);

        assertThat(presentationAssessmentInstanceRepository.findByIdElseThrow(instance.id()).getResultPoints()).isEqualTo(5.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessmentInstance_withPointsAboveMaximum_shouldReturnBadRequest() throws Exception {
        PresentationAssessmentInstanceDTO instance = createSearchInstance(presentationAssessment, "student1", 5.0);
        PresentationAssessmentInstanceRequestDTO updateDto = new PresentationAssessmentInstanceRequestDTO(instance.id(), instance.presentationDate(),
                presentationAssessment.getMaxPoints() + 1, null, instance.student().login(), instance.language(), instance.mode(), instance.location(), null, null, null,
                currentUserLogin());

        request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + instance.id(), updateDto, PresentationAssessmentInstanceDTO.class,
                HttpStatus.BAD_REQUEST);

        assertThat(presentationAssessmentInstanceRepository.findByIdElseThrow(instance.id()).getResultPoints()).isEqualTo(5.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void savePresentationAssessmentInstances_withDateBefore1970_shouldReturnBadRequest() throws Exception {
        long instancesBeforeRequest = presentationAssessmentInstanceRepository.count();
        PresentationAssessmentInstancesBatchCreateDTO dto = new PresentationAssessmentInstancesBatchCreateDTO(ZonedDateTime.parse("1969-12-31T12:00:00Z"), null, null,
                List.of(TEST_PREFIX + "student1"), "en", PresentationAssessmentMode.IN_PERSON, "Room 1", null, null, null, currentUserLogin());

        request.post(getInstancesUrl(course, presentationAssessment), dto, HttpStatus.BAD_REQUEST);

        assertThat(presentationAssessmentInstanceRepository.count()).isEqualTo(instancesBeforeRequest);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessmentInstance_withDateBefore1970_shouldReturnBadRequest() throws Exception {
        PresentationAssessmentInstanceDTO instance = createSearchInstance(presentationAssessment, "student1", null);
        PresentationAssessmentInstanceRequestDTO updateDto = new PresentationAssessmentInstanceRequestDTO(instance.id(), ZonedDateTime.parse("1969-12-31T12:00:00Z"), null, null,
                instance.student().login(), instance.language(), instance.mode(), instance.location(), null, null, null, currentUserLogin());

        request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + instance.id(), updateDto, PresentationAssessmentInstanceDTO.class,
                HttpStatus.BAD_REQUEST);

        assertThat(presentationAssessmentInstanceRepository.findByIdElseThrow(instance.id()).getPresentationDate().toInstant()).isEqualTo(FIXED_DATE.toInstant());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getPresentationAssessmentStatistics_shouldCountTotalAndAssessedInstances() throws Exception {
        createSearchInstance(presentationAssessment, "student1", 5.0);
        createSearchInstance(presentationAssessment, "student2", null);

        PresentationAssessmentStatisticsDTO statistics = request.get(getBaseUrl(course) + "/statistics", HttpStatus.OK, PresentationAssessmentStatisticsDTO.class);

        assertThat(statistics.totalCount()).isEqualTo(2);
        assertThat(statistics.assessedCount()).isEqualTo(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void savePresentationAssessmentInstances_withPointsAboveMaximum_shouldReturnBadRequest() throws Exception {
        long instancesBeforeRequest = presentationAssessmentInstanceRepository.count();
        PresentationAssessmentInstancesBatchCreateDTO dto = new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE, presentationAssessment.getMaxPoints() + 1, null,
                List.of(TEST_PREFIX + "student1"), "en", PresentationAssessmentMode.IN_PERSON, "Room 1", null, null, null, currentUserLogin());

        request.post(getInstancesUrl(course, presentationAssessment), dto, HttpStatus.BAD_REQUEST);

        assertThat(presentationAssessmentInstanceRepository.count()).isEqualTo(instancesBeforeRequest);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void savePresentationAssessmentInstances_withStudentWhoAlreadyHasAnInstance_shouldRejectTheWholeRequest() throws Exception {
        createSearchInstance(presentationAssessment, "student1", null);
        PresentationAssessmentInstancesBatchCreateDTO dto = new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE, null, null,
                List.of(TEST_PREFIX + "student1", TEST_PREFIX + "student2"), "en", PresentationAssessmentMode.IN_PERSON, "Room 1", null, null, null, currentUserLogin());

        request.post(getInstancesUrl(course, presentationAssessment), dto, HttpStatus.BAD_REQUEST);

        // Nothing is created for the other student either, and the first instance is untouched.
        assertThat(presentationAssessmentInstanceRepository.countByPresentationAssessmentCourseId(course.getId())).isEqualTo(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void savePresentationAssessmentInstances_forSameStudentInAnotherPresentation_shouldBeAllowed() throws Exception {
        createSearchInstance(presentationAssessment, "student1", null);
        PresentationAssessment otherAssessment = createSearchAssessment("Other presentation", false);

        PresentationAssessmentInstanceDTO other = createSearchInstance(otherAssessment, "student1", null);

        assertThat(presentationAssessmentInstanceRepository.findById(other.id())).isPresent();
        assertThat(presentationAssessmentInstanceRepository.countByPresentationAssessmentCourseId(course.getId())).isEqualTo(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessmentInstance_toStudentWhoAlreadyHasAnInstance_shouldReturnBadRequest() throws Exception {
        PresentationAssessmentInstanceDTO first = createSearchInstance(presentationAssessment, "student1", null);
        createSearchInstance(presentationAssessment, "student2", null);
        PresentationAssessmentInstanceRequestDTO updateDto = new PresentationAssessmentInstanceRequestDTO(first.id(), first.presentationDate(), null, null,
                TEST_PREFIX + "student2", first.language(), first.mode(), first.location(), null, null, null, currentUserLogin());

        request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + first.id(), updateDto, PresentationAssessmentInstanceDTO.class, HttpStatus.BAD_REQUEST);

        PresentationAssessmentInstance stored = presentationAssessmentInstanceRepository
                .findByIdAndPresentationAssessmentIdAndPresentationAssessmentCourseId(first.id(), presentationAssessment.getId(), course.getId()).orElseThrow();
        assertThat(stored.getStudent().getLogin()).isEqualTo(TEST_PREFIX + "student1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void presentationAssessmentInstance_forSameStudentTwice_shouldViolateTheUniqueIndex() throws Exception {
        createSearchInstance(presentationAssessment, "student1", null);
        PresentationAssessmentInstance duplicate = new PresentationAssessmentInstance();
        duplicate.setPresentationAssessment(presentationAssessment);
        duplicate.setStudent(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        duplicate.setPresentationDate(FIXED_DATE);
        duplicate.setLanguage("en");
        duplicate.setMode(PresentationAssessmentMode.IN_PERSON);

        assertThatThrownBy(() -> presentationAssessmentInstanceRepository.save(duplicate)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "zoom.example.org/j/1", "/j/1", "javascript:alert(1)", "https://", "https://exa mple.org" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void savePresentationAssessmentInstances_withMeetingLinkWithoutHttpScheme_shouldReturnBadRequest(String meetingLink) throws Exception {
        PresentationAssessmentInstancesBatchCreateDTO dto = new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE, null, null, List.of(TEST_PREFIX + "student1"), "en",
                PresentationAssessmentMode.ONLINE, null, meetingLink, null, null, currentUserLogin());

        request.post(getInstancesUrl(course, presentationAssessment), dto, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void savePresentationAssessmentInstances_withTooManyStudents_shouldReturnBadRequest() throws Exception {
        List<String> logins = IntStream.range(0, 501).mapToObj(index -> TEST_PREFIX + "student" + index).toList();
        PresentationAssessmentInstancesBatchCreateDTO dto = new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE, null, null, logins, "en",
                PresentationAssessmentMode.IN_PERSON, "Room 1", null, null, null, currentUserLogin());

        request.post(getInstancesUrl(course, presentationAssessment), dto, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void savePresentationAssessmentInstances_shouldCreateOneInstancePerStudent() throws Exception {
        PresentationAssessmentInstancesBatchCreateDTO dto = new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE.plusDays(14), 15.125, null,
                List.of(TEST_PREFIX + "student1", TEST_PREFIX + "student2"), "en", PresentationAssessmentMode.IN_PERSON, "Room 1", null, "Good presentation", null,
                currentUserLogin());

        List<PresentationAssessmentInstanceDTO> result = request.postListWithResponseBody(getInstancesUrl(course, presentationAssessment), dto,
                PresentationAssessmentInstanceDTO.class, HttpStatus.OK);

        assertThat(result).hasSize(2);
        assertThat(result).allSatisfy(instance -> {
            assertThat(instance.id()).isNotNull();
            assertThat(instance.resultPoints()).isEqualTo(15.125);
            assertThat(instance.student().login()).isNotBlank();
        });
        assertThat(result).extracting(instance -> instance.student().login()).containsExactlyInAnyOrder(TEST_PREFIX + "student1", TEST_PREFIX + "student2");
        assertThat(result).extracting(PresentationAssessmentInstanceDTO::id).doesNotHaveDuplicates();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void savePresentationAssessmentInstances_withInvalidStudent_shouldNotPersistPartialResults() throws Exception {
        long instancesBeforeRequest = presentationAssessmentInstanceRepository.count();
        PresentationAssessmentInstancesBatchCreateDTO dto = new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE.plusDays(14), 15.5, null,
                List.of(TEST_PREFIX + "student1", "unknown-student"), "en", PresentationAssessmentMode.IN_PERSON, "Room 1", null, null, null, currentUserLogin());

        request.post(getInstancesUrl(course, presentationAssessment), dto, HttpStatus.BAD_REQUEST);

        assertThat(presentationAssessmentInstanceRepository.count()).isEqualTo(instancesBeforeRequest);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void savePresentationAssessmentInstances_withEmptyStudentList_shouldReturnBadRequest() throws Exception {
        long instancesBeforeRequest = presentationAssessmentInstanceRepository.count();
        PresentationAssessmentInstancesBatchCreateDTO dto = new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE.plusDays(14), 15.5, null, List.of(), "en",
                PresentationAssessmentMode.IN_PERSON, "Room 1", null, null, null, currentUserLogin());

        request.post(getInstancesUrl(course, presentationAssessment), dto, HttpStatus.BAD_REQUEST);

        assertThat(presentationAssessmentInstanceRepository.count()).isEqualTo(instancesBeforeRequest);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessmentInstance_shouldNotChangeAnotherStudentsResult() throws Exception {
        PresentationAssessmentInstancesBatchCreateDTO createDto = new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE.plusDays(14), null, null,
                List.of(TEST_PREFIX + "student1", TEST_PREFIX + "student2"), "en", PresentationAssessmentMode.IN_PERSON, "Room 1", null, null, null, currentUserLogin());
        List<PresentationAssessmentInstanceDTO> created = request.postListWithResponseBody(getInstancesUrl(course, presentationAssessment), createDto,
                PresentationAssessmentInstanceDTO.class, HttpStatus.OK);
        PresentationAssessmentInstanceDTO individual = created.stream().filter(instance -> (TEST_PREFIX + "student1").equals(instance.student().login())).findFirst().orElseThrow();

        PresentationAssessmentInstanceRequestDTO updateDto = new PresentationAssessmentInstanceRequestDTO(individual.id(), individual.presentationDate(), 18.5, null,
                individual.student().login(), individual.language(), individual.mode(), individual.location(), individual.meetingLink(), "Assessed", null, currentUserLogin());
        request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + individual.id(), updateDto, PresentationAssessmentInstanceDTO.class, HttpStatus.OK);

        List<PresentationAssessmentInstanceDTO> result = request
                .getList(getBaseUrl(course) + "/student-rows?assessmentId=" + presentationAssessment.getId(), HttpStatus.OK, PresentationAssessmentStudentRowDTO.class).stream()
                .map(PresentationAssessmentStudentRowDTO::instance).toList();

        assertThat(result).hasSize(2);
        assertThat(result).anySatisfy(instance -> {
            assertThat(instance.student().login()).isEqualTo(TEST_PREFIX + "student1");
            assertThat(instance.resultPoints()).isEqualTo(18.5);
            assertThat(instance.remark()).isEqualTo("Assessed");
        });
        assertThat(result).anySatisfy(instance -> {
            assertThat(instance.student().login()).isEqualTo(TEST_PREFIX + "student2");
            assertThat(instance.resultPoints()).isNull();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "STUDENT1", "ADA LOVELACE", "ALPHA TALK" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getPresentationAssessmentStudentRows_shouldSearchLoginNameAndTitle(String searchTerm) throws Exception {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        student.setFirstName("Ada");
        student.setLastName("Lovelace");
        searchUserRepository.save(student);
        presentationAssessment.setTitle("Alpha talk");
        presentationAssessmentRepository.save(presentationAssessment);
        var otherAssessment = createSearchAssessment("Beta talk", false);
        var matchingInstance = createSearchInstance(presentationAssessment, "student1", null);
        createSearchInstance(otherAssessment, "student2", null);

        assertStudentRowSearch(Map.of("searchTerm", "  " + searchTerm + "  "), List.of(matchingInstance.id()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getPresentationAssessmentStudentRows_shouldSearchEmailCaseInsensitively() throws Exception {
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        student.setEmail("unique.presentation.mail@example.org");
        searchUserRepository.save(student);

        var matchingInstance = createSearchInstance(presentationAssessment, "student1", null);
        createSearchInstance(presentationAssessment, "student2", null);

        assertStudentRowSearch(Map.of("searchTerm", "UNIQUE.PRESENTATION.MAIL@EXAMPLE.ORG"), List.of(matchingInstance.id()));
    }

    @ParameterizedTest
    @ValueSource(strings = { "%", "_", "\\" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getPresentationAssessmentStudentRows_shouldSearchSpecialCharactersLiterally(String character) throws Exception {
        presentationAssessment.setTitle("Topic " + character + " special");
        presentationAssessmentRepository.save(presentationAssessment);
        var otherAssessment = createSearchAssessment("Topic X special", false);
        var matchingInstance = createSearchInstance(presentationAssessment, "student1", null);
        createSearchInstance(otherAssessment, "student2", null);

        assertStudentRowSearch(Map.of("searchTerm", character), List.of(matchingInstance.id()));
    }

    @ParameterizedTest
    @CsvSource({ "assessed,true,zero|linked", "assessed,false,pending", "linkedToExercise,true,linked", "linkedToExercise,false,pending|zero",
            "assessmentId,standalone,pending|zero" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getPresentationAssessmentStudentRows_shouldApplyIndividualFilters(String filter, String value, String expectedRows) throws Exception {
        var linkedAssessment = createSearchAssessment("Linked presentation", true);
        var pending = createSearchInstance(presentationAssessment, "student1", null);
        var zero = createSearchInstance(presentationAssessment, "student2", 0.0);
        var linked = createSearchInstance(linkedAssessment, "student1", 15.0);
        var ids = Map.of("pending", pending.id(), "zero", zero.id(), "linked", linked.id());
        var expectedIds = Arrays.stream(expectedRows.split("\\|")).map(ids::get).toList();
        String filterValue = value.equals("standalone") ? presentationAssessment.getId().toString() : value;

        assertStudentRowSearch(Map.of(filter, filterValue), expectedIds);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getPresentationAssessmentStudentRows_shouldCombineSearchAndFilters() throws Exception {
        var linkedAssessment = createSearchAssessment("Shared presentation", true);
        var otherLinkedAssessment = createSearchAssessment("Shared other presentation", true);
        presentationAssessment.setTitle("Shared standalone presentation");
        presentationAssessmentRepository.save(presentationAssessment);
        var matchingInstance = createSearchInstance(linkedAssessment, "student1", 0.0);
        createSearchInstance(linkedAssessment, "student2", null);
        createSearchInstance(otherLinkedAssessment, "student1", 15.0);
        createSearchInstance(presentationAssessment, "student2", 10.0);

        assertStudentRowSearch(Map.of("searchTerm", "SHARED", "assessmentId", linkedAssessment.getId().toString(), "assessed", "true", "linkedToExercise", "true"),
                List.of(matchingInstance.id()));
        assertStudentRowSearch(Map.of("searchTerm", "missing", "assessmentId", linkedAssessment.getId().toString(), "assessed", "true", "linkedToExercise", "true"), List.of());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void savePresentationAssessmentInstances_asTutor_shouldStoreTutorAsAssessor() throws Exception {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");

        PresentationAssessmentInstanceDTO created = createSearchInstance(presentationAssessment, "student1", 10.0);

        assertThat(created.assessor()).isEqualTo(new UserNameAndLoginDTO(tutor.getName(), tutor.getLogin()));
        assertThat(storedAssessorLogin(created.id())).isEqualTo(TEST_PREFIX + "tutor1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void savePresentationAssessmentInstances_withoutResultPoints_shouldStoreNoAssessor() throws Exception {
        PresentationAssessmentInstanceDTO created = createSearchInstance(presentationAssessment, "student1", null);

        assertThat(created.assessor()).isNull();
        assertThat(storedAssessorLogin(created.id())).isNull();
    }

    @ParameterizedTest
    @CsvSource({ "tutor1, editor1", "editor1, tutor1" })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void savePresentationAssessmentInstances_asTutorOrEditorForAnotherAssessor_shouldReturnForbidden(String login, String otherAssessor) throws Exception {
        userUtilService.changeUser(TEST_PREFIX + login);
        long instancesBeforeRequest = presentationAssessmentInstanceRepository.count();
        var dto = new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE, 10.0, null, List.of(TEST_PREFIX + "student1"), "en", PresentationAssessmentMode.IN_PERSON, "Room 1",
                null, null, null, TEST_PREFIX + otherAssessor);

        request.post(getInstancesUrl(course, presentationAssessment), dto, HttpStatus.FORBIDDEN);

        assertThat(presentationAssessmentInstanceRepository.count()).isEqualTo(instancesBeforeRequest);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updatePresentationAssessmentInstance_asTutorChangingTheAssessor_shouldReturnForbidden() throws Exception {
        PresentationAssessmentInstance instance = saveInstanceWithAssessor("student1", "editor1");

        request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + instance.getId(), gradeRequest(instance, TEST_PREFIX + "tutor1"),
                PresentationAssessmentInstanceDTO.class, HttpStatus.FORBIDDEN);

        assertThat(storedAssessorLogin(instance.getId())).isEqualTo(TEST_PREFIX + "editor1");
        assertThat(presentationAssessmentInstanceRepository.findByIdElseThrow(instance.getId()).getResultPoints()).isNull();
    }

    @ParameterizedTest
    @CsvSource({ "tutor1, editor1", "editor1, tutor1" })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updatePresentationAssessmentInstance_asTutorOrEditorForInstanceOfAnotherAssessor_shouldReturnForbidden(String login, String otherAssessor) throws Exception {
        userUtilService.changeUser(TEST_PREFIX + login);
        PresentationAssessmentInstance instance = saveInstanceWithAssessor("student1", otherAssessor);

        request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + instance.getId(), gradeRequest(instance, TEST_PREFIX + otherAssessor),
                PresentationAssessmentInstanceDTO.class, HttpStatus.FORBIDDEN);

        assertThat(storedAssessorLogin(instance.getId())).isEqualTo(TEST_PREFIX + otherAssessor);
        assertThat(presentationAssessmentInstanceRepository.findByIdElseThrow(instance.getId()).getResultPoints()).isNull();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void updatePresentationAssessmentInstance_asAdminWithoutCourseRole_shouldStoreAdminAsAssessor() throws Exception {
        PresentationAssessmentInstance instance = saveInstanceWithAssessor("student1", null);

        request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + instance.getId(), gradeRequest(instance, "admin"),
                PresentationAssessmentInstanceDTO.class, HttpStatus.OK);

        assertThat(storedAssessorLogin(instance.getId())).isEqualTo("admin");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updatePresentationAssessmentInstance_asTutorForOwnInstance_shouldRecordResult() throws Exception {
        PresentationAssessmentInstance instance = saveInstanceWithAssessor("student1", "tutor1");

        PresentationAssessmentInstanceDTO updated = request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + instance.getId(),
                gradeRequest(instance, TEST_PREFIX + "tutor1"), PresentationAssessmentInstanceDTO.class, HttpStatus.OK);

        assertThat(updated.resultPoints()).isEqualTo(10.0);
        assertThat(storedAssessorLogin(instance.getId())).isEqualTo(TEST_PREFIX + "tutor1");
    }

    @ParameterizedTest
    @ValueSource(strings = { "tutor1", "editor1" })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void updatePresentationAssessmentInstance_asTutorOrEditorWithoutAssessor_shouldStoreThemAsAssessor(String login) throws Exception {
        userUtilService.changeUser(TEST_PREFIX + login);
        PresentationAssessmentInstance instance = saveInstanceWithAssessor("student1", null);

        request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + instance.getId(), gradeRequest(instance, TEST_PREFIX + login),
                PresentationAssessmentInstanceDTO.class, HttpStatus.OK);

        assertThat(storedAssessorLogin(instance.getId())).isEqualTo(TEST_PREFIX + login);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void savePresentationAssessmentInstances_asInstructor_shouldStoreChosenAssessor() throws Exception {
        var dto = new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE, 10.0, null, List.of(TEST_PREFIX + "student1"), "en", PresentationAssessmentMode.IN_PERSON, "Room 1",
                null, null, null, TEST_PREFIX + "tutor1");

        PresentationAssessmentInstanceDTO created = request
                .postListWithResponseBody(getInstancesUrl(course, presentationAssessment), dto, PresentationAssessmentInstanceDTO.class, HttpStatus.OK).getFirst();

        assertThat(created.assessor().login()).isEqualTo(TEST_PREFIX + "tutor1");
        assertThat(storedAssessorLogin(created.id())).isEqualTo(TEST_PREFIX + "tutor1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessmentInstance_asInstructor_shouldChangeTheAssessor() throws Exception {
        PresentationAssessmentInstance instance = saveInstanceWithAssessor("student1", "tutor1");

        PresentationAssessmentInstanceDTO updated = request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + instance.getId(),
                gradeRequest(instance, TEST_PREFIX + "editor1"), PresentationAssessmentInstanceDTO.class, HttpStatus.OK);

        assertThat(updated.assessor().login()).isEqualTo(TEST_PREFIX + "editor1");
        assertThat(storedAssessorLogin(instance.getId())).isEqualTo(TEST_PREFIX + "editor1");
    }

    @ParameterizedTest
    @ValueSource(strings = { "student1", "unknown" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void savePresentationAssessmentInstances_withAssessorWhoIsNotCourseStaff_shouldReturnBadRequest(String assessorSuffix) throws Exception {
        long instancesBeforeRequest = presentationAssessmentInstanceRepository.count();
        var dto = new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE, 10.0, null, List.of(TEST_PREFIX + "student1"), "en", PresentationAssessmentMode.IN_PERSON, "Room 1",
                null, null, null, TEST_PREFIX + assessorSuffix);

        request.post(getInstancesUrl(course, presentationAssessment), dto, HttpStatus.BAD_REQUEST);

        assertThat(presentationAssessmentInstanceRepository.count()).isEqualTo(instancesBeforeRequest);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessmentInstance_afterAssessorLeftCourse_shouldKeepTheAssessor() throws Exception {
        PresentationAssessmentInstance instance = saveInstanceWithAssessor("student1", "tutor1");
        userUtilService.unenrollUserFromCourse(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"), course);

        request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + instance.getId(), gradeRequest(instance, TEST_PREFIX + "tutor1"),
                PresentationAssessmentInstanceDTO.class, HttpStatus.OK);

        assertThat(storedAssessorLogin(instance.getId())).isEqualTo(TEST_PREFIX + "tutor1");
        assertThat(presentationAssessmentInstanceRepository.findByIdElseThrow(instance.getId()).getResultPoints()).isEqualTo(10.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void savePresentationAssessmentInstances_withoutAssessor_shouldReturnBadRequest() throws Exception {
        long instancesBeforeRequest = presentationAssessmentInstanceRepository.count();
        var dto = new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE, 10.0, null, List.of(TEST_PREFIX + "student1"), "en", PresentationAssessmentMode.IN_PERSON, "Room 1",
                null, null, null, " ");

        request.post(getInstancesUrl(course, presentationAssessment), dto, HttpStatus.BAD_REQUEST);

        assertThat(presentationAssessmentInstanceRepository.count()).isEqualTo(instancesBeforeRequest);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getPresentationAssessmentStudentRows_shouldReturnTheAssessor() throws Exception {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        PresentationAssessmentInstance assessed = saveInstanceWithAssessor("student1", "tutor1");
        PresentationAssessmentInstance withoutAssessor = saveInstanceWithAssessor("student2", null);

        List<PresentationAssessmentInstanceDTO> instances = request
                .getList(getBaseUrl(course) + "/student-rows?assessmentId=" + presentationAssessment.getId(), HttpStatus.OK, PresentationAssessmentStudentRowDTO.class).stream()
                .map(PresentationAssessmentStudentRowDTO::instance).toList();

        assertThat(instances).filteredOn(instance -> instance.id().equals(assessed.getId())).singleElement()
                .satisfies(instance -> assertThat(instance.assessor()).isEqualTo(new UserNameAndLoginDTO(tutor.getName(), tutor.getLogin())));
        assertThat(instances).filteredOn(instance -> instance.id().equals(withoutAssessor.getId())).singleElement().satisfies(instance -> assertThat(instance.assessor()).isNull());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void savePresentationAssessmentInstances_asTutor_shouldRecordTheTutorAsGraderWithoutEditNote() throws Exception {
        PresentationAssessmentInstanceDTO created = createSearchInstance(presentationAssessment, "student1", 10.0);

        assertThat(created.gradeEditedBy()).isNull();
        assertThat(storedGraderLogin(created.id())).isEqualTo(TEST_PREFIX + "tutor1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessmentInstance_asInstructorEditingTheTutorsGrade_shouldNameTheInstructor() throws Exception {
        PresentationAssessmentInstance instance = saveGradedInstance("student1", "tutor1", "tutor1");

        PresentationAssessmentInstanceDTO updated = request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + instance.getId(),
                gradeRequest(instance, 8.0, TEST_PREFIX + "tutor1"), PresentationAssessmentInstanceDTO.class, HttpStatus.OK);

        assertThat(updated.gradeEditedBy().login()).isEqualTo(TEST_PREFIX + "instructor1");
        assertThat(storedGraderLogin(instance.getId())).isEqualTo(TEST_PREFIX + "instructor1");
        assertThat(storedAssessorLogin(instance.getId())).isEqualTo(TEST_PREFIX + "tutor1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessmentInstance_asInstructorEditingTheGradeAsAssessor_shouldNotNameAnEditor() throws Exception {
        PresentationAssessmentInstance instance = saveGradedInstance("student1", "tutor1", "tutor1");

        PresentationAssessmentInstanceDTO updated = request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + instance.getId(),
                gradeRequest(instance, 8.0, TEST_PREFIX + "instructor1"), PresentationAssessmentInstanceDTO.class, HttpStatus.OK);

        assertThat(updated.gradeEditedBy()).isNull();
        assertThat(storedGraderLogin(instance.getId())).isEqualTo(TEST_PREFIX + "instructor1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatePresentationAssessmentInstance_asInstructorOnlyChangingTheAssessor_shouldNameTheTutorWhoGraded() throws Exception {
        PresentationAssessmentInstance instance = saveGradedInstance("student1", "tutor1", "tutor1");

        PresentationAssessmentInstanceDTO updated = request.putWithResponseBody(getInstancesUrl(course, presentationAssessment) + "/" + instance.getId(),
                gradeRequest(instance, 10.0, TEST_PREFIX + "editor1"), PresentationAssessmentInstanceDTO.class, HttpStatus.OK);

        assertThat(updated.gradeEditedBy().login()).isEqualTo(TEST_PREFIX + "tutor1");
        assertThat(storedGraderLogin(instance.getId())).isEqualTo(TEST_PREFIX + "tutor1");
        assertThat(storedAssessorLogin(instance.getId())).isEqualTo(TEST_PREFIX + "editor1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getPresentationAssessmentStudentRows_shouldReturnWhoEditedTheGrade() throws Exception {
        PresentationAssessmentInstance edited = saveGradedInstance("student1", "tutor1", "instructor1");
        PresentationAssessmentInstance graded = saveGradedInstance("student2", "tutor1", "tutor1");

        List<PresentationAssessmentInstanceDTO> instances = request
                .getList(getBaseUrl(course) + "/student-rows?assessmentId=" + presentationAssessment.getId(), HttpStatus.OK, PresentationAssessmentStudentRowDTO.class).stream()
                .map(PresentationAssessmentStudentRowDTO::instance).toList();

        assertThat(instances).filteredOn(instance -> instance.id().equals(edited.getId())).singleElement()
                .satisfies(instance -> assertThat(instance.gradeEditedBy().login()).isEqualTo(TEST_PREFIX + "instructor1"));
        assertThat(instances).filteredOn(instance -> instance.id().equals(graded.getId())).singleElement().satisfies(instance -> assertThat(instance.gradeEditedBy()).isNull());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void searchPresentationAssessors_shouldReturnOnlyCourseStaff() throws Exception {
        List<UserNameAndLoginDTO> assessors = request.getList(getBaseUrl(course) + "/assessors?searchTerm=" + TEST_PREFIX.toUpperCase(Locale.ROOT), HttpStatus.OK,
                UserNameAndLoginDTO.class);

        assertThat(assessors).extracting(UserNameAndLoginDTO::login).containsExactlyInAnyOrder(TEST_PREFIX + "tutor1", TEST_PREFIX + "editor1", TEST_PREFIX + "instructor1");
    }

    @ParameterizedTest
    @ValueSource(strings = { "GRACE HOP", "hopper", "  Grace  " })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void searchPresentationAssessors_shouldSearchTheFullName(String searchTerm) throws Exception {
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        tutor.setFirstName("Grace");
        tutor.setLastName("Hopper");
        searchUserRepository.save(tutor);

        var query = MockMvcRequestBuilders.get(getBaseUrl(course) + "/assessors").param("searchTerm", searchTerm);
        String response = request.performMvcRequest(query).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<UserNameAndLoginDTO> assessors = request.getObjectMapper().readValue(response,
                request.getObjectMapper().getTypeFactory().constructCollectionType(List.class, UserNameAndLoginDTO.class));

        assertThat(assessors).containsExactly(new UserNameAndLoginDTO("Grace Hopper", TEST_PREFIX + "tutor1"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void searchPresentationAssessors_shouldOnlyReturnNameAndLogin() throws Exception {
        var query = MockMvcRequestBuilders.get(getBaseUrl(course) + "/assessors").param("searchTerm", TEST_PREFIX + "tutor1");

        String response = request.performMvcRequest(query).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(response).contains(TEST_PREFIX + "tutor1").doesNotContain("email").doesNotContain("@");
    }

    @ParameterizedTest
    @ValueSource(strings = { "ab", "  ab  " })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void searchPresentationAssessors_withTooShortSearchTerm_shouldReturnBadRequest(String searchTerm) throws Exception {
        request.performMvcRequest(MockMvcRequestBuilders.get(getBaseUrl(course) + "/assessors").param("searchTerm", searchTerm)).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void searchPresentationAssessors_asTutor_shouldReturnForbidden() throws Exception {
        request.getList(getBaseUrl(course) + "/assessors?searchTerm=" + TEST_PREFIX, HttpStatus.FORBIDDEN, UserNameAndLoginDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void searchPresentationAssessors_asEditor_shouldReturnForbidden() throws Exception {
        request.getList(getBaseUrl(course) + "/assessors?searchTerm=" + TEST_PREFIX, HttpStatus.FORBIDDEN, UserNameAndLoginDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void searchPresentationAssessors_withCourseSettingDisabled_shouldReturnForbidden() throws Exception {
        courseUtilService.setPresentationAssessmentsEnabled(course, false);

        request.getList(getBaseUrl(course) + "/assessors?searchTerm=" + TEST_PREFIX, HttpStatus.FORBIDDEN, UserNameAndLoginDTO.class);
    }

    private PresentationAssessment createSearchAssessment(String title, boolean linkedToExercise) {
        var assessment = new PresentationAssessment();
        assessment.setCourse(course);
        assessment.setTitle(title);
        assessment.setGradingMethod(PresentationGradingMethod.SCORE);
        assessment.setMaxPoints(20.0);
        if (linkedToExercise) {
            assessment.setExercise(textExerciseUtilService.createIndividualTextExercise(course, FIXED_DATE.minusDays(1), FIXED_DATE.plusDays(7), FIXED_DATE.plusDays(14)));
        }
        return presentationAssessmentRepository.save(assessment);
    }

    private PresentationAssessmentInstanceDTO createSearchInstance(PresentationAssessment assessment, String studentSuffix, Double points) throws Exception {
        var dto = new PresentationAssessmentInstancesBatchCreateDTO(FIXED_DATE, points, null, List.of(TEST_PREFIX + studentSuffix), "en", PresentationAssessmentMode.IN_PERSON,
                "Room 1", null, null, null, currentUserLogin());
        return request.postListWithResponseBody(getInstancesUrl(course, assessment), dto, PresentationAssessmentInstanceDTO.class, HttpStatus.OK).getFirst();
    }

    private PresentationAssessmentInstance saveInstanceWithAssessor(String studentSuffix, String assessorSuffix) {
        return presentationAssessmentInstanceRepository.save(newInstance(studentSuffix, assessorSuffix));
    }

    private PresentationAssessmentInstance saveGradedInstance(String studentSuffix, String assessorSuffix, String graderSuffix) {
        PresentationAssessmentInstance instance = newInstance(studentSuffix, assessorSuffix);
        instance.setResultPoints(10.0);
        instance.setGradedBy(userUtilService.getUserByLogin(TEST_PREFIX + graderSuffix));
        return presentationAssessmentInstanceRepository.save(instance);
    }

    private PresentationAssessmentInstance newInstance(String studentSuffix, String assessorSuffix) {
        var instance = new PresentationAssessmentInstance();
        instance.setPresentationAssessment(presentationAssessment);
        instance.setStudent(userUtilService.getUserByLogin(TEST_PREFIX + studentSuffix));
        instance.setAssessor(assessorSuffix == null ? null : userUtilService.getUserByLogin(TEST_PREFIX + assessorSuffix));
        instance.setPresentationDate(FIXED_DATE);
        instance.setLanguage("en");
        instance.setMode(PresentationAssessmentMode.IN_PERSON);
        return instance;
    }

    private PresentationAssessmentInstanceRequestDTO gradeRequest(PresentationAssessmentInstance instance, double points, String assessorLogin) {
        return new PresentationAssessmentInstanceRequestDTO(instance.getId(), FIXED_DATE, points, null, instance.getStudent().getLogin(), "en",
                PresentationAssessmentMode.IN_PERSON, null, null, null, null, assessorLogin);
    }

    private PresentationAssessmentInstanceRequestDTO gradeRequest(PresentationAssessmentInstance instance, String assessorLogin) {
        return gradeRequest(instance, 10.0, assessorLogin);
    }

    private String storedGraderLogin(long instanceId) {
        User gradedBy = presentationAssessmentInstanceRepository
                .findByIdAndPresentationAssessmentIdAndPresentationAssessmentCourseId(instanceId, presentationAssessment.getId(), course.getId()).orElseThrow().getGradedBy();
        return gradedBy == null ? null : gradedBy.getLogin();
    }

    private String storedAssessorLogin(long instanceId) {
        User assessor = presentationAssessmentInstanceRepository
                .findByIdAndPresentationAssessmentIdAndPresentationAssessmentCourseId(instanceId, presentationAssessment.getId(), course.getId()).orElseThrow().getAssessor();
        return assessor == null ? null : assessor.getLogin();
    }

    private void assertStudentRowSearch(Map<String, String> parameters, List<Long> expectedIds) throws Exception {
        var query = MockMvcRequestBuilders.get(getBaseUrl(course) + "/student-rows").param("size", "20");
        parameters.forEach(query::param);
        var result = request.performMvcRequest(query).andExpect(status().isOk()).andReturn();
        List<PresentationAssessmentStudentRowDTO> rows = request.getObjectMapper().readValue(result.getResponse().getContentAsString(),
                request.getObjectMapper().getTypeFactory().constructCollectionType(List.class, PresentationAssessmentStudentRowDTO.class));

        assertThat(rows).extracting(row -> row.instance().id()).containsExactlyInAnyOrderElementsOf(expectedIds);
        assertThat(result.getResponse().getHeader("X-Total-Count")).isEqualTo(Integer.toString(expectedIds.size()));
    }

    private String getBaseUrl(Course course) {
        return BASE_URL + course.getId() + "/presentation-assessments";
    }

    private String getAssessmentUrl(Course course, PresentationAssessment presentationAssessment) {
        return getBaseUrl(course) + "/" + presentationAssessment.getId();
    }

    private String getInstancesUrl(Course course, PresentationAssessment presentationAssessment) {
        return getAssessmentUrl(course, presentationAssessment) + "/instances";
    }

    /**
     * The client fills in the signed-in user as the assessor, so the requests of these tests do the same.
     */
    private static String currentUserLogin() {
        return SecurityUtils.getCurrentUserLogin().orElseThrow();
    }

}
