package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashSet;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import de.tum.cit.aet.artemis.exam.domain.ExamSummaryQuizResult;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.AnswerOptionDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.DragAndDropAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.DropLocationDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.MultipleChoiceAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.QuizSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ShortAnswerAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ShortAnswerSpotDTO;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropMapping;
import de.tum.cit.aet.artemis.quiz.domain.DragAndDropQuestion;
import de.tum.cit.aet.artemis.quiz.domain.MultipleChoiceQuestion;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestion;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.domain.ShortAnswerSubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory;

/**
 * The quiz part of the document must not reveal a solution before the results are visible, and must print the answer exactly as given afterwards.
 */
class ExamSummaryQuizAnswerBuilderTest {

    private QuizExercise quiz;

    @BeforeEach
    void setup() {
        quiz = new QuizExercise();
        QuizExerciseFactory.addQuestionsToQuizExercise(quiz);
        quiz.getQuizQuestions().forEach(question -> question.setExplanation("explanation of " + question.getTitle()));
    }

    private QuizSubmission submissionWithAnswers(boolean correct) {
        QuizSubmission submission = new QuizSubmission();
        for (QuizQuestion question : quiz.getQuizQuestions()) {
            var answer = QuizExerciseFactory.generateSubmittedAnswerFor(question, correct);
            answer.setScoreInPoints(1.5);
            if (answer instanceof ShortAnswerSubmittedAnswer shortAnswer) {
                // the correctness of a text is stored by the scoring when the exam is assessed
                shortAnswer.getSubmittedTexts().forEach(text -> text.setIsCorrect(correct));
            }
            submission.addSubmittedAnswers(answer);
        }
        return submission;
    }

    @ParameterizedTest
    @EnumSource(value = ExamSummaryQuizResult.class, names = { "HIDDEN", "MISSING" })
    void build_resultsNotVisible_revealsNoSolutionAndNoPoints(ExamSummaryQuizResult resultState) {
        QuizSubmissionDetailsDTO details = ExamSummaryQuizAnswerBuilder.build(quiz, submissionWithAnswers(true), resultState);

        assertThat(details.answers()).hasSize(3);
        for (var answer : details.answers()) {
            switch (answer) {
                case MultipleChoiceAnswerDTO mc -> {
                    assertThat(mc.explanation()).isNull();
                    assertThat(mc.achievedPoints()).isNull();
                    assertThat(mc.options()).extracting(AnswerOptionDTO::correct).containsOnlyNulls();
                    assertThat(mc.options()).extracting(AnswerOptionDTO::selected).contains(true);
                }
                case ShortAnswerAnswerDTO sa -> {
                    assertThat(sa.explanation()).isNull();
                    assertThat(sa.achievedPoints()).isNull();
                    assertThat(sa.spots()).extracting(ShortAnswerSpotDTO::correct).containsOnlyNulls();
                    assertThat(sa.spots()).flatExtracting(ShortAnswerSpotDTO::acceptedSolutions).isEmpty();
                    assertThat(sa.spots()).extracting(ShortAnswerSpotDTO::submittedText).doesNotContainNull();
                }
                case DragAndDropAnswerDTO dnd -> {
                    assertThat(dnd.explanation()).isNull();
                    assertThat(dnd.achievedPoints()).isNull();
                    assertThat(dnd.dropLocations()).extracting(DropLocationDTO::correct).containsOnlyNulls();
                    assertThat(dnd.dropLocations()).flatExtracting(DropLocationDTO::correctItems).isEmpty();
                    assertThat(dnd.dropLocations()).extracting(DropLocationDTO::placedItem).doesNotContainNull();
                }
            }
        }
    }

    @Test
    void build_resultsVisible_correctAnswerIsMarkedCorrect() {
        QuizSubmissionDetailsDTO details = ExamSummaryQuizAnswerBuilder.build(quiz, submissionWithAnswers(true), ExamSummaryQuizResult.VISIBLE);

        for (var answer : details.answers()) {
            switch (answer) {
                case MultipleChoiceAnswerDTO mc -> {
                    assertThat(mc.explanation()).isEqualTo("explanation of " + mc.questionTitle());
                    assertThat(mc.achievedPoints()).isEqualTo(1.5);
                    assertThat(mc.options()).allSatisfy(option -> assertThat(option.selected()).isEqualTo(option.correct()));
                }
                case ShortAnswerAnswerDTO sa -> {
                    assertThat(sa.spots()).extracting(ShortAnswerSpotDTO::correct).containsOnly(true);
                    assertThat(sa.spots()).allSatisfy(spot -> assertThat(spot.acceptedSolutions()).contains(spot.submittedText()));
                }
                case DragAndDropAnswerDTO dnd -> {
                    assertThat(dnd.dropLocations()).extracting(DropLocationDTO::correct).containsOnly(true);
                    assertThat(dnd.dropLocations()).allSatisfy(location -> assertThat(location.placedItem()).isIn(location.correctItems()));
                    assertThat(dnd.dragItems()).extracting(item -> item.number()).containsExactly(1, 2, 3, 4);
                }
            }
        }
    }

    @Test
    void build_resultsVisible_wrongAnswerIsMarkedWrong() {
        QuizSubmissionDetailsDTO details = ExamSummaryQuizAnswerBuilder.build(quiz, submissionWithAnswers(false), ExamSummaryQuizResult.VISIBLE);

        for (var answer : details.answers()) {
            switch (answer) {
                case MultipleChoiceAnswerDTO mc -> assertThat(mc.options()).anySatisfy(option -> assertThat(option.selected()).isNotEqualTo(option.correct()));
                case ShortAnswerAnswerDTO sa -> assertThat(sa.spots()).extracting(ShortAnswerSpotDTO::correct).containsOnly(false);
                case DragAndDropAnswerDTO dnd -> assertThat(dnd.dropLocations()).extracting(DropLocationDTO::correct).containsOnly(false);
            }
        }
    }

