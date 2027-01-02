package de.tum.cit.aet.artemis.atlas.learningpath.util;

import java.util.List;

import de.tum.cit.aet.artemis.atlas.domain.LearningObject;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyProgress;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.domain.competency.Prerequisite;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyLearningObjectsDTO.RecommendableExerciseDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningObjectDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathCompetencyRowDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathExerciseRowDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationObjectDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationObjectDTO.LearningObjectType;
import de.tum.cit.aet.artemis.atlas.dto.RecommendableCompetencyDTO;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;

/**
 * Builds the values that a learning path reads from the database out of the entities that a test created.
 */
public final class LearningObjectFactory {

    private LearningObjectFactory() {
    }

    public static LearningObjectDTO learningObject(LearningObject learningObject) {
        return switch (learningObject) {
            case Exercise exercise -> new LearningObjectDTO(exercise.getId(), LearningObjectType.EXERCISE, exercise.getTitle(), exercise.isVisibleToStudents());
            case LectureUnit unit -> new LearningObjectDTO(unit.getId(), LearningObjectType.LECTURE, unit.getName(), unit.isVisibleToStudents());
            default -> throw new IllegalArgumentException("Learning object must be either LectureUnit or Exercise");
        };
    }

    public static LearningPathNavigationObjectDTO navigationObject(LearningObject learningObject, boolean repeatedTest, boolean completed, long competencyId) {
        return LearningPathNavigationObjectDTO.of(learningObject(learningObject), repeatedTest, completed, competencyId);
    }

    public static RecommendableExerciseDTO recommendableExercise(Exercise exercise) {
        return new RecommendableExerciseDTO(learningObject(exercise), 1, exercise.getMaxPoints(), exercise.getDifficulty(), exercise.getIncludedInOverallScore(),
                exercise.getAssessmentType());
    }

    /**
     * @param competency the competency with its course, its exercises and the progress of one user
     * @return the competency as it is read for the learning path of that user
     */
    public static RecommendableCompetencyDTO recommendableCompetency(CourseCompetency competency) {
        var progress = competency.getUserProgress().stream().findFirst();
        var course = competency.getCourse();
        var row = new LearningPathCompetencyRowDTO(competency.getId(), competency.getTitle(), competency.getSoftDueDate(), competency instanceof Prerequisite, course.getId(),
                competency.getMasteryThreshold(), course.getAccuracyOfScores(), progress.map(CompetencyProgress::getProgress).orElse(null),
                progress.map(CompetencyProgress::getConfidence).orElse(null), progress.map(CompetencyProgress::getLastModifiedDate).orElse(null));
        var exercises = competency.getExerciseLinks().stream().map(link -> {
            var exercise = link.getExercise();
            return new LearningPathExerciseRowDTO(competency.getId(), link.getWeight(), exercise.getId(), exercise.getTitle(), exercise.getReleaseDate(), exercise.getDueDate(),
                    exercise.isExamExercise(), exercise.getMaxPoints(), exercise.getDifficulty(), exercise.getIncludedInOverallScore(), exercise.getAssessmentType());
        }).toList();
        return RecommendableCompetencyDTO.of(row, List.of(), java.util.Set.of(), exercises);
    }
}
