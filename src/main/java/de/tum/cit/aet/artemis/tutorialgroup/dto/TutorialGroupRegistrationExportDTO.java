package de.tum.cit.aet.artemis.tutorialgroup.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupRegistrationType;

/** Fields of a tutorial group registration used by the course archive. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TutorialGroupRegistrationExportDTO(Long groupId, String groupTitle, @Nullable String login, @Nullable String firstName, @Nullable String lastName,
        @Nullable TutorialGroupRegistrationType type) {
}
