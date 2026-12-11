package de.tum.cit.aet.artemis.atlas.service.practice;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.practice.PracticeLog;
import de.tum.cit.aet.artemis.atlas.domain.practice.PracticeSession;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeAnswerOptionDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeQuestionDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeQuestionReviewDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeSessionDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeSessionReviewDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeSessionSummaryDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeSubmissionDTO;
import de.tum.cit.aet.artemis.atlas.repository.PracticeLogRepository;
import de.tum.cit.aet.artemis.atlas.repository.PracticeSessionRepository;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeCompetencyState;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeQuestionSelectionInput;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeQuestionSelectionStrategy;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeSelectionStrategyType;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionInputType;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.api.QuizQuestionPoolApi;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.EntityIdRefDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.MultipleChoiceSubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.SubmittedAnswerFromLiveClientDTO;

/**
 * Service managing on-demand practice quiz delivery and logging from Hyperion's AI Quiz Question Pool.
 * Assembles quizzes with the {@link PracticeQuestionSelectionStrategy} configured in {@code artemis.atlas.practice.selection-strategy},
 * and records all practice attempts in strict isolation from Atlas competency mastery and core grades.
 */
@Service
@Conditional(AtlasEnabled.class)
@Lazy
public class PracticeQuizService {

    private static final Logger log = LoggerFactory.getLogger(PracticeQuizService.class);

    public static final int DEFAULT_PRACTICE_QUIZ_SIZE = 10;

    private final PracticeSessionRepository practiceSessionRepository;

    private final PracticeLogRepository practiceLogRepository;

    private final Optional<QuizQuestionPoolApi> quizQuestionPoolApi;

    private final JsonMapper jsonMapper;

    private final PracticeCompetencyStateService practiceCompetencyStateService;

    /**
     * The one place that decides which strategy selects the questions of a new practice quiz.
     */
    private final PracticeQuestionSelectionStrategy selectionStrategy;

    private final SignalSource signalSource;

    public PracticeQuizService(PracticeSessionRepository practiceSessionRepository, PracticeLogRepository practiceLogRepository, Optional<QuizQuestionPoolApi> quizQuestionPoolApi,
            JsonMapper jsonMapper, PracticeCompetencyStateService practiceCompetencyStateService,
            @Value("${artemis.atlas.practice.selection-strategy:UNIFORM}") PracticeSelectionStrategyType selectionStrategyType,
            @Value("${artemis.atlas.practice.signal-source:MASTERY}") SignalSource signalSource,
            @Value("${artemis.atlas.practice.weakest-first.target-competencies:2}") int targetCompetencies) {
        this.practiceSessionRepository = practiceSessionRepository;
        this.practiceLogRepository = practiceLogRepository;
        this.quizQuestionPoolApi = quizQuestionPoolApi;
        this.jsonMapper = jsonMapper;
        this.practiceCompetencyStateService = practiceCompetencyStateService;
        this.selectionStrategy = selectionStrategyType.createStrategy(targetCompetencies);
        this.signalSource = signalSource;
    }

    private QuizQuestionPoolApi requireEnabledPool(long courseId) {
        return quizQuestionPoolApi.filter(pool -> pool.isStudentPracticeEnabled(courseId))
                .orElseThrow(() -> new AccessForbiddenException("Student practice is disabled for this course."));
    }

    /**
     * Checks readiness without loading or exposing question data.
     *
     * @param courseId the ID of the course
     * @return whether the course has released questions eligible for a new practice session
     */
    public boolean hasPracticeQuestions(long courseId) {
        return requireEnabledPool(courseId).hasPracticeEligibleQuestions(courseId);
    }

