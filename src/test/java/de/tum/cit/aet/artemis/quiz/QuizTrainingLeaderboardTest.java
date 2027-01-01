package de.tum.cit.aet.artemis.quiz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpStatus.NOT_FOUND;
import static org.springframework.http.HttpStatus.OK;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceQuestion;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestion;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestionProgressData;
import de.tum.cit.aet.artemis.quiz.domain.QuizTrainingLeaderboard;
import de.tum.cit.aet.artemis.quiz.dto.LeaderboardEntryDTO;
import de.tum.cit.aet.artemis.quiz.dto.LeaderboardSettingDTO;
import de.tum.cit.aet.artemis.quiz.dto.LeaderboardWithCurrentUserEntryDTO;
import de.tum.cit.aet.artemis.quiz.repository.QuizQuestionRepository;
import de.tum.cit.aet.artemis.quiz.service.QuizTrainingLeaderboardService;
import de.tum.cit.aet.artemis.quiz.test_repository.QuizExerciseTestRepository;
import de.tum.cit.aet.artemis.quiz.test_repository.QuizTrainingLeaderboardTestRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class QuizTrainingLeaderboardTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "quizleaderboard";

    @Autowired
    private QuizTrainingLeaderboardTestRepository quizTrainingLeaderboardRepository;

    @Autowired
    private QuizTrainingLeaderboardService quizTrainingLeaderboardService;

    @Autowired
    private UserTestRepository userTestRepository;

    @Autowired
    private CourseTestRepository courseTestRepository;

    @Autowired
    private QuizExerciseTestRepository quizExerciseRepository;

    @Autowired
    private QuizQuestionRepository quizQuestionRepository;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 9, 0, 0, 0);
    }

    private QuizTrainingLeaderboard getQuizTrainingLeaderboard(Course course, User user) {
        QuizTrainingLeaderboard quizTrainingLeaderboard = new QuizTrainingLeaderboard();
        quizTrainingLeaderboard.setCourse(course);
        quizTrainingLeaderboard.setUser(user);
        quizTrainingLeaderboard.setScore(10);
        quizTrainingLeaderboard.setLeague(5);
        quizTrainingLeaderboard.setAnsweredCorrectly(10);
        quizTrainingLeaderboard.setAnsweredWrong(10);
        quizTrainingLeaderboard.setDueDate(ZonedDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MINUTES));
        quizTrainingLeaderboard.setStreak(0);
        quizTrainingLeaderboard.setShowInLeaderboard(true);
        return quizTrainingLeaderboard;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateQuizLeaderboardEntry() {
        User user = userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "student1");
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        QuizTrainingLeaderboard quizTrainingLeaderboard = getQuizTrainingLeaderboard(course, user);
        quizTrainingLeaderboardRepository.save(quizTrainingLeaderboard);
        QuizQuestionProgressData data = new QuizQuestionProgressData();
        data.setLastScore(1.0);
        data.setBox(2);
        quizTrainingLeaderboardService.updateLeaderboardScore(user.getId(), course.getId(), data);
        QuizTrainingLeaderboard leaderboardEntry = quizTrainingLeaderboardRepository.findByUserIdAndCourseId(user.getId(), course.getId()).orElseThrow();
        assertThat(leaderboardEntry.getScore()).isEqualTo(12);
        assertThat(leaderboardEntry.getLeague()).isEqualTo(5);
        assertThat(leaderboardEntry.getAnsweredCorrectly()).isEqualTo(11);
        assertThat(leaderboardEntry.getAnsweredWrong()).isEqualTo(10);
        assertThat(leaderboardEntry.getCourse().getId()).isEqualTo(course.getId());
        assertThat(leaderboardEntry.getUser().getId()).isEqualTo(user.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetLeaderboardEntries() throws Exception {
        User user = userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "student1");
        User user2 = userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "student2");
        User user3 = userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "student3");
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        userTestRepository.save(user);
        userTestRepository.save(user2);
        userTestRepository.save(user3);
        courseTestRepository.save(course);
        QuizTrainingLeaderboard quizTrainingLeaderboard = getQuizTrainingLeaderboard(course, user);
        QuizTrainingLeaderboard quizTrainingLeaderboard2 = getQuizTrainingLeaderboard(course, user2);
        QuizTrainingLeaderboard quizTrainingLeaderboard3 = getQuizTrainingLeaderboard(course, user3);
        quizTrainingLeaderboard2.setScore(50);
        quizTrainingLeaderboard3.setShowInLeaderboard(false);
        quizTrainingLeaderboardRepository.save(quizTrainingLeaderboard);
        quizTrainingLeaderboardRepository.save(quizTrainingLeaderboard2);
        quizTrainingLeaderboardRepository.save(quizTrainingLeaderboard3);
        LeaderboardEntryDTO testEntry1 = expectedEntry(quizTrainingLeaderboard, 2);
        LeaderboardEntryDTO testEntry2 = expectedEntry(quizTrainingLeaderboard2, 1);
        List<LeaderboardEntryDTO> testList = List.of(testEntry2, testEntry1);
        LeaderboardWithCurrentUserEntryDTO leaderboardDTO = request.get("/api/quiz/courses/" + course.getId() + "/training/leaderboard", OK,
                LeaderboardWithCurrentUserEntryDTO.class);
        List<LeaderboardEntryDTO> leaderboardEntryDTO = leaderboardDTO.leaderboardEntries();
        assertThat(leaderboardEntryDTO).hasSize(2);
        assertThat(leaderboardEntryDTO).isEqualTo(testList);
        assertThat(leaderboardEntryDTO.getFirst().answeredCorrectly()).isEqualTo(10);
        assertThat(leaderboardEntryDTO.getFirst().answeredWrong()).isEqualTo(10);
        assertThat(leaderboardEntryDTO.getFirst().score()).isEqualTo(50);
        assertThat(leaderboardEntryDTO.getFirst().rank()).isEqualTo(1);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void shouldReturnNotFoundForLeaderboardOfMissingCourseAsAdmin() throws Exception {
        request.get("/api/quiz/courses/-1/training/leaderboard", NOT_FOUND, LeaderboardWithCurrentUserEntryDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student4", roles = "USER")
    void shouldReturnDefaultsWithoutStoringAnEntryBeforeTheFirstAnswer() throws Exception {
        User user = userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "student4");
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);

        LeaderboardWithCurrentUserEntryDTO leaderboard = request.get("/api/quiz/courses/" + course.getId() + "/training/leaderboard", OK, LeaderboardWithCurrentUserEntryDTO.class);

        assertThat(leaderboard.hasUserSetSettings()).isFalse();
        assertThat(leaderboard.leaderboardEntries()).isEmpty();
        LeaderboardEntryDTO entry = leaderboard.currentUserEntry();
        assertThat(entry.userId()).isEqualTo(user.getId());
        assertThat(entry.userName()).isEqualTo(user.getName());
        assertThat(entry.selectedLeague()).isEqualTo(5);
        assertThat(entry.score()).isZero();
        assertThat(entry.answeredCorrectly()).isZero();
        assertThat(entry.answeredWrong()).isZero();
        assertThat(entry.streak()).isZero();
        assertThat(entry.dueDate()).as("the iOS app allows a start only after the due date").isBefore(leaderboard.currentTime());
        assertThat(quizTrainingLeaderboardRepository.findFirstByUser_Id(user.getId())).as("reading stores nothing").isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student5", roles = "USER")
    void shouldUseTheVisibilityOfAnotherCourseUntilTheFirstAnswerStoresTheEntry() throws Exception {
        User user = userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "student5");
        User other = userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "student2");
        quizTrainingLeaderboardRepository.save(getQuizTrainingLeaderboard(courseUtilService.createEnrolledCourse(TEST_PREFIX), user));
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        quizTrainingLeaderboardRepository.save(getQuizTrainingLeaderboard(course, other));

        LeaderboardWithCurrentUserEntryDTO leaderboard = request.get("/api/quiz/courses/" + course.getId() + "/training/leaderboard", OK, LeaderboardWithCurrentUserEntryDTO.class);

        assertThat(leaderboard.hasUserSetSettings()).isTrue();
        assertThat(leaderboard.leaderboardEntries()).extracting(LeaderboardEntryDTO::userId).as("the ranking contains only stored entries, so that it is the same for everyone")
                .containsExactly(other.getId());
        assertThat(leaderboard.currentUserEntry().userId()).isEqualTo(user.getId());
        assertThat(quizTrainingLeaderboardRepository.findByUserIdAndCourseId(user.getId(), course.getId())).isEmpty();

        QuizQuestionProgressData data = new QuizQuestionProgressData();
        data.setLastScore(1.0);
        data.setBox(2);
        quizTrainingLeaderboardService.updateLeaderboardScore(user.getId(), course.getId(), data);

        QuizTrainingLeaderboard storedEntry = quizTrainingLeaderboardRepository.findByUserIdAndCourseId(user.getId(), course.getId()).orElseThrow();
        assertThat(storedEntry.getScore()).isEqualTo(2);
        assertThat(storedEntry.getAnsweredCorrectly()).isEqualTo(1);
        assertThat(storedEntry.getLeague()).isEqualTo(5);
        assertThat(storedEntry.isShowInLeaderboard()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "student6", roles = "USER")
    void shouldStoreTheFirstVisibilityChoiceInTheOwnCoursesWithQuizTraining(boolean chooseInTheSettings) throws Exception {
        User user = userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "student6");
        Course courseWithTraining = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        saveEndedQuiz(courseWithTraining);
        Course courseWithoutTraining = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        Course foreignCourse = courseUtilService.createCourse();
        saveEndedQuiz(foreignCourse);

        if (chooseInTheSettings) {
            request.put("/api/quiz/leaderboard-settings", new LeaderboardSettingDTO(true), OK);
        }
        else {
            Course courseOfTheDialog = courseUtilService.createEnrolledCourse(TEST_PREFIX);
            request.postWithoutResponseBody("/api/quiz/courses/" + courseOfTheDialog.getId() + "/leaderboard-entry", new LeaderboardSettingDTO(true), OK);
        }

        assertThat(quizTrainingLeaderboardRepository.findByUserIdAndCourseId(user.getId(), courseWithTraining.getId())).get()
                .satisfies(entry -> assertThat(entry.isShowInLeaderboard()).isTrue());
        assertThat(quizTrainingLeaderboardRepository.findByUserIdAndCourseId(user.getId(), courseWithoutTraining.getId())).isEmpty();
        assertThat(quizTrainingLeaderboardRepository.findByUserIdAndCourseId(user.getId(), foreignCourse.getId())).isEmpty();
        assertThat(request.get("/api/quiz/leaderboard-settings", OK, LeaderboardSettingDTO.class).showInLeaderboard()).isTrue();
        assertThat(request.get("/api/quiz/courses/" + courseWithTraining.getId() + "/training/leaderboard", OK, LeaderboardWithCurrentUserEntryDTO.class).hasUserSetSettings())
                .isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student7", roles = "USER")
    void shouldUpdateTheVisibilityWhenTheEntryExistsAlready() throws Exception {
        User user = userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "student7");
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        String url = "/api/quiz/courses/" + course.getId() + "/leaderboard-entry";

        request.postWithoutResponseBody(url, new LeaderboardSettingDTO(false), OK);
        assertThat(quizTrainingLeaderboardRepository.findByUserIdAndCourseId(user.getId(), course.getId())).get()
                .satisfies(entry -> assertThat(entry.isShowInLeaderboard()).isFalse());

        request.postWithoutResponseBody(url, new LeaderboardSettingDTO(true), OK);
        assertThat(quizTrainingLeaderboardRepository.findByUserIdAndCourseId(user.getId(), course.getId())).get()
                .satisfies(entry -> assertThat(entry.isShowInLeaderboard()).isTrue());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "student8", roles = "USER")
    void shouldShowTheSameRankingToAllStudentsBeforeTheFirstAnswer(boolean chooseInTheSettings) throws Exception {
        User first = userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "student8");
        User second = userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "student9");
        Course otherCourse = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        quizTrainingLeaderboardRepository.save(getQuizTrainingLeaderboard(otherCourse, first));
        quizTrainingLeaderboardRepository.save(getQuizTrainingLeaderboard(otherCourse, second));
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        saveEndedQuiz(course);
        assertRankingForBothStudents(course, first, second);

        for (User user : List.of(second, first)) {
            userUtilService.changeUser(user.getLogin());
            if (chooseInTheSettings) {
                request.put("/api/quiz/leaderboard-settings", new LeaderboardSettingDTO(true), OK);
            }
            else {
                request.postWithoutResponseBody("/api/quiz/courses/" + course.getId() + "/leaderboard-entry", new LeaderboardSettingDTO(true), OK);
            }
            if (user.equals(second)) {
                assertRankingForBothStudents(course, first, second, second);
            }
        }
        assertRankingForBothStudents(course, first, second, first, second);
    }

    private void assertRankingForBothStudents(Course course, User first, User second, User... expectedRanking) throws Exception {
        for (User viewer : List.of(first, second)) {
            userUtilService.changeUser(viewer.getLogin());
            var leaderboard = request.get("/api/quiz/courses/" + course.getId() + "/training/leaderboard", OK, LeaderboardWithCurrentUserEntryDTO.class);
            assertThat(leaderboard.leaderboardEntries()).extracting(LeaderboardEntryDTO::userId).containsExactly(Stream.of(expectedRanking).map(User::getId).toArray(Long[]::new));
            assertThat(leaderboard.currentUserEntry().userId()).isEqualTo(viewer.getId());
        }
    }

    private static LeaderboardEntryDTO expectedEntry(QuizTrainingLeaderboard entry, int rank) {
        User user = entry.getUser();
        return new LeaderboardEntryDTO(rank, entry.getLeague(), user.getId(), user.getName(), user.getImageUrl(), entry.getScore(), entry.getAnsweredCorrectly(),
                entry.getAnsweredWrong(), 0, entry.getDueDate(), entry.getStreak());
    }

    private void saveEndedQuiz(Course course) {
        QuizExercise quizExercise = new QuizExercise();
        quizExercise.setCourse(course);
        quizExercise.setDueDate(ZonedDateTime.now().minusDays(1));
        quizExerciseRepository.save(quizExercise);
        QuizQuestion question = new MultipleChoiceQuestion();
        question.setExercise(quizExercise);
        quizQuestionRepository.save(question);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateLeaderboardSettings() throws Exception {
        User user = userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "student1");
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        userTestRepository.save(user);
        courseTestRepository.save(course);
        QuizTrainingLeaderboard quizTrainingLeaderboard = getQuizTrainingLeaderboard(course, user);
        quizTrainingLeaderboardRepository.save(quizTrainingLeaderboard);
        LeaderboardSettingDTO settingDTO = new LeaderboardSettingDTO(false);
        request.put("/api/quiz/leaderboard-settings", settingDTO, OK);
        QuizTrainingLeaderboard updatedEntry = quizTrainingLeaderboardRepository.findByUserIdAndCourseId(user.getId(), course.getId()).orElseThrow();
        assertThat(updatedEntry.isShowInLeaderboard()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateQuizLeaderboardEntryWithFailedAttemptOnSameDay() {
        User user = userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "student1");
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        QuizTrainingLeaderboard quizTrainingLeaderboard = getQuizTrainingLeaderboard(course, user);
        quizTrainingLeaderboardRepository.save(quizTrainingLeaderboard);

        QuizQuestionProgressData data = new QuizQuestionProgressData();
        data.setLastScore(1.0);
        data.setBox(2);

        ZonedDateTime base = ZonedDateTime.now(ZoneOffset.UTC).withHour(12).withMinute(0).withSecond(0).withNano(0);

        List<QuizQuestionProgressData.Attempt> attempts = new ArrayList<>();

        QuizQuestionProgressData.Attempt failedAttempt = new QuizQuestionProgressData.Attempt();
        failedAttempt.setScore(0.5);
        failedAttempt.setAnsweredAt(base.minusMinutes(30));
        attempts.add(failedAttempt);

        QuizQuestionProgressData.Attempt successfulAttempt = new QuizQuestionProgressData.Attempt();
        successfulAttempt.setScore(1.0);
        successfulAttempt.setAnsweredAt(base);
        attempts.add(successfulAttempt);

        data.setAttempts(attempts);

        quizTrainingLeaderboardService.updateLeaderboardScore(user.getId(), course.getId(), data);

        QuizTrainingLeaderboard leaderboardEntry = quizTrainingLeaderboardRepository.findByUserIdAndCourseId(user.getId(), course.getId()).orElseThrow();
        assertThat(leaderboardEntry.getScore()).isEqualTo(10);
        assertThat(leaderboardEntry.getAnsweredCorrectly()).isEqualTo(11);
        assertThat(leaderboardEntry.getAnsweredWrong()).isEqualTo(10);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateLeaderboardScoreWithNewQuestions() {
        User user = userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "student1");
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        QuizTrainingLeaderboard quizTrainingLeaderboard = getQuizTrainingLeaderboard(course, user);
        quizTrainingLeaderboard.setDueDate(ZonedDateTime.now(ZoneOffset.UTC).plusDays(1));
        quizTrainingLeaderboardRepository.save(quizTrainingLeaderboard);

        QuizExercise quizExercise = new QuizExercise();
        quizExercise.setCourse(course);
        quizExercise.setDueDate(ZonedDateTime.now().minusDays(1));
        quizExerciseRepository.save(quizExercise);
        QuizQuestion question1 = new MultipleChoiceQuestion();
        QuizQuestion question2 = new MultipleChoiceQuestion();
        QuizQuestion question3 = new MultipleChoiceQuestion();
        question1.setExercise(quizExercise);
        question2.setExercise(quizExercise);
        question3.setExercise(quizExercise);
        quizQuestionRepository.save(question1);
        quizQuestionRepository.save(question2);
        quizQuestionRepository.save(question3);
        QuizQuestionProgressData data = new QuizQuestionProgressData();
        data.setLastScore(1.0);
        data.setBox(1);

        quizTrainingLeaderboardService.updateLeaderboardScore(user.getId(), course.getId(), data);

        QuizTrainingLeaderboard updatedEntry = quizTrainingLeaderboardRepository.findByUserIdAndCourseId(user.getId(), course.getId()).orElseThrow();

        ZonedDateTime expectedDueDate = ZonedDateTime.now(ZoneOffset.UTC).minusDays(1).truncatedTo(ChronoUnit.MINUTES);
        ZonedDateTime actualDueDate = updatedEntry.getDueDate().truncatedTo(ChronoUnit.MINUTES);

        assertThat(actualDueDate).isCloseTo(expectedDueDate, Assertions.within(5, ChronoUnit.MINUTES));
    }
}
