package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.communication.domain.DisplayPriority;

/**
 * Database projection of a post without its conversation, answers and reactions.
 *
 * @param conversationId the conversation of the post, null for a post of a plagiarism case
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PostRowDTO(long id, PostingAuthorRowDTO author, @Nullable ZonedDateTime creationDate, @Nullable ZonedDateTime updatedDate, @Nullable String content,
        @Nullable String title, @Nullable Boolean visibleForStudents, @Nullable DisplayPriority displayPriority, boolean resolved, boolean hasForwardedMessages,
        @Nullable Long conversationId, @Nullable Long plagiarismCaseId) {
}
