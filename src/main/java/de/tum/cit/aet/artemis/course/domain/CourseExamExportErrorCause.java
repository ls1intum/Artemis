package de.tum.cit.aet.artemis.course.domain;

/**
 * Enum to define the different error causes for an course/exam export
 */
public enum CourseExamExportErrorCause {
    DIR_NOT_CREATED, NOTHING_TO_EXPORT, ZIP_NOT_CREATED, PATH_NOT_SAVED, QUEUE_EXPIRED
}
