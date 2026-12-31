package de.tum.cit.aet.artemis.quiz.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import jakarta.persistence.LockModeType;

import org.hibernate.exception.ConstraintViolationException;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.domain.SubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.dto.result.ResultOfSubmissionDTO;
import de.tum.cit.aet.artemis.quiz.dto.submission.EvaluatedQuizSubmissionRowDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.SubmittedAnswerRowDTO;
import de.tum.cit.aet.artemis.quiz.exception.QuizEvaluationException;
import de.tum.cit.aet.artemis.quiz.exception.QuizSubmissionException;

/**
 * Spring Data JPA repository for the QuizSubmission entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface QuizSubmissionRepository extends ArtemisJpaRepository<QuizSubmission, Long> {

    /**
     * As before, a sole submission is eligible regardless of its date. With multiple submissions only the
     * highest id submitted by the deadline is eligible. A rated result on any submission excludes the participation.
     *
     * @param exerciseId quiz being evaluated
     * @return submission ids in a stable order for bounded evaluation transactions
     */
    @Query("""
            SELECT s.id
            FROM StudentParticipation p
                JOIN p.exercise exercise
                JOIN p.submissions s
            WHERE exercise.id = :exerciseId
                AND p.testRun IS NOT TRUE
                AND NOT EXISTS (SELECT r.id FROM Result r WHERE r.submission.participation = p AND r.rated = TRUE)
                AND (NOT EXISTS (SELECT other.id FROM p.submissions other WHERE other.id <> s.id)
                    OR s.id = (SELECT MAX(candidate.id) FROM p.submissions candidate
                        WHERE exercise.dueDate IS NULL OR candidate.submissionDate <= exercise.dueDate))
            ORDER BY s.id
            """)
    List<Long> findEvaluationCandidates(long exerciseId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT s.id
            FROM QuizSubmission s
            WHERE s.id IN :ids
            ORDER BY s.id
            """)
    List<Long> lockSubmissionIds(List<Long> ids);

    @Query("""
            SELECT s.id
            FROM QuizSubmission s
            WHERE s.id IN :ids
                AND s.participation.exercise.id = :exerciseId
                AND s.participation.testRun IS NOT TRUE
                AND NOT EXISTS (SELECT r.id FROM Result r WHERE r.submission.participation = s.participation AND r.rated = TRUE)
            """)
    List<Long> findUnratedIdsForEvaluation(long exerciseId, List<Long> ids);

    @EntityGraph(attributePaths = { "submittedAnswers.quizQuestion", "results" })
    List<QuizSubmission> findForEvaluationByIdIn(List<Long> ids);

    /**
     * Recheck eligibility after acquiring the submission rows in id order. A competing evaluation can have
     * finished since candidate selection. Managed answer scores and new results are flushed together.
     *
     * @param quiz quiz with questions
     * @param ids  bounded batch of candidate submission ids
     * @return number of new results
     */
    @Transactional
    default int evaluateBatch(QuizExercise quiz, List<Long> ids) {
        var locked = lockSubmissionIds(ids);
        if (locked.isEmpty()) {
            return 0;
        }
        var unrated = findUnratedIdsForEvaluation(quiz.getId(), locked);
        if (unrated.isEmpty()) {
            return 0;
        }
        var submissions = findForEvaluationByIdIn(unrated);
        for (var submission : submissions) {
            var result = new Result().rated(true).assessmentType(AssessmentType.AUTOMATIC).completionDate(ZonedDateTime.now());
            result.setExerciseId(quiz.getId());
            submission.addResult(result);
            try {
                submission.calculateAndUpdateScores(quiz.getQuizQuestions());
                result.evaluateQuizSubmission(quiz);
            }
            catch (RuntimeException failure) {
                throw new QuizEvaluationException(submission.getId(), failure);
            }
        }
        return submissions.size();
    }

    /**
     * Take a write lock on the submission row, so that the requests which replace its answers run one after the other.
     * The lock is held until the surrounding transaction ends, see {@link #replaceAnswersOfUnsubmittedSubmission}.
     *
     * @param submissionId the id of the submission to lock
     * @return the locked submission, if it exists
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT submission
            FROM QuizSubmission submission
            WHERE submission.id = :submissionId
            """)
    Optional<QuizSubmission> findByIdWithWriteLock(@Param("submissionId") long submissionId);

    /**
     * Save the answers of a submission that is saved or submitted by the student in the live mode, one request after the
     * other per submission. A client saves the answers while the student works and submits them at the end, and the two
     * requests can reach the server at the same time. The one that is saved last has to win, and a save that waited for
     * the submit is rejected, as the quiz is submitted by then and cannot be changed any more. Only the lock gives that:
     * without it, a save that was checked before the submit and is stored after it would write {@code submitted = false}
     * over the submit.
     * <p>
     * The stored answers are updated, not replaced: an answer to a question the submission already has an answer for
     * is written to that row, see {@link QuizSubmission#adoptIdsOfStoredAnswers}. The state is read after the lock is
     * taken, so a request that waited for another one sees what it stored.
     *
     * @param submission the submission with the new answers, carrying the id of the stored submission
     * @return the stored submission
     * @throws QuizSubmissionException if the stored submission has been submitted already
     */
    @Transactional // ok: the lock, the check and the replacement of the answers are only correct as one unit
    default QuizSubmission replaceAnswersOfUnsubmittedSubmission(QuizSubmission submission) throws QuizSubmissionException {
        var stored = getValueElseThrow(findByIdWithWriteLock(submission.getId()), submission.getId());
        if (stored.isSubmitted()) {
            throw new QuizSubmissionException("You have already submitted the quiz");
        }
        Map<Long, Long> storedAnswerIdByQuestionId = new HashMap<>();
        for (SubmittedAnswer storedAnswer : stored.getSubmittedAnswers()) {
            // several stored answers to one question can only come from before the unique index: the latest one is updated, the others are removed by the save
            if (storedAnswer.getQuizQuestion() != null) {
                storedAnswerIdByQuestionId.merge(storedAnswer.getQuizQuestion().getId(), storedAnswer.getId(), Math::max);
            }
        }
        submission.adoptIdsOfStoredAnswers(storedAnswerIdByQuestionId);
        return save(submission);
    }

    @EntityGraph(attributePaths = { "submittedAnswers.quizQuestion" })
    Optional<QuizSubmission> findWithAnswersForExamSaveById(long id);

    /**
     * Update existing answers in the same persistence context without merging question and participation graphs. Each attempt has
     * its own transaction so that a retry sees the winning save, even after a constraint violation.
     *
     * @param submission incoming submission, already checked against its participation
     * @return the stored submission
     */
    @Transactional
    default QuizSubmission saveExamAnswerAttempt(QuizSubmission submission) {
        if (submission.getId() != null) {
            // Lock only this submission, then read the answers in a separate statement. A concurrent save can add a
            // different question without violating uniqueness. A waiting replacement must see that row to remove it.
            lockSubmissionIds(List.of(submission.getId()));
            var stored = findWithAnswersForExamSaveById(submission.getId());
            if (stored.isPresent()) {
                var target = stored.get();
                target.updateExamAnswers(submission);
                return target;
            }
        }
        submission.adoptIdsOfStoredAnswers(Map.of());
        return save(submission);
    }

    /**
     * Replace the complete set of answers for an exam autosave or final hand-in. Read the stored answers inside each
     * attempt so a retry never uses stale answer ids. Retry only unique constraint violations and concurrency failures.
     *
     * @param submission the submission with the new answers
     * @return the stored submission
     */
    default QuizSubmission saveUpdatingStoredAnswers(QuizSubmission submission) {
        final int maximumAttempts = 3;
        for (int attempt = 1;; attempt++) {
            try {
                return saveExamAnswerAttempt(submission);
            }
            catch (DataIntegrityViolationException e) {
                if (attempt == maximumAttempts || !isUniqueConstraintViolation(e)) {
                    throw e;
                }
            }
            catch (ConcurrencyFailureException e) {
                if (attempt == maximumAttempts) {
                    throw e;
                }
            }
        }
    }

    private static boolean isUniqueConstraintViolation(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation && violation.getKind() == ConstraintViolationException.ConstraintKind.UNIQUE) {
                return true;
            }
        }
        return false;
    }

    @Query("""
            SELECT DISTINCT submission
            FROM QuizSubmission submission
                LEFT JOIN FETCH submission.submittedAnswers
                LEFT JOIN FETCH submission.results r
                LEFT JOIN FETCH r.feedbacks
                LEFT JOIN FETCH r.assessor
            WHERE submission.id = :submissionId
            """)
    Optional<QuizSubmission> findWithEagerResultAndFeedbackById(@Param("submissionId") long submissionId);

    // The live client works on the oldest submission, even when a newer one exists.
    @Query("""
            SELECT MIN(s.id)
            FROM StudentParticipation p
                JOIN p.submissions s
            WHERE p.exercise.id = :exerciseId AND TYPE(s) = QuizSubmission
            GROUP BY p.id
            ORDER BY MIN(s.id)
            """)
    List<Long> findLiveSubmissionIds(long exerciseId);

    @Query("""
            SELECT s
            FROM QuizSubmission s
                JOIN FETCH s.participation p
                LEFT JOIN FETCH p.student
                LEFT JOIN FETCH s.submittedAnswers a
                LEFT JOIN FETCH a.quizQuestion
                LEFT JOIN FETCH s.results
            WHERE s.id IN :ids AND p.exercise.id = :exerciseId
            ORDER BY s.id
            """)
    List<QuizSubmission> findLiveSubmissionsForGrading(long exerciseId, List<Long> ids);

    /**
     * Grade live submissions while their answers and participations are managed. The submission cascades the
     * new result at flush. The caller can publish it with the generated ID once the batch has committed.
     *
     * @param quiz quiz with questions and solutions
     * @param ids  oldest live submission IDs in this batch
     * @return the newly persisted results with their submissions
     */
    @Transactional
    default List<Result> gradeLiveBatch(QuizExercise quiz, List<Long> ids) {
        var submissions = findLiveSubmissionsForGrading(quiz.getId(), ids);
        return submissions.stream().map(submission -> {
            if (submission.isSubmitted()) {
                if (submission.getType() == null) {
                    submission.setType(SubmissionType.MANUAL);
                }
            }
            else if (quiz.isQuizEnded()) {
                submission.setSubmitted(true);
                submission.setType(SubmissionType.TIMEOUT);
                submission.setSubmissionDate(ZonedDateTime.now());
            }
            submission.getParticipation().setInitializationState(InitializationState.FINISHED);
            submission.calculateAndUpdateScores(quiz.getQuizQuestions());
            var result = new Result().rated(true).assessmentType(AssessmentType.AUTOMATIC).completionDate(submission.getSubmissionDate());
            result.setExerciseId(quiz.getId());
            result.setScore(quiz.getScoreForPoints(submission.getScoreInPoints()), quiz.getCourseViaExerciseGroupOrCourseMember());
            submission.addResult(result);
            return result;
        }).toList();
    }

    record QuizEntry(QuizSubmission submission, @Nullable Result result) {
    }

    // Limit the IDs before joining the collection. Without a rated result the oldest submission is the live one.
    @Query("""
            SELECT new de.tum.cit.aet.artemis.quiz.repository.QuizSubmissionRepository$QuizEntry(s, r)
            FROM (
                SELECT sub.id AS submissionId, rated.id AS resultId
                FROM QuizSubmission sub LEFT JOIN sub.results rated ON rated.rated = TRUE
                WHERE sub.participation.id = :participationId
                ORDER BY CASE WHEN rated.id IS NULL THEN 1 ELSE 0 END, rated.completionDate DESC, sub.id
                LIMIT 1
            ) selected
                JOIN QuizSubmission s ON s.id = selected.submissionId
                LEFT JOIN Result r ON r.id = selected.resultId
                LEFT JOIN FETCH s.submittedAnswers
            """)
    List<QuizEntry> findQuizEntry(long participationId);

    @EntityGraph(type = LOAD, attributePaths = { "submittedAnswers" })
    QuizSubmission findWithEagerSubmittedAnswersById(long submissionId);

    /**
     * @param participationId  the participation of the student
     * @param includingUnrated true for a practice participation, whose results are unrated
     * @return the latest result and the id of its submission
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.quiz.dto.result.ResultOfSubmissionDTO(r.submission.id,
                new de.tum.cit.aet.artemis.quiz.dto.result.ResultAfterEvaluationDTO(r.id, r.completionDate, r.successful, r.score, COALESCE(r.rated, FALSE), r.assessmentType))
            FROM Result r
            WHERE r.submission.participation.id = :participationId
                AND (r.rated = TRUE OR :includingUnrated = TRUE)
            ORDER BY r.completionDate DESC
            LIMIT 1
            """)
    Optional<ResultOfSubmissionDTO> findLatestEvaluation(long participationId, boolean includingUnrated);

    @Query("""
            SELECT MIN(s.id)
            FROM QuizSubmission s
            WHERE s.participation.id = :participationId
            """)
    Optional<Long> findOldestIdByParticipationId(long participationId);

    @Query("""
            SELECT s.id, COALESCE(s.submitted, FALSE), s.type, s.submissionDate, s.scoreInPoints
            FROM QuizSubmission s
            WHERE s.id = :submissionId
            """)
    Optional<EvaluatedQuizSubmissionRowDTO> findEvaluatedById(long submissionId);

    @Query("""
            SELECT answer.id, answer.scoreInPoints, answer.quizQuestion.id, answer.selection
            FROM SubmittedAnswer answer
            WHERE answer.submission.id = :submissionId
            """)
    List<SubmittedAnswerRowDTO> findSubmittedAnswersBySubmissionId(long submissionId);

    /**
     * Get the submissions of a quiz exercise that have no result, with their submitted answers. Re-evaluation reaches submissions through their results, so it
     * loads these separately, for example a submission whose only result an instructor deleted.
     *
     * @param exerciseId the id of the quiz exercise
     * @return the submissions of the exercise without a result
     */
    @Query("""
            SELECT DISTINCT submission
            FROM QuizSubmission submission
                JOIN submission.participation participation
                LEFT JOIN FETCH submission.submittedAnswers
            WHERE participation.exercise.id = :exerciseId
                AND submission.results IS EMPTY
            """)
    List<QuizSubmission> findWithEagerSubmittedAnswersWithoutResultsByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Retrieve QuizSubmission for given quiz batch and studentLogin
     *
     * @param quizBatchId  the id of the quiz batch for which QuizSubmission is to be retrieved
     * @param studentLogin the login of the student for which QuizSubmission is to be retrieved
     * @return QuizSubmission for given quiz batch and studentLogin
     */
    @Query("""
            SELECT submission
            FROM QuizSubmission submission
                JOIN QuizBatch quizBatch ON submission.quizBatch = quizBatch.id
                JOIN TREAT(submission.participation AS StudentParticipation) participation
            WHERE quizBatch.id = :quizBatchId
                AND participation.student.login = :studentLogin
            """)
    Set<QuizSubmission> findAllByQuizBatchAndStudentLogin(@Param("quizBatchId") Long quizBatchId, @Param("studentLogin") String studentLogin);

    /**
     * All submissions a student has for a quiz in the participation that is graded, the oldest first. Practice submissions are not among them: they belong to a
     * participation of their own that is marked as a test run. A student has exactly one, which {@link #findByExerciseIdAndStudentLogin} relies on;
     * this reads all of them so that a student with more can be told apart from one without.
     *
     * @param exerciseId   the id of the quiz exercise
     * @param studentLogin the login of the student
     * @return the submissions of the student for the quiz, ordered by id
     */
    @Query("""
            SELECT submission
            FROM QuizSubmission submission
                LEFT JOIN TREAT(submission.participation AS StudentParticipation) participation
            WHERE participation.exercise.id = :exerciseId
                AND participation.student.login = :studentLogin
                AND participation.testRun = FALSE
            ORDER BY submission.id ASC
            """)
    List<QuizSubmission> findAllByExerciseIdAndStudentLoginOrderById(@Param("exerciseId") Long exerciseId, @Param("studentLogin") String studentLogin);

    /**
     * The submission a student works on in a quiz. This is the oldest one, so every request of the student, and the quiz the client received when it started,
     * agree on it. A student is meant to have exactly one submission per quiz. If there are more, they are still resolved here to the oldest instead of failing
     * every request of the student with a non-unique result, and they are reported so that they can be looked at.
     *
     * @param exerciseId   the id of the quiz exercise
     * @param studentLogin the login of the student
     * @return the oldest submission of the student for the quiz, empty if there is none
     */
    default Optional<QuizSubmission> findByExerciseIdAndStudentLogin(Long exerciseId, String studentLogin) {
        List<QuizSubmission> submissions = findAllByExerciseIdAndStudentLoginOrderById(exerciseId, studentLogin);
        if (submissions.size() > 1) {
            LoggerFactory.getLogger(QuizSubmissionRepository.class).warn("Student {} has {} submissions for quiz {}; using the oldest, {}", studentLogin, submissions.size(),
                    exerciseId, submissions.getFirst().getId());
        }
        return submissions.stream().findFirst();
    }

    /**
     * Check whether the submission with the given id belongs to the given participation. The exam quiz save uses it before a
     * client-supplied submission id drives a merge, so the id cannot name a row of another participation.
     *
     * @param submissionId    the id of the submission to validate
     * @param participationId the participation the submission must belong to
     * @return {@code true} if a submission with that id exists in the given participation
     */
    boolean existsByIdAndParticipationId(long submissionId, long participationId);
}
