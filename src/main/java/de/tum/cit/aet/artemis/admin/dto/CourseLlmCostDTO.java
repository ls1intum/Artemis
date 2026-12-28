package de.tum.cit.aet.artemis.admin.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Known cost and number of requests that could not be priced. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CourseLlmCostDTO(double totalCostUsd, long unpricedRequests) {
}
