package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;

/** Sort on the submission deadline, or the assessment deadline when there is no submission deadline. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExercisePeerMetadataDTO(long id, String title, ExerciseType type, ZonedDateTime releaseDate, ZonedDateTime deadline, IncludedInOverallScore includedInOverallScore) {

    public ExercisePeerMetadataDTO(long id, String title, Class<? extends Exercise> type, ZonedDateTime releaseDate, ZonedDateTime deadline,
            IncludedInOverallScore includedInOverallScore) {
        this(id, title, ExerciseType.getExerciseTypeFromClass(type), releaseDate, deadline, includedInOverallScore);
    }
}
