package de.tum.cit.aet.artemis.quiz.dto;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.quiz.domain.QuizBatch;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizBatchDTO(Long id, ZonedDateTime startTime, Boolean started, Boolean ended) {

    /**
     * @param timing          the id and start time of the batch
     * @param durationSeconds the duration of its quiz
     * @return the batch as the client receives it
     */
    public static QuizBatchDTO of(QuizBatchTimingDTO timing, Integer durationSeconds) {
        return new QuizBatchDTO(timing.id(), timing.startTime(), QuizBatch.isStarted(timing.startTime()), QuizBatch.isEnded(timing.startTime(), durationSeconds));
    }

    public static QuizBatchDTO of(QuizBatch quizBatch) {
        return new QuizBatchDTO(quizBatch.getId(), quizBatch.getStartTime(), quizBatch.isStarted(), quizBatch.isEnded());
    }

}
