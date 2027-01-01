package de.tum.cit.aet.artemis.quiz.dto.exercise;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.validation.Valid;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.dto.CompetencyLinksHolderDTO;
import de.tum.cit.aet.artemis.lecture.dto.CompetencyLinkDTO;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizMode;
import de.tum.cit.aet.artemis.quiz.dto.QuizBatchFromEditorDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.fromEditor.QuizQuestionFromEditorDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.SchemaProperty;

/**
 * DTO for updating quiz exercises from the editor.
 * Uses DTOs instead of entity classes to avoid Hibernate detached entity issues.
 */
@Schema(requiredProperties = { "type" })
@SchemaProperty(name = "type", schema = @Schema(type = "string", allowableValues = { "update" }, defaultValue = "update"))
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record UpdateQuizExerciseDTO(String title, String channelName, Set<String> categories, Set<CompetencyLinkDTO> competencyLinks, DifficultyLevel difficulty, Integer duration,
        Boolean randomizeQuestionOrder, QuizMode quizMode, Set<@Valid QuizBatchFromEditorDTO> quizBatches, ZonedDateTime releaseDate, ZonedDateTime startDate,
        ZonedDateTime dueDate, IncludedInOverallScore includedInOverallScore, List<@Valid QuizQuestionFromEditorDTO> quizQuestions)
        implements QuizExerciseEditDTO, CompetencyLinksHolderDTO {

    /**
     * Creates an UpdateQuizExerciseDTO from the given QuizExercise domain object.
     *
     * @param quizExercise the quiz exercise to convert
     * @return the corresponding DTO
     */
    public static UpdateQuizExerciseDTO of(QuizExercise quizExercise) {
        return of(quizExercise, null);
    }

    /**
     * Creates an UpdateQuizExerciseDTO like {@link #of(QuizExercise)} that also requests a new name for the channel of the quiz.
     *
     * @param quizExercise the quiz exercise to convert
     * @param channelName  the requested name of the channel, or null to keep the current one
     * @return the corresponding DTO
     */
    public static UpdateQuizExerciseDTO of(QuizExercise quizExercise, @Nullable String channelName) {
        List<QuizQuestionFromEditorDTO> questionDTOs = quizExercise.getQuizQuestions().stream().map(QuizQuestionFromEditorDTO::of).toList();
        Set<QuizBatchFromEditorDTO> batchDTOs = Optional.ofNullable(quizExercise.getQuizBatches()).orElse(Set.of()).stream().map(QuizBatchFromEditorDTO::of)
                .collect(Collectors.toSet());
        // Only convert competency links if they are initialized (to avoid LazyInitializationException)
        Set<CompetencyLinkDTO> competencyLinkDTOs = null;
        if (Hibernate.isInitialized(quizExercise.getCompetencyLinks()) && quizExercise.getCompetencyLinks() != null) {
            competencyLinkDTOs = quizExercise.getCompetencyLinks().stream().map(CompetencyLinkDTO::of).collect(Collectors.toSet());
        }
        Set<String> categories = Hibernate.isInitialized(quizExercise.getCategories()) ? quizExercise.getCategories() : null;
        return new UpdateQuizExerciseDTO(quizExercise.getTitle(), channelName, categories, competencyLinkDTOs, quizExercise.getDifficulty(), quizExercise.getDuration(),
                quizExercise.isRandomizeQuestionOrder(), quizExercise.getQuizMode(), batchDTOs, quizExercise.getReleaseDate(), quizExercise.getStartDate(),
                quizExercise.getDueDate(), quizExercise.getIncludedInOverallScore(), questionDTOs);
    }
}
