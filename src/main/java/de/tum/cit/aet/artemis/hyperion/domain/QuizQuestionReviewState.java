package de.tum.cit.aet.artemis.hyperion.domain;

/**
 * An instructor's decision on a pool question. Questions are used by default: an instructor only excludes the questions that should not
 * be used.
 */
public enum QuizQuestionReviewState {

    /** No instructor excluded the question: it is used in practice and quizzes unless the filter rejected it. */
    PENDING,

    /**
     * An instructor approved the question while the pool still asked for approval. It is used and shown like a {@link #PENDING} question;
     * the state stays stored so that the approval is not lost and the previous version still reads it after a rollback. Instructors can no
     * longer set it.
     */
    APPROVED,

    /** An instructor excluded the question from practice and quizzes. */
    EXCLUDED
}
