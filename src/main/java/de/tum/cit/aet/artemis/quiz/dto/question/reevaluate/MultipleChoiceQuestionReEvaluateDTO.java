package de.tum.cit.aet.artemis.quiz.dto.question.reevaluate;

import static de.tum.cit.aet.artemis.core.config.Constants.MAX_QUIZ_EXPLANATION_LENGTH;
import static de.tum.cit.aet.artemis.core.config.Constants.MAX_QUIZ_QUESTION_TEXT_LENGTH;
import static de.tum.cit.aet.artemis.core.config.Constants.MAX_QUIZ_QUESTION_TITLE_LENGTH;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceQuestion;
import de.tum.cit.aet.artemis.quiz.domain.ScoringType;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.SchemaProperty;

@Schema(requiredProperties = { "type" })
@SchemaProperty(name = "type", schema = @Schema(type = "string", allowableValues = { "multiple-choice" }, defaultValue = "multiple-choice"))
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MultipleChoiceQuestionReEvaluateDTO(@NotNull Long id, @NotEmpty @Size(max = MAX_QUIZ_QUESTION_TITLE_LENGTH) String title, @NotNull ScoringType scoringType,
        @NotNull Boolean randomizeOrder, @NotNull Boolean invalid, @Size(max = MAX_QUIZ_QUESTION_TEXT_LENGTH) String text, @Size(max = MAX_QUIZ_QUESTION_TITLE_LENGTH) String hint,
        @Size(max = MAX_QUIZ_EXPLANATION_LENGTH) String explanation, @NotEmpty List<@Valid AnswerOptionReEvaluateDTO> answerOptions) implements QuizQuestionReEvaluateDTO {

    public static MultipleChoiceQuestionReEvaluateDTO of(MultipleChoiceQuestion multipleChoiceQuestion) {
        return new MultipleChoiceQuestionReEvaluateDTO(multipleChoiceQuestion.getId(), multipleChoiceQuestion.getTitle(), multipleChoiceQuestion.getScoringType(),
                multipleChoiceQuestion.isRandomizeOrder(), multipleChoiceQuestion.isInvalid(), multipleChoiceQuestion.getText(), multipleChoiceQuestion.getHint(),
                multipleChoiceQuestion.getExplanation(), multipleChoiceQuestion.getAnswerOptions().stream().map(AnswerOptionReEvaluateDTO::of).toList());
    }
}
