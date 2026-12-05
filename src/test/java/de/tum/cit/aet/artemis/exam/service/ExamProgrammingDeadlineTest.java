package de.tum.cit.aet.artemis.exam.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.ZonedDateTime;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.exam.api.ExamDateApi;
import de.tum.cit.aet.artemis.exam.api.StudentExamApi;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.StudentExamWorkingPeriodDTO;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationSubmitTargetDTO;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.dto.GitRepositoryAccessDTO;

class ExamProgrammingDeadlineTest {

    private static final ZonedDateTime NOW = ZonedDateTime.parse("2025-06-14T12:00:00Z");

    private final StudentExamTestRepository attempts = mock(StudentExamTestRepository.class);

    private final ExamDateService deadlines = new ExamDateService(null, attempts);

    @Test
    void laterPracticeExamAttemptCannotExtendTheEarlierRepository() {
        var exam = new Exam();
        exam.setId(4L);
        exam.setExamMode(ExamMode.PRACTICE);
        var start = NOW.minusHours(3);
        exam.setStartDate(start.minusDays(2));
        var earlier = new ProgrammingExerciseStudentParticipation();
        earlier.setId(7L);
        var later = new ProgrammingExerciseStudentParticipation();
        later.setId(8L);
        var newStart = NOW.minusSeconds(10);
        when(attempts.findWorkingPeriodForParticipation(4L, 7L)).thenReturn(Optional.of(new StudentExamWorkingPeriodDTO(false, false, true, start, 600)));
        when(attempts.findWorkingPeriodForParticipation(4L, 8L)).thenReturn(Optional.of(new StudentExamWorkingPeriodDTO(false, false, true, newStart, 600)));

        var group = new ExerciseGroup();
        group.setExam(exam);
        var exercise = new ProgrammingExercise();
        exercise.setExerciseGroup(group);
        var exerciseDates = new ExerciseDateService(null, Optional.of(new ExamDateApi(deadlines)), Optional.empty());
        assertThat(exerciseDates.getIndividualDueDate(exercise, earlier)).isEqualTo(start.plusSeconds(600));
        assertThat(exerciseDates.getIndividualDueDate(exercise, later)).isEqualTo(newStart.plusSeconds(600));
        try (var clock = mockStatic(ZonedDateTime.class, CALLS_REAL_METHODS)) {
            clock.when(ZonedDateTime::now).thenReturn(NOW);
            assertThat(deadlines.isIndividualExerciseWorkingPeriodOver(exam, earlier)).isTrue();
            assertThat(deadlines.isIndividualExerciseWorkingPeriodOver(exam, later)).isFalse();
        }
    }

    @Test
    void realExamUsesTheStudentsWorkingTimeFromTheCommonStart() {
        var exam = new Exam();
        exam.setId(4L);
        exam.setExamMode(ExamMode.REAL);
        var student = new User();
        student.setId(3L);
        var submission = new ProgrammingExerciseStudentParticipation();
        submission.setParticipant(student);
        var start = NOW.minusHours(1);
        exam.setStartDate(start);
        assertThat(deadlines.individualProgrammingDeadline(exam, submission)).isEmpty();
        when(attempts.findNewestWorkingPeriodByExamIdAndUserId(4L, 3L)).thenReturn(Optional.of(new StudentExamWorkingPeriodDTO(false, false, true, start.plusMinutes(5), 7200)));
        assertThat(deadlines.individualProgrammingDeadline(exam, submission)).contains(start.plusHours(2));
    }

    @Test
    void practiceExamWithMissingOrIncompleteAttemptRemainsClosed() {
        var exam = new Exam();
        exam.setId(4L);
        exam.setExamMode(ExamMode.PRACTICE);
        exam.setStartDate(NOW.minusDays(1));
        var submission = new ProgrammingExerciseStudentParticipation();
        submission.setId(9L);
        when(attempts.findWorkingPeriodForParticipation(4L, 9L)).thenReturn(Optional.empty());
        assertThat(deadlines.individualProgrammingDeadline(exam, submission)).isEmpty();
        assertThat(deadlines.isIndividualExerciseWorkingPeriodOver(exam, submission)).isTrue();
        when(attempts.findWorkingPeriodForParticipation(4L, 9L)).thenReturn(Optional.of(new StudentExamWorkingPeriodDTO(false, false, false, null, 600)));
        assertThat(deadlines.individualProgrammingDeadline(exam, submission)).isEmpty();
        assertThat(deadlines.isIndividualExerciseWorkingPeriodOver(exam, submission)).isTrue();
    }