    @Test
    void build_aShortAnswerThatWasNotAssessedYet_hasNoVerdict() {
        var submission = submissionWithAnswers(true);
        submission.getSubmittedAnswers().stream().filter(ShortAnswerSubmittedAnswer.class::isInstance).map(ShortAnswerSubmittedAnswer.class::cast)
                .forEach(answer -> answer.getSubmittedTexts().forEach(text -> text.setIsCorrect(null)));

        var shortAnswer = ExamSummaryQuizAnswerBuilder.build(quiz, submission, ExamSummaryQuizResult.VISIBLE).answers().stream().filter(ShortAnswerAnswerDTO.class::isInstance)
                .map(ShortAnswerAnswerDTO.class::cast).findFirst().orElseThrow();

        assertThat(shortAnswer.spots()).extracting(ShortAnswerSpotDTO::correct).containsOnlyNulls();
        assertThat(shortAnswer.spots()).allSatisfy(spot -> assertThat(spot.acceptedSolutions()).contains(spot.submittedText()));
    }

    @Test
    void build_unansweredQuestions_arePrintedAsUnanswered() {
        QuizSubmissionDetailsDTO details = ExamSummaryQuizAnswerBuilder.build(quiz, new QuizSubmission(), ExamSummaryQuizResult.VISIBLE);

        assertThat(details.answers()).hasSize(3);
        for (var answer : details.answers()) {
            switch (answer) {
                case MultipleChoiceAnswerDTO mc -> {
                    assertThat(mc.answered()).isFalse();
                    assertThat(mc.options()).extracting(AnswerOptionDTO::selected).containsOnly(false);
                    assertThat(mc.achievedPoints()).isNull();
                }
                case ShortAnswerAnswerDTO sa -> {
                    assertThat(sa.answered()).isFalse();
                    assertThat(sa.spots()).extracting(ShortAnswerSpotDTO::submittedText).containsOnlyNulls();
                }
                case DragAndDropAnswerDTO dnd -> {
                    assertThat(dnd.answered()).isFalse();
                    assertThat(dnd.dropLocations()).extracting(DropLocationDTO::placedItem).containsOnlyNulls();
                }
            }
        }
    }

    private DragAndDropAnswerDTO dragAndDropAnswer(QuizSubmission submission, boolean resultsVisible) {
        return ExamSummaryQuizAnswerBuilder.build(quiz, submission, resultsVisible ? ExamSummaryQuizResult.VISIBLE : ExamSummaryQuizResult.HIDDEN).answers().stream()
                .filter(DragAndDropAnswerDTO.class::isInstance).map(DragAndDropAnswerDTO.class::cast).findFirst().orElseThrow();
    }

    private DragAndDropQuestion dragAndDropQuestion() {
        return quiz.getQuizQuestions().stream().filter(DragAndDropQuestion.class::isInstance).map(DragAndDropQuestion.class::cast).findFirst().orElseThrow();
    }

    /** The scoring accepts every item that is mapped to a location, so the document must not call the second one wrong. */
    @Test
    void build_aLocationWithTwoCorrectItems_acceptsBothAndListsBoth() {
        var question = dragAndDropQuestion();
        var submission = submissionWithAnswers(true);
        var location = question.getDropLocations().getFirst();
        var alreadyCorrect = question.getCorrectDragItemsForDropLocation(location).iterator().next();
        var other = question.getDragItems().stream().filter(item -> !item.equals(alreadyCorrect)).findFirst().orElseThrow();
        // the additional mapping comes first, so that the item of the student is not the first correct one
        var additional = new DragAndDropMapping();
        additional.setDropLocation(location);
        additional.setDragItem(other);
        var mappings = new LinkedHashSet<DragAndDropMapping>();
        mappings.add(additional);
        mappings.addAll(question.getCorrectMappings());
        question.setCorrectMappings(mappings);

        var printed = dragAndDropAnswer(submission, true).dropLocations().getFirst();

        assertThat(printed.correct()).isTrue();
        assertThat(printed.correctItems()).hasSize(2).contains(printed.placedItem());
    }

    @Test
    void build_invalidElements_countAsCorrectAndAreMarkedOnlyWithVisibleResults() {
        var question = dragAndDropQuestion();
        var submission = submissionWithAnswers(false);
        question.setInvalid(true);
        question.getDropLocations().getFirst().setInvalid(true);
        var multipleChoice = quiz.getQuizQuestions().stream().filter(MultipleChoiceQuestion.class::isInstance).map(MultipleChoiceQuestion.class::cast).findFirst().orElseThrow();
        multipleChoice.getAnswerOptions().getFirst().setInvalid(true);

        var visible = dragAndDropAnswer(submission, true);
        var hidden = dragAndDropAnswer(submission, false);
        var options = ExamSummaryQuizAnswerBuilder.build(quiz, submission, ExamSummaryQuizResult.VISIBLE).answers().stream().filter(MultipleChoiceAnswerDTO.class::isInstance)
                .map(MultipleChoiceAnswerDTO.class::cast).findFirst().orElseThrow().options();

        assertThat(visible.invalid()).isTrue();
        assertThat(visible.dropLocations().getFirst().invalid()).isTrue();
        assertThat(visible.dropLocations().getFirst().correct()).isTrue();
        assertThat(visible.dropLocations().get(1).correct()).isFalse();
        assertThat(hidden.dropLocations()).noneMatch(DropLocationDTO::invalid);
        assertThat(options.getFirst().invalid()).isTrue();
        assertThat(options.getFirst().correct()).isNull();
    }
}
