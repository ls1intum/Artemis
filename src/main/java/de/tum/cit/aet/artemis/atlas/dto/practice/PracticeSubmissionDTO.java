package de.tum.cit.aet.artemis.atlas.dto.practice;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.MultipleChoiceSubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.SubmittedAnswerFromLiveClientDTO;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PracticeSubmissionDTO(List<@Valid SubmittedAnswerFromLiveClientDTO> answers) {

    /**
     * @return whether each selected option identifies an answer option in the submitted practice response
     */
    @JsonIgnore
    @AssertTrue(message = "Each selected practice quiz option must have an ID")
    public boolean isSelectionValid() {
        return answers == null || answers.stream().noneMatch(answer -> answer instanceof MultipleChoiceSubmittedAnswerFromLiveClientDTO choice && choice.selectedOptions() != null
                && choice.selectedOptions().stream().anyMatch(option -> option == null || option.id() == null));
    }
}
