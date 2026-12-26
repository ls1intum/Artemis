package de.tum.cit.aet.artemis.tutorialgroup.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.OptionalDouble;

import org.jspecify.annotations.Nullable;

/**
 * The one definition of a tutorial group's average attendance.
 * <p>
 * The overview list and the detail page of a tutorial group both show it, so both compute it here. The average only
 * considers the last {@value #NUMBER_OF_SESSIONS} sessions that took place (they ended and were not cancelled) and for
 * which an attendance was entered. Sessions without attendance are skipped before the last ones are chosen, so a
 * session that was never evaluated does not push an older one out. The average is not rounded: rounding happens once,
 * on the percentage.
 */
public final class TutorialGroupAttendance {

    /**
     * The number of most recent sessions with an attendance that the average is built from.
     */
    public static final int NUMBER_OF_SESSIONS = 3;

    private static final int PERCENTAGE_SCALE = 100;

    private TutorialGroupAttendance() {
        // utility class
    }

    /**
     * The properties of a session that decide whether it counts towards the average attendance.
     *
     * @param start           the start of the session, used to find the most recent sessions
     * @param end             the end of the session, a session that has not ended yet did not take place
     * @param cancelled       whether the session was cancelled, for example by a free period
     * @param attendanceCount the attendance entered for the session, or {@code null} if none was entered
     */
    public record SessionAttendance(ZonedDateTime start, ZonedDateTime end, boolean cancelled, @Nullable Integer attendanceCount) {
    }

    /**
     * Computes the average attendance of the last {@value #NUMBER_OF_SESSIONS} sessions that took place and have an attendance.
     *
     * @param sessions the sessions of one tutorial group, in any order
     * @param now      the point in time that separates sessions that took place from future ones
     * @return the average number of attendees, or {@code null} if no session qualifies
     */
    @Nullable
    public static Double averageAttendance(Collection<SessionAttendance> sessions, ZonedDateTime now) {
        OptionalDouble average = sessions.stream().filter(session -> session.end().isBefore(now)).filter(session -> !session.cancelled())
                .filter(session -> session.attendanceCount() != null).sorted(Comparator.comparing(SessionAttendance::start).reversed()).limit(NUMBER_OF_SESSIONS)
                .mapToInt(SessionAttendance::attendanceCount).average();
        return average.isPresent() ? average.getAsDouble() : null;
    }

    /**
     * Expresses an average attendance as a percentage of the capacity of the tutorial group.
     *
     * @param averageAttendance the average number of attendees, see {@link #averageAttendance}
     * @param capacity          the capacity of the tutorial group
     * @return the percentage rounded to a whole number, or {@code null} if the average is unknown or the group has no usable capacity
     */
    @Nullable
    public static Integer percentage(@Nullable Double averageAttendance, @Nullable Integer capacity) {
        if (averageAttendance == null || capacity == null || capacity <= 0) {
            return null;
        }
        // Decimal arithmetic with one rounding at the end: dividing doubles first would turn 14.5 of 100 into 14.499999999999998 and round it down
        return BigDecimal.valueOf(averageAttendance).multiply(BigDecimal.valueOf(PERCENTAGE_SCALE)).divide(BigDecimal.valueOf(capacity), 0, RoundingMode.HALF_UP).intValueExact();
    }
}
