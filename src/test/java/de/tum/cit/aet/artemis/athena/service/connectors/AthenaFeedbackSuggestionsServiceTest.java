package de.tum.cit.aet.artemis.athena.service.connectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.service.UserAiPreferenceService;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.athena.AbstractAthenaTest;
import de.tum.cit.aet.artemis.athena.dto.ModelingFeedbackDTO;
import de.tum.cit.aet.artemis.athena.dto.ProgrammingFeedbackDTO;
import de.tum.cit.aet.artemis.athena.dto.TextFeedbackDTO;
import de.tum.cit.aet.artemis.athena.service.AthenaFeedbackSuggestionsService;
import de.tum.cit.aet.artemis.atlas.api.LearnerProfileApi;
import de.tum.cit.aet.artemis.atlas.domain.profile.LearnerProfile;
import de.tum.cit.aet.artemis.atlas.dto.LearnerProfileDTO;
import de.tum.cit.aet.artemis.core.domain.AiSelectionDecision;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.NetworkingException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseAthenaConfig;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.course.repository.CourseAthenaConfigRepository;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class AthenaFeedbackSuggestionsServiceTest extends AbstractAthenaTest {

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private UserAiPreferenceService userAiPreferenceService;

    private static final String TEST_PREFIX = "athenafeedbacksuggestionsservicetest";

    @Autowired
    private AthenaFeedbackSuggestionsService athenaFeedbackSuggestionsService;

    @Autowired
    private CourseAthenaConfigRepository courseAthenaConfigRepository;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Value("${server.url}")
    private String serverUrl;

    private TextExercise textExercise;

    private TextSubmission textSubmission;

    private ProgrammingExercise programmingExercise;

    private ProgrammingSubmission programmingSubmission;

    private ModelingExercise modelingExercise;

    private ModelingSubmission modelingSubmission;

    private Course autoCourse;

    /** Ready-made accounts with a known decision, created in setUp so that no test has to write one. */
    private User cloudAiUser;

    private User localAiUser;

    private User undecidedUser;

    private User noAiUser;

    /**
     * The real {@code learnerProfileApi} and {@code courseAthenaConfigRepository} beans, captured before a test
     * replaces either with a mock via {@link ReflectionTestUtils}, so {@link #restoreAthenaFeedbackSuggestionsServiceFields}
     * can put them back: {@code athenaFeedbackSuggestionsService} is a singleton Spring bean shared across every test
     * in this class, so a mock left in place after one test would otherwise leak into the next.
     */
    private Object originalLearnerProfileApi;

    private Object originalCourseAthenaConfigRepository;

    @BeforeEach
    void setUp() {
        originalLearnerProfileApi = ReflectionTestUtils.getField(athenaFeedbackSuggestionsService, "learnerProfileApi");
        originalCourseAthenaConfigRepository = ReflectionTestUtils.getField(athenaFeedbackSuggestionsService, "courseAthenaConfigRepository");

        athenaRequestMockProvider.enableMockingOfRequests();

        // Every account and preference is written here, before the first exercise fixture. Saving an account flushes the
        // session, and one of the fixtures below leaves an entity in it that does not pass validation, so a write after
        // that point fails on unrelated data. Tests therefore pick a ready-made account instead of creating one.
        User textStudent = userUtilService.createAndSaveUser(TEST_PREFIX + "text");
        User programmingStudent = userUtilService.createAndSaveUser(TEST_PREFIX + "prog");
        User modelingStudent = userUtilService.createAndSaveUser(TEST_PREFIX + "model");
        cloudAiUser = userUtilService.createAndSaveUser(TEST_PREFIX + "cloud");
        localAiUser = userUtilService.createAndSaveUser(TEST_PREFIX + "local");
        undecidedUser = userUtilService.createAndSaveUser(TEST_PREFIX + "undecided");
        noAiUser = userUtilService.createAndSaveUser(TEST_PREFIX + "noai");

        userUtilService.setAiSelectionDecision(textStudent, AiSelectionDecision.LOCAL_AI);
        userUtilService.setAiSelectionDecision(programmingStudent, AiSelectionDecision.CLOUD_AI);
        userUtilService.setAiSelectionDecision(modelingStudent, AiSelectionDecision.LOCAL_AI);
        userUtilService.setAiSelectionDecision(cloudAiUser, AiSelectionDecision.CLOUD_AI);
        userUtilService.setAiSelectionDecision(localAiUser, AiSelectionDecision.LOCAL_AI);
        userUtilService.clearAiSelectionDecision(undecidedUser);
        userUtilService.setAiSelectionDecision(noAiUser, AiSelectionDecision.NO_AI);

        var course = courseUtilService.createCourse();
        var athenaConfig = new CourseAthenaConfig();
        athenaConfig.setCourse(course);
        athenaConfig.setGradingFeedbackEnabled(true);
        athenaConfig.setFormativeFeedbackEnabled(false);
        course.setAthenaConfig(athenaConfig);
        course = courseUtilService.saveWithConfigurations(course);

        // Only ever read off an exercise already in memory, so it does not need a row of its own.
        var autoConfig = new CourseAthenaConfig();
        autoConfig.setGradingFeedbackEnabled(false);
        autoConfig.setFormativeFeedbackEnabled(true);
        autoCourse = new Course();
        autoCourse.setAthenaConfig(autoConfig);

        textExercise = textExerciseUtilService.createSampleTextExercise(course);
        textSubmission = new TextSubmission(2L).text("This is a text submission");
        StudentParticipation textParticipation = new StudentParticipation().exercise(textExercise);
        textParticipation.setId(1L);
        textParticipation.setParticipant(textStudent);
        textSubmission.setParticipation(textParticipation);

        programmingExercise = programmingExerciseUtilService.createSampleProgrammingExercise(course);
        // Graded Athena feedback is only offered for manually assessed programming exercises; automatically assessed
        // ones rely on unit-test feedback (see testProgrammingFeedbackSuggestionsReturnsEmptyForAutomaticAssessment).
        programmingExercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        programmingSubmission = new ProgrammingSubmission();
        programmingSubmission.setId(3L);
        StudentParticipation programmingParticipation = new StudentParticipation().exercise(programmingExercise);
        programmingParticipation.setId(2L);
        programmingParticipation.setParticipant(programmingStudent);
        programmingSubmission.setParticipation(programmingParticipation);

        modelingExercise = new ModelingExercise();
        modelingExercise.setId(5L);
        modelingExercise.setCourse(course);
        modelingSubmission = new ModelingSubmission();
        modelingSubmission.setId(6L);
        StudentParticipation modelingParticipation = new StudentParticipation().exercise(modelingExercise);
        modelingParticipation.setId(4L);
        modelingParticipation.setParticipant(modelingStudent);
        modelingSubmission.setParticipation(modelingParticipation);
    }

    @AfterEach
    void restoreAthenaFeedbackSuggestionsServiceFields() {
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", originalLearnerProfileApi);
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "courseAthenaConfigRepository", originalCourseAthenaConfigRepository);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testFeedbackSuggestionsText() throws NetworkingException {
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text", jsonPath("$.exercise.id").value(textExercise.getId()),
                jsonPath("$.exercise.title").value(textExercise.getTitle()), jsonPath("$.submission.id").value(textSubmission.getId()),
                jsonPath("$.submission.text").value(textSubmission.getText()), jsonPath("$.selection").doesNotExist());
        List<TextFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, textSubmission, true, null);
        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        assertThat(suggestions.getFirst().indexStart()).isEqualTo(3);
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testFeedbackSuggestionsTextWithNullSuggestionId() throws NetworkingException {
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpectWithNullId("text", jsonPath("$.exercise.id").value(textExercise.getId()),
                jsonPath("$.exercise.title").value(textExercise.getTitle()), jsonPath("$.submission.id").value(textSubmission.getId()),
                jsonPath("$.submission.text").value(textSubmission.getText()));

        List<TextFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, textSubmission, true, null);

        assertThat(suggestions.getFirst().id()).isNull();
        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        assertThat(suggestions.getFirst().indexStart()).isEqualTo(3);
        athenaRequestMockProvider.verify();
    }

    @Test
    void testTextFeedbackSuggestionsReturnsEmptyWhenGradingFeedbackDisabled() throws NetworkingException {
        textExercise.getCourseViaExerciseGroupOrCourseMember().setAthenaConfig(new CourseAthenaConfig());

        List<TextFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, textSubmission, true, null);

        assertThat(suggestions).isEmpty();
    }

    @Test
    void testProgrammingFeedbackSuggestionsReturnsEmptyWhenGradingFeedbackDisabled() throws NetworkingException {
        programmingExercise.getCourseViaExerciseGroupOrCourseMember().setAthenaConfig(new CourseAthenaConfig());

        List<ProgrammingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getProgrammingFeedbackSuggestions(programmingExercise, programmingSubmission, true, null);

        assertThat(suggestions).isEmpty();
    }

    @Test
    void testProgrammingFeedbackSuggestionsReturnsEmptyForAutomaticAssessmentGradedRequest() throws NetworkingException {
        // Automatically assessed programming exercises rely on unit-test feedback, not Athena grading feedback, even
        // when the course has grading feedback enabled.
        programmingExercise.setAssessmentType(AssessmentType.AUTOMATIC);

        List<ProgrammingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getProgrammingFeedbackSuggestions(programmingExercise, programmingSubmission, true, null);

        assertThat(suggestions).isEmpty();
    }

    @Test
    void testModelingFeedbackSuggestionsReturnsEmptyWhenGradingFeedbackDisabled() throws NetworkingException {
        modelingExercise.getCourseViaExerciseGroupOrCourseMember().setAthenaConfig(new CourseAthenaConfig());

        List<ModelingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getModelingFeedbackSuggestions(modelingExercise, modelingSubmission, true, null);

        assertThat(suggestions).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testFeedbackSuggestionsProgramming() throws NetworkingException {
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("programming", jsonPath("$.exercise.id").value(programmingExercise.getId()),
                jsonPath("$.exercise.title").value(programmingExercise.getTitle()), jsonPath("$.submission.id").value(programmingSubmission.getId()),
                jsonPath("$.submission.repositoryUri").value(serverUrl + "/api/athena/internal/programming-exercises/" + programmingExercise.getId() + "/submissions/3/repository"),
                jsonPath("$.selection").doesNotExist());
        List<ProgrammingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getProgrammingFeedbackSuggestions(programmingExercise, programmingSubmission, true, null);
        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        assertThat(suggestions.getFirst().lineStart()).isEqualTo(3);
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testFeedbackSuggestionsModelingDoesNotIncludeSelectionForGradedRequestWithoutUser() throws NetworkingException {
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("modeling", jsonPath("$.exercise.id").value(modelingExercise.getId()),
                jsonPath("$.submission.id").value(modelingSubmission.getId()), jsonPath("$.selection").doesNotExist());

        List<ModelingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getModelingFeedbackSuggestions(modelingExercise, modelingSubmission, true, null);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        athenaRequestMockProvider.verify();
    }

    @Test
    void testFeedbackSuggestionsTextForwardsAssessorSelectionForGradedRequest() throws NetworkingException {
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text", jsonPath("$.submission.id").value(textSubmission.getId()),
                jsonPath("$.selection").value(AiSelectionDecision.LOCAL_AI.name()));

        List<TextFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, textSubmission, true, localAiUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        athenaRequestMockProvider.verify();
    }

    @Test
    void testFeedbackSuggestionsProgrammingForwardsAssessorSelectionForGradedRequest() throws NetworkingException {
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("programming", jsonPath("$.submission.id").value(programmingSubmission.getId()),
                jsonPath("$.selection").value(AiSelectionDecision.CLOUD_AI.name()));

        List<ProgrammingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getProgrammingFeedbackSuggestions(programmingExercise, programmingSubmission, true,
                cloudAiUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        athenaRequestMockProvider.verify();
    }

    @Test
    void testFeedbackSuggestionsModelingForwardsAssessorSelectionForGradedRequest() throws NetworkingException {
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("modeling", jsonPath("$.submission.id").value(modelingSubmission.getId()),
                jsonPath("$.selection").value(AiSelectionDecision.LOCAL_AI.name()));

        List<ModelingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getModelingFeedbackSuggestions(modelingExercise, modelingSubmission, true, localAiUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsTextIncludesSelectionForNonGradedRequest() throws NetworkingException {
        textExercise.setCourse(autoCourse);
        var currentUser = ((StudentParticipation) textSubmission.getParticipation()).getStudent().orElseThrow();
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text", jsonPath("$.exercise.id").value(textExercise.getId()),
                jsonPath("$.exercise.title").value(textExercise.getTitle()), jsonPath("$.submission.id").value(textSubmission.getId()),
                jsonPath("$.submission.text").value(textSubmission.getText()), jsonPath("$.selection").value(AiSelectionDecision.LOCAL_AI.name()));

        List<TextFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, textSubmission, false, currentUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        assertThat(suggestions.getFirst().indexStart()).isEqualTo(3);
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsProgrammingIncludesSelectionForNonGradedRequest() throws NetworkingException {
        programmingExercise.setCourse(autoCourse);
        var currentUser = ((StudentParticipation) programmingSubmission.getParticipation()).getStudent().orElseThrow();
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("programming", jsonPath("$.exercise.id").value(programmingExercise.getId()),
                jsonPath("$.exercise.title").value(programmingExercise.getTitle()), jsonPath("$.submission.id").value(programmingSubmission.getId()),
                jsonPath("$.submission.repositoryUri").value(serverUrl + "/api/athena/internal/programming-exercises/" + programmingExercise.getId() + "/submissions/3/repository"),
                jsonPath("$.selection").value(AiSelectionDecision.CLOUD_AI.name()));

        List<ProgrammingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getProgrammingFeedbackSuggestions(programmingExercise, programmingSubmission, false,
                currentUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        assertThat(suggestions.getFirst().lineStart()).isEqualTo(3);
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsProgrammingSendsNoLearnerProfile() throws NetworkingException {
        LearnerProfileApi learnerProfileApi = mockLearnerProfileForEveryStudent();
        programmingExercise.setCourse(autoCourse);
        var currentUser = ((StudentParticipation) programmingSubmission.getParticipation()).getStudent().orElseThrow();
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("programming", jsonPath("$.submission.id").value(programmingSubmission.getId()),
                jsonPath("$.learnerProfile").doesNotExist());

        athenaFeedbackSuggestionsService.getProgrammingFeedbackSuggestions(programmingExercise, programmingSubmission, false, currentUser);

        athenaRequestMockProvider.verify();
        // Athena's programming module does not read the profile, so it is not even looked up.
        verify(learnerProfileApi, never()).getOrCreateLearnerProfile(any());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsModelingSendsNoLearnerProfile() throws NetworkingException {
        LearnerProfileApi learnerProfileApi = mockLearnerProfileForEveryStudent();
        modelingExercise.setCourse(autoCourse);
        var currentUser = ((StudentParticipation) modelingSubmission.getParticipation()).getStudent().orElseThrow();
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("modeling", jsonPath("$.submission.id").value(modelingSubmission.getId()),
                jsonPath("$.learnerProfile").doesNotExist());

        athenaFeedbackSuggestionsService.getModelingFeedbackSuggestions(modelingExercise, modelingSubmission, false, currentUser);

        athenaRequestMockProvider.verify();
        // Athena's modeling module does not read the profile, so it is not even looked up.
        verify(learnerProfileApi, never()).getOrCreateLearnerProfile(any());
    }

    /**
     * Makes a learner profile available for every student, so a request that looked one up would carry it.
     */
    private LearnerProfileApi mockLearnerProfileForEveryStudent() {
        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        LearnerProfileApi learnerProfileApi = mock(LearnerProfileApi.class);
        when(learnerProfileApi.getOrCreateLearnerProfile(any())).thenReturn(profile);
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.of(learnerProfileApi));
        return learnerProfileApi;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsModelingIncludesSelectionForNonGradedRequest() throws NetworkingException {
        modelingExercise.setCourse(autoCourse);
        var currentUser = ((StudentParticipation) modelingSubmission.getParticipation()).getStudent().orElseThrow();
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("modeling", jsonPath("$.exercise.id").value(modelingExercise.getId()),
                jsonPath("$.submission.id").value(modelingSubmission.getId()), jsonPath("$.selection").value(AiSelectionDecision.LOCAL_AI.name()));

        List<ModelingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getModelingFeedbackSuggestions(modelingExercise, modelingSubmission, false, currentUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsTextTeamParticipationIncludesCurrentUsersSelectionForNonGradedRequest() throws NetworkingException {
        textExercise.setCourse(autoCourse);
        var teamParticipation = new StudentParticipation().exercise(textExercise);
        teamParticipation.setId(7L);
        var team = new Team();
        team.setId(8L);
        teamParticipation.setParticipant(team);

        var teamSubmission = new TextSubmission(9L).text("This is a team text submission");
        teamSubmission.setParticipation(teamParticipation);

        var currentUser = cloudAiUser;

        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        profile.setFeedbackDetail(3);
        profile.setFeedbackFormality(1);
        profile.setHasSetupFeedbackPreferences(true);
        LearnerProfileApi mockLearnerProfileApi = mock(LearnerProfileApi.class);
        when(mockLearnerProfileApi.getOrCreateLearnerProfile(currentUser)).thenReturn(profile);
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.of(mockLearnerProfileApi));

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text", jsonPath("$.exercise.id").value(textExercise.getId()),
                jsonPath("$.exercise.title").value(textExercise.getTitle()), jsonPath("$.submission.id").value(teamSubmission.getId()),
                jsonPath("$.submission.text").value(teamSubmission.getText()), jsonPath("$.selection").value(AiSelectionDecision.CLOUD_AI.name()),
                jsonPath("$.learnerProfile.feedbackDetail").value(3), jsonPath("$.learnerProfile.feedbackFormality").value(1));

        List<TextFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, teamSubmission, false, currentUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        assertThat(suggestions.getFirst().indexStart()).isEqualTo(3);
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsProgrammingTeamParticipationIncludesCurrentUsersSelectionForNonGradedRequest() throws NetworkingException {
        programmingExercise.setCourse(autoCourse);
        var teamParticipation = new ProgrammingExerciseStudentParticipation();
        teamParticipation.setExercise(programmingExercise);
        teamParticipation.setId(10L);
        var team = new Team();
        team.setId(11L);
        teamParticipation.setParticipant(team);

        var teamSubmission = new ProgrammingSubmission();
        teamSubmission.setId(12L);
        teamSubmission.setParticipation(teamParticipation);

        var currentUser = localAiUser;

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("programming", jsonPath("$.exercise.id").value(programmingExercise.getId()),
                jsonPath("$.exercise.title").value(programmingExercise.getTitle()), jsonPath("$.submission.id").value(teamSubmission.getId()),
                jsonPath("$.submission.repositoryUri")
                        .value(serverUrl + "/api/athena/internal/programming-exercises/" + programmingExercise.getId() + "/submissions/12/repository"),
                jsonPath("$.selection").value(AiSelectionDecision.LOCAL_AI.name()));

        List<ProgrammingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getProgrammingFeedbackSuggestions(programmingExercise, teamSubmission, false, currentUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        assertThat(suggestions.getFirst().lineStart()).isEqualTo(3);
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsModelingTeamParticipationIncludesCurrentUsersSelectionForNonGradedRequest() throws NetworkingException {
        modelingExercise.setCourse(autoCourse);
        var teamParticipation = new StudentParticipation().exercise(modelingExercise);
        teamParticipation.setId(16L);
        var team = new Team();
        team.setId(17L);
        teamParticipation.setParticipant(team);

        var teamSubmission = new ModelingSubmission();
        teamSubmission.setId(18L);
        teamSubmission.setParticipation(teamParticipation);

        var currentUser = cloudAiUser;

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("modeling", jsonPath("$.exercise.id").value(modelingExercise.getId()),
                jsonPath("$.submission.id").value(teamSubmission.getId()), jsonPath("$.selection").value(AiSelectionDecision.CLOUD_AI.name()));

        List<ModelingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getModelingFeedbackSuggestions(modelingExercise, teamSubmission, false, currentUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        athenaRequestMockProvider.verify();
    }

    @Test
    void testFeedbackSuggestionsTextRejectsNoAiSelectionForNonGradedRequest() {
        textExercise.setCourse(autoCourse);
        var currentUser = noAiUser;

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, textSubmission, false, currentUser));
    }

    @Test
    void testFeedbackSuggestionsTextRejectsMissingSelectionForNonGradedRequest() {
        textExercise.setCourse(autoCourse);
        var currentUser = undecidedUser;

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, textSubmission, false, currentUser));
    }

    @Test
    void testFeedbackSuggestionsTextRejectsNoAiSelectionForGradedRequestOfAssessor() {
        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, textSubmission, true, noAiUser));
    }

    @Test
    void testFeedbackSuggestionsTextRejectsMissingSelectionForGradedRequestOfAssessor() {
        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, textSubmission, true, undecidedUser));
    }

    @Test
    void testFeedbackSuggestionsIdConflict() {
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text");
        var otherExercise = new TextExercise();
        textSubmission.setParticipation(new StudentParticipation().exercise(otherExercise)); // Add submission to wrong exercise
        assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, textSubmission, true, null));
    }

    // ===== Tests for extractLearnerProfile method =====

    @Test
    void testExtractLearnerProfile_NullSubmission() throws Exception {
        // Test that null submission returns null
        LearnerProfile result = invokeExtractLearnerProfile(null);
        assertThat(result).isNull();
    }

    @Test
    void testExtractLearnerProfile_NonStudentParticipation() throws Exception {
        // Create a submission with non-student participation
        Submission submission = new TextSubmission();
        Participation nonStudentParticipation = mock(Participation.class); // Not a StudentParticipation
        submission.setParticipation(nonStudentParticipation);

        LearnerProfile result = invokeExtractLearnerProfile(submission);
        assertThat(result).isNull();
    }

    @Test
    void testExtractLearnerProfile_StudentParticipationWithoutStudent() throws Exception {
        // Create a submission with student participation but no student
        Submission submission = new TextSubmission();
        StudentParticipation studentParticipation = new StudentParticipation();
        // Don't set any participant - student will be null
        submission.setParticipation(studentParticipation);

        LearnerProfile result = invokeExtractLearnerProfile(submission);
        assertThat(result).isNull();
    }

    @Test
    void testExtractLearnerProfile_NoLearnerProfileApi() throws Exception {
        // Create a submission with student participation and student
        Submission submission = new TextSubmission();
        StudentParticipation studentParticipation = new StudentParticipation();
        User student = new User();
        student.setId(1L);
        studentParticipation.setParticipant(student); // Use setParticipant instead of setStudent
        submission.setParticipation(studentParticipation);

        // Set learnerProfileApi to empty
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.empty());

        LearnerProfile result = invokeExtractLearnerProfile(submission);
        assertThat(result).isNull();
    }

    @Test
    void testExtractLearnerProfile_WithLearnerProfileApi() throws Exception {
        // Create a submission with student participation and student
        Submission submission = new TextSubmission();
        StudentParticipation studentParticipation = new StudentParticipation();
        User student = new User();
        student.setId(1L);
        studentParticipation.setParticipant(student); // Use setParticipant instead of setStudent
        submission.setParticipation(studentParticipation);

        // Mock LearnerProfileApi
        LearnerProfileApi mockLearnerProfileApi = mock(LearnerProfileApi.class);
        LearnerProfile expectedProfile = mock(LearnerProfile.class);
        when(mockLearnerProfileApi.getOrCreateLearnerProfile(student)).thenReturn(expectedProfile);

        // Set learnerProfileApi to the mock
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.of(mockLearnerProfileApi));

        LearnerProfile result = invokeExtractLearnerProfile(submission);
        assertThat(result).isEqualTo(expectedProfile);
    }

    // ===== Tests for buildLearnerProfileDTO method (course feedback style defaults) =====

    @Test
    void testBuildLearnerProfileDTO_StudentPreferenceOverridesCourseDefault() throws Exception {
        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        profile.setFeedbackDetail(3);
        profile.setFeedbackFormality(1);
        profile.setHasSetupFeedbackPreferences(true);

        // A course default is configured, but must be ignored: the student has explicitly set their own preference.
        CourseAthenaConfigRepository mockConfigRepository = mock(CourseAthenaConfigRepository.class);
        when(mockConfigRepository.findConfigByCourseId(anyLong())).thenReturn(Optional.of(new CourseAthenaConfigDTO(true, false, 1, 2)));
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "courseAthenaConfigRepository", mockConfigRepository);

        LearnerProfileDTO result = invokeBuildLearnerProfileDTO(profile);

        assertThat(result).isNotNull();
        assertThat(result.feedbackDetail()).isEqualTo(3);
        assertThat(result.feedbackFormality()).isEqualTo(1);
        verify(mockConfigRepository, never()).findConfigByCourseId(anyLong());
    }

    @Test
    void testBuildLearnerProfileDTO_UsesCourseDefaultWhenPreferencesNotSetUp() throws Exception {
        // A transient course, as built in setUp, has no id; give it one so the lookup below has something to key on.
        textExercise.getCourseViaExerciseGroupOrCourseMember().setId(999L);

        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        profile.setHasSetupFeedbackPreferences(false);
        // feedbackDetail/feedbackFormality stay at their untouched entity default (2), which the course default below
        // must override.

        CourseAthenaConfigRepository mockConfigRepository = mock(CourseAthenaConfigRepository.class);
        when(mockConfigRepository.findConfigByCourseId(999L)).thenReturn(Optional.of(new CourseAthenaConfigDTO(true, false, 3, 1)));
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "courseAthenaConfigRepository", mockConfigRepository);

        LearnerProfileDTO result = invokeBuildLearnerProfileDTO(profile);

        assertThat(result).isNotNull();
        assertThat(result.feedbackDetail()).isEqualTo(3);
        assertThat(result.feedbackFormality()).isEqualTo(1);
    }

    @Test
    void testBuildLearnerProfileDTO_FallsBackToProfileDefaultWhenNoCourseConfig() throws Exception {
        textExercise.getCourseViaExerciseGroupOrCourseMember().setId(999L);

        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        profile.setHasSetupFeedbackPreferences(false);

        CourseAthenaConfigRepository mockConfigRepository = mock(CourseAthenaConfigRepository.class);
        when(mockConfigRepository.findConfigByCourseId(999L)).thenReturn(Optional.empty());
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "courseAthenaConfigRepository", mockConfigRepository);

        LearnerProfileDTO result = invokeBuildLearnerProfileDTO(profile);

        assertThat(result).isNotNull();
        assertThat(result.feedbackDetail()).isEqualTo(LearnerProfile.DEFAULT_PROFILE_VALUE);
        assertThat(result.feedbackFormality()).isEqualTo(LearnerProfile.DEFAULT_PROFILE_VALUE);
    }

    @Test
    void testBuildLearnerProfileDTO_FallsBackToProfileDefaultForExamExerciseWithMaskedExam() throws Exception {
        // an exercise group without its exam, as in a student-facing exam payload, has no course to read the defaults from
        textExercise.setExerciseGroup(new ExerciseGroup());

        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        profile.setHasSetupFeedbackPreferences(false);

        LearnerProfileDTO result = invokeBuildLearnerProfileDTO(profile);

        assertThat(result).isNotNull();
        assertThat(result.feedbackDetail()).isEqualTo(LearnerProfile.DEFAULT_PROFILE_VALUE);
        assertThat(result.feedbackFormality()).isEqualTo(LearnerProfile.DEFAULT_PROFILE_VALUE);
    }

    @Test
    void testBuildLearnerProfileDTO_SendsNoProfileWhenTheLookupFails() throws Exception {
        textExercise.getCourseViaExerciseGroupOrCourseMember().setId(999L);
        User student = ((StudentParticipation) textSubmission.getParticipation()).getStudent().orElseThrow();
        LearnerProfileApi mockLearnerProfileApi = mock(LearnerProfileApi.class);
        when(mockLearnerProfileApi.getOrCreateLearnerProfile(student)).thenThrow(new RuntimeException("API Error"));
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.of(mockLearnerProfileApi));
        CourseAthenaConfigRepository mockConfigRepository = mock(CourseAthenaConfigRepository.class);
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "courseAthenaConfigRepository", mockConfigRepository);

        // The student may have a preference of their own, so the course default must not replace it.
        assertThat(invokeBuildLearnerProfileDTOWithoutStub(true)).isNull();
        verify(mockConfigRepository, never()).findConfigByCourseId(anyLong());
    }

    @Test
    void testBuildLearnerProfileDTO_TeamUsesThePreferenceOfTheRequester() throws Exception {
        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        profile.setFeedbackDetail(3);
        profile.setFeedbackFormality(1);
        profile.setHasSetupFeedbackPreferences(true);
        User requester = new User();
        requester.setId(5L);
        LearnerProfileApi mockLearnerProfileApi = mock(LearnerProfileApi.class);
        when(mockLearnerProfileApi.getOrCreateLearnerProfile(requester)).thenReturn(profile);
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.of(mockLearnerProfileApi));
        CourseAthenaConfigRepository mockConfigRepository = mock(CourseAthenaConfigRepository.class);
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "courseAthenaConfigRepository", mockConfigRepository);

        LearnerProfileDTO result = invokeBuildLearnerProfileDTOForTeam(true, requester);

        assertThat(result).isNotNull();
        assertThat(result.feedbackDetail()).isEqualTo(3);
        assertThat(result.feedbackFormality()).isEqualTo(1);
        verify(mockConfigRepository, never()).findConfigByCourseId(anyLong());
    }

    @Test
    void testBuildLearnerProfileDTO_TeamDoesNotUseTheProfileOfTheTutorForGradedSuggestions() throws Exception {
        User tutor = new User();
        tutor.setId(5L);
        LearnerProfileApi mockLearnerProfileApi = mock(LearnerProfileApi.class);
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.of(mockLearnerProfileApi));

        assertThat(invokeBuildLearnerProfileDTOForTeam(false, tutor)).isNull();
        verify(mockLearnerProfileApi, never()).getOrCreateLearnerProfile(any());
    }

    @Test
    void testBuildLearnerProfileDTO_UsesCourseDefaultWithoutLearnerProfileApi() throws Exception {
        textExercise.getCourseViaExerciseGroupOrCourseMember().setId(999L);
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.empty());

        CourseAthenaConfigRepository mockConfigRepository = mock(CourseAthenaConfigRepository.class);
        when(mockConfigRepository.findConfigByCourseId(999L)).thenReturn(Optional.of(new CourseAthenaConfigDTO(true, false, 3, 0)));
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "courseAthenaConfigRepository", mockConfigRepository);

        LearnerProfileDTO result = invokeBuildLearnerProfileDTOWithoutStub(true);

        assertThat(result).isNotNull();
        assertThat(result.feedbackDetail()).isEqualTo(3);
        // The course sets no default for this one, so it stays neutral.
        assertThat(result.feedbackFormality()).isEqualTo(LearnerProfile.DEFAULT_PROFILE_VALUE);
        assertThat(result.hasSetupFeedbackPreferences()).isFalse();
    }

    @Test
    void testBuildLearnerProfileDTO_SendsNoProfileWithoutLearnerProfileApiAndCourseDefault() throws Exception {
        textExercise.getCourseViaExerciseGroupOrCourseMember().setId(999L);
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.empty());

        CourseAthenaConfigRepository mockConfigRepository = mock(CourseAthenaConfigRepository.class);
        when(mockConfigRepository.findConfigByCourseId(999L)).thenReturn(Optional.of(new CourseAthenaConfigDTO(true, false, 0, 0)));
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "courseAthenaConfigRepository", mockConfigRepository);

        assertThat(invokeBuildLearnerProfileDTOWithoutStub(true)).isNull();
    }

    @Test
    void testBuildLearnerProfileDTO_IgnoresCourseDefaultWithoutLearnerProfileApiWhenNotApplicable() throws Exception {
        textExercise.getCourseViaExerciseGroupOrCourseMember().setId(999L);
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.empty());

        CourseAthenaConfigRepository mockConfigRepository = mock(CourseAthenaConfigRepository.class);
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "courseAthenaConfigRepository", mockConfigRepository);

        assertThat(invokeBuildLearnerProfileDTOWithoutStub(false)).isNull();
        verify(mockConfigRepository, never()).findConfigByCourseId(anyLong());
    }

    @Test
    void testBuildLearnerProfileDTO_IgnoresCourseDefaultWhenNotApplicable() throws Exception {
        textExercise.getCourseViaExerciseGroupOrCourseMember().setId(999L);

        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        profile.setHasSetupFeedbackPreferences(false);

        CourseAthenaConfigRepository mockConfigRepository = mock(CourseAthenaConfigRepository.class);
        when(mockConfigRepository.findConfigByCourseId(999L)).thenReturn(Optional.of(new CourseAthenaConfigDTO(true, true, 3, 1)));
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "courseAthenaConfigRepository", mockConfigRepository);

        LearnerProfileDTO result = invokeBuildLearnerProfileDTO(profile, false);

        // Athena does not adapt such a request to the learner profile, so the course default is not even looked up.
        assertThat(result).isNotNull();
        assertThat(result.feedbackDetail()).isEqualTo(LearnerProfile.DEFAULT_PROFILE_VALUE);
        assertThat(result.feedbackFormality()).isEqualTo(LearnerProfile.DEFAULT_PROFILE_VALUE);
        verify(mockConfigRepository, never()).findConfigByCourseId(anyLong());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsTextNonGradedSendsCourseDefault() throws NetworkingException {
        textExercise.setCourse(autoCourse);
        autoCourse.setId(999L);
        var currentUser = ((StudentParticipation) textSubmission.getParticipation()).getStudent().orElseThrow();

        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        profile.setHasSetupFeedbackPreferences(false);
        stubLearnerProfile(profile);

        CourseAthenaConfigRepository mockConfigRepository = mock(CourseAthenaConfigRepository.class);
        when(mockConfigRepository.findConfigByCourseId(999L)).thenReturn(Optional.of(new CourseAthenaConfigDTO(false, true, 3, 1)));
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "courseAthenaConfigRepository", mockConfigRepository);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text", jsonPath("$.isGraded").value(false), jsonPath("$.learnerProfile.feedbackDetail").value(3),
                jsonPath("$.learnerProfile.feedbackFormality").value(1));

        athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, textSubmission, false, currentUser);

        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testFeedbackSuggestionsTextGradedDoesNotApplyCourseDefault() throws NetworkingException {
        textExercise.getCourseViaExerciseGroupOrCourseMember().setId(999L);

        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        profile.setHasSetupFeedbackPreferences(false);
        stubLearnerProfile(profile);

        CourseAthenaConfigRepository mockConfigRepository = mock(CourseAthenaConfigRepository.class);
        when(mockConfigRepository.findConfigByCourseId(999L)).thenReturn(Optional.of(new CourseAthenaConfigDTO(true, true, 3, 1)));
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "courseAthenaConfigRepository", mockConfigRepository);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text", jsonPath("$.isGraded").value(true),
                jsonPath("$.learnerProfile.feedbackDetail").value(LearnerProfile.DEFAULT_PROFILE_VALUE),
                jsonPath("$.learnerProfile.feedbackFormality").value(LearnerProfile.DEFAULT_PROFILE_VALUE));

        athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, textSubmission, true, null);

        athenaRequestMockProvider.verify();
        verify(mockConfigRepository, never()).findConfigByCourseId(anyLong());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testFeedbackSuggestionsTextWithNullLatestSubmission() throws NetworkingException {
        // Test that the service handles null latest submission gracefully
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text", jsonPath("$.exercise.id").value(textExercise.getId()),
                jsonPath("$.exercise.title").value(textExercise.getTitle()), jsonPath("$.submission.id").value(textSubmission.getId()),
                jsonPath("$.submission.text").value(textSubmission.getText()));

        // The service should handle null latest submission without throwing an exception
        List<TextFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, textSubmission, true, null);
        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        assertThat(suggestions.getFirst().indexStart()).isEqualTo(3);
        athenaRequestMockProvider.verify();
    }

    @Test
    void testAthenaDTOConverterService_ofSubmission_withNullSubmission_returnsNull() throws Exception {
        // Test that AthenaDTOConverterService.ofSubmission handles null submissions gracefully
        // Access the converter service directly and test the public behavior
        Object athenaDTOConverterService = ReflectionTestUtils.getField(athenaFeedbackSuggestionsService, "athenaDTOConverterService");
        Method ofSubmissionMethod = athenaDTOConverterService.getClass().getDeclaredMethod("ofSubmission", long.class, Submission.class);
        ofSubmissionMethod.setAccessible(true);
        Object result = ofSubmissionMethod.invoke(athenaDTOConverterService, 1L, null);
        assertThat(result).isNull();
    }

    /**
     * Helper method to invoke the private extractLearnerProfile method via reflection
     */
    private LearnerProfile invokeExtractLearnerProfile(Submission submission) throws Exception {
        Method extractLearnerProfileMethod = AthenaFeedbackSuggestionsService.class.getDeclaredMethod("extractLearnerProfile", Submission.class, User.class);
        extractLearnerProfileMethod.setAccessible(true);
        return (LearnerProfile) extractLearnerProfileMethod.invoke(athenaFeedbackSuggestionsService, submission, null);
    }

    /**
     * Invokes the private buildLearnerProfileDTO method via reflection for a request the course defaults apply to.
     */
    private LearnerProfileDTO invokeBuildLearnerProfileDTO(LearnerProfile learnerProfile) throws Exception {
        return invokeBuildLearnerProfileDTO(learnerProfile, true);
    }

    /**
     * Invokes the private buildLearnerProfileDTO method via reflection, stubbing the learner profile API so
     * {@code textSubmission}'s student resolves to the given profile.
     */
    private LearnerProfileDTO invokeBuildLearnerProfileDTO(LearnerProfile learnerProfile, boolean applyCourseDefaults) throws Exception {
        stubLearnerProfile(learnerProfile);
        return invokeBuildLearnerProfileDTOWithoutStub(applyCourseDefaults);
    }

    private LearnerProfileDTO invokeBuildLearnerProfileDTOWithoutStub(boolean applyCourseDefaults) throws Exception {
        return invokeBuildLearnerProfileDTO(textSubmission, applyCourseDefaults, null);
    }

    private LearnerProfileDTO invokeBuildLearnerProfileDTOForTeam(boolean applyCourseDefaults, User user) throws Exception {
        var teamParticipation = new StudentParticipation().exercise(textExercise);
        var team = new Team();
        team.setId(8L);
        teamParticipation.setParticipant(team);
        var teamSubmission = new TextSubmission(9L).text("This is a team text submission");
        teamSubmission.setParticipation(teamParticipation);
        return invokeBuildLearnerProfileDTO(teamSubmission, applyCourseDefaults, user);
    }

    private LearnerProfileDTO invokeBuildLearnerProfileDTO(Submission submission, boolean applyCourseDefaults, User user) throws Exception {
        Method buildLearnerProfileDTOMethod = AthenaFeedbackSuggestionsService.class.getDeclaredMethod("buildLearnerProfileDTO", Submission.class, Exercise.class, boolean.class,
                User.class);
        buildLearnerProfileDTOMethod.setAccessible(true);
        return (LearnerProfileDTO) buildLearnerProfileDTOMethod.invoke(athenaFeedbackSuggestionsService, submission, textExercise, applyCourseDefaults, user);
    }

    /**
     * Stubs the learner profile API so {@code textSubmission}'s student resolves to the given profile.
     */
    private void stubLearnerProfile(LearnerProfile learnerProfile) {
        User student = ((StudentParticipation) textSubmission.getParticipation()).getStudent().orElseThrow();
        LearnerProfileApi mockLearnerProfileApi = mock(LearnerProfileApi.class);
        when(mockLearnerProfileApi.getOrCreateLearnerProfile(student)).thenReturn(learnerProfile);
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.of(mockLearnerProfileApi));
    }
}
