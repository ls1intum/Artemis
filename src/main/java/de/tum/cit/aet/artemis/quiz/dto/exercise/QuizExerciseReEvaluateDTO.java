package de.tum.cit.aet.artemis.quiz.dto.exercise;

import java.util.List;
import java.util.Set;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.dto.question.reevaluate.QuizQuestionReEvaluateDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.SchemaProperty;

/**
 * The changes an instructor may make to a quiz exercise after it has ended. A field that is {@code null} keeps its current value, so a request that only changes the categories
 * cannot undo corrections another instructor made in the meantime. The length of all texts is checked here and in the questions, because the results are saved before the database
 * would refuse a text that is too long.
 *
 * @param title                  the new title
 * @param includedInOverallScore how the exercise counts towards the overall score
 * @param randomizeQuestionOrder whether the question order is randomized
 * @param quizQuestions          the questions with their corrections
 * @param categories             the new categories of a course quiz, each serialized as a JSON document. Ignored for exam quizzes
 */
@Schema(requiredProperties = { "type" })
@SchemaProperty(name = "type", schema = @Schema(type = "string", allowableValues = { "re-evaluate" }, defaultValue = "re-evaluate"))
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizExerciseReEvaluateDTO(@Nullable @Size(max = 255) @Pattern(regexp = "[\\s\\S]*\\S[\\s\\S]*") String title, @Nullable IncludedInOverallScore includedInOverallScore,
        @Nullable Boolean randomizeQuestionOrder, @Nullable @Size(min = 1) List<@Valid QuizQuestionReEvaluateDTO> quizQuestions, @Nullable Set<@Size(max = 255) String> categories)
        implements QuizExerciseEditDTO {

    public static QuizExerciseReEvaluateDTO of(QuizExercise quizExercise) {
        Set<String> categories = Hibernate.isInitialized(quizExercise.getCategories()) ? quizExercise.getCategories() : null;
        return new QuizExerciseReEvaluateDTO(quizExercise.getTitle(), quizExercise.getIncludedInOverallScore(), quizExercise.isRandomizeQuestionOrder(),
                quizExercise.getQuizQuestions().stream().map(QuizQuestionReEvaluateDTO::of).toList(), categories);
    }
}
