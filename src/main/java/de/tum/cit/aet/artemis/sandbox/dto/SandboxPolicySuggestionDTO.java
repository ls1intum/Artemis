package de.tum.cit.aet.artemis.sandbox.dto;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.FindingVerdict;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionBuild;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionFailure;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionState;
import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolationCategory;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A suggestion of the security policies of a programming exercise: which resource accesses each test needs according to a language model, and the change of
 * the policies that Artemis built from it. Nothing is saved by a suggestion; an instructor reviews the change and saves it like a change of the policy editor.
 *
 * @param state             how far the suggestion is
 * @param startedAt         when it was started
 * @param baseCommitHash    the commit of the tests repository it was made for, which the change names as its base
 * @param outdated          whether the tests repository has another head commit by now, so that the change can no longer be saved
 * @param builds            the build results that were read, with the accesses Ares blocked in them
 * @param inputTruncated    whether the model saw only a part of the exercise, because the repositories, the problem statement or the failed tests exceed what is sent
 * @param tests             the accesses each test needs, with the reason the model gives
 * @param findings          the blocked accesses the model does not permit
 * @param change            the change of the policies; absent while the suggestion runs, if it failed, or if the policies already permit everything
 * @param assignmentChanges the tests the change assigns to another policy
 * @param failure           why the suggestion failed; only for a failed suggestion
 * @param problems          what the checks refused in the answer of the model; only for {@link PolicySuggestionFailure#INVALID_ANSWER}
 * @param warnings          what the change permits that the instructor should look at before saving it, e.g. a shell; only for a succeeded suggestion
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SandboxPolicySuggestionDTO(PolicySuggestionState state, ZonedDateTime startedAt, @Nullable String baseCommitHash, boolean outdated, List<BuildDTO> builds,
        boolean inputTruncated, List<TestDTO> tests, List<FindingDTO> findings, @Nullable SandboxPolicyChangeDTO change, List<AssignmentChangeDTO> assignmentChanges,
        @Nullable PolicySuggestionFailure failure, List<String> problems, List<String> warnings) {

    /**
     * Replaces lists that were omitted, because they are empty, by empty lists.
     */
    public SandboxPolicySuggestionDTO {
        builds = Objects.requireNonNullElse(builds, List.of());
        tests = Objects.requireNonNullElse(tests, List.of());
        findings = Objects.requireNonNullElse(findings, List.of());
        assignmentChanges = Objects.requireNonNullElse(assignmentChanges, List.of());
        problems = Objects.requireNonNullElse(problems, List.of());
        warnings = Objects.requireNonNullElse(warnings, List.of());
    }

    /**
     * The latest build result of the template or of the solution repository, as far as the suggestion read it.
     *
     * @param build           the repository
     * @param available       whether a build result exists
     * @param buildFailed     whether the build failed before the tests ran, e.g. because the code does not compile, so that it says nothing about blocked accesses
     * @param commitHash      the commit the build ran for, which is one of the tests repository if a change of the tests started it
     * @param completedAt     when the build finished
     * @param testCases       how many test cases ran
     * @param failedTestCases how many of them failed
     * @param blockedAccesses how many accesses Ares blocked
     * @param violations      the accesses Ares blocked; of very many of them only the first ones
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxSuggestionBuildDTO")
    public record BuildDTO(PolicySuggestionBuild build, boolean available, boolean buildFailed, @Nullable String commitHash, @Nullable ZonedDateTime completedAt, int testCases,
            int failedTestCases, int blockedAccesses, List<ViolationDTO> violations) {

        /**
         * Replaces an omitted list, because it is empty, by an empty list.
         */
        public BuildDTO {
            violations = Objects.requireNonNullElse(violations, List.of());
        }
    }

    /**
     * An access that Ares blocked in a test case.
     *
     * @param test     the test case as a policy assigns it, {@code Class#method}, or its name in the build result if it is no test case of the repository
     * @param category what kind of access was blocked; {@code OTHER} for an access no policy can permit
     * @param action   what the code tried to do, in the words of Ares
     * @param resource what it tried to access
     * @param caller   the method of the supervised code that was stopped
     * @param api      the method through which the access was made
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxSuggestionViolationDTO")
    public record ViolationDTO(String test, SecurityViolationCategory category, String action, @Nullable String resource, @Nullable String caller, @Nullable String api) {
    }

    /**
     * What a test needs.
     *
     * @param test        a test class for all of its test cases, or {@code Class#method} for a single test case
     * @param policyPaths the policies its test cases use after the change
     * @param accesses    the accesses it needs
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxSuggestionTestDTO")
    public record TestDTO(String test, List<String> policyPaths, List<AccessDTO> accesses) {

        /**
         * Replaces lists that were omitted, because they are empty, by empty lists.
         */
        public TestDTO {
            policyPaths = Objects.requireNonNullElse(policyPaths, List.of());
            accesses = Objects.requireNonNullElse(accesses, List.of());
        }
    }

    /**
     * One access a test needs.
     *
     * @param category   the section of the policy that permits it
     * @param resource   the file or directory, {@code host:port}, the command with its arguments, the thread class or the package
     * @param actions    what is permitted for the resource, e.g. {@code read} and {@code overwrite} for a file
     * @param maxThreads how many threads of a thread class are permitted; absent for every other resource
     * @param reason     why the test needs it, as the model says
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxSuggestionAccessDTO")
    public record AccessDTO(SecurityViolationCategory category, String resource, List<String> actions, @Nullable Integer maxThreads, @Nullable String reason) {

        /**
         * Replaces an omitted list, because it is empty, by an empty list.
         */
        public AccessDTO {
            actions = Objects.requireNonNullElse(actions, List.of());
        }
    }

    /**
     * A blocked access that the model does not permit.
     *
     * @param test        the test in which it was blocked; absent if it concerns no single test
     * @param access      what was blocked
     * @param verdict     whether a policy could permit it at all
     * @param explanation what the instructor should know or do about it, as the model says
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxSuggestionFindingDTO")
    public record FindingDTO(@Nullable String test, String access, FindingVerdict verdict, @Nullable String explanation) {
    }

    /**
     * A test that the change assigns to a policy or releases from one.
     *
     * @param entry      a test class for all of its test cases, or {@code Class#method} for a single test case
     * @param policyPath the path of the policy
     * @param assigned   whether the test uses the policy after the change; otherwise it no longer does
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxSuggestionAssignmentChangeDTO")
    public record AssignmentChangeDTO(String entry, String policyPath, boolean assigned) {
    }
}