    @Test
    void aStartedPracticeExamWithoutAWorkingTimeCannotReopenTheRepository() {
        var exam = new Exam();
        exam.setId(4L);
        exam.setExamMode(ExamMode.PRACTICE);
        var submission = new ProgrammingExerciseStudentParticipation();
        submission.setId(8L);
        when(attempts.findWorkingPeriodForParticipation(4L, 8L)).thenReturn(Optional.of(new StudentExamWorkingPeriodDTO(false, false, true, NOW, null)));

        assertThat(deadlines.individualProgrammingDeadline(exam, submission)).isEmpty();
        assertThat(deadlines.isIndividualExerciseWorkingPeriodOver(exam, submission)).isTrue();
    }

    @Test
    void instructorTestRunDoesNotNeedAStudentExamAttemptToWrite() {
        var exam = new Exam();
        exam.setId(4L);
        exam.setExamMode(ExamMode.PRACTICE);
        var instructor = new User();
        instructor.setId(3L);
        var submission = new ProgrammingExerciseStudentParticipation();
        submission.setId(8L);
        submission.setTestRun(true);
        submission.setParticipant(instructor);

        assertThat(deadlines.isIndividualExerciseWorkingPeriodOver(exam, submission)).isFalse();
        verifyNoInteractions(attempts);
    }

    @Test
    void projectedSubmissionsRespectTheStudentsWorkingPeriodAndAllowStaffTestRuns() {
        var exam = new Exam();
        exam.setId(4L);
        exam.setExamMode(ExamMode.REAL);
        var group = new ExerciseGroup();
        group.setExam(exam);
        var exercise = new ProgrammingExercise();
        exercise.setExerciseGroup(group);
        var student = new User();
        student.setId(6L);
        var dates = new ExerciseDateService(null, Optional.of(new ExamDateApi(deadlines)), Optional.empty());
        var staff = new StudentParticipationSubmitTargetDTO(9L, null, null, null, true, null);
        var graded = new StudentParticipationSubmitTargetDTO(9L, null, null, null, false, null);

        assertThat(dates.isAfterDueDate(exercise, staff, student)).isFalse();
        verifyNoInteractions(attempts);
        assertThatIllegalStateException().isThrownBy(() -> dates.isAfterDueDate(exercise, graded, student)).withMessageContaining("9");
        when(attempts.findNewestWorkingPeriodByExamIdAndUserId(4L, 6L)).thenReturn(Optional.of(new StudentExamWorkingPeriodDTO(true, false, true, NOW, 600)));
        assertThat(dates.isAfterDueDate(exercise, graded, student)).isTrue();
    }

    @Test
    void courseEditorAndGitUseTheIndividualDeadlineBeforeTheSharedExerciseDate() {
        var dates = new ExerciseDateService(null, Optional.empty(), Optional.empty());
        var exercise = new ProgrammingExercise();
        var shared = NOW.minusDays(1);
        exercise.setDueDate(shared);
        var access = new GitRepositoryAccessDTO(1L, 2L, null, null, true, null, null, shared, null, null, null, null, null, null, null);
        var submission = new ProgrammingExerciseStudentParticipation();
        submission.setProgrammingExercise(exercise);
        try (var clock = mockStatic(ZonedDateTime.class, CALLS_REAL_METHODS)) {
            clock.when(ZonedDateTime::now).thenReturn(NOW);
            assertThat(dates.getIndividualDueDate(exercise, submission)).isEqualTo(shared);
            assertThat(dates.isAfterDueDate(submission, access)).isTrue();
            submission.setIndividualDueDate(NOW.plusDays(1));
            assertThat(dates.getIndividualDueDate(exercise, submission)).isEqualTo(NOW.plusDays(1));
            assertThat(dates.isAfterDueDate(submission, access)).isFalse();
            submission.setIndividualDueDate(null);
            exercise.setDueDate(null);
            assertThat(dates.getIndividualDueDate(exercise, submission)).isNull();
        }
    }

    @Test
    void nonProgrammingExamStillUsesTheStudentExamOrFallsBackToTheExerciseDueDate() {
        var exam = new Exam();
        exam.setStartDate(NOW);
        var group = new ExerciseGroup();
        group.setExam(exam);
        var exercise = new ModelingExercise();
        exercise.setExerciseGroup(group);
        exercise.setDueDate(NOW.plusMinutes(30));
        var submission = new StudentParticipation();
        var api = mock(StudentExamApi.class);
        var dates = new ExerciseDateService(null, Optional.empty(), Optional.of(api));
        assertThat(dates.getIndividualDueDate(exercise, submission)).isEqualTo(exercise.getDueDate());
        var attempt = new StudentExam();
        attempt.setExam(exam);
        attempt.setWorkingTime(3600);
        when(api.findStudentExam(exercise, submission)).thenReturn(Optional.of(attempt));
        assertThat(dates.getIndividualDueDate(exercise, submission)).isEqualTo(NOW.plusHours(1));
    }
}
