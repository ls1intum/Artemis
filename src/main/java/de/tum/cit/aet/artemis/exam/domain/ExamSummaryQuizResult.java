package de.tum.cit.aet.artemis.exam.domain;

/** How to present the evaluation of one quiz in an exam summary. The same decision applies to the answers and their drawings. */
public enum ExamSummaryQuizResult {

    /** Results have not been published to the student. */
    HIDDEN,

    /** Results have been published, but this submission has no completed assessment. */
    MISSING,

    /** The reader may see the solutions and the evaluation. */
    VISIBLE
}
