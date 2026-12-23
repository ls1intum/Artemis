package de.tum.cit.aet.artemis.iris.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Counts for user messages sent in the window, including those in older sessions. SUM of BIGINT can return different numeric types across databases. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisDashboardResponseCountsDTO(Number messages, long sessions, Number unanswered, long unansweredSessions) {

    /** @return percentage of eligible messages that have no later assistant response */
    public double noResponseRate() {
        return messages.longValue() == 0 ? 0.0 : unanswered.doubleValue() / messages.longValue() * 100.0;
    }
}
