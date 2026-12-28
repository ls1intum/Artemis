package de.tum.cit.aet.artemis.quiz.util;

import java.util.Set;
import java.util.stream.Collectors;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.SubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.dto.submission.QuizSubmissionFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.DragAndDropMappingFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.DragAndDropSubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.EntityIdRefDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.MultipleChoiceSubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.ShortAnswerSubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.ShortAnswerSubmittedTextFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.SubmittedAnswerFromLiveClientDTO;

/** Builds the request bodies that the client sends for the answers of a quiz. */
public final class QuizSubmissionRequests {

    private QuizSubmissionRequests() {
    }

    public static QuizSubmissionFromLiveClientDTO of(QuizSubmission submission) {
        return new QuizSubmissionFromLiveClientDTO(submission.getId(), answersOf(submission));
    }

    public static Set<SubmittedAnswerFromLiveClientDTO> answersOf(QuizSubmission submission) {
        return submission.getSubmittedAnswers().stream().map(QuizSubmissionRequests::of).collect(Collectors.toSet());
    }

    public static SubmittedAnswerFromLiveClientDTO of(SubmittedAnswer answer) {
        EntityIdRefDTO question = idOf(answer.getQuizQuestion());
        return switch (answer) {
            case MultipleChoiceSubmittedAnswer multipleChoice -> new MultipleChoiceSubmittedAnswerFromLiveClientDTO(question,
                    multipleChoice.getSelectedOptions().stream().map(option -> new EntityIdRefDTO(option.getId())).collect(Collectors.toSet()));
            case DragAndDropSubmittedAnswer dragAndDrop -> new DragAndDropSubmittedAnswerFromLiveClientDTO(question, dragAndDrop.getMappings().stream().map(
                    mapping -> new DragAndDropMappingFromLiveClientDTO(new EntityIdRefDTO(mapping.getDragItem().getId()), new EntityIdRefDTO(mapping.getDropLocation().getId())))
                    .collect(Collectors.toSet()));
            case ShortAnswerSubmittedAnswer shortAnswer -> new ShortAnswerSubmittedAnswerFromLiveClientDTO(question, shortAnswer.getSubmittedTexts().stream()
                    .map(text -> new ShortAnswerSubmittedTextFromLiveClientDTO(text.getText(), new EntityIdRefDTO(text.getSpot().getId()))).collect(Collectors.toSet()));
            default -> throw new IllegalArgumentException("Unknown answer: " + answer);
        };
    }

    private static EntityIdRefDTO idOf(DomainObject entity) {
        return entity == null ? null : new EntityIdRefDTO(entity.getId());
    }
}
