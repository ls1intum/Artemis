package de.tum.cit.aet.artemis.text.dto;

import java.io.Serializable;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.hibernate.Hibernate;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.course.dto.CourseForQuizExerciseDTO;
import de.tum.cit.aet.artemis.course.dto.CourseManagementExerciseDTO;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseResponseContextDTO;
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
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean allowFeedbackRequests, Long courseId, Double courseAccuracyOfScores, CourseForQuizExerciseDTO course,
        Long exerciseGroupId, Long examId, ZonedDateTime examPublishResultsDate, TeamAssignmentConfigDTO teamAssignmentConfig, List<GradingCriterionDTO> gradingCriteria,
        Set<CompetencyLinkDTO> competencyLinks, PlagiarismDetectionConfigDTO plagiarismDetectionConfig,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean gradingInstructionFeedbackUsed, Set<ExampleSubmissionDTO> exampleSubmissions, Boolean teamMode,
        TextExerciseExamGroupDTO exerciseGroup, ExerciseVariantGroupReferenceDTO exerciseVariantGroup) implements Serializable, CourseManagementExerciseDTO {

    /**
     * Creates a {@link TextExerciseResponseDTO} from the given {@link TextExercise}.
     *
     * @param exercise the text exercise to convert (may be {@code null})
     * @return the corresponding DTO, or {@code null} if the input was {@code null}
     */
    public static TextExerciseResponseDTO of(TextExercise exercise) {
        return of(exercise, false, false);
    }

    /**
     * Creates the response for the pages on which the exercise is managed, which also warn about changes of grading instructions that are already in use.
     *
     * @param exercise                       the text exercise to convert
     * @param gradingInstructionFeedbackUsed whether feedback already refers to one of its grading instructions
     * @return the corresponding DTO
     */
    public static TextExerciseResponseDTO ofForManagement(TextExercise exercise, boolean gradingInstructionFeedbackUsed) {
        return of(exercise, gradingInstructionFeedbackUsed, false);
    }

    /**
     * Creates the record written into the exercise details file of an archive. It is the response record without the
     * ids of the plagiarism detection and the team assignment configuration and of the grading criteria: those are rows
     * of this instance, and a file read back elsewhere must not carry them.
     *
     * @param exercise the text exercise to export (may be {@code null})
     * @return the corresponding DTO, or {@code null} if the input was {@code null}
     */
    public static TextExerciseResponseDTO forExport(TextExercise exercise) {
        return of(exercise, false, true);
    }

    private static TextExerciseResponseDTO of(TextExercise exercise, boolean gradingInstructionFeedbackUsed, boolean forExport) {
        if (exercise == null) {
            return null;
        }

        var context = ExerciseResponseContextDTO.of(exercise, TextExerciseExamGroupDTO::of);

        List<GradingCriterionDTO> gradingCriterionDTOs;
        Set<GradingCriterion> criteria = exercise.getGradingCriteria();
        if (criteria != null && Hibernate.isInitialized(criteria)) {
            gradingCriterionDTOs = GradingCriterionDTO.ofAll(criteria);
        }
        else {
            gradingCriterionDTOs = null;
        }

        Set<CompetencyLinkDTO> competencyLinkDTOs;
        Set<CompetencyExerciseLink> competencyLinks = exercise.getCompetencyLinks();
        if (competencyLinks != null && Hibernate.isInitialized(competencyLinks)) {
            competencyLinkDTOs = competencyLinks.isEmpty() ? Set.of() : competencyLinks.stream().map(CompetencyLinkDTO::of).collect(Collectors.toSet());
        }
        else {
            competencyLinkDTOs = null;
        }

        TeamAssignmentConfigDTO teamAssignmentConfigDTO = Hibernate.isInitialized(exercise.getTeamAssignmentConfig())
                ? TeamAssignmentConfigDTO.of(exercise.getTeamAssignmentConfig())
                : null;

        PlagiarismDetectionConfigDTO plagiarismDetectionConfigDTO = Hibernate.isInitialized(exercise.getPlagiarismDetectionConfig())
                ? PlagiarismDetectionConfigDTO.of(exercise.getPlagiarismDetectionConfig())
                : null;

        if (forExport) {
            teamAssignmentConfigDTO = teamAssignmentConfigDTO == null ? null : teamAssignmentConfigDTO.withoutId();
            plagiarismDetectionConfigDTO = plagiarismDetectionConfigDTO == null ? null : plagiarismDetectionConfigDTO.withoutId();
            gradingCriterionDTOs = gradingCriterionDTOs == null ? null : gradingCriterionDTOs.stream().map(GradingCriterionDTO::withoutIds).toList();
        }

        // Only populated on the single-exercise detail endpoint, which explicitly loads example submissions; null/omitted elsewhere.
        Set<ExampleSubmissionDTO> exampleSubmissionDTOs = Hibernate.isInitialized(exercise.getExampleParticipations())
                ? exercise.getExampleParticipations().stream().map(ExampleSubmissionDTO::of).collect(Collectors.toSet())
                : null;

        // The exercise edit form renders its timeline as read-only "locked to group" pickers when the exercise belongs to a
        // variant group, so the group reference has to travel with the exercise.
        ExerciseVariantGroupReferenceDTO exerciseVariantGroupDTO = ExerciseVariantGroupReferenceDTO.ofNullable(exercise.getExerciseVariantGroup());

        // categories is a LAZY @ElementCollection: never store the live Hibernate collection in the record. The
        // dev-profile LoggingAspect calls toString() on the DTO after the loading session closed, which throws
        // LazyInitializationException (500) for load paths that do not fetch categories, e.g. the text editor endpoint.
        Set<String> categories = exercise.getCategories() != null && Hibernate.isInitialized(exercise.getCategories()) ? Set.copyOf(exercise.getCategories()) : null;

        return new TextExerciseResponseDTO(exercise.getId(), exercise.getTitle(), exercise.getShortName(), exercise.getType(), exercise.getExerciseType(), exercise.getDifficulty(),
                exercise.getMode(), exercise.getMaxPoints(), exercise.getBonusPoints(), exercise.getIncludedInOverallScore(), exercise.getReleaseDate(), exercise.getStartDate(),
                exercise.getDueDate(), exercise.getAssessmentDueDate(), exercise.getExampleSolutionPublicationDate(), exercise.getAssessmentType(),
                exercise.getSecondCorrectionEnabled(), exercise.getPresentationScoreEnabled(), exercise.getProblemStatement(), exercise.getExampleSolution(),
                exercise.getGradingInstructions(), categories, exercise.getChannelName(), exercise.getAllowComplaintsForAutomaticAssessments(), exercise.getAllowFeedbackRequests(),
                context.courseId(), context.courseAccuracyOfScores(), context.course(), context.exerciseGroupId(), context.examId(), context.examPublishResultsDate(),
                teamAssignmentConfigDTO, gradingCriterionDTOs, competencyLinkDTOs, plagiarismDetectionConfigDTO, gradingInstructionFeedbackUsed, exampleSubmissionDTOs,
                exercise.getMode() == ExerciseMode.TEAM, context.exerciseGroup(), exerciseVariantGroupDTO);
    }
}
