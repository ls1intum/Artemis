package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.domain.SavedPostStatus;

/** Bookmark fields included in a personal data export. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SavedPostExportDTO(long postId, PostingType postType, SavedPostStatus status, @Nullable ZonedDateTime completedAt) {
}
