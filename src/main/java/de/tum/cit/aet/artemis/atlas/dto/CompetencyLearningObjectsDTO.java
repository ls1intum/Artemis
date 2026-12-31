package de.tum.cit.aet.artemis.atlas.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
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
     * @param competency a competency with its course, its links, the progress of the user and the completions of its lecture units
     * @param user       the user of the learning path
     * @return the same information without the entities
     */
    public static CompetencyLearningObjectsDTO of(CourseCompetency competency, User user) {
        var lectureUnits = competency.getLectureUnitLinks().stream()
                .map(link -> new RecommendableUnitDTO(LearningObjectDTO.of(link.getLectureUnit()), link.getWeight(), link.getLectureUnit().isCompletedFor(user))).toList();
        var exercises = competency.getExerciseLinks().stream().map(link -> {
            var exercise = link.getExercise();
            return new RecommendableExerciseDTO(LearningObjectDTO.of(exercise), link.getWeight(), exercise.getMaxPoints(), exercise.getDifficulty(),
                    exercise.getIncludedInOverallScore(), exercise.getAssessmentType());
        }).toList();
        return new CompetencyLearningObjectsDTO(CompetencyMasteryDTO.of(competency), lectureUnits, exercises);
    }

    /**
     * @param competency   the competency with the progress of the user
     * @param lectureUnits the lecture units of the competency with the completion of the user
     * @param exercises    the exercises of the competency
     * @return the competency with its learning objects
     */
    public static CompetencyLearningObjectsDTO of(CompetencyMasteryDTO competency, List<LinkedLectureUnitDTO> lectureUnits, List<LinkedExerciseDTO> exercises) {
        return new CompetencyLearningObjectsDTO(competency,
                lectureUnits.stream()
                        .map(unit -> new RecommendableUnitDTO(new LearningObjectDTO(unit.id(), LearningObjectType.LECTURE, unit.name(), unit.isVisibleToStudents()), unit.weight(),
                                unit.completed()))
                        .toList(),
                exercises.stream()
                        .map(exercise -> new RecommendableExerciseDTO(
                                new LearningObjectDTO(exercise.id(), LearningObjectType.EXERCISE, exercise.title(), exercise.isVisibleToStudents()), exercise.weight(),
                                exercise.maxPoints(), exercise.difficulty(), exercise.includedInOverallScore(), exercise.assessmentType()))
                        .toList());
    }
}
