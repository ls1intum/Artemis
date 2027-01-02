package de.tum.cit.aet.artemis.exam.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.context.SecurityContextHolder;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.ExamUserTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.PracticeExamAttemptDTO;
import de.tum.cit.aet.artemis.exercise.service.ParticipationService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

@ExtendWith(MockitoExtension.class)
class StudentExamGenerationTest {

    @Mock
    private StudentExamTestRepository studentExamRepository;

    @Mock
    private ExamUserTestRepository examUserRepository;

    @Mock
    private ExamTestRepository examRepository;

    @Mock
    private StudentParticipationTestRepository studentParticipationRepository;

    @Mock
    private ParticipationService participationService;

    @InjectMocks
    private StudentExamService studentExamService;

    @Test
    void bulkGenerationStopsIfTheConflictingAttemptDisappearsBeforeReload() {
        var exam = new Exam();
        exam.setId(1L);
        var students = Set.of(2L);
        var failure = new DataIntegrityViolationException("duplicate", new ConstraintViolationException("duplicate", new SQLException(), "student_exam.uq_student_exam_real"));
        when(examUserRepository.findUserIdsByExamId(1L)).thenReturn(students);
        when(studentExamRepository.createRandomStudentExams(exam, students)).thenThrow(failure).thenThrow(new AssertionError("Retried without progress"));
        when(studentExamRepository.findUserIdsWithStudentExamsForExam(1L)).thenReturn(Set.of());

        assertThatThrownBy(() -> studentExamService.generateStudentExams(exam)).isSameAs(failure);
        verify(studentExamRepository).findUserIdsWithStudentExamsForExam(1L);
    }

    @Test
    void bulkGenerationRetriesForRemainingStudentsWhenTheConflictingStudentUnregisters() {
        var exam = new Exam();
        exam.setId(1L);
        var remaining = new StudentExam();
        var failure = new DataIntegrityViolationException("duplicate", new ConstraintViolationException("duplicate", new SQLException(), "uq_student_exam_real"));
        when(examUserRepository.findUserIdsByExamId(1L)).thenReturn(Set.of(2L, 3L)).thenReturn(Set.of(3L));
        when(studentExamRepository.createRandomStudentExams(exam, Set.of(2L, 3L))).thenThrow(failure);
        when(studentExamRepository.findUserIdsWithStudentExamsForExam(1L)).thenReturn(Set.of());
        when(studentExamRepository.createRandomStudentExams(exam, Set.of(3L))).thenReturn(List.of(remaining));
        when(studentExamRepository.findAllWithoutTestRunsWithExercisesByExamId(1L)).thenReturn(Set.of(remaining));

        assertThat(studentExamService.generateStudentExams(exam)).containsExactly(remaining);
        verify(studentExamRepository, times(2)).createRandomStudentExams(eq(exam), anySet());
    }

    @Test
    void individualGenerationReloadsTheWinningAttemptAndItsExercisesAfterAConflict() {
        var exam = new Exam();
        exam.setId(1L);
        exam.setStartDate(ZonedDateTime.now());
        var winner = new StudentExam();
        winner.setExam(exam);
        var selected = new TextExercise();
        winner.addExercise(selected);
        var failure = new DataIntegrityViolationException("duplicate", new ConstraintViolationException("duplicate", new SQLException(), "uq_student_exam_real"));
        when(examRepository.findWithExerciseGroupsAndExercisesByIdOrElseThrow(1L)).thenReturn(exam);
        when(studentExamRepository.findWithExercisesByUserIdAndExamId(2L, 1L, false)).thenReturn(Optional.empty()).thenReturn(Optional.of(winner));
        when(studentExamRepository.createRandomStudentExams(exam, Set.of(2L))).thenThrow(failure);

        var attempt = studentExamService.generateIndividualStudentExam(exam, new User(2L));

        assertThat(attempt).isSameAs(winner);
        assertThat(attempt.getExercises()).containsExactly(selected);
    }

    @Test
    void individualGenerationDoesNotRetryAnUnidentifiedIntegrityFailure() {
        var exam = new Exam();
        exam.setId(1L);
        exam.setStartDate(ZonedDateTime.now());
        var failure = new DataIntegrityViolationException("unknown constraint");
        when(examRepository.findWithExerciseGroupsAndExercisesByIdOrElseThrow(1L)).thenReturn(exam);
        when(studentExamRepository.findWithExercisesByUserIdAndExamId(2L, 1L, false)).thenReturn(Optional.empty());
        when(studentExamRepository.createRandomStudentExams(exam, Set.of(2L))).thenThrow(failure);

        assertThatThrownBy(() -> studentExamService.generateIndividualStudentExam(exam, new User(2L))).isSameAs(failure);
        verify(studentExamRepository).findWithExercisesByUserIdAndExamId(2L, 1L, false);
    }

    @ParameterizedTest
    @EnumSource(value = ExamMode.class, names = { "PRACTICE", "PRACTICE_WITH_SUPERVISED_SESSION" })
    void setupLinksSuccessfulExercisesBeforePropagatingAFailure(ExamMode mode) {
        var exam = new Exam();
        exam.setId(1L);
        exam.setExamMode(mode);
        exam.setStartDate(ZonedDateTime.now().minusMinutes(1));
        exam.setWorkingTime(3600);
        var group = new ExerciseGroup();
        group.setExam(exam);
        var first = new TextExercise();
        first.setId(3L);
        first.setExerciseGroup(group);
        var second = new TextExercise();
        second.setId(4L);
        second.setExerciseGroup(group);
        var student = new User(2L);
        student.setLogin("student");
        var attempt = new StudentExam();
        attempt.setId(5L);
        attempt.setExam(exam);
        attempt.setUser(student);
        attempt.setExercises(List.of(first, second));

        var initialized = new StudentParticipation();
        initialized.setExercise(first);
        initialized.setInitializationState(InitializationState.INITIALIZED);
        var failure = new IllegalStateException("Second exercise failed");
        when(participationService.startPracticeExamExercise(first, student, 5L, List.of())).thenReturn(initialized);
        when(participationService.startPracticeExamExercise(second, student, 5L, List.of())).thenThrow(failure);

        try {
            assertThatThrownBy(() -> studentExamService.setUpPracticeExamExerciseParticipationsAndSubmissions(attempt)).isSameAs(failure);
            verify(studentExamRepository).appendPracticeParticipations(5L, List.of(initialized));
            if (mode == ExamMode.PRACTICE) {
                var remaining = new StudentParticipation();
                remaining.setExercise(second);
                remaining.setInitializationState(InitializationState.INITIALIZED);
                when(studentParticipationRepository.findPracticeExamAttempts(List.of(3L, 4L), 2L))
                        .thenReturn(List.of(new PracticeExamAttemptDTO(3L, 10L, 0, 5L, InitializationState.INITIALIZED)));
                when(studentParticipationRepository.findInitializedExerciseIdsForAttempt(5L, InitializationState.statesThatCompleted(InitializationState.INITIALIZED),
                        List.of(10L))).thenReturn(Set.of(3L));
                org.mockito.Mockito.doReturn(remaining).when(participationService).startPracticeExamExercise(second, student, 5L, List.of());
                studentExamService.setUpPracticeExamExerciseParticipationsAndSubmissions(attempt);
                verify(participationService).startPracticeExamExercise(first, student, 5L, List.of());
                verify(studentExamRepository).appendPracticeParticipations(5L, List.of(remaining));
            }
        }
        finally {
            SecurityContextHolder.clearContext();
        }
    }
}
