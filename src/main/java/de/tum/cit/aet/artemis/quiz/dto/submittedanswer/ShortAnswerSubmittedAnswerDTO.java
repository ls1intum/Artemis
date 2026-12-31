package de.tum.cit.aet.artemis.quiz.dto.submittedanswer;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSubmittedText;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ShortAnswerSubmittedAnswerDTO(Set<ShortAnswerSubmittedTextDTO> submittedTexts, String type) {

    public static ShortAnswerSubmittedAnswerDTO of(ShortAnswerSubmittedAnswer shortAnswerSubmittedAnswer) {
        return of(shortAnswerSubmittedAnswer.getSubmittedTexts());
    }

    static ShortAnswerSubmittedAnswerDTO of(Set<ShortAnswerSubmittedText> submittedTexts) {
        return new ShortAnswerSubmittedAnswerDTO(submittedTexts.stream().map(ShortAnswerSubmittedTextDTO::of).collect(Collectors.toCollection(LinkedHashSet::new)), "short-answer");
    }

}
