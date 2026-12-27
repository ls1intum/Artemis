package de.tum.cit.aet.artemis.text.web;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggle;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.ResponseUtil;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exam.api.ExerciseGroupApi;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionExportOptionsDTO;
import de.tum.cit.aet.artemis.exercise.service.ExerciseImportService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseVersionService;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismDetectionConfigHelper;
import de.tum.cit.aet.artemis.text.config.TextEnabled;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.dto.ImportTextExerciseDTO;
import de.tum.cit.aet.artemis.text.dto.TextExerciseResponseDTO;
import de.tum.cit.aet.artemis.text.repository.TextExerciseRepository;
import de.tum.cit.aet.artemis.text.service.TextExerciseImportService;
import de.tum.cit.aet.artemis.text.service.TextExerciseWithSubmissionsExportService;
import de.tum.cit.aet.artemis.text.service.TextSubmissionExportService;

/**
 * REST controller for managing TextExercise.
 */
@Conditional(TextEnabled.class)
@Lazy
@FeatureUsage(UserFeature.TEXT_AUTHORING)
@RestController
@RequestMapping("api/text/")
public class TextExerciseExportImportResource {

    private static final Logger log = LoggerFactory.getLogger(TextExerciseExportImportResource.class);

    private static final String ENTITY_NAME = "textExercise";

    private final TextExerciseImportService textExerciseImportService;

    private final TextSubmissionExportService textSubmissionExportService;

    private final AuthorizationCheckService authCheckService;

    private final TextExerciseRepository textExerciseRepository;

    private final UserRepository userRepository;

    private final ExerciseVersionService exerciseVersionService;

    private final CourseRepository courseRepository;

    private final Optional<ExerciseGroupApi> exerciseGroupApi;

    private final TextExerciseWithSubmissionsExportService textExerciseWithSubmissionsExportService;

    public TextExerciseExportImportResource(TextExerciseRepository textExerciseRepository, UserRepository userRepository, AuthorizationCheckService authCheckService,
            TextExerciseImportService textExerciseImportService, TextSubmissionExportService textSubmissionExportService, ExerciseVersionService exerciseVersionService,
            CourseRepository courseRepository, Optional<ExerciseGroupApi> exerciseGroupApi, TextExerciseWithSubmissionsExportService textExerciseWithSubmissionsExportService) {
        this.textExerciseRepository = textExerciseRepository;
        this.userRepository = userRepository;
        this.authCheckService = authCheckService;
        this.textExerciseImportService = textExerciseImportService;
        this.textSubmissionExportService = textSubmissionExportService;
        this.exerciseVersionService = exerciseVersionService;
        this.courseRepository = courseRepository;
        this.exerciseGroupApi = exerciseGroupApi;
        this.textExerciseWithSubmissionsExportService = textExerciseWithSubmissionsExportService;
    }

