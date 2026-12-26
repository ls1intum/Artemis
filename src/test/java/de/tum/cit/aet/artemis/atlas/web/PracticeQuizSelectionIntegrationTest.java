package de.tum.cit.aet.artemis.atlas.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.competency.util.CompetencyProgressUtilService;
import de.tum.cit.aet.artemis.atlas.competency.util.CompetencyUtilService;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyProgress;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeQuestionDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeSessionDTO;
import de.tum.cit.aet.artemis.atlas.repository.PracticeSessionRepository;
import de.tum.cit.aet.artemis.atlas.service.practice.PracticeCompetencyStateService;
import de.tum.cit.aet.artemis.atlas.service.practice.PracticeQuizService;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.DecayAwareSelectionStrategy;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.NearMasterySelectionStrategy;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeSelectionSettings;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeSelectionStrategyType;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.ProportionalSelectionStrategy;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.SignalSource;
import de.tum.cit.aet.artemis.atlas.test_repository.CompetencyProgressTestRepository;
import de.tum.cit.aet.artemis.atlas.test_repository.PracticeLogTestRepository;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.hyperion.api.QuizQuestionPoolApi;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionReviewState;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationLanguage;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.repository.HyperionCourseSettingsRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;
import de.tum.cit.aet.artemis.lecture.repository.LectureUnitRepository;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationLocalCILocalVCBatchTest;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

/**
 * Starts practice quizzes for students with different masteries, progress and exercise scores against the real database, and checks which competencies
 * the questions come from. Everything below the policy setting is real: the pool, the competency queries, the signal calculation and the stored logs.
 * <p>
 * The policy is a deployment setting, so a test cannot switch it for the Spring bean. The default policy runs through the REST endpoint; the other
 * policies use a service built from the same beans with a different setting.
 * <p>
 * The course has four competencies, all with a mastery threshold of 80:
 * <ul>
 * <li>A: 8 questions, material released 10 days ago</li>
 * <li>B: 8 questions, material released 30 days ago</li>
 * <li>C: 8 questions, material released 20 days ago</li>
 * <li>D: 3 questions, material released 5 days ago</li>
 * </ul>
 */
class PracticeQuizSelectionIntegrationTest extends AbstractSpringIntegrationLocalCILocalVCBatchTest {

    private static final String TEST_PREFIX = "practiceselection";

    /**
     * The queries of starting a Uniform quiz: the pool candidates, the competency info, and storing the session with its ten questions.
     */
    private static final long UNIFORM_START_QUERIES = 15;

    private static final ZonedDateTime NOW = ZonedDateTime.now().truncatedTo(ChronoUnit.SECONDS);

    @Autowired
    private QuizQuestionPoolItemRepository quizQuestionPoolItemRepository;

    @Autowired
    private HyperionCourseSettingsRepository settingsRepository;

    @Autowired
    private FeatureToggleService featureToggleService;

    @Autowired
    private CompetencyUtilService competencyUtilService;

    @Autowired
    private CompetencyProgressUtilService competencyProgressUtilService;

    @Autowired
    private CompetencyProgressTestRepository competencyProgressRepository;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private LectureUnitRepository lectureUnitRepository;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private PracticeSessionRepository practiceSessionRepository;

    @Autowired
    private PracticeLogTestRepository practiceLogRepository;

    @Autowired
    private QuizQuestionPoolApi quizQuestionPoolApi;

    @Autowired
    private PracticeCompetencyStateService practiceCompetencyStateService;

    @Autowired
    private JsonMapper jsonMapper;

    private Course course;

    private Lecture lecture;

    private Competency competencyA;

    private Competency competencyB;

    private Competency competencyC;

    private Competency competencyD;

    private User student1;

    private User student2;

    @BeforeEach
    void initTestCase() {
        featureToggleService.enableFeature(Feature.SmartQuizzes);
        userUtilService.addUsers(TEST_PREFIX, 2, 0, 0, 0);
        student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        settingsRepository.updateStudentPracticeEnabled(course.getId(), true);
        lecture = lectureUtilService.createLecture(course);

        competencyA = createCompetencyWithQuestions("A", 8, 10);
        competencyB = createCompetencyWithQuestions("B", 8, 30);
        competencyC = createCompetencyWithQuestions("C", 8, 20);
        competencyD = createCompetencyWithQuestions("D", 3, 5);
    }

