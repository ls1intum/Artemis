package de.tum.cit.aet.artemis.account.dto;

import java.time.Instant;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.config.validator.Base64Url;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO for passkey information.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PasskeyDTO(@NotNull @Base64Url String credentialId, @Schema(description = "Left out if it is empty") String label,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant created, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant lastUsed,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean isSuperAdminApproved) {
}
