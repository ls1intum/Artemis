package de.tum.cit.aet.artemis.quiz.dto.exercise;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestion;
import de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionWithoutSolutionDTO;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizExerciseWithQuestionsDTO(@JsonUnwrapped QuizExerciseWithoutQuestionsDTO quizExerciseWithoutQuestionsDTO, List<QuizQuestionWithoutSolutionDTO> quizQuestions) {

    public static QuizExerciseWithQuestionsDTO of(QuizExercise quizExercise) {
        return of(QuizExerciseWithoutQuestionsDTO.of(quizExercise), quizExercise.getQuizQuestions());
    }

    /**
     * @param quizExercise the quiz without its questions
     * @param questions    the questions of the quiz
     * @return the quiz with its questions
     */
    public static QuizExerciseWithQuestionsDTO of(QuizExerciseWithoutQuestionsDTO quizExercise, List<QuizQuestion> questions) {
        return new QuizExerciseWithQuestionsDTO(quizExercise, questions.stream().map(QuizQuestionWithoutSolutionDTO::of).toList());
    }

}
