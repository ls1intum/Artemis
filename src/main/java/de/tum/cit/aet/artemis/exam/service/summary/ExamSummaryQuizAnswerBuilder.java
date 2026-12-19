package de.tum.cit.aet.artemis.exam.service.summary;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.AnswerOptionDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.DragAndDropAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.DragItemDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.DropLocationDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.MultipleChoiceAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.QuizAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.QuizSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ShortAnswerAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ShortAnswerSpotDTO;
import de.tum.cit.aet.artemis.quiz.domain.AnswerOption;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropMapping;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropQuestion;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.DragItem;
import de.tum.cit.aet.artemis.quiz.domain.DropLocation;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceQuestion;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestion;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerMapping;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerQuestion;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSolution;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSpot;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSubmittedText;
import de.tum.cit.aet.artemis.quiz.domain.SubmittedAnswer;

/**
 * Builds the answers of the quiz questions for the exam summary document.
 * <p>
 * What reveals a solution (correctness, accepted solutions, explanations and the points of an answer) is only written if {@code resultsVisible} is true. The check is made here
 * and not left to the caller's data, because the loaded questions can hold the solution even for a student whose results are not published.
 * Not a Spring bean; it is a part of {@link ExamSummaryDocumentService}.
 */
final class ExamSummaryQuizAnswerBuilder {

    private ExamSummaryQuizAnswerBuilder() {
    }

    static QuizSubmissionDetailsDTO build(QuizExercise quizExercise, QuizSubmission submission, boolean resultsVisible) {
        List<QuizAnswerDTO> answers = new ArrayList<>();
        for (QuizQuestion question : quizExercise.getQuizQuestions()) {
            SubmittedAnswer answer = submission.getSubmittedAnswerForQuestion(question);
            switch (question) {
                case MultipleChoiceQuestion mc -> answers.add(buildMultipleChoice(mc, (MultipleChoiceSubmittedAnswer) answer, resultsVisible));
                case ShortAnswerQuestion sa -> answers.add(buildShortAnswer(sa, (ShortAnswerSubmittedAnswer) answer, resultsVisible));
                case DragAndDropQuestion dnd -> answers.add(buildDragAndDrop(dnd, (DragAndDropSubmittedAnswer) answer, resultsVisible));
                default -> {
                    // an unknown question type has nothing printable
                }
            }
        }
        return new QuizSubmissionDetailsDTO(answers);
    }

    private static MultipleChoiceAnswerDTO buildMultipleChoice(MultipleChoiceQuestion question, @Nullable MultipleChoiceSubmittedAnswer answer, boolean resultsVisible) {
        var options = new ArrayList<AnswerOptionDTO>();
        for (AnswerOption option : question.getAnswerOptions()) {
            boolean selected = answer != null && answer.isSelected(option);
            options.add(new AnswerOptionDTO(option.getText(), selected, resultsVisible ? Boolean.TRUE.equals(option.isIsCorrect()) : null));
        }
        boolean answered = options.stream().anyMatch(AnswerOptionDTO::selected);
        return new MultipleChoiceAnswerDTO(titleOf(question), question.getText(), question.getHint(), explanationOf(question, resultsVisible), question.getPoints(),
                pointsOf(answer, resultsVisible), question.isSingleChoice(), answered, options);
    }

