package de.tum.cit.aet.artemis.exam.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;

/**
 * An exercise group and the exercise references needed by the test exam solutions page.
 */
public record TestExamSolutionGroupDTO(long id, @Nullable String title, List<ExerciseReference> exercises) {

    /** An exercise reference used to select and open its solution. */
    public record ExerciseReference(long id, @Nullable String title, ExerciseType type) {
    }

    /** One row of the ordered solution index. An empty group has no exercise fields. */
    public record Row(long groupId, @Nullable String groupTitle, @Nullable Long exerciseId, @Nullable String exerciseTitle, @Nullable ExerciseType exerciseType) {
    }
}