    /**
     * POST /text-exercises/import: Imports an existing text exercise into an existing course
     * <p>
     * This will import the whole exercise except for the participations and dates. Referenced
     * entities will get cloned and assigned a new id.
     *
     * @param sourceExerciseId  The ID of the original exercise which should get imported
     * @param importExerciseDTO The new exercise containing values that should get overwritten in the
     *                              imported exercise, s.a. the title or difficulty
     * @return The imported exercise (200), a not found error (404) if the template does not exist,
     *         or a forbidden error (403) if the user is not at least an instructor in the target course.
     * @throws URISyntaxException When the URI of the response entity is invalid
     */
    @PostMapping("text-exercises/import")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<TextExerciseResponseDTO> importExercise(@RequestParam long sourceExerciseId, @RequestBody ImportTextExerciseDTO importExerciseDTO)
            throws URISyntaxException {
        // Build a transient entity from the dumb DTO, attaching managed Course/ExerciseGroup loaded by id.
        final TextExercise importedExercise = toExercise(importExerciseDTO);
        if (sourceExerciseId <= 0 || (importedExercise.getCourseViaExerciseGroupOrCourseMember() == null && importedExercise.getExerciseGroup() == null)) {
            log.debug("Either the courseId or exerciseGroupId must be set for an import");
            throw new BadRequestAlertException("Either the courseId or exerciseGroupId must be set for an import", ENTITY_NAME, "noCourseIdOrExerciseGroupId");
        }
        importedExercise.checkCourseAndExerciseGroupExclusivity(ENTITY_NAME);
        final var user = userRepository.getUserWithAuthorities();
        final var originalTextExercise = textExerciseRepository.findByIdWithExampleSubmissionsAndResultsElseThrow(sourceExerciseId);
        authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.EDITOR, importedExercise, user);
        authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.EDITOR, originalTextExercise, user);
        // validates general settings: points, dates
        importedExercise.validateGeneralSettings();
        PlagiarismDetectionConfigHelper.validatePlagiarismDetectionConfigOrThrow(importedExercise, ENTITY_NAME);

        final var newTextExercise = textExerciseImportService.importTextExercise(importedExercise, originalTextExercise);
        exerciseVersionService.createExerciseVersion(newTextExercise, user);
        return ResponseEntity.created(new URI("/api/text/text-exercises/" + newTextExercise.getId())).body(TextExerciseResponseDTO.of(newTextExercise));
    }

    /**
     * Builds a transient {@link TextExercise} from the import request DTO.
     * <p>
     * Only scalar/enum/date fields and nested config are set. The Course / ExerciseGroup referenced by id are loaded as
     * managed entities (so the subsequent role checks have access to the configured groups) and attached to the new
     * transient exercise. No entity graph from the request is persisted.
     *
     * @param dto the import payload
     * @return a transient TextExercise carrying the values to overwrite in the imported exercise
     */
    private TextExercise toExercise(ImportTextExerciseDTO dto) {
        if (dto == null) {
            throw new BadRequestAlertException("No text exercise was provided.", ENTITY_NAME, "isNull");
        }
        TextExercise exercise = new TextExercise();
        dto.applyImportSettingsTo(exercise);
        exercise.setExampleSolution(dto.exampleSolution());

        if (dto.teamAssignmentConfig() != null) {
            exercise.setTeamAssignmentConfig(dto.teamAssignmentConfig().toEntity());
        }
        if (dto.plagiarismDetectionConfig() != null) {
            exercise.setPlagiarismDetectionConfig(dto.plagiarismDetectionConfig().toEntity());
        }

        ExerciseImportService.applyImportReferences(dto, exercise, courseRepository, exerciseGroupApi, ENTITY_NAME);
        return exercise;
    }

    /**
     * POST /text-exercises/:exerciseId/export-submissions : sends exercise submissions as zip
     *
     * @param exerciseId              the id of the exercise to get the repos from
     * @param submissionExportOptions the options that should be used for the export
     * @return ResponseEntity with status
     */
    @PostMapping("text-exercises/{exerciseId}/export-submissions")
    @EnforceAtLeastInstructorInExercise
    @FeatureToggle(Feature.Exports)
    public ResponseEntity<Resource> exportSubmissions(@PathVariable long exerciseId, @RequestBody SubmissionExportOptionsDTO submissionExportOptions) {
        Path zipFilePath = textSubmissionExportService.exportStudentSubmissionsElseThrow(exerciseId, submissionExportOptions);
        return ResponseUtil.ok(zipFilePath);
    }

    /**
     * GET /text-exercises/:exerciseId/export : sends the exercise definition as zip, without any submissions
     *
     * @param exerciseId the id of the text exercise to export
     * @return ResponseEntity with the zip file containing the exercise details, the problem statement and its embedded files
     */
    @GetMapping("text-exercises/{exerciseId}/export")
    @EnforceAtLeastInstructorInExercise
    @FeatureToggle(Feature.Exports)
    public ResponseEntity<Resource> exportExercise(@PathVariable long exerciseId) {
        TextExercise textExercise = textExerciseRepository.findWithCompetenciesCategoriesAndGradingCriteriaByIdElseThrow(exerciseId);
        try {
            return ResponseUtil.ok(textExerciseWithSubmissionsExportService.exportExerciseForDownload(textExercise));
        }
        catch (IOException e) {
            log.error("Error while exporting text exercise with id {} for instructor", exerciseId, e);
            throw new InternalServerErrorException("Error while exporting text exercise with id " + exerciseId + " for instructor");
        }
    }
}
