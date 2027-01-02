package de.tum.cit.aet.artemis.localci.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.programming.dto.BuildPhaseDTO;

/**
 * @param phases              phases of a new plan
 * @param dockerImage         image stored when the default plan is created
 * @param fallbackDockerImage image used at runtime when a container has no explicit image
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record BuildPhasesTemplateDTO(List<BuildPhaseDTO> phases, String dockerImage, String fallbackDockerImage) {
}
