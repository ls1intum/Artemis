package de.tum.cit.aet.artemis.quiz.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;

import de.tum.cit.aet.artemis.core.util.TimeLogUtil;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.repository.QuizExerciseRepository;
import de.tum.cit.aet.artemis.quiz.repository.QuizSubmissionRepository;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class QuizResultService {

    private static final Logger log = LoggerFactory.getLogger(QuizResultService.class);

    private static final int EVALUATION_BATCH_SIZE = 100;

    private final QuizExerciseRepository quizExerciseRepository;

    private final QuizStatisticsService quizStatisticsService;

    private final QuizSubmissionRepository quizSubmissionRepository;

    public QuizResultService(QuizExerciseRepository quizExerciseRepository, QuizStatisticsService quizStatisticsService, QuizSubmissionRepository quizSubmissionRepository) {
        this.quizExerciseRepository = quizExerciseRepository;
        this.quizStatisticsService = quizStatisticsService;
        this.quizSubmissionRepository = quizSubmissionRepository;
    }

    /**
     * Evaluates every submission of the given quiz and notifies open statistics pages once after the batch.
     *
     * @param quizExerciseId the id of the quiz exercise to evaluate
     */
    public void evaluateQuiz(@NonNull Long quizExerciseId) {
        long start = System.nanoTime();
        log.info("Starting quiz evaluation for quiz {}", quizExerciseId);
        QuizExercise quizExercise = quizExerciseRepository.findByIdWithQuestionsElseThrow(quizExerciseId);
        var ids = quizSubmissionRepository.findEvaluationCandidates(quizExerciseId);
        int created = 0;
        for (int startIndex = 0; startIndex < ids.size(); startIndex += EVALUATION_BATCH_SIZE) {
            created += evaluateBatch(quizExercise, ids.subList(startIndex, Math.min(startIndex + EVALUATION_BATCH_SIZE, ids.size())));
        }
        log.info("Quiz evaluation for quiz {} finished after {} with {} created results", quizExerciseId, TimeLogUtil.formatDurationFrom(start), created);
        if (created > 0) {
            quizStatisticsService.notifyStatisticsChanged(quizExerciseId);
        }
    }

    private int evaluateBatch(QuizExercise quiz, List<Long> submissionIds) {
        try {
            return quizSubmissionRepository.evaluateBatch(quiz, submissionIds);
        }
        catch (DataAccessResourceFailureException | TransientDataAccessException | TransactionException unavailable) {
            // Retrying every submission separately would amplify a database outage or lock timeout.
            throw unavailable;
        }
        catch (RuntimeException failure) {
            // A failed transaction leaves no partial scores. Retry smaller groups until the bad submission is isolated.
            if (submissionIds.size() == 1) {
                log.error("Failed to evaluate submission {} of quiz {}", submissionIds.getFirst(), quiz.getId(), failure);
                return 0;
            }
            int middle = submissionIds.size() / 2;
            return evaluateBatch(quiz, submissionIds.subList(0, middle)) + evaluateBatch(quiz, submissionIds.subList(middle, submissionIds.size()));
        }
    }
}
