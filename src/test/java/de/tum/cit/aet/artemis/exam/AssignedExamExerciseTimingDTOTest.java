package de.tum.cit.aet.artemis.exam;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.exam.dto.AssignedExamExerciseTimingDTO;

class AssignedExamExerciseTimingDTOTest {

    private static final ZonedDateTime START = ZonedDateTime.parse("2026-01-01T09:00:00Z");

    @Test
    void workingTimeRunsUntilItsEndIncludingTheGracePeriod() {
        var oneHourWithGrace = new AssignedExamExerciseTimingDTO(1, 3600, START, 180);

        assertThat(oneHourWithGrace.isWorkingTimeRunning(START.plusMinutes(30))).isTrue();
        assertThat(oneHourWithGrace.isWorkingTimeRunning(START.plusSeconds(3780))).isTrue();
        assertThat(oneHourWithGrace.isWorkingTimeRunning(START.plusSeconds(3781))).isFalse();
    }

    @Test
    void anAttemptWithALongerWorkingTimeRunsLongerThanOneWithAShorterOne() {
        ZonedDateTime now = START.plusMinutes(90);

        assertThat(new AssignedExamExerciseTimingDTO(1, 2 * 3600, START, null).isWorkingTimeRunning(now)).isTrue();
        assertThat(new AssignedExamExerciseTimingDTO(1, 3600, START, null).isWorkingTimeRunning(now)).isFalse();
        assertThat(new AssignedExamExerciseTimingDTO(1, null, START, null).isWorkingTimeRunning(now)).isFalse();
    }
}
