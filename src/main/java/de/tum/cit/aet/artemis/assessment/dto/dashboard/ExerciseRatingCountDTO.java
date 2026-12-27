package de.tum.cit.aet.artemis.assessment.dto.dashboard;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Class used to hold tutor average rating and number of tutor ratings in an exercise
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseRatingCountDTO(long exerciseId, @Nullable Double averageRating, long numberOfRatings) {

}
