package de.tum.cit.aet.artemis.quiz.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The entry of a user in the leaderboard of a course, with the fields of the user that the leaderboard shows.
 *
 * @param userId            the id of the user
 * @param login             the login of the user
 * @param firstName         the first name of the user
 * @param lastName          the last name of the user
 * @param imageUrl          the stored profile picture of the user
 * @param league            the league from 1 (best) to 5
 * @param score             the score that determines the rank
 * @param answeredCorrectly the number of correct answers
 * @param answeredWrong     the number of wrong answers
 * @param dueDate           when the next training is due
 * @param streak            the number of trainings in a row that were done on time
 * @param showInLeaderboard whether other users see the entry
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizTrainingLeaderboardRowDTO(long userId, String login, @Nullable String firstName, @Nullable String lastName, @Nullable String imageUrl, int league, int score,
        int answeredCorrectly, int answeredWrong, ZonedDateTime dueDate, int streak, boolean showInLeaderboard) {
}
