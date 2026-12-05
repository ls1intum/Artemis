package de.tum.cit.aet.artemis.programming.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.service.ParticipationAuthorizationCheckService;
import de.tum.cit.aet.artemis.exercise.test_repository.ParticipationTestRepository;
import de.tum.cit.aet.artemis.localci.service.SharedQueueManagementService;
import de.tum.cit.aet.artemis.localci.service.ci.ContinuousIntegrationTriggerService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.BuildTimeWindow;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.dto.CommitInfoDTO;
import de.tum.cit.aet.artemis.programming.dto.GitRepositoryAccessDTO;
import de.tum.cit.aet.artemis.programming.repository.AuxiliaryRepositoryRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository.RefPublication;
import de.tum.cit.aet.artemis.programming.repository.VcsAccessLogRepository;
import de.tum.cit.aet.artemis.programming.repository.VcsStaffRepositoryAccessLogRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseParticipationService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingSubmissionService;
import de.tum.cit.aet.artemis.programming.service.RepositoryAccessService;
import de.tum.cit.aet.artemis.programming.service.RepositoryService;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseStudentParticipationTestRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;
import de.tum.cit.aet.artemis.programming.web.repository.RepositoryActionType;

/**
 * Unit tests for resetting a student's repository and for reading its commit history.
 * <p>
 * Resetting throws the student's work away and replaces it with the template, so every guard around it matters: a
 * participation that is already locked must not be reset after the deadline, an exam repository must not be reset at
 * all, and resetting from another participation is only allowed when the student may read that participation too -
 * otherwise the reset would be a way to copy somebody else's solution into one's own repository.
 */
@ExtendWith(MockitoExtension.class)
class ProgrammingExerciseParticipationResourceResetTest {

    private static final long PARTICIPATION_ID = 10L;

    private static final long EXERCISE_ID = 7L;

    @Mock
    private ProgrammingExerciseParticipationService programmingExerciseParticipationService;

    @Mock
    private ResultTestRepository resultRepository;

    @Mock
    private ParticipationTestRepository participationRepository;

    @Mock
    private ProgrammingExerciseStudentParticipationTestRepository programmingExerciseStudentParticipationRepository;

    @Mock
    private ProgrammingSubmissionService submissionService;

    @Mock
    private ProgrammingExerciseTestRepository programmingExerciseRepository;

    @Mock
    private AuthorizationCheckService authCheckService;

    @Mock
    private ResultService resultService;

    @Mock
    private ParticipationAuthorizationCheckService participationAuthCheckService;

    @Mock
    private RepositoryService repositoryService;

    @Mock
    private VcsAccessLogRepository vcsAccessLogRepository;

    @Mock
    private VcsStaffRepositoryAccessLogRepository vcsStaffRepositoryAccessLogRepository;

    @Mock
    private AuxiliaryRepositoryRepository auxiliaryRepositoryRepository;

    @Mock
    private SharedQueueManagementService sharedQueueManagementService;

    @Mock
    private ContinuousIntegrationTriggerService continuousIntegrationTriggerService;

    @Mock
    private RepositoryAccessService repositoryAccessService;

    @Mock
    private UserTestRepository userRepository;

    @Mock
    private ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository;

    private User user;

    private ProgrammingExerciseParticipationResource resource;

    private ProgrammingExercise exercise;

    private ProgrammingExerciseStudentParticipation participation;

