package de.tum.cit.aet.artemis.assessment.dto;

import java.io.Serializable;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Tells an assessor that they no longer hold the assessment lock of a submission, because another user cancelled their assessment or took it over.
 *
 * @param submissionId the submission the assessor had open
 * @param resultId     the result of the assessor that was released or taken over, {@code null} if it is unknown
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record AssessmentLockLostDTO(long submissionId, @Nullable Long resultId) implements Serializable {
}
