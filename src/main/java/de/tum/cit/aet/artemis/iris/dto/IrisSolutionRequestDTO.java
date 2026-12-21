package de.tum.cit.aet.artemis.iris.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionRequestStatus;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;

/** The result of checking a study message for a solution request. The student's group is never sent with the message. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisSolutionRequestDTO(String type, IrisChatMode chatMode, long entityId, IrisSolutionRequestStatus status, @Nullable Long userMessageId) {

    public static final String TYPE = "solution-request";
}
