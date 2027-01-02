package de.tum.cit.aet.artemis.exercise.dto;

import java.io.Serializable;
import java.util.List;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.MathMode;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record RenderedProblemStatementDTO(@Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, description = "Left out if the problem statement is blank") @NonNull String html,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NonNull String contentHash, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NonNull String rendererVersion,
        @Nullable String interactiveScript, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) @NonNull MathMode mathMode, @Nullable List<MathDiagnosticDTO> mathDiagnostics)
        implements Serializable {

    /** The zero-based formula in reading order, with the reason its source is visible. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record MathDiagnosticDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) int occurrence, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String code)
            implements Serializable {
    }

    public RenderedProblemStatementDTO {
        // @JsonInclude(NON_EMPTY) omits empty strings during serialization (e.g. an empty html for blank
        // markdown). Normalize them back on deserialization so the @NonNull contract holds and consumers
        // never observe null for these always-present output fields.
        html = html == null ? "" : html;
        contentHash = contentHash == null ? "" : contentHash;
        rendererVersion = rendererVersion == null ? "" : rendererVersion;
    }
}
