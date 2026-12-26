package de.tum.cit.aet.artemis.quiz.exception;

/** Marks a failure while scoring one submission so the evaluator can retry the other submissions in the batch. */
public class QuizEvaluationException extends RuntimeException {

    public QuizEvaluationException(long submissionId, RuntimeException cause) {
        super("Could not score quiz submission " + submissionId, cause);
    }
}
