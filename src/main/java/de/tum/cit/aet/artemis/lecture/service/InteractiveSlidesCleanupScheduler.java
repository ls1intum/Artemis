package de.tum.cit.aet.artemis.lecture.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_SCHEDULING;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.stream.Stream;

import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.repository.InteractiveSlidesRepository;

/**
 * Deletes the files of interactive slides that no row refers to anymore.
 * <p>
 * Removing or replacing slides, and deleting a unit, schedules the deletion of their files, but that schedule lives in memory only. Files are also left behind when a
 * lecture or a course is deleted, because the database removes the rows of its units without anyone being told, when two uploads replace each other at the same time, and
 * when the server restarts before a scheduled deletion ran. The files that belong to nothing are therefore found by comparing the directories with the rows: the current
 * version of a unit is always kept, and any other version is deleted once it is older than {@link #MINIMUM_AGE}, so that an upload that is still being unpacked or a
 * browser that is still loading the previous version is never cut off.
 */
@Conditional(LectureEnabled.class)
@Profile(PROFILE_SCHEDULING)
@Lazy
@Component
public class InteractiveSlidesCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(InteractiveSlidesCleanupScheduler.class);

    /**
     * How old the directory of a version has to be before it can be deleted. An upload is unpacked within minutes, so a version that is a day old and not the current one is
     * left behind.
     */
    static final Duration MINIMUM_AGE = Duration.ofDays(1);

    private final InteractiveSlidesRepository interactiveSlidesRepository;

    public InteractiveSlidesCleanupScheduler(InteractiveSlidesRepository interactiveSlidesRepository) {
        this.interactiveSlidesRepository = interactiveSlidesRepository;
    }

    /**
     * Deletes every version directory of interactive slides that is not the current version of its unit and that is older than {@link #MINIMUM_AGE}, and the directory of a
     * unit that has nothing left.
     */
    @Scheduled(initialDelayString = "PT10M", fixedDelayString = "PT24H")
    public void deleteFilesOfSlidesThatNoLongerExist() {
        deleteFilesOfSlidesThatNoLongerExist(Instant.now());
    }

    void deleteFilesOfSlidesThatNoLongerExist(Instant now) {
        Path root = FilePathConverter.getInteractiveSlidesFileSystemPath();
        if (!Files.isDirectory(root)) {
            return;
        }
        try (Stream<Path> unitDirectories = Files.list(root)) {
            unitDirectories.filter(Files::isDirectory).forEach(unitDirectory -> deleteOldVersionsOfUnit(unitDirectory, now));
        }
        catch (IOException e) {
            log.warn("Could not list the directory of the interactive slides: {}", e.getMessage());
        }
    }

    private void deleteOldVersionsOfUnit(Path unitDirectory, Instant now) {
        Long unitId = unitIdOf(unitDirectory);
        if (unitId == null) {
            // Not a directory of a unit, so not something this class created
            return;
        }
        Optional<String> currentVersion = interactiveSlidesRepository.findVersionByAttachmentVideoUnitId(unitId);
        try (Stream<Path> versionDirectories = Files.list(unitDirectory)) {
            versionDirectories.filter(Files::isDirectory).filter(directory -> currentVersion.map(version -> !version.equals(directory.getFileName().toString())).orElse(true))
                    .filter(directory -> isOlderThanMinimumAge(directory, now)).forEach(InteractiveSlidesCleanupScheduler::deleteDirectory);
            deleteIfEmpty(unitDirectory);
        }
        catch (IOException e) {
            log.warn("Could not clean up the interactive slides of unit {}: {}", unitId, e.getMessage());
        }
    }

    private static Long unitIdOf(Path unitDirectory) {
        try {
            return Long.valueOf(unitDirectory.getFileName().toString());
        }
        catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isOlderThanMinimumAge(Path directory, Instant now) {
        try {
            return Files.getLastModifiedTime(directory).toInstant().isBefore(now.minus(MINIMUM_AGE));
        }
        catch (IOException e) {
            return false;
        }
    }

    private static void deleteDirectory(Path directory) {
        try {
            FileUtils.deleteDirectory(directory.toFile());
            log.info("Deleted the files of interactive slides that no longer exist: {}", directory);
        }
        catch (IOException e) {
            log.warn("Could not delete {}: {}", directory, e.getMessage());
        }
    }

    private static void deleteIfEmpty(Path unitDirectory) throws IOException {
        try (Stream<Path> remaining = Files.list(unitDirectory)) {
            if (remaining.findAny().isEmpty()) {
                Files.deleteIfExists(unitDirectory);
            }
        }
    }
}
