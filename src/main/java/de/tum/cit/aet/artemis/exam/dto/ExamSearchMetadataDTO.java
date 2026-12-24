package de.tum.cit.aet.artemis.exam.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.ExamMode;

/** Exam fields used to rebuild a search entry, including the two texts that make up its description. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamSearchMetadataDTO(Long id, Long courseId, String title, @Nullable String startText, @Nullable String endText, ZonedDateTime visibleDate, ZonedDateTime startDate,
        ZonedDateTime endDate, ExamMode examMode) {
}
