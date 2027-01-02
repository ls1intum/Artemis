package de.tum.cit.aet.artemis.lecture.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import java.util.BitSet;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import io.swagger.v3.oas.annotations.media.Schema;

/** One checkpoint, in seconds. The version is zero on first play and the last observed cursor version thereafter. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LectureUnitProgressUpdateDTO(@NotBlank @Size(max = 64) @Schema(requiredMode = REQUIRED) String mediaRevision,
        @NotNull @PositiveOrZero @Schema(requiredMode = REQUIRED) Double position, @NotNull @Positive @Max(86400) @Schema(requiredMode = REQUIRED) Double duration,
        @NotNull @PositiveOrZero @Schema(requiredMode = REQUIRED) Long version,
        @NotNull @Size(max = 256) @JsonInclude @Schema(requiredMode = REQUIRED) List<@NotNull @Valid LecturePlaybackRangeDTO> ranges, @Nullable Boolean finalCheckpoint) {

    static final int INTERVAL_SECONDS = 10;

    /** A played interval. A seek starts a separate interval. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record LecturePlaybackRangeDTO(@NotNull @PositiveOrZero @Schema(requiredMode = REQUIRED) Double start, @NotNull @Positive @Schema(requiredMode = REQUIRED) Double end) {
    }

    /** @return the validated coverage as one bit per ten seconds, at most 1,080 bytes for a day of video */
    public BitSet playedIntervals() {
        if (!Double.isFinite(duration) || !Double.isFinite(position) || position > duration) {
            throw new BadRequestAlertException("Invalid playback position or duration", "lectureUnit", "invalidPlaybackPosition");
        }
        BitSet played = new BitSet();
        for (var range : ranges) {
            if (!Double.isFinite(range.start()) || !Double.isFinite(range.end()) || range.start() >= range.end() || range.end() > duration) {
                throw new BadRequestAlertException("Invalid playback range", "lectureUnit", "invalidPlaybackRange");
            }
            played.set(nearestBoundary(range.start()), nearestBoundary(range.end()));
        }
        return played;
    }

    // Round both ends to the same boundaries so splitting a range at a checkpoint cannot change coverage.
    // The final interval may be shorter than ten seconds. Only the coverage is rounded, never the resume position.
    private int nearestBoundary(double seconds) {
        int interval = (int) (seconds / INTERVAL_SECONDS);
        double start = (double) interval * INTERVAL_SECONDS;
        double end = Math.min(start + INTERVAL_SECONDS, duration);
        return seconds > (start + end) / 2 ? interval + 1 : interval;
    }
}
