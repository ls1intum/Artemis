package de.tum.cit.aet.artemis.quiz.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizBatchTimingDTO(@Nullable Long id, @Nullable ZonedDateTime startTime) {

    /** The batch of a synchronized quiz that is not stored yet. */
    public static final QuizBatchTimingDTO NOT_STORED = new QuizBatchTimingDTO(null, null);

}
