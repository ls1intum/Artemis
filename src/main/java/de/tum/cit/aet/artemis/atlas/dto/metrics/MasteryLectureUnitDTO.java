package de.tum.cit.aet.artemis.atlas.dto.metrics;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record MasteryLectureUnitDTO(long competencyId, long userId, long lectureUnitId, double weight, boolean completed, boolean otherCompletions) {
}
