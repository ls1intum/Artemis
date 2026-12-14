package de.tum.cit.aet.artemis.exam.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;

class StudentExamEndDateTest {

    private static final ZonedDateTime EXAM_START = ZonedDateTime.parse("2030-01-01T10:00:00Z");

    private static final ZonedDateTime STARTED = ZonedDateTime.parse("2030-02-01T08:00:00Z");

    @Test
    void practiceExamUsesStartedDateWithGracePeriod() {
        var end = StudentExam.individualEndDateWithGracePeriod(ExamMode.PRACTICE, null, EXAM_START, 30, STARTED, 3600);

        assertThat(end.toInstant()).isEqualTo(STARTED.plusSeconds(3630).toInstant());
    }

    @Test
    void practiceExamWithoutStartedDateHasNoEnd() {
        assertThat(StudentExam.individualEndDateWithGracePeriod(ExamMode.PRACTICE, null, EXAM_START, 30, null, 3600)).isNull();
    }

    @Test
    void realExamUsesExamStartDateAndTreatsMissingGracePeriodAsZero() {
        var end = StudentExam.individualEndDateWithGracePeriod(ExamMode.REAL, null, EXAM_START, null, null, 7200);

        assertThat(end.toInstant()).isEqualTo(EXAM_START.plusSeconds(7200).toInstant());
    }

    @Test
    void workingTimeAndGracePeriodAreAddedWithoutIntOverflow() {
        var end = StudentExam.individualEndDateWithGracePeriod(ExamMode.REAL, null, EXAM_START, Integer.MAX_VALUE, null, Integer.MAX_VALUE);

        assertThat(end.toInstant()).isEqualTo(EXAM_START.plusSeconds(2L * Integer.MAX_VALUE).toInstant());
    }

    @Test
    void supervisedSessionUsesExamStartDateAndPracticeAttemptsUseStartedDate() {
        var supervisedSessionEnd = EXAM_START.plusSeconds(3600);

        var supervised = StudentExam.individualEndDateWithGracePeriod(ExamMode.PRACTICE_WITH_SUPERVISED_SESSION, supervisedSessionEnd, EXAM_START, 30, EXAM_START.plusSeconds(60),
                3600);
        var practice = StudentExam.individualEndDateWithGracePeriod(ExamMode.PRACTICE_WITH_SUPERVISED_SESSION, supervisedSessionEnd, EXAM_START, 30,
                supervisedSessionEnd.plusSeconds(60), 3600);

        assertThat(supervised.toInstant()).isEqualTo(EXAM_START.plusSeconds(3630).toInstant());
        assertThat(practice.toInstant()).isEqualTo(supervisedSessionEnd.plusSeconds(60 + 3630).toInstant());
    }
}
