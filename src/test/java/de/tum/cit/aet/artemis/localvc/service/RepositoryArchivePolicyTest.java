package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.programming.dto.ArchiveExerciseDTO;
import de.tum.cit.aet.artemis.programming.dto.ArchiveParticipationDTO;

class RepositoryArchivePolicyTest {

    private static final ZonedDateTime NOW = ZonedDateTime.parse("2026-12-06T12:00:00Z");

    private static final Duration MARGIN = Duration.ofDays(30);

    private static final ZonedDateTime DUE = NOW.minusDays(100);

    private static final ZonedDateTime COURSE_END = NOW.minusDays(60);

    private static final ZonedDateTime EXAM_END = NOW.minusDays(45);

    private static ArchiveExerciseDTO courseExercise(ZonedDateTime dueDate, ZonedDateTime courseEnd) {
        return new ArchiveExerciseDTO(1, "KEY", dueDate, courseEnd, null, null);
    }

    private static ArchiveExerciseDTO examExercise(ExamMode mode) {
        return new ArchiveExerciseDTO(1, "KEY", null, COURSE_END, EXAM_END, mode);
    }

    private static ArchiveParticipationDTO graded(ZonedDateTime individualDueDate) {
        return new ArchiveParticipationDTO(1, "http://localhost/git/KEY/key-student.git", false, individualDueDate);
    }

    private static final ArchiveParticipationDTO PRACTICE = new ArchiveParticipationDTO(1, "http://localhost/git/KEY/key-practice-student.git", true, null);

    @Test
    void gradedRepositoryClosesWithItsIndividualDueDateThenTheExerciseDueDateThenTheCourseEnd() {
        var individual = NOW.minusDays(10);
        assertThat(RepositoryArchivePolicy.deadline(courseExercise(DUE, COURSE_END), graded(individual))).isEqualTo(individual);
        assertThat(RepositoryArchivePolicy.deadline(courseExercise(DUE, COURSE_END), graded(null))).isEqualTo(DUE);
        assertThat(RepositoryArchivePolicy.deadline(courseExercise(null, COURSE_END), graded(null))).isEqualTo(COURSE_END);
        assertThat(RepositoryArchivePolicy.deadline(courseExercise(null, null), graded(null))).isNull();
    }

    @Test
    void everythingWithoutAGradedStudentParticipationClosesWithTheCourseEnd() {
        var exercise = courseExercise(DUE, COURSE_END);
        // template, solution, tests and auxiliary repositories have no student participation
        assertThat(RepositoryArchivePolicy.deadline(exercise, null)).isEqualTo(COURSE_END);
        assertThat(RepositoryArchivePolicy.deadline(exercise, PRACTICE)).isEqualTo(COURSE_END);
        assertThat(RepositoryArchivePolicy.deadline(courseExercise(DUE, null), PRACTICE)).isNull();
    }

    @Test
    void examRepositoriesCloseWithTheExamOnlyForARealExam() {
        assertThat(RepositoryArchivePolicy.deadline(examExercise(ExamMode.REAL), graded(null))).isEqualTo(EXAM_END);
        assertThat(RepositoryArchivePolicy.deadline(examExercise(ExamMode.PRACTICE), graded(null))).isEqualTo(COURSE_END);
        assertThat(RepositoryArchivePolicy.deadline(examExercise(ExamMode.REAL), null)).isEqualTo(COURSE_END);
        assertThat(RepositoryArchivePolicy.deadline(examExercise(ExamMode.REAL), PRACTICE)).isEqualTo(COURSE_END);
    }

    @Test
    void aRepositoryIsEligibleOnlyAfterTheDeadlinePlusTheMargin() {
        var deadline = NOW.minus(MARGIN);
        assertThat(RepositoryArchivePolicy.isEligible(deadline, NOW, MARGIN)).isFalse();
        assertThat(RepositoryArchivePolicy.isEligible(deadline.minusSeconds(1), NOW, MARGIN)).isTrue();
        assertThat(RepositoryArchivePolicy.isEligible(NOW.minusDays(1), NOW, MARGIN)).isFalse();
        assertThat(RepositoryArchivePolicy.isEligible(NOW.plusDays(1), NOW, MARGIN)).isFalse();
    }

    @Test
    void aRepositoryWithoutADeadlineIsNeverEligible() {
        assertThat(RepositoryArchivePolicy.isEligible(null, NOW, MARGIN)).isFalse();
    }

    @Test
    void anIndividualDueDateBeyondTheCourseEndKeepsTheRepositoryLiveUntilItPassed() {
        var individual = NOW.minusDays(5);
        var deadline = RepositoryArchivePolicy.deadline(courseExercise(DUE, COURSE_END), graded(individual));
        assertThat(RepositoryArchivePolicy.isEligible(deadline, NOW, MARGIN)).isFalse();
        assertThat(RepositoryArchivePolicy.isEligible(RepositoryArchivePolicy.deadline(courseExercise(DUE, COURSE_END), graded(null)), NOW, MARGIN)).isTrue();
    }

    @Test
    void aRepositoryFolderKeepsEveryPartOfItsName() {
        // LocalVCRepositoryUri drops the ".git" inside this login, which would hide the student and with it the individual due date
        var dotted = new ArchiveParticipationDTO(2, "http://localhost/git/KEY/key-alice.gitlab.git", false, NOW.plusDays(5));
        var plain = graded(null);

        var students = RepositoryArchivePolicy.studentsByRepositoryFolder(List.of(dotted, plain));

        assertThat(students).containsOnlyKeys("key-alice.gitlab.git", "key-student.git");
        assertThat(RepositoryArchivePolicy.deadline(courseExercise(DUE, COURSE_END), students.get("key-alice.gitlab.git"))).isEqualTo(NOW.plusDays(5));
    }
}
