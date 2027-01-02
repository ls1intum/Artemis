package de.tum.cit.aet.artemis.atlas.dto;

import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationObjectDTO.LearningObjectType;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;

/**
 * A competency with the learning objects from which a learning path recommends the next ones to one user.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CompetencyLearningObjectsDTO(CompetencyMasteryDTO competency, List<RecommendableUnitDTO> lectureUnits, List<RecommendableExerciseDTO> exercises) {

    /**
     * @param weight    how much the lecture unit contributes to the competency
     * @param completed whether the user has completed the lecture unit
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record RecommendableUnitDTO(LearningObjectDTO learningObject, double weight, boolean completed) {
    }

    /**
     * @param weight how much the exercise contributes to the competency
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record RecommendableExerciseDTO(LearningObjectDTO learningObject, double weight, Double maxPoints, @Nullable DifficultyLevel difficulty,
            IncludedInOverallScore includedInOverallScore, @Nullable AssessmentType assessmentType) {

        public long id() {
            return learningObject.id();
        }
    }

    /**
     * @param competency   the competency with the progress of the user
     * @param lectureUnits the lecture units of the competency with the completion of the user
     * @param watched      the units for which the entire recording was played
     * @param exercises    the exercises of the competency
     * @return the competency with its learning objects
     */
    public static CompetencyLearningObjectsDTO of(CompetencyMasteryDTO competency, List<LinkedLectureUnitDTO> lectureUnits, Set<Long> watched, List<LinkedExerciseDTO> exercises) {
        return new CompetencyLearningObjectsDTO(competency,
                lectureUnits.stream()
                        .map(unit -> new RecommendableUnitDTO(new LearningObjectDTO(unit.id(), LearningObjectType.LECTURE, unit.name(), unit.isVisibleToStudents()), unit.weight(),
                                unit.completed() || watched.contains(unit.id())))
                        .toList(),
                exercises.stream()
                        .map(exercise -> new RecommendableExerciseDTO(
                                new LearningObjectDTO(exercise.id(), LearningObjectType.EXERCISE, exercise.title(), exercise.isVisibleToStudents()), exercise.weight(),
                                exercise.maxPoints(), exercise.difficulty(), exercise.includedInOverallScore(), exercise.assessmentType()))
                        .toList());
    }
}
