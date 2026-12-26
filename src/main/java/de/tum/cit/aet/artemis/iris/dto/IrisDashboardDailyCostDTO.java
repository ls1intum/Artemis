package de.tum.cit.aet.artemis.iris.dto;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Daily provider costs and the number of requests without prices. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisDashboardDailyCostDTO(LocalDate day, Number chatCost, Number otherCost, long unpricedRequests) {
}
