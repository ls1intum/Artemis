package de.tum.cit.aet.artemis.fileupload.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.service.AssessmentUpdate;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO for updating a file upload assessment after an accepted complaint.
 *
 * @param feedbacks         the updated feedback items; required, since the new result copies them
 * @param complaintResponse the complaint response resolving the complaint
 * @param assessmentNote    the optional private assessment note
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record FileUploadAssessmentUpdateDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) @Nullable List<@NotNull @Valid FileUploadFeedbackInputDTO> feedbacks,
        @NotNull @Valid FileUploadComplaintResponseInputDTO complaintResponse, @Nullable String assessmentNote) {

    /**
     * Creates detached feedback entity state for the existing assessment service.
     *
     * @return the detached feedback entities, or {@code null} if no feedback list was provided
     */
    public @Nullable List<Feedback> feedbackEntities() {
        return feedbacks != null ? feedbacks.stream().map(FileUploadFeedbackInputDTO::toEntity).toList() : null;
    }

    /**
     * Adapts this REST input to the existing internal assessment update contract.
     *
     * @return the internal assessment update
     */
    public AssessmentUpdate toAssessmentUpdate() {
        return new AssessmentUpdate(feedbackEntities(), complaintResponse != null ? complaintResponse.toEntity() : null, assessmentNote);
    }
}
