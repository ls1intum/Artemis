package de.tum.cit.aet.artemis.quiz.dto.question;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.quiz.domain.AnswerOption;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceQuestion;
import de.tum.cit.aet.artemis.quiz.dto.AnswerOptionWithSolutionDTO;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
public record MultipleChoiceQuestionWithSolutionDTO(List<AnswerOptionWithSolutionDTO> answerOptions, boolean singleChoice) {

    public static MultipleChoiceQuestionWithSolutionDTO of(MultipleChoiceQuestion multipleChoiceQuestion) {
        return of(multipleChoiceQuestion.getAnswerOptions(), multipleChoiceQuestion.isSingleChoice());
    }

    static MultipleChoiceQuestionWithSolutionDTO of(List<AnswerOption> options, boolean singleChoice) {
        var answerOptions = options.stream().map(AnswerOptionWithSolutionDTO::of).toList();
        // Use null for empty lists to match JSON round-trip behavior with @JsonInclude(NON_EMPTY)
        return new MultipleChoiceQuestionWithSolutionDTO(answerOptions.isEmpty() ? null : answerOptions, singleChoice);
    }

}
