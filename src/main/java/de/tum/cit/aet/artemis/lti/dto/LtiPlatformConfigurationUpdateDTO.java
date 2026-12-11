package de.tum.cit.aet.artemis.lti.dto;

import static de.tum.cit.aet.artemis.lti.domain.LtiPlatformConfiguration.MAX_CUSTOM_NAME_LENGTH;
import static de.tum.cit.aet.artemis.lti.domain.LtiPlatformConfiguration.MAX_FIELD_LENGTH;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.lti.domain.LtiPlatformConfiguration;

/**
 * DTO for creating and updating LtiPlatformConfiguration.
 * Uses DTOs instead of entity classes to avoid Hibernate detached entity issues.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LtiPlatformConfigurationUpdateDTO(@Nullable Long id, @Nullable @Size(max = MAX_FIELD_LENGTH) String registrationId,
        @NotBlank @Size(max = MAX_FIELD_LENGTH) String clientId, @Nullable @Size(max = MAX_FIELD_LENGTH) String originalUrl,
        @NotBlank @Size(max = MAX_CUSTOM_NAME_LENGTH) String customName, @NotBlank @Size(max = MAX_FIELD_LENGTH) String authorizationUri,
        @NotBlank @Size(max = MAX_FIELD_LENGTH) String jwkSetUri, @NotBlank @Size(max = MAX_FIELD_LENGTH) String tokenUri, boolean oidcSignIn) {

    /**
     * Creates a LtiPlatformConfigurationUpdateDTO from the given LtiPlatformConfiguration domain object.
     *
     * @param config the LtiPlatformConfiguration to convert
     * @return the corresponding DTO
     */
    public static LtiPlatformConfigurationUpdateDTO of(LtiPlatformConfiguration config) {
        return new LtiPlatformConfigurationUpdateDTO(config.getId(), config.getRegistrationId(), config.getClientId(), config.getOriginalUrl(), config.getCustomName(),
                config.getAuthorizationUri(), config.getJwkSetUri(), config.getTokenUri(), config.isOidcSignIn());
    }

    /**
     * Creates a new LtiPlatformConfiguration entity from this DTO.
     * Used for create operations.
     *
     * @return a new LtiPlatformConfiguration entity
     */
    public LtiPlatformConfiguration toEntity() {
        LtiPlatformConfiguration config = new LtiPlatformConfiguration();
        config.setClientId(clientId);
        config.setOriginalUrl(originalUrl);
        config.setCustomName(customName);
        config.setAuthorizationUri(authorizationUri);
        config.setJwkSetUri(jwkSetUri);
        config.setTokenUri(tokenUri);
        config.setOidcSignIn(oidcSignIn);
        return config;
    }

    /**
     * Applies the DTO values to an existing LtiPlatformConfiguration entity.
     * This updates the managed entity with values from the DTO.
     * Note: registrationId is NOT updated as it should remain immutable after creation.
     *
     * @param config the existing configuration to update
     */
    public void applyTo(LtiPlatformConfiguration config) {
        config.setClientId(clientId);
        config.setOriginalUrl(originalUrl);
        config.setCustomName(customName);
        config.setAuthorizationUri(authorizationUri);
        config.setJwkSetUri(jwkSetUri);
        config.setTokenUri(tokenUri);
        config.setOidcSignIn(oidcSignIn);
    }
}
