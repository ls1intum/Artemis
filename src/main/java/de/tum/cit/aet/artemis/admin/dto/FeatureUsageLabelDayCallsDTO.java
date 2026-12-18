package de.tum.cit.aet.artemis.admin.dto;

import java.time.LocalDate;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Actions and views of one feature on one day. Only used internally, to build the small trend line each feature row shows.
 *
 * @param featureLabel the feature label, absent for an inventory row that carries none
 * @param usageDay     the UTC day
 * @param callCount    actions and views on that day
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FeatureUsageLabelDayCallsDTO(@Nullable String featureLabel, LocalDate usageDay, long callCount) {
}
