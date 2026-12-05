package de.tum.cit.aet.artemis.exercise.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.ZonedDateTime;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.api.StudentExamApi;
import de.tum.cit.aet.artemis.exam.config.ExamApiNotPresentException;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.LockRepositoryPolicy;
import de.tum.cit.aet.artemis.programming.dto.GitRepositoryAccessDTO;
import de.tum.cit.aet.artemis.programming.repository.SubmissionPolicyRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingRepositoryDeadline;

class ParticipationLockPolicyTest {

    private final de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository participations = mock(
            de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository.class, org.mockito.Mockito.CALLS_REAL_METHODS);

    private final ExerciseDateService dates = mock(ExerciseDateService.class);

    private final SubmissionPolicyRepository policies = mock(SubmissionPolicyRepository.class);

    private final SubmissionTestRepository submissions = mock(SubmissionTestRepository.class);

    @Test
    void repeatedPracticeExamChecksOnlyParticipationIdForEntityAndProjection() {
        var api = mock(StudentExamApi.class);
        var service = service(Optional.of(api));
        var participation = mock(ProgrammingExerciseStudentParticipation.class);
        when(participation.getId()).thenReturn(12L);
        when(api.isSubmitted(12L)).thenReturn(Optional.of(false));
        var exercise = mock(ProgrammingExercise.class);
        when(exercise.getId()).thenReturn(34L);
        when(exercise.isExamExercise()).thenReturn(true);
        when(exercise.isPracticeExamExercise()).thenReturn(true);
        assertThat(service.isLocked(participation, exercise)).isFalse();
        var projection = new GitRepositoryAccessDTO(34L, 56L, null, ExerciseMode.INDIVIDUAL, true, null, null, null, null, 78L, null, ExamMode.PRACTICE, null, null, null);
        assertThat(service.isLocked(participation, projection)).isFalse();
        verify(api, times(2)).isSubmitted(12L);
        verify(exercise, never()).getExam();
        verify(policies, never()).findByProgrammingExerciseId(34L);
    }

    @Test
    void absentExamApiIsReportedBeforeInspectingExamFlags() {
        var service = service(Optional.empty());
        var exercise = mock(ProgrammingExercise.class);
        when(exercise.getId()).thenReturn(34L);
        when(exercise.isExamExercise()).thenReturn(true);
        assertThatThrownBy(() -> service.isLocked(mock(ProgrammingExerciseStudentParticipation.class), exercise)).isInstanceOf(ExamApiNotPresentException.class);
        verify(exercise, never()).isPracticeExamExercise();
    }

    @Test
    void activeLockPolicyUsesSubmissionCountAfterDateChecks() {
        var service = service(Optional.empty());
        var participation = mock(ProgrammingExerciseStudentParticipation.class);
        when(participation.getId()).thenReturn(12L);
        var policy = mock(LockRepositoryPolicy.class);
        when(policy.isActive()).thenReturn(true);
        when(policy.getSubmissionLimit()).thenReturn(3);
        when(policies.findByProgrammingExerciseId(34L)).thenReturn(policy);
        when(submissions.countByParticipationId(12L)).thenReturn(3L);
        var exercise = mock(ProgrammingExercise.class);
        when(exercise.getId()).thenReturn(34L);
        assertThat(service.isLocked(participation, exercise)).isTrue();
        var projection = new GitRepositoryAccessDTO(34L, 56L, null, ExerciseMode.INDIVIDUAL, true, null, null, null, null, null, null, null, null, null, null);
        assertThat(service.isLocked(participation, projection)).isTrue();
    }

    @Test
    void acceptsTheLastInstantAndOnlyThenClosesTheRepository() {
        var deadline = ZonedDateTime.parse("2026-10-25T02:30:00+01:00[Europe/Berlin]");
        assertThat(ProgrammingRepositoryDeadline.hasPassed(deadline, deadline.minusNanos(1))).isFalse();
        assertThat(ProgrammingRepositoryDeadline.hasPassed(deadline, deadline.withZoneSameInstant(java.time.ZoneOffset.UTC))).isFalse();
        assertThat(ProgrammingRepositoryDeadline.hasPassed(deadline, deadline.plusNanos(1))).isTrue();
    }

    @Test
    void courseFallbackAndIndividualExtensionApplyEquallyToBothRepositoryPaths() {
        var service = service(Optional.empty());
        var exercise = new ProgrammingExercise();
        var course = new Course();
        exercise.setId(1L);
        course.setId(2L);
        exercise.setCourse(course);
        var participation = new ProgrammingExerciseStudentParticipation();
        ZonedDateTime now = ZonedDateTime.now();
        course.setEndDate(now.minusDays(1));
        assertLockState(service, participation, exercise, true);
        participation.setIndividualDueDate(now.plusDays(1));
        assertLockState(service, participation, exercise, false);
        participation.setPracticeMode(true);
        assertLockState(service, participation, exercise, true);
        var owner = new de.tum.cit.aet.artemis.account.domain.User();
        owner.setId(3L);
        participation.setParticipant(owner);
        course.setEndDate(now.plusDays(1));
        exercise.setDueDate(now.minusDays(2));
        assertLockState(service, participation, exercise, false);
        when(participations.findGradedExtensionForStudent(1L, 3L)).thenReturn(Optional.of(now.plusHours(1)));
        assertLockState(service, participation, exercise, true);
        participation.setPracticeMode(false);
        participation.setIndividualDueDate(null);
        assertLockState(service, participation, exercise, true);
        exercise.setDueDate(null);
        course.setEndDate(null);
        assertLockState(service, participation, exercise, false);
    }

    private static void assertLockState(ParticipationAuthorizationCheckService service, ProgrammingExerciseStudentParticipation participation, ProgrammingExercise exercise,
            boolean locked) {
        assertThat(service.isLocked(participation, exercise)).isEqualTo(locked);
        assertThat(service.isLocked(participation, GitRepositoryAccessDTO.of(exercise))).isEqualTo(locked);
    }

    private ParticipationAuthorizationCheckService service(Optional<StudentExamApi> api) {
        return new ParticipationAuthorizationCheckService(null, null, null, null, dates, policies, submissions, api, participations);
    }
}
