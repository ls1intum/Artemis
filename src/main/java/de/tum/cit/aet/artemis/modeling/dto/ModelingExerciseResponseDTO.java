package de.tum.cit.aet.artemis.modeling.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForQuizExerciseDTO;
import de.tum.cit.aet.artemis.course.dto.CourseManagementExerciseDTO;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseContextDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDataDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseFieldsDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseResponseContextDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSolutionRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseVariantGroupReferenceDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamAssignmentConfigDTO;
import de.tum.cit.aet.artemis.lecture.dto.CompetencyLinkDTO;
import de.tum.cit.aet.artemis.modeling.domain.DiagramType;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.util.ModelingDtoCollections;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Read DTO for a single {@link ModelingExercise}.
 * Dumb DTO: contains only scalars, enums, date/time values, and nested DTOs.
 * Lazy associations are guarded with {@link Hibernate#isInitialized(Object)} so uninitialized proxies map to {@code null}/empty.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ModelingExerciseResponseDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, String title, String shortName, String type, ExerciseType exerciseType,
        DifficultyLevel difficulty, ExerciseMode mode, Double maxPoints, Double bonusPoints, IncludedInOverallScore includedInOverallScore, ZonedDateTime releaseDate,
        ZonedDateTime startDate, ZonedDateTime dueDate, ZonedDateTime assessmentDueDate, ZonedDateTime exampleSolutionPublicationDate, AssessmentType assessmentType,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean secondCorrectionEnabled, Boolean presentationScoreEnabled, String problemStatement, DiagramType diagramType,
        String exampleSolutionModel, String exampleSolutionExplanation, String gradingInstructions, Set<String> categories, String channelName,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean allowComplaintsForAutomaticAssessments, Long courseId, Double courseAccuracyOfScores,
        CourseForQuizExerciseDTO course, Long exerciseGroupId, Long examId, ZonedDateTime examPublishResultsDate, TeamAssignmentConfigDTO teamAssignmentConfig,
        List<GradingCriterionDTO> gradingCriteria, Set<CompetencyLinkDTO> competencyLinks, PlagiarismDetectionConfigDTO plagiarismDetectionConfig,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean gradingInstructionFeedbackUsed, Set<ModelingExampleSubmissionDTO> exampleSubmissions, Boolean teamMode,
        ModelingExerciseExamGroupDTO exerciseGroup, ExerciseVariantGroupReferenceDTO exerciseVariantGroup) implements Serializable, CourseManagementExerciseDTO {

    /**
     * Creates a {@link ModelingExerciseResponseDTO} from the given {@link ModelingExercise}, without the settings that are stored outside the exercise.
     *
     * @param exercise the modeling exercise to convert (may be {@code null})
     * @return the corresponding DTO, or {@code null} if the input was {@code null}
     */
    public static ModelingExerciseResponseDTO of(ModelingExercise exercise) {
        return of(exercise, ExerciseSettingsDTO.NONE);
    }

    /**
     * Creates a {@link ModelingExerciseResponseDTO} from the given {@link ModelingExercise} and its settings.
     *
     * @param exercise the modeling exercise to convert (may be {@code null})
     * @param settings its settings that are stored outside the exercise
     * @return the corresponding DTO, or {@code null} if the input was {@code null}
     */
    public static ModelingExerciseResponseDTO of(ModelingExercise exercise, ExerciseSettingsDTO settings) {
        return of(exercise, settings, null, false);
    }

    /**
     * Creates the response for the assessment editor, which offers feedback suggestions depending on the Athena settings of the course.
     *
     * @param exercise     the modeling exercise to convert
     * @param athenaConfig the Athena settings of the course the exercise belongs to, or {@code null} if the response does not report them
     * @return the corresponding DTO
     */
    public static ModelingExerciseResponseDTO ofForAssessment(ModelingExercise exercise, @Nullable CourseAthenaConfigDTO athenaConfig) {
        return of(exercise, ExerciseSettingsDTO.NONE, athenaConfig, false);
    }

    /**
     * Creates the response for the pages on which the exercise is managed, which also warn about changes of grading instructions that are already in use.
     *
     * @param exercise                       the modeling exercise to convert
     * @param settings                       its settings that are stored outside the exercise
     * @param gradingCriteria                its grading criteria
     * @param competencyLinks                its links to competencies
     * @param exampleSubmissions             its example submissions
     * @param gradingInstructionFeedbackUsed whether feedback already refers to one of its grading instructions
     * @return the corresponding DTO
     */
    public static ModelingExerciseResponseDTO ofForManagement(ExerciseDataDTO exercise, ExerciseSettingsDTO settings, List<GradingCriterionDTO> gradingCriteria,
            Set<CompetencyLinkDTO> competencyLinks, Set<ModelingExampleSubmissionDTO> exampleSubmissions, boolean gradingInstructionFeedbackUsed) {
        return of(exercise, settings, gradingCriteria, competencyLinks, exampleSubmissions, gradingInstructionFeedbackUsed);
    }

    /**
     * Creates the record written into the exercise details file of an archive. It is the response record without the
     * ids of the plagiarism detection and the team assignment configuration and of the grading criteria: those are rows
     * of this instance, and a file read back elsewhere must not carry them.
     *
     * @param exercise the modeling exercise to export (may be {@code null})
     * @param settings its settings that are stored outside the exercise
     * @return the corresponding DTO, or {@code null} if the input was {@code null}
     */
    public static ModelingExerciseResponseDTO forExport(ModelingExercise exercise, ExerciseSettingsDTO settings) {
        return of(exercise, settings.withoutIds(), null, true);
    }

    /**
     * Creates the record written into the file of a single exported exercise, see {@link #forExport(ModelingExercise, ExerciseSettingsDTO)}.
     *
     * @param exercise        the modeling exercise to export
     * @param settings        its settings that are stored outside the exercise
     * @param gradingCriteria its grading criteria
     * @return the corresponding DTO
     */
    public static ModelingExerciseResponseDTO forExport(ExerciseDataDTO exercise, ExerciseSettingsDTO settings, List<GradingCriterionDTO> gradingCriteria) {
        return of(exercise.withoutExerciseVariantGroup(), settings.withoutIds(), gradingCriteria.stream().map(GradingCriterionDTO::withoutIds).toList(), null, null, false);
    }

    private static ModelingExerciseResponseDTO of(ModelingExercise exercise, ExerciseSettingsDTO settings, @Nullable CourseAthenaConfigDTO athenaConfig, boolean forExport) {
        if (exercise == null) {
            return null;
        }

        List<GradingCriterionDTO> gradingCriterionDTOs = exercise.getGradingCriteria() != null && Hibernate.isInitialized(exercise.getGradingCriteria())
                ? GradingCriterionDTO.ofAll(exercise.getGradingCriteria())
                : null;
        if (forExport && gradingCriterionDTOs != null) {
            gradingCriterionDTOs = gradingCriterionDTOs.stream().map(GradingCriterionDTO::withoutIds).toList();
        }

        // Only populated where the example submissions were loaded; null/omitted elsewhere.
        Set<ModelingExampleSubmissionDTO> exampleSubmissionDTOs = ModelingDtoCollections.setFromInitializedSet(exercise.getExampleParticipations(),
                ModelingExampleSubmissionDTO::of);

        return of(ExerciseDataDTO.of(exercise, athenaConfig), settings, gradingCriterionDTOs,
                ModelingDtoCollections.setFromInitializedSet(exercise.getCompetencyLinks(), CompetencyLinkDTO::of), exampleSubmissionDTOs, false);
    }

    private static ModelingExerciseResponseDTO of(ExerciseDataDTO exercise, ExerciseSettingsDTO settings, @Nullable List<GradingCriterionDTO> gradingCriteria,
            @Nullable Set<CompetencyLinkDTO> competencyLinks, @Nullable Set<ModelingExampleSubmissionDTO> exampleSubmissions, boolean gradingInstructionFeedbackUsed) {
        ExerciseFieldsDTO fields = exercise.fields();
        var context = ExerciseResponseContextDTO.of(exercise, ModelingExerciseExamGroupDTO::of);
        // The exercise edit form renders its timeline as read-only "locked to group" pickers when the exercise belongs to a
        // variant group, so the group reference has to travel with the exercise.
        return new ModelingExerciseResponseDTO(fields.id(), fields.title(), fields.shortName(), fields.type().getValue(), fields.type(), fields.difficulty(), fields.mode(),
                fields.maxPoints(), fields.bonusPoints(), fields.includedInOverallScore(), fields.releaseDate(), fields.startDate(), fields.dueDate(), fields.assessmentDueDate(),
                fields.exampleSolutionPublicationDate(), fields.assessmentType(), fields.secondCorrectionEnabled(), fields.presentationScoreEnabled(), fields.problemStatement(),
                fields.diagramType(), fields.exampleSolutionModel(), fields.exampleSolutionExplanation(), fields.gradingInstructions(), exercise.categories(),
                settings.channelName(), fields.allowComplaintsForAutomaticAssessments(), context.courseId(), context.courseAccuracyOfScores(), context.course(),
                context.exerciseGroupId(), context.examId(), context.examPublishResultsDate(), settings.teamAssignmentConfig(), gradingCriteria, competencyLinks,
                settings.plagiarismDetectionConfig(), gradingInstructionFeedbackUsed, exampleSubmissions, fields.isTeamMode(), context.exerciseGroup(),
                exercise.exerciseVariantGroup());
    }

    /**
     * Creates the response for the editors of students and staff from a projection. It leaves out the grading criteria and the settings that are stored outside the exercise.
     *
     * @param exercise the exercise as the viewer may see it
     * @return the corresponding DTO
     */
    public static ModelingExerciseResponseDTO of(ExerciseContextDTO exercise) {
        ExerciseRowDTO row = exercise.exercise();
        ExerciseSolutionRowDTO solution = exercise.solution();
        var context = ExerciseResponseContextDTO.of(exercise, ModelingExerciseExamGroupDTO::of);
        return new ModelingExerciseResponseDTO(row.id(), row.title(), row.shortName(), row.type(), row.exerciseType(), row.difficulty(), row.mode(), row.maxPoints(),
                row.bonusPoints(), row.includedInOverallScore(), row.releaseDate(), row.startDate(), row.dueDate(), row.assessmentDueDate(), row.exampleSolutionPublicationDate(),
                row.assessmentType(), row.secondCorrectionEnabled(), row.presentationScoreEnabled(), row.problemStatement(), row.diagramType(), solution.exampleSolutionModel(),
                solution.exampleSolutionExplanation(), solution.gradingInstructions(), null, null, row.allowComplaintsForAutomaticAssessments(), context.courseId(),
                context.courseAccuracyOfScores(), context.course(), context.exerciseGroupId(), context.examId(), context.examPublishResultsDate(), null, null, null, null, false,
                null, row.mode() == ExerciseMode.TEAM, context.exerciseGroup(), null);
    }
}
