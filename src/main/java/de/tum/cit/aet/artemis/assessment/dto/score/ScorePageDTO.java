package de.tum.cit.aet.artemis.assessment.dto.score;

import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** One page of matching rows. The unfiltered statistics accompany a new snapshot only. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ScorePageDTO<T, S>(List<T> rows, int total, int page, UUID snapshot, @Nullable S summary) {
}
