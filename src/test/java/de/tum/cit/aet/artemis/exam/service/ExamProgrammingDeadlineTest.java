package de.tum.cit.aet.artemis.exam.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.ZonedDateTime;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.exam.api.ExamDateApi;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.dto.StudentExamWorkingPeriodDTO;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;

class ExamProgrammingDeadlineTest {

    private final StudentExamTestRepository attempts = mock(StudentExamTestRepository.class);

    private final ExamDateService deadlines = new ExamDateService(null, attempts);

    @Test
    void laterTestExamAttemptCannotExtendTheEarlierRepository() {
        var exam = new Exam();
        exam.setId(4L);
        exam.setExamMode(ExamMode.TEST);
        var start = ZonedDateTime.now().minusHours(3);
        exam.setStartDate(start.minusDays(2));
        var earlier = new ProgrammingExerciseStudentParticipation();
        earlier.setId(7L);
        var later = new ProgrammingExerciseStudentParticipation();
        later.setId(8L);
        var newStart = ZonedDateTime.now().minusSeconds(10);
        when(attempts.findWorkingPeriodForParticipation(4L, 7L)).thenReturn(Optional.of(new StudentExamWorkingPeriodDTO(false, false, true, start, 600)));
        when(attempts.findWorkingPeriodForParticipation(4L, 8L)).thenReturn(Optional.of(new StudentExamWorkingPeriodDTO(false, false, true, newStart, 600)));

        var group = new ExerciseGroup();
        group.setExam(exam);
        var exercise = new ProgrammingExercise();
        exercise.setExerciseGroup(group);
        var exerciseDates = new ExerciseDateService(null, Optional.of(new ExamDateApi(deadlines)), Optional.empty());
        assertThat(exerciseDates.getIndividualDueDate(exercise, earlier)).isEqualTo(start.plusSeconds(600));
        assertThat(exerciseDates.getIndividualDueDate(exercise, later)).isEqualTo(newStart.plusSeconds(600));
        assertThat(deadlines.isIndividualExerciseWorkingPeriodOver(exam, earlier)).isTrue();
        assertThat(deadlines.isIndividualExerciseWorkingPeriodOver(exam, later)).isFalse();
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
        assertThat(deadlines.individualProgrammingDeadline(exam, submission)).isEmpty();
        verifyNoInteractions(attempts);
        var start = ZonedDateTime.now().minusHours(1);
        exam.setStartDate(start);
        when(attempts.findNewestWorkingPeriodByExamIdAndUserId(4L, 3L)).thenReturn(Optional.of(new StudentExamWorkingPeriodDTO(false, false, true, start.plusMinutes(5), 7200)));
        assertThat(deadlines.individualProgrammingDeadline(exam, submission)).contains(start.plusHours(2));
    }

    @Test
    void testExamWithMissingOrIncompleteAttemptRemainsClosed() {
        var exam = new Exam();
        exam.setId(4L);
        exam.setExamMode(ExamMode.TEST);
        exam.setStartDate(ZonedDateTime.now().minusDays(1));
        var submission = new ProgrammingExerciseStudentParticipation();
        submission.setId(9L);
        when(attempts.findWorkingPeriodForParticipation(4L, 9L)).thenReturn(Optional.empty());
        assertThat(deadlines.individualProgrammingDeadline(exam, submission)).isEmpty();
        assertThat(deadlines.isIndividualExerciseWorkingPeriodOver(exam, submission)).isTrue();
        when(attempts.findWorkingPeriodForParticipation(4L, 9L)).thenReturn(Optional.of(new StudentExamWorkingPeriodDTO(false, false, false, null, 600)));
        assertThat(deadlines.individualProgrammingDeadline(exam, submission)).isEmpty();
        assertThat(deadlines.isIndividualExerciseWorkingPeriodOver(exam, submission)).isTrue();
    }
}
