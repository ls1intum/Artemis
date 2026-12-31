package de.tum.cit.aet.artemis.quiz.dto.exercise;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import io.swagger.v3.oas.annotations.media.DiscriminatorMapping;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * An edit of an existing quiz exercise: an update before the quiz starts, or a re-evaluation after it has ended. The client names the kind of edit instead of leaving it to the
 * server, so an update from a page that was opened before the quiz ended is rejected and never applied as a correction.
 */
@Schema(discriminatorProperty = "type", discriminatorMapping = { @DiscriminatorMapping(value = "update", schema = UpdateQuizExerciseDTO.class),
        @DiscriminatorMapping(value = "re-evaluate", schema = QuizExerciseReEvaluateDTO.class) }, oneOf = { UpdateQuizExerciseDTO.class, QuizExerciseReEvaluateDTO.class })
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
@JsonSubTypes({ @JsonSubTypes.Type(value = UpdateQuizExerciseDTO.class, name = "update"), @JsonSubTypes.Type(value = QuizExerciseReEvaluateDTO.class, name = "re-evaluate") })
public sealed interface QuizExerciseEditDTO permits UpdateQuizExerciseDTO, QuizExerciseReEvaluateDTO {
}