    /**
     * Starts an on-demand practice quiz session with questions allocated from the AI question pool.
     *
     * @param user   the student requesting practice
     * @param course the course for which practice is requested
     * @return the created practice session DTO with solution-hidden questions
     */
    public PracticeSessionDTO startPracticeSession(User user, Course course) {
        List<QuizQuestionPoolCandidateDTO> availableCandidates = requireEnabledPool(course.getId()).getPracticeEligibleQuestionCandidates(course.getId());
        if (availableCandidates.isEmpty()) {
            throw new BadRequestAlertException("No quiz questions available in the question pool for this course", "practiceQuiz", "noQuestionsAvailable", true);
        }

        boolean adaptive = selectionStrategy.requiredInputs().contains(SelectionInputType.COMPETENCY_SIGNALS);
        List<PracticeCompetencyState> competencyStates = practiceCompetencyStateService.loadCompetencyStates(course.getId(), user, signalSource, adaptive);
        // The seed only makes a selection reproducible; it is not security relevant
        PracticeQuestionSelectionInput selectionInput = new PracticeQuestionSelectionInput(availableCandidates, Math.min(DEFAULT_PRACTICE_QUIZ_SIZE, availableCandidates.size()),
                competencyStates, ThreadLocalRandom.current().nextLong(), Instant.now());
        List<QuizQuestionPoolCandidateDTO> allocatedCandidates = selectionStrategy.select(selectionInput);
        requireValidSelection(selectionInput, allocatedCandidates);
        if (log.isDebugEnabled()) {
            // The competency states are not logged, because next to the user they would expose the student's performance
            log.debug("Practice quiz for user {} in course {}: {} selected per competency {}", user.getId(), course.getId(), selectionStrategy.getClass().getSimpleName(),
                    allocatedCandidates.stream().collect(Collectors.groupingBy(QuizQuestionPoolCandidateDTO::competencyId, TreeMap::new, Collectors.counting())));
        }
        if (allocatedCandidates.isEmpty()) {
            // Safeguard: the strategy found no candidate of a competency with a state
            throw new BadRequestAlertException("No quiz questions available in the question pool for this course", "practiceQuiz", "noQuestionsAvailable", true);
        }

        PracticeSession session = new PracticeSession();
        session.setUser(user);
        session.setCourse(course);
        session.setStartTime(ZonedDateTime.now());

        List<PracticeLog> logs = new ArrayList<>();
        for (QuizQuestionPoolCandidateDTO candidate : allocatedCandidates) {
            PracticeLog logEntry = new PracticeLog();
            logEntry.setPoolItemId(candidate.id());
            logEntry.setCompetencyId(candidate.competencyId());
            logEntry.setDifficulty(candidate.difficulty() != null ? candidate.difficulty().name() : null);
            logEntry.setAdaptive(adaptive);
            session.addLog(logEntry);
            logs.add(logEntry);
        }

        // Saving the new session also inserts its logs, so a session is never stored without its questions
        PracticeSession savedSession = practiceSessionRepository.save(session);

        return toActiveSessionDTO(savedSession, logs);
    }

    /**
     * Checks that a strategy kept its contract, so that a faulty strategy can never store an unexpected quiz.
     *
     * @param input    the input the strategy received
     * @param selected the candidates the strategy selected
     * @throws IllegalStateException if the selection is missing, larger than the quiz size, contains a duplicate or a candidate that is not part of the input
     */
    static void requireValidSelection(PracticeQuestionSelectionInput input, List<QuizQuestionPoolCandidateDTO> selected) {
        if (selected == null) {
            throw new IllegalStateException("The practice question selection strategy returned no selection");
        }
        if (selected.size() > input.quizSize()) {
            throw new IllegalStateException("The practice question selection strategy selected " + selected.size() + " questions for a quiz of size " + input.quizSize());
        }
        Set<QuizQuestionPoolCandidateDTO> candidates = new HashSet<>(input.candidates());
        Set<QuizQuestionPoolCandidateDTO> seen = new HashSet<>();
        for (QuizQuestionPoolCandidateDTO candidate : selected) {
            if (!candidates.contains(candidate)) {
                throw new IllegalStateException("The practice question selection strategy selected a question that is not a candidate: " + candidate);
            }
            if (!seen.add(candidate)) {
                throw new IllegalStateException("The practice question selection strategy selected a question twice: " + candidate);
            }
        }
    }

