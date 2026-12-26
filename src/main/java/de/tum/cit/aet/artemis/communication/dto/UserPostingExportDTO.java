package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** One personal export row, with the original content for a reply or the target content for a reaction. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record UserPostingExportDTO(@Nullable String courseShortName, @Nullable String content, ZonedDateTime creationDate, @Nullable String referencedContent) {
}
