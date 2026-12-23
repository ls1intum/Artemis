package de.tum.cit.aet.artemis.exam.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A page entry in the exam import dialog. The query selects the nested course fields alongside the exam fields.
 * Selecting an entry loads the exam details separately by ID.
 *
 * @param id       the id of the exam
 * @param title    the title of the exam
 * @param examMode the mode of the exam (drives the exam-mode badge)
 * @param course   the slim course projection (only {@code title} is read on the import table)
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamForImportListDTO(long id, @Nullable String title, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ExamMode examMode, @Nullable CourseForExamDTO course) {

    /** Builds the course reference from the columns selected for the import dialog. */
    public ExamForImportListDTO(long id, String title, ExamMode examMode, long courseId, String courseTitle, boolean testCourse) {
        this(id, title, examMode, new CourseForExamDTO(courseId, courseTitle, testCourse));
    }
}
