package de.tum.cit.aet.artemis.quiz.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The exercise details response includes the password for the batch the student has joined. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizBatchAssignmentDTO(long id, @Nullable ZonedDateTime startTime, @Nullable String password) {
}
