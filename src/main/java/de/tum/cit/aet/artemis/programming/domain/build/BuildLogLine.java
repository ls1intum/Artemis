package de.tum.cit.aet.artemis.programming.domain.build;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

/**
 * One line of the log of a failed build, as {@code FailedBuildLogService} stores and reads it.
 *
 * @param id            the position of the line in the stored log or the id of the {@link BuildLogEntry} it was read from, {@code null} for a line that was not read from a store
 * @param time          when the line was produced
 * @param log           the content of the line
 * @param containerName the build container that produced the line, {@code null} for a single-container build. Only course staff may see it.
 */
public record BuildLogLine(@Nullable Long id, @Nullable ZonedDateTime time, String log, @Nullable String containerName) {

    public BuildLogLine(@Nullable ZonedDateTime time, String log) {
        this(null, time, log, null);
    }
}
