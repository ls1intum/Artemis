package de.tum.cit.aet.artemis.iris.dto;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Daily user and LLM message counts, including intermediate LLM messages. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisDashboardDailyMessagesDTO(LocalDate day, long userMessages, long llmMessages) {
}
