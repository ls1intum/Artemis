package de.tum.cit.aet.artemis.exam.dto.conduction;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.LockRepositoryPolicy;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPenaltyPolicy;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;

/**
 * The active submission policy of an exam programming exercise, as the exam-taking client reads it.
 * <p>
 * {@code StudentExamResource.prepareStudentExamForConduction} attaches the policy to every programming exercise of the
 * student exam, and {@code ProgrammingSubmissionPolicyStatusComponent} renders the student's remaining submission
 * allowance from {@code active}, {@code submissionLimit}, {@code type} and (for a penalty policy)
 * {@code exceedingPenalty}. Without these the server still enforces the lock / penalty while the student cannot see
 * the allowance, so the fields must stay on the wire.
 * <p>
 * {@code type} reproduces the entity's {@code @JsonTypeInfo} discriminator ({@code lock_repository} /
 * {@code submission_penalty}) that the client's {@code SubmissionPolicyType} switches on.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SubmissionPolicyForConductionDTO(Long id, String type, Boolean active, Integer submissionLimit, @Nullable Double exceedingPenalty) {

    /**
     * Extracts the client-read fields of a submission policy.
     *
     * @param submissionPolicy the policy to convert, may be null
     * @return the converted DTO, or null if there is no policy
     */
    @Nullable
    public static SubmissionPolicyForConductionDTO of(@Nullable SubmissionPolicy submissionPolicy) {
        if (submissionPolicy == null) {
            return null;
        }
        String type = switch (submissionPolicy) {
            case LockRepositoryPolicy ignored -> "lock_repository";
            case SubmissionPenaltyPolicy ignored -> "submission_penalty";
            default -> null;
        };
        Double exceedingPenalty = submissionPolicy instanceof SubmissionPenaltyPolicy penaltyPolicy ? penaltyPolicy.getExceedingPenalty() : null;
        return new SubmissionPolicyForConductionDTO(submissionPolicy.getId(), type, submissionPolicy.isActive(), submissionPolicy.getSubmissionLimit(), exceedingPenalty);
    }
}
