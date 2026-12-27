package de.tum.cit.aet.artemis.account.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The response to creating an agent token. This is the only time the secret is available.
 *
 * @param token  the stored token
 * @param secret the secret to send as a bearer token; it cannot be recovered later
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CreatedAgentTokenDTO(AgentTokenDTO token, String secret) {

    /**
     * Leaves the secret out, so that logging the response does not write a credential.
     */
    @Override
    public String toString() {
        return "CreatedAgentTokenDTO[token=" + token + ", secret=<redacted>]";
    }
}
