package de.tum.cit.aet.artemis.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.service.ExamDateService;

class StudentExamTimingTest {

    private final ZonedDateTime start = ZonedDateTime.parse("2026-09-10T10:00:00Z");

    @Test
    void supervisedSessionAndPracticeUseTheSameTimingInEntityAndProjection() {
        Exam exam = new Exam();
        exam.setExamMode(ExamMode.PRACTICE_WITH_SUPERVISED_SESSION);
        exam.setStartDate(start);
        exam.setWorkingTime(3600);
        exam.setGracePeriod(60);
        for (ZonedDateTime attemptStart : new ZonedDateTime[] { start.plusMinutes(10), start.plusHours(1), start.plusHours(2) }) {
            ZonedDateTime expectedEnd = attemptStart.isBefore(exam.getSupervisedSessionEndDate()) ? start.plusSeconds(4200) : attemptStart.plusSeconds(4200);
            assertThat(StudentExam.individualEndDate(exam, attemptStart, 4200)).isEqualTo(expectedEnd);
            assertThat(StudentExam.individualEndDate(exam.getExamMode(), exam.getSupervisedSessionEndDate(), start, attemptStart, 4200)).isEqualTo(expectedEnd);
            assertThat(StudentExam.individualEndDateWithGracePeriod(exam, attemptStart, 4200)).isEqualTo(expectedEnd.plusSeconds(60));
            assertThat(StudentExam.individualEndDateWithGracePeriod(exam.getExamMode(), exam.getSupervisedSessionEndDate(), start, 60, attemptStart, 4200))
                    .isEqualTo(expectedEnd.plusSeconds(60));
        }
    }

    @Test
    void unstartedPracticeExamHasNoIndividualEndDate() {
        assertThat(StudentExam.individualEndDate(ExamMode.PRACTICE, null, start, null, 3600)).isNull();
        assertThat(StudentExam.individualEndDateWithGracePeriod(ExamMode.PRACTICE, null, start, 60, null, 3600)).isNull();
    }

    @Test
    void realExamUsesScheduledStartEvenWhenStudentStartsLate() {
        assertThat(StudentExam.individualEndDate(ExamMode.REAL, null, start, start.plusMinutes(10), 3600)).isEqualTo(start.plusHours(1));
        assertThat(StudentExam.individualEndDateWithGracePeriod(ExamMode.REAL, null, start, null, start.plusMinutes(10), 3600)).isEqualTo(start.plusHours(1));
    }

    // 1350, 4500 and 5382 end exactly on half a second and are rounded up
    @ParameterizedTest
    @CsvSource({ "3600, 3600, 0, 3600", "4500, 3000, 0, 4500", "3600, 3600, 600, 4200", "3960, 3600, 600, 4620", "2700, 3600, -1800, 1350", "4500, 3000, 3, 4505",
            "5382, 7200, -1800, 4037", "1350, 3000, -2950, 23", "4499, 3000, 3, 4503", "3000, 3000, -3000, 0", "4500, 3000, -3000, 0", "0, 3000, 600, 0", "0, 0, 600, 600",
            "2485513, 3000, 2589000, 2147483232" })
    void workingTimeKeepsItsShareOfTheExamDuration(int workingTime, int examDuration, int change, int expectedWorkingTime) {
        assertThat(ExamDateService.projectWorkingTimeAfterDurationChange(workingTime, examDuration, change)).isEqualTo(expectedWorkingTime);
    }

    // the result exceeds an integer, or an extension has no share of an exam duration of zero
    @ParameterizedTest
    @CsvSource({ "2486000, 3000, 2589000", "2147483647, 1, 2147483646", "5, 0, 600" })
    void workingTimeThatCannotBeProjectedIsRejected(int workingTime, int examDuration, int change) {
        assertThatExceptionOfType(ArithmeticException.class).isThrownBy(() -> ExamDateService.projectWorkingTimeAfterDurationChange(workingTime, examDuration, change));
    }
}
