package de.tum.cit.aet.artemis.admin.service.export;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.lecture.api.LectureUnitRepositoryApi;

/** Exports the requesting learner's private recording summaries, including the times represented by the stored coverage. */
@Service
@Lazy
@Profile(PROFILE_CORE)
public class DataExportLectureProgressService {

    private final Optional<LectureUnitRepositoryApi> lectureApi;

    public DataExportLectureProgressService(Optional<LectureUnitRepositoryApi> lectureApi) {
        this.lectureApi = lectureApi;
    }

    /**
     * Omit the file when lectures are disabled or there is no history.
     *
     * @param userId    the user whose data is being exported
     * @param directory the export directory
     * @throws IOException if the file cannot be written
     */
    public void createLectureProgressExport(long userId, Path directory) throws IOException {
        if (lectureApi.isEmpty()) {
            return;
        }
        var rows = lectureApi.get().findPlaybackForExport(userId);
        if (rows.isEmpty()) {
            return;
        }
        var format = CSVFormat.DEFAULT.builder()
                .setHeader("lecture_unit_id", "media_revision", "position_seconds", "duration_seconds", "version", "watched_seconds", "watched_ranges_seconds", "updated_at").get();
        try (var printer = new CSVPrinter(Files.newBufferedWriter(directory.resolve("lecture_unit_progress.csv")), format)) {
            for (var row : rows) {
                printer.printRecord(row.unitId(), row.mediaRevision(), row.position(), row.duration(), row.version(), row.summary().watchedSeconds(), row.playedRanges(),
                        row.updatedAt());
            }
        }
    }
}
