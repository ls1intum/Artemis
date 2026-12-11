package de.tum.cit.aet.artemis.atlas.service.practice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.domain.practice.PracticeLog;
import de.tum.cit.aet.artemis.atlas.domain.practice.PracticeSession;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeSessionDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeSessionReviewDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeSessionSummaryDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeSubmissionDTO;
import de.tum.cit.aet.artemis.atlas.repository.PracticeSessionRepository;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.DecayAwareSelectionStrategy;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.NearMasterySelectionStrategy;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeCompetencyState;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeQuestionSelectionInput;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeSelectionSettings;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeSelectionStrategyType;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.ProportionalSelectionStrategy;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionInputType;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.SignalSource;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.WeakestFirstSelectionStrategy;
import de.tum.cit.aet.artemis.atlas.test_repository.PracticeLogTestRepository;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.api.QuizQuestionPoolApi;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.EntityIdRefDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.MultipleChoiceSubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.SubmittedAnswerFromLiveClientDTO;

@ExtendWith(MockitoExtension.class)
class PracticeQuizServiceTest {

    private static final PracticeSelectionSettings SETTINGS = new PracticeSelectionSettings(SignalSource.MASTERY, WeakestFirstSelectionStrategy.DEFAULT_TARGET_COMPETENCIES, 0.9,
            NearMasterySelectionStrategy.DEFAULT_TARGET_COMPETENCIES, ProportionalSelectionStrategy.DEFAULT_GAMMA, DecayAwareSelectionStrategy.DEFAULT_HALF_LIFE);

    @Mock
    private PracticeSessionRepository practiceSessionRepository;

    @Mock
    private PracticeLogTestRepository practiceLogRepository;

    @Mock
    private QuizQuestionPoolApi quizQuestionPoolApi;

    @Mock
    private PracticeCompetencyStateService practiceCompetencyStateService;

    private JsonMapper jsonMapper;

    private PracticeQuizService practiceQuizService;

    private User student;

    private Course course;

    private List<QuizQuestionPoolItem> poolItems;

