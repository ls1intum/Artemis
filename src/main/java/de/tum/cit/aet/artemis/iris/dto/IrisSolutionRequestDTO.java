package de.tum.cit.aet.artemis.iris.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionGroup;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;

/**
 * Server-created content of an Iris answer to a message that Iris recognized as a request for the complete solution, in both groups of the study: the offer group
 * answers it with an offer, the control group with the same reasoning and a refusal. It makes the requests of both groups comparable.
 *
 * @param group    the group of the study the request was answered in
 * @param chatMode the chat mode of the context of the request
 * @param entityId the entity of that context
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisSolutionRequestDTO(String type, IrisSolutionGroup group, IrisChatMode chatMode, long entityId) {

    public static final String TYPE = "solution-request";

    public IrisSolutionRequestDTO(IrisSolutionGroup group, IrisChatMode chatMode, long entityId) {
        this(TYPE, group, chatMode, entityId);
    }
}
