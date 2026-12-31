package de.tum.cit.aet.artemis.quiz.dto;

import java.time.ZonedDateTime;

import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.util.ServedFileUrl;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LeaderboardEntryDTO(int rank, int selectedLeague, long userId, @NotNull String userName, @Nullable String imageURL, int score, int answeredCorrectly,
        int answeredWrong, long totalQuestions, @NotNull ZonedDateTime dueDate, int streak) {

    /**
     * Creates the entry that is shown for a row of the leaderboard.
     *
     * @param row            the row of the leaderboard
     * @param rank           the rank of the user
     * @param league         the league of the shown leaderboard
     * @param totalQuestions the number of questions the course offers for the training
     * @return the entry
     */
    public static LeaderboardEntryDTO of(QuizTrainingLeaderboardRowDTO row, int rank, int league, long totalQuestions) {
        return new LeaderboardEntryDTO(rank, league, row.userId(), User.displayName(row.firstName(), row.lastName(), row.login()),
                ServedFileUrl.profilePicture(row.userId(), row.imageUrl()), row.score(), row.answeredCorrectly(), row.answeredWrong(), totalQuestions, row.dueDate(), row.streak());
    }
}
