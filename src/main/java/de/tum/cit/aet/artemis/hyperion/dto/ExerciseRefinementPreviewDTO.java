package de.tum.cit.aet.artemis.hyperion.dto;

import java.io.Serializable;
import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.hyperion.domain.ExerciseRefinementScope;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * An owner-only, complete comparison of the existing exercise with the mechanically verified revision. The client can approve only the captured digest.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseRefinementPreviewDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String jobId, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String digest,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ExerciseRefinementScope scope, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant expiresAt,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int testCount, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int reviewFindings,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<ExerciseRefinementChangeDTO> changes) implements Serializable {

    /** A missing side denotes creation or deletion. Empty text is distinct from absence. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ExerciseRefinementChangeDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String path, @JsonInclude @Nullable String before,
            @JsonInclude @Nullable String after) implements Serializable {
    }
}
