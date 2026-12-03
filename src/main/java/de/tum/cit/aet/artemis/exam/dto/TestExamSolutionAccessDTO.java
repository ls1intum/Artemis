package de.tum.cit.aet.artemis.exam.dto;

import de.tum.cit.aet.artemis.exam.domain.ExamMode;

/** Exam settings needed to authorize the tutor solutions endpoints. */
public record TestExamSolutionAccessDTO(long courseId, ExamMode examMode, boolean exampleSolutionsVisibleToTutors) {
}
