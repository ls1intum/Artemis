package de.tum.cit.aet.artemis.atlas.dto;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.atlas.dto.CompetencyLearningObjectsDTO.RecommendableExerciseDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyLearningObjectsDTO.RecommendableUnitDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationObjectDTO.LearningObjectType;

/**
 * A competency in the learning path of one user with everything that decides when it is recommended.
 * Competencies are compared by id, so that the order of competencies in a set does not depend on the progress of the user.
 *
 * @param prerequisite         whether the competency is a prerequisite of the course
 * @param earliestDueDate      the earliest due date of the competency and its learning objects
 * @param progressModifiedDate when the progress of the user last changed, or null if there is none yet
 * @param learningObjects      the released learning objects with the progress of the user
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record RecommendableCompetencyDTO(String title, @Nullable ZonedDateTime softDueDate, boolean prerequisite, @Nullable ZonedDateTime earliestDueDate,
        @Nullable Instant progressModifiedDate, CompetencyLearningObjectsDTO learningObjects) {

    /**
     * @param competency the competency with the progress of the user
     * @param units      the released lecture units of the competency
     * @param watched    the units for which the entire recording was played
     * @param exercises  the released exercises of the competency
     * @return the competency with its learning objects
     */
    public static RecommendableCompetencyDTO of(LearningPathCompetencyRowDTO competency, List<LearningPathUnitRowDTO> units, Set<Long> watched,
            List<LearningPathExerciseRowDTO> exercises) {
        var dueDates = Stream.concat(units.stream().map(LearningPathUnitRowDTO::lectureEndDate), exercises.stream().map(LearningPathExerciseRowDTO::dueDate));
        var earliestDueDate = Stream.concat(Stream.of(competency.softDueDate()), dueDates).filter(Objects::nonNull).min(Comparator.naturalOrder()).orElse(null);
        var mastery = new CompetencyMasteryDTO(competency.id(), competency.courseId(), competency.masteryThreshold(), competency.accuracyOfScores(), competency.progress(),
                competency.confidence());
        var recommendableUnits = units.stream().map(unit -> new RecommendableUnitDTO(new LearningObjectDTO(unit.id(), LearningObjectType.LECTURE, unit.name(), true), unit.weight(),
                unit.completed() || watched.contains(unit.id()))).toList();
        var recommendableExercises = exercises.stream()
                .map(exercise -> new RecommendableExerciseDTO(new LearningObjectDTO(exercise.id(), LearningObjectType.EXERCISE, exercise.title(), true), exercise.weight(),
                        exercise.maxPoints(), exercise.difficulty(), exercise.includedInOverallScore(), exercise.assessmentType()))
                .toList();
        return new RecommendableCompetencyDTO(competency.title(), competency.softDueDate(), competency.prerequisite(), earliestDueDate, competency.progressModifiedDate(),
                new CompetencyLearningObjectsDTO(mastery, recommendableUnits, recommendableExercises));
    }

    public long id() {
        return mastery().competencyId();
    }

    public CompetencyMasteryDTO mastery() {
        return learningObjects.competency();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof RecommendableCompetencyDTO competency && id() == competency.id();
    }

    @Override
    public int hashCode() {
        return Long.hashCode(id());
    }
}
