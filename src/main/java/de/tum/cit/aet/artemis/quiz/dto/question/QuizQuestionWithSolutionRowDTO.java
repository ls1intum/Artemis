package de.tum.cit.aet.artemis.quiz.dto.question;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.quiz.domain.DragAndDropQuestionContent;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceQuestionContent;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestionContent;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerQuestionContent;

/**
 * The stored values of a question of any type. The values of the other question types are null.
 *
 * @param base               the fields shared by every question type, including the type
 * @param explanation        the explanation of the solution
 * @param content            the components and the solution, null for a question without components
 * @param singleChoice       only for multiple choice questions
 * @param backgroundFilePath the stored filename, only for drag and drop questions
 * @param similarityValue    only for short answer questions
 * @param matchLetterCase    only for short answer questions
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizQuestionWithSolutionRowDTO(QuizQuestionBaseDTO base, @Nullable String explanation, @Nullable QuizQuestionContent content, @Nullable Boolean singleChoice,
        @Nullable String backgroundFilePath, @Nullable Integer similarityValue, @Nullable Boolean matchLetterCase) {

    /**
     * @return the question with its solution as the client receives it
     */
    public QuizQuestionWithSolutionDTO toQuestion() {
        return switch (base.type()) {
            case "multiple-choice" -> new MultipleChoiceQuizQuestionWithSolutionDTO(base, explanation,
                    MultipleChoiceQuestionWithSolutionDTO.of(
                            ((MultipleChoiceQuestionContent) Objects.requireNonNullElseGet(content, MultipleChoiceQuestionContent::new)).getAnswerOptions(),
                            Boolean.TRUE.equals(singleChoice)));
            case "drag-and-drop" -> new DragAndDropQuizQuestionWithSolutionDTO(base, explanation, DragAndDropQuestionWithSolutionDTO.of(base.id(), backgroundFilePath,
                    (DragAndDropQuestionContent) Objects.requireNonNullElseGet(content, DragAndDropQuestionContent::new)));
            case "short-answer" -> new ShortAnswerQuizQuestionWithSolutionDTO(base, explanation, ShortAnswerQuestionWithMappingDTO
                    .of((ShortAnswerQuestionContent) Objects.requireNonNullElseGet(content, ShortAnswerQuestionContent::new), similarityValue, matchLetterCase));
            default -> throw new IllegalArgumentException("Unsupported quiz question type: " + base.type());
        };
    }
}
