package de.tum.cit.aet.artemis.iris.dto;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import org.jspecify.annotations.NonNull;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Context information for video content in lectures.
 * Provides information about which lecture unit video the user is watching and the current timestamp.
 * <p>
 * This context is NOT persisted in the database - it is only sent to Pyris to provide
 * more relevant and contextual responses based on what the user is currently viewing.
 *
 * @param type          the context type identifier (always "video")
 * @param lectureUnitId the ID of the lecture unit containing the video
 * @param timestamp     video timestamp in seconds (supports decimals like 125.5)
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisVideoContextDTO(@Schema(type = "string", allowableValues = {
        "video" }, requiredMode = Schema.RequiredMode.REQUIRED) @JsonProperty("type") @NonNull String type,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @Positive @NonNull Long lectureUnitId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @PositiveOrZero @NonNull Double timestamp) implements IrisMessageContextDTO{

    /**
     * Convenience constructor that automatically sets the type to "video".
     *
     * @param lectureUnitId the ID of the lecture unit
     * @param timestamp     video timestamp in seconds
     */
    public IrisVideoContextDTO(@NonNull Long lectureUnitId, @NonNull Double timestamp) {
        this("video", lectureUnitId, timestamp);
    }
}
