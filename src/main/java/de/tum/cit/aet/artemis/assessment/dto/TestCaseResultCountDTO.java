package de.tum.cit.aet.artemis.assessment.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** How many results passed and failed one test case. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record TestCaseResultCountDTO(String testName, long passed, long failed) {
}
