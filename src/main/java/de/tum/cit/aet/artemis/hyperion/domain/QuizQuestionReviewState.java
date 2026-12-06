package de.tum.cit.aet.artemis.hyperion.domain;

/**
 * An instructor's decision on a pool question. Questions are used by default: an instructor only excludes the questions that should not
 * be used.
 */
public enum QuizQuestionReviewState {

    /** No instructor excluded the question: it is used in practice and quizzes unless the filter rejected it. */
    PENDING,

    /** An instructor excluded the question from practice and quizzes. */
    EXCLUDED
}
