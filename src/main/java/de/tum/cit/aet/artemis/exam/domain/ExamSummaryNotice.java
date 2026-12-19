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
    TEST_RUN
}
