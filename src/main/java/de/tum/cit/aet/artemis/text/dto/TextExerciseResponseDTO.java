package de.tum.cit.aet.artemis.text.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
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
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Read DTO for a single {@link TextExercise}.
 * Dumb DTO: contains only scalars, enums, date/time values, and nested DTOs.
 * Lazy associations are guarded with {@link Hibernate#isInitialized(Object)} so uninitialized proxies map to {@code null}/empty.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TextExerciseResponseDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, String title, String shortName, String type, ExerciseType exerciseType,
        DifficultyLevel difficulty, ExerciseMode mode, Double maxPoints, Double bonusPoints, IncludedInOverallScore includedInOverallScore, ZonedDateTime releaseDate,
        ZonedDateTime startDate, ZonedDateTime dueDate, ZonedDateTime assessmentDueDate, ZonedDateTime exampleSolutionPublicationDate, AssessmentType assessmentType,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean secondCorrectionEnabled, Boolean presentationScoreEnabled, String problemStatement, String exampleSolution,
        String gradingInstructions, Set<String> categories, String channelName, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean allowComplaintsForAutomaticAssessments,
        @Nullable Boolean allowFeedbackRequests, Long courseId, Double courseAccuracyOfScores, CourseForQuizExerciseDTO course, Long exerciseGroupId, Long examId,
        ZonedDateTime examPublishResultsDate, TeamAssignmentConfigDTO teamAssignmentConfig, List<GradingCriterionDTO> gradingCriteria, Set<CompetencyLinkDTO> competencyLinks,
        PlagiarismDetectionConfigDTO plagiarismDetectionConfig, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean gradingInstructionFeedbackUsed,
        Set<ExampleSubmissionDTO> exampleSubmissions, Boolean teamMode, TextExerciseExamGroupDTO exerciseGroup, ExerciseVariantGroupReferenceDTO exerciseVariantGroup)
        implements Serializable, CourseManagementExerciseDTO {

    /**
     * Creates a {@link TextExerciseResponseDTO} from the given {@link TextExercise}, without the settings that are stored outside the exercise.
     *
     * @param exercise the text exercise to convert (may be {@code null})
     * @return the corresponding DTO, or {@code null} if the input was {@code null}
     */
    public static TextExerciseResponseDTO of(TextExercise exercise) {
        return of(exercise, ExerciseSettingsDTO.NONE);
    }

    /**
     * Creates a {@link TextExerciseResponseDTO} from the given {@link TextExercise} and its settings.
     *
     * @param exercise the text exercise to convert (may be {@code null})
     * @param settings its settings that are stored outside the exercise
     * @return the corresponding DTO, or {@code null} if the input was {@code null}
     */
    public static TextExerciseResponseDTO of(TextExercise exercise, ExerciseSettingsDTO settings) {
        return of(exercise, settings, null, false);
    }

    /**
     * Creates the response for the assessment editor, which offers feedback suggestions depending on the Athena settings of the course.
     *
     * @param exercise     the text exercise to convert
     * @param athenaConfig the Athena settings of the course the exercise belongs to, or {@code null} if the response does not report them
     * @return the corresponding DTO
     */
    public static TextExerciseResponseDTO ofForAssessment(TextExercise exercise, @Nullable CourseAthenaConfigDTO athenaConfig) {
        return of(exercise, ExerciseSettingsDTO.NONE, athenaConfig, false);
    }

    /**
     * Creates the response for the pages on which the exercise is managed, which also warn about changes of grading instructions that are already in use.
     *
     * @param exercise                       the text exercise to convert
     * @param settings                       its settings that are stored outside the exercise
     * @param gradingCriteria                its grading criteria
     * @param competencyLinks                its links to competencies
     * @param exampleSubmissions             its example submissions
     * @param gradingInstructionFeedbackUsed whether feedback already refers to one of its grading instructions
     * @return the corresponding DTO
     */
    public static TextExerciseResponseDTO ofForManagement(ExerciseDataDTO exercise, ExerciseSettingsDTO settings, List<GradingCriterionDTO> gradingCriteria,
            Set<CompetencyLinkDTO> competencyLinks, Set<ExampleSubmissionDTO> exampleSubmissions, boolean gradingInstructionFeedbackUsed) {
        return of(exercise, settings, null, gradingCriteria, competencyLinks, exampleSubmissions, gradingInstructionFeedbackUsed);
    }

    /**
     * Creates the record written into the exercise details file of an archive. It is the response record without the
     * ids of the plagiarism detection and the team assignment configuration and of the grading criteria: those are rows
     * of this instance, and a file read back elsewhere must not carry them.
     *
     * @param exercise the text exercise to export (may be {@code null})
     * @param settings its settings that are stored outside the exercise
     * @return the corresponding DTO, or {@code null} if the input was {@code null}
     */
    public static TextExerciseResponseDTO forExport(TextExercise exercise, ExerciseSettingsDTO settings) {
        return of(exercise, settings.withoutIds(), null, true);
    }

    private static TextExerciseResponseDTO of(TextExercise exercise, ExerciseSettingsDTO settings, @Nullable CourseAthenaConfigDTO athenaConfig, boolean forExport) {
        if (exercise == null) {
            return null;
        }

        List<GradingCriterionDTO> gradingCriterionDTOs = null;
        Set<GradingCriterion> criteria = exercise.getGradingCriteria();
        if (criteria != null && Hibernate.isInitialized(criteria)) {
            gradingCriterionDTOs = GradingCriterionDTO.ofAll(criteria);
            if (forExport) {
                gradingCriterionDTOs = gradingCriterionDTOs.stream().map(GradingCriterionDTO::withoutIds).toList();
            }
        }

        // Only populated where the example submissions were loaded; null/omitted elsewhere.
        Set<ExampleSubmissionDTO> exampleSubmissionDTOs = Hibernate.isInitialized(exercise.getExampleParticipations())
                ? exercise.getExampleParticipations().stream().map(ExampleSubmissionDTO::of).collect(Collectors.toSet())
                : null;

        return of(ExerciseDataDTO.of(exercise, athenaConfig), settings, athenaConfig, gradingCriterionDTOs, CompetencyLinkDTO.ofAllIfInitialized(exercise.getCompetencyLinks()),
                exampleSubmissionDTOs, false);
    }

    private static TextExerciseResponseDTO of(ExerciseDataDTO exercise, ExerciseSettingsDTO settings, @Nullable CourseAthenaConfigDTO athenaConfig,
            @Nullable List<GradingCriterionDTO> gradingCriteria, @Nullable Set<CompetencyLinkDTO> competencyLinks, @Nullable Set<ExampleSubmissionDTO> exampleSubmissions,
            boolean gradingInstructionFeedbackUsed) {
        ExerciseFieldsDTO fields = exercise.fields();
        var context = ExerciseResponseContextDTO.of(exercise, TextExerciseExamGroupDTO::of);
        // The exercise edit form renders its timeline as read-only "locked to group" pickers when the exercise belongs to a
        // variant group, so the group reference has to travel with the exercise.
        return new TextExerciseResponseDTO(fields.id(), fields.title(), fields.shortName(), fields.type().getValue(), fields.type(), fields.difficulty(), fields.mode(),
                fields.maxPoints(), fields.bonusPoints(), fields.includedInOverallScore(), fields.releaseDate(), fields.startDate(), fields.dueDate(), fields.assessmentDueDate(),
                fields.exampleSolutionPublicationDate(), fields.assessmentType(), fields.secondCorrectionEnabled(), fields.presentationScoreEnabled(), fields.problemStatement(),
                fields.exampleSolution(), fields.gradingInstructions(), exercise.categories(), settings.channelName(), fields.allowComplaintsForAutomaticAssessments(),
                athenaConfig == null ? null : athenaConfig.formativeFeedbackEnabled(), context.courseId(), context.courseAccuracyOfScores(), context.course(),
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
    public static TextExerciseResponseDTO of(ExerciseContextDTO exercise) {
        ExerciseRowDTO row = exercise.exercise();
        ExerciseSolutionRowDTO solution = exercise.solution();
        var context = ExerciseResponseContextDTO.of(exercise, TextExerciseExamGroupDTO::of);
        return new TextExerciseResponseDTO(row.id(), row.title(), row.shortName(), row.type(), row.exerciseType(), row.difficulty(), row.mode(), row.maxPoints(), row.bonusPoints(),
                row.includedInOverallScore(), row.releaseDate(), row.startDate(), row.dueDate(), row.assessmentDueDate(), row.exampleSolutionPublicationDate(),
                row.assessmentType(), row.secondCorrectionEnabled(), row.presentationScoreEnabled(), row.problemStatement(), solution.exampleSolution(),
                solution.gradingInstructions(), null, null, row.allowComplaintsForAutomaticAssessments(), null, context.courseId(), context.courseAccuracyOfScores(),
                context.course(), context.exerciseGroupId(), context.examId(), context.examPublishResultsDate(), null, null, null, null, false, null,
                row.mode() == ExerciseMode.TEAM, context.exerciseGroup(), null);
    }
}
