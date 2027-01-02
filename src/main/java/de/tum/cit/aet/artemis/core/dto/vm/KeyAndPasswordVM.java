package de.tum.cit.aet.artemis.core.dto.vm;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.dto.CredentialRevocationChoiceDTO;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * View Model object for storing the user's key id, key secret and password.
 * <p>
 * The schema name ends with DTO because only DTO schemas are part of the OpenAPI specification.
 */
@Schema(name = "KeyAndPasswordDTO")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record KeyAndPasswordVM(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String keyId, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String keySecret,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String newPassword, @Nullable CredentialRevocationChoiceDTO revokeCredentials) {

    public CredentialRevocationChoiceDTO revokeCredentialsOrAll() {
        return revokeCredentials != null ? revokeCredentials : new CredentialRevocationChoiceDTO(true, true, true);
    }

    @Override
    public @NonNull String toString() {
        return "KeyAndPasswordVM[" + "keyId='" + keyId + '\'' + ", keySecret=***" + ", newPassword=***" + ", revokeCredentials=" + revokeCredentials + ']';
    }
}
