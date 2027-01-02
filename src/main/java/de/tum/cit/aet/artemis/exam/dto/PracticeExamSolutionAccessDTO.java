package de.tum.cit.aet.artemis.exam.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.ExamMode;

/** Only the fields needed to check access to the published practice exam solutions. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PracticeExamSolutionAccessDTO(long courseId, ExamMode examMode, @Nullable ZonedDateTime exampleSolutionPublicationDate) {
}
