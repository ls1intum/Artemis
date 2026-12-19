package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.AnswerOptionDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.DragAndDropAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.DropLocationDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.MultipleChoiceAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.QuizSubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ShortAnswerAnswerDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ShortAnswerSpotDTO;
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

    @Test
    void build_resultsNotVisible_revealsNoSolutionAndNoPoints() {
        QuizSubmissionDetailsDTO details = ExamSummaryQuizAnswerBuilder.build(quiz, submissionWithAnswers(true), false);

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
                    assertThat(dnd.dropLocations()).extracting(DropLocationDTO::correctItem).containsOnlyNulls();
                    assertThat(dnd.dropLocations()).extracting(DropLocationDTO::placedItem).doesNotContainNull();
                }
            }
        }
    }

    @Test
    void build_resultsVisible_correctAnswerIsMarkedCorrect() {
        QuizSubmissionDetailsDTO details = ExamSummaryQuizAnswerBuilder.build(quiz, submissionWithAnswers(true), true);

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
                    assertThat(dnd.dropLocations()).allSatisfy(location -> assertThat(location.placedItem()).isEqualTo(location.correctItem()));
                    assertThat(dnd.dragItems()).extracting(item -> item.number()).containsExactly(1, 2, 3, 4);
                }
            }
        }
    }

    @Test
    void build_resultsVisible_wrongAnswerIsMarkedWrong() {
        QuizSubmissionDetailsDTO details = ExamSummaryQuizAnswerBuilder.build(quiz, submissionWithAnswers(false), true);

        for (var answer : details.answers()) {
            switch (answer) {
                case MultipleChoiceAnswerDTO mc -> assertThat(mc.options()).anySatisfy(option -> assertThat(option.selected()).isNotEqualTo(option.correct()));
                case ShortAnswerAnswerDTO sa -> assertThat(sa.spots()).extracting(ShortAnswerSpotDTO::correct).containsOnly(false);
                case DragAndDropAnswerDTO dnd -> assertThat(dnd.dropLocations()).extracting(DropLocationDTO::correct).containsOnly(false);
            }
        }
    }

    @Test
    void build_unansweredQuestions_arePrintedAsUnanswered() {
        QuizSubmissionDetailsDTO details = ExamSummaryQuizAnswerBuilder.build(quiz, new QuizSubmission(), true);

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
}
