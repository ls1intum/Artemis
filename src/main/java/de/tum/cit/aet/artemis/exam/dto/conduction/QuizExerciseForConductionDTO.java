package de.tum.cit.aet.artemis.exam.dto.conduction;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.databind.annotation.JsonDeserialize;

import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizMode;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestion;
import de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionForExamDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionWithoutSolutionDTO;

/**
 * Quiz-exercise-specific fields carried in the conduction / summary payload (unwrapped into the exercise object).
 * <p>
 * On the conduction path (and on the summary path before results are published) the quiz questions are projected to
 * their solution-hidden shape ({@link QuizQuestionWithoutSolutionDTO}), matching the masked entity wire: answerable ids
 * are kept, correct answers / mappings / solutions are not. Once the student exam's results are published, the summary
 * factory passes {@code includeSolutions = true} so the questions are projected with their full solutions
 * ({@link QuizQuestionWithSolutionDTO}: {@code isCorrect}, {@code explanation}, correct drag-and-drop / short-answer
 * mappings), which the post-publish quiz summary UI renders. The publish decision is made by the caller
 * ({@code StudentExamForSummaryDTO.of} via {@code StudentExam#areResultsPublishedYet}); this factory never re-adds a
 * solution the caller did not ask for.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizExerciseForConductionDTO(Integer duration, boolean quizStarted, boolean quizEnded, QuizMode quizMode, Boolean randomizeQuestionOrder,
        @JsonDeserialize(contentAs = QuizQuestionWithSolutionDTO.class) List<QuizQuestionForExamDTO> quizQuestions) {

    /**
     * Extracts the quiz-specific fields.
     *
     * @param exercise         the values of the quiz exercise
     * @param questions        the questions, or null if they are not loaded
     * @param includeSolutions whether the quiz questions should carry their full solutions ({@code true} only once the
     *                             student exam's results are published, decided by the summary caller)
     * @return the quiz-specific fields
     */
    public static QuizExerciseForConductionDTO of(ExamExerciseRowDTO exercise, @Nullable List<QuizQuestion> questions, boolean includeSolutions) {
        List<QuizQuestionForExamDTO> quizQuestions = questions == null ? null
                : questions.stream()
                        .<QuizQuestionForExamDTO>map(question -> includeSolutions ? QuizQuestionWithSolutionDTO.of(question) : QuizQuestionWithoutSolutionDTO.of(question))
                        .toList();
        var quiz = exercise.quiz();
        // a quiz has started as soon as it is visible
        return new QuizExerciseForConductionDTO(quiz.duration(), exercise.visibleToStudents(), QuizExercise.isQuizEnded(exercise.dueDate()), quiz.quizMode(),
                quiz.randomizeQuestionOrder(), quizQuestions);
    }
}
