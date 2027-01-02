package de.tum.cit.aet.artemis.programming;

import static de.tum.cit.aet.artemis.core.config.Constants.ARTEMIS_FILE_PATH_PREFIX;
import static de.tum.cit.aet.artemis.core.util.QueryCountAssert.assertThatDb;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.mockStatic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.assertj.core.data.Offset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.audit.AuditEvent;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import tools.jackson.core.type.TypeReference;

import de.tum.cit.aet.artemis.account.domain.Organization;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.dto.OrganizationDTO;
import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.domain.LLMTokenUsageRequest;
import de.tum.cit.aet.artemis.admin.domain.LLMTokenUsageTrace;
import de.tum.cit.aet.artemis.admin.repository.CustomAuditEventRepository;
import de.tum.cit.aet.artemis.admin.service.export.CourseExamExportService;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Complaint;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintResponse;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackDTO;
import de.tum.cit.aet.artemis.assessment.dto.ResultDTO;
import de.tum.cit.aet.artemis.assessment.dto.UserNameAndLoginDTO;
import de.tum.cit.aet.artemis.assessment.test_repository.ComplaintTestRepository;
import de.tum.cit.aet.artemis.assessment.util.ComplaintUtilService;
import de.tum.cit.aet.artemis.atlas.competency.util.CompetencyProgressUtilService;
import de.tum.cit.aet.artemis.atlas.competency.util.CompetencyUtilService;
import de.tum.cit.aet.artemis.atlas.competency.util.PrerequisiteUtilService;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.Prerequisite;
import de.tum.cit.aet.artemis.atlas.repository.CourseLearnerProfileRepository;
import de.tum.cit.aet.artemis.atlas.test_repository.CompetencyProgressTestRepository;
import de.tum.cit.aet.artemis.communication.domain.ConversationParticipant;
import de.tum.cit.aet.artemis.communication.domain.DefaultChannelType;
import de.tum.cit.aet.artemis.communication.dto.ChannelDTO;
import de.tum.cit.aet.artemis.communication.test_repository.ConversationParticipantTestRepository;
import de.tum.cit.aet.artemis.communication.test_repository.ConversationTestRepository;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.domain.UserCourseRole;
import de.tum.cit.aet.artemis.core.dto.DomainObjectDTO;
import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.dto.StatsForDashboardDTO;
import de.tum.cit.aet.artemis.core.dto.StudentDTO;
import de.tum.cit.aet.artemis.core.dto.TutorLeaderboardDTO;
import de.tum.cit.aet.artemis.core.dto.UserDTO;
import de.tum.cit.aet.artemis.core.dto.UserPublicInfoDTO;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.test_repository.LLMTokenUsageRequestTestRepository;
import de.tum.cit.aet.artemis.core.test_repository.LLMTokenUsageTraceTestRepository;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.core.util.CourseFactory;
import de.tum.cit.aet.artemis.core.util.CourseRequestUtilService;
import de.tum.cit.aet.artemis.core.util.FileSystemLocation;
import de.tum.cit.aet.artemis.core.util.PageableSearchUtilService;
import de.tum.cit.aet.artemis.core.util.TestEntityStore;
import de.tum.cit.aet.artemis.core.util.TestResourceUtils;
import de.tum.cit.aet.artemis.core.util.TimeUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseAthenaConfig;
import de.tum.cit.aet.artemis.course.domain.CourseConfiguration;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.course.dto.CourseAccessStateDTO;
import de.tum.cit.aet.artemis.course.dto.CourseAssessmentDashboardDTO;
import de.tum.cit.aet.artemis.course.dto.CourseAvailableTabsDTO;
import de.tum.cit.aet.artemis.course.dto.CourseCreateDTO;
import de.tum.cit.aet.artemis.course.dto.CourseDashboardDTO;
import de.tum.cit.aet.artemis.course.dto.CourseDashboardExerciseDTO;
import de.tum.cit.aet.artemis.course.dto.CourseExercisesForOverviewDTO;
import de.tum.cit.aet.artemis.course.dto.CourseExistingExerciseDetailsDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForArchiveDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForDashboardDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForEnrollmentDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForImportDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForOverviewDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForQuizSelectionDTO;
import de.tum.cit.aet.artemis.course.dto.CourseManagementDTO;
import de.tum.cit.aet.artemis.course.dto.CourseManagementDetailViewDTO;
import de.tum.cit.aet.artemis.course.dto.CourseManagementOverviewDTO;
import de.tum.cit.aet.artemis.course.dto.CourseMemberDTO;
import de.tum.cit.aet.artemis.course.dto.CourseWithContentDTO;
import de.tum.cit.aet.artemis.course.dto.CourseWithExercisesDTO;
import de.tum.cit.aet.artemis.course.dto.CourseWithIdDTO;
import de.tum.cit.aet.artemis.course.dto.CourseWithOrganizationsDTO;
import de.tum.cit.aet.artemis.course.dto.CoursesForDashboardDTO;
import de.tum.cit.aet.artemis.course.dto.LockedCourseSubmissionDTO;
import de.tum.cit.aet.artemis.course.dto.OnlineCourseDTO;
import de.tum.cit.aet.artemis.course.repository.CourseConfigurationRepository;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamUser;
import de.tum.cit.aet.artemis.exam.test_repository.ExamUserTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamFactory;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationOverviewDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionOverviewDTO;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.team.TeamUtilService;
import de.tum.cit.aet.artemis.exercise.test_repository.ParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.exercise.util.AsyncDeletionTestUtilService;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.fileupload.util.ZipFileTestUtilService;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.ExerciseSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityWeaviateService;
import de.tum.cit.aet.artemis.globalsearch.service.WeaviateService;
import de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil;
import de.tum.cit.aet.artemis.lecture.test_repository.LectureTestRepository;
import de.tum.cit.aet.artemis.lti.domain.LtiPlatformConfiguration;
import de.tum.cit.aet.artemis.lti.domain.OnlineCourseConfiguration;
import de.tum.cit.aet.artemis.lti.dto.OnlineCourseConfigurationDTO;
import de.tum.cit.aet.artemis.lti.test_repository.LtiPlatformConfigurationTestRepository;
import de.tum.cit.aet.artemis.lti.test_repository.OnlineCourseConfigurationTestRepository;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseResponseDTO;
import de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil;
import de.tum.cit.aet.artemis.quiz.domain.QuizBatch;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizMode;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseUtilService;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.dto.ComplaintResponseRequestDTO;
import de.tum.cit.aet.artemis.text.dto.TextAssessmentUpdateDTO;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorParticipationStatus;
import de.tum.cit.aet.artemis.tutorialgroup.test_repository.TutorialGroupRegistrationTestRepository;
import de.tum.cit.aet.artemis.tutorialgroup.test_repository.TutorialGroupTestRepository;
import de.tum.cit.aet.artemis.tutorialgroup.util.TutorialGroupUtilService;

class CourseLocalVCJenkinsIntegrationTest extends AbstractProgrammingIntegrationJenkinsLocalVCBatchTest {

    private static final String TEST_PREFIX = "courselocalvcjenkins";

    private static final String OTHER_PREFIX = TEST_PREFIX + "other";

    private static final int NUMBER_OF_STUDENTS = 8;

    private static final int NUMBER_OF_TUTORS = 5;

    private static final int NUMBER_OF_EDITORS = 1;

    private static final int NUMBER_OF_INSTRUCTORS = 1;

    @Autowired
    private CourseRequestUtilService courseRequestUtilService;

    @Value("${artemis.course-archives-path}")
    private Path courseArchivesDirPath;

    @Autowired
    private TestEntityStore testEntityStore;

    @Autowired
    private AsyncDeletionTestUtilService asyncDeletionTestUtilService;

    @Autowired
    private LectureTestRepository lectureRepository;

    @Autowired
    private CustomAuditEventRepository auditEventRepository;

    @Autowired
    private UserCourseRoleTestRepository userCourseRoleTestRepository;

    @Autowired
    private ZipFileTestUtilService zipFileTestUtilService;

    @Autowired
    private SubmissionTestRepository submissionTestRepository;

    @Autowired
    private ComplaintTestRepository complaintRepository;

    @Autowired
    private CourseExamExportService courseExamExportService;

    @Autowired
    private ComplaintUtilService complaintUtilService;

    @Autowired
    private OnlineCourseConfigurationTestRepository onlineCourseConfigurationRepository;

    @Autowired
    private LtiPlatformConfigurationTestRepository ltiPlatformConfigurationRepository;

    @Autowired
    private ExamUserTestRepository examUserRepository;

    @Autowired
    private ConversationTestRepository conversationRepository;

    @Autowired
    private ConversationParticipantTestRepository conversationParticipantRepository;

    @Autowired
    private ParticipationTestRepository participationTestRepository;

    @Autowired
    private CompetencyUtilService competencyUtilService;

    @Autowired
    private PrerequisiteUtilService prerequisiteUtilService;

    @Autowired
    private TeamUtilService teamUtilService;

    @Autowired
    private QuizExerciseUtilService quizExerciseUtilService;

    @Autowired
    private PageableSearchUtilService pageableSearchUtilService;

    @Autowired
    private LLMTokenUsageTraceTestRepository llmTokenUsageTraceRepository;

    @Autowired
    private LLMTokenUsageRequestTestRepository llmTokenUsageRequestRepository;

    @Autowired
    private CompetencyProgressUtilService competencyProgressUtilService;

    @Autowired
    private CompetencyProgressTestRepository competencyProgressRepository;

    @Autowired
    private CourseLearnerProfileRepository courseLearnerProfileRepository;

    @Autowired(required = false)
    private WeaviateService weaviateService;

    @Autowired(required = false)
    private SearchableEntityWeaviateService searchableEntityWeaviateService;

    @Autowired
    private TutorialGroupUtilService tutorialGroupUtilService;

    @Autowired
    private TutorialGroupTestRepository tutorialGroupRepository;

    @Autowired
    private TutorialGroupRegistrationTestRepository tutorialGroupRegistrationRepository;

    @Autowired
    private CourseConfigurationRepository courseConfigurationRepository;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(TEST_PREFIX, NUMBER_OF_STUDENTS, NUMBER_OF_TUTORS, NUMBER_OF_EDITORS, NUMBER_OF_INSTRUCTORS);

