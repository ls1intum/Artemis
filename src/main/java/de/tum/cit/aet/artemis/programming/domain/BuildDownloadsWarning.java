package de.tum.cit.aet.artemis.programming.domain;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What the latest build of a template or solution repository downloaded although the Docker image does not contain it. It is stored as one JSON document with the
 * participation, shown to instructors as a warning, and removed again by a later build of the repository that downloads nothing.
 * <p>
 * Unknown properties are ignored so that rows written by a newer version stay readable.
 *
 * @param dockerImage the Docker image the build ran in
 * @param megabytes   the amount the build container received over the network, in megabytes
 * @param kinds       the kinds of dependencies that were downloaded, as the names of the download kinds, empty if the build agent could not classify the download
 * @param details     the downloaded dependencies as the instructor knows them, for example the Gradle version and the first libraries, or the amount if the build agent could
 *                        not classify the download
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonIgnoreProperties(ignoreUnknown = true)
public record BuildDownloadsWarning(String dockerImage, long megabytes, List<String> kinds, String details) {
}
