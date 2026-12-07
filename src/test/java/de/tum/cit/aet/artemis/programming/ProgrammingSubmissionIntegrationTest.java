package de.tum.cit.aet.artemis.programming;

import static de.tum.cit.aet.artemis.core.util.TestResourceUtils.HalfSecond;
import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.topic;
import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.userTopic;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import tools.jackson.databind.JsonNode;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentNote;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.ComplaintRequestDTO;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.annotations.LimitRequestsPerMinuteAspect;
import de.tum.cit.aet.artemis.core.util.RateLimitTestUtil;
import de.tum.cit.aet.artemis.core.util.TestResourceUtils;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationOverviewRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionDTO;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.localci.service.LocalVCLocalCITestService;
import de.tum.cit.aet.artemis.localvc.util.LocalVCTestRepository;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionForAssessmentDTO;
import de.tum.cit.aet.artemis.programming.dto.SelectedBuildRunDTO;
import de.tum.cit.aet.artemis.programming.dto.SelectedBuildRunStatusDTO;
import de.tum.cit.aet.artemis.programming.service.SelectedBuildRunStatusService;
import de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil;

class ProgrammingSubmissionIntegrationTest extends AbstractProgrammingIntegrationJenkinsLocalVCBatchTest {

    private static final String TEST_PREFIX = "programmingsubmission";

    @Autowired
    private LimitRequestsPerMinuteAspect requestLimitAspect;

    @Autowired
    private ResultTestRepository resultRepository;

    private ProgrammingExercise exercise;

    private ProgrammingExerciseStudentParticipation programmingExerciseStudentParticipation;

    @Autowired
    private LocalVCLocalCITestService localVCLocalCITestService;

    @Autowired
    private SelectedBuildRunStatusService selectedBuildRunStatusService;

    private final Map<String, String> participationCommitHashes = new HashMap<>();

    private final List<LocalVCTestRepository> createdRepos = new ArrayList<>();

    @BeforeEach
    void init() throws Exception {
        userUtilService.addUsers(TEST_PREFIX, 10, 2, 1, 2);
        var course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndTestCases(TEST_PREFIX);
        exercise = ExerciseUtilService.getFirstExerciseWithType(course, ProgrammingExercise.class);
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, exercise);
        exercise = programmingExerciseRepository.save(exercise);
        exercise = programmingExerciseRepository.findWithEagerStudentParticipationsStudentAndSubmissionsById(exercise.getId()).orElseThrow();
        programmingExerciseParticipationUtilService.addSolutionParticipationForProgrammingExercise(exercise);
        programmingExerciseParticipationUtilService.addTemplateParticipationForProgrammingExercise(exercise);
        participationUtilService.addProgrammingParticipationWithResultForExercise(exercise, TEST_PREFIX + "student1");

        Result result = participationUtilService.addProgrammingParticipationWithResultForExercise(exercise, TEST_PREFIX + "student1");
        ProgrammingExerciseStudentParticipation participation = (ProgrammingExerciseStudentParticipation) result.getSubmission().getParticipation();

        seedRepositoryForParticipation(participation, "Student1Seed.java");

        exercise.setTestCasesChanged(true);
        programmingExerciseRepository.save(exercise);

        programmingExerciseStudentParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student2");
        seedRepositoryForParticipation(programmingExerciseStudentParticipation, "Student2Seed.java");
    }

    @AfterEach
    void tearDown() throws Exception {
        RepositoryExportTestUtil.cleanupTrackedRepositories();
        RepositoryExportTestUtil.resetRepos(createdRepos.toArray(LocalVCTestRepository[]::new));
        createdRepos.clear();
        jenkinsRequestMockProvider.reset();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void triggerBuildStudent() throws Exception {
        jenkinsRequestMockProvider.enableMockingOfRequests();

        String login = TEST_PREFIX + "student2";
        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, login);
        seedRepositoryForParticipation(participation, "ManualTrigger.java");
        final var programmingExerciseParticipation = ((ProgrammingExerciseParticipation) participation);
        jenkinsRequestMockProvider.mockTriggerBuild(programmingExerciseParticipation.getProgrammingExercise().getProjectKey(), programmingExerciseParticipation.getBuildPlanId(),
                false);

        String url = "/api/programming/participations/" + participation.getId() + "/trigger-build";
        request.postWithoutLocation(url, null, HttpStatus.OK, new HttpHeaders());

        List<ProgrammingSubmission> submissions = submissionRepository.findAllByParticipationIdWithResults(participation.getId());
        assertThat(submissions).hasSize(1);

        ProgrammingSubmission submission = submissions.getFirst();
        var optionalSubmission = submissionRepository.findWithEagerResultsById(submission.getId());
        assertThat(optionalSubmission).isPresent();
        assertThat(optionalSubmission.get().getLatestResult()).isNull();
        assertThat(submission.isSubmitted()).isTrue();
        assertThat(submission.getType()).isEqualTo(SubmissionType.MANUAL);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void triggerBuildStudentTooOftenIsRejected() throws Exception {
        String url = "/api/programming/participations/" + Long.MAX_VALUE + "/trigger-build";

        RateLimitTestUtil.withRateLimits(requestLimitAspect, properties -> properties.setProgrammingBuildTriggerRequestsPerMinute(2), () -> {
            request.postWithoutLocation(url, null, HttpStatus.NOT_FOUND, new HttpHeaders());
            request.postWithoutLocation(url, null, HttpStatus.NOT_FOUND, new HttpHeaders());
            request.postWithoutLocation(url, null, HttpStatus.TOO_MANY_REQUESTS, new HttpHeaders());
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void manualBuildCannotResumeClosedPractice() throws Exception {
        var practice = programmingExerciseStudentParticipation;
        practice.setPracticeMode(true);
        practice.setBuildPlanId(null);
        participationRepository.save(practice);
        var course = exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow();
        course.setEndDate(ZonedDateTime.now().minusMinutes(1));
        courseRepository.save(course);
        String path = "/api/programming/participations/" + practice.getId();

        request.postWithoutLocation(path + "/trigger-build", null, HttpStatus.FORBIDDEN, new HttpHeaders());
        request.postWithoutLocation(path + "/trigger-failed-build", null, HttpStatus.FORBIDDEN, new HttpHeaders());
        assertThat(submissionRepository.findAllByParticipationIdWithResults(practice.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void triggerBuildStudentSubmissionNotFound() throws Exception {
        String login = TEST_PREFIX + "student1";
        Course course = modelingExerciseUtilService.addEnrolledCourseWithDifferentModelingExercises(TEST_PREFIX);
        ModelingExercise classExercise = ExerciseUtilService.findModelingExerciseWithTitle(course.getExercises(), "ClassDiagram");
        ModelingSubmission modelingSubmission = ParticipationFactory
                .generateModelingSubmission(TestResourceUtils.loadFileFromResources("test-data/model-submission/empty-class-diagram.json"), true);
        modelingSubmission = modelingExerciseUtilService.addModelingSubmission(classExercise, modelingSubmission, login);

        String url = "/api/programming/participations/" + modelingSubmission.getParticipation().getId() + "/trigger-build";
        request.postWithoutLocation(url, null, HttpStatus.NOT_FOUND, new HttpHeaders());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void triggerBuildInstructor() throws Exception {
        jenkinsRequestMockProvider.enableMockingOfRequests();
        String login = TEST_PREFIX + "student2";
        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, login);
        seedRepositoryForParticipation(participation, "InstructorTrigger.java");
        final var programmingExerciseParticipation = ((ProgrammingExerciseParticipation) participation);
        jenkinsRequestMockProvider.mockTriggerBuild(programmingExerciseParticipation.getProgrammingExercise().getProjectKey(), programmingExerciseParticipation.getBuildPlanId(),
                false);
        jenkinsRequestMockProvider.mockTriggerBuild(programmingExerciseParticipation.getProgrammingExercise().getProjectKey(), programmingExerciseParticipation.getBuildPlanId(),
                false);
        request.postWithoutLocation("/api/programming/programming-exercises/" + exercise.getId() + "/participations/" + participation.getId() + "/trigger-instructor-build", null,
                HttpStatus.OK, new HttpHeaders());

        List<ProgrammingSubmission> submissions = submissionRepository.findAllByParticipationIdWithResults(participation.getId());
        assertThat(submissions).hasSize(1);

        ProgrammingSubmission submission = submissions.getFirst();
        var optionalSubmission = submissionRepository.findWithEagerResultsById(submission.getId());
        assertThat(optionalSubmission).isPresent();
        assertThat(optionalSubmission.get().getLatestResult()).isNull();
        assertThat(submission.isSubmitted()).isTrue();
        assertThat(submission.getType()).isEqualTo(SubmissionType.INSTRUCTOR);

        // Trigger the call again and make sure that the submission shouldn't be recreated
        request.postWithoutLocation("/api/programming/programming-exercises/" + exercise.getId() + "/participations/" + participation.getId() + "/trigger-instructor-build", null,
                HttpStatus.OK, new HttpHeaders());
        var updatedSubmissions = submissionRepository.findAllByParticipationIdWithResults(participation.getId());
        assertThat(updatedSubmissions).hasSize(1);
        assertThat(updatedSubmissions.getFirst().getId()).isEqualTo(submission.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void triggerBuildInstructor_cannotGetLastCommitHash() throws Exception {
        jenkinsRequestMockProvider.enableMockingOfRequests();
        doThrow(EntityNotFoundException.class).when(gitServiceSpy).getLastCommitHash(any());
        String login = TEST_PREFIX + "student1";
        StudentParticipation participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, login);
        final var programmingExerciseParticipation = ((ProgrammingExerciseParticipation) participation);
        jenkinsRequestMockProvider.mockTriggerBuild(programmingExerciseParticipation.getProgrammingExercise().getProjectKey(), programmingExerciseParticipation.getBuildPlanId(),
                false);
        jenkinsRequestMockProvider.mockTriggerBuild(programmingExerciseParticipation.getProgrammingExercise().getProjectKey(), programmingExerciseParticipation.getBuildPlanId(),
                false);
        request.postWithoutLocation("/api/programming/programming-exercises/" + exercise.getId() + "/participations/" + participation.getId() + "/trigger-instructor-build", null,
                HttpStatus.NOT_FOUND, new HttpHeaders());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void triggerBuildInstructorTutorForbidden() throws Exception {
        String login = TEST_PREFIX + "student1";
        StudentParticipation participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, login);

        String url = "/api/programming/participations/" + participation.getId() + "/trigger-build?submissionType=INSTRUCTOR";
        request.postWithoutLocation(url, null, HttpStatus.FORBIDDEN, new HttpHeaders());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void triggerBuildInstructorStudentForbidden() throws Exception {
        String login = TEST_PREFIX + "student1";
        StudentParticipation participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, login);

        String url = "/api/programming/participations/" + participation.getId() + "/trigger-build?submissionType=INSTRUCTOR";
        request.postWithoutLocation(url, null, HttpStatus.FORBIDDEN, new HttpHeaders());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void ordinaryBuildRejectsInstructorCommandWithoutCreatingASubmission() throws Exception {
        var participation = programmingExerciseStudentParticipation;
        long submissions = submissionRepository.count();
        long results = resultRepository.count();
        request.postWithoutLocation("/api/programming/participations/" + participation.getId() + "/trigger-build?submissionType=INSTRUCTOR", null, HttpStatus.FORBIDDEN,
                new HttpHeaders());
        assertThat(submissionRepository.count()).isEqualTo(submissions);
        assertThat(resultRepository.count()).isEqualTo(results);
        verify(continuousIntegrationTriggerService, never()).triggerBuild(any(ProgrammingExerciseParticipation.class));
    }

    @ParameterizedTest
    @ValueSource(strings = { "student1", "tutor1", "editor1" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void studentInstructorBuildRequiresInstructorWithoutCreatingSubmission(String login) throws Exception {
        userUtilService.changeUser(TEST_PREFIX + login);
        long submissions = submissionRepository.count();
        long results = resultRepository.count();
        request.postWithoutLocation(
                "/api/programming/programming-exercises/" + exercise.getId() + "/participations/" + programmingExerciseStudentParticipation.getId() + "/trigger-instructor-build",
                null, HttpStatus.FORBIDDEN, new HttpHeaders());
        assertThat(submissionRepository.count()).isEqualTo(submissions);
        assertThat(resultRepository.count()).isEqualTo(results);
        verify(continuousIntegrationTriggerService, never()).triggerBuild(any(ProgrammingExerciseParticipation.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void editorBuildRejectsStudentParticipationWithoutCreatingSubmission() throws Exception {
        long submissions = submissionRepository.count();
        long results = resultRepository.count();
        request.postWithoutLocation(
                "/api/programming/programming-exercises/" + exercise.getId() + "/participations/" + programmingExerciseStudentParticipation.getId() + "/trigger-editor-build", null,
                HttpStatus.FORBIDDEN, new HttpHeaders());
        assertThat(submissionRepository.count()).isEqualTo(submissions);
        assertThat(resultRepository.count()).isEqualTo(results);
        verify(continuousIntegrationTriggerService, never()).triggerBuild(any(ProgrammingExerciseParticipation.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void instructorBuildRejectsBaseKindAndForeignExerciseWithoutCreatingSubmission() throws Exception {
        long submissions = submissionRepository.count();
        String url = "/api/programming/programming-exercises/" + exercise.getId() + "/participations/";
        request.postWithoutLocation(url + exercise.getTemplateParticipation().getId() + "/trigger-instructor-build", null, HttpStatus.FORBIDDEN, new HttpHeaders());
        var other = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        long exerciseId = ExerciseUtilService.getFirstExerciseWithType(other, ProgrammingExercise.class).getId();
        request.postWithoutLocation(
                "/api/programming/programming-exercises/" + exerciseId + "/participations/" + programmingExerciseStudentParticipation.getId() + "/trigger-instructor-build", null,
                HttpStatus.FORBIDDEN, new HttpHeaders());
        assertThat(submissionRepository.count()).isEqualTo(submissions);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void editorCanTriggerBaseInstructorSubmission(boolean template) throws Exception {
        jenkinsRequestMockProvider.enableMockingOfRequests();
        var participation = template ? exercise.getTemplateParticipation() : exercise.getSolutionParticipation();
        jenkinsRequestMockProvider.mockTriggerBuild(exercise.getProjectKey(), participation.getBuildPlanId(), false);
        request.postWithoutLocation("/api/programming/programming-exercises/" + exercise.getId() + "/participations/" + participation.getId() + "/trigger-editor-build", null,
                HttpStatus.OK, new HttpHeaders());
        assertThat(submissionRepository.findAllByParticipationIdWithResults(participation.getId())).isNotEmpty()
                .allSatisfy(submission -> assertThat(submission.getType()).isEqualTo(SubmissionType.INSTRUCTOR));
    }

    @ParameterizedTest
    @ValueSource(strings = { "student1", "tutor1" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void editorBuildRequiresEditorWithoutCreatingOrQueuingSubmission(String login) throws Exception {
        userUtilService.changeUser(TEST_PREFIX + login);
        long before = submissionRepository.count();
        request.postWithoutLocation(
                "/api/programming/programming-exercises/" + exercise.getId() + "/participations/" + exercise.getTemplateParticipation().getId() + "/trigger-editor-build", null,
                HttpStatus.FORBIDDEN, new HttpHeaders());
        assertThat(submissionRepository.count()).isEqualTo(before);
        verify(continuousIntegrationTriggerService, never()).triggerBuild(any(ProgrammingExerciseParticipation.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void triggerBuildStudentForbidden() throws Exception {
        StudentParticipation participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, TEST_PREFIX + "student2");
        String url = "/api/programming/participations/" + participation.getId() + "/trigger-build";
        request.postWithoutLocation(url, null, HttpStatus.FORBIDDEN, new HttpHeaders());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void triggerBuildForExerciseAsInstructor() throws Exception {
        jenkinsRequestMockProvider.enableMockingOfRequests();

        String login1 = TEST_PREFIX + "student1";
        String login2 = TEST_PREFIX + "student2";
        String login3 = TEST_PREFIX + "student3";
        final var firstParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, login1);
        final var secondParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, login2);
        final var thirdParticipation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, login3);

        seedRepositoryForParticipation(firstParticipation, "TriggerSeed1.java");
        seedRepositoryForParticipation(secondParticipation, "TriggerSeed2.java");
        seedRepositoryForParticipation(thirdParticipation, "TriggerSeed3.java");

        // Set test cases changed to true; after the build run it should be false;
        exercise.setTestCasesChanged(true);
        exercise = programmingExerciseRepository.save(exercise);
        final var firstProgrammingExerciseParticipation = ((ProgrammingExerciseParticipation) firstParticipation);
        jenkinsRequestMockProvider.mockTriggerBuild(firstProgrammingExerciseParticipation.getProgrammingExercise().getProjectKey(),
                firstProgrammingExerciseParticipation.getBuildPlanId(), false);
        final var secondProgrammingExerciseParticipation = ((ProgrammingExerciseParticipation) secondParticipation);
        jenkinsRequestMockProvider.mockTriggerBuild(secondProgrammingExerciseParticipation.getProgrammingExercise().getProjectKey(),
                secondProgrammingExerciseParticipation.getBuildPlanId(), false);
        final var thirdProgrammingExerciseParticipation = ((ProgrammingExerciseParticipation) thirdParticipation);
        jenkinsRequestMockProvider.mockTriggerBuild(thirdProgrammingExerciseParticipation.getProgrammingExercise().getProjectKey(),
                thirdProgrammingExerciseParticipation.getBuildPlanId(), false);

        // Each trigger build is mocked twice per participation so that we test
        // that no new submission is created on re-trigger
        jenkinsRequestMockProvider.mockTriggerBuild(firstProgrammingExerciseParticipation.getProgrammingExercise().getProjectKey(),
                firstProgrammingExerciseParticipation.getBuildPlanId(), false);
        jenkinsRequestMockProvider.mockTriggerBuild(secondProgrammingExerciseParticipation.getProgrammingExercise().getProjectKey(),
                secondProgrammingExerciseParticipation.getBuildPlanId(), false);
        jenkinsRequestMockProvider.mockTriggerBuild(thirdProgrammingExerciseParticipation.getProgrammingExercise().getProjectKey(),
                thirdProgrammingExerciseParticipation.getBuildPlanId(), false);

        String url = "/api/programming/programming-exercises/" + exercise.getId() + "/trigger-instructor-build-all";
        request.postWithoutLocation(url, null, HttpStatus.OK, new HttpHeaders());

        // Note: the participations above have no submissions, so they are not triggered
        // TODO: write another test with participations with submissions and make sure those are actually triggered

        // due to the async function call on the server, we need to wait here until the server has saved the changes
        await().until(() -> !programmingExerciseRepository.findById(exercise.getId()).orElseThrow().getTestCasesChanged());
        var optionalUpdatedProgrammingExercise = programmingExerciseRepository.findById(exercise.getId());
        assertThat(optionalUpdatedProgrammingExercise).isPresent();
        ProgrammingExercise updatedProgrammingExercise = optionalUpdatedProgrammingExercise.get();
        assertThat(updatedProgrammingExercise.getTestCasesChanged()).isFalse();
        verify(websocketMessagingService).sendMessage(topic("/topic/programming-exercises/" + exercise.getId() + "/test-cases-changed"), eq(false));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void triggerBuildForExerciseEditorForbidden() throws Exception {
        String url = "/api/programming/programming-exercises/" + 1L + "/trigger-instructor-build-all";
        request.postWithoutLocation(url, null, HttpStatus.FORBIDDEN, new HttpHeaders());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void triggerBuildForExerciseTutorForbidden() throws Exception {
        String url = "/api/programming/programming-exercises/" + 1L + "/trigger-instructor-build-all";
        request.postWithoutLocation(url, null, HttpStatus.FORBIDDEN, new HttpHeaders());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void triggerBuildForExerciseStudentForbidden() throws Exception {
        String url = "/api/programming/programming-exercises/" + 1L + "/trigger-instructor-build-all";
        request.postWithoutLocation(url, null, HttpStatus.FORBIDDEN, new HttpHeaders());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void triggerBuildForParticipationsInstructorEmpty() throws Exception {
        jenkinsRequestMockProvider.enableMockingOfRequests();
        String login1 = TEST_PREFIX + "student2";
        String login2 = TEST_PREFIX + "student3";
        String login3 = TEST_PREFIX + "student4";
        ProgrammingExerciseStudentParticipation participation1 = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, login1);
        participationUtilService.addStudentParticipationForProgrammingExercise(exercise, login2);
        ProgrammingExerciseStudentParticipation participation3 = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, login3);

        // We only trigger two participations here: 1 and 3.
        final var programmingExerciseParticipation1 = ((ProgrammingExerciseParticipation) participation1);
        jenkinsRequestMockProvider.mockTriggerBuild(programmingExerciseParticipation1.getProgrammingExercise().getProjectKey(), programmingExerciseParticipation1.getBuildPlanId(),
                false);
        final var programmingExerciseParticipation3 = ((ProgrammingExerciseParticipation) participation3);
        jenkinsRequestMockProvider.mockTriggerBuild(programmingExerciseParticipation3.getProgrammingExercise().getProjectKey(), programmingExerciseParticipation3.getBuildPlanId(),
                false);

        // Mock again because we call the trigger request two times
        jenkinsRequestMockProvider.mockTriggerBuild(programmingExerciseParticipation1.getProgrammingExercise().getProjectKey(), programmingExerciseParticipation1.getBuildPlanId(),
                false);
        jenkinsRequestMockProvider.mockTriggerBuild(programmingExerciseParticipation3.getProgrammingExercise().getProjectKey(), programmingExerciseParticipation3.getBuildPlanId(),
                false);

        List<Long> participationsToTrigger = new ArrayList<>(Arrays.asList(participation1.getId(), participation3.getId()));

        // Perform a call to trigger-instructor-build-all twice. We want to check that the submissions
        // aren't being re-created.
        String url = "/api/programming/programming-exercises/" + exercise.getId() + "/trigger-instructor-build";
        var firstRun = request.postWithResponseBody(url, participationsToTrigger, SelectedBuildRunDTO.class, HttpStatus.OK);
        var secondRun = request.postWithResponseBody(url, participationsToTrigger, SelectedBuildRunDTO.class, HttpStatus.OK);

        // Every request names its own run, and the server reports the end of each one on the topic of the exercise.
        assertThat(firstRun.runId()).isNotBlank().isNotEqualTo(secondRun.runId());
        String completionTopic = "/topic/programming-exercises/" + exercise.getId() + "/selected-builds-run-completed";
        await().untilAsserted(() -> {
            verify(websocketMessagingService).sendMessage(topic(completionTopic), eq(firstRun));
            verify(websocketMessagingService).sendMessage(topic(completionTopic), eq(secondRun));
        });

        // A client that missed the message can ask for the status, and finds both runs ended.
        assertThat(selectedBuildRunStatus(firstRun.runId()).running()).isFalse();
        assertThat(selectedBuildRunStatus(secondRun.runId()).running()).isFalse();

        // Note: the participations above have no submissions, so the builds will not be triggered
        assertThat(submissionRepository.findAllByParticipationIdWithResults(participation1.getId())).isEmpty();
        assertThat(submissionRepository.findAllByParticipationIdWithResults(participation3.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getSelectedBuildRunStatus_ofARunThatIsNotKnown_isNotRunning() throws Exception {
        // A run that ended, expired or never existed must not keep a client waiting.
        assertThat(selectedBuildRunStatus("a-run-nobody-started").running()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getSelectedBuildRunStatus_ofARunThatGoesOn_isRunningUntilItEnds() throws Exception {
        selectedBuildRunStatusService.markStarted("a-running-run", exercise.getId());
        assertThat(selectedBuildRunStatus("a-running-run").running()).isTrue();

        selectedBuildRunStatusService.markEnded("a-running-run");

        assertThat(selectedBuildRunStatus("a-running-run").running()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getSelectedBuildRunStatus_ofARunOfAnotherExercise_isNotRunning() throws Exception {
        selectedBuildRunStatusService.markStarted("a-run-of-another-exercise", exercise.getId() + 1);

        assertThat(selectedBuildRunStatus("a-run-of-another-exercise").running()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getSelectedBuildRunStatus_tutorForbidden() throws Exception {
        request.get(selectedBuildRunStatusUrl("a-finished-run"), HttpStatus.FORBIDDEN, SelectedBuildRunStatusDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getSelectedBuildRunStatus_studentForbidden() throws Exception {
        request.get(selectedBuildRunStatusUrl("a-finished-run"), HttpStatus.FORBIDDEN, SelectedBuildRunStatusDTO.class);
    }

    private String selectedBuildRunStatusUrl(String runId) {
        return "/api/programming/programming-exercises/" + exercise.getId() + "/selected-build-runs/" + runId;
    }

    private SelectedBuildRunStatusDTO selectedBuildRunStatus(String runId) throws Exception {
        return request.get(selectedBuildRunStatusUrl(runId), HttpStatus.OK, SelectedBuildRunStatusDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void triggerBuildForParticipationsInstructorParticipationsEmpty() throws Exception {
        String url = "/api/programming/programming-exercises/" + exercise.getId() + "/trigger-instructor-build";
        request.postWithoutLocation(url, List.of(), HttpStatus.BAD_REQUEST, new HttpHeaders());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void triggerBuildForParticipationsEditorForbidden() throws Exception {
        String url = "/api/programming/programming-exercises/" + 1L + "/trigger-instructor-build";
        request.postWithoutLocation(url, new ArrayList<>(), HttpStatus.FORBIDDEN, new HttpHeaders());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void triggerBuildForParticipationsTutorForbidden() throws Exception {
        String url = "/api/programming/programming-exercises/" + 1L + "/trigger-instructor-build";
        request.postWithoutLocation(url, new ArrayList<>(), HttpStatus.FORBIDDEN, new HttpHeaders());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void triggerBuildForParticipationsStudentForbidden() throws Exception {
        String url = "/api/programming/programming-exercises/" + 1L + "/trigger-instructor-build";
        request.postWithoutLocation(url, new ArrayList<>(), HttpStatus.FORBIDDEN, new HttpHeaders());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void triggerFailedBuildResultPresentInCIOk() throws Exception {
        var user = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var submission = new ProgrammingSubmission();
        submission.setSubmissionDate(ZonedDateTime.now().minusMinutes(4));
        submission.setSubmitted(true);
        submission.setCommitHash(participationCommitHashes.get(programmingExerciseStudentParticipation.getParticipantIdentifier()));
        submission.setType(SubmissionType.MANUAL);
        submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, submission, user.getLogin());
        var optionalParticipation = participationRepository.findById(submission.getParticipation().getId());
        assertThat(optionalParticipation).isPresent();
        final var participation = optionalParticipation.get();
        jenkinsRequestMockProvider.enableMockingOfRequests();
        final var programmingExerciseParticipation = ((ProgrammingExerciseParticipation) participation);
        mockGetBuildPlan(programmingExerciseParticipation.getProgrammingExercise().getProjectKey(), participation.getBuildPlanId(), true, true, false, false);
        // Mock again because we call the trigger request two times
        mockGetBuildPlan(programmingExerciseParticipation.getProgrammingExercise().getProjectKey(), participation.getBuildPlanId(), true, true, false, false);

        String url = "/api/programming/participations/" + participation.getId() + "/trigger-failed-build";
        request.postWithoutLocation(url, null, HttpStatus.OK, null);

        final Long submissionId = submission.getId();
        verify(websocketMessagingService, timeout(2000)).sendMessageToUser(eq(user.getLogin()), userTopic("/topic/newSubmissions"),
                argThat(arg -> arg instanceof SubmissionDTO submissionDTO && submissionDTO.id().equals(submissionId)));

        // Perform the request again and make sure no new submission was created
        request.postWithoutLocation(url, null, HttpStatus.OK, null);
        var updatedSubmissions = submissionRepository.findAllByParticipationIdWithResults(participation.getId());
        assertThat(updatedSubmissions).hasSize(1);
        assertThat(updatedSubmissions.getFirst().getId()).isEqualTo(submission.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void triggerFailedBuildSubmissionNotLatestButLastGradedNotFound() throws Exception {
        var participation = createExerciseWithSubmissionAndParticipation(TEST_PREFIX + "student1");

        String url = "/api/programming/participations/" + participation.getId() + "/trigger-failed-build?lastGraded=true";
        request.postWithoutLocation(url, null, HttpStatus.NOT_FOUND, null);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void triggerFailedBuild_CIException() throws Exception {
        var participation = createExerciseWithSubmissionAndParticipation(TEST_PREFIX + "student2");
        jenkinsRequestMockProvider.enableMockingOfRequests();
        mockConnectorRequestsForResumeParticipation(exercise, participation.getParticipantIdentifier(), participation.getParticipant().getParticipants(), true);
        String url = "/api/programming/participations/" + participation.getId() + "/trigger-failed-build";
        request.postWithoutLocation(url, null, HttpStatus.OK, null);
    }

    private ProgrammingExerciseStudentParticipation createExerciseWithSubmissionAndParticipation(String login) {
        exercise.setDueDate(ZonedDateTime.now().minusDays(1));
        exercise = programmingExerciseRepository.save(exercise);
        var submission = new ProgrammingSubmission();
        submission.setType(SubmissionType.MANUAL);
        submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, submission, login);
        var optionalParticipation = participationRepository.findById(submission.getParticipation().getId());
        assertThat(optionalParticipation).isPresent();
        var participation = optionalParticipation.get();
        participation.setBuildPlanId(null);
        participation = participationRepository.save(participation);
        return participation;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void triggerFailedBuildForbiddenParticipationAccess() throws Exception {
        String login = TEST_PREFIX + "student2";
        StudentParticipation participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, login);

        String url = "/api/programming/participations/" + participation.getId() + "/trigger-failed-build";
        request.postWithoutLocation(url, null, HttpStatus.FORBIDDEN, new HttpHeaders());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void triggerFailedBuildEmptyLatestPendingSubmission() throws Exception {
        jenkinsRequestMockProvider.enableMockingOfRequests();

        String login = TEST_PREFIX + "student1";
        var participation = participationUtilService.addStudentParticipationForProgrammingExercise(exercise, login);
        seedRepositoryForParticipation(participation, "FailedBuild.java");
        final var programmingExerciseParticipation = ((ProgrammingExerciseParticipation) participation);
        jenkinsRequestMockProvider.mockTriggerBuild(programmingExerciseParticipation.getProgrammingExercise().getProjectKey(), programmingExerciseParticipation.getBuildPlanId(),
                false);

        String url = "/api/programming/participations/" + participation.getId() + "/trigger-failed-build";
        request.postWithoutLocation(url, null, HttpStatus.NOT_FOUND, new HttpHeaders());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void triggerFailedBuildSubmissionNotFound() throws Exception {
        String login = TEST_PREFIX + "student1";
        Course course = modelingExerciseUtilService.addEnrolledCourseWithDifferentModelingExercises(TEST_PREFIX);
        ModelingExercise classExercise = ExerciseUtilService.findModelingExerciseWithTitle(course.getExercises(), "ClassDiagram");
        ModelingSubmission modelingSubmission = ParticipationFactory
                .generateModelingSubmission(TestResourceUtils.loadFileFromResources("test-data/model-submission/empty-class-diagram.json"), true);
        modelingSubmission = modelingExerciseUtilService.addModelingSubmission(classExercise, modelingSubmission, login);

        String url = "/api/programming/participations/" + modelingSubmission.getParticipation().getId() + "/trigger-failed-build";
        request.postWithoutLocation(url, null, HttpStatus.NOT_FOUND, new HttpHeaders());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getAllProgrammingSubmissionsAsUserForbidden() throws Exception {
        request.get("/api/programming/exercises/" + exercise.getId() + "/programming-submissions", HttpStatus.FORBIDDEN, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getAllProgrammingSubmissionsAsInstructorAllSubmissionsReturned() throws Exception {
        final var submissions = new ArrayList<ProgrammingSubmission>();
        for (int i = 1; i < 4; i++) {
            final var submission = ParticipationFactory.generateProgrammingSubmission(true);
            submissions.add(submission);
            programmingExerciseUtilService.addProgrammingSubmission(exercise, submission, TEST_PREFIX + "student" + i);
        }

        String url = "/api/programming/exercises/" + exercise.getId() + "/programming-submissions";
        final var responseSubmissions = request.getList(url, HttpStatus.OK, ProgrammingSubmission.class);

        assertThat(responseSubmissions).containsExactly(submissions.toArray(ProgrammingSubmission[]::new));
    }

    /**
     * The service replaces the submission set with a count before returning: it nulls
     * {@code participation.submissions} and stores the size in {@code participation.submissionCount}. The count has to
     * survive onto the wire, otherwise the service computes it for nothing.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getAllProgrammingSubmissions_participationCarriesSubmissionCountAndStudent() throws Exception {
        programmingExerciseUtilService.addProgrammingSubmission(exercise, ParticipationFactory.generateProgrammingSubmission(true), TEST_PREFIX + "student1");

        String url = "/api/programming/exercises/" + exercise.getId() + "/programming-submissions";
        final var responseSubmissions = request.getList(url, HttpStatus.OK, ProgrammingSubmissionForAssessmentDTO.class);

        assertThat(responseSubmissions).isNotEmpty();
        assertThat(responseSubmissions).allSatisfy(submission -> {
            var participation = submission.participation();
            // the response sends the count instead of the submissions themselves
            assertThat(participation.submissions()).isNull();
            assertThat(participation.submissionCount()).isEqualTo(submissionRepository.findAllByParticipationIdWithResults(participation.id()).size());
            assertThat(participation.student().login()).startsWith(TEST_PREFIX + "student");
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getAllProgrammingSubmissionsAssessedByTutorAllSubmissionsReturned() throws Exception {
        programmingExerciseUtilService.addProgrammingSubmission(exercise, ParticipationFactory.generateProgrammingSubmission(true), TEST_PREFIX + "student1");
        var assessedSubmission = ParticipationFactory.generateProgrammingSubmission(true);
        assessedSubmission = programmingExerciseUtilService.addProgrammingSubmission(exercise, assessedSubmission, TEST_PREFIX + "student2");
        final var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        participationUtilService.addResultToSubmission(assessedSubmission, AssessmentType.SEMI_AUTOMATIC, null);
        participationUtilService.addResultToSubmission(assessedSubmission, AssessmentType.AUTOMATIC, null);
        participationUtilService.addResultToSubmission(assessedSubmission, AssessmentType.SEMI_AUTOMATIC, tutor);

        final var paramMap = new LinkedMultiValueMap<String, String>();
        paramMap.add("assessedByTutor", "true");

        String url = "/api/programming/exercises/" + exercise.getId() + "/programming-submissions";
        final var responseSubmissions = request.getList(url, HttpStatus.OK, ProgrammingSubmission.class, paramMap);

        assertThat(responseSubmissions).containsExactly(assessedSubmission);
        assertThat(responseSubmissions.getFirst().getResults()).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getProgrammingSubmissionWithoutAssessmentAsTutorWithOneAvailableReturnsSubmission() throws Exception {
        String login = TEST_PREFIX + "student1";
        exercise.setBuildAndTestStudentSubmissionsAfterDueDate(ZonedDateTime.now().minusDays(1));
        exercise.setDueDate(ZonedDateTime.now().minusDays(1));
        programmingExerciseRepository.saveAndFlush(exercise);
        final var submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, ParticipationFactory.generateProgrammingSubmission(true), login);
        participationUtilService.addResultToSubmission(submission, AssessmentType.AUTOMATIC, null);

        String url = "/api/programming/exercises/" + exercise.getId() + "/programming-submission-without-assessment";
        final var responseSubmission = request.get(url, HttpStatus.OK, ProgrammingSubmission.class);

        assertThat(responseSubmission).isEqualTo(submission);
    }

    /**
     * A complaint about an automatic result turns it into the manual result of the first correction round, so the
     * tutor who opens the complaint receives it instead of a submission without any result.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testLockAndGetProgrammingSubmissionForAComplaintAboutAnAutomaticResult() throws Exception {
        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, submission, TEST_PREFIX + "student1");
        exercise.setAssessmentType(AssessmentType.AUTOMATIC);
        exercise.setAllowComplaintsForAutomaticAssessments(true);
        exercise = programmingExerciseRepository.save(exercise);
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusDays(2));
        exerciseUtilService.updateAssessmentDueDate(exercise.getId(), ZonedDateTime.now().minusDays(1));
        Result automaticResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusHours(2), submission);

        request.post("/api/assessment/complaints", new ComplaintRequestDTO(automaticResult.getId(), "The tests are wrong", ComplaintType.COMPLAINT, Optional.empty()),
                HttpStatus.CREATED);

        userUtilService.changeUser(TEST_PREFIX + "tutor1");
        JsonNode response = objectMapper.readTree(request.get("/api/programming/programming-submissions/" + submission.getId() + "/lock", HttpStatus.OK, String.class));

        assertThat(response.get("results")).as("the complaint is answered through the result it is about").hasSize(1);
        assertThat(response.get("results").get(0).get("id").asLong()).isEqualTo(automaticResult.getId());
        assertThat(resultRepository.findById(automaticResult.getId()).orElseThrow().getCorrectionRound()).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testLockAndGetProgrammingSubmissionResponseCarriesOnlyWhatTheTutorPageReads() throws Exception {
        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, submission, TEST_PREFIX + "student1");
        exercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        exercise = programmingExerciseRepository.save(exercise);
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));

        JsonNode response = objectMapper.readTree(request.get("/api/programming/programming-submissions/" + submission.getId() + "/lock", HttpStatus.OK, String.class));

        var participation = response.get("participation");
        var exerciseNode = participation.get("exercise");
        assertThat(exerciseNode.get("id").asLong()).isEqualTo(exercise.getId());
        assertThat(exerciseNode.get("type").asString()).isEqualTo("programming");
        assertThat(exerciseNode.has("problemStatement")).isTrue();
        assertThat(exerciseNode.get("course").get("id").asLong()).isEqualTo(exercise.getCourseViaExerciseGroupOrCourseMember().getId());
        // the management view of the exercise and the participant stay out of the response
        assertThat(exerciseNode.propertyNames()).doesNotContain("templateParticipation", "buildConfig", "plagiarismDetectionConfig", "studentParticipations", "competencyLinks");
        assertThat(exerciseNode.get("course").propertyNames()).doesNotContain("description", "enrollmentConfirmationMessage", "courseArchivePath");
        assertThat(participation.propertyNames()).doesNotContain("student", "participantName", "participantIdentifier", "repositoryUri");
        assertThat(response.has("results")).isTrue();
        assertThat(response.get("commitHash").asString()).as("the feedback dialog shows the commit hash").isNotBlank();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testLockAndGetProgrammingSubmissionWithManualResult() throws Exception {
        String login = TEST_PREFIX + "student1";
        exerciseUtilService.addGradingInstructionsToExercise(exercise);
        programmingExerciseRepository.save(exercise);

        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, submission, login);
        exercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        exercise = programmingExerciseRepository.save(exercise);
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));
        Result result = participationUtilService.addResultToSubmission(AssessmentType.SEMI_AUTOMATIC, ZonedDateTime.now().minusHours(1).minusMinutes(30), submission);

        result.setSubmission(submission);
        submission.setParticipation(programmingExerciseStudentParticipation);
        submission = submissionRepository.save(submission);
        var submissions = submissionRepository.findAll();

        String url = "/api/programming/programming-submissions/" + submission.getId() + "/lock";
        var storedSubmission = request.get(url, HttpStatus.OK, ProgrammingSubmission.class);

        // Make sure no new submissions are created
        var latestSubmissions = submissionRepository.findAll();
        assertThat(submissions).hasSameSizeAs(latestSubmissions);

        // Check that grading instructions are loaded
        ProgrammingExercise exercise = (ProgrammingExercise) storedSubmission.getParticipation().getExercise();
        assertThat(exercise.getGradingCriteria().stream().map(GradingCriterion::getStructuredGradingInstructions).map(Set::size)).containsExactlyInAnyOrder(1, 1, 3);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testLockAndGetProgrammingSubmissionForTheResultOfAComplaintResponse() throws Exception {
        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, submission, TEST_PREFIX + "student1");
        exercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        exercise = programmingExerciseRepository.save(exercise);
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));
        participationUtilService.addResultToSubmission(AssessmentType.SEMI_AUTOMATIC, ZonedDateTime.now().minusMinutes(50), submission);
        // The response to a complaint is stored as an additional manual result with the next correction round
        Result complaintResponseResult = participationUtilService.addResultToSubmission(AssessmentType.SEMI_AUTOMATIC, ZonedDateTime.now().minusMinutes(10), submission);
        complaintResponseResult.setCorrectionRound(1);
        resultRepository.save(complaintResponseResult);
        long numberOfResults = resultRepository.countBySubmissionId(submission.getId());

        final var paramMap = new LinkedMultiValueMap<String, String>();
        // the course exercise has one correction round, but the result of the complaint response exists and can be opened
        paramMap.add("correction-round", "1");
        request.get("/api/programming/programming-submissions/" + submission.getId() + "/lock", HttpStatus.OK, ProgrammingSubmission.class, paramMap);

        assertThat(resultRepository.countBySubmissionId(submission.getId())).as("opening the existing result creates no further result").isEqualTo(numberOfResults);
    }

    /**
     * Retriggering a build or a later commit creates a newer submission, while an assessment dashboard or a link that is already open still points to the older one. The manual
     * result belongs to the submission of the latest commit, so opening the outdated submission must find it there instead of creating another result with every request.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testLockAndGetProgrammingSubmissionOfAnOutdatedSubmissionNeverCreatesASecondManualResult() throws Exception {
        prepareExerciseForManualAssessment();
        ProgrammingSubmission outdatedSubmission = addSubmissionWithAutomaticResult("outdated-commit", ZonedDateTime.now().minusHours(3));
        ProgrammingSubmission latestSubmission = addSubmissionWithAutomaticResult(latestCommitHashOfParticipation(), ZonedDateTime.now().minusHours(2));

        var testCase = programmingExerciseUtilService.addTestCaseToProgrammingExercise(exercise, "latestCommitTest");
        Result latestBuild = submissionRepository.findByIdWithResultsFeedbacksAssessor(latestSubmission.getId()).getLatestResult();
        participationUtilService.addTestCaseFeedbackToResult(latestBuild, testCase, false, "latest commit failure");

        String url = "/api/programming/programming-submissions/" + outdatedSubmission.getId() + "/lock";
        for (int request = 1; request <= 3; request++) {
            var response = this.request.get(url, HttpStatus.OK, ProgrammingSubmission.class);

            assertThat(response.getId()).as("the manual result is created on the submission of the latest commit, request %d", request).isEqualTo(latestSubmission.getId());
            assertThat(response.getLatestResult().getFeedbacks()).extracting(Feedback::getDetailText).contains("latest commit failure");
            assertThat(manualResultsOf(outdatedSubmission)).as("no manual result on the outdated submission, request %d", request).isEmpty();
            assertThat(manualResultsOf(latestSubmission)).as("exactly one manual result after request %d", request).singleElement().satisfies(manualResult -> {
                assertThat(manualResult.getCorrectionRound()).isZero();
                assertThat(manualResult.getAssessor().getLogin()).isEqualTo(TEST_PREFIX + "tutor1");
            });
        }
    }

    /**
     * The student pushes a commit after the tutor started assessing: the new submission has the latest commit, but the correction round is already taken by the result on the
     * older submission. Opening the new submission reopens that result.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testLockAndGetProgrammingSubmissionReopensTheManualResultOfAnOlderSubmission() throws Exception {
        prepareExerciseForManualAssessment();
        ProgrammingSubmission assessedSubmission = addSubmissionWithAutomaticResult("assessed-commit", ZonedDateTime.now().minusHours(3));
        Result assessedResult = participationUtilService.addResultToSubmission(AssessmentType.SEMI_AUTOMATIC, ZonedDateTime.now().minusHours(2), assessedSubmission);
        AssessmentNote assessmentNote = new AssessmentNote();
        assessmentNote.setNote("note of the draft");
        assessedResult.setAssessmentNote(assessmentNote);
        resultRepository.save(assessedResult);
        ProgrammingSubmission newerSubmission = addSubmissionWithAutomaticResult(latestCommitHashOfParticipation(), ZonedDateTime.now().minusHours(1));

        String url = "/api/programming/programming-submissions/" + newerSubmission.getId() + "/lock";
        var response = request.get(url, HttpStatus.OK, ProgrammingSubmission.class);

        assertThat(response.getId()).as("the result of the correction round is reopened where it is").isEqualTo(assessedSubmission.getId());
        assertThat(response.getLatestResult().getAssessmentNote()).as("the internal note of the draft is returned with the reopened result").isNotNull()
                .extracting(AssessmentNote::getNote).isEqualTo("note of the draft");
        assertThat(manualResultsOf(assessedSubmission)).hasSize(1);
        assertThat(manualResultsOf(newerSubmission)).as("the correction round is taken, so no second result is created").isEmpty();
    }

    private void prepareExerciseForManualAssessment() {
        exercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        exercise = programmingExerciseRepository.save(exercise);
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));
    }

    private String latestCommitHashOfParticipation() {
        return participationCommitHashes.get(programmingExerciseStudentParticipation.getParticipantIdentifier());
    }

    private ProgrammingSubmission addSubmissionWithAutomaticResult(String commitHash, ZonedDateTime submissionDate) {
        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true, commitHash, SubmissionType.MANUAL);
        submission.setSubmissionDate(submissionDate);
        submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, submission, TEST_PREFIX + "student2");
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, submissionDate.plusMinutes(1), submission);
        return submission;
    }

    private Set<Result> manualResultsOf(ProgrammingSubmission submission) {
        return submissionRepository.findByIdWithResultsFeedbacksAssessor(submission.getId()).getManualResults();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testLockAndGetProgrammingSubmissionKeepsAutomaticFeedback() throws Exception {
        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, submission, TEST_PREFIX + "student1");
        exercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        exercise = programmingExerciseRepository.save(exercise);
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));
        submission.setParticipation(programmingExerciseStudentParticipation);
        submission = submissionRepository.save(submission);

        // automatic result with typed test-case feedback (including a deduplicated message)
        Result automaticResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusHours(2), submission);
        var testCase = programmingExerciseUtilService.addTestCaseToProgrammingExercise(exercise, "lockTest");
        participationUtilService.addTestCaseFeedbackToResult(automaticResult, testCase, false, "lock failure message");

        String url = "/api/programming/programming-submissions/" + submission.getId() + "/lock";
        var storedSubmission = request.get(url, HttpStatus.OK, ProgrammingSubmission.class);

        Result draft = storedSubmission.getLatestResult();
        assertThat(draft).isNotNull();
        assertThat(draft.getAssessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);
        // the automatic feedback was copied into the draft as typed rows and must be exposed as synthesized views
        assertThat(draft.getFeedbacks()).anySatisfy(feedback -> {
            assertThat(feedback.getId()).isNegative();
            assertThat(feedback.getDetailText()).isEqualTo("lock failure message");
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testLockAndGetProgrammingSubmissionKeepsAutomaticFeedbackAfterRequestedAiFeedback() throws Exception {
        ZonedDateTime now = ZonedDateTime.now();
        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, submission, TEST_PREFIX + "student1");
        exercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        exercise = programmingExerciseRepository.save(exercise);
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), now.minusHours(1));
        submission.setParticipation(programmingExerciseStudentParticipation);
        submission = submissionRepository.save(submission);

        Result automaticResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, now.minusHours(3), submission);
        var testCase = programmingExerciseUtilService.addTestCaseToProgrammingExercise(exercise, "lockAfterAiTest");
        participationUtilService.addTestCaseFeedbackToResult(automaticResult, testCase, false, "test failure before the AI feedback");

        // the student requested AI feedback after the tests ran, so it is the latest result of the submission
        Result athenaResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC_ATHENA, now.minusHours(2), submission);
        var aiFeedback = new Feedback();
        aiFeedback.setType(FeedbackType.AUTOMATIC);
        aiFeedback.setText("NonGradedFeedbackSuggestion:File Main.java at line 3");
        aiFeedback.setDetailText("AI hint the student read");
        aiFeedback.setCredits(2.0);
        participationUtilService.addFeedbackToResult(aiFeedback, athenaResult);

        String url = "/api/programming/programming-submissions/" + submission.getId() + "/lock";
        var storedSubmission = request.get(url, HttpStatus.OK, ProgrammingSubmission.class);

        Result draft = storedSubmission.getLatestResult();
        assertThat(draft).isNotNull();
        assertThat(draft.getAssessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);
        // the tutor starts from the test feedback, and the AI feedback is not part of the assessment
        assertThat(draft.getFeedbacks()).anySatisfy(feedback -> assertThat(feedback.getDetailText()).isEqualTo("test failure before the AI feedback"));
        assertThat(draft.getFeedbacks()).noneSatisfy(feedback -> assertThat(feedback.getDetailText()).isEqualTo("AI hint the student read"));
    }

    @Test
    void testRatedResultsForTheGradeLeaveOutRequestedAiFeedback() {
        // An AI feedback copies the score of a test result, so as the latest rated result it would replace the grade: with a practice
        // score after the due date, or with the test score after a manual assessment.
        String login = TEST_PREFIX + "student9";
        ZonedDateTime now = ZonedDateTime.now();
        var gradedSubmission = saveProgrammingSubmission(participationUtilService.addStudentParticipationForProgrammingExercise(exercise, login));
        Result gradedResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, now.minusHours(4), gradedSubmission, true, true, 60);
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC_ATHENA, now.minusHours(3), gradedSubmission, true, true, 30);

        var practiceSubmission = saveProgrammingSubmission(participationUtilService.createAndSavePracticeParticipationForExercise(exercise, login));
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, now.minusHours(2), practiceSubmission, true, false, 100);
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC_ATHENA, now.minusHours(1), practiceSubmission, true, true, 100);

        long studentId = userUtilService.getUserByLogin(login).getId();
        assertThat(resultRepository.getRatedResultsOrderedByParticipationIdLegalSubmissionIdResultIdDescForStudent(exercise.getId(), studentId)).extracting(Result::getId)
                .containsExactly(gradedResult.getId());
    }

    @Test
    void testCourseOverviewRowsKeepTheGradingResultsBehindALaterAiFeedback() {
        // The overview grades a programming submission by its results other than AI feedback, so a newer AI feedback must not
        // be the only row: the test result is the fallback until the manual result is released, the manual result after that.
        String login = TEST_PREFIX + "student8";
        ZonedDateTime now = ZonedDateTime.now();
        var submission = saveProgrammingSubmission(participationUtilService.addStudentParticipationForProgrammingExercise(exercise, login));
        Result testResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, now.minusHours(3), submission, true, true, 60);
        Result manualResult = participationUtilService.addResultToSubmission(AssessmentType.SEMI_AUTOMATIC, now.minusHours(2), submission, true, true, 70);
        Result aiFeedback = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC_ATHENA, now.minusHours(1), submission, true, true, 60);

        long studentId = userUtilService.getUserByLogin(login).getId();
        var rows = studentParticipationRepository.findIndividualRowsForCourseOverview(studentId, Set.of(exercise.getId()), false);

        assertThat(rows).extracting(ParticipationOverviewRowDTO::resultId).containsExactlyInAnyOrder(testResult.getId(), manualResult.getId(), aiFeedback.getId());
    }

    private ProgrammingSubmission saveProgrammingSubmission(Participation participation) {
        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission.setParticipation(participation);
        return submissionRepository.save(submission);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testLockAndGetProgrammingSubmissionLessManualResultsThanCorrectionRoundWithoutAutomaticResult() throws Exception {

        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, submission, TEST_PREFIX + "student1");
        exercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        exercise = programmingExerciseRepository.save(exercise);
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));

        submission.setParticipation(programmingExerciseStudentParticipation);
        submission = submissionRepository.save(submission);

        // Make sure that there are no results on the current submission
        assertThat(submission.getLatestResult()).isNull();

        String url = "/api/programming/programming-submissions/" + submission.getId() + "/lock";
        var storedSubmission = request.get(url, HttpStatus.OK, ProgrammingSubmission.class);

        // Make sure that the stored submission has a semi-automatic assessment by tutor 1
        assertThat(storedSubmission.getLatestResult()).isNotNull();
        assertThat(storedSubmission.getLatestResult().getAssessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);
        assertThat(storedSubmission.getLatestResult().getAssessor().getLogin()).isEqualTo(TEST_PREFIX + "tutor1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testLockAndGetProgrammingSubmissionLessManualResultsThanCorrectionRoundWithAutomaticResult() throws Exception {

        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, submission, TEST_PREFIX + "student1");
        exercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        exercise = programmingExerciseRepository.save(exercise);
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));

        submission.setParticipation(programmingExerciseStudentParticipation);
        submission = submissionRepository.save(submission);

        Result result = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusHours(1).minusMinutes(30), submission);

        result.setSubmission(submission);
        submission.setParticipation(programmingExerciseStudentParticipation);
        submission = submissionRepository.save(submission);

        // Make sure that there is one automatic result on the current submission
        assertThat(submission.getLatestResult()).isNotNull();
        assertThat(submission.getLatestResult().getAssessmentType()).isEqualTo(AssessmentType.AUTOMATIC);

        String url = "/api/programming/programming-submissions/" + submission.getId() + "/lock?correction-round=0";
        var storedSubmission = request.get(url, HttpStatus.OK, ProgrammingSubmission.class);

        // Make sure that the stored submission has a latest manual assessment by tutor 1
        assertThat(storedSubmission.getLatestResult()).isNotNull();
        assertThat(storedSubmission.getLatestResult().getAssessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);
        assertThat(storedSubmission.getLatestResult().getAssessor().getLogin()).isEqualTo(TEST_PREFIX + "tutor1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetProgrammingSubmissionWithoutAssessmentAndLock_negativeCorrectionRound_badRequest() throws Exception {
        final var submission = programmingExerciseUtilService.createProgrammingSubmission(programmingExerciseStudentParticipation, false, "1");
        participationUtilService.addResultToSubmission(submission, AssessmentType.AUTOMATIC, null);
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));
        final Result resultBefore = resultRepository.findDistinctBySubmissionId(submission.getId()).orElseThrow();

        String url = "/api/programming/exercises/" + exercise.getId() + "/programming-submission-without-assessment?lock=true&correction-round=-1";
        request.get(url, HttpStatus.BAD_REQUEST, ProgrammingSubmission.class);

        assertThat(resultRepository.countBySubmissionId(submission.getId())).as("no result is created for a negative correction round").isOne();
        final Result resultAfter = resultRepository.findDistinctBySubmissionId(submission.getId()).orElseThrow();
        assertThat(resultAfter.getId()).isEqualTo(resultBefore.getId());
        assertThat(resultAfter.getAssessmentType()).isEqualTo(AssessmentType.AUTOMATIC);
        assertThat(resultAfter.getAssessor()).as("the existing result is not claimed").isNull();
        assertThat(resultAfter.getCorrectionRound()).isEqualTo(resultBefore.getCorrectionRound());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testLockAndGetProgrammingSubmissionWithoutManualResult() throws Exception {
        final var submission = programmingExerciseUtilService.createProgrammingSubmission(programmingExerciseStudentParticipation, true, "1");
        participationUtilService.addResultToSubmission(submission, AssessmentType.AUTOMATIC, null);
        exercise.setAssessmentType(AssessmentType.AUTOMATIC);
        exercise = programmingExerciseRepository.save(exercise);
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));
        var submissions = submissionRepository.findAll();

        String url = "/api/programming/programming-submissions/" + submission.getId() + "/lock";
        request.get(url, HttpStatus.FORBIDDEN, Participation.class);

        // Make sure no new submissions are created
        var latestSubmissions = submissionRepository.findAll();
        assertThat(submissions).hasSameSizeAs(latestSubmissions);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetProgrammingSubmissionWithoutAssessment() throws Exception {
        String login = TEST_PREFIX + "student1";
        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, submission, login);
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));

        String url = "/api/programming/exercises/" + exercise.getId() + "/programming-submission-without-assessment";
        ProgrammingSubmission storedSubmission = request.get(url, HttpStatus.OK, ProgrammingSubmission.class);

        // Pin the fields the tutor assessment page reads instead of a recursive comparison against the entity: the
        // response is a DTO now, so a recursive comparison would only assert which entity fields it happens to omit.
        assertThat(storedSubmission.getId()).as("submission was found").isEqualTo(submission.getId());
        assertThat(storedSubmission.isBuildFailed()).isEqualTo(submission.isBuildFailed());
        assertThat(storedSubmission.getCommitHash()).as("the feedback dialog shows the commit hash").isEqualTo(submission.getCommitHash());
        assertThat(storedSubmission.getSubmissionDate()).as("the dashboard shows the submission date").isCloseTo(submission.getSubmissionDate(), HalfSecond());
        assertThat(storedSubmission.getParticipation()).as("participation is set").isNotNull();
        assertThat(storedSubmission.getParticipation().getId()).isEqualTo(submission.getParticipation().getId());
        assertThat(storedSubmission.getLatestResult()).as("result is not set").isNull();
    }

    /**
     * The dashboard asks for the next unassessed submission WITHOUT locking it. That selection query deliberately
     * omits feedback and test cases, so the response must stay a summary: no feedback, no test case anywhere in the
     * payload. It must still carry the empty {@code results} array (positional indexing by correction round) and the
     * participation with its nested exercise.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetProgrammingSubmissionWithoutAssessmentUnlockedIsASummaryWithoutFeedback() throws Exception {
        exerciseUtilService.addGradingInstructionsToExercise(exercise);
        programmingExerciseRepository.save(exercise);
        // Only student1's participation holds submissions, which makes the selection deterministic.
        final var submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, ParticipationFactory.generateProgrammingSubmission(true),
                TEST_PREFIX + "student1");
        var automaticResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusHours(2), submission);
        participationUtilService.addSampleFeedbackToResults(automaticResult);
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));

        String url = "/api/programming/exercises/" + exercise.getId() + "/programming-submission-without-assessment";
        String rawResponse = request.get(url, HttpStatus.OK, String.class);
        JsonNode body = objectMapper.readTree(rawResponse);

        assertThat(body.get("id").asLong()).isEqualTo(submission.getId());
        assertThat(body.get("submissionExerciseType").asString()).isEqualTo("programming");
        // The automatic results are filtered out, but the array itself must survive: the dashboard indexes it by
        // correction round.
        assertThat(body.get("results").isArray()).isTrue();
        assertThat(body.get("results")).isEmpty();
        assertThat(body.get("participation").get("id").asLong()).isEqualTo(submission.getParticipation().getId());
        assertThat(body.get("participation").get("type").asString()).isEqualTo("programming");
        assertThat(body.get("participation").get("exercise").get("id").asLong()).isEqualTo(exercise.getId());
        assertThat(rawResponse).doesNotContain("\"feedbacks\"").doesNotContain("\"testCase\"");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetAllProgrammingSubmissionsDoesNotFanOutQueries() throws Exception {
        programmingExerciseUtilService.addProgrammingSubmission(exercise, ParticipationFactory.generateProgrammingSubmission(true), TEST_PREFIX + "student1");
        programmingExerciseUtilService.addProgrammingSubmission(exercise, ParticipationFactory.generateProgrammingSubmission(true), TEST_PREFIX + "student2");

        String url = "/api/programming/exercises/" + exercise.getId() + "/programming-submissions";
        assertThatDb(() -> request.getList(url, HttpStatus.OK, ProgrammingSubmission.class)).hasBeenCalledAtMostTimes(10);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetProgrammingSubmissionWithoutAssessmentLockSubmission() throws Exception {
        exerciseUtilService.addGradingInstructionsToExercise(exercise);
        programmingExerciseRepository.save(exercise);
        User user = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");

        final var submission = programmingExerciseUtilService.createProgrammingSubmission(programmingExerciseStudentParticipation, false, "1");
        participationUtilService.addResultToSubmission(submission, AssessmentType.AUTOMATIC, null);

        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));

        String url = "/api/programming/exercises/" + exercise.getId() + "/programming-submission-without-assessment?lock=true";
        ProgrammingSubmission storedSubmission = request.get(url, HttpStatus.OK, ProgrammingSubmission.class);

        assertThat(storedSubmission.getLatestResult()).as("result is set").isNotNull();
        assertThat(storedSubmission.getLatestResult().getAssessmentType()).isEqualTo(AssessmentType.SEMI_AUTOMATIC);
        var automaticResults = storedSubmission.getLatestResult().getFeedbacks().stream().filter(feedback -> feedback.getType() == FeedbackType.AUTOMATIC).toList();
        assertThat(storedSubmission.getLatestResult().getFeedbacks()).hasSameSizeAs(automaticResults);
        assertThat(storedSubmission.getLatestResult().getAssessor()).as("assessor is tutor1").isEqualTo(user);
        assertThat(storedSubmission.getLatestResult().getAssessor().getLogin()).isEqualTo(TEST_PREFIX + "tutor1");
        assertThat(submission.getLatestResult()).isNotNull();

        // Make sure no new submissions are created
        var latestSubmissions = submissionRepository.findAllByParticipationIdWithResults(programmingExerciseStudentParticipation.getId());
        assertThat(latestSubmissions).hasSize(1);
        assertThat(latestSubmissions.getFirst().getId()).isEqualTo(submission.getId());

        // Check that grading instructions are loaded
        ProgrammingExercise exercise = (ProgrammingExercise) storedSubmission.getParticipation().getExercise();
        assertThat(exercise.getGradingCriteria().stream().map(GradingCriterion::getStructuredGradingInstructions).map(Set::size)).containsExactlyInAnyOrder(1, 1, 3);
    }

    /**
     * Counterpart of {@link #testGetProgrammingSubmissionWithoutAssessmentUnlockedIsASummaryWithoutFeedback()}: with
     * {@code lock=true} the editor gets the full assessment payload — the locked result with its assessor and the
     * automatic feedback including its test-case reference, which the editor echoes back on save.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetProgrammingSubmissionWithoutAssessmentLockedCarriesFeedbackWithTestCases() throws Exception {
        var testCase = programmingExerciseUtilService.addTestCaseToProgrammingExercise(exercise, "lockedTestCase");
        // Only student1's participation holds submissions, which makes the selection deterministic.
        final var submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, ParticipationFactory.generateProgrammingSubmission(true),
                TEST_PREFIX + "student1");
        var automaticResult = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusHours(2), submission);
        // The automatic feedback lives in the typed table; locking copies it and the endpoint synthesizes the view.
        participationUtilService.addTestCaseFeedbackToResult(automaticResult, testCase, false, "failed");
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));

        String url = "/api/programming/exercises/" + exercise.getId() + "/programming-submission-without-assessment?lock=true";
        JsonNode body = objectMapper.readTree(request.get(url, HttpStatus.OK, String.class));

        assertThat(body.get("results")).hasSize(1);
        JsonNode lockedResult = body.get("results").get(0);
        assertThat(lockedResult.get("assessor").get("id").asLong()).isEqualTo(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1").getId());
        assertThat(lockedResult.get("feedbacks")).hasSize(1);
        JsonNode copiedFeedback = lockedResult.get("feedbacks").get(0);
        assertThat(copiedFeedback.get("type").asString()).isEqualTo("AUTOMATIC");
        assertThat(copiedFeedback.get("testCase").get("id").asLong()).isEqualTo(testCase.getId());
        assertThat(copiedFeedback.get("testCase").get("testName").asString()).isEqualTo("lockedTestCase");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetProgrammingSubmissionWithoutAssessmentDoesNotFanOutQueries() throws Exception {
        final var submission = programmingExerciseUtilService.createProgrammingSubmission(programmingExerciseStudentParticipation, false, "1");
        participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC, ZonedDateTime.now().minusHours(2), submission);
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));

        String url = "/api/programming/exercises/" + exercise.getId() + "/programming-submission-without-assessment";
        assertThatDb(() -> request.get(url, HttpStatus.OK, String.class)).hasBeenCalledAtMostTimes(20);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testLockAndGetProgrammingSubmissionDoesNotFanOutQueries() throws Exception {
        ProgrammingSubmission submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, submission, TEST_PREFIX + "student1");
        exercise.setAssessmentType(AssessmentType.SEMI_AUTOMATIC);
        exercise = programmingExerciseRepository.save(exercise);
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));
        submission.setParticipation(programmingExerciseStudentParticipation);
        submission = submissionRepository.save(submission);
        participationUtilService.addResultToSubmission(AssessmentType.SEMI_AUTOMATIC, ZonedDateTime.now().minusHours(1).minusMinutes(30), submission);

        String url = "/api/programming/programming-submissions/" + submission.getId() + "/lock";
        assertThatDb(() -> request.get(url, HttpStatus.OK, String.class)).hasBeenCalledAtMostTimes(20);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetModelSubmissionWithoutAssessmentTestLockLimit() throws Exception {
        createTenLockedSubmissionsForExercise(TEST_PREFIX + "tutor1");
        exerciseUtilService.updateExerciseDueDate(exercise.getId(), ZonedDateTime.now().minusHours(1));

        String url = "/api/programming/exercises/" + exercise.getId() + "/programming-submission-without-assessment";
        request.get(url, HttpStatus.BAD_REQUEST, ProgrammingSubmission.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getProgrammingSubmissionWithoutAssessmentDueDateNotPassedYet() throws Exception {
        exercise.setBuildAndTestStudentSubmissionsAfterDueDate(ZonedDateTime.now().plusDays(1));
        programmingExerciseRepository.saveAndFlush(exercise);
        final var submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, ParticipationFactory.generateProgrammingSubmission(true),
                TEST_PREFIX + "student1");
        participationUtilService.addResultToSubmission(submission, AssessmentType.AUTOMATIC, null);

        String url = "/api/programming/exercises/" + exercise.getId() + "/programming-submission-without-assessment";
        request.get(url, HttpStatus.FORBIDDEN, String.class);
    }

    /**
     * Checks that submissions for a participation with an individual due date are not shown to tutors before this due date has passed.
     *
     * @param isIndividualDueDateInFuture if the due date is in the future, the submission should not be shown. Otherwise, it should be shown.
     */
    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetProgrammingSubmissionWithoutAssessmentWithIndividualDueDate(boolean isIndividualDueDateInFuture) throws Exception {
        // exercise due date in the past
        exercise.setDueDate(ZonedDateTime.now().minusDays(1));
        exercise.setBuildAndTestStudentSubmissionsAfterDueDate(ZonedDateTime.now().minusDays(1));
        programmingExerciseRepository.saveAndFlush(exercise);

        final var submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, ParticipationFactory.generateProgrammingSubmission(true),
                TEST_PREFIX + "student1");
        if (isIndividualDueDateInFuture) {
            submission.getParticipation().setIndividualDueDate(ZonedDateTime.now().plusDays(1));
        }
        else {
            submission.getParticipation().setIndividualDueDate(ZonedDateTime.now().minusDays(1));
        }
        participationRepository.save((ProgrammingExerciseStudentParticipation) submission.getParticipation());
        participationUtilService.addResultToSubmission(submission, AssessmentType.AUTOMATIC, null);

        String url = "/api/programming/exercises/" + exercise.getId() + "/programming-submission-without-assessment";

        if (isIndividualDueDateInFuture) {
            // the submission should not be returned as the due date is in the future
            request.get(url, HttpStatus.FORBIDDEN, String.class);
        }
        else {
            ProgrammingSubmission storedSubmission = request.get(url, HttpStatus.OK, ProgrammingSubmission.class);
            assertThat(storedSubmission.getId()).isEqualTo(submission.getId());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetProgrammingSubmissionWithoutAssessmentNothingAvailable(boolean lock) throws Exception {
        exercise.setDueDate(ZonedDateTime.now().minusDays(2));
        exercise.setBuildAndTestStudentSubmissionsAfterDueDate(ZonedDateTime.now().minusDays(1));
        programmingExerciseRepository.saveAndFlush(exercise);
        var submission = ParticipationFactory.generateProgrammingSubmission(true);
        submission = programmingExerciseUtilService.addProgrammingSubmission(exercise, submission, TEST_PREFIX + "student1");
        final var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        participationUtilService.addResultToSubmission(submission, AssessmentType.SEMI_AUTOMATIC, tutor);

        String url = "/api/programming/exercises/" + exercise.getId() + "/programming-submission-without-assessment?lock=" + lock;

        var storedSubmission = request.get(url, HttpStatus.OK, ProgrammingSubmission.class);
        assertThat(storedSubmission).isNull();
        // The dashboard reads "no submission left to assess" from a genuinely empty 200 body, not from an empty object.
        assertThat(request.get(url, HttpStatus.OK, String.class)).isNullOrEmpty();
    }

    private void createTenLockedSubmissionsForExercise(String assessor) {
        ProgrammingSubmission submission;
        for (int i = 1; i < 11; i++) {
            submission = ParticipationFactory.generateProgrammingSubmission(true);
            programmingExerciseUtilService.addProgrammingSubmissionWithResultAndAssessor(exercise, submission, TEST_PREFIX + "student" + i, assessor, AssessmentType.SEMI_AUTOMATIC,
                    false);
        }
    }

    private void seedRepositoryForParticipation(ProgrammingExerciseStudentParticipation participation, String filename) throws Exception {
        LocalVCTestRepository repo = RepositoryExportTestUtil.getWorkingCopyForParticipation(localVCLocalCITestService, participation);
        createdRepos.add(repo);
        RepositoryExportTestUtil.writeFilesAndPush(repo, Map.of(filename, "class %s {}".formatted(filename.replace('.', '_'))), "seed " + filename);
        participationRepository.save(participation);
        var latestCommit = RepositoryExportTestUtil.getLatestCommit(repo);
        participationCommitHashes.put(participation.getParticipantIdentifier(), latestCommit.getName());
    }
}
