package de.tum.cit.aet.artemis.text.service;

import java.nio.file.Path;
import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.service.ArchivalReportEntry;
import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.ZipFileService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionExportOptionsDTO;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseWithSubmissionsExportService;
import de.tum.cit.aet.artemis.text.config.TextEnabled;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.dto.TextExerciseResponseDTO;

/**
 * Service for exporting Text Exercises with the student submissions.
 */

@Conditional(TextEnabled.class)
@Lazy
@Service
public class TextExerciseWithSubmissionsExportService extends ExerciseWithSubmissionsExportService {

    public TextExerciseWithSubmissionsExportService(TextSubmissionExportService textSubmissionExportService, JsonMapper objectMapper,
            TeamAssignmentConfigRepository teamAssignmentConfigRepository, PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository, FileService fileService,
            ZipFileService zipFileService) {
        super(objectMapper, textSubmissionExportService, teamAssignmentConfigRepository, plagiarismDetectionConfigRepository, fileService, zipFileService);
    }

    /**
     * Exports the text exercise with the student submissions.
     *
     * @param exercise      the exercise that is exported
     * @param optionsDTO    the options that are used for the export
     * @param exportDir     vthe directory where the content of the export is stored
     * @param exportErrors  a list of errors that occurred during the export
     * @param reportEntries report entries that are added during the export
     * @return the path to the exported text exercise
     */
    public Path exportTextExerciseWithSubmissions(TextExercise exercise, SubmissionExportOptionsDTO optionsDTO, Path exportDir, List<String> exportErrors,
            List<ArchivalReportEntry> reportEntries) {
        return exportExerciseWithSubmissions(exercise, optionsDTO, exportDir, exportErrors, reportEntries);
    }

    /**
     * {@inheritDoc}
     * <p>
     * The cast is safe: this service only exports text exercises.
     */
    @Override
    protected Record exerciseDetailsForExport(Exercise exercise, ExerciseSettingsDTO settings) {
        return TextExerciseResponseDTO.forExport((TextExercise) exercise, settings);
    }
}
