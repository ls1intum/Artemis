package de.tum.cit.aet.artemis.sandbox.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The security policies and the sandbox configuration after a change was saved, so that the editor and the card show the new state.
 *
 * @param policies      the policies as the editor shows them
 * @param configuration the sandbox configuration
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SandboxPolicySaveResultDTO(SandboxPoliciesDTO policies, SandboxConfigurationDTO configuration) {
}