    @BeforeEach
    void setUp() {
        jsonMapper = new JsonMapper();
        practiceQuizService = createService(PracticeSelectionStrategyType.UNIFORM);

        student = new User();
        student.setId(10L);

        course = new Course();
        course.setId(20L);
        lenient().when(quizQuestionPoolApi.isStudentPracticeEnabled(course.getId())).thenReturn(true);
        lenient().when(practiceCompetencyStateService.loadCompetencyStates(eq(course.getId()), eq(student), eq(SignalSource.MASTERY), any()))
                .thenReturn(List.of(new PracticeCompetencyState(100L, 0, null, null)));

        poolItems = new ArrayList<>();
        for (long i = 1; i <= 10; i++) {
            QuizQuestionPoolItem item = new QuizQuestionPoolItem();
            item.setId(i);
            item.setCompetencyId(100L);
            item.setDifficulty(QuizQuestionDifficulty.MEDIUM);

            GeneratedQuizAnswerOptionDTO opt1 = new GeneratedQuizAnswerOptionDTO("Option 1", true, "Hint 1", "Explanation 1");
            GeneratedQuizAnswerOptionDTO opt2 = new GeneratedQuizAnswerOptionDTO("Option 2", false, "Hint 2", "Explanation 2");
            GeneratedQuizQuestionDTO question = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.MULTIPLE_CHOICE, "Question " + i, "Text " + i, List.of(opt1, opt2), "Hint",
                    "Explanation");
            item.setQuestion(question);

            poolItems.add(item);
        }
    }

    private PracticeQuizService createService(PracticeSelectionStrategyType strategyType) {
        return new PracticeQuizService(practiceSessionRepository, practiceLogRepository, Optional.of(quizQuestionPoolApi), jsonMapper, practiceCompetencyStateService,
                strategyType.createStrategy(SETTINGS), SETTINGS);
    }

    private void mockPoolForStart() {
        List<QuizQuestionPoolCandidateDTO> candidates = poolItems.stream().map(item -> new QuizQuestionPoolCandidateDTO(item.getId(), item.getCompetencyId(), item.getDifficulty()))
                .toList();

        when(quizQuestionPoolApi.getPracticeEligibleQuestionCandidates(course.getId())).thenReturn(candidates);
        lenient().when(quizQuestionPoolApi.findPracticeSessionItems(eq(course.getId()), anyCollection(), eq(false))).thenReturn(poolItems);
        lenient().when(practiceSessionRepository.save(any(PracticeSession.class))).thenAnswer(invocation -> {
            PracticeSession ps = invocation.getArgument(0);
            ps.setId(100L);
            return ps;
        });
    }

    private PracticeSession captureSavedSession() {
        ArgumentCaptor<PracticeSession> sessionCaptor = ArgumentCaptor.forClass(PracticeSession.class);
        verify(practiceSessionRepository).save(sessionCaptor.capture());
        return sessionCaptor.getValue();
    }

    /**
     * The logs of the saved session; the entities expose neither the logs nor the adaptive flag.
     */
    @SuppressWarnings("unchecked")
    private List<PracticeLog> savedLogs() {
        return (List<PracticeLog>) ReflectionTestUtils.getField(captureSavedSession(), "logs");
    }

    @Test
    void testStartPracticeSessionAllocatesQuestionsFromPool() {
        mockPoolForStart();

        PracticeSessionDTO result = practiceQuizService.startPracticeSession(student, course);

        assertThat(result).isNotNull();
        assertThat(result.id()).isEqualTo(100L);
        assertThat(result.questions()).hasSize(10);
        // Ensure question explanation is hidden during active quiz
        assertThat(result.questions().getFirst().explanation()).isNull();

        // The logs are inserted together with the session through the cascade, not in a separate save
        assertThat(captureSavedSession().getUser()).isEqualTo(student);
        verify(practiceLogRepository, never()).saveAll(anyList());
    }

    @Test
    void testUniformDoesNotLoadSignalsAndLogsNonAdaptive() {
        mockPoolForStart();

        practiceQuizService.startPracticeSession(student, course);

        verify(practiceCompetencyStateService).loadCompetencyStates(course.getId(), student, SignalSource.MASTERY, Set.of());
        assertThat(savedLogs()).hasSize(10).allSatisfy(log -> assertThat(ReflectionTestUtils.getField(log, "isAdaptive")).isEqualTo(false));
    }

    @Test
    void testWeakestFirstLoadsSignalsAndLogsAdaptive() {
        mockPoolForStart();

        createService(PracticeSelectionStrategyType.WEAKEST_FIRST).startPracticeSession(student, course);

        verify(practiceCompetencyStateService).loadCompetencyStates(course.getId(), student, SignalSource.MASTERY, Set.of(SelectionInputType.COMPETENCY_SIGNALS));
        assertThat(savedLogs()).hasSize(10).allSatisfy(log -> assertThat(ReflectionTestUtils.getField(log, "isAdaptive")).isEqualTo(true));
    }

    @ParameterizedTest
    @EnumSource(value = PracticeSelectionStrategyType.class, names = { "THRESHOLD", "NEAR_MASTERY", "PROPORTIONAL" })
    void testNewStrategiesLoadSignalsAndLogAdaptive(PracticeSelectionStrategyType strategyType) {
        mockPoolForStart();

        createService(strategyType).startPracticeSession(student, course);

        verify(practiceCompetencyStateService).loadCompetencyStates(course.getId(), student, SignalSource.MASTERY, Set.of(SelectionInputType.COMPETENCY_SIGNALS));
        assertThat(savedLogs()).hasSize(10).allSatisfy(log -> assertThat(ReflectionTestUtils.getField(log, "isAdaptive")).isEqualTo(true));
    }

    @Test
    void testDecayAwareLoadsSignalsAndLastActivityAndLogsAdaptive() {
        mockPoolForStart();

        createService(PracticeSelectionStrategyType.DECAY_AWARE).startPracticeSession(student, course);

        verify(practiceCompetencyStateService).loadCompetencyStates(course.getId(), student, SignalSource.MASTERY,
                Set.of(SelectionInputType.COMPETENCY_SIGNALS, SelectionInputType.LAST_ACTIVITY));
        assertThat(savedLogs()).hasSize(10).allSatisfy(log -> assertThat(ReflectionTestUtils.getField(log, "isAdaptive")).isEqualTo(true));
    }

    @Test
    void testStartPracticeSessionFailsWhenNoCandidateHasCompetencyState() {
        mockPoolForStart();
        when(practiceCompetencyStateService.loadCompetencyStates(course.getId(), student, SignalSource.MASTERY, Set.of()))
                .thenReturn(List.of(new PracticeCompetencyState(200L, 0, null, null)));

        assertThatThrownBy(() -> practiceQuizService.startPracticeSession(student, course)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("No quiz questions available");
        verify(practiceSessionRepository, never()).save(any(PracticeSession.class));
    }

    @Test
    void testRequireValidSelectionAcceptsSelectionWithinContract() {
        List<QuizQuestionPoolCandidateDTO> candidates = createCandidates(3);
        PracticeQuestionSelectionInput input = selectionInput(candidates, 2);

        assertThatNoException().isThrownBy(() -> PracticeQuizService.requireValidSelection(input, List.of(candidates.get(2), candidates.get(0))));
        assertThatNoException().isThrownBy(() -> PracticeQuizService.requireValidSelection(input, List.of()));
    }

    @Test
    void testRequireValidSelectionRejectsMissingSelection() {
        PracticeQuestionSelectionInput input = selectionInput(createCandidates(3), 2);

        assertThatIllegalStateException().isThrownBy(() -> PracticeQuizService.requireValidSelection(input, null)).withMessageContaining("no selection");
    }

    @Test
    void testRequireValidSelectionRejectsMoreThanQuizSize() {
        List<QuizQuestionPoolCandidateDTO> candidates = createCandidates(3);
        PracticeQuestionSelectionInput input = selectionInput(candidates, 2);

        assertThatIllegalStateException().isThrownBy(() -> PracticeQuizService.requireValidSelection(input, candidates)).withMessageContaining("quiz of size 2");
    }

    @Test
    void testRequireValidSelectionRejectsDuplicates() {
        List<QuizQuestionPoolCandidateDTO> candidates = createCandidates(3);
        PracticeQuestionSelectionInput input = selectionInput(candidates, 2);

        assertThatIllegalStateException().isThrownBy(() -> PracticeQuizService.requireValidSelection(input, List.of(candidates.getFirst(), candidates.getFirst())))
                .withMessageContaining("twice");
    }

    @Test
    void testRequireValidSelectionRejectsCandidateNotInInput() {
        PracticeQuestionSelectionInput input = selectionInput(createCandidates(3), 2);
        QuizQuestionPoolCandidateDTO foreign = new QuizQuestionPoolCandidateDTO(999L, 100L, QuizQuestionDifficulty.MEDIUM);

        assertThatIllegalStateException().isThrownBy(() -> PracticeQuizService.requireValidSelection(input, List.of(foreign))).withMessageContaining("not a candidate");
    }

    private static PracticeQuestionSelectionInput selectionInput(List<QuizQuestionPoolCandidateDTO> candidates, int quizSize) {
        return new PracticeQuestionSelectionInput(candidates, quizSize, List.of(new PracticeCompetencyState(100L, 0, null, null)), 0, Instant.now());
    }

    private static List<QuizQuestionPoolCandidateDTO> createCandidates(int count) {
        List<QuizQuestionPoolCandidateDTO> candidates = new ArrayList<>();
        for (long i = 1; i <= count; i++) {
            candidates.add(new QuizQuestionPoolCandidateDTO(i, 100L, QuizQuestionDifficulty.MEDIUM));
        }
        return candidates;
    }

    @Test
    void testStartPracticeSessionThrowsWhenNoQuestionsAvailable() {
        when(quizQuestionPoolApi.getPracticeEligibleQuestionCandidates(course.getId())).thenReturn(List.of());

        assertThatThrownBy(() -> practiceQuizService.startPracticeSession(student, course)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("No quiz questions available");
    }

    @Test
    void testSubmitPracticeSessionComputesScoresAndIsolatesFromAtlas() {
        PracticeSession session = new PracticeSession();
        session.setId(100L);
        session.setUser(student);
        session.setCourse(course);
        session.setStartTime(ZonedDateTime.now().minusMinutes(10));

        PracticeLog log1 = new PracticeLog();
        log1.setId(1L);
        log1.setPracticeSession(session);
        log1.setPoolItemId(poolItems.get(0).getId());
        log1.setAdaptive(true);

        PracticeLog log2 = new PracticeLog();
        log2.setId(2L);
        log2.setPracticeSession(session);
        log2.setPoolItemId(poolItems.get(1).getId());
        log2.setAdaptive(false);

        List<PracticeLog> logs = List.of(log1, log2);

        when(practiceSessionRepository.findByIdAndCourseIdAndUserIdOrElseThrow(100L, course.getId(), student.getId())).thenReturn(session);
        when(practiceLogRepository.findAllByPracticeSessionIdOrderByIdAsc(100L)).thenReturn(logs);
        when(quizQuestionPoolApi.findPracticeSessionItems(eq(course.getId()), anyCollection(), eq(false))).thenReturn(poolItems.subList(0, 2));
        when(practiceLogRepository.completeSessionWithLogs(eq(100L), eq(1.0), eq(2.0), any(ZonedDateTime.class), eq(logs))).thenReturn(true);

        // Answer 1: selected option 0 (correct) -> score 1.0
        SubmittedAnswerFromLiveClientDTO answer1 = new MultipleChoiceSubmittedAnswerFromLiveClientDTO(new EntityIdRefDTO(poolItems.get(0).getId()), Set.of(new EntityIdRefDTO(0L)));
        // Answer 2: selected option 1 (incorrect) -> score 0.0
        SubmittedAnswerFromLiveClientDTO answer2 = new MultipleChoiceSubmittedAnswerFromLiveClientDTO(new EntityIdRefDTO(poolItems.get(1).getId()), Set.of(new EntityIdRefDTO(1L)));
        PracticeSubmissionDTO submission = new PracticeSubmissionDTO(List.of(answer1, answer2));

        PracticeSessionReviewDTO review = practiceQuizService.submitPracticeSession(course.getId(), 100L, student, submission);

        assertThat(review).isNotNull();
        assertThat(review.score()).isEqualTo(1.0);
        assertThat(review.maxPoints()).isEqualTo(2.0);
        assertThat(review.completedAt()).isNotNull();
        assertThat(review.questions()).hasSize(2);
        // Ensure question explanation is exposed in review
        assertThat(review.questions().getFirst().question().explanation()).isEqualTo("Explanation");

        verify(practiceLogRepository).completeSessionWithLogs(eq(100L), eq(1.0), eq(2.0), any(ZonedDateTime.class), eq(logs));
        verify(practiceSessionRepository, never()).save(any(PracticeSession.class));
        assertThat(log1.getScore()).isEqualTo(1.0);
        assertThat(log2.getScore()).isEqualTo(0.0);
    }

    @Test
    void testSubmitRejectsWhenConcurrentSubmissionCompletedSessionFirst() {
        PracticeSession session = createUnfinishedSession();
        List<PracticeLog> logs = List.of(createLog(session, 1L, poolItems.getFirst().getId()));

        when(practiceSessionRepository.findByIdAndCourseIdAndUserIdOrElseThrow(100L, course.getId(), student.getId())).thenReturn(session);
        when(practiceLogRepository.findAllByPracticeSessionIdOrderByIdAsc(100L)).thenReturn(logs);
        when(quizQuestionPoolApi.findPracticeSessionItems(eq(course.getId()), anyCollection(), eq(false))).thenReturn(poolItems.subList(0, 1));
        when(practiceLogRepository.completeSessionWithLogs(eq(100L), eq(0.0), eq(1.0), any(ZonedDateTime.class), eq(logs))).thenReturn(false);

        assertThatThrownBy(() -> practiceQuizService.submitPracticeSession(course.getId(), 100L, student, new PracticeSubmissionDTO(List.of())))
                .isInstanceOf(BadRequestAlertException.class).hasMessageContaining("already been completed");
    }

    @Test
    void testSubmitAndReviewSkipQuestionsWhosePoolItemWasDeleted() {
        PracticeSession session = createUnfinishedSession();
        PracticeLog kept = createLog(session, 1L, poolItems.getFirst().getId());
        PracticeLog deleted = createLog(session, 2L, 999L);
        List<PracticeLog> logs = List.of(kept, deleted);

        when(practiceSessionRepository.findByIdAndCourseIdAndUserIdOrElseThrow(100L, course.getId(), student.getId())).thenReturn(session);
        when(practiceLogRepository.findAllByPracticeSessionIdOrderByIdAsc(100L)).thenReturn(logs);
        when(quizQuestionPoolApi.findPracticeSessionItems(eq(course.getId()), anyCollection(), eq(false))).thenReturn(poolItems.subList(0, 1));
        when(practiceLogRepository.completeSessionWithLogs(eq(100L), eq(0.0), eq(1.0), any(ZonedDateTime.class), eq(logs))).thenReturn(true);

        PracticeSessionReviewDTO review = practiceQuizService.submitPracticeSession(course.getId(), 100L, student, new PracticeSubmissionDTO(List.of()));

        assertThat(review.maxPoints()).isEqualTo(1.0);
        assertThat(review.questions()).hasSize(1);
        assertThat(review.questions().getFirst().question()).isNotNull();

        when(quizQuestionPoolApi.findPracticeSessionItems(eq(course.getId()), anyCollection(), eq(true))).thenReturn(poolItems.subList(0, 1));
        PracticeSessionReviewDTO laterReview = practiceQuizService.getPracticeSessionForReview(course.getId(), 100L, student);
        assertThat(laterReview.questions()).hasSize(1);
        assertThat(laterReview.questions().getFirst().question().id()).isEqualTo(poolItems.getFirst().getId());
    }

    @Test
    void testGetUnfinishedSessionReturnsSelectedSessionWithoutSolutions() {
        PracticeSession session = createUnfinishedSession();
        List<PracticeLog> logs = List.of(createLog(session, 1L, poolItems.getFirst().getId()));

        when(practiceSessionRepository.findByIdAndCourseIdAndUserIdOrElseThrow(100L, course.getId(), student.getId())).thenReturn(session);
        when(practiceLogRepository.findAllByPracticeSessionIdOrderByIdAsc(100L)).thenReturn(logs);
        when(quizQuestionPoolApi.findPracticeSessionItems(eq(course.getId()), anyCollection(), eq(false))).thenReturn(poolItems.subList(0, 1));

        PracticeSessionDTO resumed = practiceQuizService.getUnfinishedSession(course.getId(), 100L, student);

        assertThat(resumed.id()).isEqualTo(100L);
        assertThat(resumed.questions()).hasSize(1);
        assertThat(resumed.questions().getFirst().explanation()).isNull();
    }

    @Test
    void testGetUnfinishedSessionRejectsCompletedSession() {
        PracticeSession session = createUnfinishedSession();
        session.setCompletedAt(ZonedDateTime.now());
        when(practiceSessionRepository.findByIdAndCourseIdAndUserIdOrElseThrow(100L, course.getId(), student.getId())).thenReturn(session);

        assertThatThrownBy(() -> practiceQuizService.getUnfinishedSession(course.getId(), 100L, student)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("already been completed");
    }

    private PracticeSession createUnfinishedSession() {
        PracticeSession session = new PracticeSession();
        session.setId(100L);
        session.setUser(student);
        session.setCourse(course);
        session.setStartTime(ZonedDateTime.now().minusMinutes(10));
        return session;
    }

    private static PracticeLog createLog(PracticeSession session, long id, long poolItemId) {
        PracticeLog log = new PracticeLog();
        log.setId(id);
        log.setPracticeSession(session);
        log.setPoolItemId(poolItemId);
        return log;
    }

    @Test
    void testSubmitKeepsSessionOpenWhenPoolIsUnavailable() {
        PracticeQuizService serviceWithoutPool = new PracticeQuizService(practiceSessionRepository, practiceLogRepository, Optional.empty(), jsonMapper,
                practiceCompetencyStateService, PracticeSelectionStrategyType.UNIFORM.createStrategy(SETTINGS), SETTINGS);

        assertThatThrownBy(() -> serviceWithoutPool.submitPracticeSession(course.getId(), 100L, student, new PracticeSubmissionDTO(List.of())))
                .isInstanceOf(AccessForbiddenException.class);

        verify(practiceLogRepository, never()).completeSessionWithLogs(anyLong(), anyDouble(), anyDouble(), any(), anyList());
    }

    @Test
    void testSubmitAlreadyCompletedSessionThrowsBadRequest() {
        PracticeSession session = new PracticeSession();
        session.setId(100L);
        session.setUser(student);
        session.setCourse(course);
        session.setCompletedAt(ZonedDateTime.now());

        when(practiceSessionRepository.findByIdAndCourseIdAndUserIdOrElseThrow(100L, course.getId(), student.getId())).thenReturn(session);

        assertThatThrownBy(() -> practiceQuizService.submitPracticeSession(course.getId(), 100L, student, new PracticeSubmissionDTO(List.of())))
                .isInstanceOf(BadRequestAlertException.class).hasMessageContaining("already been completed");

        verify(practiceLogRepository, never()).saveAll(anyList());
    }

    @Test
    void testReviewUnfinishedSessionThrowsBadRequest() {
        PracticeSession session = new PracticeSession();
        session.setId(100L);
        session.setUser(student);
        session.setCourse(course);
        session.setCompletedAt(null);

        when(practiceSessionRepository.findByIdAndCourseIdAndUserIdOrElseThrow(100L, course.getId(), student.getId())).thenReturn(session);

        assertThatThrownBy(() -> practiceQuizService.getPracticeSessionForReview(course.getId(), 100L, student)).isInstanceOf(BadRequestAlertException.class)
                .hasMessageContaining("not completed yet");
    }

    @Test
    void testGetPracticeSessionsForStudent() {
        PracticeSession session = new PracticeSession();
        session.setId(100L);
        session.setUser(student);
        session.setCourse(course);
        session.setStartTime(ZonedDateTime.now());
        session.setCompletedAt(ZonedDateTime.now());
        session.setScore(8.0);
        session.setMaxPoints(10.0);

        when(practiceSessionRepository.findAllByUserIdAndCourseIdOrderByStartTimeDesc(student.getId(), course.getId())).thenReturn(List.of(session));

        List<PracticeSessionSummaryDTO> summaries = practiceQuizService.getPracticeSessionsForStudent(course.getId(), student);

        assertThat(summaries).hasSize(1);
        assertThat(summaries.get(0).id()).isEqualTo(100L);
        assertThat(summaries.get(0).score()).isEqualTo(8.0);
        assertThat(summaries.get(0).completed()).isTrue();
    }
}
