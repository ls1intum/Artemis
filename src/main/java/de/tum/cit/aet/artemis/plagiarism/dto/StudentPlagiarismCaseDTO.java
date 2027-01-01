package de.tum.cit.aet.artemis.plagiarism.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;

/**
 * A plagiarism case that was communicated to a student.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StudentPlagiarismCaseDTO(long id, long exerciseId, long courseId, @Nullable PlagiarismVerdict verdict, boolean createdByContinuousPlagiarismControl) {
}
