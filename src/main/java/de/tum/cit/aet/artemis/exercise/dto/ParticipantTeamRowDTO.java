package de.tum.cit.aet.artemis.exercise.dto;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The columns of a team, as the participation details report it.
 *
 * @param id               the id of the team
 * @param createdDate      when the team was created
 * @param createdBy        who created the team
 * @param lastModifiedDate when the team was changed
 * @param lastModifiedBy   who changed the team
 * @param name             the name of the team
 * @param shortName        the short name of the team
 * @param image            the picture of the team
 * @param ownerId          the tutor who is responsible for the team
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ParticipantTeamRowDTO(@Nullable Long id, @Nullable Instant createdDate, @Nullable String createdBy, @Nullable Instant lastModifiedDate,
        @Nullable String lastModifiedBy, @Nullable String name, @Nullable String shortName, @Nullable String image, @Nullable Long ownerId) {
}
