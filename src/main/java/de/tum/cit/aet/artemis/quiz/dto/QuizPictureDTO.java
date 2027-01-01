package de.tum.cit.aet.artemis.quiz.dto;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.quiz.domain.QuizQuestionContent;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizPictureDTO(long exerciseId, Long courseId, Long exerciseGroupId, ZonedDateTime releaseDate, String backgroundFilePath, QuizQuestionContent content) {
}
