package de.tum.cit.aet.artemis.hyperion.dto;

import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.hyperion.domain.ArtifactType;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO for artifact location information. The bare {@code @JsonInclude} sends {@code filePath} also when it is empty.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@Schema(description = "Location information for artifacts")
public record ArtifactLocationDTO(

        @NotNull @Schema(description = "Type of artifact", example = "PROBLEM_STATEMENT") ArtifactType type,

        @JsonInclude @NotNull @Schema(description = "Path to file, empty or problem_statement.md for problem statement", example = "src/main/java/Main.java") String filePath,

        @NotNull @Schema(description = "Start line number (1-based)") Integer startLine,

        @NotNull @Schema(description = "End line number (1-based)") Integer endLine,

        @Schema(description = "Optional inline replacement code for this location", nullable = true) String suggestedInlineFix) {

    public ArtifactLocationDTO(ArtifactType type, String filePath, Integer startLine, Integer endLine) {
        this(type, filePath, startLine, endLine, null);
    }
}
