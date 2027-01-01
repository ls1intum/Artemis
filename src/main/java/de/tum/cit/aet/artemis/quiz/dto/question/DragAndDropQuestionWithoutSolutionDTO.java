package de.tum.cit.aet.artemis.quiz.dto.question;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.util.ServedFileUrl;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropQuestion;
import de.tum.cit.aet.artemis.quiz.domain.DragItem;
import de.tum.cit.aet.artemis.quiz.domain.DropLocation;
import de.tum.cit.aet.artemis.quiz.dto.DragItemDTO;
import de.tum.cit.aet.artemis.quiz.dto.DropLocationDTO;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
public record DragAndDropQuestionWithoutSolutionDTO(String backgroundFilePath, List<DropLocationDTO> dropLocations, List<DragItemDTO> dragItems) {

    /**
     * @param dragAndDropQuestion the question to project
     * @return the client-facing view of the question, with the background image and every drag item picture named by the path it is served under
     */
    public static DragAndDropQuestionWithoutSolutionDTO of(DragAndDropQuestion dragAndDropQuestion) {
        return of(dragAndDropQuestion.getId(), dragAndDropQuestion.getBackgroundFilePath(), dragAndDropQuestion.getDropLocations(), dragAndDropQuestion.getDragItems());
    }

    static DragAndDropQuestionWithoutSolutionDTO of(Long questionId, String storedBackgroundFilePath, List<DropLocation> dropLocations, List<DragItem> dragItems) {
        // A drag item cannot name the URL of its own picture: the URL is scoped by the question, and the item holds no reference back to it. The question supplies its id here.
        return new DragAndDropQuestionWithoutSolutionDTO(ServedFileUrl.dragAndDropBackground(questionId, storedBackgroundFilePath),
                dropLocations.stream().map(DropLocationDTO::of).toList(), dragItems.stream().map(dragItem -> DragItemDTO.of(questionId, dragItem)).toList());
    }

}
