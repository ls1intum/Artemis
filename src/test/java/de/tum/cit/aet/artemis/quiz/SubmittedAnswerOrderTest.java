package de.tum.cit.aet.artemis.quiz;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.quiz.domain.DragAndDropMapping;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropQuestion;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.DragItem;
import de.tum.cit.aet.artemis.quiz.domain.DropLocation;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerQuestion;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSpot;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSubmittedText;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.DragAndDropSubmittedAnswerDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.ShortAnswerSubmittedAnswerDTO;

/**
 * After a reload, the client sends the entries of an answer back in the order in which it received them. They have to arrive there in the stored order, because an answer in
 * another order counts as changed and is written again.
 */
class SubmittedAnswerOrderTest {

    /** Descending, so that the order differs from the one that sets of these entries tend to have. More than ten entries, because small sets often keep the order by chance. */
    private static final List<Long> STORED_ORDER = LongStream.rangeClosed(1, 15).map(id -> 16 - id).boxed().toList();

    @Test
    void dragAndDropMappingsReachTheClientInStoredOrder() {
        DragAndDropQuestion question = new DragAndDropQuestion();
        DragAndDropSubmittedAnswer answer = new DragAndDropSubmittedAnswer();
        answer.setQuizQuestion(question);
        for (Long id : STORED_ORDER) {
            DragItem dragItem = new DragItem().text("item " + id);
            dragItem.setId(id);
            question.addDragItem(dragItem);
            DropLocation dropLocation = new DropLocation().posX(10D).posY(10D).width(10D).height(10D);
            dropLocation.setId(id);
            question.addDropLocation(dropLocation);
            answer.addMappings(new DragAndDropMapping().dragItem(dragItem).dropLocation(dropLocation));
        }

        assertThat(answer.getMappings()).extracting(mapping -> mapping.getDragItem().getId()).containsExactlyElementsOf(STORED_ORDER);
        assertThat(DragAndDropSubmittedAnswerDTO.of(answer).mappings()).extracting(mapping -> mapping.dragItem().id()).containsExactlyElementsOf(STORED_ORDER);
    }

    @Test
    void shortAnswerTextsReachTheClientInStoredOrder() {
        ShortAnswerQuestion question = new ShortAnswerQuestion();
        ShortAnswerSubmittedAnswer answer = new ShortAnswerSubmittedAnswer();
        answer.setQuizQuestion(question);
        for (Long id : STORED_ORDER) {
            ShortAnswerSpot spot = new ShortAnswerSpot().spotNr(id.intValue()).width(1);
            spot.setId(id);
            question.addSpot(spot);
            ShortAnswerSubmittedText submittedText = new ShortAnswerSubmittedText();
            submittedText.setSpot(spot);
            submittedText.setText("text " + id);
            answer.addSubmittedTexts(submittedText);
        }

        assertThat(answer.getSubmittedTexts()).extracting(text -> text.getSpot().getId()).containsExactlyElementsOf(STORED_ORDER);
        assertThat(ShortAnswerSubmittedAnswerDTO.of(answer).submittedTexts()).extracting(text -> text.spot().id()).containsExactlyElementsOf(STORED_ORDER);
    }
}
