package de.tum.cit.aet.artemis.exam.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.ExamMode;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamScoreAssignmentDTO(long attemptId, ExamMode examMode, Boolean submitted, long userId, String firstName, String lastName, String login, String email,
        String registrationNumber, Long exerciseId) {
}
