package de.tum.cit.aet.artemis.lti.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Completes a launch that waited for the sign-in through the identity provider.
 *
 * @param handle the handle from the launch response
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LtiOidcSignInCompletionDTO(@NotBlank @Size(max = 128) String handle) {
}
