package de.tum.cit.aet.artemis.athena.service.connectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatExceptionOfType;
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

    private static final CourseAthenaConfigDTO GRADING_FEEDBACK_ENABLED = new CourseAthenaConfigDTO(true, false, 0, 0);

    private static final CourseAthenaConfigDTO FORMATIVE_FEEDBACK_ENABLED = new CourseAthenaConfigDTO(false, true, 0, 0);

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

    /** Ready-made accounts with a known decision, created in setUp so that no test has to write one. */
    private User cloudAiUser;

    private User localAiUser;

    private User undecidedUser;

    private User noAiUser;

    /**
     * The real {@code learnerProfileApi} bean, captured before a test replaces it with a mock via
     * {@link ReflectionTestUtils}, so {@link #restoreLearnerProfileApi} can put it back:
     * {@code athenaFeedbackSuggestionsService} is a singleton Spring bean shared across every test in this class, so a
     * mock left in place after one test would otherwise leak into the next.
     */
    private Object originalLearnerProfileApi;

    @BeforeEach
    void setUp() {
        originalLearnerProfileApi = ReflectionTestUtils.getField(athenaFeedbackSuggestionsService, "learnerProfileApi");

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
    void restoreLearnerProfileApi() {
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", originalLearnerProfileApi);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testFeedbackSuggestionsText() throws NetworkingException {
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text", jsonPath("$.exercise.id").value(textExercise.getId()),
                jsonPath("$.exercise.title").value(textExercise.getTitle()), jsonPath("$.submission.id").value(textSubmission.getId()),
                jsonPath("$.submission.text").value(textSubmission.getText()), jsonPath("$.selection").doesNotExist());
        List<TextFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, GRADING_FEEDBACK_ENABLED, textSubmission, true, null);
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

        List<TextFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, GRADING_FEEDBACK_ENABLED, textSubmission, true, null);

        assertThat(suggestions.getFirst().id()).isNull();
        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        assertThat(suggestions.getFirst().indexStart()).isEqualTo(3);
        athenaRequestMockProvider.verify();
    }

    @Test
    void testTextFeedbackSuggestionsReturnsEmptyWhenGradingFeedbackDisabled() throws NetworkingException {
        List<TextFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, CourseAthenaConfigDTO.DISABLED, textSubmission, true, null);

        assertThat(suggestions).isEmpty();
    }

    @Test
    void testProgrammingFeedbackSuggestionsReturnsEmptyWhenGradingFeedbackDisabled() throws NetworkingException {
        List<ProgrammingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getProgrammingFeedbackSuggestions(programmingExercise, CourseAthenaConfigDTO.DISABLED,
                programmingSubmission, true, null);

        assertThat(suggestions).isEmpty();
    }

    @Test
    void testProgrammingFeedbackSuggestionsReturnsEmptyForAutomaticAssessmentGradedRequest() throws NetworkingException {
        // Automatically assessed programming exercises rely on unit-test feedback, not Athena grading feedback, even
        // when the course has grading feedback enabled.
        programmingExercise.setAssessmentType(AssessmentType.AUTOMATIC);

        List<ProgrammingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getProgrammingFeedbackSuggestions(programmingExercise, GRADING_FEEDBACK_ENABLED,
                programmingSubmission, true, null);

        assertThat(suggestions).isEmpty();
    }

    @Test
    void testModelingFeedbackSuggestionsReturnsEmptyWhenGradingFeedbackDisabled() throws NetworkingException {
        List<ModelingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getModelingFeedbackSuggestions(modelingExercise, CourseAthenaConfigDTO.DISABLED,
                modelingSubmission, true, null);

        assertThat(suggestions).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testFeedbackSuggestionsProgramming() throws NetworkingException {
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("programming", jsonPath("$.exercise.id").value(programmingExercise.getId()),
                jsonPath("$.exercise.title").value(programmingExercise.getTitle()), jsonPath("$.submission.id").value(programmingSubmission.getId()),
                jsonPath("$.submission.repositoryUri").value(serverUrl + "/api/athena/internal/programming-exercises/" + programmingExercise.getId() + "/submissions/3/repository"),
                jsonPath("$.selection").doesNotExist());
        List<ProgrammingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getProgrammingFeedbackSuggestions(programmingExercise, GRADING_FEEDBACK_ENABLED,
                programmingSubmission, true, null);
        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        assertThat(suggestions.getFirst().lineStart()).isEqualTo(3);
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testFeedbackSuggestionsModelingDoesNotIncludeSelectionForGradedRequestWithoutUser() throws NetworkingException {
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("modeling", jsonPath("$.exercise.id").value(modelingExercise.getId()),
                jsonPath("$.submission.id").value(modelingSubmission.getId()), jsonPath("$.selection").doesNotExist());

        List<ModelingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getModelingFeedbackSuggestions(modelingExercise, GRADING_FEEDBACK_ENABLED, modelingSubmission,
                true, null);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        athenaRequestMockProvider.verify();
    }

    @Test
    void testFeedbackSuggestionsTextForwardsAssessorSelectionForGradedRequest() throws NetworkingException {
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text", jsonPath("$.submission.id").value(textSubmission.getId()),
                jsonPath("$.selection").value(AiSelectionDecision.LOCAL_AI.name()));

        List<TextFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, GRADING_FEEDBACK_ENABLED, textSubmission, true, localAiUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        athenaRequestMockProvider.verify();
    }

    @Test
    void testFeedbackSuggestionsProgrammingForwardsAssessorSelectionForGradedRequest() throws NetworkingException {
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("programming", jsonPath("$.submission.id").value(programmingSubmission.getId()),
                jsonPath("$.selection").value(AiSelectionDecision.CLOUD_AI.name()));

        List<ProgrammingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getProgrammingFeedbackSuggestions(programmingExercise, GRADING_FEEDBACK_ENABLED,
                programmingSubmission, true, cloudAiUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        athenaRequestMockProvider.verify();
    }

    @Test
    void testFeedbackSuggestionsModelingForwardsAssessorSelectionForGradedRequest() throws NetworkingException {
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("modeling", jsonPath("$.submission.id").value(modelingSubmission.getId()),
                jsonPath("$.selection").value(AiSelectionDecision.LOCAL_AI.name()));

        List<ModelingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getModelingFeedbackSuggestions(modelingExercise, GRADING_FEEDBACK_ENABLED, modelingSubmission,
                true, localAiUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsTextIncludesSelectionForNonGradedRequest() throws NetworkingException {
        var currentUser = ((StudentParticipation) textSubmission.getParticipation()).getStudent().orElseThrow();
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text", jsonPath("$.exercise.id").value(textExercise.getId()),
                jsonPath("$.exercise.title").value(textExercise.getTitle()), jsonPath("$.submission.id").value(textSubmission.getId()),
                jsonPath("$.submission.text").value(textSubmission.getText()), jsonPath("$.selection").value(AiSelectionDecision.LOCAL_AI.name()));

        List<TextFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, FORMATIVE_FEEDBACK_ENABLED, textSubmission, false,
                currentUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        assertThat(suggestions.getFirst().indexStart()).isEqualTo(3);
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsProgrammingIncludesSelectionForNonGradedRequest() throws NetworkingException {
        var currentUser = ((StudentParticipation) programmingSubmission.getParticipation()).getStudent().orElseThrow();
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("programming", jsonPath("$.exercise.id").value(programmingExercise.getId()),
                jsonPath("$.exercise.title").value(programmingExercise.getTitle()), jsonPath("$.submission.id").value(programmingSubmission.getId()),
                jsonPath("$.submission.repositoryUri").value(serverUrl + "/api/athena/internal/programming-exercises/" + programmingExercise.getId() + "/submissions/3/repository"),
                jsonPath("$.selection").value(AiSelectionDecision.CLOUD_AI.name()));

        List<ProgrammingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getProgrammingFeedbackSuggestions(programmingExercise, FORMATIVE_FEEDBACK_ENABLED,
                programmingSubmission, false, currentUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        assertThat(suggestions.getFirst().lineStart()).isEqualTo(3);
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsProgrammingSendsNoLearnerProfile() throws NetworkingException {
        LearnerProfileApi learnerProfileApi = mockLearnerProfileForEveryStudent();
        var currentUser = ((StudentParticipation) programmingSubmission.getParticipation()).getStudent().orElseThrow();
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("programming", jsonPath("$.submission.id").value(programmingSubmission.getId()),
                jsonPath("$.learnerProfile").doesNotExist());

        athenaFeedbackSuggestionsService.getProgrammingFeedbackSuggestions(programmingExercise, FORMATIVE_FEEDBACK_ENABLED, programmingSubmission, false, currentUser);

        athenaRequestMockProvider.verify();
        // Athena's programming module does not read the profile, so it is not even looked up.
        verify(learnerProfileApi, never()).getLearnerProfile(anyLong());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsModelingSendsNoLearnerProfile() throws NetworkingException {
        LearnerProfileApi learnerProfileApi = mockLearnerProfileForEveryStudent();
        var currentUser = ((StudentParticipation) modelingSubmission.getParticipation()).getStudent().orElseThrow();
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("modeling", jsonPath("$.submission.id").value(modelingSubmission.getId()),
                jsonPath("$.learnerProfile").doesNotExist());

        athenaFeedbackSuggestionsService.getModelingFeedbackSuggestions(modelingExercise, FORMATIVE_FEEDBACK_ENABLED, modelingSubmission, false, currentUser);

        athenaRequestMockProvider.verify();
        // Athena's modeling module does not read the profile, so it is not even looked up.
        verify(learnerProfileApi, never()).getLearnerProfile(anyLong());
    }

    /**
     * Makes a learner profile available for every student, so a request that looked one up would carry it.
     */
    private LearnerProfileApi mockLearnerProfileForEveryStudent() {
        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        LearnerProfileApi learnerProfileApi = mock(LearnerProfileApi.class);
        when(learnerProfileApi.getLearnerProfile(anyLong())).thenReturn(LearnerProfileDTO.of(profile));
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.of(learnerProfileApi));
        return learnerProfileApi;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsModelingIncludesSelectionForNonGradedRequest() throws NetworkingException {
        var currentUser = ((StudentParticipation) modelingSubmission.getParticipation()).getStudent().orElseThrow();
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("modeling", jsonPath("$.exercise.id").value(modelingExercise.getId()),
                jsonPath("$.submission.id").value(modelingSubmission.getId()), jsonPath("$.selection").value(AiSelectionDecision.LOCAL_AI.name()));

        List<ModelingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getModelingFeedbackSuggestions(modelingExercise, FORMATIVE_FEEDBACK_ENABLED, modelingSubmission,
                false, currentUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsTextTeamParticipationIncludesCurrentUsersSelectionForNonGradedRequest() throws NetworkingException {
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
        when(mockLearnerProfileApi.getLearnerProfile(currentUser.getId())).thenReturn(LearnerProfileDTO.of(profile));
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.of(mockLearnerProfileApi));

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text", jsonPath("$.exercise.id").value(textExercise.getId()),
                jsonPath("$.exercise.title").value(textExercise.getTitle()), jsonPath("$.submission.id").value(teamSubmission.getId()),
                jsonPath("$.submission.text").value(teamSubmission.getText()), jsonPath("$.selection").value(AiSelectionDecision.CLOUD_AI.name()),
                jsonPath("$.learnerProfile.feedbackDetail").value(3), jsonPath("$.learnerProfile.feedbackFormality").value(1));

        List<TextFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, FORMATIVE_FEEDBACK_ENABLED, teamSubmission, false,
                currentUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        assertThat(suggestions.getFirst().indexStart()).isEqualTo(3);
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsProgrammingTeamParticipationIncludesCurrentUsersSelectionForNonGradedRequest() throws NetworkingException {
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

        List<ProgrammingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getProgrammingFeedbackSuggestions(programmingExercise, FORMATIVE_FEEDBACK_ENABLED,
                teamSubmission, false, currentUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        assertThat(suggestions.getFirst().lineStart()).isEqualTo(3);
        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsModelingTeamParticipationIncludesCurrentUsersSelectionForNonGradedRequest() throws NetworkingException {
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

        List<ModelingFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getModelingFeedbackSuggestions(modelingExercise, FORMATIVE_FEEDBACK_ENABLED, teamSubmission, false,
                currentUser);

        assertThat(suggestions.getFirst().title()).isEqualTo("Not so good");
        athenaRequestMockProvider.verify();
    }

    @Test
    void testFeedbackSuggestionsTextRejectsNoAiSelectionForNonGradedRequest() {
        var currentUser = noAiUser;

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, FORMATIVE_FEEDBACK_ENABLED, textSubmission, false, currentUser));
    }

    @Test
    void testFeedbackSuggestionsTextRejectsMissingSelectionForNonGradedRequest() {
        var currentUser = undecidedUser;

        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, FORMATIVE_FEEDBACK_ENABLED, textSubmission, false, currentUser));
    }

    @Test
    void testFeedbackSuggestionsTextRejectsNoAiSelectionForGradedRequestOfAssessor() {
        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, GRADING_FEEDBACK_ENABLED, textSubmission, true, noAiUser));
    }

    @Test
    void testFeedbackSuggestionsTextRejectsMissingSelectionForGradedRequestOfAssessor() {
        assertThatExceptionOfType(BadRequestAlertException.class)
                .isThrownBy(() -> athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, GRADING_FEEDBACK_ENABLED, textSubmission, true, undecidedUser));
    }

    @Test
    void testFeedbackSuggestionsIdConflict() {
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text");
        var otherExercise = new TextExercise();
        textSubmission.setParticipation(new StudentParticipation().exercise(otherExercise)); // Add submission to wrong exercise
        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, GRADING_FEEDBACK_ENABLED, textSubmission, true, null));
    }

    // ===== Tests for extractLearnerProfile method =====

    @Test
    void testExtractLearnerProfile_NullSubmission() throws Exception {
        // Test that null submission returns null
        LearnerProfileDTO result = invokeExtractLearnerProfile(null);
        assertThat(result).isNull();
    }

    @Test
    void testExtractLearnerProfile_NonStudentParticipation() throws Exception {
        // Create a submission with non-student participation
        Submission submission = new TextSubmission();
        Participation nonStudentParticipation = mock(Participation.class); // Not a StudentParticipation
        submission.setParticipation(nonStudentParticipation);

        LearnerProfileDTO result = invokeExtractLearnerProfile(submission);
        assertThat(result).isNull();
    }

    @Test
    void testExtractLearnerProfile_StudentParticipationWithoutStudent() throws Exception {
        // Create a submission with student participation but no student
        Submission submission = new TextSubmission();
        StudentParticipation studentParticipation = new StudentParticipation();
        // Don't set any participant - student will be null
        submission.setParticipation(studentParticipation);

        LearnerProfileDTO result = invokeExtractLearnerProfile(submission);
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

        LearnerProfileDTO result = invokeExtractLearnerProfile(submission);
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
        LearnerProfileDTO expectedProfile = new LearnerProfileDTO(42, 1, 3, true);
        when(mockLearnerProfileApi.getLearnerProfile(student.getId())).thenReturn(expectedProfile);

        // Set learnerProfileApi to the mock
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.of(mockLearnerProfileApi));

        LearnerProfileDTO result = invokeExtractLearnerProfile(submission);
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
        var athenaConfig = new CourseAthenaConfigDTO(true, false, 1, 2);

        LearnerProfileDTO result = invokeBuildLearnerProfileDTO(profile, athenaConfig);

        assertThat(result).isNotNull();
        assertThat(result.feedbackDetail()).isEqualTo(3);
        assertThat(result.feedbackFormality()).isEqualTo(1);
    }

    @Test
    void testBuildLearnerProfileDTO_UsesCourseDefaultWhenPreferencesNotSetUp() throws Exception {
        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        profile.setHasSetupFeedbackPreferences(false);
        // feedbackDetail/feedbackFormality stay at their untouched entity default (2), which the course default below
        // must override.

        var athenaConfig = new CourseAthenaConfigDTO(true, false, 3, 1);

        LearnerProfileDTO result = invokeBuildLearnerProfileDTO(profile, athenaConfig);

        assertThat(result).isNotNull();
        assertThat(result.feedbackDetail()).isEqualTo(3);
        assertThat(result.feedbackFormality()).isEqualTo(1);
    }

    @Test
    void testBuildLearnerProfileDTO_FallsBackToProfileDefaultWhenNoCourseConfig() throws Exception {
        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        profile.setHasSetupFeedbackPreferences(false);

        var athenaConfig = CourseAthenaConfigDTO.DISABLED;

        LearnerProfileDTO result = invokeBuildLearnerProfileDTO(profile, athenaConfig);

        assertThat(result).isNotNull();
        assertThat(result.feedbackDetail()).isEqualTo(LearnerProfile.DEFAULT_PROFILE_VALUE);
        assertThat(result.feedbackFormality()).isEqualTo(LearnerProfile.DEFAULT_PROFILE_VALUE);
    }

    @Test
    void testBuildLearnerProfileDTO_FallsBackToProfileDefaultForExamExerciseWithMaskedExam() throws Exception {
        // an exercise group without its exam, as in a student-facing exam payload, has no course to read the defaults from
        textExercise.setExerciseGroup(new ExerciseGroup());
        CourseAthenaConfigDTO athenaConfig = courseAthenaConfigRepository.findConfigForExercise(textExercise);

        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        profile.setHasSetupFeedbackPreferences(false);

        LearnerProfileDTO result = invokeBuildLearnerProfileDTO(profile, athenaConfig);

        assertThat(result).isNotNull();
        assertThat(result.feedbackDetail()).isEqualTo(LearnerProfile.DEFAULT_PROFILE_VALUE);
        assertThat(result.feedbackFormality()).isEqualTo(LearnerProfile.DEFAULT_PROFILE_VALUE);
    }

    @Test
    void testBuildLearnerProfileDTO_SendsNoProfileWhenTheLookupFails() throws Exception {
        User student = ((StudentParticipation) textSubmission.getParticipation()).getStudent().orElseThrow();
        LearnerProfileApi mockLearnerProfileApi = mock(LearnerProfileApi.class);
        when(mockLearnerProfileApi.getLearnerProfile(student.getId())).thenThrow(new RuntimeException("API Error"));
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.of(mockLearnerProfileApi));
        var athenaConfig = new CourseAthenaConfigDTO(true, true, 2, 3);

        // The student may have a preference of their own, so the course default must not replace it.
        assertThat(invokeBuildLearnerProfileDTOWithoutStub(athenaConfig, true)).isNull();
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
        when(mockLearnerProfileApi.getLearnerProfile(requester.getId())).thenReturn(LearnerProfileDTO.of(profile));
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.of(mockLearnerProfileApi));
        var athenaConfig = new CourseAthenaConfigDTO(true, true, 2, 3);

        LearnerProfileDTO result = invokeBuildLearnerProfileDTOForTeam(athenaConfig, true, requester);

        assertThat(result).isNotNull();
        assertThat(result.feedbackDetail()).isEqualTo(3);
        assertThat(result.feedbackFormality()).isEqualTo(1);
    }

    @Test
    void testBuildLearnerProfileDTO_TeamDoesNotUseTheProfileOfTheTutorForGradedSuggestions() throws Exception {
        User tutor = new User();
        tutor.setId(5L);
        LearnerProfileApi mockLearnerProfileApi = mock(LearnerProfileApi.class);
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.of(mockLearnerProfileApi));

        assertThat(invokeBuildLearnerProfileDTOForTeam(GRADING_FEEDBACK_ENABLED, false, tutor)).isNull();
        verify(mockLearnerProfileApi, never()).getLearnerProfile(anyLong());
    }

    @Test
    void testBuildLearnerProfileDTO_UsesCourseDefaultWithoutLearnerProfileApi() throws Exception {
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.empty());

        var athenaConfig = new CourseAthenaConfigDTO(true, false, 3, 0);

        LearnerProfileDTO result = invokeBuildLearnerProfileDTOWithoutStub(athenaConfig, true);

        assertThat(result).isNotNull();
        assertThat(result.feedbackDetail()).isEqualTo(3);
        // The course sets no default for this one, so it stays neutral.
        assertThat(result.feedbackFormality()).isEqualTo(LearnerProfile.DEFAULT_PROFILE_VALUE);
        assertThat(result.hasSetupFeedbackPreferences()).isFalse();
    }

    @Test
    void testBuildLearnerProfileDTO_SendsNoProfileWithoutLearnerProfileApiAndCourseDefault() throws Exception {
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.empty());

        var athenaConfig = new CourseAthenaConfigDTO(true, false, 0, 0);

        assertThat(invokeBuildLearnerProfileDTOWithoutStub(athenaConfig, true)).isNull();
    }

    @Test
    void testBuildLearnerProfileDTO_IgnoresCourseDefaultWithoutLearnerProfileApiWhenNotApplicable() throws Exception {
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.empty());

        var athenaConfig = new CourseAthenaConfigDTO(true, true, 2, 3);

        assertThat(invokeBuildLearnerProfileDTOWithoutStub(athenaConfig, false)).isNull();
    }

    @Test
    void testBuildLearnerProfileDTO_IgnoresCourseDefaultWhenNotApplicable() throws Exception {
        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        profile.setHasSetupFeedbackPreferences(false);

        var athenaConfig = new CourseAthenaConfigDTO(true, true, 3, 1);

        LearnerProfileDTO result = invokeBuildLearnerProfileDTO(profile, athenaConfig, false);

        // Athena does not adapt such a request to the learner profile, so the course default does not apply.
        assertThat(result).isNotNull();
        assertThat(result.feedbackDetail()).isEqualTo(LearnerProfile.DEFAULT_PROFILE_VALUE);
        assertThat(result.feedbackFormality()).isEqualTo(LearnerProfile.DEFAULT_PROFILE_VALUE);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFeedbackSuggestionsTextNonGradedSendsCourseDefault() throws NetworkingException {
        var currentUser = ((StudentParticipation) textSubmission.getParticipation()).getStudent().orElseThrow();

        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        profile.setHasSetupFeedbackPreferences(false);
        stubLearnerProfile(profile);

        var athenaConfig = new CourseAthenaConfigDTO(false, true, 3, 1);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text", jsonPath("$.isGraded").value(false), jsonPath("$.learnerProfile.feedbackDetail").value(3),
                jsonPath("$.learnerProfile.feedbackFormality").value(1));

        athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, athenaConfig, textSubmission, false, currentUser);

        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testFeedbackSuggestionsTextGradedDoesNotApplyCourseDefault() throws NetworkingException {
        LearnerProfile profile = new LearnerProfile();
        profile.setId(42L);
        profile.setHasSetupFeedbackPreferences(false);
        stubLearnerProfile(profile);

        var athenaConfig = new CourseAthenaConfigDTO(true, true, 3, 1);

        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text", jsonPath("$.isGraded").value(true),
                jsonPath("$.learnerProfile.feedbackDetail").value(LearnerProfile.DEFAULT_PROFILE_VALUE),
                jsonPath("$.learnerProfile.feedbackFormality").value(LearnerProfile.DEFAULT_PROFILE_VALUE));

        athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, athenaConfig, textSubmission, true, null);

        athenaRequestMockProvider.verify();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testFeedbackSuggestionsTextWithNullLatestSubmission() throws NetworkingException {
        // Test that the service handles null latest submission gracefully
        athenaRequestMockProvider.mockGetFeedbackSuggestionsAndExpect("text", jsonPath("$.exercise.id").value(textExercise.getId()),
                jsonPath("$.exercise.title").value(textExercise.getTitle()), jsonPath("$.submission.id").value(textSubmission.getId()),
                jsonPath("$.submission.text").value(textSubmission.getText()));

        // The service should handle null latest submission without throwing an exception
        List<TextFeedbackDTO> suggestions = athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(textExercise, GRADING_FEEDBACK_ENABLED, textSubmission, true, null);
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
    private LearnerProfileDTO invokeExtractLearnerProfile(Submission submission) throws Exception {
        Method extractLearnerProfileMethod = AthenaFeedbackSuggestionsService.class.getDeclaredMethod("extractLearnerProfile", Submission.class, User.class);
        extractLearnerProfileMethod.setAccessible(true);
        return (LearnerProfileDTO) extractLearnerProfileMethod.invoke(athenaFeedbackSuggestionsService, submission, null);
    }

    /**
     * Invokes the private buildLearnerProfileDTO method via reflection for a request the course defaults apply to.
     */
    private LearnerProfileDTO invokeBuildLearnerProfileDTO(LearnerProfile learnerProfile, CourseAthenaConfigDTO athenaConfig) throws Exception {
        return invokeBuildLearnerProfileDTO(learnerProfile, athenaConfig, true);
    }

    /**
     * Invokes the private buildLearnerProfileDTO method via reflection, stubbing the learner profile API so
     * {@code textSubmission}'s student resolves to the given profile.
     */
    private LearnerProfileDTO invokeBuildLearnerProfileDTO(LearnerProfile learnerProfile, CourseAthenaConfigDTO athenaConfig, boolean applyCourseDefaults) throws Exception {
        stubLearnerProfile(learnerProfile);
        return invokeBuildLearnerProfileDTOWithoutStub(athenaConfig, applyCourseDefaults);
    }

    private LearnerProfileDTO invokeBuildLearnerProfileDTOWithoutStub(CourseAthenaConfigDTO athenaConfig, boolean applyCourseDefaults) throws Exception {
        return invokeBuildLearnerProfileDTO(textSubmission, athenaConfig, applyCourseDefaults, null);
    }

    private LearnerProfileDTO invokeBuildLearnerProfileDTOForTeam(CourseAthenaConfigDTO athenaConfig, boolean applyCourseDefaults, User user) throws Exception {
        var teamParticipation = new StudentParticipation().exercise(textExercise);
        var team = new Team();
        team.setId(8L);
        teamParticipation.setParticipant(team);
        var teamSubmission = new TextSubmission(9L).text("This is a team text submission");
        teamSubmission.setParticipation(teamParticipation);
        return invokeBuildLearnerProfileDTO(teamSubmission, athenaConfig, applyCourseDefaults, user);
    }

    private LearnerProfileDTO invokeBuildLearnerProfileDTO(Submission submission, CourseAthenaConfigDTO athenaConfig, boolean applyCourseDefaults, User user) throws Exception {
        Method buildLearnerProfileDTOMethod = AthenaFeedbackSuggestionsService.class.getDeclaredMethod("buildLearnerProfileDTO", Submission.class, Exercise.class,
                CourseAthenaConfigDTO.class, boolean.class, User.class);
        buildLearnerProfileDTOMethod.setAccessible(true);
        return (LearnerProfileDTO) buildLearnerProfileDTOMethod.invoke(athenaFeedbackSuggestionsService, submission, textExercise, athenaConfig, applyCourseDefaults, user);
    }

    /**
     * Stubs the learner profile API so {@code textSubmission}'s student resolves to the given profile.
     */
    private void stubLearnerProfile(LearnerProfile learnerProfile) {
        User student = ((StudentParticipation) textSubmission.getParticipation()).getStudent().orElseThrow();
        LearnerProfileApi mockLearnerProfileApi = mock(LearnerProfileApi.class);
        when(mockLearnerProfileApi.getLearnerProfile(student.getId())).thenReturn(LearnerProfileDTO.of(learnerProfile));
        ReflectionTestUtils.setField(athenaFeedbackSuggestionsService, "learnerProfileApi", Optional.of(mockLearnerProfileApi));
    }
}
