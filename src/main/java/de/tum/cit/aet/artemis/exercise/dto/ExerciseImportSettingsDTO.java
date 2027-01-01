package de.tum.cit.aet.artemis.exercise.dto;

import java.util.Collection;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;

/** Scalar input shared by manual exercise imports, preserving defaults omitted by older clients. */
public interface ExerciseImportSettingsDTO extends ExerciseMetadataDTO, CompetencyLinksHolderDTO {

    Collection<GradingCriterionDTO> gradingCriteria();

    Long courseId();

    Long exerciseGroupId();

    Long id();

    String title();

    String shortName();

    String problemStatement();

    ExerciseMode mode();

    TeamAssignmentConfigDTO teamAssignmentConfig();

    PlagiarismDetectionConfigDTO plagiarismDetectionConfig();

    String gradingInstructions();

    java.time.ZonedDateTime exampleSolutionPublicationDate();

    /**
     * The requested settings that are stored outside the exercise, so they are passed on next to it.
     *
     * @return the requested settings
     */
    default ExerciseSettingsDTO settings() {
        return new ExerciseSettingsDTO(teamAssignmentConfig(), plagiarismDetectionConfig(), channelName());
    }

    /**
     * Applies the assessment type, the mode and the assessment switches to a new exercise. The request has no assessment type,
     * because these exercises are always assessed manually. The mode cannot change after the creation; an exercise keeps its
     * default mode if the client omits it.
     *
     * @param exercise transient exercise to initialize
     */
    default void applyCreationSettingsTo(Exercise exercise) {
        exercise.setAssessmentType(AssessmentType.MANUAL);
        if (mode() != null) {
            exercise.setMode(mode());
        }
        applyAssessmentFlagsTo(exercise);
    }

    /**
     * Initializes the common import fields without overwriting non-null entity defaults with absent values.
     *
     * @param exercise transient exercise to initialize
     */
    default void applyImportSettingsTo(Exercise exercise) {
        exercise.setId(id());
        exercise.setTitle(title());
        exercise.setShortName(shortName());
        exercise.setProblemStatement(problemStatement());
        exercise.setCategories(categories());
        exercise.setDifficulty(difficulty());
        exercise.setMaxPoints(maxPoints());
        exercise.setBonusPoints(bonusPoints());
        if (includedInOverallScore() != null) {
            exercise.setIncludedInOverallScore(includedInOverallScore());
        }
        applyCreationSettingsTo(exercise);
        exercise.setGradingInstructions(gradingInstructions());
        exercise.setReleaseDate(releaseDate());
        exercise.setStartDate(startDate());
        exercise.setDueDate(dueDate());
        exercise.setAssessmentDueDate(assessmentDueDate());
        exercise.setExampleSolutionPublicationDate(exampleSolutionPublicationDate());
    }
}
