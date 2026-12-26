package de.tum.cit.aet.artemis.exam.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Exam reference for selecting existing questions. The quiz exercises are fetched after the user picks an exam. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamForQuestionPoolDTO(long id, @Nullable String title) {
}