    @BeforeEach
    void setUp() throws Exception {
        resource = new ProgrammingExerciseParticipationResource(programmingExerciseParticipationService, resultRepository, participationRepository,
                programmingExerciseStudentParticipationRepository, submissionService, programmingExerciseRepository, authCheckService, resultService, participationAuthCheckService,
                repositoryService, Optional.of(vcsAccessLogRepository), Optional.of(vcsStaffRepositoryAccessLogRepository), auxiliaryRepositoryRepository,
                Optional.of(sharedQueueManagementService), Optional.of(continuousIntegrationTriggerService), repositoryAccessService, userRepository,
                programmingExerciseBuildConfigRepository);
        user = new User();
        user.setLogin("student1");
        lenient().when(userRepository.getUserWithAuthorities()).thenReturn(user);
        exercise = new ProgrammingExercise();
        exercise.setId(EXERCISE_ID);
        exercise.setTemplateParticipation(new TemplateProgrammingExerciseParticipation());
        exercise.setTemplateRepositoryUri("https://artemis.example.com/git/ABC/abc-exercise.git");
        participation = new ProgrammingExerciseStudentParticipation();
        participation.setId(PARTICIPATION_ID);
        participation.setRepositoryUri("https://artemis.example.com/git/ABC/abc-student.git");
    }

    /**
     * A participation the student may work in: it exists, its exercise is a course exercise, and it is not locked.
     */
    private void withAResettableParticipation() {
        lenient().when(programmingExerciseStudentParticipationRepository.findByIdElseThrow(PARTICIPATION_ID)).thenReturn(participation);
        lenient().when(programmingExerciseRepository.findByStudentParticipationIdWithTemplateParticipation(PARTICIPATION_ID)).thenReturn(Optional.of(exercise));
    }

    @Test
    void resettingAParticipationReplacesItsContentWithTheTemplateAndRebuildsIt() throws Exception {
        // Without the rebuild the student would keep the result of the work that was just thrown away.
        withAResettableParticipation();

        var response = resource.resetRepository(PARTICIPATION_ID, null);

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        verify(programmingExerciseParticipationService).resetRepository(eq(participation.getVcsRepositoryUri()), eq(exercise.getVcsTemplateRepositoryUri()), any());
        verify(continuousIntegrationTriggerService).triggerBuild(participation, true);
    }

