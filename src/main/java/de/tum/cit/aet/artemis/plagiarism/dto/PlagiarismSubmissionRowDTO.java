package de.tum.cit.aet.artemis.plagiarism.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparisonSide;

/**
 * Database projection of one side of a plagiarism comparison.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PlagiarismSubmissionRowDTO(long comparisonId, PlagiarismComparisonSide side, long id, long submissionId, @Nullable String studentLogin, int size,
        @Nullable Double score) {

    /**
     * @param shownStudentLogin the login to show, which hides the student in the view of other students
     * @param elements          the elements of the submission, or null to leave them out
     * @return the submission in the form in which the client receives it
     */
    public PlagiarismSubmissionDTO toResponse(@Nullable String shownStudentLogin, @Nullable List<PlagiarismSubmissionElementDTO> elements) {
        return new PlagiarismSubmissionDTO(id, submissionId, shownStudentLogin, elements, size, score);
    }
}
