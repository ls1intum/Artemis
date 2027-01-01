package de.tum.cit.aet.artemis.account.dto;

import org.jspecify.annotations.Nullable;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO representing the dynamic login options for a user.
 * * @param loginMethod The method the client side should display ("PASSWORD", "OIDC", "SAML2").
 *
 * @param idpName The display name of the identity provider (e.g., "TUM Login") to render on the SSO button.
 */
public record LoginOptionsDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) LoginMethod loginMethod,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) @Nullable String idpName) {

    public enum LoginMethod {
        PASSWORD, OIDC, SAML2
    }
}
