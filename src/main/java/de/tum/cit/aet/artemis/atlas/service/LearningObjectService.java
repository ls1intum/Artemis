package de.tum.cit.aet.artemis.atlas.service;

import static de.tum.cit.aet.artemis.core.config.Constants.MIN_SCORE_GREEN;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.LearningObject;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyLearningObjectsDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyLearningObjectsDTO.RecommendableExerciseDTO;
import de.tum.cit.aet.artemis.core.util.RoundingUtil;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;

/**
 * Service implementation for interactions with learning objects.
 * <p>
 * The interface {@code LearningObject} is implemented by all {@code LectureUnit}s and {@code Exercise}s.
 *
 * @see LearningObject
 * @see LectureUnit
 * @see Exercise
 */
@Conditional(AtlasEnabled.class)
@Lazy
@Service
public class LearningObjectService {

    private final ResultRepository resultRepository;

    private final SubmissionRepository submissionRepository;

    public LearningObjectService(ResultRepository resultRepository, SubmissionRepository submissionRepository) {
        this.resultRepository = resultRepository;
        this.submissionRepository = submissionRepository;
    }

    /**
     * Checks if the user has completed the learning object.
     *
     * @param learningObject the lecture unit or exercise
     * @param user           the user for which to check the completion status
     * @return whether the user completed this lecture unit or exercise
     */
    public boolean isCompletedByUser(@NonNull LearningObject learningObject, @NonNull User user) {
        return switch (learningObject) {
            case LectureUnit lectureUnit -> lectureUnit.isCompletedFor(user);
            case Exercise exercise -> isCompletedByUser(exercise, user);
            default -> throw new IllegalArgumentException("Learning object must be either LectureUnit or Exercise");
        };
    }

    private boolean isCompletedByUser(Exercise exercise, User user) {
        Set<Long> exerciseIds = Set.of(exercise.getId());
        if (exercise.getAssessmentType() == AssessmentType.MANUAL) {
            return !submissionRepository.findSubmittedExerciseIds(exerciseIds, user.getId()).isEmpty();
        }
        return resultRepository.findLatestScoresForStudent(exerciseIds, user.getId(), false).stream().anyMatch(score -> score.score() >= MIN_SCORE_GREEN);
    }

    /** Completion and points for one learner across the exercises of a competency. */
    public record ExerciseProgress(Set<Long> completedIds, double points) {
    }

    /**
     * Load the latest scores once for both the recommendation and the navigation response.
     * Manual submissions count as completed even while awaiting assessment. All eligible scores contribute
     * to the points total, with the course precision applied to each exercise before summing.
     *
     * @param competency competency being recommended
     * @param user       learner on the path
     * @return the completed exercise IDs and the learner's current points
     */
    public ExerciseProgress getExerciseProgress(CompetencyLearningObjectsDTO competency, User user) {
        var exercises = competency.exercises().stream().collect(Collectors.toMap(RecommendableExerciseDTO::id, Function.identity()));
        if (exercises.isEmpty()) {
            return new ExerciseProgress(Set.of(), 0);
        }
        Set<Long> manualIds = exercises.values().stream().filter(exercise -> exercise.assessmentType() == AssessmentType.MANUAL).map(RecommendableExerciseDTO::id)
                .collect(Collectors.toSet());
        Set<Long> completed = new HashSet<>();
        if (!manualIds.isEmpty()) {
            completed.addAll(submissionRepository.findSubmittedExerciseIds(manualIds, user.getId()));
        }
        double points = 0;
        for (var score : resultRepository.findLatestScoresForStudent(exercises.keySet(), user.getId(), false)) {
            if (!manualIds.contains(score.exerciseId()) && score.score() >= MIN_SCORE_GREEN) {
                completed.add(score.exerciseId());
            }
            Double maxPoints = exercises.get(score.exerciseId()).maxPoints();
            if (maxPoints != null) {
                points += RoundingUtil.roundToNDecimalPlaces(score.score() * 0.01 * maxPoints, competency.competency().accuracyOfScores());
            }
        }
        return new ExerciseProgress(Set.copyOf(completed), points);
    }
}
