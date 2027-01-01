package de.tum.cit.aet.artemis.plagiarism.dto;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Database projection of a plagiarism result without its comparisons.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PlagiarismResultRowDTO(long id, long duration, @Nullable Instant createdDate, @Nullable String createdBy) {
}
