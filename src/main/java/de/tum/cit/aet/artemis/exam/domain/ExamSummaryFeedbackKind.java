package de.tum.cit.aet.artemis.exam.domain;

/** Where a feedback item comes from. */
public enum ExamSummaryFeedbackKind {
    /** written or accepted by an assessor */
    REVIEW,
    /** the result of a test case of a programming exercise */
    TEST,
    /** an issue that the static code analysis found */
    CODE_ISSUE,
    /** a penalty of the submission policy of a programming exercise */
    SUBMISSION_POLICY
}
