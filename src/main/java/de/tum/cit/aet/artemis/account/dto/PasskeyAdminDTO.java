package de.tum.cit.aet.artemis.account.dto;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.config.validator.Base64Url;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A DTO representing a passkey credential with user information for administrative purposes.
 * This extends the basic PasskeyDTO with additional user details.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PasskeyAdminDTO(@NotNull @Base64Url String credentialId, @Schema(description = "Left out if it is empty") String label, @NotNull Instant created, Instant lastUsed,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean isSuperAdminApproved, @NotNull Long userId, @NotBlank String userLogin, @Nullable String userName) {
}
