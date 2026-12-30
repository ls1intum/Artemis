package de.tum.cit.aet.artemis.communication.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.communication.domain.Post;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO for creating a Post with only the necessary fields.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
public record CreatePostDTO(@Schema(maxLength = 5000) String content, @Schema(maxLength = 200) String title, boolean hasForwardedMessages,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) CreatePostConversationDTO conversation) {

    /**
     * Converts this DTO to a Post entity.
     *
     * @return a new Post entity with the data from this DTO
     */
    public Post toEntity() {
        Post post = new Post();
        post.setContent(this.content);
        post.setTitle(this.title);
        post.setHasForwardedMessages(this.hasForwardedMessages);
        return post;
    }

}
