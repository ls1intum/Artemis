package de.tum.cit.aet.artemis.communication.dto;

import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO for updating a Posting with only the necessary fields.
 * <p>
 * The content is capped at 5000 characters. Keep this limit in sync with the client editor (MAX_CONTENT_LENGTH in posting-create-edit.directive.ts) and the limit declared on the
 * Posting entity.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
public record UpdatePostingDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "Same ID as in the path") long id, @Size(max = 5000) String content,
        @Schema(maxLength = 200) String title, @Schema(description = "Applies to answers only. Missing means false.") boolean resolvesPost) {

}
