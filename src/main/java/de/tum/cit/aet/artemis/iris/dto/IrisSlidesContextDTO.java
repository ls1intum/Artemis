package de.tum.cit.aet.artemis.iris.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;

import org.jspecify.annotations.NonNull;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Context information for slide/PDF content in lectures.
 * Provides information about which lecture unit slides the user is viewing and the current page number.
 * <p>
 * This context is NOT persisted in the database - it is only sent to Pyris to provide
 * more relevant and contextual responses based on what the user is currently viewing.
 *
 * @param type          the context type identifier (always "slides")
 * @param lectureUnitId the ID of the lecture unit containing the slides/PDF
 * @param page          the current page number
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisSlidesContextDTO(@Schema(type = "string", allowableValues = {
        "slides" }, requiredMode = Schema.RequiredMode.REQUIRED) @JsonProperty("type") @NonNull String type,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @Positive @NonNull Long lectureUnitId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @Min(1) @NonNull Integer page) implements IrisMessageContextDTO{

    /**
     * Convenience constructor that automatically sets the type to "slides".
     *
     * @param lectureUnitId the ID of the lecture unit
     * @param page          the current page number
     */
    public IrisSlidesContextDTO(@NonNull Long lectureUnitId, @NonNull Integer page) {
        this("slides", lectureUnitId, page);
    }
}
