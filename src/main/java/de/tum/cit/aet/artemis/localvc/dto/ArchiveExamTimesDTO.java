package de.tum.cit.aet.artemis.localvc.dto;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Bounded aggregate, including completeness checks, over the attempts relevant to a repository. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ArchiveExamTimesDTO(boolean complete, Integer maxWorkingTime, ZonedDateTime lastStart) {
}
