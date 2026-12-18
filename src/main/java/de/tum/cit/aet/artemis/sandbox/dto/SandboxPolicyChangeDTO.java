package de.tum.cit.aet.artemis.sandbox.dto;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A change of the security policies that the policy editor saves in one commit of the tests repository.
 *
 * @param baseCommitHash     the commit the editor loaded the policies from, see {@link SandboxPoliciesDTO#baseCommitHash()}; the change is refused if the
 *                               policies changed since
 * @param commitMessage      the message of the commit; absent for the default message
 * @param policies           the policy files to write, each with the tests that use it
 * @param removedPolicyPaths the paths of the policies to delete; their tests no longer use a policy file
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SandboxPolicyChangeDTO(@Nullable String baseCommitHash, @Nullable String commitMessage, List<PolicyChangeDTO> policies, List<String> removedPolicyPaths) {

    /**
     * Replaces omitted lists by empty ones.
     */
    public SandboxPolicyChangeDTO {
        policies = Objects.requireNonNullElse(policies, List.of());
        removedPolicyPaths = Objects.requireNonNullElse(removedPolicyPaths, List.of());
    }

    /**
     * One policy file to write.
     *
     * @param previousPolicyPath the path the file has in the repository; absent for a new policy, and another path than the document's when it is renamed
     * @param document           the content of the policy
     * @param assignedTests      the tests that use the policy: a test class for all of its test cases, or {@code Class#method} for a single test case
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxPolicyChangeEntryDTO")
    public record PolicyChangeDTO(@Nullable String previousPolicyPath, SandboxPolicyDocumentDTO document, List<String> assignedTests) {

        /**
         * Replaces omitted tests by an empty list.
         */
        public PolicyChangeDTO {
            assignedTests = Objects.requireNonNullElse(assignedTests, List.of());
        }
    }
}
