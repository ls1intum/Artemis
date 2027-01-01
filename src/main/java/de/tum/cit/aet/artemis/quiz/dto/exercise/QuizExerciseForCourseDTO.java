package de.tum.cit.aet.artemis.quiz.dto.exercise;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.quiz.domain.QuizMode;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizExerciseForCourseDTO(long id, @NotEmpty String title, boolean quizStarted, boolean quizEnded, boolean isEditable, @Nullable Integer duration, double maxPoints,
        ZonedDateTime releaseDate, ZonedDateTime startDate, ZonedDateTime dueDate, @NotNull IncludedInOverallScore includedInOverallScore,
        @Nullable Set<QuizBatchForCourseDTO> quizBatches, @NotNull QuizMode quizMode, Set<String> categories, boolean hasDragAndDropQuestions) {

    /** A quiz with a single optional category. Batch visibility is independent of whether any batch has started. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record QuizRowDTO(long id, String title, @Nullable Integer duration, double maxPoints, ZonedDateTime releaseDate, ZonedDateTime startDate, ZonedDateTime dueDate,
            IncludedInOverallScore includedInOverallScore, QuizMode quizMode, @Nullable String category, boolean hasDragAndDropQuestions, @Nullable ZonedDateTime firstBatchStart) {

        private QuizExerciseForCourseDTO toListItem(Set<String> categories, Set<QuizBatchForCourseDTO> batches, boolean started, boolean ended, boolean editable) {
            return new QuizExerciseForCourseDTO(id, title, started, ended, editable, duration, maxPoints, releaseDate, startDate, dueDate, includedInOverallScore,
                    batches.isEmpty() ? null : batches, quizMode, categories, hasDragAndDropQuestions);
        }
    }

    /** Only batches visible to the requesting user are projected. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record BatchRowDTO(long quizId, long id, String password, @Nullable ZonedDateTime startTime) {

        private QuizBatchForCourseDTO toBatch(int duration, ZonedDateTime now) {
            boolean started = startTime != null && startTime.isBefore(now);
            boolean ended = started && !now.isBefore(startTime.plusSeconds(duration).plusSeconds(Constants.QUIZ_GRACE_PERIOD_IN_SECONDS));
            return new QuizBatchForCourseDTO(id, password, started, ended, startTime);
        }
    }

    /**
     * @param rows           the course quizzes and categories
     * @param visibleBatches synchronized batches and the requesting user's own batched sessions
     * @param now            the instant used to determine visibility and editability
     * @return the quizzes in query order
     */
    public static List<QuizExerciseForCourseDTO> forCourse(List<QuizRowDTO> rows, List<BatchRowDTO> visibleBatches, ZonedDateTime now) {
        var batches = visibleBatches.stream().collect(Collectors.groupingBy(BatchRowDTO::quizId));
        return groupByQuiz(rows).stream().map(group -> {
            var quiz = group.getFirst();
            boolean started = quiz.releaseDate() == null || quiz.releaseDate().isBefore(now);
            boolean ended = quiz.dueDate() != null && quiz.dueDate().isBefore(now);
            var visible = batches.getOrDefault(quiz.id(), List.of()).stream().map(batch -> batch.toBatch(quiz.duration(), now)).collect(Collectors.toSet());
            boolean hasStartedBatch = quiz.firstBatchStart() != null && quiz.firstBatchStart().isBefore(now) || visible.stream().anyMatch(QuizBatchForCourseDTO::started);
            return quiz.toListItem(categories(group), visible, started, ended, !ended && !hasStartedBatch);
        }).toList();
    }

    /**
     * Exam quizzes use the exam's effective end and never expose batches or the course start flag.
     *
     * @param rows     the exam quizzes and their optional categories
     * @param editable whether the exam has yet to start
     * @param ended    whether the latest individual exam end has passed
     * @return the quizzes in query order
     */
    public static List<QuizExerciseForCourseDTO> forExam(List<QuizRowDTO> rows, boolean editable, boolean ended) {
        return groupByQuiz(rows).stream().map(group -> group.getFirst().toListItem(categories(group), Set.of(), false, ended, editable)).toList();
    }

    private static Collection<List<QuizRowDTO>> groupByQuiz(List<QuizRowDTO> rows) {
        Map<Long, List<QuizRowDTO>> grouped = rows.stream().collect(Collectors.groupingBy(QuizRowDTO::id, LinkedHashMap::new, Collectors.toCollection(ArrayList::new)));
        return grouped.values();
    }

    private static Set<String> categories(List<QuizRowDTO> rows) {
        return rows.stream().map(QuizRowDTO::category).filter(Objects::nonNull).collect(Collectors.toSet());
    }
}

@JsonInclude(JsonInclude.Include.NON_EMPTY)
record QuizBatchForCourseDTO(long id, String password, boolean started, boolean ended, ZonedDateTime startTime) {
}