    private static ShortAnswerAnswerDTO buildShortAnswer(ShortAnswerQuestion question, @Nullable ShortAnswerSubmittedAnswer answer, boolean resultsVisible) {
        var spots = new ArrayList<ShortAnswerSpotDTO>();
        boolean answered = false;
        for (ShortAnswerSpot spot : question.getSpots().stream().sorted(Comparator.comparing(ShortAnswerSpot::getSpotNr, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList()) {
            ShortAnswerSubmittedText submitted = answer == null ? null
                    : answer.getSubmittedTexts().stream().filter(text -> text.getSpot() != null && Objects.equals(text.getSpot().getSpotNr(), spot.getSpotNr())).findFirst()
                            .orElse(null);
            String submittedText = submitted == null || submitted.getText() == null || submitted.getText().isBlank() ? null : submitted.getText();
            answered |= submittedText != null;
            Boolean correct = resultsVisible && submitted != null ? Boolean.TRUE.equals(submitted.isIsCorrect()) : null;
            List<String> accepted = resultsVisible ? acceptedSolutions(question, spot) : List.of();
            spots.add(new ShortAnswerSpotDTO(spot.getSpotNr() == null ? 0 : spot.getSpotNr(), submittedText, correct, accepted));
        }
        return new ShortAnswerAnswerDTO(titleOf(question), question.getText(), question.getHint(), explanationOf(question, resultsVisible), question.getPoints(),
                pointsOf(answer, resultsVisible), answered, spots);
    }

    private static List<String> acceptedSolutions(ShortAnswerQuestion question, ShortAnswerSpot spot) {
        return question.getCorrectMappings().stream().filter(mapping -> mapping.getSpot() != null && Objects.equals(mapping.getSpot().getSpotNr(), spot.getSpotNr()))
                .map(ShortAnswerMapping::getSolution).filter(Objects::nonNull).map(ShortAnswerSolution::getText).filter(Objects::nonNull).toList();
    }

    private static DragAndDropAnswerDTO buildDragAndDrop(DragAndDropQuestion question, @Nullable DragAndDropSubmittedAnswer answer, boolean resultsVisible) {
        List<DragItem> items = question.getDragItems();
        List<DropLocation> locations = question.getDropLocations();

        var dragItems = new ArrayList<DragItemDTO>();
        for (int i = 0; i < items.size(); i++) {
            DragItem item = items.get(i);
            dragItems.add(new DragItemDTO(i + 1, item.getText(), item.getPictureFilePath() != null));
        }

        var dropLocations = new ArrayList<DropLocationDTO>();
        boolean answered = false;
        for (int location = 0; location < locations.size(); location++) {
            Integer placed = answer == null ? null : itemNumberAt(answer.getMappings(), location, items, locations);
            answered |= placed != null;
            Integer correctItem = resultsVisible ? itemNumberAt(question.getCorrectMappings(), location, items, locations) : null;
            Boolean correct = resultsVisible ? placed != null && Objects.equals(placed, correctItem) : null;
            dropLocations.add(new DropLocationDTO(location + 1, placed, correct, correctItem));
        }
        return new DragAndDropAnswerDTO(titleOf(question), question.getText(), question.getHint(), explanationOf(question, resultsVisible), question.getPoints(),
                pointsOf(answer, resultsVisible), answered, dragItems, dropLocations);
    }

    /** The 1-based number of the drag item that the mappings place at the drop location, null if none. */
    @Nullable
    private static Integer itemNumberAt(Collection<DragAndDropMapping> mappings, int location, List<DragItem> items, List<DropLocation> locations) {
        for (DragAndDropMapping mapping : mappings) {
            int mappedLocation = indexOf(mapping.getDropLocationIndex(), mapping.getDropLocation(), locations);
            if (mappedLocation == location) {
                int item = indexOf(mapping.getDragItemIndex(), mapping.getDragItem(), items);
                return item < 0 ? null : item + 1;
            }
        }
        return null;
    }

    /** The mapping holds the position of its element; if it does not, the element is looked up in the question's list. */
    private static <T> int indexOf(@Nullable Integer index, @Nullable T element, List<T> elements) {
        if (index != null) {
            return index;
        }
        return element == null ? -1 : elements.indexOf(element);
    }

    private static String titleOf(QuizQuestion question) {
        return question.getTitle() == null ? "" : question.getTitle();
    }

    @Nullable
    private static String explanationOf(QuizQuestion question, boolean resultsVisible) {
        return resultsVisible ? question.getExplanation() : null;
    }

    @Nullable
    private static Double pointsOf(@Nullable SubmittedAnswer answer, boolean resultsVisible) {
        return resultsVisible && answer != null ? answer.getScoreInPoints() : null;
    }
}
