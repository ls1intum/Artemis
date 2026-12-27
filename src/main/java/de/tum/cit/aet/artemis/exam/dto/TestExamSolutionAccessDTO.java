package de.tum.cit.aet.artemis.exam.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.ExamMode;

/** Exam settings needed to authorize the tutor solutions endpoints. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TestExamSolutionAccessDTO(long courseId, ExamMode examMode, boolean exampleSolutionsVisibleToTutors) {
}