    @AfterEach
    void tearDown() {
        featureToggleService.disableFeature(Feature.SmartQuizzes);
    }

    private Competency createCompetencyWithQuestions(String name, int questions, int releasedDaysAgo) {
        Competency competency = competencyUtilService.updateMasteryThreshold(competencyUtilService.createCompetency(course, name), 80);
        TextUnit unit = lectureUtilService.createTextUnit(lecture);
        unit.setReleaseDate(NOW.minusDays(releasedDaysAgo));
        lectureUnitRepository.save(unit);
        competencyUtilService.linkLectureUnitToCompetency(competency, unit);
        for (int index = 0; index < questions; index++) {
            createPoolItem(competency, unit, index);
        }
        return competency;
    }

    private void createPoolItem(Competency competency, TextUnit unit, int index) {
        QuizQuestionPoolItem item = new QuizQuestionPoolItem();
        item.setCourse(course);
        item.setCompetencyIds(Set.of(competency.getId()));
        item.setLectureUnitId(unit.getId());
        item.setLanguage(QuizQuestionGenerationLanguage.EN);
        item.setQuestionType(QuizQuestionGenerationType.MULTIPLE_CHOICE);
        item.setDifficulty(QuizQuestionDifficulty.MEDIUM);
        item.setItemIndex(index);
        item.setState(QuizQuestionPoolItemState.FILTERED);
        item.setAccepted(true);
        item.setReviewState(QuizQuestionReviewState.APPROVED);
        List<GeneratedQuizAnswerOptionDTO> options = List.of(new GeneratedQuizAnswerOptionDTO("Correct", true, null, null),
                new GeneratedQuizAnswerOptionDTO("Wrong", false, null, null));
        item.setQuestion(new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.MULTIPLE_CHOICE, competency.getTitle() + " " + index, "Text", options, null, null));
        quizQuestionPoolItemRepository.save(item);
    }

    private PracticeQuizService service(PracticeSelectionStrategyType strategy, SignalSource signalSource, int targetCompetencies) {
        PracticeSelectionSettings settings = new PracticeSelectionSettings(signalSource, targetCompetencies, 0.9, NearMasterySelectionStrategy.DEFAULT_TARGET_COMPETENCIES,
                ProportionalSelectionStrategy.DEFAULT_GAMMA, DecayAwareSelectionStrategy.DEFAULT_HALF_LIFE);
        return new PracticeQuizService(practiceSessionRepository, practiceLogRepository, Optional.of(quizQuestionPoolApi), jsonMapper, practiceCompetencyStateService,
                strategy.createStrategy(settings), settings);
    }

    private PracticeSessionDTO startWeakestFirst(User student, SignalSource signalSource, int targetCompetencies) {
        return service(PracticeSelectionStrategyType.WEAKEST_FIRST, signalSource, targetCompetencies).startPracticeSession(student, course);
    }

    /**
     * The number of questions of each competency in the stored quiz, keyed by competency.
     */
    private Map<Long, Long> questionsPerCompetency(PracticeSessionDTO session) {
        return practiceLogRepository.findAllCompetencyIdsByPracticeSessionId(session.id()).stream()
                .collect(Collectors.groupingBy(competencyId -> competencyId, TreeMap::new, Collectors.counting()));
    }

    private static Map<Long, Long> expected(Object... competencyAndCount) {
        Map<Long, Long> expected = new TreeMap<>();
        for (int i = 0; i < competencyAndCount.length; i += 2) {
            expected.put(((Competency) competencyAndCount[i]).getId(), ((Integer) competencyAndCount[i + 1]).longValue());
        }
        return expected;
    }

    private void assertAdaptive(PracticeSessionDTO session, boolean adaptive) {
        assertThat(practiceLogRepository.findDistinctAdaptiveFlagsByPracticeSessionId(session.id())).containsExactly(adaptive);
    }

    private void setMastery(User student, Competency competency, double progress, double confidence) {
        competencyProgressUtilService.createCompetencyProgress(competency, student, progress, confidence);
    }

    private void updateMastery(User student, Competency competency, double progress) {
        CompetencyProgress competencyProgress = competencyProgressRepository.findByCompetencyIdAndUserIdOrElseThrow(competency.getId(), student.getId());
        competencyProgress.setProgress(progress);
        competencyProgress.setConfidence(1.0);
        competencyProgressRepository.save(competencyProgress);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDefaultUniformThroughRestSpreadsOverCompetenciesAndIgnoresMastery() throws Exception {
        // Masteries that Weakest-first would act on; Uniform must ignore them
        setMastery(student1, competencyA, 100, 1);
        setMastery(student1, competencyB, 100, 1);
        String practice = "/api/atlas/courses/" + course.getId() + "/smart-quizzes";

        PracticeSessionDTO session = request.postWithResponseBody(practice + "/start", null, PracticeSessionDTO.class, HttpStatus.OK);

        assertThat(session.questions()).hasSize(10);
        // 10 questions over 4 competencies: 2 each, and 2 competencies chosen at random get one more
        assertThat(questionsPerCompetency(session)).containsOnlyKeys(competencyA.getId(), competencyB.getId(), competencyC.getId(), competencyD.getId());
        assertThat(questionsPerCompetency(session).values()).containsExactlyInAnyOrder(3L, 3L, 2L, 2L);
        assertAdaptive(session, false);

        // The client receives exactly the stored questions when it resumes the quiz
        PracticeSessionDTO resumed = request.get(practice + "/sessions/" + session.id() + "/resume", HttpStatus.OK, PracticeSessionDTO.class);
        assertThat(resumed.questions()).extracting(PracticeQuestionDTO::id).containsExactlyInAnyOrderElementsOf(session.questions().stream().map(PracticeQuestionDTO::id).toList());
    }

    @Test
    void testWeakestFirstFocusesOnTheWeakestAndMovesUpWhenOneRunsOut() {
        // Mastery relative to the threshold of 80: A 1.0, B 0.25, C 0.75, D 0.125
        setMastery(student1, competencyA, 90, 1);
        setMastery(student1, competencyB, 20, 1);
        setMastery(student1, competencyC, 60, 1);
        setMastery(student1, competencyD, 10, 1);

        PracticeSessionDTO session = startWeakestFirst(student1, SignalSource.MASTERY, 2);

        // D and B are weakest; D runs out after 3 questions, so C moves up for the remaining rounds
        assertThat(questionsPerCompetency(session)).isEqualTo(expected(competencyD, 3, competencyB, 5, competencyC, 2));
        assertAdaptive(session, true);
    }

    @Test
    void testWeakestFirstGivesStudentsWithDifferentMasteriesDifferentQuizzes() {
        setMastery(student1, competencyA, 10, 1);
        setMastery(student1, competencyB, 15, 1);
        setMastery(student1, competencyC, 70, 1);
        setMastery(student1, competencyD, 80, 1);
        setMastery(student2, competencyA, 80, 1);
        setMastery(student2, competencyB, 70, 1);
        setMastery(student2, competencyC, 10, 1);
        setMastery(student2, competencyD, 60, 1);

        assertThat(questionsPerCompetency(startWeakestFirst(student1, SignalSource.MASTERY, 2))).isEqualTo(expected(competencyA, 5, competencyB, 5));
        assertThat(questionsPerCompetency(startWeakestFirst(student2, SignalSource.MASTERY, 2))).isEqualTo(expected(competencyC, 5, competencyD, 3, competencyB, 2));
    }

    @Test
    void testWeakestFirstFollowsTheMasteryAfterItChanges() {
        setMastery(student1, competencyA, 10, 1);
        setMastery(student1, competencyB, 80, 1);
        setMastery(student1, competencyC, 80, 1);
        setMastery(student1, competencyD, 80, 1);
        assertThat(questionsPerCompetency(startWeakestFirst(student1, SignalSource.MASTERY, 1))).isEqualTo(expected(competencyA, 8, competencyB, 2));

        // The student masters A and falls behind in C; among the mastered competencies B was released first
        updateMastery(student1, competencyA, 80);
        updateMastery(student1, competencyC, 5);
        assertThat(questionsPerCompetency(startWeakestFirst(student1, SignalSource.MASTERY, 1))).isEqualTo(expected(competencyC, 8, competencyB, 2));
    }

    @Test
    void testMasteryUsesConfidenceButProgressDoesNot() {
        // A: progress 40 with confidence 1.5 is mastery 60, so 0.75 of the threshold, but progress 0.4
        // B: progress 50 with confidence 1 is mastery 50, so 0.625 of the threshold, and progress 0.5
        setMastery(student1, competencyA, 40, 1.5);
        setMastery(student1, competencyB, 50, 1);
        setMastery(student1, competencyC, 90, 1);
        setMastery(student1, competencyD, 90, 1);

        assertThat(questionsPerCompetency(startWeakestFirst(student1, SignalSource.MASTERY, 1))).isEqualTo(expected(competencyB, 8, competencyA, 2));
        assertThat(questionsPerCompetency(startWeakestFirst(student1, SignalSource.PROGRESS, 1))).isEqualTo(expected(competencyA, 8, competencyB, 2));
    }

    @Test
    void testRecentScoreUsesTheStudentsExerciseScores() {
        // Recent scores: A 0.95, B 0.3, C 0.7, D 1.0; the other student's scores do not count
        scoreExercise(competencyA, 95);
        scoreExercise(competencyB, 30);
        scoreExercise(competencyC, 70);
        scoreExercise(competencyD, 100);
        // Mastery ranks differently (A and D have none, B and C are mastered), which shows that the signal source decides
        setMastery(student1, competencyB, 80, 1);
        setMastery(student1, competencyC, 80, 1);

        assertThat(questionsPerCompetency(startWeakestFirst(student1, SignalSource.RECENT_SCORE, 2))).isEqualTo(expected(competencyB, 5, competencyC, 5));
        // A and D tie at 0 and A was released first; D runs out, so B moves up
        assertThat(questionsPerCompetency(startWeakestFirst(student1, SignalSource.MASTERY, 2))).isEqualTo(expected(competencyA, 5, competencyD, 3, competencyB, 2));
    }

    private void scoreExercise(Competency competency, long score) {
        Exercise exercise = textExerciseUtilService.createIndividualTextExercise(course, NOW.minusDays(3), NOW.minusDays(2), NOW.minusDays(1));
        competencyUtilService.linkExerciseToCompetency(competency, exercise);
        participationUtilService.createParticipationSubmissionAndResult(exercise.getId(), student1, exercise.getMaxPoints(), exercise.getBonusPoints(), score, true);
        participationUtilService.createParticipationSubmissionAndResult(exercise.getId(), student2, exercise.getMaxPoints(), exercise.getBonusPoints(), 100 - score, true);
    }

    @Test
    void testWeakestFirstColdStartRanksByReleaseDate() {
        // No mastery data at all: every signal is 0, so the competencies released first come first (B 30 days ago, C 20 days ago)
        PracticeSessionDTO session = startWeakestFirst(student1, SignalSource.MASTERY, 2);

        assertThat(questionsPerCompetency(session)).isEqualTo(expected(competencyB, 5, competencyC, 5));
        assertAdaptive(session, true);
    }

    @Test
    void testUniformIgnoresMasteryWhenConfigured() {
        setMastery(student1, competencyA, 0, 1);
        setMastery(student1, competencyB, 0, 1);

        PracticeSessionDTO session = service(PracticeSelectionStrategyType.UNIFORM, SignalSource.MASTERY, 2).startPracticeSession(student1, course);

        assertThat(questionsPerCompetency(session).values()).containsExactlyInAnyOrder(3L, 3L, 2L, 2L);
        assertAdaptive(session, false);
    }

    @Test
    void testStartingAQuizStaysWithinItsQueryBudget() throws Exception {
        setMastery(student1, competencyA, 30, 1);
        competencyProgressRepository.flush();
        PracticeQuizService uniform = service(PracticeSelectionStrategyType.UNIFORM, SignalSource.MASTERY, 2);

        // Uniform loads no student data
        assertThatDb(() -> uniform.startPracticeSession(student1, course)).hasBeenCalledTimes(UNIFORM_START_QUERIES);
        // Weakest-first adds one query for the progress, or two for the linked exercises and their latest results
        for (SignalSource signalSource : SignalSource.values()) {
            PracticeQuizService weakestFirst = service(PracticeSelectionStrategyType.WEAKEST_FIRST, signalSource, 2);
            assertThatDb(() -> weakestFirst.startPracticeSession(student1, course)).hasBeenCalledTimes(UNIFORM_START_QUERIES + (signalSource == SignalSource.RECENT_SCORE ? 2 : 1));
        }
    }
}
