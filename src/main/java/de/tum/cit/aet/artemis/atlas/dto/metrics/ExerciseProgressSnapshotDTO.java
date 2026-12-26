package de.tum.cit.aet.artemis.atlas.dto.metrics;

import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;

/**
 * Inputs to mastery that can change without a new result. Capture these before an exercise update
 * mutates managed links in place. Editing a title or a problem statement needs no recalculation.
 *
 * @param maxPoints           maximum exercise points
 * @param difficulty          difficulty used by the confidence heuristic
 * @param assessmentsReleased whether manual assessments were visible before the edit
 * @param weights             original link weights by competency ID
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseProgressSnapshotDTO(Double maxPoints, DifficultyLevel difficulty, boolean assessmentsReleased, Map<Long, Double> weights) {

    public static ExerciseProgressSnapshotDTO of(Exercise exercise) {
        return new ExerciseProgressSnapshotDTO(exercise.getMaxPoints(), exercise.getDifficulty(), assessmentsReleased(exercise),
                exercise.getCompetencyLinks().stream().collect(Collectors.toUnmodifiableMap(link -> link.getCompetency().getId(), CompetencyExerciseLink::getWeight)));
    }

    private static boolean assessmentsReleased(Exercise exercise) {
        var deadline = exercise.getAssessmentDueDate();
        return deadline == null || deadline.isBefore(ZonedDateTime.now());
    }

    /**
     * @param updated saved exercise
     * @return retained links whose mastery inputs changed
     */
    public Set<Long> changedLinks(Exercise updated) {
        // Publication already refreshes progress. Postponing a published assessment has no publication event.
        boolean postponed = assessmentsReleased && !assessmentsReleased(updated);
        boolean exerciseChanged = postponed || !Objects.equals(maxPoints, updated.getMaxPoints()) || difficulty != updated.getDifficulty();
        return updated.getCompetencyLinks().stream().filter(link -> {
            Double weight = weights.get(link.getCompetency().getId());
            return weight != null && (exerciseChanged || weight != link.getWeight());
        }).map(link -> link.getCompetency().getId()).collect(Collectors.toSet());
    }
}
