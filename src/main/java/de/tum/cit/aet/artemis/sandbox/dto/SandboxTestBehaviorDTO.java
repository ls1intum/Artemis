package de.tum.cit.aet.artemis.sandbox.dto;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolationFeedbackLevel;
import de.tum.cit.aet.artemis.sandbox.domain.TestInputOutputManager;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The section {@code theFollowingTestBehaviorIsConfigured} of a policy file as the policy editor edits it. Every component is absent unless the policy
 * configures it; Ares then uses its default. A duration is text such as {@code 2 SECONDS}, a date is text such as {@code 2026-12-24 23:59 Europe/Berlin}.
 *
 * @param timeout    {@code regardingTheStrictTimeoutForTheTestCases}
 * @param output     {@code regardingTheOutputOfTheTestCases}
 * @param feedback   {@code regardingTheFailureFeedbackForTheTestCases}
 * @param visibility {@code regardingTheVisibilityAndScheduleOfTheTestCases}
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SandboxTestBehaviorDTO(@Nullable TimeoutDTO timeout, @Nullable OutputDTO output, @Nullable FeedbackDTO feedback, @Nullable VisibilityDTO visibility) {

    /**
     * How long a test case may run.
     *
     * @param limit       {@code theStrictTimeoutIs}
     * @param gracePeriod {@code theGracePeriodIs}
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxTestTimeoutDTO")
    public record TimeoutDTO(String limit, @Nullable String gracePeriod) {
    }

    /**
     * What happens to the console input and output of a test case.
     *
     * @param mirrored          {@code theOutputIsMirrored}
     * @param maximumCharacters {@code theMaximumNumberOfOutputCharactersIs}
     * @param managedBy         {@code theInputAndOutputAreManagedBy}
     * @param customManager     {@code theCustomInputAndOutputManagerIs}
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxTestOutputDTO")
    public record OutputDTO(@Nullable Boolean mirrored, @Nullable Long maximumCharacters, @Nullable TestInputOutputManager managedBy, @Nullable String customManager) {
    }

    /**
     * What students see when a test case fails.
     *
     * @param privilegedOnly {@code onlyPrivilegedExceptionsAreReported}
     * @param message        {@code theFailureMessageForOtherExceptionsIs}
     * @param violationLevel {@code theSecurityViolationFeedbackLevelIs}
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxTestFeedbackDTO")
    public record FeedbackDTO(@Nullable Boolean privilegedOnly, @Nullable String message, @Nullable SecurityViolationFeedbackLevel violationLevel) {
    }

    /**
     * Which test cases are hidden, and until when.
     *
     * @param deadline       {@code theDeadlineIs}
     * @param extension      {@code theDeadlineIsExtendedBy}
     * @param runBefore      {@code theHiddenTestsAreRunBefore}
     * @param hideOtherTests {@code testsNotListedHereAreHidden}
     * @param hiddenTests    {@code theFollowingTestsAreHidden}
     * @param publicTests    {@code theFollowingTestsArePublic}
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxTestVisibilityDTO")
    public record VisibilityDTO(String deadline, @Nullable String extension, @Nullable String runBefore, boolean hideOtherTests, List<String> hiddenTests,
            List<String> publicTests) {

        /**
         * Replaces lists that the client omitted, because they are empty, by empty lists.
         */
        public VisibilityDTO {
            hiddenTests = Objects.requireNonNullElse(hiddenTests, List.of());
            publicTests = Objects.requireNonNullElse(publicTests, List.of());
        }
    }
}
