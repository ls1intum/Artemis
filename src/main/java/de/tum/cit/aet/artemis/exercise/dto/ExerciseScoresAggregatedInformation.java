package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Summary of the latest eligible scores for one exercise.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseScoresAggregatedInformation(Long exerciseId, Double averageScoreAchieved, Double maxScoreAchieved, long count) {

}
