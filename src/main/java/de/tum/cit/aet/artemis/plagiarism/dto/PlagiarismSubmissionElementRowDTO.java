package de.tum.cit.aet.artemis.plagiarism.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Database projection of an element of a plagiarism submission.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PlagiarismSubmissionElementRowDTO(long plagiarismSubmissionId, long id, int column, int line, @Nullable String file, int length, @Nullable Integer endLine,
        @Nullable Integer endColumn) {

    public PlagiarismSubmissionElementDTO toResponse() {
        return new PlagiarismSubmissionElementDTO(id, column, line, file, length, endLine, endColumn);
    }
}
