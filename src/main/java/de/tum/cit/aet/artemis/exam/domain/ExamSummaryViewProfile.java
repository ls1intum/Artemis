package de.tum.cit.aet.artemis.exam.domain;

/**
 * Who the server-rendered exam summary document is written for. The server derives it from the caller's role; a caller can never request it.
 */
public enum ExamSummaryViewProfile {

    /** The owner of the student exam: only what the on-screen summary shows to a student at generation time. */
    STUDENT,

    /** An instructor of the course: additionally includes results that are not published to students yet. */
    INSTRUCTOR
}
