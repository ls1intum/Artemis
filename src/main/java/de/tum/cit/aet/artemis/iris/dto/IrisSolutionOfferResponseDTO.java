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
 * @param outcome         the result; null while classifying a typed answer, UNCLASSIFIED if the run failed
 * @param answeredAt      the time of the click, of sending the typed message, or of the switch
 * @param replyMessageId  the typed message, if the offer was answered by text
 * @param answerMessageId the answer of Iris that carried out the outcome
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisSolutionOfferResponseDTO(IrisSolutionResponseVia via, @Nullable IrisSolutionOutcome outcome, ZonedDateTime answeredAt, @Nullable Long replyMessageId,
        @Nullable Long answerMessageId) {

    /** A click already has an outcome. Only a text response needs classification. */
    public IrisSolutionOfferResponseDTO answeredBy(@Nullable IrisSolutionOutcome readOutcome, long answerMessageId) {
        return new IrisSolutionOfferResponseDTO(via, outcome != null ? outcome : readOutcome, answeredAt, replyMessageId, answerMessageId);
    }

    public @Nullable IrisSolutionOfferResponseDTO afterFailedRun() {
        return via == IrisSolutionResponseVia.CLICK ? null : new IrisSolutionOfferResponseDTO(via, IrisSolutionOutcome.UNCLASSIFIED, answeredAt, replyMessageId, null);
    }
}
