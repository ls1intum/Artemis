package de.tum.cit.aet.artemis.hyperion.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** A hypothetical learner's reading of the task. This is not a grading result. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StudentWalkthroughDTO(String firstStep, String ambiguity, String shortcut, String workload) {
}
