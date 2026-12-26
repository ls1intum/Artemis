package de.tum.cit.aet.artemis.exam.domain;

/**
 * A prominent notice printed on the cover of the exam summary document.
 */
public enum ExamSummaryNotice {

    /** The student exam was never submitted. Only an instructor can render such a document. */
    UNSUBMITTED,

    /** The instructor copy contains results that are not published to students yet. */
    INSTRUCTOR_COPY,

    /** The results are not published yet, so the document contains no scores, feedback or quiz solutions. */
    RESULTS_NOT_PUBLISHED,

    /** The student exam is a test run of an instructor. */
    TEST_RUN,

    /** The points of a practice exam leave out the exercises that are assessed manually. */
    PARTIAL_PRACTICE_RESULT,

    /** Builds of a practice exam are still running, so there are no total points and no grade yet. */
    AUTOMATIC_RESULTS_PENDING,

    /** The source of the bonus is still being assessed, so the grade does not include the bonus yet. */
    BONUS_PENDING
}