    @Test
    void deadlineClosingWhileCopyingFilesPreventsPublishingTheReset() throws Exception {
        withAResettableParticipation();
        var currentScope = mock(GitRepositoryAccessDTO.class);
        when(currentScope.exerciseId()).thenReturn(EXERCISE_ID);
        doNothing().when(repositoryAccessService).checkAccessRepositoryElseThrow(participation, user, exercise, RepositoryActionType.RESET);
        doThrow(new AccessForbiddenException()).when(repositoryAccessService).checkAccessRepositoryElseThrow(participation, user, currentScope, RepositoryActionType.RESET);
        Runnable refs = mock(Runnable.class);
        doAnswer(invocation -> invocation.<RefPublication<Void, RuntimeException>>getArgument(2).publish(currentScope, List.of(PARTICIPATION_ID)))
                .when(programmingExerciseRepository).publishRepositoryRefs(eq("ABC"), eq(participation.getRepositoryUri()), any());
        doAnswer(invocation -> {
            invocation.<Consumer<Runnable>>getArgument(2).accept(refs);
            return null;
        }).when(programmingExerciseParticipationService).resetRepository(any(), any(), any());

        assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> resource.resetRepository(PARTICIPATION_ID, null));
        verify(refs, never()).run();
        verify(continuousIntegrationTriggerService, never()).triggerBuild(any(), anyBoolean());
    }

    @Test
    void resettingOutsideTheSharedBuildWindowKeepsTheResetWithoutStartingABuild() throws Exception {
        withAResettableParticipation();
        var start = ZonedDateTime.of(2026, 11, 2, 12, 0, 0, 0, ZoneOffset.UTC);
        when(submissionService.findBuildTimeWindowExcluding(eq(participation), any(ZonedDateTime.class))).thenReturn(Optional.of(new BuildTimeWindow(start, start.plusDays(7))));

        var response = resource.resetRepository(PARTICIPATION_ID, null);

        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        verify(programmingExerciseParticipationService).resetRepository(eq(participation.getVcsRepositoryUri()), eq(exercise.getVcsTemplateRepositoryUri()), any());
        verify(continuousIntegrationTriggerService, never()).triggerBuild(any(), anyBoolean());
    }

    @Test
    void resettingAParticipationWhoseExerciseIsGoneIsReported() throws Exception {
        when(programmingExerciseStudentParticipationRepository.findByIdElseThrow(PARTICIPATION_ID)).thenReturn(participation);
        when(programmingExerciseRepository.findByStudentParticipationIdWithTemplateParticipation(PARTICIPATION_ID)).thenReturn(Optional.empty());

        assertThatExceptionOfType(EntityNotFoundException.class).isThrownBy(() -> resource.resetRepository(PARTICIPATION_ID, null));
    }

    @Test
    void resettingAParticipationOfSomebodyElseIsRefused() throws Exception {
        withAResettableParticipation();
        doThrow(new AccessForbiddenException("not yours")).when(repositoryAccessService).checkAccessRepositoryElseThrow(participation, user, exercise, RepositoryActionType.RESET);

        assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> resource.resetRepository(PARTICIPATION_ID, null));

        verify(programmingExerciseParticipationService, never()).resetRepository(any(), any(), any());
    }

    @Test
    void resettingALockedParticipationIsRefused() throws Exception {
        // The repository is locked once the deadline has passed, and a reset would let the student start over afterwards.
        withAResettableParticipation();
        doThrow(new AccessForbiddenException("locked")).when(repositoryAccessService).checkAccessRepositoryElseThrow(participation, user, exercise, RepositoryActionType.RESET);

        assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> resource.resetRepository(PARTICIPATION_ID, null));

        verify(programmingExerciseParticipationService, never()).resetRepository(any(), any(), any());
    }

    @Test
    void resettingAnExamRepositoryIsRefused() throws Exception {
        // Exam repositories are the record of what the student submitted under exam conditions and must not be overwritten.
        var exerciseGroup = new ExerciseGroup();
        exerciseGroup.setExam(new Exam());
        exercise.setExerciseGroup(exerciseGroup);
        exercise.setCourse(null);
        withAResettableParticipation();

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> resource.resetRepository(PARTICIPATION_ID, null));

        verify(programmingExerciseParticipationService, never()).resetRepository(any(), any(), any());
    }

    @Test
    void resettingFromAGradedParticipationTakesItsRepositoryAsTheSource() throws Exception {
        // A practice run starts from what the student handed in for the grade, not from the empty template.
        withAResettableParticipation();
        var gradedParticipation = new ProgrammingExerciseStudentParticipation();
        gradedParticipation.setId(20L);
        gradedParticipation.setRepositoryUri("https://artemis.example.com/git/ABC/abc-graded.git");
        when(programmingExerciseStudentParticipationRepository.findByIdElseThrow(20L)).thenReturn(gradedParticipation);
        when(programmingExerciseRepository.getProgrammingExerciseFromParticipationElseThrow(gradedParticipation)).thenReturn(exercise);

        org.assertj.core.api.Assertions.assertThatCode(() -> resource.resetRepository(PARTICIPATION_ID, 20L)).doesNotThrowAnyException();

        verify(programmingExerciseParticipationService).resetRepository(eq(participation.getVcsRepositoryUri()), eq(gradedParticipation.getVcsRepositoryUri()), any());
    }

    @Test
    void resettingFromAParticipationTheStudentMayNotReadIsRefused() throws Exception {
        // Without this check a reset would be a way to copy another student's solution into one's own repository.
        withAResettableParticipation();
        var otherStudentsParticipation = new ProgrammingExerciseStudentParticipation();
        otherStudentsParticipation.setId(20L);
        otherStudentsParticipation.setRepositoryUri("https://artemis.example.com/git/ABC/abc-other.git");
        when(programmingExerciseStudentParticipationRepository.findByIdElseThrow(20L)).thenReturn(otherStudentsParticipation);
        // The student's own participation is checked first and passes, only the read of the other participation is refused. The stub matches exact arguments,
        // so it must not make the first call a strict mismatch.
        lenient().doThrow(new AccessForbiddenException("not yours")).when(repositoryAccessService).checkAccessRepositoryElseThrow(otherStudentsParticipation, user, exercise,
                RepositoryActionType.READ);

        assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> resource.resetRepository(PARTICIPATION_ID, 20L));

        // the refusal comes before the exercise of that participation is looked at, so it is the same wherever the participation belongs to
        verify(programmingExerciseRepository, never()).getProgrammingExerciseFromParticipationElseThrow(otherStudentsParticipation);
        verify(programmingExerciseParticipationService, never()).resetRepository(any(), any(), any());
    }

    @Test
    void resettingFromAReadableParticipationOfAnotherExerciseIsRefused() throws Exception {
        withAResettableParticipation();
        var participationOfAnotherExercise = new ProgrammingExerciseStudentParticipation();
        participationOfAnotherExercise.setId(20L);
        participationOfAnotherExercise.setRepositoryUri("https://artemis.example.com/git/XYZ/xyz-student.git");
        var anotherExercise = new ProgrammingExercise();
        anotherExercise.setId(EXERCISE_ID + 1);
        when(programmingExerciseStudentParticipationRepository.findByIdElseThrow(20L)).thenReturn(participationOfAnotherExercise);
        when(programmingExerciseRepository.getProgrammingExerciseFromParticipationElseThrow(participationOfAnotherExercise)).thenReturn(anotherExercise);

        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> resource.resetRepository(PARTICIPATION_ID, 20L))
                .satisfies(exception -> assertThat(exception.getErrorKey()).isEqualTo("gradedParticipationMismatch"));

        verify(programmingExerciseParticipationService, never()).resetRepository(any(), any(), any());
    }

    @Test
    void resettingWithoutACiSystemIsReportedAsAMisconfiguration() throws Exception {
        // Nothing would ever build the reset repository, so the student would be left without any result at all.
        var resourceWithoutCi = new ProgrammingExerciseParticipationResource(programmingExerciseParticipationService, resultRepository, participationRepository,
                programmingExerciseStudentParticipationRepository, submissionService, programmingExerciseRepository, authCheckService, resultService, participationAuthCheckService,
                repositoryService, Optional.of(vcsAccessLogRepository), Optional.of(vcsStaffRepositoryAccessLogRepository), auxiliaryRepositoryRepository,
                Optional.of(sharedQueueManagementService), Optional.empty(), repositoryAccessService, userRepository, programmingExerciseBuildConfigRepository);
        withAResettableParticipation();

        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> resourceWithoutCi.resetRepository(PARTICIPATION_ID, null));
    }

    // --- the commit history of a participation ---------------------------------------------------------------------

    @Test
    void theCommitHistoryOfAParticipationIsReadFromItsRepository() throws Exception {
        when(programmingExerciseStudentParticipationRepository.findByIdElseThrow(PARTICIPATION_ID)).thenReturn(participation);
        // the participant information is visible, which is what lets a tutor see the history while the support window is open
        when(participationAuthCheckService.canSeeParticipantInformation(participation)).thenReturn(true);
        var commit = new CommitInfoDTO("hash", "message", java.time.ZonedDateTime.now(), "Anna", "anna@example.com");
        when(programmingExerciseParticipationService.getCommitInfos(any(LocalVCRepositoryUri.class))).thenReturn(List.of(commit));

        var response = resource.getCommitHistoryForParticipationRepo(PARTICIPATION_ID);

        assertThat(response.getBody()).containsExactly(commit);
    }

    @Test
    void theCommitHistoryIsRefusedToATutorWhileParticipantInformationIsHidden() throws Exception {
        when(programmingExerciseStudentParticipationRepository.findByIdElseThrow(PARTICIPATION_ID)).thenReturn(participation);
        participation.setExercise(exercise);
        when(participationAuthCheckService.canSeeParticipantInformation(participation)).thenReturn(false);
        when(authCheckService.isAtLeastEditorForExercise(exercise)).thenReturn(false);

        assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> resource.getCommitHistoryForParticipationRepo(PARTICIPATION_ID));

        verify(programmingExerciseParticipationService, never()).getCommitInfos(any());
    }

    @Test
    void theCommitHistoryStaysReadableForAnEditorWhileParticipantInformationIsHidden() throws Exception {
        when(programmingExerciseStudentParticipationRepository.findByIdElseThrow(PARTICIPATION_ID)).thenReturn(participation);
        participation.setExercise(exercise);
        when(participationAuthCheckService.canSeeParticipantInformation(participation)).thenReturn(false);
        when(authCheckService.isAtLeastEditorForExercise(exercise)).thenReturn(true);
        var commit = new CommitInfoDTO("hash", "message", java.time.ZonedDateTime.now(), "Anna", "anna@example.com");
        when(programmingExerciseParticipationService.getCommitInfos(any(LocalVCRepositoryUri.class))).thenReturn(List.of(commit));

        var response = resource.getCommitHistoryForParticipationRepo(PARTICIPATION_ID);

        assertThat(response.getBody()).containsExactly(commit);
    }

    @Test
    void theCommitHistoryOfSomebodyElsesParticipationIsRefused() throws Exception {
        // The history shows the commit messages of the work, which is as much the student's as the code itself.
        when(programmingExerciseStudentParticipationRepository.findByIdElseThrow(PARTICIPATION_ID)).thenReturn(participation);
        doThrow(new AccessForbiddenException("not yours")).when(participationAuthCheckService).checkCanAccessParticipationElseThrow(participation);

        assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> resource.getCommitHistoryForParticipationRepo(PARTICIPATION_ID));

        verify(programmingExerciseParticipationService, never()).getCommitInfos(any());
    }

    @Test
    void theAccessLogIsRefusedOnAServerThatDoesNotKeepOne() throws Exception {
        // Without LocalVC there is no access log at all, and an empty list would look like nobody ever accessed the repository.
        var resourceWithoutLog = new ProgrammingExerciseParticipationResource(programmingExerciseParticipationService, resultRepository, participationRepository,
                programmingExerciseStudentParticipationRepository, submissionService, programmingExerciseRepository, authCheckService, resultService, participationAuthCheckService,
                repositoryService, Optional.empty(), Optional.empty(), auxiliaryRepositoryRepository, Optional.of(sharedQueueManagementService),
                Optional.of(continuousIntegrationTriggerService), repositoryAccessService, userRepository, programmingExerciseBuildConfigRepository);

        assertThat(resourceWithoutLog.getVcsAccessLogForParticipationRepo(PARTICIPATION_ID).getStatusCode().is4xxClientError()).isTrue();
    }

    @Test
    void checkIfParticipationHasResult_reportsWhetherAnyResultExists() throws Exception {
        when(participationRepository.findByIdElseThrow(PARTICIPATION_ID)).thenReturn(participation);
        when(resultRepository.existsBySubmissionParticipationId(PARTICIPATION_ID)).thenReturn(true);

        assertThat(resource.checkIfParticipationHashResult(PARTICIPATION_ID).getBody()).isTrue();
    }

    @Test
    void checkIfParticipationHasResult_reportsFalseForAParticipationThatWasNeverBuilt() throws Exception {
        when(participationRepository.findByIdElseThrow(PARTICIPATION_ID)).thenReturn(participation);
        when(resultRepository.existsBySubmissionParticipationId(PARTICIPATION_ID)).thenReturn(false);

        assertThat(resource.checkIfParticipationHashResult(PARTICIPATION_ID).getBody()).isFalse();
    }

    @Test
    void checkIfParticipationHasResult_ofSomebodyElseIsRefusedWithoutReadingResults() throws Exception {
        // The endpoint must apply the same access check as its siblings and must not even read whether a result exists for a participation the student may not access.
        when(participationRepository.findByIdElseThrow(PARTICIPATION_ID)).thenReturn(participation);
        doThrow(new AccessForbiddenException("not yours")).when(participationAuthCheckService).checkCanAccessParticipationElseThrow(participation);

        assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> resource.checkIfParticipationHashResult(PARTICIPATION_ID));

        verify(resultRepository, never()).existsBySubmissionParticipationId(PARTICIPATION_ID);
    }
}
