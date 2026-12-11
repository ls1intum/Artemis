package de.tum.cit.aet.artemis.hyperion.domain;

/**
 * An instructor's decision on a pool question. Questions are used by default: an instructor only excludes the questions that should not
 * be used. Whether an instructor reviewed a question is recorded apart from this decision, on the item.
 */
public enum QuizQuestionReviewState {

    /**
     * No instructor excluded the question: it is used in practice and quizzes unless the filter rejected it or, while the course uses only
     * reviewed questions, no instructor marked it as reviewed.
     */
    PENDING,

    /** An instructor excluded the question from practice and quizzes. */
    EXCLUDED
}
