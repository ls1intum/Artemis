package de.tum.cit.aet.artemis.exercise.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.service.ArchivalReportEntry;
import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.ZipFileService;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDataDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseFieldsDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionExportOptionsDTO;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;

/**
 * Service for exporting Exercises with the student submissions.
 */
// We cannot remove the abstract as this breaks the Spring Dependency Injection because then Spring doesn't know which bean to inject
@Profile(PROFILE_CORE)
@Lazy
@Service
public abstract class ExerciseWithSubmissionsExportService extends ExerciseMaterialExportService {

    private final SubmissionExportService submissionExportService;

    protected ExerciseWithSubmissionsExportService(JsonMapper objectMapper, SubmissionExportService submissionExportService,
            TeamAssignmentConfigRepository teamAssignmentConfigRepository, PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository, FileService fileService,
            ZipFileService zipFileService) {
        super(objectMapper, teamAssignmentConfigRepository, plagiarismDetectionConfigRepository, fileService, zipFileService);
        this.submissionExportService = submissionExportService;
    }

    /**
     * Exports the exercise definition for download by an instructor: the problem statement with its embedded files and
     * the exercise details, in the same layout as in a course archive, but without any submissions.
     *
     * @param exercise the exercise to export
     * @param details  the content of the exercise details file, which also reports the given settings that are stored outside the exercise
     * @return the path to the zip file, which is deleted again after a few minutes
     * @throws IOException if the export is incomplete, for example because an embedded file is missing, or the zip file could not be created
     */
    public Path exportExerciseForDownload(ExerciseDataDTO exercise, Function<ExerciseSettingsDTO, Record> details) throws IOException {
        ExerciseFieldsDTO fields = exercise.fields();
        Path exportDir = fileService.createTemporaryDirectory(FilePathConverter.getTempFilePath(), "exercise-export-", 5);
        List<Path> pathsToBeZipped = new ArrayList<>();
        List<String> exportErrors = new ArrayList<>();
        exportProblemStatementAndEmbeddedFilesAndExerciseDetails(fields.id(), fields.title(), fields.mode(), fields.problemStatement(), details, exportErrors, exportDir,
                pathsToBeZipped);
        // An exercise without a problem statement has nothing to export there, which the archive reports but is complete for a download.
        // Any other error leaves out a part the import needs, so the instructor gets an error instead of a file that does not work.
        if (fields.problemStatement() != null && !exportErrors.isEmpty()) {
            throw new IOException(String.join(" ", exportErrors));
        }
        var timestamp = ZonedDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("yyyyMMdd-Hmss"));
        String zipFileName = exercise.courseOrExamCourse().shortName() + "-" + fields.title() + "-" + fields.id() + "-" + timestamp + ".zip";
        Path zipFilePath = exportDir.resolve(FileUtil.sanitizeFilename(zipFileName));
        zipFileService.createTemporaryZipFile(zipFilePath, pathsToBeZipped, 5);
        return zipFilePath;
    }

    /**
     * Exports the problem statement as markdown file and copies all embedded files to the export directory.
     *
     * @param exercise        the exercise that is exported
     * @param exportErrors    a list of errors that occurred during the export
     * @param exportDir       the directory where the content of the export is stored
     * @param pathsToBeZipped the paths that should be included in the zip file
     */
    private void exportProblemStatementAndEmbeddedFilesAndExerciseDetails(Exercise exercise, List<String> exportErrors, Path exportDir, List<Path> pathsToBeZipped)
            throws IOException {
        exportProblemStatementAndEmbeddedFilesAndExerciseDetails(exercise.getId(), exercise.getTitle(), exercise.getMode(), exercise.getProblemStatement(),
                settings -> exerciseDetailsForExport(exercise, settings), exportErrors, exportDir, pathsToBeZipped);
    }

    /**
     * Projects the exercise into the record written to the exercise details file. Each exercise type returns the same
     * record its REST endpoints return, so the exported JSON keeps the field names the import and the clients read.
     *
     * @param exercise the exercise that is exported
     * @param settings its team assignment and plagiarism detection settings, which are stored outside the exercise
     * @return the entity-free exercise details
     */
    protected abstract Record exerciseDetailsForExport(Exercise exercise, ExerciseSettingsDTO settings);

    protected Path exportExerciseWithSubmissions(Exercise exercise, SubmissionExportOptionsDTO optionsDTO, Path exportDir, List<String> exportErrors,
            List<ArchivalReportEntry> reportEntries) {
        List<Path> pathsToBeZipped = new ArrayList<>();
        try {
            exportProblemStatementAndEmbeddedFilesAndExerciseDetails(exercise, exportErrors, exportDir, pathsToBeZipped);
        }
        // Jackson 3 exceptions are unchecked and no longer extend IOException, so a serialization failure would
        // otherwise unwind past here and drop the whole exercise from the archive instead of adding one line
        // to exportErrors and carrying on.
        catch (IOException | JacksonException e) {
            exportErrors.add("Failed to export problem statement and embedded files and exercise details for exercise " + exercise.getId() + ": " + e.getMessage());

        }
        submissionExportService.exportStudentSubmissions(exercise.getId(), optionsDTO, false, exportDir, exportErrors, reportEntries);
        return exportDir;
    }

}
