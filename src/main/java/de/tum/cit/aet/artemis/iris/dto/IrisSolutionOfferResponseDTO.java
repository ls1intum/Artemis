package de.tum.cit.aet.artemis.iris.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionOutcome;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionResponseVia;

/**
 * How a solution offer was answered, stored inside the offer like the answer of a quiz.
 *
 * @param via             a click, a typed message, or a switch that closed it
 * @param outcome         the result; null while the meaning of a typed message is still being read, and when its run failed before that
 * @param answeredAt      the time of the click, of sending the typed message, or of the switch
 * @param replyMessageId  the typed message, if the offer was answered by text
 * @param answerMessageId the answer of Iris that carried out the outcome
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisSolutionOfferResponseDTO(IrisSolutionResponseVia via, @Nullable IrisSolutionOutcome outcome, ZonedDateTime answeredAt, @Nullable Long replyMessageId,
        @Nullable Long answerMessageId) {

    /**
     * The response once Iris answered it.
     *
     * @param readOutcome     the outcome Iris read from a typed message; a stored outcome, such as a click, is kept
     * @param answerMessageId the answer of Iris
     * @return the completed response
     */
    public IrisSolutionOfferResponseDTO answeredBy(@Nullable IrisSolutionOutcome readOutcome, long answerMessageId) {
        return new IrisSolutionOfferResponseDTO(via, outcome != null ? outcome : readOutcome, answeredAt, replyMessageId, answerMessageId);
    }

    /**
     * The response after the run that should have carried it out failed: a click reopens the offer, so the student can click again; a typed message
     * stays the answer, but its meaning was not read.
     *
     * @return the response to store, or null to reopen the offer
     */
    public @Nullable IrisSolutionOfferResponseDTO afterFailedRun() {
        return via == IrisSolutionResponseVia.CLICK ? null : new IrisSolutionOfferResponseDTO(via, IrisSolutionOutcome.UNCLASSIFIED, answeredAt, replyMessageId, null);
    }
}
