package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A row of posts.csv. Replies carry a parent post ID and top-level posts carry a conversation ID. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CoursePostExportDTO(long id, @Nullable String authorLogin, @Nullable ZonedDateTime creationDate, @Nullable String content, @Nullable Long conversationId,
        @Nullable Long parentPostId) {
}
