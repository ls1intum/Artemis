package de.tum.cit.aet.artemis.account.dto;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * An active session as shown to its user.
 *
 * @param id         the id of the session
 * @param createdAt  when the user logged in
 * @param clientName the browser or app of the login, or {@code null} if it was not recognised
 * @param current    whether the request belongs to this session
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record UserSessionDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
        @Nullable String clientName, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean current) {
}
