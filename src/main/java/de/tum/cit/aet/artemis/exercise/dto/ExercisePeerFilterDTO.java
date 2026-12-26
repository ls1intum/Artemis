package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;
import java.util.Set;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import org.springframework.format.annotation.DateTimeFormat;

import com.fasterxml.jackson.annotation.JsonInclude;

/** The last deadline and ID of the newer page form a cursor, including when several exercises share a deadline. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExercisePeerFilterDTO(String search, String type, Set<@NotNull @Positive Long> excludedIds, @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) ZonedDateTime before,
        @Positive Long beforeId) {

    public ExercisePeerFilterDTO {
        search = search == null ? "" : search.strip();
        type = type == null ? "" : type;
        excludedIds = excludedIds == null ? Set.of() : excludedIds;
    }
}
