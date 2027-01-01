package de.tum.cit.aet.artemis.quiz.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.quiz.domain.QuizTrainingLeaderboard;
import de.tum.cit.aet.artemis.quiz.dto.QuizTrainingLeaderboardRowDTO;

@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface QuizTrainingLeaderboardRepository extends ArtemisJpaRepository<QuizTrainingLeaderboard, Long> {

    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.quiz.dto.QuizTrainingLeaderboardRowDTO(user.id, user.login, user.firstName, user.lastName, user.imageUrl, qtl.league, qtl.score,
                qtl.answeredCorrectly, qtl.answeredWrong, qtl.dueDate, qtl.streak, qtl.showInLeaderboard)
            FROM QuizTrainingLeaderboard qtl
                JOIN qtl.user user
            WHERE qtl.league = :league AND qtl.course.id = :courseId AND qtl.showInLeaderboard = TRUE
            ORDER BY qtl.score DESC, user.id ASC
            """)
    List<QuizTrainingLeaderboardRowDTO> findVisibleRowsByLeagueAndCourseId(@Param("league") int league, @Param("courseId") long courseId);

    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.quiz.dto.QuizTrainingLeaderboardRowDTO(user.id, user.login, user.firstName, user.lastName, user.imageUrl, qtl.league, qtl.score,
                qtl.answeredCorrectly, qtl.answeredWrong, qtl.dueDate, qtl.streak, qtl.showInLeaderboard)
            FROM QuizTrainingLeaderboard qtl
                JOIN qtl.user user
            WHERE user.id = :userId AND qtl.course.id = :courseId
            """)
    Optional<QuizTrainingLeaderboardRowDTO> findRowByUserIdAndCourseId(@Param("userId") long userId, @Param("courseId") long courseId);

    /*
     * We use a custom query here to perform an atomic update of the leaderboard entry.
     * The leagues are determined based on the score after applying the scoreDelta.
     * Each league corresponds to a score range:
     * - Bronze (5): 0-49
     * - Silver (4): 50-149
     * - Gold (3): 150-299
     * - Diamond (2): 300-500
     * - Master (1): 500 and above
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE QuizTrainingLeaderboard qtl
            SET qtl.league =
                        CASE
                            WHEN (qtl.score + :scoreDelta) < 50 THEN 5
                            WHEN (qtl.score + :scoreDelta) >= 50 AND (qtl.score + :scoreDelta) < 150 THEN 4
                            WHEN (qtl.score + :scoreDelta) >= 150 AND (qtl.score + :scoreDelta) < 300 THEN 3
                            WHEN (qtl.score + :scoreDelta) >= 300 AND (qtl.score + :scoreDelta)< 500 THEN 2
                            ELSE 1
                        END,
                   qtl.score = qtl.score + :scoreDelta,
                   qtl.answeredCorrectly = qtl.answeredCorrectly + :correctAnswers,
                   qtl.answeredWrong = qtl.answeredWrong + :wrongAnswers,
                   qtl.dueDate = :dueDate
            WHERE qtl.user.id = :userId AND qtl.course.id = :courseId
            """)
    int updateLeaderboardEntry(@Param("userId") long userId, @Param("courseId") long courseId, @Param("scoreDelta") int scoreDelta, @Param("correctAnswers") int correctAnswers,
            @Param("wrongAnswers") int wrongAnswers, @Param("dueDate") ZonedDateTime dueDate);

    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE QuizTrainingLeaderboard qtl
            SET qtl.showInLeaderboard = :showInLeaderboard
            WHERE qtl.user.id = :userId
            """)
    int updateShowInLeaderboard(@Param("userId") long userId, @Param("showInLeaderboard") boolean showInLeaderboard);

    @Query("""
            SELECT DISTINCT qtl.showInLeaderboard
            FROM QuizTrainingLeaderboard qtl
            WHERE qtl.user.id = :userId
            """)
    Optional<Boolean> getShowInLeaderboard(@Param("userId") long userId);

    Optional<QuizTrainingLeaderboard> findFirstByUser_Id(long userId);

    /**
     * Finds the courses of a user that offer the quiz training, i.e. that have a quiz question whose exercise is past its due date, but in which the user
     * has no leaderboard entry yet.
     *
     * @param userId the id of the user
     * @param now    the current time
     * @return the ids of the courses
     */
    @Query("""
            SELECT DISTINCT ucr.course.id
            FROM UserCourseRole ucr
            WHERE ucr.user.id = :userId
                AND EXISTS (
                    SELECT q.id
                    FROM QuizQuestion q
                    WHERE q.exercise.course.id = ucr.course.id AND q.exercise.dueDate < :now
                )
                AND NOT EXISTS (
                    SELECT qtl.id
                    FROM QuizTrainingLeaderboard qtl
                    WHERE qtl.user.id = :userId AND qtl.course.id = ucr.course.id
                )
            """)
    Set<Long> findCourseIdsWithQuizTrainingWithoutEntryByUserId(@Param("userId") long userId, @Param("now") ZonedDateTime now);
}
