package de.tum.cit.aet.artemis.exam.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Real exams and their student registrations and started attempts. Each student counts separately for each exam.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamStatisticsDTO(long exams, long registrations, long participations) {
}
