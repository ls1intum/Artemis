package de.tum.cit.aet.artemis.quiz.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.core.util.TimeLogUtil;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.exception.QuizEvaluationException;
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
        try (var evaluation = new QuizEvaluation(quizExercise)) {
            for (int startIndex = 0; startIndex < ids.size(); startIndex += EVALUATION_BATCH_SIZE) {
                evaluation.evaluateBatch(ids.subList(startIndex, Math.min(startIndex + EVALUATION_BATCH_SIZE, ids.size())));
            }
            log.info("Quiz evaluation for quiz {} finished after {} with {} created results", quizExerciseId, TimeLogUtil.formatDurationFrom(start), evaluation.created);
        }
    }

    /**
     * Each repository call commits independently. Record successful returns immediately, including the first half of a split.
     * Closing the evaluation notifies once even if a later commit fails and preserves that failure if notification also fails.
     */
    private final class QuizEvaluation implements AutoCloseable {

        private final QuizExercise quiz;

        private int created;

        private QuizEvaluation(QuizExercise quiz) {
            this.quiz = quiz;
        }

        private void evaluateBatch(List<Long> submissionIds) {
            try {
                created += quizSubmissionRepository.evaluateBatch(quiz, submissionIds);
            }
            catch (QuizEvaluationException failure) {
                // Only split a rolled-back batch for a scoring failure. Database and transaction failures must propagate.
                if (submissionIds.size() == 1) {
                    log.error("Failed to evaluate submission {} of quiz {}", submissionIds.getFirst(), quiz.getId(), failure);
                    return;
                }
                int middle = submissionIds.size() / 2;
                evaluateBatch(submissionIds.subList(0, middle));
                evaluateBatch(submissionIds.subList(middle, submissionIds.size()));
            }
        }

        @Override
        public void close() {
            if (created > 0) {
                quizStatisticsService.notifyStatisticsChanged(quiz.getId());
            }
        }
    }
}
