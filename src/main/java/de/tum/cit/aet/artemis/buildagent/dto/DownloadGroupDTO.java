package de.tum.cit.aet.artemis.buildagent.dto;

import java.io.Serializable;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The dependencies of one kind that a build downloaded, for example the Gradle libraries it resolved.
 * <p>
 * The kind is the name of a {@link DownloadKind}. It is a string so that a build agent that knows more kinds than a core node can still hand over its result.
 *
 * @param kind     the kind of the downloaded dependencies
 * @param count    how many dependencies of this kind the build downloaded
 * @param examples the first few of them, as a reader would name them, for example {@code de.tum.cit.ase:ares:2.2.2}
 */
// NOTE: build agents hand this over to core nodes through the distributed map of build downloads, see BuildDownloadsDTO
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
public record DownloadGroupDTO(String kind, int count, List<String> examples) implements Serializable {
}