        // Add users that are not in the course
        userUtilService.createAndSaveUser(OTHER_PREFIX + "tutor6");
        userUtilService.createAndSaveUser(OTHER_PREFIX + "instructor2");
        userUtilService.createAndSaveUser(OTHER_PREFIX + "custom1");
        userUtilService.createAndSaveUser("ab12cde");
        jenkinsRequestMockProvider.enableMockingOfRequests();
    }

    @AfterEach
    void resetClock() {
        TimeUtil.resetClock();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithPermission() throws Exception {
        assertThatThrownBy(() -> courseRepository.findByIdElseThrow(Long.MAX_VALUE)).isInstanceOf(EntityNotFoundException.class);
        assertThatThrownBy(() -> courseRepository.findByIdWithExercisesAndExerciseDetailsAndLecturesElseThrow(Long.MAX_VALUE)).isInstanceOf(EntityNotFoundException.class);
        assertThatThrownBy(() -> courseRepository.findWithEagerOrganizationsElseThrow(Long.MAX_VALUE)).isInstanceOf(EntityNotFoundException.class);
        assertThatThrownBy(() -> courseRepository.findByIdWithEagerExercisesElseThrow(Long.MAX_VALUE)).isInstanceOf(EntityNotFoundException.class);

        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());

        var result = request.performMvcRequest(courseRequestUtilService.buildCreateCourse(course)).andExpect(status().isCreated()).andReturn();
        long createdCourseId = objectMapper.readValue(result.getResponse().getContentAsString(), DomainObjectDTO.class).id();
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/api/admin/courses/" + createdCourseId);
        Course createdCourse = courseRepository.findByIdElseThrow(createdCourseId);
        assertThat(createdCourse.getTitle()).isEqualTo(course.getTitle());
        assertThat(createdCourse.getShortName()).isEqualTo(course.getShortName());
        CourseConfiguration createdConfiguration = courseConfigurationRepository.findByCourseId(createdCourseId).orElseThrow();
        assertThat(createdConfiguration.isGradeRelevant()).isTrue();
        assertThat(createdConfiguration.isDataRetentionHold()).isFalse();
        // Note: The old test for creating a course with an ID is no longer needed since the CourseCreateDTO
        // doesn't include an ID field - the server-side always creates a new entity with a fresh ID.
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithSameShortName() throws Exception {
        Course course1 = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course1.setShortName("shortName");

        assertThat(courseRepository.findByIdElseThrow(createCourseAndGetId(courseRequestUtilService.buildCreateCourse(course1)))).isNotNull();

        Course course2 = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course2.setShortName("shortName");
        request.performMvcRequest(courseRequestUtilService.buildCreateCourse(course2)).andExpect(status().isBadRequest());
        assertThat(courseRepository.findAllByShortName(course2.getShortName())).as("Course has not been stored").hasSize(1);
    }

    private void testCreateCourseWithNegativeValue(Course course) throws Exception {
        request.performMvcRequest(courseRequestUtilService.buildCreateCourse(course)).andExpect(status().isBadRequest());
        List<Course> repoContent = courseRepository.findAllByShortName(course.getShortName());
        assertThat(repoContent).as("Course has not been stored").isEmpty();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithNegativeMaxComplainNumber() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course.setMaxComplaints(-1);
        testCreateCourseWithNegativeValue(course);
    }

    // Tests that the three fields the data-protection features depend on cannot be omitted.
    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithoutStartDate() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course.setStartDate(null);
        request.performMvcRequest(courseRequestUtilService.buildCreateCourse(course)).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithoutEndDate() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course.setEndDate(null);
        request.performMvcRequest(courseRequestUtilService.buildCreateCourse(course)).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithoutSemester() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course.setSemester(null);
        request.performMvcRequest(courseRequestUtilService.buildCreateCourse(course)).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithNegativeMaxComplainTimeDays() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course.setMaxComplaintTimeDays(-1);
        testCreateCourseWithNegativeValue(course);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithNegativeMaxTeamComplainNumber() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course.setMaxTeamComplaints(-1);
        testCreateCourseWithNegativeValue(course);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithNegativeMaxComplaintTextLimit() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course.setMaxComplaintTextLimit(-1);
        testCreateCourseWithNegativeValue(course);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithNegativeMaxComplaintResponseTextLimit() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course.setMaxComplaintResponseTextLimit(-1);
        testCreateCourseWithNegativeValue(course);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithTooHighMaxPoints() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course.setMaxPoints(10000);
        testCreateCourseWithNegativeValue(course);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithNegativeMaxPoints() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course.setMaxPoints(-1);
        testCreateCourseWithNegativeValue(course);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithTooHighPresentationScore() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course.setPresentationScore(10000);
        testCreateCourseWithNegativeValue(course);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithNegativePresentationScore() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course.setPresentationScore(-1);
        testCreateCourseWithNegativeValue(course);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateCourseWithTooHighMaxPoints() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        course.setStartDate(ZonedDateTime.now().minusDays(5));
        course.setEndDate(ZonedDateTime.now().plusDays(5));
        course.setMaxPoints(10000);
        request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(course.getId(), course)).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateCourseWithMaxPointsAtLimit() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        course.setStartDate(ZonedDateTime.now().minusDays(5));
        course.setEndDate(ZonedDateTime.now().plusDays(5));
        course.setMaxPoints(9999);
        request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(course.getId(), course)).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateCourseWithPresentationScoreAtLimit() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        course.setStartDate(ZonedDateTime.now().minusDays(5));
        course.setEndDate(ZonedDateTime.now().plusDays(5));
        course.setPresentationScore(100);
        request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(course.getId(), course)).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateCourseWithPresentationScoreAboveLimit() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        course.setStartDate(ZonedDateTime.now().minusDays(5));
        course.setEndDate(ZonedDateTime.now().plusDays(5));
        course.setPresentationScore(101);
        request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(course.getId(), course)).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateCourseWithMaxPointsZero() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        course.setStartDate(ZonedDateTime.now().minusDays(5));
        course.setEndDate(ZonedDateTime.now().plusDays(5));
        course.setMaxPoints(0);
        request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(course.getId(), course)).andExpect(status().isBadRequest());
    }

    // Test: the update endpoint runs @Valid on CourseUpdateDTO, so a blank semester (@NotBlank) must be rejected
    // through the real REST endpoint, not just via the Course domain object's own validateSemester().
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateCourseWithBlankSemester() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        course.setStartDate(ZonedDateTime.now().minusDays(5));
        course.setEndDate(ZonedDateTime.now().plusDays(5));
        course.setSemester("   ");
        request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(course.getId(), course)).andExpect(status().isBadRequest());
    }

    // Test: a name the server cannot interpret is not stored, although a browser would accept it case-insensitively.
    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithUnsupportedTimeZone() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course.setTimeZone("europe/berlin");
        request.performMvcRequest(courseRequestUtilService.buildCreateCourse(course)).andExpect(status().isBadRequest());
        assertThat(courseRepository.findAllByShortName(course.getShortName())).as("Course has not been stored").isEmpty();
    }

    // Test: names that some browsers leave out of their own lists, such as the renamed Europe/Kyiv, are accepted.
    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithTimeZoneMissingFromBrowserLists() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course.setTimeZone("Europe/Kyiv");
        long createdCourseId = createCourseAndGetId(courseRequestUtilService.buildCreateCourse(course));
        assertThat(courseRepository.findByIdElseThrow(createdCourseId).getTimeZone()).isEqualTo("Europe/Kyiv");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateCourseWithUnsupportedTimeZone() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        course.setStartDate(ZonedDateTime.now().minusDays(5));
        course.setEndDate(ZonedDateTime.now().plusDays(5));
        course.setTimeZone("Mars/Olympus_Mons");
        request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(course.getId(), course)).andExpect(status().isBadRequest());
        assertThat(courseRepository.findByIdElseThrow(course.getId()).getTimeZone()).isNotEqualTo("Mars/Olympus_Mons");
    }

    // Test: a course stored with a time zone the server does not know stays editable as long as the time zone is kept.
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateCourseKeepingAnUnsupportedTimeZone() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        course.setStartDate(ZonedDateTime.now().minusDays(5));
        course.setEndDate(ZonedDateTime.now().plusDays(5));
        course.setTimeZone("Legacy/Zone");
        course = testEntityStore.store(course);
        course.setTitle("Renamed with a legacy time zone");
        request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(course.getId(), course)).andExpect(status().isOk());
        Course updatedCourse = courseRepository.findByIdElseThrow(course.getId());
        assertThat(updatedCourse.getTitle()).isEqualTo("Renamed with a legacy time zone");
        assertThat(updatedCourse.getTimeZone()).isEqualTo("Legacy/Zone");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetSupportedTimeZones() throws Exception {
        List<String> timeZones = request.getList("/api/course/time-zones", HttpStatus.OK, String.class);
        assertThat(timeZones).contains("UTC", "Etc/UTC", "Europe/Kyiv", "Europe/Kiev", "Europe/Berlin").doesNotContain("SystemV/EST5", "europe/berlin").isSorted();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetSupportedTimeZonesAsStudent() throws Exception {
        // the time zones are static data, so every authenticated user may read them
        List<String> timeZones = request.getList("/api/course/time-zones", HttpStatus.OK, String.class);
        assertThat(timeZones).contains("UTC", "Europe/Berlin");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithModifiedMaxComplainTimeDaysAndMaxComplains() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());

        course.setMaxComplaintTimeDays(0);
        course.setMaxComplaints(1);
        course.setMaxTeamComplaints(0);
        course.setMaxRequestMoreFeedbackTimeDays(0);
        request.performMvcRequest(courseRequestUtilService.buildCreateCourse(course)).andExpect(status().isBadRequest());
        List<Course> repoContent = courseRepository.findAllByShortName(course.getShortName());
        assertThat(repoContent).as("Course has not been stored").isEmpty();

        // change configuration
        course.setMaxComplaintTimeDays(1);
        course.setMaxComplaints(0);
        request.performMvcRequest(courseRequestUtilService.buildCreateCourse(course)).andExpect(status().isBadRequest());
        repoContent = courseRepository.findAllByShortName(course.getShortName());
        assertThat(repoContent).as("Course has not been stored").isEmpty();

        // change configuration again
        course.setMaxComplaintTimeDays(0);
        course.setMaxRequestMoreFeedbackTimeDays(-1);
        request.performMvcRequest(courseRequestUtilService.buildCreateCourse(course)).andExpect(status().isBadRequest());
        repoContent = courseRepository.findAllByShortName(course.getShortName());
        assertThat(repoContent).as("Course has not been stored").isEmpty();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithOptions() throws Exception {
        // Generate POST Request Body with maxComplaints = 5, maxComplaintTimeDays = 14, communication = false, messaging = true
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>(), 5, 5, 14, 2000, 2000, false, false, 0);

        Course getFromRepo = courseRepository.findByIdElseThrow(createCourseAndGetId(courseRequestUtilService.buildCreateCourse(course)));
        assertThat(getFromRepo.getMaxComplaints()).as("Course has right maxComplaints Value").isEqualTo(5);
        assertThat(getFromRepo.getMaxComplaintTimeDays()).as("Course has right maxComplaintTimeDays Value").isEqualTo(14);
        assertThat(getFromRepo.getCourseInformationSharingConfiguration()).as("Course has right information sharing config value")
                .isEqualTo(CourseInformationSharingConfiguration.DISABLED);
        assertThat(getFromRepo.getRequestMoreFeedbackEnabled()).as("Course has right requestMoreFeedbackEnabled value").isFalse();

        // Test edit course
        course.setId(getFromRepo.getId());
        course.setMaxComplaints(1);
        course.setMaxComplaintTimeDays(7);
        course.setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
        course.setMaxRequestMoreFeedbackTimeDays(7);
        MvcResult result = request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(getFromRepo.getId(), course)).andExpect(status().isOk()).andReturn();
        CourseManagementDTO updatedCourse = objectMapper.readValue(result.getResponse().getContentAsString(), CourseManagementDTO.class);
        assertThat(updatedCourse.maxComplaints()).as("maxComplaints Value updated successfully").isEqualTo(course.getMaxComplaints());
        assertThat(updatedCourse.maxComplaintTimeDays()).as("maxComplaintTimeDays Value updated successfully").isEqualTo(course.getMaxComplaintTimeDays());
        assertThat(updatedCourse.courseInformationSharingConfiguration()).as("information sharing config value updated successfully")
                .isEqualTo(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
        assertThat(updatedCourse.maxRequestMoreFeedbackTimeDays()).as("maxRequestMoreFeedbackTimeDays Value updated successfully")
                .isEqualTo(course.getMaxRequestMoreFeedbackTimeDays());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testDeleteCourseWithPermission() throws Exception {
        List<Course> courses = new ArrayList<>(courseUtilService.createEnrolledCoursesWithExercisesAndLectures(TEST_PREFIX, true, 5));
        Course course3 = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(8), ZonedDateTime.now().minusDays(4), new HashSet<>(), true);
        course3 = courseRepository.save(course3);
        courses.add(course3);
        addConversationsToCourse(course3);
        examUtilService.addExamWithExerciseGroup(courses.getFirst(), true);

        // Create additional test data for deletion verification
        User student1 = userRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        Course testCourse = courses.getFirst();

        // Create LLM token usage traces for the course
        createLLMTokenUsageTraceForCourse(testCourse, student1);

        competencyProgressUtilService.createCompetencyProgress(competencyUtilService.createCompetency(testCourse), student1, 0.5, 0.7);
        learnerProfileUtilService.createCourseLearnerProfileForUsers(TEST_PREFIX, Set.of(testCourse));

        // mock certain requests
        for (Course course : courses) {
            for (Exercise exercise : course.getExercises()) {
                if (exercise instanceof final ProgrammingExercise programmingExercise) {
                    final String projectKey = programmingExercise.getProjectKey();
                    programmingExerciseParticipationUtilService.addTemplateAndSolutionParticipation(programmingExercise);
                    mockDeleteBuildPlan(projectKey, programmingExercise.getTemplateBuildPlanId(), false);
                    mockDeleteBuildPlan(projectKey, programmingExercise.getSolutionBuildPlanId(), false);
                    mockDeleteBuildPlanProject(projectKey, false);
                }
            }
        }

        // Insert exercises into Weaviate before deletion to verify cleanup
        List<Long> allExerciseIds = new ArrayList<>();
        for (Course course : courses) {
            for (Exercise exercise : course.getExercises()) {
                allExerciseIds.add(exercise.getId());
                if (searchableEntityWeaviateService != null) {
                    searchableEntityWeaviateService.upsertExerciseAsync(ExerciseSearchableEntityDTO.fromExercise(exercise));
                }
            }
        }

        // Indexing is asynchronous, so wait for it to land before deleting. An upsert that completes after the
        // deletion has swept the collection would leave a row the deletion can no longer remove.
        for (Long exerciseId : allExerciseIds) {
            WeaviateTestUtil.awaitExerciseInWeaviate(weaviateService, exerciseId);
        }

        for (Course course : courses) {
            if (!course.getExercises().isEmpty()) {
                groupNotificationService.notifyStudentAndEditorAndInstructorGroupAboutExerciseUpdate(course.getExercises().iterator().next(), null);
            }
            request.delete("/api/admin/courses/" + course.getId(), HttpStatus.ACCEPTED);
            asyncDeletionTestUtilService.awaitCourseDeletion(course.getId());
        }

        // Verify exercises are removed from Weaviate after course deletion
        for (Long exerciseId : allExerciseIds) {
            WeaviateTestUtil.assertExerciseNotInWeaviate(weaviateService, exerciseId);
        }

        for (Course course : courses) {
            assertThat(courseRepository.findById(course.getId())).as("All courses deleted").isEmpty();
            // assertThat(notificationRepo.findAll()).as("All notifications are deleted").isEmpty(); // TODO: Readd this and check only for notifications of course
            assertThat(examRepository.findByCourseId(course.getId())).as("All exams are deleted").isEmpty();
            assertThat(exerciseRepository.findAllExercisesByCourseId(course.getId())).as("All Exercises are deleted").isEmpty();
            assertThat(lectureRepository.findAllByCourseId(course.getId())).as("All Lectures are deleted").isEmpty();
            assertThat(conversationRepository.findAllByCourseId(course.getId())).as("All Conversations are deleted").isEmpty();

            // Verify new data is also deleted
            assertThat(llmTokenUsageTraceRepository.findAllByCourseId(course.getId())).as("All LLM token usage traces are deleted").isEmpty();
            assertThat(llmTokenUsageRequestRepository.findAllByTraceCourseId(course.getId())).as("All LLM token usage requests are deleted").isEmpty();

            assertThat(competencyProgressRepository.countByCourseId(course.getId())).as("All competency progress is deleted").isZero();

            assertThat(courseLearnerProfileRepository.countByCourseId(course.getId())).as("All course learner profiles are deleted").isZero();
        }
    }

    /**
     * Creates an LLM token usage trace with associated requests for a course.
     * This tests that both traces and their child requests are properly deleted
     * when deleting a course (avoiding foreign key constraint violations).
     *
     * @param course  the course
     * @param student the user
     */
    private void createLLMTokenUsageTraceForCourse(Course course, User student) {
        var trace = new LLMTokenUsageTrace();
        trace.setCourseId(course.getId());
        trace.setUserId(student.getId());
        trace.setServiceType(LLMServiceType.IRIS);
        trace = llmTokenUsageTraceRepository.save(trace);

        // Create associated LLM token usage requests to test proper cascade deletion
        var request1 = new LLMTokenUsageRequest();
        request1.setModel("gpt-4");
        request1.setNumInputTokens(100);
        request1.setNumOutputTokens(50);
        request1.setServicePipelineId("test-pipeline");
        request1.setTrace(trace);
        llmTokenUsageRequestRepository.save(request1);

        var request2 = new LLMTokenUsageRequest();
        request2.setModel("gpt-3.5-turbo");
        request2.setNumInputTokens(200);
        request2.setNumOutputTokens(100);
        request2.setServicePipelineId("test-pipeline");
        request2.setTrace(trace);
        llmTokenUsageRequestRepository.save(request2);
    }

    private void addConversationsToCourse(Course course3) throws Exception {
        var channelDTO = new ChannelDTO();
        channelDTO.setName("name test");
        channelDTO.setIsPublic(true);
        channelDTO.setIsAnnouncementChannel(false);
        channelDTO.setDescription("general channel");

        var chat = request.postWithResponseBody("/api/communication/courses/" + course3.getId() + "/channels", channelDTO, ChannelDTO.class, HttpStatus.CREATED);
        var user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");

        var participant = new ConversationParticipant();
        participant.setConversation(conversationRepository.findByIdElseThrow(chat.getId()));
        participant.setIsModerator(false);
        participant.setUser(user);
        conversationParticipantRepository.save(participant);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testResetCourseWithPermission() throws Exception {
        // Create course with TEST_PREFIX so TEST_PREFIX users are enrolled via UCR
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        Long courseId = course.getId();

        // Add a text exercise with participations
        TextExercise textExercise = textExerciseUtilService.createIndividualTextExercise(course, ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(1),
                ZonedDateTime.now().plusDays(2));

        // Verify initial state via UCR (group-string checks removed — auth is via user_course_role)
        List<UserCourseRole> studentsBefore = userCourseRoleTestRepository.findByCourse_IdAndRole(courseId, CourseRole.STUDENT);
        List<UserCourseRole> tutorsBefore = userCourseRoleTestRepository.findByCourse_IdAndRole(courseId, CourseRole.TEACHING_ASSISTANT);
        List<UserCourseRole> editorsBefore = userCourseRoleTestRepository.findByCourse_IdAndRole(courseId, CourseRole.EDITOR);
        List<UserCourseRole> instructorsBefore = userCourseRoleTestRepository.findByCourse_IdAndRole(courseId, CourseRole.INSTRUCTOR);

        assertThat(studentsBefore).as("Course has students before reset").isNotEmpty();
        assertThat(tutorsBefore).as("Course has tutors before reset").isNotEmpty();
        assertThat(editorsBefore).as("Course has editors before reset").isNotEmpty();
        assertThat(instructorsBefore).as("Course has instructors before reset").isNotEmpty();

        // Create tutorial group with registrations
        User student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        User tutor1 = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        tutorialGroupUtilService.createTutorialGroup(courseId, "Test Tutorial Group", "Test Info", 10, false, "Test Campus", "en", tutor1, Set.of(student1));
        assertThat(tutorialGroupRegistrationRepository.findRegistrationsForCourseExport(courseId)).as("Tutorial group has registrations before reset").isNotEmpty();

        // Perform reset (use postWithoutLocation since reset endpoint returns 200 OK without location header)
        request.postWithoutLocation("/api/admin/courses/" + courseId + "/reset", null, HttpStatus.OK, null);

        // Verify course structure is preserved
        assertThat(courseRepository.findById(courseId)).as("Course still exists after reset").isPresent();
        assertThat(exerciseRepository.findAllExercisesByCourseId(courseId)).as("Exercises still exist after reset").isNotEmpty();

        // Verify students are unenrolled (UCR entries removed by reset)
        List<UserCourseRole> studentsAfter = userCourseRoleTestRepository.findByCourse_IdAndRole(courseId, CourseRole.STUDENT);
        assertThat(studentsAfter).as("Students are unenrolled after reset").isEmpty();

        // Verify tutors are removed
        List<UserCourseRole> tutorsAfter = userCourseRoleTestRepository.findByCourse_IdAndRole(courseId, CourseRole.TEACHING_ASSISTANT);
        assertThat(tutorsAfter).as("Tutors are removed after reset").isEmpty();

        // Verify editors are removed
        List<UserCourseRole> editorsAfter = userCourseRoleTestRepository.findByCourse_IdAndRole(courseId, CourseRole.EDITOR);
        assertThat(editorsAfter).as("Editors are removed after reset").isEmpty();

        // Verify instructors are preserved (reset only removes STUDENT/TA/EDITOR)
        List<UserCourseRole> instructorsAfter = userCourseRoleTestRepository.findByCourse_IdAndRole(courseId, CourseRole.INSTRUCTOR);
        assertThat(instructorsAfter).as("Instructors are preserved after reset").isNotEmpty();
        assertThat(instructorsAfter).as("Same number of instructors as before reset").hasSameSizeAs(instructorsBefore);

        // Verify tutorial group definitions are preserved but registrations are deleted
        assertThat(tutorialGroupRepository.findAllByCourseId(courseId)).as("Tutorial group definitions are preserved after reset").isNotEmpty();
        assertThat(tutorialGroupRegistrationRepository.findRegistrationsForCourseExport(courseId)).as("Tutorial group registrations are deleted after reset").isEmpty();

        // Verify audit event was created
        List<AuditEvent> auditEvents = auditEventRepository.find("admin", Instant.now().minusSeconds(20), Constants.RESET_COURSE);
        AuditEvent auditEvent = auditEvents.stream().max(Comparator.comparing(AuditEvent::getTimestamp)).orElse(null);
        assertThat(auditEvent).as("Reset course audit event was created").isNotNull();
        assertThat(auditEvent.getData()).as("Correct Event Data").containsEntry("course", course.getTitle());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testResetCourseWithoutPermission() throws Exception {
        Course course = courseUtilService.createCourse();
        request.postWithoutLocation("/api/admin/courses/" + course.getId() + "/reset", null, HttpStatus.FORBIDDEN, null);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testResetCourseNotFound() throws Exception {
        request.postWithoutLocation("/api/admin/courses/" + Long.MAX_VALUE + "/reset", null, HttpStatus.NOT_FOUND, null);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testDeleteNotExistingCourse() throws Exception {
        request.delete("/api/admin/courses/-1", HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateCourseWithoutPermission() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        request.performMvcRequest(courseRequestUtilService.buildCreateCourse(course)).andExpect(status().isForbidden());
        assertThat(courseRepository.findAllByShortName(course.getShortName())).as("Course got stored").isEmpty();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithWrongShortName() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course.setShortName("`badName~");
        request.performMvcRequest(courseRequestUtilService.buildCreateCourse(course)).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateDefaultCourseChannelsOnCourseCreation() throws Exception {

        Course course1 = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course1.setShortName("testdefaultchannels");
        course1.setEnrollmentEnabled(true);

        long courseId = createCourseAndGetId(courseRequestUtilService.buildCreateCourse(course1));
        assertThat(courseRepository.findByIdElseThrow(courseId)).isNotNull();

        request.postWithoutLocation("/api/course/courses/" + courseId + "/students/" + TEST_PREFIX + "student1", null, HttpStatus.OK, null);
        request.postWithoutLocation("/api/course/courses/" + courseId + "/instructors/" + TEST_PREFIX + "instructor1", null, HttpStatus.OK, null);

        // Check if all default channels are created
        await().untilAsserted(() -> {
            SecurityUtils.setAuthorizationObject();
            var channels = channelRepository.findChannelsByCourseId(courseId);
            assertThat(channels).hasSize(DefaultChannelType.values().length);
            channels.forEach(channel -> assertThat(Arrays.stream(DefaultChannelType.values()).map(DefaultChannelType::getName)).contains(channel.getName()));
        });

    }

    // Note: testUpdateCourseIsEmpty was removed because with CourseCreateDTO, the ID field is not sent,
    // so the old test case (sending a non-existent ID to create endpoint) is no longer applicable.

    // Note: testUpdateCourseIsEmpty was removed because with CourseCreateDTO, the ID field is not sent,
    // so the old test case (sending a non-existent ID to create endpoint) is no longer applicable.

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testEditCourseWithPermission() throws Exception {
        // A new course (no preset id): merging a hand-built course onto an existing row would overwrite its configuration links with null
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course = testEntityStore.store(course);
        userUtilService.enrollPrefixedUsersInCourse(course, TEST_PREFIX);

        course.setTitle("Test Course");
        course.setStartDate(ZonedDateTime.now().minusDays(5));
        course.setEndDate(ZonedDateTime.now().plusDays(5));
        MvcResult result = request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(course.getId(), course)).andExpect(status().isOk()).andReturn();
        CourseManagementDTO updatedCourse = objectMapper.readValue(result.getResponse().getContentAsString(), CourseManagementDTO.class);
        assertThat(updatedCourse.shortName()).as("short name was changed correctly").isEqualTo(course.getShortName());
        assertThat(updatedCourse.title()).as("title was changed correctly").isEqualTo(course.getTitle());
        assertThat(updatedCourse.startDate()).as("start date was changed correctly").isEqualTo(course.getStartDate());
        assertThat(updatedCourse.endDate()).as("end date was changed correctly").isEqualTo(course.getEndDate());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testEditCourseShouldPreserveAssociations() throws Exception {
        Course course = courseUtilService.createCourseWithOrganizations();
        userUtilService.enrollPrefixedUsersInCourse(course, TEST_PREFIX);

        Set<Organization> organizations = course.getOrganizations();

        Set<Competency> competencies = new HashSet<>();
        competencies.add(competencyUtilService.createCompetency(course));
        course.setCompetencies(competencies);
        course = testEntityStore.store(course);

        Set<Prerequisite> prerequisites = new HashSet<>();
        prerequisites.add(prerequisiteUtilService.createPrerequisite(course));
        course.setPrerequisites(prerequisites);
        course = testEntityStore.store(course);

        request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(course.getId(), course)).andExpect(status().isOk());

        Course updatedCourse = courseRepository.findByIdForUpdateElseThrow(course.getId());
        assertThat(updatedCourse.getOrganizations()).containsExactlyElementsOf(organizations);
        assertThat(updatedCourse.getCompetencies()).containsExactlyElementsOf(competencies);
        assertThat(updatedCourse.getPrerequisites()).containsExactlyElementsOf(prerequisites);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateAndUpdateCourseWithCourseImage() throws Exception {
        var createdCourse = createCourseWithCourseImageAndReturn();
        var courseIcon = createdCourse.getCourseIcon();
        createdCourse.setDescription("new description"); // do additional update

        // Update course
        request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(createdCourse.getId(), createdCourse, "newTestIcon")).andExpect(status().isOk());

        var updatedCourse = courseRepository.findByIdElseThrow(createdCourse.getId());
        assertThat(updatedCourse.getCourseIcon()).isNotEqualTo(courseIcon).isNotNull();
        assertThat(updatedCourse.getDescription()).isEqualTo("new description");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithRejectedCourseImageCreatesNoCourse() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        CourseCreateDTO dto = CourseRequestUtilService.toCourseCreateDTO(course);
        var coursePart = new MockMultipartFile("course", "", MediaType.APPLICATION_JSON_VALUE, objectMapper.writeValueAsString(dto).getBytes());
        var iconPart = new MockMultipartFile("file", "placeholderName.png", MediaType.IMAGE_PNG_VALUE, "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes());

        request.performMvcRequest(MockMvcRequestBuilders.multipart(HttpMethod.POST, "/api/admin/courses").file(coursePart).file(iconPart)).andExpect(status().isBadRequest());

        // A course left behind would block a retry, since its short name is taken
        assertThat(courseRepository.findAllByShortName(course.getShortName())).isEmpty();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateAndUpdateCourseWithPersistentCourseImageOnUpdate() throws Exception {
        Course createdCourse = createCourseWithCourseImageAndReturn();

        // Update course
        request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(createdCourse.getId(), createdCourse)).andExpect(status().isOk());

        var updatedCourse = courseRepository.findByIdElseThrow(createdCourse.getId());
        assertThat(updatedCourse.getCourseIcon()).isEqualTo(createdCourse.getCourseIcon());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateAndUpdateCourseWithRemoveCourseImageOnUpdate() throws Exception {
        Course createdCourse = createCourseWithCourseImageAndReturn();
        createdCourse.setCourseIcon(null);

        // Update course
        request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(createdCourse.getId(), createdCourse)).andExpect(status().isOk());

        var updatedCourse = courseRepository.findByIdElseThrow(createdCourse.getId());
        assertThat(updatedCourse.getCourseIcon()).isNull();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateAndUpdateCourseWithSetNewImageDespiteRemoval() throws Exception {
        Course createdCourse = createCourseWithCourseImageAndReturn();
        var courseIcon = createdCourse.getCourseIcon();
        createdCourse.setCourseIcon(null);

        // Update course
        request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(createdCourse.getId(), createdCourse, "newTestIcon")).andExpect(status().isOk());

        var updatedCourse = courseRepository.findByIdElseThrow(createdCourse.getId());
        assertThat(updatedCourse.getCourseIcon()).isNotNull().isNotEqualTo(courseIcon);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseWithoutPermission() throws Exception {
        // the list only contains the courses in which the user is at least tutor, so a student gets an empty list
        List<CourseManagementDTO> courses = request.getList("/api/course/courses", HttpStatus.OK, CourseManagementDTO.class);
        assertThat(courses).isEmpty();
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "tutor6", roles = "USER")
    void testGetCourse_tutorNotInCourse() throws Exception {
        Course course = courseUtilService.createCourse();
        request.get("/api/course/courses/" + course.getId(), HttpStatus.FORBIDDEN, CourseManagementDTO.class);
        request.get("/api/course/courses/" + course.getId() + "/with-exercises", HttpStatus.FORBIDDEN, CourseWithExercisesDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetCoursesWithPermission() throws Exception {
        List<Course> coursesCreated = courseUtilService.createEnrolledCoursesWithExercisesAndLectures(TEST_PREFIX, false, 0);
        List<CourseManagementDTO> courses = request.getList("/api/course/courses", HttpStatus.OK, CourseManagementDTO.class);

        for (Course course : coursesCreated) {
            Optional<CourseManagementDTO> found = courses.stream().filter(c -> Objects.equals(c.id(), course.getId())).findFirst();
            assertThat(found).as("Course is available").isPresent();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetCoursesWithQuizExercises() throws Exception {
        List<Course> coursesCreated = courseUtilService.createEnrolledCoursesWithExercisesAndLectures(TEST_PREFIX, false, 0);
        Course activeCourse = coursesCreated.getFirst();
        Course inactiveCourse = coursesCreated.get(1);

        List<CourseForQuizSelectionDTO> courses = request.getList("/api/course/courses/courses-with-quiz", HttpStatus.OK, CourseForQuizSelectionDTO.class);

        assertThat(courses.stream().filter(c -> Objects.equals(c.id(), inactiveCourse.getId())).toList()).as("Inactive course was filtered out").isEmpty();

        Optional<CourseForQuizSelectionDTO> optionalCourse = courses.stream().filter(c -> Objects.equals(c.id(), activeCourse.getId())).findFirst();
        assertThat(optionalCourse).as("Active course was not filtered").isPresent();
        CourseForQuizSelectionDTO activeCourseNotFiltered = optionalCourse.orElseThrow();
        assertThat(activeCourseNotFiltered.exercises()).isNotEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseAvailableTabs() throws Exception {
        List<Course> courses = courseUtilService.createEnrolledCoursesWithExercisesAndLecturesAndLectureUnitsAndCompetencies(TEST_PREFIX, true, false, NUMBER_OF_TUTORS);
        CourseAvailableTabsDTO tabs = request.get("/api/course/courses/" + courses.getFirst().getId() + "/available-tabs", HttpStatus.OK, CourseAvailableTabsDTO.class);

        // The created course has lectures and competencies, but no exams visible to the student
        assertThat(tabs.lectures()).as("lectures tab available").isTrue();
        assertThat(tabs.competencies()).as("competencies tab available").isTrue();
        assertThat(tabs.exams()).as("no exam is visible to the student").isFalse();
        assertThat(tabs.tutorialGroups()).as("no tutorial groups").isFalse();
        assertThat(tabs.faq()).as("no accepted FAQs").isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseAvailableTabsWithVisibleExam() throws Exception {
        List<Course> courses = courseUtilService.createEnrolledCoursesWithExercisesAndLecturesAndLectureUnitsAndCompetencies(TEST_PREFIX, true, false, NUMBER_OF_TUTORS);
        Course course = courses.getFirst();
        // A visible exam the student is registered for must make the exams tab available (the user-scoped visibility check)
        Exam exam = examUtilService.addExamWithExerciseGroup(course, true);
        examUtilService.registerUsersForExamAndSaveExam(exam, TEST_PREFIX, 1, 1);

        CourseAvailableTabsDTO tabs = request.get("/api/course/courses/" + course.getId() + "/available-tabs", HttpStatus.OK, CourseAvailableTabsDTO.class);

        assertThat(tabs.exams()).as("a visible exam the student is registered for makes the exams tab available").isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseForOverviewIsLean() throws Exception {
        List<Course> courses = courseUtilService.createEnrolledCoursesWithExercisesAndLecturesAndLectureUnitsAndCompetencies(TEST_PREFIX, true, false, NUMBER_OF_TUTORS);
        Course expected = courses.getFirst();

        CourseForOverviewDTO overview = request.get("/api/course/courses/" + expected.getId() + "/for-overview", HttpStatus.OK, CourseForOverviewDTO.class);

        assertThat(overview.id()).isEqualTo(expected.getId());
        assertThat(overview.title()).isEqualTo(expected.getTitle());
        // The whole point of this endpoint: it is a flat projection, so none of the expensive content can come along.
        // Asserting on the serialized response rather than the record, because the record simply has no such fields.
        String body = request.performMvcRequest(MockMvcRequestBuilders.get("/api/course/courses/" + expected.getId() + "/for-overview")).andReturn().getResponse()
                .getContentAsString();
        assertThat(body).as("no content collections are serialized").doesNotContain("\"exercises\":", "\"lectures\":", "\"exams\":", "\"competencies\":", "\"tutorialGroups\":");
        assertThat(body).as("nor a nested course object").doesNotContain("\"course\":");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseForOverviewIncludesAthenaFlags() throws Exception {
        List<Course> courses = courseUtilService.createEnrolledCoursesWithExercisesAndLecturesAndLectureUnitsAndCompetencies(TEST_PREFIX, true, false, NUMBER_OF_TUTORS);
        Course course = courses.getFirst();

        // Course-level Athena config is what gates student-facing feedback-request controls on the overview path,
        // so the lean projection must carry it even though most other Athena/instructor-facing fields stay off it.
        var athenaConfig = new CourseAthenaConfig();
        athenaConfig.setCourse(course);
        athenaConfig.setGradingFeedbackEnabled(true);
        athenaConfig.setFormativeFeedbackEnabled(true);
        courseUtilService.saveWithAthenaConfig(course, athenaConfig);

        CourseForOverviewDTO overview = request.get("/api/course/courses/" + course.getId() + "/for-overview", HttpStatus.OK, CourseForOverviewDTO.class);

        assertThat(overview.athenaGradingFeedbackEnabled()).isTrue();
        assertThat(overview.athenaFormativeFeedbackEnabled()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseForOverviewForbidden() throws Exception {
        Course course = createCourseWithEnrollmentEnabled(false);
        unenrollStudent1FromAllCourses();
        request.get("/api/course/courses/" + course.getId() + "/for-overview", HttpStatus.FORBIDDEN, CourseForOverviewDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseExercisesForOverview() throws Exception {
        List<Course> courses = courseUtilService.createEnrolledCoursesWithExercisesAndLecturesAndLectureUnitsAndCompetencies(TEST_PREFIX, true, false, NUMBER_OF_TUTORS);
        Course course = courses.getFirst();
        ZonedDateTime now = ZonedDateTime.now();
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");

        // allowFeedbackRequests is now derived from the course-wide Athena config rather than a per-exercise field.
        var athenaConfig = new CourseAthenaConfig();
        athenaConfig.setCourse(course);
        athenaConfig.setFormativeFeedbackEnabled(true);
        courseUtilService.saveWithAthenaConfig(course, athenaConfig);

        // Pin every programming action field read by the overview. The graded participation deliberately differs from
        // the practice participation so the projection cannot accidentally copy the wrong repository.
        ProgrammingExercise programmingExercise = course.getExercises().stream().filter(ProgrammingExercise.class::isInstance).map(ProgrammingExercise.class::cast).findFirst()
                .orElseThrow();
        programmingExercise.setAllowOnlineEditor(true);
        programmingExercise.setAllowOfflineIde(true);
        programmingExerciseRepository.save(programmingExercise);

        ProgrammingExerciseStudentParticipation gradedProgrammingParticipation = participationTestRepository.findByExerciseId(programmingExercise.getId()).stream()
                .filter(ProgrammingExerciseStudentParticipation.class::isInstance).map(ProgrammingExerciseStudentParticipation.class::cast)
                .filter(participation -> student.getLogin().equals(participation.getParticipantIdentifier())).filter(participation -> !participation.isPracticeMode()).findFirst()
                .orElseThrow();
        String gradedRepositoryUri = "https://vcs.example.org/course/student1.git";
        gradedProgrammingParticipation.setRepositoryUri(gradedRepositoryUri);
        gradedProgrammingParticipation.setPresentationScore(100.0);
        participationTestRepository.save(gradedProgrammingParticipation);

        // Exercise both participation projections. The common fixture contains only individual exercises, while the
        // endpoint also has a separate team query and must expose the requesting student's assigned team id.
        TextExercise teamExercise = textExerciseUtilService.createTeamTextExercise(course, now.minusDays(3), now.plusDays(1), now.plusDays(2));
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var assignedTeam = teamUtilService.createTeam(Set.of(student), instructor, teamExercise, "overview-team");
        Result teamRatedResult = participationUtilService.createParticipationSubmissionAndResult(teamExercise.getId(), assignedTeam, teamExercise.getMaxPoints(),
                teamExercise.getBonusPoints(), 60, true);
        course.addExercises(teamExercise);

        course.getExercises().forEach(exercise -> {
            exercise.setReleaseDate(now.minusDays(3));
            exercise.setDueDate(now.minusHours(6));
            exercise.setAssessmentDueDate(now.minusHours(1));
        });
        exerciseRepository.saveAll(course.getExercises());
        Set<Result> completedResults = course.getExercises().stream().flatMap(exercise -> resultRepository.findAllBySubmissionParticipationExerciseId(exercise.getId()).stream())
                .collect(Collectors.toSet());
        completedResults.forEach(result -> result.setCompletionDate(now.minusHours(12)));
        resultRepository.saveAll(completedResults);

        CourseExercisesForOverviewDTO exercises = request.get("/api/course/courses/" + course.getId() + "/exercises-for-overview", HttpStatus.OK,
                CourseExercisesForOverviewDTO.class);

        assertThat(exercises.exercises()).as("the course exercises are returned").isNotEmpty();
        assertThat(exercises.exercises()).allSatisfy(exercise -> {
            assertThat(exercise.id()).isNotNull();
            assertThat(exercise.title()).isNotNull();
            assertThat(exercise.type()).isNotNull();
        });
        var projectedTeamExercise = exercises.exercises().stream().filter(exercise -> exercise.id().equals(teamExercise.getId())).findFirst().orElseThrow();
        assertThat(projectedTeamExercise.teamMode()).isTrue();
        assertThat(projectedTeamExercise.studentAssignedTeamId()).isEqualTo(assignedTeam.getId());
        assertThat(projectedTeamExercise.studentAssignedTeamIdComputed()).isTrue();

        var projectedProgrammingExercise = exercises.exercises().stream().filter(exercise -> exercise.id().equals(programmingExercise.getId())).findFirst().orElseThrow();
        assertThat(projectedProgrammingExercise.allowFeedbackRequests()).as("reflects the course-level Athena formative feedback setting").isTrue();
        assertThat(projectedProgrammingExercise.allowOnlineEditor()).as("online editor action remains available").isTrue();
        assertThat(projectedProgrammingExercise.allowOfflineIde()).as("clone and offline IDE actions remain available").isTrue();
        assertThat(projectedProgrammingExercise.studentParticipations()).as("graded and practice programming participations are projected").hasSize(2);
        assertThat(projectedProgrammingExercise.studentParticipations()).filteredOn(participation -> Boolean.FALSE.equals(participation.testRun())).singleElement()
                .satisfies(participation -> assertThat(participation.repositoryUri()).as("graded repository URI").isEqualTo(gradedRepositoryUri));
        assertThat(projectedProgrammingExercise.studentParticipations()).filteredOn(participation -> Boolean.TRUE.equals(participation.testRun())).singleElement()
                .satisfies(participation -> assertThat(participation.repositoryUri()).as("practice repository is not confused with the graded repository").isNull());

        var projectedQuizExercise = exercises.exercises().stream().filter(exercise -> exercise.type() == ExerciseType.QUIZ).findFirst().orElseThrow();
        assertThat(projectedQuizExercise.quizEnded()).as("past quiz is marked as ended").isTrue();
        assertThat(projectedQuizExercise.quizBatches()).as("the requesting student's synchronized quiz batch is represented by one minimal marker").singleElement()
                .satisfies(batch -> assertThat(batch.started()).isTrue());
        assertThat(projectedQuizExercise.allowOnlineEditor()).as("programming-only fields do not leak onto quizzes").isNull();
        assertThat(projectedQuizExercise.allowOfflineIde()).as("programming-only fields do not leak onto quizzes").isNull();

        assertThat(exercises.totalScores()).as("the derived scores are returned").isNotNull();
        assertThat(exercises.totalScores().studentScores().absoluteScore()).as("the projection-backed calculator evaluates a non-zero result").isPositive();
        assertThat(exercises.totalScores().studentScores().presentationScore()).as("the stateless calculator counts projected basic presentation scores").isEqualTo(1.0);

        var programmingGradeBeforePendingSubmission = exercises.participationResults().stream()
                .filter(result -> result.participationId().equals(gradedProgrammingParticipation.getId())).findFirst().orElseThrow();
        assertThat(programmingGradeBeforePendingSubmission.score()).as("the existing individual grade is meaningful").isPositive();
        assertThat(programmingGradeBeforePendingSubmission.rated()).as("the existing individual grade is rated").isTrue();
        StudentParticipation teamParticipation = (StudentParticipation) teamRatedResult.getSubmission().getParticipation();
        var teamGradeBeforePendingSubmission = exercises.participationResults().stream().filter(result -> result.participationId().equals(teamParticipation.getId())).findFirst()
                .orElseThrow();
        assertThat(teamGradeBeforePendingSubmission.score()).as("the existing team grade matches the fixture").isEqualTo(60.0);
        assertThat(teamGradeBeforePendingSubmission.rated()).as("the existing team grade is rated").isTrue();

        // A pending build or assessment must not erase the last grade. The newest submissions deliberately have no
        // result; the score projection must still select the prior rated result for both individual and team modes.
        ProgrammingSubmission pendingProgrammingSubmission = new ProgrammingSubmission();
        pendingProgrammingSubmission.setSubmissionDate(now.minusHours(7));
        pendingProgrammingSubmission.setSubmitted(true);
        pendingProgrammingSubmission.setParticipation(gradedProgrammingParticipation);
        Long pendingProgrammingSubmissionId = submissionTestRepository.save(pendingProgrammingSubmission).getId();

        TextSubmission pendingTeamSubmission = new TextSubmission();
        pendingTeamSubmission.setSubmissionDate(now.minusHours(7));
        pendingTeamSubmission.setSubmitted(true);
        pendingTeamSubmission.setParticipation(teamParticipation);
        submissionTestRepository.save(pendingTeamSubmission);

        CourseExercisesForOverviewDTO whileSubmissionsPending = request.get("/api/course/courses/" + course.getId() + "/exercises-for-overview", HttpStatus.OK,
                CourseExercisesForOverviewDTO.class);

        assertThat(whileSubmissionsPending.totalScores()).as("a pending submission does not change the total score").isEqualTo(exercises.totalScores());
        assertThat(whileSubmissionsPending.programmingScores()).as("the individual programming score is retained").isEqualTo(exercises.programmingScores());
        assertThat(whileSubmissionsPending.textScores()).as("the team text score is retained").isEqualTo(exercises.textScores());
        assertThat(whileSubmissionsPending.participationResults()).filteredOn(result -> result.participationId().equals(gradedProgrammingParticipation.getId())).singleElement()
                .as("the complete prior individual grade remains while the newest submission is pending").isEqualTo(programmingGradeBeforePendingSubmission);
        assertThat(whileSubmissionsPending.participationResults()).filteredOn(result -> result.participationId().equals(teamParticipation.getId())).singleElement()
                .as("the complete prior team grade remains while the newest submission is pending").isEqualTo(teamGradeBeforePendingSubmission);
        var programmingWhilePending = whileSubmissionsPending.exercises().stream().filter(exercise -> exercise.id().equals(programmingExercise.getId())).findFirst().orElseThrow();
        assertThat(programmingWhilePending.studentParticipations()).filteredOn(participation -> Boolean.FALSE.equals(participation.testRun())).singleElement()
                .satisfies(participation -> assertThat(participation.submissions()).singleElement().satisfies(submission -> {
                    assertThat(submission.id()).as("the UI still displays the newest pending submission").isEqualTo(pendingProgrammingSubmissionId);
                    assertThat(submission.results()).as("the result collection is omitted while the newest submission is pending").isNull();
                }));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseExercisesForOverviewUsesCurrentStudentsQuizBatch() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        ZonedDateTime now = ZonedDateTime.now();
        QuizExercise quizExercise = QuizExerciseFactory.generateQuizExercise(now.minusDays(1), now.plusDays(1), QuizMode.INDIVIDUAL, course);
        quizExercise = exerciseRepository.save(quizExercise);
        long quizExerciseId = quizExercise.getId();

        QuizBatch otherStudentsStartedBatch = QuizExerciseFactory.generateQuizBatch(quizExercise, now.minusMinutes(5));
        quizExerciseUtilService.setQuizBatchExerciseAndSave(otherStudentsStartedBatch, quizExercise);
        QuizSubmission otherStudentsSubmission = new QuizSubmission();
        otherStudentsSubmission.setQuizBatch(otherStudentsStartedBatch.getId());
        otherStudentsSubmission.setSubmissionDate(now.minusMinutes(4));
        otherStudentsSubmission.setSubmitted(false);
        quizExerciseUtilService.saveQuizSubmission(quizExercise, otherStudentsSubmission, TEST_PREFIX + "student2");

        QuizBatch currentStudentsFutureBatch = QuizExerciseFactory.generateQuizBatch(quizExercise, now.plusMinutes(5));
        quizExerciseUtilService.setQuizBatchExerciseAndSave(currentStudentsFutureBatch, quizExercise);
        QuizSubmission currentStudentsSubmission = new QuizSubmission();
        currentStudentsSubmission.setQuizBatch(currentStudentsFutureBatch.getId());
        currentStudentsSubmission.setSubmissionDate(now);
        currentStudentsSubmission.setSubmitted(false);
        quizExerciseUtilService.saveQuizSubmission(quizExercise, currentStudentsSubmission, TEST_PREFIX + "student1");

        CourseExercisesForOverviewDTO beforeOwnBatchStarts = request.get("/api/course/courses/" + course.getId() + "/exercises-for-overview", HttpStatus.OK,
                CourseExercisesForOverviewDTO.class);
        var projectedQuizBeforeStart = beforeOwnBatchStarts.exercises().stream().filter(exercise -> exercise.id() == quizExerciseId).findFirst().orElseThrow();
        assertThat(projectedQuizBeforeStart.quizEnded()).isFalse();
        assertThat(projectedQuizBeforeStart.quizBatches()).as("another student's started batch is not exposed").isNullOrEmpty();
        assertThat(projectedQuizBeforeStart.studentParticipations()).as("only the requesting student's participation is exposed").singleElement()
                .satisfies(participation -> assertThat(participation.id()).isEqualTo(currentStudentsSubmission.getParticipation().getId()));

        currentStudentsFutureBatch.setStartTime(now.minusMinutes(1));
        quizExerciseUtilService.setQuizBatchExerciseAndSave(currentStudentsFutureBatch, quizExercise);

        CourseExercisesForOverviewDTO afterOwnBatchStarts = request.get("/api/course/courses/" + course.getId() + "/exercises-for-overview", HttpStatus.OK,
                CourseExercisesForOverviewDTO.class);
        var projectedQuizAfterStart = afterOwnBatchStarts.exercises().stream().filter(exercise -> exercise.id() == quizExerciseId).findFirst().orElseThrow();
        assertThat(projectedQuizAfterStart.quizBatches()).as("the requesting student's started batch is exposed as one minimal marker").singleElement()
                .satisfies(batch -> assertThat(batch.started()).isTrue());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseExercisesForOverviewForbidden() throws Exception {
        Course course = createCourseWithEnrollmentEnabled(true);
        unenrollStudent1FromAllCourses();
        request.get("/api/course/courses/" + course.getId() + "/exercises-for-overview", HttpStatus.FORBIDDEN, CourseExercisesForOverviewDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseAvailableTabsForbidden() throws Exception {
        Course course = createCourseWithEnrollmentEnabled(false);
        unenrollStudent1FromAllCourses();
        request.get("/api/course/courses/" + course.getId() + "/available-tabs", HttpStatus.FORBIDDEN, CourseAvailableTabsDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseAvailableTabsForbiddenWithEnrollmentPossible() throws Exception {
        Course course = createCourseWithEnrollmentEnabled(true);
        unenrollStudent1FromAllCourses();

        // The container requests available-tabs and for-overview in parallel, so both have to refuse the same way. A
        // plain access error here reached the user as a danger toast alongside the other request's silent one, and
        // buried the enrollment offer that a shared course link is supposed to lead to.
        var response = request.performMvcRequest(get("/api/course/courses/" + course.getId() + "/available-tabs")).andExpect(status().isForbidden()).andReturn().getResponse();

        assertThat(response.getContentAsString()).as("the refusal must offer enrollment").contains("noAccessButCouldEnroll");
        assertThat(response.getContentAsString()).as("and must stay silent so the client can redirect instead of alerting").contains("skipAlert");
    }

    private Course createCourseWithEnrollmentEnabled(boolean enrollmentEnabled) throws Exception {
        List<Course> courses = courseUtilService.createEnrolledCoursesWithExercisesAndLecturesAndLectureUnitsAndCompetencies(TEST_PREFIX, true, false, NUMBER_OF_TUTORS);
        Course course = courses.getFirst();
        course.setEnrollmentEnabled(enrollmentEnabled);
        testEntityStore.store(course);
        return course;
    }

    private void unenrollStudent1FromAllCourses() {
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        userUtilService.removeUserFromAllCourses(student);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseForRegistration() throws Exception {
        Course course = createCourseWithEnrollmentEnabled(true);
        // remove student from course so that they are not already enrolled (UCR-based unenrollment)
        unenrollStudent1FromAllCourses();
        request.get("/api/course/courses/" + course.getId() + "/for-enrollment", HttpStatus.OK, CourseForEnrollmentDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseAccessStateReportsAccessForEnrolledStudent() throws Exception {
        Course course = createCourseWithEnrollmentEnabled(true);
        var accessState = request.get("/api/course/courses/" + course.getId() + "/access-state", HttpStatus.OK, CourseAccessStateDTO.class);
        assertThat(accessState.hasAccess()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseAccessStateReportsNoAccessWithoutEnrollment() throws Exception {
        Course course = createCourseWithEnrollmentEnabled(true);
        unenrollStudent1FromAllCourses();
        // Not being enrolled is the answer, not an error: the enrollment page asks precisely because it expects it.
        var accessState = request.get("/api/course/courses/" + course.getId() + "/access-state", HttpStatus.OK, CourseAccessStateDTO.class);
        assertThat(accessState.hasAccess()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseForRegistrationAccessDenied() throws Exception {
        Course course = createCourseWithEnrollmentEnabled(false);
        unenrollStudent1FromAllCourses();
        request.get("/api/course/courses/" + course.getId() + "/for-enrollment", HttpStatus.FORBIDDEN, CourseForEnrollmentDTO.class);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @WithMockUser(username = OTHER_PREFIX + "custom1", roles = "USER")
    @ValueSource(booleans = { true, false })
    void testGetAllCoursesForDashboardExams(boolean userRefresh) throws Exception {
        User customUser = userRepository.findOneByLogin(OTHER_PREFIX + "custom1").orElseThrow();
        User student = userRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();

        // Custom user is student in 0 and 1, tutor in 2, editor in 3 and instructor in 4
        Course[] courses = new Course[5];
        courses[0] = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        courses[1] = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        courses[2] = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        courses[3] = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        courses[4] = CourseFactory.generateCourse(null, null, null, new HashSet<>());

        // Roles for customUser per course
        CourseRole[] customUserRoles = { CourseRole.STUDENT, CourseRole.STUDENT, CourseRole.TEACHING_ASSISTANT, CourseRole.EDITOR, CourseRole.INSTRUCTOR };

        for (int i = 0; i < courses.length; i++) {
            courses[i] = courseRepository.save(courses[i]);
            userUtilService.enrollPrefixedUsersInCourse(courses[i], TEST_PREFIX);
            userUtilService.enrollUserInCourse(customUser, courses[i], customUserRoles[i]);
            Exam examRegistered = ExamFactory.generateExam(courses[i]);
            Exam examUnregistered = ExamFactory.generateExam(courses[i]);
            Exam practiceExam = ExamFactory.generatePracticeExam(courses[i]);
            if (i == 0) {
                examRegistered.setVisibleDate(ZonedDateTime.now().plusHours(1));
                examUnregistered.setVisibleDate(ZonedDateTime.now().plusHours(1));
                practiceExam.setVisibleDate(ZonedDateTime.now().plusHours(1));
            }
            examRepository.saveAll(List.of(examRegistered, examUnregistered, practiceExam));

            if (i < 2) {
                ExamUser registeredCustomUser = new ExamUser();
                registeredCustomUser.setUser(customUser);
                registeredCustomUser.setExam(examRegistered);
                examRegistered.addExamUser(examUserRepository.save(registeredCustomUser));
            }
            ExamUser registeredStudent = new ExamUser();
            registeredStudent.setUser(student);
            registeredStudent.setExam(examRegistered);
            examRegistered.addExamUser(examUserRepository.save(registeredStudent));

        }
        var receivedCoursesForDashboard = request.get("/api/course/courses/for-dashboard", HttpStatus.OK, CoursesForDashboardDTO.class);
        List<CourseDashboardDTO> receivedCourses = receivedCoursesForDashboard.courses().stream().map(CourseForDashboardDTO::course).toList();
        for (int i = 0; i < courses.length; i++) {
            CourseDashboardDTO receivedCourse = null;
            for (CourseDashboardDTO course : receivedCourses) {
                if (course.id() == courses[i].getId()) {
                    receivedCourse = course;
                }
            }
            assertThat(receivedCourse).isNotNull();
            assertThat(receivedCourse.exams()).isNullOrEmpty();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void testGetCoursesForDashboardPracticeRepositories() throws Exception {
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student3");

        Course course = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(5), ZonedDateTime.now().plusDays(5), new HashSet<>());
        course = testEntityStore.store(course);
        userUtilService.enrollPrefixedUsersInCourse(course, TEST_PREFIX);
        ProgrammingExercise programmingExercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(course);
        programmingExercise.setReleaseDate(ZonedDateTime.now().minusDays(2));
        programmingExercise.setDueDate(ZonedDateTime.now().minusHours(2));
        programmingExercise.setBuildAndTestStudentSubmissionsAfterDueDate(ZonedDateTime.now().minusMinutes(90));

        programmingExerciseRepository.save(programmingExercise);
        Result gradedResult = participationUtilService.addProgrammingParticipationWithResultForExercise(programmingExercise, TEST_PREFIX + "student3");
        gradedResult.completionDate(ZonedDateTime.now().minusHours(3)).assessmentType(AssessmentType.AUTOMATIC).score(42D);
        resultRepository.save(gradedResult);
        StudentParticipation gradedParticipation = (StudentParticipation) gradedResult.getSubmission().getParticipation();
        gradedParticipation.setInitializationState(InitializationState.FINISHED);
        participationTestRepository.save(gradedParticipation);
        programmingExerciseUtilService.addProgrammingSubmissionToResultAndParticipation(gradedResult, gradedParticipation, "asdf");
        StudentParticipation practiceParticipation = ParticipationFactory.generateProgrammingExerciseStudentParticipation(InitializationState.INITIALIZED, programmingExercise,
                student);
        practiceParticipation.setPracticeMode(true);
        practiceParticipation.setAttempt(1);
        participationTestRepository.save(practiceParticipation);
        Submission practiceSubmission = participationUtilService.addSubmission(practiceParticipation, new ProgrammingSubmission());
        Result practiceResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusHours(1), practiceSubmission);
        practiceResult.setRated(false);
        resultRepository.save(practiceResult);
        programmingExerciseUtilService.addProgrammingSubmissionToResultAndParticipation(practiceResult, practiceParticipation, "ghjk");
        participationUtilService.addProgrammingParticipationWithResultForExercise(programmingExercise, TEST_PREFIX + "student2");

        var receivedCoursesForDashboard = request.get("/api/course/courses/for-dashboard", HttpStatus.OK, CoursesForDashboardDTO.class);
        Course finalCourse = course;
        CourseForDashboardDTO receivedCourseForDashboardFromGeneralCall = receivedCoursesForDashboard.courses().stream().filter(dto -> dto.course().id() == finalCourse.getId())
                .findFirst().orElseThrow();

        assertThat(receivedCourseForDashboardFromGeneralCall.participationResults()).hasSize(1);

        assertThat(receivedCourseForDashboardFromGeneralCall.course().exercises().stream().findFirst().orElseThrow().overview().studentParticipations()).hasSize(1);

        assertThat(receivedCourseForDashboardFromGeneralCall.totalScores().studentScores().absoluteScore()).isEqualTo(0.42 * 42, Offset.offset(0.1));
        assertThat(receivedCourseForDashboardFromGeneralCall.programmingScores().studentScores().absoluteScore()).isEqualTo(0.42 * 42, Offset.offset(0.1));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetAllCoursesForDashboardWithoutParticipations() throws Exception {
        List<Course> coursesCreated = courseUtilService.createEnrolledCoursesWithExercisesAndLecturesAndLectureUnits(TEST_PREFIX, false, false, NUMBER_OF_TUTORS);
        Course activeCourse = coursesCreated.getFirst();
        for (Exercise exercise : exerciseRepository.findByCourseIdIn(Set.of(activeCourse.getId()))) {
            exercise.setGradingInstructions("Grading instructions for tutors");
            if (exercise instanceof TextExercise textExercise) {
                textExercise.setExampleSolution("Example solution of the text exercise");
                textExercise.setExampleSolutionPublicationDate(ZonedDateTime.now().plusDays(1));
            }
            exerciseRepository.save(exercise);
        }

        var coursesForDashboard = request.get("/api/course/courses/for-dashboard", HttpStatus.OK, CoursesForDashboardDTO.class);
        CourseDashboardDTO course = coursesForDashboard.courses().stream().map(CourseForDashboardDTO::course).filter(c -> Objects.equals(c.id(), activeCourse.getId())).findFirst()
                .orElseThrow();

        assertThat(course.exercises()).isNotEmpty();
        for (CourseDashboardExerciseDTO exercise : course.exercises()) {
            assertThat(exercise.gradingInstructions()).isNull();
            assertThat(exercise.exampleSolution()).isNull();
            assertThat(exercise.problemStatement()).isNull();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetAllCoursesForDashboard() throws Exception {
        List<Course> coursesCreated = courseUtilService.createEnrolledCoursesWithExercisesAndLecturesAndLectureUnits(TEST_PREFIX, true, false, NUMBER_OF_TUTORS);

        // Perform the request that is being tested here
        var coursesForDashboard = request.get("/api/course/courses/for-dashboard", HttpStatus.OK, CoursesForDashboardDTO.class);
        List<CourseDashboardDTO> courses = coursesForDashboard.courses().stream().map(CourseForDashboardDTO::course).toList();

        Course activeCourse = coursesCreated.getFirst();
        Course inactiveCourse = coursesCreated.get(1);

        // Test that the prepared inactive course was filtered out
        assertThat(courses.stream().filter(c -> Objects.equals(c.id(), inactiveCourse.getId())).toList()).as("Inactive course was filtered out").isEmpty();

        Optional<CourseDashboardDTO> optionalCourse = courses.stream().filter(c -> Objects.equals(c.id(), activeCourse.getId())).findFirst();
        assertThat(optionalCourse).as("Active course was not filtered").isPresent();
        CourseDashboardDTO activeCourseNotFiltered = optionalCourse.orElseThrow();

        assertThat(activeCourseNotFiltered.exercises()).as("Five exercises are returned").hasSize(5);

        Map<ExerciseType, Set<ParticipationOverviewDTO>> participations = activeCourseNotFiltered.exercises().stream()
                .filter(exercise -> exercise.overview().studentParticipations() != null)
                .collect(Collectors.toMap(exercise -> exercise.overview().type(), exercise -> exercise.overview().studentParticipations()));
        assertThat(participations).containsOnlyKeys(ExerciseType.PROGRAMMING, ExerciseType.MODELING, ExerciseType.TEXT);
        assertThat(participations.get(ExerciseType.PROGRAMMING)).as("The practice participation is not shown").singleElement()
                .satisfies(participation -> assertThat(participation.submissions()).extracting(SubmissionOverviewDTO::submissionExerciseType).containsExactly("programming"));
        assertThat(participations.get(ExerciseType.MODELING)).singleElement()
                .satisfies(participation -> assertThat(participation.submissions()).as("An assessed submission is hidden until the assessment due date").isNull());
        assertThat(participations.get(ExerciseType.TEXT)).singleElement()
                .satisfies(participation -> assertThat(participation.submissions()).as("A submission with an unrated result is hidden").isNull());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetCoursesWithoutActiveExercises() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        var coursesForDashboard = request.get("/api/course/courses/for-dashboard", HttpStatus.OK, CoursesForDashboardDTO.class);
        List<CourseDashboardDTO> courses = coursesForDashboard.courses().stream().map(CourseForDashboardDTO::course).toList();
        final var finalCourse = course;
        CourseDashboardDTO courseInList = courses.stream().filter(c -> Objects.equals(c.id(), finalCourse.getId())).findFirst().orElse(null);
        assertThat(courseInList).isNotNull();
        assertThat(courseInList.exercises()).as("Course doesn't have any exercises").isNullOrEmpty();
    }

    private void checkCoursesAccurateTimezoneEvaluation(boolean shouldIncludeFutureCourseOnDashboard) throws Exception {
        Course courseActive = CourseFactory.generateCourse(null, ZonedDateTime.now().minusMinutes(25), ZonedDateTime.now().plusMinutes(25), new HashSet<>());
        Course courseNotActivePast = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(5), ZonedDateTime.now().minusMinutes(25), new HashSet<>());
        Course courseNotActiveFuture = CourseFactory.generateCourse(null, ZonedDateTime.now().plusMinutes(25), ZonedDateTime.now().plusDays(5), new HashSet<>());
        courseActive = courseRepository.save(courseActive);
        userUtilService.enrollPrefixedUsersInCourse(courseActive, TEST_PREFIX);
        courseNotActivePast = courseRepository.save(courseNotActivePast);
        userUtilService.enrollPrefixedUsersInCourse(courseNotActivePast, TEST_PREFIX);
        courseNotActiveFuture = courseRepository.save(courseNotActiveFuture);
        userUtilService.enrollPrefixedUsersInCourse(courseNotActiveFuture, TEST_PREFIX);
        var coursesForDashboard = request.get("/api/course/courses/for-dashboard", HttpStatus.OK, CoursesForDashboardDTO.class);
        List<CourseDashboardDTO> courses = coursesForDashboard.courses().stream().map(CourseForDashboardDTO::course).toList();

        long courseNotActivePastId = courseNotActivePast.getId();
        long courseNotActiveFutureId = courseNotActiveFuture.getId();
        assertThat(courses.stream().filter(c -> Objects.equals(c.id(), courseNotActivePastId)).toList()).as("Past inactive course was filtered out").isEmpty();
        if (shouldIncludeFutureCourseOnDashboard) {
            assertThat(courses.stream().filter(c -> Objects.equals(c.id(), courseNotActiveFutureId)).toList()).as("Future course is included for management users").hasSize(1);
        }
        else {
            assertThat(courses.stream().filter(c -> Objects.equals(c.id(), courseNotActiveFutureId)).toList()).as("Future course is filtered out for students").isEmpty();
        }

        Course finalCourseActive = courseActive;
        Optional<CourseDashboardDTO> optionalCourse = courses.stream().filter(c -> Objects.equals(c.id(), finalCourseActive.getId())).findFirst();
        assertThat(optionalCourse).as("Active course was not filtered").isPresent();

        List<CourseWithIdDTO> coursesForNotifications = request.getList("/api/course/courses/for-notifications", HttpStatus.OK, CourseWithIdDTO.class);

        assertThat(coursesForNotifications.stream().filter(c -> Objects.equals(c.id(), courseNotActivePastId)).toList()).as("Past inactive course was filtered out").isEmpty();
        assertThat(coursesForNotifications.stream().filter(c -> Objects.equals(c.id(), courseNotActiveFutureId)).toList()).as("Future inactive course was filtered out").isEmpty();

        assertThat(coursesForNotifications.stream().filter(c -> Objects.equals(c.id(), finalCourseActive.getId())).findFirst()).as("Active course was not filtered").isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetCourseWithExercisesAndLecturesAndCompetencies() throws Exception {
        Course course = courseUtilService.createEnrolledCourseWithExercisesAndLecturesAndCompetencies(TEST_PREFIX);
        CourseWithContentDTO receivedCourse = request.get("/api/course/courses/" + course.getId() + "/with-exercises-lectures-competencies", HttpStatus.OK,
                CourseWithContentDTO.class);

        assertThat(receivedCourse.exercises()).isNotEmpty();
        assertThat(receivedCourse.exercises()).hasSameSizeAs(course.getExercises());

        assertThat(receivedCourse.lectures()).isNotEmpty();
        assertThat(receivedCourse.lectures()).hasSameSizeAs(course.getLectures());

        assertThat(receivedCourse.competencies()).isNotEmpty();
        assertThat(receivedCourse.competencies()).hasSameSizeAs(course.getCompetencies());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetCourseWithExercisesQueryCountStaysBoundedWithAllExerciseTypes() throws Exception {
        Course course = courseUtilService.createEnrolledCoursesWithExercisesAndLecturesAndLectureUnitsAndCompetencies(TEST_PREFIX, false, false, 0).getFirst();

        // The ceiling includes the one query that reads the team assignment configurations of all the exercises together,
        // which the exercises do not carry by themselves and the response reports.
        CourseWithExercisesDTO withExercises = assertThatDb(
                () -> request.get("/api/course/courses/" + course.getId() + "/with-exercises", HttpStatus.OK, CourseWithExercisesDTO.class)).hasBeenCalledAtMostTimes(4);
        assertThat(withExercises.exercises()).hasSize(5);

        CourseWithContentDTO withContent = assertThatDb(
                () -> request.get("/api/course/courses/" + course.getId() + "/with-exercises-lectures-competencies", HttpStatus.OK, CourseWithContentDTO.class))
                .hasBeenCalledAtMostTimes(12);
        assertThat(withContent.exercises()).hasSize(5);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetCourseWithOrganizations() throws Exception {
        Course courseWithOrganization = courseUtilService.createCourseWithOrganizations();
        userUtilService.enrollPrefixedUsersInCourse(courseWithOrganization, TEST_PREFIX);
        CourseWithOrganizationsDTO response = request.get("/api/course/courses/" + courseWithOrganization.getId() + "/with-organizations", HttpStatus.OK,
                CourseWithOrganizationsDTO.class);
        assertThat(response.organizations()).extracting(OrganizationDTO::id)
                .containsExactlyInAnyOrderElementsOf(courseWithOrganization.getOrganizations().stream().map(Organization::getId).toList());
        assertThat(response.organizations()).isNotEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testGetCoursesForEnrollmentAndAccurateTimeZoneEvaluation() throws Exception {
        Course courseEnrollmentActiveEnrollmentEnabled = CourseFactory.generateCourse(1L, ZonedDateTime.now().minusMinutes(25), ZonedDateTime.now().plusMinutes(25),
                new HashSet<>());
        courseEnrollmentActiveEnrollmentEnabled.setEnrollmentEnabled(true);
        courseEnrollmentActiveEnrollmentEnabled.setEnrollmentStartDate(ZonedDateTime.now().minusMinutes(25));
        courseEnrollmentActiveEnrollmentEnabled.setEnrollmentEndDate(ZonedDateTime.now().plusMinutes(25));

        Course courseEnrollmentActiveEnrollmentDisabled = CourseFactory.generateCourse(2L, ZonedDateTime.now().minusMinutes(25), ZonedDateTime.now().plusMinutes(25),
                new HashSet<>());
        courseEnrollmentActiveEnrollmentDisabled.setEnrollmentEnabled(false);
        courseEnrollmentActiveEnrollmentDisabled.setEnrollmentStartDate(ZonedDateTime.now().minusMinutes(25));
        courseEnrollmentActiveEnrollmentDisabled.setEnrollmentEndDate(ZonedDateTime.now().plusMinutes(25));

        Course courseEnrollmentNotActivePast = CourseFactory.generateCourse(3L, ZonedDateTime.now().minusDays(5), ZonedDateTime.now().minusMinutes(25), new HashSet<>());
        courseEnrollmentNotActivePast.setEnrollmentEnabled(true);
        courseEnrollmentNotActivePast.setEnrollmentStartDate(ZonedDateTime.now().minusDays(5));
        courseEnrollmentNotActivePast.setEnrollmentEndDate(ZonedDateTime.now().minusMinutes(25));

        Course courseEnrollmentNotActiveFuture = CourseFactory.generateCourse(4L, ZonedDateTime.now().plusMinutes(25), ZonedDateTime.now().plusDays(5), new HashSet<>());
        courseEnrollmentNotActiveFuture.setEnrollmentEnabled(true);
        courseEnrollmentNotActiveFuture.setEnrollmentStartDate(ZonedDateTime.now().plusMinutes(25));
        courseEnrollmentNotActiveFuture.setEnrollmentEndDate(ZonedDateTime.now().plusDays(5));

        courseRepository.save(courseEnrollmentActiveEnrollmentEnabled);
        courseRepository.save(courseEnrollmentActiveEnrollmentDisabled);
        courseRepository.save(courseEnrollmentNotActivePast);
        courseRepository.save(courseEnrollmentNotActiveFuture);

        List<CourseForEnrollmentDTO> courses = request.getList("/api/course/courses/for-enrollment", HttpStatus.OK, CourseForEnrollmentDTO.class);
        assertThat(courses).extracting(CourseForEnrollmentDTO::id).as("Only active course is returned").contains(courseEnrollmentActiveEnrollmentEnabled.getId());
        assertThat(courses).extracting(CourseForEnrollmentDTO::id).as("Inactive courses are not returned").doesNotContain(courseEnrollmentActiveEnrollmentDisabled.getId(),
                courseEnrollmentNotActivePast.getId(), courseEnrollmentNotActiveFuture.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetCourseForAssessmentDashboardWithStats() throws Exception {
        List<Course> testCourses = courseUtilService.createEnrolledCoursesWithExercisesAndLectures(TEST_PREFIX, true, 5);
        for (Course testCourse : testCourses) {
            queryInterceptor.startQueryCount();
            CourseAssessmentDashboardDTO course = request.get("/api/course/courses/" + testCourse.getId() + "/for-assessment-dashboard", HttpStatus.OK,
                    CourseAssessmentDashboardDTO.class);
            if (course.exercises() != null && !course.exercises().isEmpty()) {
                assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains("discriminator='EP'") || sql.contains("tutor_participation_trained_example"));
                assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" join result_rating ")).hasSize(1);
                if (course.exercises().stream().anyMatch(exercise -> !"programming".equals(exercise.type()))) {
                    assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from participation ") && sql.contains(" join submission ")
                            && sql.contains("count(distinct") && sql.contains("due_date") && !sql.contains(" join result ")).hasSize(1);
                }
                assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from complaint ")).hasSize(1);
            }
            // @JsonInclude(NON_EMPTY) omits the field entirely when there are no exercises, so it round-trips as null.
            for (CourseAssessmentDashboardDTO.AssessmentExerciseDTO exercise : Objects.requireNonNullElse(course.exercises(),
                    Set.<CourseAssessmentDashboardDTO.AssessmentExerciseDTO>of())) {
                assertThat(exercise.totalNumberOfAssessments().inTime()).as("Number of in-time assessments is correct").isZero();
                assertThat(exercise.totalNumberOfAssessments().late()).as("Number of late assessments is correct").isZero();
                assertThat(exercise.tutorParticipations()).as("Tutor participation was created").hasSize(1);
                // Mock data contains exactly two submissions for the modeling exercise
                if ("modeling".equals(exercise.type())) {
                    assertThat(exercise.numberOfSubmissions().inTime()).as("Number of in-time submissions is correct").isEqualTo(2);
                }
                // Mock data contains exactly one in-time submission for the text and programming exercise
                if ("text".equals(exercise.type()) || "programming".equals(exercise.type())) {
                    assertThat(exercise.numberOfSubmissions().inTime()).as("Number of in-time submissions is correct").isEqualTo(1);
                }
                // Mock data contains no submissions for the file upload exercise
                if ("file-upload".equals(exercise.type())) {
                    assertThat(exercise.numberOfSubmissions().inTime()).as("Number of in-time submissions is correct").isZero();
                }

                assertThat(exercise.numberOfSubmissions().late()).as("Number of late submissions is correct").isZero();
                assertThat(exercise.numberOfAssessmentsOfCorrectionRounds()).hasSize(1);
                assertThat(exercise.numberOfAssessmentsOfCorrectionRounds().getFirst().inTime()).isZero();
                // Check tutor participation
                if (!exercise.tutorParticipations().isEmpty()) {
                    CourseAssessmentDashboardDTO.TutorParticipationDTO tutorParticipation = exercise.tutorParticipations().iterator().next();
                    assertThat(tutorParticipation.status()).as("Tutor participation status is correctly initialized").isEqualTo(TutorParticipationStatus.NOT_PARTICIPATED);
                }

                // There is no average rating for exercises with no assessments and therefore no ratings
                assertThat(exercise.averageRating()).isNull();
            }

            StatsForDashboardDTO stats = request.get("/api/course/courses/" + testCourse.getId() + "/stats-for-assessment-dashboard", HttpStatus.OK, StatsForDashboardDTO.class);
            long numberOfInTimeSubmissions = course.course().id() == testCourses.getFirst().getId() ? 4 : 0; // course 1 has 5 submissions, course 2 has 0 submissions
            assertThat(stats.getNumberOfSubmissions().inTime()).as("Number of in-time submissions is correct").isEqualTo(numberOfInTimeSubmissions);
            assertThat(stats.getNumberOfSubmissions().late()).as("Number of latte submissions is correct").isZero();
            assertThat(stats.getTotalNumberOfAssessments()).as("Number of assessments is correct").isZero();
            assertThat(stats.getTutorLeaderboardEntries()).as("Number of tutor leaderboard entries is correct").hasSize(5);
        }
    }

    // Tests that average rating and number of ratings are computed correctly in '/for-assessment-dashboard'
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetCourseForAssessmentDashboard_averageRatingComputedCorrectly() throws Exception {
        var testCourse = courseUtilService.createEnrolledCoursesWithExercisesAndLectures(TEST_PREFIX, true, 5).getFirst();
        var exercise = ExerciseUtilService.getFirstExerciseWithType(testCourse, TextExercise.class);

        int[] ratings = { 3, 4, 5 };
        for (int i = 0; i < ratings.length; i++) {
            var submission = textExerciseUtilService.createSubmissionForTextExercise(exercise, userUtilService.getUserByLogin(TEST_PREFIX + "student" + (i + 2)), "text");
            var assessment = participationUtilService.addResultToSubmission(submission, AssessmentType.MANUAL, null, 0.0, true).getLatestResult();
            participationUtilService.addRatingToResult(assessment, ratings[i]);
        }

        var responseCourse = request.get("/api/course/courses/" + testCourse.getId() + "/for-assessment-dashboard", HttpStatus.OK, CourseAssessmentDashboardDTO.class);
        var responseExercise = responseCourse.exercises().stream().filter(e -> "text".equals(e.type())).findFirst().orElseThrow();

        // Ensure that average rating and number of ratings is computed correctly
        var averageRating = Arrays.stream(ratings).mapToDouble(Double::valueOf).sum() / ratings.length;
        assertThat(responseExercise.averageRating()).isEqualTo(averageRating);
        assertThat(responseExercise.numberOfRatings()).isEqualTo(ratings.length);
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor2", roles = "USER")
    void testGetCourseForInstructorDashboardWithStats_instructorNotInCourse() throws Exception {
        Course testCourse = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        request.get("/api/course/courses/" + testCourse.getId() + "/for-assessment-dashboard", HttpStatus.FORBIDDEN, CourseAssessmentDashboardDTO.class);
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "tutor6", roles = "USER")
    void testGetCourseForAssessmentDashboardWithStats_tutorNotInCourse() throws Exception {
        Course testCourse = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        request.get("/api/course/courses/" + testCourse.getId() + "/for-assessment-dashboard", HttpStatus.FORBIDDEN, CourseAssessmentDashboardDTO.class);
        request.get("/api/course/courses/" + testCourse.getId() + "/stats-for-assessment-dashboard", HttpStatus.FORBIDDEN, StatsForDashboardDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetAssessmentDashboardStats_withoutAssessments() throws Exception {
        String validModel = TestResourceUtils.loadFileFromResources("test-data/model-submission/model.54727.json");
        // create 6 * 4 = 24 submissions; addEnrolledCourseWithExercisesAndSubmissions calls enrollPrefixedUsersInCourse internally
        Course testCourse = courseUtilService.addEnrolledCourseWithExercisesAndSubmissions(TEST_PREFIX, "", 6, 4, 0, 0, true, 0, validModel);

        StatsForDashboardDTO stats = request.get("/api/course/courses/" + testCourse.getId() + "/stats-for-assessment-dashboard", HttpStatus.OK, StatsForDashboardDTO.class);

        var currentTutorLeaderboard = stats.getTutorLeaderboardEntries().getFirst();
        assertThat(currentTutorLeaderboard.numberOfTutorComplaints()).isZero();
        assertThat(currentTutorLeaderboard.numberOfAcceptedComplaints()).isZero();
        assertThat(currentTutorLeaderboard.numberOfComplaintResponses()).isZero();
        assertThat(currentTutorLeaderboard.numberOfAnsweredMoreFeedbackRequests()).isZero();
        assertThat(currentTutorLeaderboard.numberOfNotAnsweredMoreFeedbackRequests()).isZero();
        assertThat(currentTutorLeaderboard.numberOfTutorMoreFeedbackRequests()).isZero();
        assertThat(currentTutorLeaderboard.numberOfAssessments()).isZero();
        assertThat(currentTutorLeaderboard.points()).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetAssessmentDashboardStats_countsOnlyLockedAssessments() throws Exception {
        String validModel = TestResourceUtils.loadFileFromResources("test-data/model-submission/model.54727.json");
        // One exercise with three submitted submissions and no assessments at all.
        // addEnrolledCourseWithExercisesAndSubmissions calls enrollPrefixedUsersInCourse internally
        Course testCourse = courseUtilService.addEnrolledCourseWithExercisesAndSubmissions(TEST_PREFIX, "", 1, 3, 0, 0, true, 0, validModel);
        Exercise exercise = testCourse.getExercises().iterator().next();

        List<Submission> submissions = submissionTestRepository.findByParticipation_ExerciseIdAndSubmittedIsTrue(exercise.getId()).stream()
                .sorted(Comparator.comparing(Submission::getId)).toList();
        assertThat(submissions).hasSize(3);

        String assessorLogin = TEST_PREFIX + "tutor1";
        // Locked: an assessment was started (an assessor is set) but never finished (no completion date).
        participationUtilService.addResultToSubmission(AssessmentType.MANUAL, null, submissions.getFirst(), assessorLogin, List.of());
        // Finished assessment, so not locked.
        participationUtilService.addResultToSubmission(AssessmentType.MANUAL, ZonedDateTime.now().minusHours(1), submissions.get(1), assessorLogin, List.of());
        // submissions.get(2) deliberately keeps no result at all, so it is not locked either.

        StatsForDashboardDTO stats = request.get("/api/course/courses/" + testCourse.getId() + "/stats-for-assessment-dashboard", HttpStatus.OK, StatsForDashboardDTO.class);

        // Only the started-but-unfinished assessment is a lock. Verified to return 2 before the fix: the previous query used a LEFT JOIN and only
        // checked "completionDate IS NULL", which is also true when the join produced no result row at all, so the unassessed submission was counted too.
        assertThat(stats.getTotalNumberOfAssessmentLocks()).as("only a started but unfinished assessment counts as an assessment lock").isEqualTo(1L);
    }

    /**
     * Creates a course with a manual text exercise and an automatically assessed programming exercise.
     * The text exercise has three in-time submissions (two assessed submissions of the same participation, one open) and one assessed late submission.
     * The late result is not rated, like {@code submitResult()} sets it for a submission after the due date.
     * The first in-time assessment additionally got a second result, like a complaint response creates one.
     * The programming exercise has one submission with an automatic result and no assessor, which must not be counted anywhere.
     *
     * @return the created course
     */
    private Course createCourseForAssessmentCounterTests() {
        Course course = courseUtilService.createCourse();
        userUtilService.enrollPrefixedUsersInCourse(course, TEST_PREFIX);
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");

        ZonedDateTime now = ZonedDateTime.now();
        ZonedDateTime dueDate = now.minusDays(2);
        TextExercise textExercise = TextExerciseFactory.generateTextExercise(now.minusDays(7), dueDate, now.minusDays(1), course);
        textExercise.setAssessmentType(AssessmentType.MANUAL);
        textExercise = exerciseRepository.save(textExercise);

        TextSubmission assessedInTime = textExerciseUtilService.createSubmissionForTextExercise(textExercise, userUtilService.getUserByLogin(TEST_PREFIX + "student1"), "text");
        assessedInTime.setSubmissionDate(dueDate.minusHours(2));
        assessedInTime = submissionTestRepository.save(assessedInTime);
        TextSubmission openInTime = textExerciseUtilService.createSubmissionForTextExercise(textExercise, userUtilService.getUserByLogin(TEST_PREFIX + "student2"), "text");
        openInTime.setSubmissionDate(dueDate.minusHours(1));
        submissionTestRepository.save(openInTime);
        TextSubmission assessedLate = textExerciseUtilService.createSubmissionForTextExercise(textExercise, userUtilService.getUserByLogin(TEST_PREFIX + "student3"), "text");
        assessedLate.setSubmissionDate(dueDate.plusHours(1));
        assessedLate = submissionTestRepository.save(assessedLate);

        // a text participation can hold several submitted submissions, e.g. when the student submits again after the first one was assessed
        TextSubmission secondAssessedInTime = ParticipationFactory.generateTextSubmission("second text", Language.ENGLISH, true);
        secondAssessedInTime.setSubmissionDate(dueDate.minusMinutes(30));
        secondAssessedInTime.setParticipation(assessedInTime.getParticipation());
        secondAssessedInTime = submissionTestRepository.save(secondAssessedInTime);

        participationUtilService.addResultToSubmission(assessedInTime, AssessmentType.MANUAL, tutor, 100D, true, now.minusHours(5));
        // a complaint response adds a second result to the same submission
        participationUtilService.addResultToSubmission(assessedInTime, AssessmentType.MANUAL, tutor, 90D, true, now.minusHours(4));
        participationUtilService.addResultToSubmission(secondAssessedInTime, AssessmentType.MANUAL, tutor, 100D, true, now.minusHours(4));
        participationUtilService.addResultToSubmission(assessedLate, AssessmentType.MANUAL, tutor, 100D, false, now.minusHours(3));

        ProgrammingExercise programmingExercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(course);
        programmingExercise.setAssessmentType(AssessmentType.AUTOMATIC);
        programmingExercise = programmingExerciseRepository.save(programmingExercise);
        ProgrammingSubmission programmingSubmission = ParticipationFactory.generateProgrammingSubmission(true);
        programmingSubmission.setSubmissionDate(dueDate.minusHours(1));
        programmingSubmission = programmingExerciseUtilService.addProgrammingSubmission(programmingExercise, programmingSubmission, TEST_PREFIX + "student1");
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, now.minusHours(1), programmingSubmission);
        return course;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetAssessmentDashboardStats_assessmentCounterMatchesSubmissionsOfManualExercises() throws Exception {
        Course course = createCourseForAssessmentCounterTests();

        StatsForDashboardDTO stats = request.get("/api/course/courses/" + course.getId() + "/stats-for-assessment-dashboard", HttpStatus.OK, StatsForDashboardDTO.class);

        // the automatically assessed programming exercise is neither part of the submissions nor of the assessments
        assertThat(stats.getNumberOfSubmissions().inTime()).isEqualTo(3L);
        assertThat(stats.getNumberOfSubmissions().late()).isEqualTo(1L);
        // three assessed submissions: the first in-time one counts once although it has two results, the second one of the same participation counts separately,
        // and the late one counts although its result is not rated
        assertThat(stats.getTotalNumberOfAssessments()).as("assessments are counted per submission, like the submissions they relate to").isEqualTo(3L);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetCourseManagementDetailData_assessmentCounterMatchesSubmissionsOfManualExercises() throws Exception {
        Course course = createCourseForAssessmentCounterTests();

        var courseDTO = request.get("/api/course/courses/" + course.getId() + "/management-detail", HttpStatus.OK, CourseManagementDetailViewDTO.class);

        // the automatically assessed programming exercise is neither part of the submissions nor of the assessments
        assertThat(courseDTO.currentMaxAssessments()).isEqualTo(4L);
        assertThat(courseDTO.currentAbsoluteAssessments()).as("every assessed submission counts, including the unrated late one and both ones of the same participation")
                .isEqualTo(3L);
        assertThat(courseDTO.currentPercentageAssessments()).isEqualTo(75.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetAssessmentDashboardStats_withAssessments() throws Exception {
        String validModel = TestResourceUtils.loadFileFromResources("test-data/model-submission/model.54727.json");
        // addEnrolledCourseWithExercisesAndSubmissions calls enrollPrefixedUsersInCourse internally
        Course testCourse = courseUtilService.addEnrolledCourseWithExercisesAndSubmissions(TEST_PREFIX, "", 6, 4, 2, 0, true, 0, validModel);
        StatsForDashboardDTO stats = request.get("/api/course/courses/" + testCourse.getId() + "/stats-for-assessment-dashboard", HttpStatus.OK, StatsForDashboardDTO.class);
        var tutorLeaderboardEntries = stats.getTutorLeaderboardEntries().stream().sorted(Comparator.comparing(TutorLeaderboardDTO::userId)).toList();

        // the first two tutors did assess 2 submissions in 2 exercises. The second two only 2 in one exercise.
        assertThat(tutorLeaderboardEntries.getFirst().numberOfAssessments()).isEqualTo(4);
        assertThat(tutorLeaderboardEntries.get(1).numberOfAssessments()).isEqualTo(4);
        assertThat(tutorLeaderboardEntries.get(2).numberOfAssessments()).isEqualTo(2);
        assertThat(tutorLeaderboardEntries.get(3).numberOfAssessments()).isEqualTo(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetAssessmentDashboardStats_withAssessmentsAndComplaints() throws Exception {
        String validModel = TestResourceUtils.loadFileFromResources("test-data/model-submission/model.54727.json");
        Course testCourse = courseUtilService.addEnrolledCourseWithExercisesAndSubmissions(TEST_PREFIX, "", 6, 4, 4, 2, true, 0, validModel);
        StatsForDashboardDTO stats = request.get("/api/course/courses/" + testCourse.getId() + "/stats-for-assessment-dashboard", HttpStatus.OK, StatsForDashboardDTO.class);
        var tutorLeaderboardEntries = stats.getTutorLeaderboardEntries().stream().sorted(Comparator.comparing(TutorLeaderboardDTO::userId)).toList();

        // the first two tutors did assess 2 submissions in 2 exercises. The second two only 2 in one exercise.
        assertThat(tutorLeaderboardEntries.getFirst().numberOfAssessments()).isEqualTo(8);
        assertThat(tutorLeaderboardEntries.get(1).numberOfAssessments()).isEqualTo(8);
        assertThat(tutorLeaderboardEntries.get(2).numberOfAssessments()).isEqualTo(4);
        assertThat(tutorLeaderboardEntries.get(3).numberOfAssessments()).isEqualTo(4);

        assertThat(tutorLeaderboardEntries.getFirst().numberOfTutorComplaints()).isEqualTo(4);
        assertThat(tutorLeaderboardEntries.get(1).numberOfTutorComplaints()).isEqualTo(4);
        assertThat(tutorLeaderboardEntries.get(2).numberOfTutorComplaints()).isEqualTo(2);
        assertThat(tutorLeaderboardEntries.get(3).numberOfTutorComplaints()).isEqualTo(2);

        assertThat(tutorLeaderboardEntries.getFirst().numberOfNotAnsweredMoreFeedbackRequests()).isZero();
        assertThat(tutorLeaderboardEntries.get(1).numberOfNotAnsweredMoreFeedbackRequests()).isZero();
        assertThat(tutorLeaderboardEntries.get(2).numberOfNotAnsweredMoreFeedbackRequests()).isZero();
        assertThat(tutorLeaderboardEntries.get(3).numberOfNotAnsweredMoreFeedbackRequests()).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetAssessmentDashboardStats_withAssessmentsAndFeedbackRequests() throws Exception {
        String validModel = TestResourceUtils.loadFileFromResources("test-data/model-submission/model.54727.json");
        Course testCourse = courseUtilService.addEnrolledCourseWithExercisesAndSubmissions(TEST_PREFIX, "", 6, 4, 4, 2, false, 0, validModel);
        StatsForDashboardDTO stats = request.get("/api/course/courses/" + testCourse.getId() + "/stats-for-assessment-dashboard", HttpStatus.OK, StatsForDashboardDTO.class);
        var tutorLeaderboardEntries = stats.getTutorLeaderboardEntries().stream().sorted(Comparator.comparing(TutorLeaderboardDTO::userId)).toList();

        // the first two tutors did assess 2 submissions in 2 exercises. The second two only 2 in one exercise.
        assertThat(tutorLeaderboardEntries.getFirst().numberOfAssessments()).isEqualTo(8);
        assertThat(tutorLeaderboardEntries.get(1).numberOfAssessments()).isEqualTo(8);
        assertThat(tutorLeaderboardEntries.get(2).numberOfAssessments()).isEqualTo(4);
        assertThat(tutorLeaderboardEntries.get(3).numberOfAssessments()).isEqualTo(4);

        assertThat(tutorLeaderboardEntries.getFirst().numberOfTutorComplaints()).isZero();
        assertThat(tutorLeaderboardEntries.get(1).numberOfTutorComplaints()).isZero();
        assertThat(tutorLeaderboardEntries.get(2).numberOfTutorComplaints()).isZero();
        assertThat(tutorLeaderboardEntries.get(3).numberOfTutorComplaints()).isZero();

        assertThat(tutorLeaderboardEntries.getFirst().numberOfNotAnsweredMoreFeedbackRequests()).isEqualTo(4);
        assertThat(tutorLeaderboardEntries.get(1).numberOfNotAnsweredMoreFeedbackRequests()).isEqualTo(4);
        assertThat(tutorLeaderboardEntries.get(2).numberOfNotAnsweredMoreFeedbackRequests()).isEqualTo(2);
        assertThat(tutorLeaderboardEntries.get(3).numberOfNotAnsweredMoreFeedbackRequests()).isEqualTo(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetAssessmentDashboardStats_withAssessmentsAndComplaintsAndResponses() throws Exception {
        String validModel = TestResourceUtils.loadFileFromResources("test-data/model-submission/model.54727.json");

        Course testCourse = courseUtilService.addEnrolledCourseWithExercisesAndSubmissions(TEST_PREFIX, "", 6, 4, 4, 2, true, 1, validModel);

        StatsForDashboardDTO stats = request.get("/api/course/courses/" + testCourse.getId() + "/stats-for-assessment-dashboard", HttpStatus.OK, StatsForDashboardDTO.class);
        var tutorLeaderboardEntries = stats.getTutorLeaderboardEntries().stream().sorted(Comparator.comparing(TutorLeaderboardDTO::userId)).toList();

        // the first two tutors did assess 2 submissions in 2 exercises. The second two only 2 in one exercise.
        assertThat(tutorLeaderboardEntries.getFirst().numberOfAssessments()).isEqualTo(8);
        assertThat(tutorLeaderboardEntries.get(1).numberOfAssessments()).isEqualTo(8);
        assertThat(tutorLeaderboardEntries.get(2).numberOfAssessments()).isEqualTo(4);
        assertThat(tutorLeaderboardEntries.get(3).numberOfAssessments()).isEqualTo(4);
        assertThat(tutorLeaderboardEntries.get(4).numberOfAssessments()).isZero();

        assertThat(tutorLeaderboardEntries.getFirst().numberOfTutorComplaints()).isEqualTo(4);
        assertThat(tutorLeaderboardEntries.get(1).numberOfTutorComplaints()).isEqualTo(4);
        assertThat(tutorLeaderboardEntries.get(2).numberOfTutorComplaints()).isEqualTo(2);
        assertThat(tutorLeaderboardEntries.get(3).numberOfTutorComplaints()).isEqualTo(2);
        assertThat(tutorLeaderboardEntries.get(4).numberOfTutorComplaints()).isZero();

        assertThat(tutorLeaderboardEntries.getFirst().numberOfAcceptedComplaints()).isEqualTo(2);
        assertThat(tutorLeaderboardEntries.get(1).numberOfAcceptedComplaints()).isEqualTo(2);
        assertThat(tutorLeaderboardEntries.get(2).numberOfAcceptedComplaints()).isEqualTo(1);
        assertThat(tutorLeaderboardEntries.get(3).numberOfAcceptedComplaints()).isEqualTo(1);
        assertThat(tutorLeaderboardEntries.get(4).numberOfAcceptedComplaints()).isZero();

        assertThat(tutorLeaderboardEntries.getFirst().numberOfComplaintResponses()).isZero();
        assertThat(tutorLeaderboardEntries.get(1).numberOfComplaintResponses()).isZero();
        assertThat(tutorLeaderboardEntries.get(2).numberOfComplaintResponses()).isZero();
        assertThat(tutorLeaderboardEntries.get(3).numberOfComplaintResponses()).isZero();
        assertThat(tutorLeaderboardEntries.get(4).numberOfComplaintResponses()).isEqualTo(6);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetAssessmentDashboardStats_withAssessmentsAndFeedBackRequestsAndResponses() throws Exception {
        String validModel = TestResourceUtils.loadFileFromResources("test-data/model-submission/model.54727.json");

        Course testCourse = courseUtilService.addEnrolledCourseWithExercisesAndSubmissions(TEST_PREFIX, "", 6, 4, 4, 2, false, 1, validModel);

        StatsForDashboardDTO stats = request.get("/api/course/courses/" + testCourse.getId() + "/stats-for-assessment-dashboard", HttpStatus.OK, StatsForDashboardDTO.class);
        var tutorLeaderboardEntries = stats.getTutorLeaderboardEntries().stream().sorted(Comparator.comparing(TutorLeaderboardDTO::userId)).toList();

        // the first two tutors did assess 2 submissions in 2 exercises. The second two only 2 in one exercise.
        assertThat(tutorLeaderboardEntries.getFirst().numberOfAssessments()).isEqualTo(8);
        assertThat(tutorLeaderboardEntries.get(1).numberOfAssessments()).isEqualTo(8);
        assertThat(tutorLeaderboardEntries.get(2).numberOfAssessments()).isEqualTo(4);
        assertThat(tutorLeaderboardEntries.get(3).numberOfAssessments()).isEqualTo(4);
        assertThat(tutorLeaderboardEntries.get(4).numberOfAssessments()).isZero();

        assertThat(tutorLeaderboardEntries.getFirst().numberOfTutorMoreFeedbackRequests()).isEqualTo(4);
        assertThat(tutorLeaderboardEntries.get(1).numberOfTutorMoreFeedbackRequests()).isEqualTo(4);
        assertThat(tutorLeaderboardEntries.get(2).numberOfTutorMoreFeedbackRequests()).isEqualTo(2);
        assertThat(tutorLeaderboardEntries.get(3).numberOfTutorMoreFeedbackRequests()).isEqualTo(2);
        assertThat(tutorLeaderboardEntries.get(4).numberOfTutorMoreFeedbackRequests()).isZero();

        assertThat(tutorLeaderboardEntries.getFirst().numberOfNotAnsweredMoreFeedbackRequests()).isEqualTo(2);
        assertThat(tutorLeaderboardEntries.get(1).numberOfNotAnsweredMoreFeedbackRequests()).isEqualTo(2);
        assertThat(tutorLeaderboardEntries.get(2).numberOfNotAnsweredMoreFeedbackRequests()).isEqualTo(1);
        assertThat(tutorLeaderboardEntries.get(3).numberOfNotAnsweredMoreFeedbackRequests()).isEqualTo(1);
        assertThat(tutorLeaderboardEntries.get(4).numberOfNotAnsweredMoreFeedbackRequests()).isZero();

        assertThat(tutorLeaderboardEntries.getFirst().numberOfAnsweredMoreFeedbackRequests()).isEqualTo(2);
        assertThat(tutorLeaderboardEntries.get(1).numberOfAnsweredMoreFeedbackRequests()).isEqualTo(2);
        assertThat(tutorLeaderboardEntries.get(2).numberOfAnsweredMoreFeedbackRequests()).isEqualTo(1);
        assertThat(tutorLeaderboardEntries.get(3).numberOfAnsweredMoreFeedbackRequests()).isEqualTo(1);
        assertThat(tutorLeaderboardEntries.get(4).numberOfAnsweredMoreFeedbackRequests()).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetAssessmentDashboardStats_withAssessmentsAndComplaintsAndResponses_Large() throws Exception {
        String validModel = TestResourceUtils.loadFileFromResources("test-data/model-submission/model.54727.json");
        int exercises = 9;
        int submissions = 5;
        int assessments = 5;
        int complaints = 3;

        Course testCourse = courseUtilService.addEnrolledCourseWithExercisesAndSubmissions(TEST_PREFIX, "", exercises, submissions, assessments, complaints, true, complaints,
                validModel);

        StatsForDashboardDTO stats = request.get("/api/course/courses/" + testCourse.getId() + "/stats-for-assessment-dashboard", HttpStatus.OK, StatsForDashboardDTO.class);
        var tutorLeaderboardEntries = stats.getTutorLeaderboardEntries().stream().sorted(Comparator.comparing(TutorLeaderboardDTO::userId)).toList();

        // the first two tutors did assess 5 submissions of 3 exercises. The rest two only 5 of two exercises.
        assertThat(tutorLeaderboardEntries.getFirst().numberOfAssessments()).isEqualTo(3 * submissions);
        assertThat(tutorLeaderboardEntries.get(1).numberOfAssessments()).isEqualTo(2 * submissions);
        assertThat(tutorLeaderboardEntries.get(2).numberOfAssessments()).isEqualTo(2 * submissions);
        assertThat(tutorLeaderboardEntries.get(3).numberOfAssessments()).isEqualTo(2 * submissions);
        assertThat(tutorLeaderboardEntries.get(4).numberOfAssessments()).isZero();

        assertThat(tutorLeaderboardEntries.getFirst().numberOfTutorComplaints()).isEqualTo(3 * complaints);
        assertThat(tutorLeaderboardEntries.get(1).numberOfTutorComplaints()).isEqualTo(2 * complaints);
        assertThat(tutorLeaderboardEntries.get(2).numberOfTutorComplaints()).isEqualTo(2 * complaints);
        assertThat(tutorLeaderboardEntries.get(3).numberOfTutorComplaints()).isEqualTo(2 * complaints);
        assertThat(tutorLeaderboardEntries.get(4).numberOfTutorComplaints()).isZero();

        assertThat(tutorLeaderboardEntries.getFirst().numberOfAcceptedComplaints()).isEqualTo(3 * complaints);
        assertThat(tutorLeaderboardEntries.get(1).numberOfAcceptedComplaints()).isEqualTo(2 * complaints);
        assertThat(tutorLeaderboardEntries.get(2).numberOfAcceptedComplaints()).isEqualTo(2 * complaints);
        assertThat(tutorLeaderboardEntries.get(3).numberOfAcceptedComplaints()).isEqualTo(2 * complaints);
        assertThat(tutorLeaderboardEntries.get(4).numberOfAcceptedComplaints()).isZero();

        assertThat(tutorLeaderboardEntries.getFirst().numberOfComplaintResponses()).isZero();
        assertThat(tutorLeaderboardEntries.get(1).numberOfComplaintResponses()).isZero();
        assertThat(tutorLeaderboardEntries.get(2).numberOfComplaintResponses()).isZero();
        assertThat(tutorLeaderboardEntries.get(3).numberOfComplaintResponses()).isZero();
        // 9 exercises, for each one there are 5 complaintResponses
        assertThat(tutorLeaderboardEntries.get(4).numberOfComplaintResponses()).isEqualTo(exercises * complaints);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetCourse() throws Exception {
        List<Course> testCourses = courseUtilService.createEnrolledCoursesWithExercisesAndLectures(TEST_PREFIX, false, 0);
        for (Course testCourse : testCourses) {
            CourseWithExercisesDTO courseWithExercises = request.get("/api/course/courses/" + testCourse.getId() + "/with-exercises", HttpStatus.OK, CourseWithExercisesDTO.class);
            CourseManagementDTO courseOnly = request.get("/api/course/courses/" + testCourse.getId() + "/for-instructor", HttpStatus.OK, CourseManagementDTO.class);

            // Check course properties on courseOnly
            assertThat(courseOnly.endDate()).as("End date is after start date").isAfter(courseOnly.startDate());
            assertThat(courseOnly.maxComplaints()).as("Max complaints is correct").isEqualTo(3);
            assertThat(courseOnly.presentationScore()).as("Presentation score is correct").isEqualTo(2);
            assertThat(courseOnly.numberOfStudents()).as("Amount of students is correct").isEqualTo(8);
            assertThat(courseOnly.numberOfTeachingAssistants()).as("Amount of teaching assistants is correct").isEqualTo(5);
            assertThat(courseOnly.numberOfEditors()).as("Amount of editors is correct").isEqualTo(1);
            assertThat(courseOnly.numberOfInstructors()).as("Amount of instructors is correct").isEqualTo(1);

            boolean isFirstCourse = courseOnly.id() == testCourses.getFirst().getId();
            assertThat(courseOnly.hasTeachingMaterial()).isEqualTo(isFirstCourse);
            assertThat(courseWithExercises.course().hasTeachingMaterial()).isNull();

            // courseWithExercises reports neither the settings with a table of their own nor the member counts
            assertThat(courseWithExercises.course().athenaGradingFeedbackEnabled()).isNull();
            assertThat(courseWithExercises.course().athenaFormativeFeedbackEnabled()).isNull();
            assertThat(courseWithExercises.course().presentationAssessmentsEnabled()).isNull();

            // Assert that the other course properties on courseWithExercises match those of courseOnly
            assertThat(courseWithExercises.course()).as("courseWithExercises same as courseOnly").usingRecursiveComparison()
                    .ignoringFields("hasTeachingMaterial", "numberOfStudents", "numberOfTeachingAssistants", "numberOfEditors", "numberOfInstructors", "courseConfiguration",
                            "athenaGradingFeedbackEnabled", "athenaFormativeFeedbackEnabled", "presentationAssessmentsEnabled")
                    .isEqualTo(courseOnly);

            // Verify presence of exercises in mock courses
            // - Course 1 has 5 exercises in total, 4 exercises with relevant participations
            // - Course 2 has 0 exercises in total, 0 exercises with relevant participations
            int numberOfExercises = isFirstCourse ? 5 : 0;
            if (numberOfExercises == 0) {
                assertThat(courseWithExercises.exercises()).as("Course contains no exercises").isNullOrEmpty();
            }
            else {
                assertThat(courseWithExercises.exercises()).as("Course contains correct number of exercises").hasSize(numberOfExercises);

                // GET api/course/courses stopped carrying exercises; with-exercises is now the only tutor-facing route
                // for them, so the assessment-relevant fields must still reach the tutor from there.
                var programmingExercise = courseWithExercises.exercises().stream().filter(exercise -> "programming".equals(exercise.type())).findFirst().orElseThrow();
                assertThat(((ProgrammingExerciseResponseDTO) programmingExercise).problemStatement()).as("Tutor still receives the problem statement")
                        .isEqualTo("Problem Statement");
                assertThat(((ProgrammingExerciseResponseDTO) programmingExercise).gradingInstructions()).as("Tutor still receives the grading instructions")
                        .isEqualTo("some grading instructions");
            }
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetCategoriesInCourse() throws Exception {
        List<Course> testCourses = courseUtilService.createEnrolledCoursesWithExercisesAndLectures(TEST_PREFIX, false, 0);
        Course course1 = testCourses.getFirst();
        Course course2 = testCourses.get(1);
        List<String> categories1 = request.getList("/api/course/courses/" + course1.getId() + "/categories", HttpStatus.OK, String.class);
        assertThat(categories1).as("Correct categories in course1").containsExactlyInAnyOrder("Category", "Modeling", "Quiz", "File", "Text", "Programming");
        List<String> categories2 = request.getList("/api/course/courses/" + course2.getId() + "/categories", HttpStatus.OK, String.class);
        assertThat(categories2).as("No categories in course2").isEmpty();
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor2", roles = "USER")
    void testGetCategoriesInCourse_instructorNotInCourse() throws Exception {
        Course testCourse = courseUtilService.createCourse();
        request.get("/api/course/courses/" + testCourse.getId() + "/categories", HttpStatus.FORBIDDEN, Set.class);
    }

    @Test
    @WithMockUser(username = "ab12cde")
    void testEnrollInCourse() throws Exception {
        ZonedDateTime pastTimestamp = ZonedDateTime.now().minusDays(5);
        ZonedDateTime futureTimestamp = ZonedDateTime.now().plusDays(5);
        Course course1 = CourseFactory.generateCourse(null, pastTimestamp, futureTimestamp, new HashSet<>());
        Course course2 = CourseFactory.generateCourse(null, pastTimestamp, futureTimestamp, new HashSet<>());
        course1.setEnrollmentEnabled(true);
        course1.setEnrollmentStartDate(pastTimestamp);
        course2.setEnrollmentEndDate(futureTimestamp);

        course1 = courseRepository.save(course1);
        course2 = courseRepository.save(course2);

        // enroll endpoint now returns Void; verify enrollment via UCR
        request.postWithoutLocation("/api/course/courses/" + course1.getId() + "/enroll", null, HttpStatus.OK, null);
        User enrolledUser = userRepository.findOneByLogin("ab12cde").orElseThrow();
        assertThat(userCourseRoleTestRepository.existsByUser_IdAndCourse_IdAndRole(enrolledUser.getId(), course1.getId(), CourseRole.STUDENT))
                .as("User is enrolled in course as STUDENT").isTrue();

        List<AuditEvent> auditEvents = auditEventRepository.find("ab12cde", Instant.now().minusSeconds(20), Constants.ENROLL_IN_COURSE);
        AuditEvent auditEvent = auditEvents.stream().max(Comparator.comparing(AuditEvent::getTimestamp)).orElse(null);
        assertThat(auditEvent).as("Audit Event for course enrollment added").isNotNull();
        assertThat(auditEvent.getData()).as("Correct Event Data").containsEntry("course", course1.getTitle());

        request.postWithResponseBody("/api/course/courses/" + course2.getId() + "/enroll", null, Set.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = "ab12cde")
    void testEnrollInCourse_notMeetsDate() throws Exception {
        ZonedDateTime pastTimestamp = ZonedDateTime.now().minusDays(5);
        ZonedDateTime futureTimestamp = ZonedDateTime.now().plusDays(5);
        Course notYetStartedCourse = CourseFactory.generateCourse(null, futureTimestamp, futureTimestamp, new HashSet<>());
        Course finishedCourse = CourseFactory.generateCourse(null, pastTimestamp, pastTimestamp, new HashSet<>());
        notYetStartedCourse.setEnrollmentEnabled(true);
        notYetStartedCourse.setEnrollmentStartDate(futureTimestamp);
        notYetStartedCourse.setEnrollmentEndDate(futureTimestamp);

        notYetStartedCourse = courseRepository.save(notYetStartedCourse);
        finishedCourse = courseRepository.save(finishedCourse);

        request.postWithoutResponseBody("/api/course/courses/" + notYetStartedCourse.getId() + "/enroll", null, HttpStatus.FORBIDDEN);
        request.postWithoutResponseBody("/api/course/courses/" + finishedCourse.getId() + "/enroll", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUnenrollFromCourse() throws Exception {
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");

        Course[] courses = generateCoursesForUnenrollmentTest();
        courseRepository.saveAll(Arrays.stream(courses).toList());

        testUnenrollFromCourseSuccessfull(courses[0]);
        request.postWithoutResponseBody("/api/course/courses/" + courses[1].getId() + "/unenroll", null, HttpStatus.FORBIDDEN);
        request.postWithoutResponseBody("/api/course/courses/" + courses[2].getId() + "/unenroll", null, HttpStatus.FORBIDDEN);
    }

    private void testUnenrollFromCourseSuccessfull(Course course) throws Exception {
        // unenrollFromCourse returns 200 with no body (ResponseEntity<Void>)
        request.postWithoutLocation("/api/course/courses/" + course.getId() + "/unenroll", null, HttpStatus.OK, null);
        // Verify student is no longer enrolled in the course via UCR
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        assertThat(userCourseRoleTestRepository.existsByUser_IdAndCourse_IdAndRole(student.getId(), course.getId(), CourseRole.STUDENT)).as("User is not enrolled in course")
                .isFalse();
        List<AuditEvent> auditEvents = auditEventRepository.find(TEST_PREFIX + "student1", Instant.now().minusSeconds(20), Constants.UNENROLL_FROM_COURSE);
        assertThat(auditEvents).as("Audit Event for course unenrollment added").hasSize(1);
        AuditEvent auditEvent = auditEvents.getFirst();
        assertThat(auditEvent.getData()).as("Correct Event Data").containsEntry("course", course.getTitle());
    }

    private Course[] generateCoursesForUnenrollmentTest() {
        Course[] courses = new Course[3];

        ZonedDateTime pastTimestamp = ZonedDateTime.now().minusDays(1);
        ZonedDateTime futureTimestamp = ZonedDateTime.now().plusDays(1);
        courses[0] = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        courses[1] = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        courses[2] = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        courses[0].setUnenrollmentEnabled(true);
        courses[0].setUnenrollmentEndDate(futureTimestamp);
        courses[1].setUnenrollmentEnabled(false);
        courses[2].setUnenrollmentEnabled(true);
        courses[2].setUnenrollmentEndDate(pastTimestamp);

        return courses;
    }

    @Test
    @WithMockUser(username = OTHER_PREFIX + "instructor2", roles = "USER")
    void testUpdateCourse_instructorNotInCourse() throws Exception {
        var course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course = testEntityStore.store(course);

        request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(course.getId(), course)).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetAllStudentsOrTutorsOrInstructorsInCourse() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);

        // Get all students for course
        List<CourseMemberDTO> students = request.getList("/api/course/courses/" + course.getId() + "/students", HttpStatus.OK, CourseMemberDTO.class);
        assertThat(students).as("All students in course found").hasSize(NUMBER_OF_STUDENTS);

        // Get all tutors for course
        List<CourseMemberDTO> tutors = request.getList("/api/course/courses/" + course.getId() + "/tutors", HttpStatus.OK, CourseMemberDTO.class);
        assertThat(tutors).as("All tutors in course found").hasSize(NUMBER_OF_TUTORS);

        // Get all instructors for course
        List<CourseMemberDTO> instructors = request.getList("/api/course/courses/" + course.getId() + "/instructors", HttpStatus.OK, CourseMemberDTO.class);
        assertThat(instructors).as("All instructors in course found").hasSize(NUMBER_OF_INSTRUCTORS);
    }

    /**
     * Searches for others users of a course in multiple roles
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testSearchStudentsAndTutorsAndInstructorsInCourse() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);

        LinkedMultiValueMap<String, String> parameters = new LinkedMultiValueMap<>();
        parameters.add("nameOfUser", "student1");

        // users must not be able to find themselves
        List<CourseMemberDTO> student1 = request.getList("/api/course/courses/" + course.getId() + "/search-other-users", HttpStatus.OK, CourseMemberDTO.class, parameters);
        assertThat(student1).as("User could not find themself").hasSize(0);

        // find another student for course
        parameters.set("nameOfUser", "student2");
        List<CourseMemberDTO> student2 = request.getList("/api/course/courses/" + course.getId() + "/search-other-users", HttpStatus.OK, CourseMemberDTO.class, parameters);
        assertThat(student2).as("Another student in course found").hasSize(1);
        // the search result only carries the data needed to pick a user
        assertThat(student2.getFirst().login()).isNotNull();
        assertThat(student2.getFirst().email()).isNull();

        // find a tutor for course
        parameters.set("nameOfUser", "tutor1");
        List<CourseMemberDTO> tutor = request.getList("/api/course/courses/" + course.getId() + "/search-other-users", HttpStatus.OK, CourseMemberDTO.class, parameters);
        assertThat(tutor).as("A tutors in course found").hasSize(1);

        // find an instructors for course
        parameters.set("nameOfUser", "instructor");
        List<CourseMemberDTO> instructor = request.getList("/api/course/courses/" + course.getId() + "/search-other-users", HttpStatus.OK, CourseMemberDTO.class, parameters);
        assertThat(instructor).as("An instructors in course found").hasSize(1);
    }

    /**
     * Tries to search for users of another course and expects to be forbidden
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testSearchStudentsAndTutorsAndInstructorsInOtherCourse_forbidden() throws Exception {
        Course course = courseUtilService.createCourse();

        LinkedMultiValueMap<String, String> parameters = new LinkedMultiValueMap<>();
        parameters.add("nameOfUser", "student2");

        // find a user in another course
        request.getList("/api/course/courses/" + course.getId() + "/search-other-users", HttpStatus.FORBIDDEN, CourseMemberDTO.class, parameters);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetAllEditorsInCourse() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);

        // Get all editors for course
        List<CourseMemberDTO> editors = request.getList("/api/course/courses/" + course.getId() + "/editors", HttpStatus.OK, CourseMemberDTO.class);
        assertThat(editors).as("All editors in course found").hasSize(NUMBER_OF_EDITORS);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetAllStudentsOrTutorsOrInstructorsInCourse_AsInstructorOfOtherCourse_forbidden() throws Exception {
        Course course = courseUtilService.createCourse();
        testGetAllStudentsOrTutorsOrInstructorsInCourse__forbidden(course);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetAllStudentsOrTutorsOrInstructorsInCourse_AsTutor_forbidden() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        testGetAllStudentsOrTutorsOrInstructorsInCourse__forbidden(course);
    }

    private void testGetAllStudentsOrTutorsOrInstructorsInCourse__forbidden(Course course) throws Exception {
        request.getList("/api/course/courses/" + course.getId() + "/students", HttpStatus.FORBIDDEN, CourseMemberDTO.class);
        request.getList("/api/course/courses/" + course.getId() + "/tutors", HttpStatus.FORBIDDEN, CourseMemberDTO.class);
        request.getList("/api/course/courses/" + course.getId() + "/instructors", HttpStatus.FORBIDDEN, CourseMemberDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAddStudentOrTutorOrInstructorToCourse_AsInstructorOfOtherCourse_forbidden() throws Exception {
        Course course = courseUtilService.createCourse();
        testAddStudentOrTutorOrEditorOrInstructorToCourse(course, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testAddStudentOrTutorOrInstructorToCourse_AsTutor_forbidden() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        testAddStudentOrTutorOrEditorOrInstructorToCourse(course, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAddStudentOrTutorOrInstructorToCourse_WithNonExistingUser() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);

        request.postWithoutLocation("/api/course/courses/" + course.getId() + "/students/maxMustermann", null, HttpStatus.NOT_FOUND, null);
        request.postWithoutLocation("/api/course/courses/" + course.getId() + "/tutors/maxMustermann", null, HttpStatus.NOT_FOUND, null);
        request.postWithoutLocation("/api/course/courses/" + course.getId() + "/editors/maxMustermann", null, HttpStatus.NOT_FOUND, null);
        request.postWithoutLocation("/api/course/courses/" + course.getId() + "/instructors/maxMustermann", null, HttpStatus.NOT_FOUND, null);
    }

    private void testAddStudentOrTutorOrEditorOrInstructorToCourse(Course course, HttpStatus httpStatus) throws Exception {
        request.postWithoutLocation("/api/course/courses/" + course.getId() + "/students/" + TEST_PREFIX + "student1", null, httpStatus, null);
        request.postWithoutLocation("/api/course/courses/" + course.getId() + "/tutors/" + TEST_PREFIX + "tutor1", null, httpStatus, null);
        request.postWithoutLocation("/api/course/courses/" + course.getId() + "/editors/" + TEST_PREFIX + "editor1", null, httpStatus, null);
        request.postWithoutLocation("/api/course/courses/" + course.getId() + "/instructors/" + TEST_PREFIX + "instructor1", null, httpStatus, null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRemoveStudentOrTutorOrInstructorFromCourse() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        testRemoveStudentOrTutorOrEditorOrInstructorFromCourse_forbidden(course, HttpStatus.OK);
        // TODO check that the roles have changed accordingly
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRemoveStudentOrTutorOrInstructorFromCourse_WithNonExistingUser() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        request.delete("/api/course/courses/" + course.getId() + "/students/maxMustermann", HttpStatus.NOT_FOUND);
        request.delete("/api/course/courses/" + course.getId() + "/tutors/maxMustermann", HttpStatus.NOT_FOUND);
        request.delete("/api/course/courses/" + course.getId() + "/editors/maxMustermann", HttpStatus.NOT_FOUND);
        request.delete("/api/course/courses/" + course.getId() + "/instructors/maxMustermann", HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testRemoveStudentOrTutorOrInstructorFromCourse_AsInstructorOfOtherCourse_forbidden() throws Exception {
        Course course = courseUtilService.createCourse();
        testRemoveStudentOrTutorOrEditorOrInstructorFromCourse_forbidden(course, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testRemoveStudentOrTutorOrInstructorFromCourse_AsTutor_forbidden() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        testRemoveStudentOrTutorOrEditorOrInstructorFromCourse_forbidden(course, HttpStatus.FORBIDDEN);
    }

    private void testRemoveStudentOrTutorOrEditorOrInstructorFromCourse_forbidden(Course course, HttpStatus httpStatus) throws Exception {
        // Retrieve users from whom to remove groups
        User student = userRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        User tutor = userRepository.findOneByLogin(TEST_PREFIX + "tutor1").orElseThrow();
        User editor = userRepository.findOneByLogin(TEST_PREFIX + "editor1").orElseThrow();
        User instructor = userRepository.findOneByLogin(TEST_PREFIX + "instructor1").orElseThrow();

        // Remove users from course membership
        request.delete("/api/course/courses/" + course.getId() + "/students/" + student.getLogin(), httpStatus);
        request.delete("/api/course/courses/" + course.getId() + "/tutors/" + tutor.getLogin(), httpStatus);
        request.delete("/api/course/courses/" + course.getId() + "/editors/" + editor.getLogin(), httpStatus);
        request.delete("/api/course/courses/" + course.getId() + "/instructors/" + instructor.getLogin(), httpStatus);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetLockedSubmissionsForCourseAsTutor() throws Exception {
        Course course = modelingExerciseUtilService.addEnrolledCourseWithDifferentModelingExercises(TEST_PREFIX);
        ModelingExercise classExercise = ExerciseUtilService.findModelingExerciseWithTitle(course.getExercises(), "ClassDiagram");

        List<LockedCourseSubmissionDTO> lockedSubmissions = request.getList("/api/course/courses/" + course.getId() + "/locked-submissions", HttpStatus.OK,
                LockedCourseSubmissionDTO.class);
        assertThat(lockedSubmissions).as("Locked Submissions is not null").isNotNull();
        assertThat(lockedSubmissions).as("Locked Submissions length is 0").isEmpty();

        String validModel = TestResourceUtils.loadFileFromResources("test-data/model-submission/model.54727.json");

        ModelingSubmission submission = ParticipationFactory.generateModelingSubmission(validModel, true);
        modelingExerciseUtilService.addModelingSubmissionWithResultAndAssessor(classExercise, submission, TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");

        submission = ParticipationFactory.generateModelingSubmission(validModel, true);
        modelingExerciseUtilService.addModelingSubmissionWithResultAndAssessor(classExercise, submission, TEST_PREFIX + "student2", TEST_PREFIX + "tutor1");

        submission = ParticipationFactory.generateModelingSubmission(validModel, true);
        modelingExerciseUtilService.addModelingSubmissionWithResultAndAssessor(classExercise, submission, TEST_PREFIX + "student3", TEST_PREFIX + "tutor1");

        lockedSubmissions = request.getList("/api/course/courses/" + course.getId() + "/locked-submissions", HttpStatus.OK, LockedCourseSubmissionDTO.class);
        assertThat(lockedSubmissions).as("Locked Submissions is not null").isNotNull();
        assertThat(lockedSubmissions).as("Locked Submissions length is 3").hasSize(3);
        assertThat(lockedSubmissions).extracting(locked -> locked.participation().submissionCount()).as("each student handed in one submission").containsOnly(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetLockedSubmissionsForCourseAsStudent() throws Exception {
        List<LockedCourseSubmissionDTO> lockedSubmissions = request.getList("/api/course/courses/1/locked-submissions", HttpStatus.FORBIDDEN, LockedCourseSubmissionDTO.class);
        assertThat(lockedSubmissions).as("Locked Submissions is null").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testArchiveCourseAsStudent_forbidden() throws Exception {
        request.put("/api/course/courses/" + 1 + "/archive", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testArchiveCourseAsTutor_forbidden() throws Exception {
        request.put("/api/course/courses/" + 1 + "/archive", null, HttpStatus.FORBIDDEN);
    }

    private Course archiveCourseWithTestModelingAndFileUploadExercises() throws Exception {
        var course = courseUtilService.createEnrolledCourseWithTextModelingAndFileUploadExercisesAndSubmissions(TEST_PREFIX);
        request.put("/api/course/courses/" + course.getId() + "/archive", null, HttpStatus.OK);
        await().until(() -> courseRepository.findById(course.getId()).orElseThrow().getCourseArchivePath() != null);
        var updatedCourse = courseRepository.findById(course.getId()).orElseThrow();
        assertThat(updatedCourse.getCourseArchivePath()).isNotEmpty();
        return updatedCourse;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testArchiveCourseWithQuizExercise() throws Exception {
        var course = courseUtilService.createCourse();
        var quizSubmission = quizExerciseUtilService.addQuizExerciseToCourseWithParticipationAndSubmissionForUser(course, TEST_PREFIX + "student1", false);
        var archivePath = courseExamExportService.exportCourseForArchive(course, courseArchivesDirPath, Collections.synchronizedList(new ArrayList<>()), Map.of());
        assertThat(archivePath).isNotEmpty();
        extractAndAssertContent(archivePath.orElseThrow(), quizSubmission);
    }

    private void extractAndAssertContent(Path courseArchivePath, QuizSubmission quizSubmission) throws IOException {
        Path courseArchiveDir = zipFileTestUtilService.extractZipFileRecursively(courseArchivePath.toString());
        var exercise = quizSubmission.getParticipation().getExercise();
        StudentParticipation studentParticipation = (StudentParticipation) quizSubmission.getParticipation();
        assertThat(courseArchiveDir).exists();
        try (var files = Files.walk(courseArchiveDir)) {
            assertThat(files.filter(file -> Files.isDirectory(file) || Files.isRegularFile(file)))
                    // exercise directory
                    .anyMatch(file -> (exercise.getSanitizedExerciseTitle() + "_" + exercise.getId()).equals(file.getFileName().toString()))
                    // participation directory
                    .anyMatch(
                            file -> ("participation-" + studentParticipation.getId() + "-" + studentParticipation.getParticipantIdentifier()).equals(file.getFileName().toString()))
                    // exercise details file
                    .anyMatch(file -> ("Exercise-Details-quiz.json").equals(file.getFileName().toString()))
                    // drag and drop question submission pdf
                    .anyMatch(file -> file.getFileName().toString().contains("dragAndDropQuestion") && file.getFileName().toString().endsWith(".pdf"))
                    // MC submission txt file
                    .anyMatch(file -> file.getFileName().toString().contains("multiple_choice_questions_answers") && file.getFileName().toString().endsWith(".txt"))
                    // short answer submission txt file
                    .anyMatch(file -> file.getFileName().toString().contains("short_answer_questions_answers") && file.getFileName().toString().endsWith(".txt"));
        }

        RepositoryExportTestUtil.safeDeleteDirectory(courseArchiveDir);
        org.apache.commons.io.FileUtils.delete(courseArchivePath.toFile());
    }

    /**
     * Test
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void searchForStudentsInCourse() throws Exception {
        var course = courseUtilService.createEnrolledCourse(TEST_PREFIX);

        MultiValueMap<String, String> params1 = new LinkedMultiValueMap<>();
        params1.add("loginOrName", TEST_PREFIX + "student");
        List<UserDTO> students = request.getList("/api/course/courses/" + course.getId() + "/students/search", HttpStatus.OK, UserDTO.class, params1);
        assertThat(students).size().isEqualTo(8);

        params1.add("page", "1");
        params1.add("size", "3");
        List<UserDTO> secondPage = request.getList("/api/course/courses/" + course.getId() + "/students/search", HttpStatus.OK, UserDTO.class, params1);
        assertThat(secondPage).hasSize(3);

        MultiValueMap<String, String> params2 = new LinkedMultiValueMap<>();
        params2.add("loginOrName", TEST_PREFIX + "tutor");
        // should be empty as we only search for students
        List<UserDTO> tutors = request.getList("/api/course/courses/" + course.getId() + "/students/search", HttpStatus.OK, UserDTO.class, params2);
        assertThat(tutors).isEmpty();
    }

    /**
     * Test
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void searchUsersInCourse_searchForAllTutors_shouldReturnAllTutorsAndEditors() throws Exception {
        Course course = createCourseForUserSearchTest();
        // Test: search for all (no login or name) tutors (tutors includes also editors)
        var result = searchUsersTest(course, List.of("tutors"), Optional.empty(), NUMBER_OF_TUTORS + NUMBER_OF_EDITORS, true);
        assertThat(result.stream().filter(UserPublicInfoDTO::getIsEditor)).hasSize(NUMBER_OF_EDITORS);
        assertThat(result.stream().filter(UserPublicInfoDTO::getIsTeachingAssistant)).hasSize(NUMBER_OF_TUTORS);
    }

    /**
     * Test
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void searchUsersInCourse_searchForAllInstructor_shouldReturnAllInstructors() throws Exception {
        var course = createCourseForUserSearchTest();
        // Test: search for all (no login or name) instructors
        var result = searchUsersTest(course, List.of("instructors"), Optional.empty(), NUMBER_OF_INSTRUCTORS, true);
        assertThat(result.stream().filter(UserPublicInfoDTO::getIsInstructor)).hasSize(NUMBER_OF_INSTRUCTORS);
    }

    /**
     * Test
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void searchUsersInCourse_searchForAllStudents_shouldReturnBadRequest() throws Exception {
        var course = createCourseForUserSearchTest();
        // Test: Try to search for all students (should fail)
        searchUsersTest(course, List.of("students"), Optional.empty(), 0, false);
    }

    /**
     * Test
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void searchUsersInCourse_searchForStudentsAndTooShortSearchTerm_shouldReturnBadRequest() throws Exception {
        var course = createCourseForUserSearchTest();
        // Test: Try to search for all students with a too short search term (at least 3 as students are included) (should fail)
        searchUsersTest(course, List.of("students"), Optional.of("st"), 0, false);
    }

    /**
     * Test
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void searchUsersInCourse_searchForStudents_shouldReturnUsersMatchingSearchTerm() throws Exception {
        var course = createCourseForUserSearchTest();
        // Test: Try to search for students with a long enough search term (at least 3 as students are included)
        // Note: -1 as student1 is the requesting user and will not be returned
        var result = searchUsersTest(course, List.of("students"), Optional.of(TEST_PREFIX + "student"), NUMBER_OF_STUDENTS - 1, true);
        assertThat(result.stream().filter(UserPublicInfoDTO::getIsStudent)).hasSize(NUMBER_OF_STUDENTS - 1);
    }

    /**
     * Test
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void searchUsersInCourse_searchForAllTutorsAndInstructors_shouldReturnAllTutorsEditorsAndInstructors() throws Exception {
        var course = createCourseForUserSearchTest();
        // Test: Try to search for all tutors (tutors includes also editors) and instructors
        var result = searchUsersTest(course, List.of("tutors", "instructors"), Optional.empty(), NUMBER_OF_TUTORS + NUMBER_OF_EDITORS + NUMBER_OF_INSTRUCTORS, true);
        assertThat(result.stream().filter(UserPublicInfoDTO::getIsEditor)).hasSize(NUMBER_OF_EDITORS);
        assertThat(result.stream().filter(UserPublicInfoDTO::getIsTeachingAssistant)).hasSize(NUMBER_OF_TUTORS);
        assertThat(result.stream().filter(UserPublicInfoDTO::getIsInstructor)).hasSize(NUMBER_OF_INSTRUCTORS);
    }

    /**
     * Test
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void searchUsersInCourse_searchForTutorsAndInstructors_shouldReturnUsersMatchingSearchTerm() throws Exception {
        var course = createCourseForUserSearchTest();
        // Test : Try to search for all tutors (tutors includes also editors) and instructors with search term
        var result = searchUsersTest(course, List.of("tutors", "instructors"), Optional.of(TEST_PREFIX + "tutor"), NUMBER_OF_TUTORS, true);
        assertThat(result.stream().filter(UserPublicInfoDTO::getIsEditor)).isEmpty();
        assertThat(result.stream().filter(UserPublicInfoDTO::getIsTeachingAssistant)).hasSize(NUMBER_OF_TUTORS);
        assertThat(result.stream().filter(UserPublicInfoDTO::getIsInstructor)).isEmpty();
    }

    /**
     * Test
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void searchUsersInCourse_searchForStudentsTutorsAndInstructorsAndTooShortSearchTerm_shouldReturnBadRequest() throws Exception {
        var course = createCourseForUserSearchTest();
        // Test: Try to search or all students, tutors (tutors includes also editors) and instructors
        // with a too short search term (at least 3 as students are included)
        searchUsersTest(course, List.of("students", "tutors", "instructors"), Optional.of("tu"), 0, false);
    }

    /**
     * Test
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void searchUsersInCourse_searchForStudentsTutorsEditorsAndInstructors_shouldReturnUsersMatchingSearchTerm() throws Exception {
        var course = createCourseForUserSearchTest();

        // Test: Try to search or all students, tutors (tutors includes also editors)
        // and instructors with a long enough search term (at least 3 as students are included)
        var result = searchUsersTest(course, List.of("students", "tutors", "instructors"), Optional.of(TEST_PREFIX + "tutor"), NUMBER_OF_TUTORS, true);
        assertThat(result.stream().filter(UserPublicInfoDTO::getIsEditor)).isEmpty();
        assertThat(result.stream().filter(UserPublicInfoDTO::getIsTeachingAssistant)).hasSize(NUMBER_OF_TUTORS);
        assertThat(result.stream().filter(UserPublicInfoDTO::getIsInstructor)).isEmpty();
        assertThat(result.stream().filter(UserPublicInfoDTO::getIsStudent)).isEmpty();
    }

    /**
     * Test
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void searchMembersForUserMentionsSearchTermFilteringCorrect() throws Exception {
        var course = createCourseForUserSearchTest();
        MultiValueMap<String, String> queryParameter = new LinkedMultiValueMap<>();

        queryParameter.add("loginOrName", TEST_PREFIX + "tutor");
        var result = request.getList("/api/course/courses/" + course.getId() + "/members/search", HttpStatus.OK, UserNameAndLoginDTO.class, queryParameter);

        assertThat(result).hasSize(NUMBER_OF_TUTORS);
        result.forEach(dto -> assertThat(dto.name()).contains(TEST_PREFIX + "tutor"));
    }

    /**
     * Test
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void searchMembersForUserMentionsSearchResultLimit() throws Exception {
        var course = createCourseForUserSearchTest();
        MultiValueMap<String, String> queryParameter = new LinkedMultiValueMap<>();

        queryParameter.set("loginOrName", "");
        var result = request.getList("/api/course/courses/" + course.getId() + "/members/search", HttpStatus.OK, UserNameAndLoginDTO.class, queryParameter);

        assertThat(result).hasSize(10);
        assertThat(NUMBER_OF_STUDENTS + NUMBER_OF_TUTORS + NUMBER_OF_EDITORS + NUMBER_OF_INSTRUCTORS).isGreaterThan(10);
    }

    /**
     * Test
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void tearchMembersForUserMentionsNoSearchTerm() throws Exception {
        var course = createCourseForUserSearchTest();

        request.getList("/api/course/courses/" + course.getId() + "/members/search", HttpStatus.BAD_REQUEST, UserNameAndLoginDTO.class);
    }

    private Course createCourseForUserSearchTest() {
        var course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course = testEntityStore.store(course);
        userUtilService.enrollPrefixedUsersInCourse(course, TEST_PREFIX);
        return course;
    }

    private List<UserPublicInfoDTO> searchUsersTest(Course course, List<String> roles, Optional<String> loginOrName, int expectedSize, boolean shouldPass) throws Exception {
        MultiValueMap<String, String> queryParameter = new LinkedMultiValueMap<>();
        queryParameter.add("loginOrName", loginOrName.orElse(""));
        queryParameter.add("roles", String.join(",", roles));
        var status = shouldPass ? HttpStatus.OK : HttpStatus.BAD_REQUEST;
        var foundUsers = request.getList("/api/course/courses/" + course.getId() + "/users/search", status, UserPublicInfoDTO.class, queryParameter);
        if (shouldPass) {
            var foundUsersWithPrefix = foundUsers.stream().filter(user -> user.getLogin().startsWith(TEST_PREFIX)).toList();
            assertThat(foundUsersWithPrefix).hasSize(expectedSize);
            return foundUsersWithPrefix;
        }
        else {
            assertThat(foundUsers).isNull();
            return List.of();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testExportCourse_cannotCreateTmpDir() throws Exception {
        Course course = courseUtilService.createEnrolledCourseWithTextModelingAndFileUploadExercisesAndSubmissions(TEST_PREFIX);
        List<String> exportErrors = Collections.synchronizedList(new ArrayList<>());

        MockedStatic<Files> mockedFiles = mockStatic(Files.class);
        mockedFiles.when(() -> Files.createDirectories(argThat(path -> path.toString().contains("exports")))).thenThrow(IOException.class);
        Optional<Path> exportedCourse = courseExamExportService.exportCourseForArchive(course, courseArchivesDirPath, exportErrors, Map.of());
        mockedFiles.close();

        assertThat(exportedCourse).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testExportCourse_cannotCreateCourseExercisesDir() throws Exception {
        Course course = courseUtilService.createEnrolledCourseWithTextModelingAndFileUploadExercisesAndSubmissions(TEST_PREFIX);
        List<String> exportErrors = Collections.synchronizedList(new ArrayList<>());

        MockedStatic<Files> mockedFiles = mockStatic(Files.class);
        mockedFiles.when(() -> Files.createDirectory(argThat(path -> path.toString().contains("course-exercises")))).thenThrow(IOException.class);
        Optional<Path> exportedCourse = courseExamExportService.exportCourseForArchive(course, courseArchivesDirPath, exportErrors, Map.of());
        mockedFiles.close();

        assertThat(exportedCourse).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testExportCourseExam_cannotCreateTmpDir() throws Exception {
        Course course = courseUtilService.createEnrolledCourseWithExamExercisesAndSubmissions(TEST_PREFIX);
        List<String> exportErrors = Collections.synchronizedList(new ArrayList<>());

        Optional<Exam> exam = examRepository.findByCourseId(course.getId()).stream().findFirst();
        assertThat(exam).isPresent();

        MockedStatic<Files> mockedFiles = mockStatic(Files.class);
        mockedFiles.when(() -> Files.createDirectories(argThat(path -> path.toString().contains("exports")))).thenThrow(IOException.class);
        Optional<Path> exportedCourse = courseExamExportService.exportExam(exam.get(), courseArchivesDirPath, exportErrors);
        mockedFiles.close();

        assertThat(exportedCourse).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testExportCourseExam_cannotCreateExamExercisesDir() throws Exception {
        Course course = courseUtilService.createEnrolledCourseWithExamExercisesAndSubmissions(TEST_PREFIX);
        List<String> exportErrors = Collections.synchronizedList(new ArrayList<>());

        course = courseRepository.findWithEagerExercisesById(course.getId());

        MockedStatic<Files> mockedFiles = mockStatic(Files.class);
        mockedFiles.when(() -> Files.createDirectory(argThat(path -> path.toString().contains("exams")))).thenThrow(IOException.class);
        Optional<Path> exportedCourse = courseExamExportService.exportCourseForArchive(course, courseArchivesDirPath, exportErrors, Map.of());
        mockedFiles.close();

        assertThat(exportedCourse).isEmpty();
        assertThat(exportErrors).isNotEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDownloadCourseArchiveAsStudent_forbidden() throws Exception {
        request.get("/api/course/courses/" + 1 + "/download-archive", HttpStatus.FORBIDDEN, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testDownloadCourseArchiveAsTutor_forbidden() throws Exception {
        request.get("/api/course/courses/" + 1 + "/download-archive", HttpStatus.FORBIDDEN, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDownloadCourseArchiveAsInstructor_not_found() throws Exception {
        // Generate a course that has no archive and assert that an 404 status is thrown
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);

        var downloadedArchive = request.get("/api/course/courses/" + course.getId() + "/download-archive", HttpStatus.NOT_FOUND, String.class);
        assertThat(downloadedArchive).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDownloadCourseArchiveAsInstructor() throws Exception {
        // Archive the course and wait until it's complete
        Course updatedCourse = archiveCourseWithTestModelingAndFileUploadExercises();
        Map<String, String> expectedHeaders = new HashMap<>();
        expectedHeaders.put("Content-Disposition", "attachment; filename=\"" + updatedCourse.getCourseArchivePath() + "\"");

        // Download the archive
        var archive = request.getFile("/api/course/courses/" + updatedCourse.getId() + "/download-archive", HttpStatus.OK, new LinkedMultiValueMap<>(), expectedHeaders);
        assertThat(archive).isNotNull();
        assertThat(archive).exists();
        assertThat(archive.getPath().length()).isGreaterThanOrEqualTo(4);

        // Extract the archive
        Path extractedArchiveDir = zipFileTestUtilService.extractZipFileRecursively(archive.getAbsolutePath());

        // We test for the filenames of the submissions since it's the easiest way.
        // We don't test the directory structure
        List<Path> filenames;
        try (var files = Files.walk(extractedArchiveDir)) {
            filenames = files.filter(Files::isRegularFile).map(Path::getFileName).toList();
        }

        var exercises = exerciseRepository.findAllExercisesByCourseId(updatedCourse.getId());
        for (Exercise exercise : exercises) {
            var exerciseWithParticipation = exerciseRepository.findWithEagerStudentParticipationsStudentAndSubmissionsById(exercise.getId()).orElseThrow();
            for (Participation participation : exerciseWithParticipation.getStudentParticipations()) {
                for (Submission submission : participation.getSubmissions()) {
                    if (submission instanceof FileUploadSubmission) {
                        assertThat(filenames).contains(Path.of("FileUpload-" + TEST_PREFIX + "student1-" + submission.getId() + ".png"));
                    }
                    if (submission instanceof TextSubmission) {
                        assertThat(filenames).contains(Path.of("Text-" + TEST_PREFIX + "student1-" + submission.getId() + ".txt"));
                    }
                    if (submission instanceof ModelingSubmission) {
                        assertThat(filenames).contains(Path.of("Modeling-" + TEST_PREFIX + "student1-" + submission.getId() + ".json"));
                    }
                }
            }
        }

        RepositoryExportTestUtil.safeDeleteDirectory(extractedArchiveDir);
        org.apache.commons.io.FileUtils.delete(archive);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCleanupCourseAsStudent_forbidden() throws Exception {
        request.delete("/api/course/courses/" + 1 + "/cleanup", HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testCleanupCourseAsTutor_forbidden() throws Exception {
        request.delete("/api/course/courses/" + 1 + "/cleanup", HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCleanupCourseAsInstructor_no_Archive() throws Exception {
        // Generate a course that has an archive
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);

        request.delete("/api/course/courses/" + course.getId() + "/cleanup", HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCleanupCourseAsInstructor() throws Exception {
        // Generate a course that has an archive
        var course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(false, ProgrammingLanguage.JAVA, TEST_PREFIX);
        course.setCourseArchivePath("some-archive-path");
        course = testEntityStore.store(course);

        final ProgrammingExercise courseExercise = ExerciseUtilService.getFirstExerciseWithType(course, ProgrammingExercise.class);

        final var programmingExercise = programmingExerciseRepository.findWithEagerTemplateAndSolutionParticipationsById(courseExercise.getId()).orElseThrow();
        participationUtilService.addStudentParticipationForProgrammingExercise(programmingExercise, TEST_PREFIX + "student1");

        final String repoSuffix = "-" + TEST_PREFIX + "student1";

        var buildPlanId = (programmingExercise.getProjectKey() + repoSuffix).toUpperCase(Locale.ROOT);
        mockDeleteBuildPlan(programmingExercise.getProjectKey(), buildPlanId, false);
        request.delete("/api/course/courses/" + course.getId() + "/cleanup", HttpStatus.OK);

        course.getExercises().forEach(exercise -> {
            var exerciseWithParticipations = exerciseRepository.findWithEagerStudentParticipationsStudentAndSubmissionsById(exercise.getId()).orElseThrow();
            if (exercise instanceof ProgrammingExercise) {
                for (StudentParticipation participation : exerciseWithParticipations.getStudentParticipations()) {
                    ProgrammingExerciseStudentParticipation programmingExerciseParticipation = (ProgrammingExerciseStudentParticipation) participation;
                    assertThat(programmingExerciseParticipation.getBuildPlanId()).as("Build plan id has been removed").isNull();
                }
            }

            // TODO: Assert the other exercises after it's implemented
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetCourseIncludesArchivePathWhenCourseIsArchived() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        course.setCourseArchivePath("some-archive-path");
        course = testEntityStore.store(course);

        CourseManagementDTO courseDTO = request.get("/api/course/courses/" + course.getId(), HttpStatus.OK, CourseManagementDTO.class);
        assertThat(courseDTO.courseArchivePath()).isEqualTo(course.getCourseArchivePath());
    }

    private void checkCourseTitle() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        course.setTitle("Test Course");
        course = courseRepository.save(course);

        final var title = request.get("/api/course/courses/" + course.getId() + "/title", HttpStatus.OK, String.class);
        assertThat(title).isEqualTo(course.getTitle());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testGetCourseTitleForNonExistingCourse() throws Exception {
        request.get("/api/course/courses/12312412321/title", HttpStatus.NOT_FOUND, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetAllCoursesForManagementOverview() throws Exception {
        // Add two courses, containing one not belonging to the instructor
        var testCourses = courseUtilService.createEnrolledCoursesWithExercisesAndLectures(TEST_PREFIX, false, 0);
        var instructorsCourse = testCourses.getFirst();
        var nonInstructorsCourse = testCourses.get(1);

        // Remove instructor1 from nonInstructorsCourse so they only see instructorsCourse
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        userUtilService.unenrollUserFromCourse(instructor, nonInstructorsCourse);

        var courses = request.getList("/api/course/courses/course-management-overview", HttpStatus.OK, CourseManagementOverviewDTO.class);

        assertThat(courses.stream().filter(c -> Objects.equals(c.id(), nonInstructorsCourse.getId())).toList()).as("Non instructors course was filtered out").isEmpty();

        Optional<CourseManagementOverviewDTO> optionalCourse = courses.stream().filter(c -> Objects.equals(c.id(), instructorsCourse.getId())).findFirst();
        assertThat(optionalCourse).as("Instructors course is returned").isPresent();
        CourseManagementOverviewDTO returnedCourse = optionalCourse.orElseThrow();

        assertThat(returnedCourse.id()).isEqualTo(instructorsCourse.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetCourseManagementDetailDataForFutureCourse() throws Exception {
        ZonedDateTime now = ZonedDateTime.now();
        var course = courseUtilService.createCourse();

        course.setStartDate(now.plusWeeks(3));

        userUtilService.createAndSaveUser(TEST_PREFIX + "user1");
        userUtilService.createAndSaveUser(TEST_PREFIX + "user2");

        var instructor2 = userUtilService.createAndSaveUser(OTHER_PREFIX + "instructor2");
        course = testEntityStore.store(course);
        userUtilService.enrollPrefixedUsersInCourse(course, TEST_PREFIX);
        userUtilService.enrollUserInCourse(instructor2, course, CourseRole.INSTRUCTOR);

        // API call
        var courseDTO = request.get("/api/course/courses/" + course.getId() + "/management-detail", HttpStatus.OK, CourseManagementDetailViewDTO.class);

        // Check results
        assertThat(courseDTO).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetCourseManagementDetailData() throws Exception {
        // This test uses a fixed clock to prevent flakiness related to weeks either included in the interval or not depending on the weekday.
        // we inject a fixed clock in our tests that TimeUtil uses, so the timestamp below is always the same in tests.
        Clock fixedClock = Clock.fixed(Instant.parse("2025-09-10T10:25:00Z"), ZoneOffset.UTC);
        TimeUtil.setClock(fixedClock);
        ZonedDateTime now = TimeUtil.now();
        // add courses with exercises
        var courses = courseUtilService.createEnrolledCoursesWithExercisesAndLectures(TEST_PREFIX, true, 5);
        var course1 = courses.getFirst();
        var course2 = courses.get(1);
        course1.setStartDate(now.minusWeeks(2));

        /*
         * We will duplicate the following submission and result configuration with course2. course1 contains additional submissions created by the ParticipationUtilService. These
         * submissions would make the test of the active students distribution flaky but are necessary for other test statements to be meaningful. Thus, we test the actual test
         * distribution only for course2.
         */
        course2.setStartDate(now.minusWeeks(2));

        var student1 = userUtilService.createAndSaveUser(TEST_PREFIX + "user1");
        var student2 = userUtilService.createAndSaveUser(TEST_PREFIX + "user2");
        // Fetch an instructor
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");

        var releaseDate = now.minusDays(7);
        var dueDate = now.minusDays(2);
        var assessmentDueDate = now.minusDays(1);
        var exercise1 = TextExerciseFactory.generateTextExercise(releaseDate, dueDate, assessmentDueDate, course1);
        exercise1.setAssessmentType(AssessmentType.MANUAL);
        exercise1.setMaxPoints(5.0);
        exercise1 = exerciseRepository.save(exercise1);

        var exercise2 = TextExerciseFactory.generateTextExercise(releaseDate, dueDate, assessmentDueDate, course2);
        exercise2.setAssessmentType(AssessmentType.MANUAL);
        exercise2.setMaxPoints(5.0);
        exercise2 = exerciseRepository.save(exercise2);

        // Add a single participation to that exercise
        final var exercise1Id = exercise1.getId();
        final var exercise2Id = exercise2.getId();

        var result1 = participationUtilService.createParticipationSubmissionAndResult(exercise1Id, student1, 5.0, 0.0, 60, true);
        var result2 = participationUtilService.createParticipationSubmissionAndResult(exercise1Id, student2, 5.0, 0.0, 40, true);

        var result21 = participationUtilService.createParticipationSubmissionAndResult(exercise2Id, student1, 5.0, 0.0, 60, true);
        var result22 = participationUtilService.createParticipationSubmissionAndResult(exercise2Id, student2, 5.0, 0.0, 40, true);

        Submission submission1 = result1.getSubmission();
        submission1.setSubmissionDate(dueDate.minusHours(1));
        submission1.setSubmitted(true);
        submissionTestRepository.save(submission1);

        Submission submission21 = result21.getSubmission();
        submission21.setSubmissionDate(dueDate.minusHours(1));
        submission21.setSubmitted(true);
        submissionTestRepository.save(submission21);

        Submission submission2 = result2.getSubmission();
        submission2.setSubmissionDate(dueDate.minusHours(2));
        submission2.setSubmitted(true);
        submissionTestRepository.save(submission2);

        Submission submission22 = result22.getSubmission();
        submission22.setSubmissionDate(dueDate.minusHours(2));
        submission22.setSubmitted(true);
        submissionTestRepository.save(submission22);

        result1.setAssessor(instructor);
        resultRepository.saveAndFlush(result1);
        result2.setAssessor(instructor);
        resultRepository.saveAndFlush(result2);
        course1.addExercises(exercise1);
        courseRepository.save(course1);

        result21.setAssessor(instructor);
        resultRepository.saveAndFlush(result21);
        result22.setAssessor(instructor);
        resultRepository.saveAndFlush(result22);
        course2.addExercises(exercise2);
        courseRepository.save(course2);

        // Complaint
        Complaint complaint = new Complaint().complaintType(ComplaintType.COMPLAINT);
        complaint.setResult(result1);
        complaint = complaintRepository.save(complaint);

        // Accept Complaint and update Assessment
        ComplaintResponse complaintResponse = complaintUtilService.createInitialEmptyResponse(TEST_PREFIX + "tutor2", complaint);
        complaintResponse.getComplaint().setAccepted(false);
        complaintResponse.setResponseText("rejected");

        Feedback feedback1 = new Feedback();
        feedback1.setCredits(2.5);
        feedback1.setReference(TextExerciseFactory.generateTextBlock(0, 5, "test1").getId());
        Feedback feedback2 = new Feedback();
        feedback2.setCredits(-0.5);
        feedback2.setReference(TextExerciseFactory.generateTextBlock(0, 5, "test2").getId());
        Feedback feedback3 = new Feedback();
        feedback3.setCredits(1.5);
        feedback3.setReference(TextExerciseFactory.generateTextBlock(0, 5, "test3").getId());
        Feedback feedback4 = new Feedback();
        feedback4.setCredits(-1.5);
        feedback4.setReference(TextExerciseFactory.generateTextBlock(0, 5, "test4").getId());
        Feedback feedback5 = new Feedback();
        feedback5.setCredits(2.0);
        feedback5.setReference(TextExerciseFactory.generateTextBlock(0, 5, "test5").getId());
        var feedbackListForComplaint = Arrays.asList(feedback1, feedback2, feedback3, feedback4, feedback5).stream().map(FeedbackDTO::of).toList();

        var assessmentUpdate = new TextAssessmentUpdateDTO(feedbackListForComplaint,
                new ComplaintResponseRequestDTO(complaintResponse.getId(), complaintResponse.getResponseText(),
                        new ComplaintResponseRequestDTO.ComplaintRequestDTO(complaintResponse.getComplaint().getId(), complaintResponse.getComplaint().isAccepted())),
                null, new HashSet<>());
        request.putWithResponseBody("/api/text/participations/" + result1.getSubmission().getParticipation().getId() + "/submissions/" + result1.getSubmission().getId()
                + "/text-assessment-after-complaint", assessmentUpdate, ResultDTO.class, HttpStatus.OK);

        // Feedback request
        Complaint feedbackRequest = new Complaint().complaintType(ComplaintType.MORE_FEEDBACK);
        feedbackRequest.setResult(result2);
        feedbackRequest = complaintRepository.save(feedbackRequest);

        ComplaintResponse feedbackResponse = complaintUtilService.createInitialEmptyResponse(TEST_PREFIX + "tutor2", feedbackRequest);
        feedbackResponse.getComplaint().setAccepted(true);
        feedbackResponse.setResponseText("accepted");
        var feedbackListForMoreFeedback = Arrays.asList(feedback1, feedback2, feedback3, feedback4).stream().map(FeedbackDTO::of).toList();

        final var feedbackUpdate = new TextAssessmentUpdateDTO(feedbackListForMoreFeedback,
                new ComplaintResponseRequestDTO(feedbackResponse.getId(), feedbackResponse.getResponseText(),
                        new ComplaintResponseRequestDTO.ComplaintRequestDTO(feedbackResponse.getComplaint().getId(), feedbackResponse.getComplaint().isAccepted())),
                null, new HashSet<>());
        request.putWithResponseBody("/api/text/participations/" + result2.getSubmission().getParticipation().getId() + "/submissions/" + result2.getSubmission().getId()
                + "/text-assessment-after-complaint", feedbackUpdate, ResultDTO.class, HttpStatus.OK);

        // API call
        var courseDTO = request.get("/api/course/courses/" + course1.getId() + "/management-detail", HttpStatus.OK, CourseManagementDetailViewDTO.class);

        // Check results
        assertThat(courseDTO).isNotNull();

        // Assessments - 33.3 because we have 2 submissions with assessments out of 6 total submissions
        assertThat(courseDTO.currentPercentageAssessments()).isEqualTo(33.3);
        assertThat(courseDTO.currentAbsoluteAssessments()).isEqualTo(2);
        assertThat(courseDTO.currentMaxAssessments()).isEqualTo(6);

        // Complaints
        assertThat(courseDTO.currentPercentageComplaints()).isEqualTo(100);
        assertThat(courseDTO.currentAbsoluteComplaints()).isEqualTo(1);
        assertThat(courseDTO.currentMaxComplaints()).isEqualTo(1);

        // More feedback requests
        assertThat(courseDTO.currentPercentageMoreFeedbacks()).isEqualTo(100);
        assertThat(courseDTO.currentAbsoluteMoreFeedbacks()).isEqualTo(1);
        assertThat(courseDTO.currentMaxMoreFeedbacks()).isEqualTo(1);

        // Average Score
        assertThat(courseDTO.currentPercentageAverageScore()).isEqualTo(60);
        assertThat(courseDTO.currentAbsoluteAverageScore()).isEqualTo(18);
        assertThat(courseDTO.currentMaxAverageScore()).isEqualTo(30);

        // A course that has not ended yet: the overview runs up to the current week, not up to the end date
        course2.setStartDate(now.minusWeeks(20));
        course2.setEndDate(now.plusWeeks(1));
        courseRepository.save(course2);

        // API call for the lifetime overview
        var lifetimeOverviewStats = request.get("/api/course/courses/" + course2.getId() + "/statistics-lifetime-overview", HttpStatus.OK, List.class);

        var expectedLifetimeOverviewStats = Arrays.stream(new int[21]).boxed().collect(Collectors.toCollection(ArrayList::new));
        expectedLifetimeOverviewStats.set(20, 2);
        assertThat(lifetimeOverviewStats).as("should depict 21 weeks in total").isEqualTo(expectedLifetimeOverviewStats);

        course2.setEndDate(now.minusWeeks(1));
        courseRepository.save(course2);

        lifetimeOverviewStats = request.get("/api/course/courses/" + course2.getId() + "/statistics-lifetime-overview", HttpStatus.OK, List.class);

        expectedLifetimeOverviewStats = Arrays.stream(new int[20]).boxed().collect(Collectors.toCollection(ArrayList::new));
        // No active students in any week for course2 after end date restriction
        assertThat(lifetimeOverviewStats).as("should only depict data until the end date of the course").isEqualTo(expectedLifetimeOverviewStats);

        course2.setStartDate(now.minusWeeks(2));
        courseRepository.save(course2);

        // Active Users
        int periodIndex = 0;
        int periodSize = 8;
        LinkedMultiValueMap<String, String> parameters = new LinkedMultiValueMap<>();
        parameters.add("periodIndex", Integer.toString(periodIndex));
        parameters.add("periodSize", Integer.toString(periodSize));

        Integer[] activeStudents = request.get("/api/course/courses/" + course1.getId() + "/statistics", HttpStatus.OK, Integer[].class, parameters);

        assertThat(activeStudents).isNotNull();
        assertThat(activeStudents).hasSize(3);

        course1.setStartDate(now.plusWeeks(10));
        course1.setEndDate(now.plusWeeks(20));
        activeStudents = request.get("/api/course/courses/" + course1.getId() + "/statistics", HttpStatus.OK, Integer[].class, parameters);
        assertThat(activeStudents).isNotNull();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithValidStartAndEndDate() throws Exception {
        Course course = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(1), ZonedDateTime.now(), new HashSet<>());
        request.performMvcRequest(courseRequestUtilService.buildCreateCourse(course)).andExpect(status().isCreated());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateCourseWithInvalidStartAndEndDate() throws Exception {
        Course course = CourseFactory.generateCourse(null, ZonedDateTime.now().plusDays(1), ZonedDateTime.now(), new HashSet<>());
        request.performMvcRequest(courseRequestUtilService.buildCreateCourse(course)).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateInvalidOnlineCourse() throws Exception {
        Course course = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(1), ZonedDateTime.now(), new HashSet<>());

        // with EnrollmentEnabled
        course.setOnlineCourse(true);
        course.setEnrollmentEnabled(true);
        request.performMvcRequest(courseRequestUtilService.buildCreateCourse(course)).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCreateValidOnlineCourse() throws Exception {
        Course course = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(1), ZonedDateTime.now(), new HashSet<>());
        course.setOnlineCourse(true);
        Course createdCourse = courseRepository.findByIdElseThrow(createCourseAndGetId(courseRequestUtilService.buildCreateCourse(course)));
        OnlineCourseConfiguration configuration = onlineCourseConfigurationRepository.findByCourseId(createdCourse.getId()).orElseThrow();
        assertThat(configuration.getUserPrefix()).isEqualTo(createdCourse.getShortName());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUpdateToOnlineCourse() throws Exception {
        Course course = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(1), ZonedDateTime.now(), new HashSet<>());
        Course createdCourse = courseRepository.findByIdElseThrow(createCourseAndGetId(courseRequestUtilService.buildCreateCourse(course)));

        createdCourse.setOnlineCourse(true);
        MvcResult result = request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(createdCourse.getId(), createdCourse)).andExpect(status().isOk()).andReturn();
        CourseManagementDTO updatedCourse = objectMapper.readValue(result.getResponse().getContentAsString(), CourseManagementDTO.class);

        assertThat(updatedCourse.onlineCourseConfiguration()).isNotNull();
        assertThat(updatedCourse.onlineCourseConfiguration().userPrefix()).isEqualTo(updatedCourse.shortName());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testOnlineCourseConfigurationIsLazyLoaded() throws Exception {
        Course course = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(1), ZonedDateTime.now(), new HashSet<>());
        course.setOnlineCourse(true);
        course = testEntityStore.store(course);
        var courseId = course.getId();
        // the configuration exists, but a course does not carry it, so the list of courses cannot contain it
        saveOnlineConfiguration(course, "prefix");

        List<CourseManagementDTO> courses = request.getList("/api/course/courses", HttpStatus.OK, CourseManagementDTO.class);

        CourseManagementDTO receivedCourse = courses.stream().filter(c -> courseId.equals(c.id())).findFirst().orElseThrow();
        assertThat(receivedCourse.onlineCourseConfiguration()).as("A course does not carry its online course configuration").isNull();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUpdateOnlineCourseConfiguration() throws Exception {
        Course course = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(1), ZonedDateTime.now(), new HashSet<>());
        course.setOnlineCourse(true);

        Course createdCourse = courseRepository.findByIdElseThrow(createCourseAndGetId(courseRequestUtilService.buildCreateCourse(course)));

        course.setOnlineCourse(true);

        MvcResult result = request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(createdCourse.getId(), createdCourse)).andExpect(status().isOk()).andReturn();
        CourseManagementDTO updatedCourse = objectMapper.readValue(result.getResponse().getContentAsString(), CourseManagementDTO.class);

        Course actualCourse = courseRepository.findByIdElseThrow(updatedCourse.id());
        OnlineCourseConfiguration ocConfiguration = onlineCourseConfigurationRepository.findByCourseId(actualCourse.getId()).orElse(null);

        assertThat(ocConfiguration).isNotNull();
        assertThat(ocConfiguration.getUserPrefix()).isEqualTo(actualCourse.getShortName());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUpdateCourseRemoveOnlineCourseConfiguration() throws Exception {
        Course course = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(1), ZonedDateTime.now(), new HashSet<>());
        course.setOnlineCourse(true);

        Course createdCourse = courseRepository.findByIdElseThrow(createCourseAndGetId(courseRequestUtilService.buildCreateCourse(course)));
        assertThat(onlineCourseConfigurationRepository.findByCourseId(createdCourse.getId())).isPresent();

        createdCourse.setOnlineCourse(false);
        MvcResult result = request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(createdCourse.getId(), createdCourse)).andExpect(status().isOk()).andReturn();
        CourseManagementDTO updatedCourse = objectMapper.readValue(result.getResponse().getContentAsString(), CourseManagementDTO.class);

        assertThat(onlineCourseConfigurationRepository.findByCourseId(updatedCourse.id())).isEmpty();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testDeleteCourseDeletesOnlineConfiguration() throws Exception {
        Course course = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(1), ZonedDateTime.now(), new HashSet<>());
        course.setOnlineCourse(true);
        course = testEntityStore.store(course);
        OnlineCourseConfiguration configuration = saveOnlineConfiguration(course, "prefix");

        request.delete("/api/admin/courses/" + course.getId(), HttpStatus.ACCEPTED);

        asyncDeletionTestUtilService.awaitCourseDeletion(course.getId());

        assertThat(onlineCourseConfigurationRepository.findById(configuration.getId())).isNotPresent();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUpdateInvalidOnlineCourseConfiguration() throws Exception {
        Course course = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(1), ZonedDateTime.now(), new HashSet<>());
        course.setOnlineCourse(true);

        Course createdCourse = courseRepository.findByIdElseThrow(createCourseAndGetId(courseRequestUtilService.buildCreateCourse(course)));
        String courseId = createdCourse.getId().toString();

        // without online course configuration
        request.putWithResponseBody(getUpdateOnlineCourseConfigurationPath(courseId), null, OnlineCourseConfigurationDTO.class, HttpStatus.BAD_REQUEST);

        var ocConfiguration = onlineCourseConfigurationRepository.findByCourseId(createdCourse.getId()).orElseThrow();
        // with invalid user prefix - not matching regex
        CourseFactory.updateOnlineCourseConfiguration(ocConfiguration, "with space", null, "10000");
        request.putWithResponseBody(getUpdateOnlineCourseConfigurationPath(courseId), OnlineCourseConfigurationDTO.of(ocConfiguration), OnlineCourseConfigurationDTO.class,
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateValidOnlineCourseConfigurationAsStudent_forbidden() throws Exception {
        Course course = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(1), ZonedDateTime.now(), new HashSet<>());
        course.setOnlineCourse(true);
        course = testEntityStore.store(course);
        OnlineCourseConfiguration configuration = saveOnlineConfiguration(course, "prefix");

        String courseId = course.getId().toString();

        request.putWithResponseBody(getUpdateOnlineCourseConfigurationPath(courseId), OnlineCourseConfigurationDTO.of(configuration), OnlineCourseConfigurationDTO.class,
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUpdateValidOnlineCourseConfigurationNotOnlineCourse() throws Exception {
        Course course = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(1), ZonedDateTime.now(), new HashSet<>());
        course.setOnlineCourse(false);

        String courseId = String.valueOf(createCourseAndGetId(courseRequestUtilService.buildCreateCourse(course)));

        OnlineCourseConfiguration onlineCourseConfiguration = CourseFactory.generateOnlineCourseConfiguration(course, "prefix", null);

        request.putWithResponseBody(getUpdateOnlineCourseConfigurationPath(courseId), OnlineCourseConfigurationDTO.of(onlineCourseConfiguration),
                OnlineCourseConfigurationDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUpdateValidOnlineCourseConfiguration_IdMismatch() throws Exception {
        Course course = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(1), ZonedDateTime.now(), new HashSet<>());
        course.setOnlineCourse(true);

        Course createdCourse = courseRepository.findByIdElseThrow(createCourseAndGetId(courseRequestUtilService.buildCreateCourse(course)));
        String courseId = createdCourse.getId().toString();

        OnlineCourseConfiguration ocConfiguration = onlineCourseConfigurationRepository.findByCourseId(createdCourse.getId()).orElseThrow();
        ocConfiguration.setId(10000L);
        request.putWithResponseBody(getUpdateOnlineCourseConfigurationPath(courseId), OnlineCourseConfigurationDTO.of(ocConfiguration), OnlineCourseConfigurationDTO.class,
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUpdateValidOnlineCourseConfiguration() throws Exception {
        Course course = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(1), ZonedDateTime.now(), new HashSet<>());
        course.setOnlineCourse(true);
        course = testEntityStore.store(course);
        OnlineCourseConfiguration ocConfiguration = saveOnlineConfiguration(course, "prefix");
        ocConfiguration.setUserPrefix("prefix");

        String courseId = course.getId().toString();

        OnlineCourseConfigurationDTO response = request.putWithResponseBody(getUpdateOnlineCourseConfigurationPath(courseId), OnlineCourseConfigurationDTO.of(ocConfiguration),
                OnlineCourseConfigurationDTO.class, HttpStatus.OK);
        assertThat(response).usingRecursiveComparison().ignoringFields("id").isEqualTo(OnlineCourseConfigurationDTO.of(ocConfiguration));
    }

    /**
     * Tests fetching online courses for an LTI dashboard using a client ID.
     * Verifies the response matches the expected course details.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testFindAllOnlineCoursesForLtiDashboard() throws Exception {
        LtiPlatformConfiguration ltiPlatformConfiguration = new LtiPlatformConfiguration();
        ltiPlatformConfiguration.setRegistrationId("registrationId");
        ltiPlatformConfiguration.setClientId("clientId");
        ltiPlatformConfiguration.setAuthorizationUri("authUri");
        ltiPlatformConfiguration.setTokenUri("tokenUri");
        ltiPlatformConfiguration.setJwkSetUri("jwkUri");
        ltiPlatformConfigurationRepository.save(ltiPlatformConfiguration);

        Course course = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(1), ZonedDateTime.now(), new HashSet<>());
        course.setOnlineCourse(true);
        OnlineCourseConfiguration onlineCourseConfiguration = CourseFactory.generateOnlineCourseConfiguration(course, "prefix", "url");
        onlineCourseConfiguration.setLtiPlatformConfiguration(ltiPlatformConfiguration);

        course = testEntityStore.store(course);
        userUtilService.enrollPrefixedUsersInCourse(course, TEST_PREFIX);
        onlineCourseConfiguration.setId(onlineCourseConfigurationRepository.findStoredByCourseId(course.getId()).orElseThrow().getId());
        OnlineCourseConfiguration ocConfiguration = onlineCourseConfigurationRepository.save(onlineCourseConfiguration);
        String clientId = ocConfiguration.getLtiPlatformConfiguration().getRegistrationId();

        String jsonResponse = request.get("/api/lti/courses/for-lti-dashboard?clientId=" + clientId, HttpStatus.OK, String.class);
        List<OnlineCourseDTO> receivedCourseForDashboard = objectMapper.readValue(jsonResponse, new TypeReference<>() {
            // This empty block is necessary to provide type information for JSON deserialization
        });

        assertThat(receivedCourseForDashboard).hasSize(1);

        OnlineCourseDTO dto = receivedCourseForDashboard.getFirst();
        assertThat(dto.id()).isEqualTo(course.getId());
        assertThat(dto.title()).isEqualTo(course.getTitle());
        assertThat(dto.shortName()).isEqualTo(course.getShortName());
        assertThat(dto.registrationId()).isEqualTo(clientId);
    }

    /**
     * Creates a course through the admin endpoint and returns the id the server assigned.
     */
    private long createCourseAndGetId(MockMultipartHttpServletRequestBuilder createRequest) throws Exception {
        MvcResult result = request.performMvcRequest(createRequest).andExpect(status().isCreated()).andReturn();
        return objectMapper.readValue(result.getResponse().getContentAsString(), DomainObjectDTO.class).id();
    }

    private Course createCourseWithCourseImageAndReturn() throws Exception {
        Course course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        var createdCourse = courseRepository.findByIdElseThrow(createCourseAndGetId(courseRequestUtilService.buildCreateCourse(course, "testIcon")));
        assertThat(createdCourse.getCourseIcon()).as("Course icon got stored").isNotNull();

        String requestUrl = "%s%s".formatted(ARTEMIS_FILE_PATH_PREFIX, createdCourse.getCourseIcon());
        var imgResult = request.performMvcRequest(get(requestUrl)).andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG)).andReturn();
        assertThat(imgResult.getResponse().getContentAsByteArray()).isNotEmpty();

        return createdCourse;
    }

    /**
     * Test courseIcon of Course and the file is deleted when updating courseIcon of a Course to null
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testEditCourseRemoveExistingIcon() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        byte[] iconBytes = CourseRequestUtilService.pngImage("icon");
        MockMultipartFile iconFile = new MockMultipartFile("file", "icon.png", MediaType.APPLICATION_JSON_VALUE, iconBytes);
        CourseManagementDTO savedCourseWithFile = request.putWithMultipartFile("/api/course/courses/" + course.getId(), CourseRequestUtilService.toCourseUpdateDTO(course),
                "course", iconFile, CourseManagementDTO.class, HttpStatus.OK, null);
        Path path = new FileSystemLocation.CourseIcon(savedCourseWithFile.courseIcon()).path();

        course.setCourseIcon(null);
        request.putWithMultipartFile("/api/course/courses/" + savedCourseWithFile.id(), CourseRequestUtilService.toCourseUpdateDTO(course), "course", null,
                CourseManagementDTO.class, HttpStatus.OK, null);
        await().until(() -> !Files.exists(path));
        course = courseRepository.findByIdElseThrow(course.getId());
        assertThat(course.getCourseIcon()).as("course icon was deleted correctly").isNull();
        assertThat(path).as("course icon file was deleted correctly").doesNotExist();
    }

    private String getUpdateOnlineCourseConfigurationPath(String courseId) {
        return "/api/lti/courses/" + courseId + "/online-course-configuration";
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testGetCoursesForImportWithoutPermission() throws Exception {
        // the list only contains the courses in which the user is at least editor, so a course without a role of the user is never offered
        Course foreignCourse = courseUtilService.createCourse();
        var searchTerm = pageableSearchUtilService.configureSearch("Course");

        SearchResultPageDTO<CourseForImportDTO> result = request.getSearchResult("/api/course/courses/for-import", HttpStatus.OK, CourseForImportDTO.class,
                pageableSearchUtilService.searchMapping(searchTerm));

        assertThat(result.getResultsOnPage()).noneMatch(course -> Objects.equals(course.id(), foreignCourse.getId()));
    }

    private void checkCoursesForImport() throws Exception {
        List<Course> coursesExpected = new ArrayList<>();
        for (int i = 1; i < 3; i++) {
            coursesExpected.add(courseUtilService.createEnrolledCourse(TEST_PREFIX));
        }
        // when the search tem is not "", the sort order is descending, and we get the last inserted courses first and these contain the courses we just created
        var searchTerm = pageableSearchUtilService.configureSearch("Course");

        SearchResultPageDTO<CourseForImportDTO> result = request.getSearchResult("/api/course/courses/for-import", HttpStatus.OK, CourseForImportDTO.class,
                pageableSearchUtilService.searchMapping(searchTerm));

        List<CourseForImportDTO> courses = result.getResultsOnPage();

        for (Course course : coursesExpected) {
            Optional<CourseForImportDTO> found = courses.stream().filter(c -> Objects.equals(c.id(), course.getId())).findFirst();
            assertThat(found).as("Course is available").isPresent();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetAllCoursesForCourseArchive() throws Exception {
        List<Course> expectedOldCourses = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            expectedOldCourses.add(courseUtilService.createEnrolledCourse(TEST_PREFIX));
        }

        expectedOldCourses.get(0).setSemester("SS20");
        expectedOldCourses.get(0).setEndDate(ZonedDateTime.now().minusDays(10));
        expectedOldCourses.get(1).setSemester("SS21");
        expectedOldCourses.get(1).setEndDate(ZonedDateTime.now().minusDays(10));
        expectedOldCourses.get(2).setSemester("WS21/22");
        expectedOldCourses.get(2).setEndDate(ZonedDateTime.now().minusDays(10));
        expectedOldCourses.get(3).setSemester("WS22/23");
        expectedOldCourses.get(3).setEndDate(ZonedDateTime.now().minusDays(10));

        courseRepository.saveAll(expectedOldCourses);

        final Set<CourseForArchiveDTO> actualOldCourses = request.getSet("/api/course/courses/for-archive", HttpStatus.OK, CourseForArchiveDTO.class);
        assertThat(actualOldCourses).as("Course archive got the expected courses").extracting(CourseForArchiveDTO::id)
                .contains(expectedOldCourses.stream().map(Course::getId).toArray(Long[]::new));
        // A course can no longer be semester-independent, so the fourth course carries the most recent semester instead.
        Optional<CourseForArchiveDTO> mostRecentOldCourse = actualOldCourses.stream().filter(c -> Objects.equals(c.id(), expectedOldCourses.get(3).getId())).findFirst();
        assertThat(mostRecentOldCourse).as("Course archive contains the course of the most recent semester").isPresent();
        assertThat(mostRecentOldCourse.orElseThrow().semester()).isEqualTo("WS22/23");

        Course archivedTestCourse = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        archivedTestCourse.setTestCourse(true);
        archivedTestCourse.setSemester("WS22/23");
        archivedTestCourse.setEndDate(ZonedDateTime.now().minusDays(10));
        courseRepository.save(archivedTestCourse);

        final Set<CourseForArchiveDTO> coursesIncludingTestCourse = request.getSet("/api/course/courses/for-archive", HttpStatus.OK, CourseForArchiveDTO.class);
        assertThat(coursesIncludingTestCourse).extracting("id").contains(archivedTestCourse.getId());
        assertThat(coursesIncludingTestCourse.stream().filter(course -> course.id() == archivedTestCourse.getId()).findFirst().orElseThrow().testCourse()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetAllCoursesForCourseArchiveForUnenrolledStudent() throws Exception {
        Course course1 = courseUtilService.createCourse();
        course1.setSemester("SS20");
        course1.setEndDate(ZonedDateTime.now().minusDays(10));
        courseRepository.save(course1);

        Course course2 = courseUtilService.createCourse();
        course2.setSemester("SS21");
        course2.setEndDate(ZonedDateTime.now().minusDays(10));
        courseRepository.save(course2);

        Course course3 = courseUtilService.createCourse();
        course3.setSemester("WS21/22");
        course3.setEndDate(ZonedDateTime.now().minusDays(10));
        courseRepository.save(course3);

        // remove student from all courses
        unenrollStudent1FromAllCourses();

        final Set<CourseForArchiveDTO> actualCoursesForStudent = request.getSet("/api/course/courses/for-archive", HttpStatus.OK, CourseForArchiveDTO.class);
        assertThat(actualCoursesForStudent).as("Course archive does not show any courses to the user removed from these courses").hasSize(0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetExistingExerciseDetails_asTutor() throws Exception {
        Course course = courseUtilService.createEnrolledCourseWith2ProgrammingExercisesTextExerciseTutorAndEditor(TEST_PREFIX);
        request.getList("/api/course/courses/" + course.getId() + "/existing-exercise-details?exerciseType=programming", HttpStatus.FORBIDDEN,
                CourseExistingExerciseDetailsDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testGetExistingExerciseDetails_asEditor() throws Exception {
        Course course = courseUtilService.createEnrolledCourseWith2ProgrammingExercisesTextExerciseTutorAndEditor(TEST_PREFIX);
        // The sample programming exercises in the fixture above are not actually associated with the course, so add one that
        // really belongs to it (course set + persisted) with a known title / short name.
        ProgrammingExercise programmingExercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(course);

        CourseExistingExerciseDetailsDTO details = request.get("/api/course/courses/" + course.getId() + "/existing-exercise-details?exerciseType=programming", HttpStatus.OK,
                CourseExistingExerciseDetailsDTO.class);

        assertThat(details.exerciseTitles()).contains(programmingExercise.getTitle());
        // Regression guard: short names were never returned because includeShortNames compared the lowercase request param
        // ("programming") against ExerciseType.PROGRAMMING.toString() ("PROGRAMMING"), which is always false (#12940).
        assertThat(details.shortNames()).contains(programmingExercise.getShortName());
    }

    private OnlineCourseConfiguration saveOnlineConfiguration(Course course, String prefix) {
        var configuration = onlineCourseConfigurationRepository.findStoredByCourseId(course.getId()).orElseThrow();
        configuration.setUserPrefix(prefix);
        return onlineCourseConfigurationRepository.save(configuration);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetCoursesAccurateTimezoneEvaluationAsTutor() throws Exception {
        checkCoursesAccurateTimezoneEvaluation(true);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCoursesAccurateTimezoneEvaluationAsStudent() throws Exception {
        checkCoursesAccurateTimezoneEvaluation(false);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testUpdateCourse_withExternalUserManagement_vcsUserManagementHasNotBeenCalled() throws Exception {
        var course = CourseFactory.generateCourse(null, null, null, new HashSet<>());
        course = courseRepository.saveWithDefaultConfigurations(course);

        request.performMvcRequest(courseRequestUtilService.buildUpdateCourse(course.getId(), course)).andExpect(status().isOk()).andReturn();

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAddStudentOrTutorOrInstructorToCourse() throws Exception {
        learnerProfileUtilService.createLearnerProfilesForUsers(TEST_PREFIX);
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        course.setLearningPathsEnabled(true);
        course = testEntityStore.store(course);
        testAddStudentOrTutorOrEditorOrInstructorToCourse(course, HttpStatus.OK);
        course = courseRepository.findWithEagerLearningPathsByIdElseThrow(course.getId());
        assertThat(course.getLearningPaths()).isNotEmpty();
        // TODO check that the roles have changed accordingly
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testArchiveCourseWithTestModelingAndFileUploadExercises() throws Exception {
        archiveCourseWithTestModelingAndFileUploadExercises();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetCourseTitle() throws Exception {
        // Only user and role matter, so we can re-use the logic
        checkCourseTitle();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetCourseTitleAsTeachingAssistant() throws Exception {
        // Only user and role matter, so we can re-use the logic
        checkCourseTitle();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseTitleAsUser() throws Exception {
        // Only user and role matter, so we can re-use the logic
        checkCourseTitle();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "outsider", roles = "USER")
    void testGetCourseTitleAndAllowedComplaintsAsUserOutsideTheCourse_forbidden() throws Exception {
        userUtilService.createAndSaveUser(TEST_PREFIX + "outsider");
        Course course = courseUtilService.createCourse();
        course = testEntityStore.store(course);

        request.get("/api/course/courses/" + course.getId() + "/title", HttpStatus.FORBIDDEN, String.class);
        request.get("/api/course/courses/" + course.getId() + "/allowed-complaints", HttpStatus.FORBIDDEN, Long.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testAddUsersToCourseMembership() throws Exception {
        String group = "students";
        String registrationNumber1 = "1234567";
        String registrationNumber2 = "2345678";
        String email = "test@mail";
        var course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        StudentDTO dto1 = new StudentDTO("newstudent1", null, null, registrationNumber1, null);
        StudentDTO dto2 = new StudentDTO("newstudent2", null, null, registrationNumber2, null);
        StudentDTO dto3 = new StudentDTO(null, null, null, null, email);

        var newStudents = request.postListWithResponseBody("/api/course/courses/" + course.getId() + "/" + group, List.of(dto1, dto2, dto3), StudentDTO.class, HttpStatus.OK);
        assertThat(newStudents).hasSize(3);
        assertThat(newStudents).contains(dto1, dto2, dto3);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetCoursesForImport_asInstuctor() throws Exception {
        checkCoursesForImport();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testGetCoursesForImport_asAdmin() throws Exception {
        checkCoursesForImport();
    }
}
