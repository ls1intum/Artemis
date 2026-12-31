package de.tum.cit.aet.artemis.account.dto;

import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * An agent token as shown in the list of a user's tokens. Never contains the secret.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AgentTokenDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String tokenPrefix, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<String> scopes,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdDate, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant expiryDate,
        @Nullable Instant lastUsedDate) {
}
