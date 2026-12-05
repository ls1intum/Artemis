package de.tum.cit.aet.artemis.localvc.config;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** The scheduler uses local calendar time for its window and elapsed time for the archive delay. */
@ConfigurationProperties("artemis.version-control.repository-archive")
public record RepositoryArchiveScheduleProperties(@DefaultValue("false") boolean dryRun, @DefaultValue("20") int pageSize, @DefaultValue("15d") Duration delay,
        @DefaultValue("02:00") LocalTime start, @DefaultValue("06:00") LocalTime end, @DefaultValue("UTC") ZoneId zone, Set<Long> courseIds) {

    public RepositoryArchiveScheduleProperties {
        if (pageSize < 1 || delay.isNegative() || start.equals(end)) {
            throw new IllegalArgumentException("Repository archiving requires a positive page size, nonnegative delay and distinct window boundaries");
        }
        courseIds = courseIds == null ? Set.of() : Set.copyOf(courseIds);
    }

    /** The opening date identifies a window across midnight, DST changes and restarts. */
    public @Nullable LocalDate windowAt(ZonedDateTime now) {
        LocalDate today = now.withZoneSameInstant(zone).toLocalDate();
        for (LocalDate day : new LocalDate[] { today, today.minusDays(1) }) {
            ZonedDateTime from = day.atTime(start).atZone(zone);
            LocalDate closingDay = end.isAfter(start) ? day : day.plusDays(1);
            ZonedDateTime until = closingDay.atTime(end).atZone(zone).withLaterOffsetAtOverlap();
            if (!now.isBefore(from) && now.isBefore(until)) {
                return day;
            }
        }
        return null;
    }
}