    /**
     * Submits student responses for a practice quiz session, computes scores, and records the responses.
     * Guaranteed never to modify Atlas competency mastery or core grade records.
     *
     * @param courseId      the ID of the course
     * @param sessionId     the ID of the practice session
     * @param user          the student submitting responses
     * @param submissionDTO the submitted answers
     * @return the review DTO with solutions, explanations, and scores
     */
    public PracticeSessionReviewDTO submitPracticeSession(long courseId, long sessionId, User user, PracticeSubmissionDTO submissionDTO) {
        requireEnabledPool(courseId);
        PracticeSession session = practiceSessionRepository.findByIdAndCourseIdAndUserIdOrElseThrow(sessionId, courseId, user.getId());
        if (session.getCompletedAt() != null) {
            throw new BadRequestAlertException("This practice session has already been completed", "practiceQuiz", "sessionAlreadyCompleted");
        }

        List<PracticeLog> logs = practiceLogRepository.findAllByPracticeSessionIdOrderByIdAsc(sessionId);
        if (logs.isEmpty()) {
            throw new EntityNotFoundException("No questions found for practice session " + sessionId);
        }

        Map<Long, SubmittedAnswerFromLiveClientDTO> answersByQuestionId = submissionDTO != null && submissionDTO.answers() != null
                ? submissionDTO.answers().stream().filter(a -> a != null && a.quizQuestion() != null && a.quizQuestion().id() != null).collect(
                        Collectors.toMap(a -> a.quizQuestion().id(), Function.identity(), (a1, a2) -> a1))
                : Map.of();

        double totalScore = 0.0;
        double maxPoints = 0.0;
        ZonedDateTime now = ZonedDateTime.now();
        List<PracticeQuestionReviewDTO> reviewQuestions = new ArrayList<>();
        Map<Long, QuizQuestionPoolItem> itemsById = findPoolItemsById(session, logs);

        for (PracticeLog logEntry : logs) {
            Long poolItemId = logEntry.getPoolItemId();
            PracticeQuestionDTO questionDTO = toPracticeQuestionDTO(itemsById.get(poolItemId), true);
            if (questionDTO == null) {
                // A withdrawn question is skipped when calculating the score and assembling the review.
                continue;
            }
            maxPoints += questionDTO.points();
            QuizQuestionPoolItem item = itemsById.get(poolItemId);

            SubmittedAnswerFromLiveClientDTO answerDto = answersByQuestionId.get(poolItemId);
            double questionScore = 0.0;
            String answerJson = null;

            if (answerDto != null) {
                questionScore = evaluatePoolQuestionAnswer(item, answerDto);
                try {
                    answerJson = jsonMapper.writeValueAsString(answerDto);
                }
                catch (Exception e) {
                    log.error("Failed to serialize submitted answer for question {}", poolItemId, e);
                }
            }

            totalScore += questionScore;
            logEntry.setScore(questionScore);
            logEntry.setSubmittedAnswer(answerJson);
            logEntry.setAnsweredAt(now);

            reviewQuestions.add(new PracticeQuestionReviewDTO(questionDTO, questionScore, answerJson));
        }

        if (!practiceLogRepository.completeSessionWithLogs(sessionId, totalScore, maxPoints, now, logs)) {
            // A concurrent submission of the same session completed it first
            throw new BadRequestAlertException("This practice session has already been completed", "practiceQuiz", "sessionAlreadyCompleted");
        }
        session.setScore(totalScore);
        session.setMaxPoints(maxPoints);
        session.setCompletedAt(now);

        return PracticeSessionReviewDTO.of(session, reviewQuestions);
    }

