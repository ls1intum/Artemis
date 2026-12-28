package de.tum.cit.aet.artemis.exam.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Per-request access and rounding information for exam scores. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamScoreAccessDTO(long userId, boolean instructor, int accuracyOfScores, Long examCourseId) {
}
