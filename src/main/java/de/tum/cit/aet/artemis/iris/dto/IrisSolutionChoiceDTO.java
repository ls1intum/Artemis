package de.tum.cit.aet.artemis.iris.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;

/**
 * Server-created content of an Iris answer to a solution offer: the choice the answer carried out, whether the student clicked it or Iris read it from a typed reply.
 * Artemis stores it only if the answered offer has the button, so a stored choice is always one its offer made.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisSolutionChoiceDTO(String type, long offerMessageId, IrisSolutionChoice choice) {

    public static final String TYPE = "solution-choice";

    public IrisSolutionChoiceDTO(long offerMessageId, IrisSolutionChoice choice) {
        this(TYPE, offerMessageId, choice);
    }
}
