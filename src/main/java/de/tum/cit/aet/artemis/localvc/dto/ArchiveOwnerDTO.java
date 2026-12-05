package de.tum.cit.aet.artemis.localvc.dto;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.ExamMode;

/** Current owner, academic dates and scheduled build for one persisted repository URI. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ArchiveOwnerDTO(String uri, Long participationId, Boolean practiceOrTestRun, ZonedDateTime individualDueDate, String projectKey, Long courseId,
        ZonedDateTime courseEnd, ZonedDateTime dueDate, ZonedDateTime scheduledBuild, Long examId, ExamMode examMode, ZonedDateTime examStart, ZonedDateTime examEnd,
        Integer examWorkingTime, Integer gracePeriod, boolean activeBuild) {
}