    /**
     * Evaluates whether the student's selected options match the correct answers for a pool item.
     *
     * @param item      the pool item
     * @param answerDto the submitted answer from the client
     * @return 1.0 if correct, 0.0 if not
     */
    public double evaluatePoolQuestionAnswer(QuizQuestionPoolItem item, SubmittedAnswerFromLiveClientDTO answerDto) {
        if (item.getQuestion() == null || !(answerDto instanceof MultipleChoiceSubmittedAnswerFromLiveClientDTO mcAnswer)) {
            return 0.0;
        }

        Set<Long> selectedIds = mcAnswer.selectedOptions() != null ? mcAnswer.selectedOptions().stream().map(EntityIdRefDTO::id).collect(Collectors.toSet()) : Set.of();

        List<GeneratedQuizAnswerOptionDTO> options = item.getQuestion().options();
        Set<Long> correctOptionIndices = new HashSet<>();
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).correct()) {
                correctOptionIndices.add((long) i);
            }
        }

        return selectedIds.equals(correctOptionIndices) ? 1.0 : 0.0;
    }

    /**
     * Retrieves an already completed practice session for student review, including questions, solutions, and explanations.
     * Verifies that the session belongs to the specified course and has actually been completed to prevent leaking solutions.
     *
     * @param courseId  the ID of the course
     * @param sessionId the ID of the practice session
     * @param user      the student reviewing the session
     * @return the review DTO
     */
    public PracticeSessionReviewDTO getPracticeSessionForReview(long courseId, long sessionId, User user) {
        requireEnabledPool(courseId);
        PracticeSession session = practiceSessionRepository.findByIdAndCourseIdAndUserIdOrElseThrow(sessionId, courseId, user.getId());
        if (session.getCompletedAt() == null) {
            throw new BadRequestAlertException("This practice session is not completed yet", "practiceQuiz", "sessionNotCompleted");
        }
        List<PracticeLog> logs = practiceLogRepository.findAllByPracticeSessionIdOrderByIdAsc(sessionId);
        Map<Long, QuizQuestionPoolItem> itemsById = findPoolItemsById(session, logs);

        // Only graded questions whose material is still visible belong in the completed review.
        List<PracticeQuestionReviewDTO> reviewQuestions = new ArrayList<>();
        for (PracticeLog logEntry : logs) {
            PracticeQuestionDTO questionDTO = toPracticeQuestionDTO(itemsById.get(logEntry.getPoolItemId()), true);
            if (questionDTO != null && logEntry.getScore() != null) {
                reviewQuestions.add(new PracticeQuestionReviewDTO(questionDTO, logEntry.getScore(), logEntry.getSubmittedAnswer()));
            }
        }

        return PracticeSessionReviewDTO.of(session, reviewQuestions);
    }

    /**
     * Lists summaries of all past practice sessions for the student in a course.
     *
     * @param courseId the ID of the course
     * @param user     the student requesting history
     * @return list of session summaries
     */
    public List<PracticeSessionSummaryDTO> getPracticeSessionsForStudent(long courseId, User user) {
        requireEnabledPool(courseId);
        List<PracticeSession> sessions = practiceSessionRepository.findAllByUserIdAndCourseIdOrderByStartTimeDesc(user.getId(), courseId);
        return sessions.stream().map(PracticeSessionSummaryDTO::of).toList();
    }

    /**
     * Finds the latest in-progress practice session if one exists.
     *
     * @param courseId the ID of the course
     * @param user     the student
     * @return optional containing the active session DTO if present
     */
    public Optional<PracticeSessionDTO> getLatestUnfinishedSession(long courseId, User user) {
        requireEnabledPool(courseId);
        List<PracticeSession> sessions = practiceSessionRepository.findAllByUserIdAndCourseIdOrderByStartTimeDesc(user.getId(), courseId);
        Optional<PracticeSession> unfinished = sessions.stream().filter(s -> s.getCompletedAt() == null).findFirst();
        if (unfinished.isEmpty()) {
            return Optional.empty();
        }
        PracticeSession session = unfinished.get();
        return Optional.of(toActiveSessionDTO(session, practiceLogRepository.findAllByPracticeSessionIdOrderByIdAsc(session.getId())));
    }

    /**
     * Loads a specific unfinished practice session of the student so that it can be resumed, without solutions.
     *
     * @param courseId  the ID of the course
     * @param sessionId the ID of the practice session
     * @param user      the student
     * @return the session DTO with solution-hidden questions
     */
    public PracticeSessionDTO getUnfinishedSession(long courseId, long sessionId, User user) {
        requireEnabledPool(courseId);
        PracticeSession session = practiceSessionRepository.findByIdAndCourseIdAndUserIdOrElseThrow(sessionId, courseId, user.getId());
        if (session.getCompletedAt() != null) {
            throw new BadRequestAlertException("This practice session has already been completed", "practiceQuiz", "sessionAlreadyCompleted");
        }
        return toActiveSessionDTO(session, practiceLogRepository.findAllByPracticeSessionIdOrderByIdAsc(sessionId));
    }

    private PracticeSessionDTO toActiveSessionDTO(PracticeSession session, List<PracticeLog> logs) {
        Map<Long, QuizQuestionPoolItem> itemsById = findPoolItemsById(session, logs);
        List<PracticeQuestionDTO> questions = logs.stream().map(l -> toPracticeQuestionDTO(itemsById.get(l.getPoolItemId()), false)).filter(Objects::nonNull).toList();
        return PracticeSessionDTO.of(session, questions);
    }

    /**
     * Loads the session items whose source material is still visible to students.
     */
    private Map<Long, QuizQuestionPoolItem> findPoolItemsById(PracticeSession session, List<PracticeLog> logs) {
        if (logs.isEmpty()) {
            return Map.of();
        }
        List<Long> poolItemIds = logs.stream().map(PracticeLog::getPoolItemId).distinct().toList();
        return quizQuestionPoolApi.orElseThrow().findPracticeSessionItems(session.getCourse().getId(), poolItemIds, session.getCompletedAt() != null).stream()
                .collect(Collectors.toMap(QuizQuestionPoolItem::getId, Function.identity()));
    }

    /**
     * Converts a QuizQuestionPoolItem to a PracticeQuestionDTO, with or without solutions.
     *
     * @param item            the pool item
     * @param includeSolution whether to include isCorrect flags and explanations
     * @return the PracticeQuestionDTO
     */
    public PracticeQuestionDTO toPracticeQuestionDTO(QuizQuestionPoolItem item, boolean includeSolution) {
        if (item == null || item.getQuestion() == null) {
            return null;
        }

        GeneratedQuizQuestionDTO question = item.getQuestion();
        List<PracticeAnswerOptionDTO> optionDTOs = new ArrayList<>();
        List<GeneratedQuizAnswerOptionDTO> options = question.options();
        for (int i = 0; i < options.size(); i++) {
            GeneratedQuizAnswerOptionDTO opt = options.get(i);
            if (includeSolution) {
                optionDTOs.add(PracticeAnswerOptionDTO.withSolution(i, opt.text(), opt.hint(), opt.correct(), opt.explanation()));
            }
            else {
                optionDTOs.add(PracticeAnswerOptionDTO.withoutSolution(i, opt.text(), opt.hint()));
            }
        }

        boolean singleChoice = question.type() == QuizQuestionGenerationType.SINGLE_CHOICE;
        String explanation = includeSolution ? question.explanation() : null;

        return new PracticeQuestionDTO(item.getId(), question.title(), question.questionText(), question.hint(), explanation, 1.0, "multiple-choice", optionDTOs, singleChoice);
    }
}
