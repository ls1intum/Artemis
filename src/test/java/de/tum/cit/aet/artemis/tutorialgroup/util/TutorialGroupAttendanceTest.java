package de.tum.cit.aet.artemis.tutorialgroup.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.tum.cit.aet.artemis.tutorialgroup.util.TutorialGroupAttendance.SessionAttendance;

class TutorialGroupAttendanceTest {

    private static final ZonedDateTime NOW = ZonedDateTime.parse("2026-12-01T12:00:00Z");

    /**
     * Counts days before {@link #NOW}: a positive offset is a session in the past, a negative one a session in the future.
     */
    private static SessionAttendance session(int daysAgo, boolean cancelled, Integer attendanceCount) {
        ZonedDateTime start = NOW.minusDays(daysAgo).minusHours(2);
        return new SessionAttendance(start, start.plusHours(1), cancelled, attendanceCount);
    }

    @Test
    void onlyTheLastThreeCompletedSessionsCount() {
        var sessions = List.of(session(28, false, 12), session(21, false, 1), session(14, false, 4), session(7, false, 5), session(1, false, 6));

        assertThat(TutorialGroupAttendance.averageAttendance(sessions, NOW)).isCloseTo(5.0, within(1e-9));
    }

    @Test
    void theOrderOfTheSessionsDoesNotMatter() {
        var sessions = List.of(session(1, false, 6), session(28, false, 12), session(14, false, 4), session(21, false, 1), session(7, false, 5));

        assertThat(TutorialGroupAttendance.averageAttendance(sessions, NOW)).isCloseTo(5.0, within(1e-9));
    }

    @Test
    void cancelledSessionsAreIgnoredEvenWithAttendance() {
        var sessions = List.of(session(21, false, 4), session(14, false, 6), session(7, true, 1));

        assertThat(TutorialGroupAttendance.averageAttendance(sessions, NOW)).isCloseTo(5.0, within(1e-9));
    }

    @Test
    void sessionsInTheFutureAreIgnoredEvenWithAttendance() {
        var sessions = List.of(session(14, false, 4), session(7, false, 6), session(-7, false, 12));

        assertThat(TutorialGroupAttendance.averageAttendance(sessions, NOW)).isCloseTo(5.0, within(1e-9));
    }

    @Test
    void sessionsWithoutAttendanceAreSkippedBeforeTheLastThreeAreChosen() {
        var sessions = List.of(session(28, false, 2), session(21, false, 4), session(14, false, 6), session(7, false, null), session(1, false, null));

        assertThat(TutorialGroupAttendance.averageAttendance(sessions, NOW)).isCloseTo(4.0, within(1e-9));
    }

    @Test
    void theAverageIsNotRoundedToAWholeNumber() {
        var sessions = List.of(session(14, false, 7), session(7, false, 8));

        assertThat(TutorialGroupAttendance.averageAttendance(sessions, NOW)).isCloseTo(7.5, within(1e-9));
    }

    @Test
    void thereIsNoAverageWithoutAQualifyingSession() {
        assertThat(TutorialGroupAttendance.averageAttendance(List.of(), NOW)).isNull();
        assertThat(TutorialGroupAttendance.averageAttendance(List.of(session(7, false, null), session(14, true, 5), session(-7, false, 5)), NOW)).isNull();
    }

    @ParameterizedTest
    @CsvSource({ "7.5, 12, 63", "7.4, 12, 62", "12.0, 12, 100", "0.5, 10, 5", "6.0, 8, 75", "14.5, 100, 15", "14.4, 100, 14", "0.29, 100, 0", "0.5, 100, 1" })
    void thePercentageIsTheAverageInRelationToTheCapacityRoundedOnce(double average, int capacity, int expected) {
        assertThat(TutorialGroupAttendance.percentage(average, capacity)).isEqualTo(expected);
    }

    @Test
    void thereIsNoPercentageWithoutAverageOrUsableCapacity() {
        assertThat(TutorialGroupAttendance.percentage(null, 12)).isNull();
        assertThat(TutorialGroupAttendance.percentage(5.0, null)).isNull();
        assertThat(TutorialGroupAttendance.percentage(5.0, 0)).isNull();
    }
}
