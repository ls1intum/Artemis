package de.tum.cit.aet.artemis.sandbox.dto;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.sandbox.domain.CompatibilityVerdict;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * What a change of the security policies would write, without writing it, so that the editor can show it for review.
 *
 * @param files             the policy files and the test classes the change writes, before and after
 * @param frameworkVersion  the Ares version the tests repository pins; absent if it pins none
 * @param verdict           whether that version accepts the policies after the change
 * @param problems          what the version does not accept, per policy file; empty unless {@code INCOMPATIBLE}
 * @param assignmentProblem why a commit of the change would refuse to rewrite the {@code @Policy} annotations of the test classes, e.g. because an
 *                              assignment is incomplete; absent if it would rewrite them. A preview of one policy while the change is being edited may still show
 *                              the policy, but the change cannot be saved as it is.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SandboxPolicyPreviewDTO(List<FileDTO> files, @Nullable String frameworkVersion, CompatibilityVerdict verdict, List<String> problems,
        @Nullable String assignmentProblem) {

    /**
     * Replaces omitted lists by empty ones.
     */
    public SandboxPolicyPreviewDTO {
        files = Objects.requireNonNullElse(files, List.of());
        problems = Objects.requireNonNullElse(problems, List.of());
    }

    /**
     * A file before and after the change.
     *
     * @param path         the path relative to the root of the tests repository
     * @param previousPath the path the file had before; differs from {@code path} for a renamed policy and is absent for a new one
     * @param before       the content as committed; absent for a new policy
     * @param after        the content the change writes; absent for a deleted policy
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxPolicyPreviewFileDTO")
    public record FileDTO(String path, @Nullable String previousPath, @Nullable String before, @Nullable String after) {
    }
}
