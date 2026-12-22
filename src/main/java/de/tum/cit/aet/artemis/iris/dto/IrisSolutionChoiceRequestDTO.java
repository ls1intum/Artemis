package de.tum.cit.aet.artemis.iris.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;

/**
 * A click on a button of a solution offer.
 *
 * @param choice   the clicked button
 * @param clientId the browser tab of the click, so a command Iris issues while answering is addressed back to it
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisSolutionChoiceRequestDTO(@NotNull IrisSolutionChoice choice, @Size(max = 64) @Nullable String clientId) {
}
