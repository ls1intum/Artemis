package de.tum.cit.aet.artemis.plagiarism.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;

/**
 * A submission of a plagiarism comparison with what decides whether its student may see the comparison.
 *
 * @param caseCommunicated whether the case of the student has a post that notified the student
 * @param verdict          the verdict of the case of the student
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ComparedSubmissionDTO(long submissionId, @Nullable String studentLogin, PlagiarismStatus status, boolean caseCommunicated, @Nullable PlagiarismVerdict verdict) {

    public boolean isStudentNotified() {
        return caseCommunicated || verdict != null;
    }
}
