package de.tum.cit.aet.artemis.admin.service.export;

import static de.tum.cit.aet.artemis.admin.service.export.DataExportExerciseCreationService.CSV_FILE_EXTENSION;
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

import de.tum.cit.aet.artemis.atlas.api.ScienceEventApi;
import de.tum.cit.aet.artemis.atlas.config.AtlasNotPresentException;

/**
 * A Service to create the science event export data for users.
 * This includes the timestamps for every lecture, lecture unit and exercise opened.
 * All science event data is exported into a single CSV file.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class DataExportScienceEventService {

    private final Optional<ScienceEventApi> scienceEventApi;

    public DataExportScienceEventService(Optional<ScienceEventApi> scienceEventApi) {
        this.scienceEventApi = scienceEventApi;
    }

    /**
     * Creates the science event data export containing timestamps for every lecture, lecture unit and exercise opened.
     *
     * @param login            the login of the user for which the science event data should be exported
     * @param workingDirectory the directory where the export file should be created
     * @throws IOException if the file cannot be created
     */
    public void createScienceEventExport(String login, Path workingDirectory) throws IOException {
        var api = scienceEventApi.orElseThrow(() -> new AtlasNotPresentException(ScienceEventApi.class));
        var scienceEvents = api.findAllForExportByIdentity(login);
        if (scienceEvents.isEmpty()) {
            return;
        }

        String[] header = { "timestamp", "event_type", "course_id", "resource_id" };
        CSVFormat csvFormat = CSVFormat.DEFAULT.builder().setHeader(header).get();

        try (final CSVPrinter printer = new CSVPrinter(Files.newBufferedWriter(workingDirectory.resolve("science_events" + CSV_FILE_EXTENSION)), csvFormat)) {
            for (var scienceEvent : scienceEvents) {
                printer.printRecord(scienceEvent.timestamp(), scienceEvent.type(), scienceEvent.courseId(), scienceEvent.resourceId());
            }
        }
    }
}
