package de.tum.cit.aet.artemis.quiz.dto.question;

import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerMapping;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerQuestion;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerQuestionContent;
import de.tum.cit.aet.artemis.quiz.dto.ShortAnswerMappingDTO;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
public record ShortAnswerQuestionWithMappingDTO(@JsonUnwrapped ShortAnswerQuestionWithoutMappingDTO shortAnswerQuestionWithoutMappingDTO,
        List<ShortAnswerMappingDTO> correctMappings) {

    public static ShortAnswerQuestionWithMappingDTO of(ShortAnswerQuestion question) {
        return of(ShortAnswerQuestionWithoutMappingDTO.of(question), question.getCorrectMappings());
    }

    static ShortAnswerQuestionWithMappingDTO of(ShortAnswerQuestionContent content, Integer similarityValue, Boolean matchLetterCase) {
        return of(ShortAnswerQuestionWithoutMappingDTO.of(content.getSpots(), content.getSolutions(), similarityValue, matchLetterCase), content.resolveCorrectMappings());
    }

    private static ShortAnswerQuestionWithMappingDTO of(ShortAnswerQuestionWithoutMappingDTO question, Set<ShortAnswerMapping> correctMappings) {
        return new ShortAnswerQuestionWithMappingDTO(question, correctMappings.stream().map(ShortAnswerMappingDTO::of).toList());
    }

}
