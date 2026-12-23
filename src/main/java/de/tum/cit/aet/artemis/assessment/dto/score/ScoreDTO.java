package de.tum.cit.aet.artemis.assessment.dto.score;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * DTO to send achieved points and achieved scores of a student to the client for courses / exam
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ScoreDTO(long studentId, String studentLogin, double pointsAchieved, double scoreAchieved, double regularPointsAchievable) {
}
