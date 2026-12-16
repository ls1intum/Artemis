package de.tum.cit.aet.artemis.buildagent.dto;

import java.io.Serializable;
import java.util.List;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What a build container fetched over the network, which the Docker image of the build does not contain.
 *
 * @param receivedBytes the bytes the container received over the network
 * @param groups        the downloaded dependencies by kind, empty if the build agent did not classify the download or recognized none of the known kinds
 */
// NOTE: build agents hand this over to core nodes through the distributed map of build downloads, so a component added here has to be nullable or has a default
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
public record BuildDownloadsDTO(long receivedBytes, List<DownloadGroupDTO> groups) implements Serializable {

    public BuildDownloadsDTO {
        groups = Objects.requireNonNullElse(groups, List.of());
    }
}
