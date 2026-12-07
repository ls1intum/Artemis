package de.tum.cit.aet.artemis.iris.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Server-created content of a student message that answers a solution offer, clicked or typed. It marks the message as the reply; which choice it made is stored
 * on the answer of Iris ({@link IrisSolutionChoiceDTO}).
 *
 * @param offerMessageId the message with the offer, right before the reply in the current context
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisSolutionReplyDTO(String type, long offerMessageId) {

    public static final String TYPE = "solution-reply";

    public IrisSolutionReplyDTO(long offerMessageId) {
        this(TYPE, offerMessageId);
    }
}
