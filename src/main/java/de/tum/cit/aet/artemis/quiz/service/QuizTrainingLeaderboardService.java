package de.tum.cit.aet.artemis.quiz.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.quiz.api.QuizQuestionApi;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestionProgressData;
import de.tum.cit.aet.artemis.quiz.domain.QuizTrainingLeaderboard;
import de.tum.cit.aet.artemis.quiz.dto.LeaderboardEntryDTO;
import de.tum.cit.aet.artemis.quiz.dto.LeaderboardWithCurrentUserEntryDTO;
import de.tum.cit.aet.artemis.quiz.dto.QuizTrainingLeaderboardRowDTO;
import de.tum.cit.aet.artemis.quiz.repository.QuizQuestionProgressRepository;
import de.tum.cit.aet.artemis.quiz.repository.QuizTrainingLeaderboardRepository;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class QuizTrainingLeaderboardService {

    private static final Logger log = LoggerFactory.getLogger(QuizTrainingLeaderboardService.class);

    private final QuizTrainingLeaderboardRepository quizTrainingLeaderboardRepository;

    private final CourseRepository courseRepository;

    private final UserRepository userRepository;

    private final QuizQuestionProgressRepository quizQuestionProgressRepository;

    private final QuizQuestionApi quizQuestionApi;

    private static final int BRONZE_LEAGUE = 5;

    private static final int DEFAULT_LEAGUE = 0; // Default league value used for the current user entry that is just used for the scorecard not the leaderboard itself

    public QuizTrainingLeaderboardService(QuizTrainingLeaderboardRepository quizTrainingLeaderboardRepository, CourseRepository courseRepository, UserRepository userRepository,
            QuizQuestionProgressRepository quizQuestionProgressRepository, QuizQuestionApi quizQuestionApi) {
        this.quizTrainingLeaderboardRepository = quizTrainingLeaderboardRepository;
        this.courseRepository = courseRepository;
        this.userRepository = userRepository;
        this.quizQuestionProgressRepository = quizQuestionProgressRepository;
        this.quizQuestionApi = quizQuestionApi;
    }

    /**
     * Retrieves the leaderboard entries for a given user and course. A user without an entry in this course sees the default values, but is not part
     * of the ranking, which is the same for all users. The entry itself is only created by the first rated answer or by choosing the visibility.
     *
     * @param user     the user
     * @param courseId the id of the course
     * @return a list of leaderboard entry DTOs
     */
    public LeaderboardWithCurrentUserEntryDTO getLeaderboard(User user, long courseId) {
        long totalQuestions = quizQuestionApi.countAllQuizQuestionsByCourseIdAvailableForPractice(courseId);
        Optional<QuizTrainingLeaderboardRowDTO> storedRow = quizTrainingLeaderboardRepository.findRowByUserIdAndCourseId(user.getId(), courseId);
        if (storedRow.isEmpty() && !courseRepository.existsById(courseId)) {
            throw new EntityNotFoundException("Course", courseId);
        }
        Optional<Boolean> visibility = storedRow.map(QuizTrainingLeaderboardRowDTO::showInLeaderboard).or(() -> findVisibility(user.getId()));
        ZonedDateTime currentTime = ZonedDateTime.now();

        // All questions are still new and can be answered now. The due date must be in the past, because the iOS app otherwise does not allow a start.
        QuizTrainingLeaderboardRowDTO currentUserRow = storedRow.orElseGet(() -> new QuizTrainingLeaderboardRowDTO(user.getId(), user.getLogin(), user.getFirstName(),
                user.getLastName(), user.getImageUrl(), BRONZE_LEAGUE, 0, 0, 0, currentTime.minusDays(1), 0, visibility.orElse(false)));
        int league = currentUserRow.league();

        List<QuizTrainingLeaderboardRowDTO> rows = quizTrainingLeaderboardRepository.findVisibleRowsByLeagueAndCourseId(league, courseId);
        return new LeaderboardWithCurrentUserEntryDTO(getLeaderboardEntryDTOS(rows, league, totalQuestions), visibility.isPresent(),
                LeaderboardEntryDTO.of(currentUserRow, DEFAULT_LEAGUE, league, totalQuestions), currentTime);
    }

    /** The visibility the user chose, which is the same in all entries of the user, or empty if the user has no entry yet. */
    private Optional<Boolean> findVisibility(long userId) {
        return quizTrainingLeaderboardRepository.findFirstByUser_Id(userId).map(QuizTrainingLeaderboard::isShowInLeaderboard);
    }

    /**
     * Converts the rows of a leaderboard to DTOs, including rank and league information.
     *
     * @param rows           the rows of the leaderboard
     * @param league         the league ID to use for the entries
     * @param totalQuestions the number of total questions available for practice
     * @return a list of leaderboard entry DTOs
     */
    private static List<LeaderboardEntryDTO> getLeaderboardEntryDTOS(List<QuizTrainingLeaderboardRowDTO> rows, int league, long totalQuestions) {
        List<LeaderboardEntryDTO> leaderboard = new ArrayList<>();
        int rank = 1;
        for (QuizTrainingLeaderboardRowDTO row : rows) {
            leaderboard.add(LeaderboardEntryDTO.of(row, rank++, league, totalQuestions));
        }
        return leaderboard;
    }

    /**
     * Creates and saves a new leaderboard entry for the specified user and course.
     *
     * <p>
     * Initializes a new QuizTrainingLeaderboard entry with default values (score, league, streak, etc.)
     * and sets the visibility in the leaderboard according to the provided parameter.
     * </p>
     *
     * @param userId            the ID of the user for whom the leaderboard entry is created
     * @param courseId          the ID of the course for which the leaderboard entry is created
     * @param showInLeaderboard whether the user should be shown in the leaderboard
     */
    public void setInitialLeaderboardEntry(long userId, long courseId, boolean showInLeaderboard) {
        Course course = courseRepository.findByIdElseThrow(courseId);
        User user = userRepository.findByIdElseThrow(userId);
        QuizTrainingLeaderboard leaderboardEntry = new QuizTrainingLeaderboard();
        leaderboardEntry.setUser(user);
        leaderboardEntry.setCourse(course);
        leaderboardEntry.setLeague(BRONZE_LEAGUE);
        leaderboardEntry.setScore(0);
        leaderboardEntry.setAnsweredCorrectly(0);
        leaderboardEntry.setAnsweredWrong(0);
        leaderboardEntry.setDueDate(ZonedDateTime.now());
        leaderboardEntry.setStreak(0);
        leaderboardEntry.setShowInLeaderboard(showInLeaderboard);
        quizTrainingLeaderboardRepository.save(leaderboardEntry);
    }

    /** Creates the entry of the user in the course if another request has not created it in the meantime. */
    private void createEntryIfMissing(long userId, long courseId, boolean showInLeaderboard) {
        try {
            setInitialLeaderboardEntry(userId, courseId, showInLeaderboard);
        }
        catch (DataIntegrityViolationException e) {
            log.debug("The leaderboard entry of user {} in course {} exists already", userId, courseId);
        }
    }

    /**
     * Updates the leaderboard score for a user in a course based on answered questions. The first answer in a course creates the entry of the
     * user, with the visibility the user chose in another course, or hidden.
     *
     * @param userId           the id of the user
     * @param courseId         the id of the course
     * @param answeredQuestion the set of answered question progress data
     * @throws IllegalArgumentException if the user or course is not found
     */
    public void updateLeaderboardScore(long userId, long courseId, QuizQuestionProgressData answeredQuestion) {
        int scoreDelta = calculateScoreDelta(answeredQuestion);
        int correctAnswers = answeredQuestion.getLastScore() == 1.0 ? 1 : 0;
        int wrongAnswers = answeredQuestion.getLastScore() < 1.0 ? 1 : 0;

        ZonedDateTime dueDate = findEarliestDueDate(userId, courseId);

        int updatedEntries = quizTrainingLeaderboardRepository.updateLeaderboardEntry(userId, courseId, scoreDelta, correctAnswers, wrongAnswers, dueDate);
        if (updatedEntries == 0) {
            createEntryIfMissing(userId, courseId, findVisibility(userId).orElse(false));
            quizTrainingLeaderboardRepository.updateLeaderboardEntry(userId, courseId, scoreDelta, correctAnswers, wrongAnswers, dueDate);
        }
    }

    /**
     * Finds the earliest due date from a set of quiz question progress data.
     * If no due dates are available, return the current time.
     *
     * @return the earliest due date found or the current time if none exists
     */
    private ZonedDateTime findEarliestDueDate(long userId, long courseId) {
        long totalQuestionCount = quizQuestionApi.countAllQuizQuestionsByCourseIdAvailableForPractice(courseId);
        long progressCount = quizQuestionProgressRepository.countByUserIdAndCourseId(userId, courseId);

        boolean hasUnansweredNewQuestions = totalQuestionCount > progressCount;
        if (hasUnansweredNewQuestions) {
            return ZonedDateTime.now().minusDays(1);
        }
        Optional<ZonedDateTime> dueDate = quizQuestionProgressRepository.getDueDate(userId, courseId);
        return dueDate.orElse(ZonedDateTime.now());
    }

    /**
     * Calculates the score delta based on the answered question.
     *
     * @param answeredQuestion the answered question progress data
     * @return the calculated score delta
     */
    private int calculateScoreDelta(QuizQuestionProgressData answeredQuestion) {
        int delta = 0;
        double lastScore = answeredQuestion.getLastScore();
        int box = answeredQuestion.getBox();

        boolean hadFailedAttemptToday = getHadFailedAttemptToday(answeredQuestion);

        double questionDelta = Math.pow(2, box - 1.0) * lastScore;

        boolean hasAnsweredCorrect = lastScore == 1.0;
        if (hadFailedAttemptToday && hasAnsweredCorrect) {
            questionDelta = 0;
        }

        delta += (int) Math.round(questionDelta);
        return delta;
    }

    private boolean getHadFailedAttemptToday(QuizQuestionProgressData answeredQuestion) {
        boolean hadFailedAttemptToday = false;
        List<QuizQuestionProgressData.Attempt> attempts = answeredQuestion.getAttempts();

        if (attempts != null && attempts.size() > 1) {
            QuizQuestionProgressData.Attempt currentAttempt = attempts.getLast();
            LocalDate currentDate = currentAttempt.getAnsweredAt().toLocalDate();

            QuizQuestionProgressData.Attempt previousAttempt = attempts.get(attempts.size() - 2);
            if (previousAttempt.getAnsweredAt().toLocalDate().equals(currentDate) && previousAttempt.getScore() < 1.0) {
                hadFailedAttemptToday = true;
            }
        }
        return hadFailedAttemptToday;
    }

    /**
     * Stores whether the user is shown in the leaderboards. A user who has no entry in the given course yet gets one, even if the course has no quiz training yet. Everything
     * else is the same as in {@link #updateShowInLeaderboard}, because the setting applies to all courses.
     *
     * @param userId            the id of the user
     * @param courseId          the id of the course in which the user chose the visibility
     * @param showInLeaderboard whether the user is shown in the leaderboards
     */
    public void initializeOrUpdateLeaderboardEntry(long userId, long courseId, boolean showInLeaderboard) {
        if (quizTrainingLeaderboardRepository.findRowByUserIdAndCourseId(userId, courseId).isEmpty()) {
            createEntryIfMissing(userId, courseId, showInLeaderboard);
        }
        updateShowInLeaderboard(userId, showInLeaderboard);
    }

    /**
     * Stores whether the user is shown in the leaderboards. The setting is part of the leaderboard entries, so the user gets one in every own
     * course with quiz training that has none yet.
     *
     * @param userId            the id of the user
     * @param showInLeaderboard whether the user is shown in the leaderboards
     */
    public void updateShowInLeaderboard(long userId, boolean showInLeaderboard) {
        quizTrainingLeaderboardRepository.findCourseIdsWithQuizTrainingWithoutEntryByUserId(userId, ZonedDateTime.now())
                .forEach(courseId -> createEntryIfMissing(userId, courseId, showInLeaderboard));
        // last, so that all entries have the same value after simultaneous requests
        quizTrainingLeaderboardRepository.updateShowInLeaderboard(userId, showInLeaderboard);
    }
}
