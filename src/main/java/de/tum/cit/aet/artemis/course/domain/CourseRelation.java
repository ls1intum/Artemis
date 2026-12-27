package de.tum.cit.aet.artemis.course.domain;

/**
 * How a course relates to the course material is imported into. The import dialogs list related courses first.
 */
public enum CourseRelation {

    /** The previous instance of the recurring course. */
    PREVIOUS_INSTANCE,

    /** Another instance of the same recurring course. */
    SAME_SERIES,

    /** A test course of the course. */
    TEST_COURSE,

    /** The course the test course exists for. */
    MAIN_COURSE,

    /** No known relation. */
    OTHER
}
