package de.tum.cit.aet.artemis.tutorialgroup.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Student fields read only when the instructor includes registrations in the export. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TutorialGroupStudentExportRowDTO(long tutorialGroupId, @Nullable String registrationNumber, @Nullable String firstName, @Nullable String lastName) {
}
