package de.tum.cit.aet.artemis.sandbox.dto;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.sandbox.domain.PolicyReadOnlyReason;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The security policies of a programming exercise as the policy editor shows them, read from one commit of its tests repository.
 *
 * @param baseCommitHash        the commit the policies were read from; a change of them names it, so that it can be refused if the policies changed since
 * @param lastCommit            that commit, with its author and date
 * @param frameworkVersion      the Ares version the build file of that commit pins; absent if it pins none
 * @param scanAvailable         whether the build of that commit attaches the Ares agent, which scanning the libraries students use needs
 * @param testBehaviorAvailable whether the pinned Ares version reads test behavior settings
 * @param policies              the policy files that active {@code @Policy} annotations point to, sorted by path
 * @param newPolicyTemplate     the document a new policy starts with: the language configuration of the build tool and the package of the exercise; absent if
 *                                  the build tool cannot be detected
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SandboxPoliciesDTO(String baseCommitHash, CommitDTO lastCommit, @Nullable String frameworkVersion, boolean scanAvailable, boolean testBehaviorAvailable,
        List<PolicyDTO> policies, @Nullable SandboxPolicyDocumentDTO newPolicyTemplate) {

    /**
     * Replaces an omitted list, because it is empty, by an empty list.
     */
    public SandboxPoliciesDTO {
        policies = Objects.requireNonNullElse(policies, List.of());
    }

    /**
     * A commit of the tests repository.
     *
     * @param hash       the full commit hash
     * @param authorName the name of its author
     * @param date       when it was authored
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxPolicyCommitDTO")
    public record CommitDTO(String hash, @Nullable String authorName, ZonedDateTime date) {
    }

    /**
     * One policy file.
     *
     * @param policyPath     the path relative to the root of the tests repository, as the annotations name it
     * @param content        the content of the file as committed; absent if it cannot be read
     * @param document       the content as the editor edits it; absent if the policy is shown read-only
     * @param readOnlyReason why the editor cannot change the file without losing something; absent if it can
     * @param errorLine      the 1-based line of the YAML error, only for {@link PolicyReadOnlyReason#YAML_ERROR}
     * @param assignedTests  the tests that use the policy: a test class for all of its test cases, or {@code Class#method} for a single test case
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxPolicyDTO")
    public record PolicyDTO(String policyPath, @Nullable String content, @Nullable SandboxPolicyDocumentDTO document, @Nullable PolicyReadOnlyReason readOnlyReason,
            @Nullable Integer errorLine, List<String> assignedTests) {

        /**
         * Replaces an omitted list, because it is empty, by an empty list.
         */
        public PolicyDTO {
            assignedTests = Objects.requireNonNullElse(assignedTests, List.of());
        }
    }
}
