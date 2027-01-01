package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.sandbox.domain.PolicyReadOnlyReason;
import de.tum.cit.aet.artemis.sandbox.domain.SecurityViolationFeedbackLevel;
import de.tum.cit.aet.artemis.sandbox.domain.TestInputOutputManager;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.NetworkPermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestBehaviorDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestBehaviorDTO.FeedbackDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestBehaviorDTO.OutputDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestBehaviorDTO.TimeoutDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestBehaviorDTO.VisibilityDTO;

class PolicyTestBehaviorTest {

    private static final String PATH = "SecurityPolicy.yaml";

    /** A policy with every test behavior setting, in the form Ares documents for policy format 2. */
    private static final String POLICY = """
            thisPolicyFileCompliesToThePolicyVersion: 2
            regardingTheSupervisedCode:
              theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ
              theSupervisedCodeUsesTheFollowingPackage: "de.example"
              theFollowingClassesAreTestClasses:
                - "de.example.SortingTest"
              theFollowingResourceAccessesArePermitted:
                regardingFileSystemInteractions: [ ]
                regardingNetworkConnections:
                  - onTheHost: "localhost"
                    onThePort: 8080
                regardingCommandExecutions: [ ]
                regardingThreadCreations: [ ]
                regardingPackageImports: [ ]
                regardingTimeouts: [ ]
              theFollowingTestBehaviorIsConfigured:
                regardingTheStrictTimeoutForTheTestCases:
                  theStrictTimeoutIs: "2 SECONDS"
                  theGracePeriodIs: "500 MILLISECONDS"
                regardingTheOutputOfTheTestCases:
                  theOutputIsMirrored: true
                  theMaximumNumberOfOutputCharactersIs: 10000
                  theInputAndOutputAreManagedBy: CUSTOM
                  theCustomInputAndOutputManagerIs: "de.example.ConsoleManager"
                regardingTheFailureFeedbackForTheTestCases:
                  onlyPrivilegedExceptionsAreReported: true
                  theFailureMessageForOtherExceptionsIs: "Look at the \\"hints\\"."
                  theSecurityViolationFeedbackLevelIs: LOW
                regardingTheVisibilityAndScheduleOfTheTestCases:
                  theDeadlineIs: "2026-12-24 23:59 Europe/Berlin"
                  theDeadlineIsExtendedBy: "36 HOURS"
                  theHiddenTestsAreRunBefore: "2026-12-01 08:00 Europe/Berlin"
                  testsNotListedHereAreHidden: false
                  theFollowingTestsAreHidden:
                    - "de.example.SortingTest#testLargeInput"
                  theFollowingTestsArePublic: [ ]
            """;

    private static final SandboxTestBehaviorDTO BEHAVIOR = new SandboxTestBehaviorDTO(new TimeoutDTO("2 SECONDS", "500 MILLISECONDS"),
            new OutputDTO(true, 10000L, TestInputOutputManager.CUSTOM, "de.example.ConsoleManager"),
            new FeedbackDTO(true, "Look at the \"hints\".", SecurityViolationFeedbackLevel.LOW),
            new VisibilityDTO("2026-12-24 23:59 Europe/Berlin", "36 HOURS", "2026-12-01 08:00 Europe/Berlin", false, List.of("de.example.SortingTest#testLargeInput"), List.of()));

    private static SandboxPolicyDocumentDTO document(List<NetworkPermissionDTO> network, SandboxTestBehaviorDTO behavior) {
        return new SandboxPolicyDocumentDTO(PATH, "JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ", "de.example", null, List.of("de.example.SortingTest"), List.of(), network, List.of(),
                List.of(), List.of(), List.of(), behavior);
    }

    private static List<String> problemsOf(SandboxTestBehaviorDTO behavior) {
        return PolicyDocuments.validate(document(List.of(), behavior));
    }

    @Test
    void readsAndRendersEverySetting() {
        SandboxPolicyDocumentDTO document = PolicyDocuments.parse(PATH, POLICY, null).document();

        assertThat(document).isEqualTo(document(List.of(new NetworkPermissionDTO("localhost", 8080, true, true, true)), BEHAVIOR));
        assertThat(PolicyDocuments.validate(document)).isEmpty();
        assertThat(PolicyDocuments.render(document, null)).isEqualTo(POLICY);
    }

    @Test
    void readsAPolicyThatOmitsTheListsOfHiddenAndPublicTests() {
        String withoutLists = POLICY.substring(0, POLICY.indexOf("      theFollowingTestsAreHidden:"));

        SandboxPolicyDocumentDTO document = PolicyDocuments.parse(PATH, withoutLists, null).document();

        assertThat(document).isNotNull();
        assertThat(document.testBehavior().visibility().hiddenTests()).isEmpty();
        assertThat(document.testBehavior().visibility().publicTests()).isEmpty();
    }

    @Test
    void aPolicyWithoutSettingsStaysInFormatVersionOne() {
        SandboxTestBehaviorDTO nothing = new SandboxTestBehaviorDTO(null, new OutputDTO(null, null, null, null), new FeedbackDTO(null, null, null), null);

        String rendered = PolicyDocuments.render(document(List.of(new NetworkPermissionDTO("localhost", 8080, true, false, false)), null), null);

        assertThat(rendered).startsWith("thisPolicyFileCompliesToThePolicyVersion: 1\n").contains("openConnections: true").doesNotContain("theFollowingTestBehaviorIsConfigured");
        assertThat(PolicyDocuments.render(document(List.of(new NetworkPermissionDTO("localhost", 8080, true, false, false)), nothing), null)).isEqualTo(rendered);
    }

    @Test
    void refusesAnEndpointThatFormatVersionTwoWouldWiden() {
        SandboxPolicyDocumentDTO document = document(List.of(new NetworkPermissionDTO("localhost", 8080, true, false, true)), BEHAVIOR);

        assertThat(PolicyDocuments.validate(document))
                .containsExactly("With test behavior settings, every network endpoint must permit opening connections, sending and receiving.");
    }

    @ParameterizedTest
    @ValueSource(strings = { "PolicyVersion: 2|PolicyVersion: 1", "PolicyVersion: 2|PolicyVersion: 3", "CUSTOM|SOMETHING",
            "theStrictTimeoutIs: \"2 SECONDS\"|theStrictTimeoutIs: 2", "theOutputIsMirrored: true|theOutputIsMirrored: yes please", "theGracePeriodIs|theUnknownFieldIs",
            "onThePort: 8080|onThePort: 8080\n        sendData: true", "10000|9007199254740992" })
    void keepsAPolicyReadOnlyThatItCannotRepresent(String replacement) {
        String[] parts = replacement.split("\\|");

        assertThat(PolicyDocuments.parse(PATH, POLICY.replace(parts[0], parts[1]), null).reason()).isEqualTo(PolicyReadOnlyReason.UNSUPPORTED_CONTENT);
    }

    private static SandboxTestBehaviorDTO timeout(String limit, String gracePeriod) {
        return new SandboxTestBehaviorDTO(new TimeoutDTO(limit, gracePeriod), null, null, null);
    }

    private static SandboxTestBehaviorDTO output(Boolean mirrored, Long maximumCharacters, TestInputOutputManager managedBy, String customManager) {
        return new SandboxTestBehaviorDTO(null, new OutputDTO(mirrored, maximumCharacters, managedBy, customManager), null, null);
    }

    private static SandboxTestBehaviorDTO visibility(String deadline, String extension, String runBefore, List<String> hiddenTests, List<String> publicTests) {
        return new SandboxTestBehaviorDTO(null, null, null, new VisibilityDTO(deadline, extension, runBefore, true, hiddenTests, publicTests));
    }

    private static Stream<Arguments> invalidSettings() {
        String deadline = "2026-12-24 23:59 Europe/Berlin";
        return Stream.of(Arguments.of(timeout(null, null), "time limit"), Arguments.of(timeout("0 SECONDS", null), "time limit"),
                Arguments.of(timeout("2 seconds", null), "time limit"), Arguments.of(timeout("2 WEEKS", null), "time limit"),
                Arguments.of(timeout("9223372036854775807 DAYS", null), "time limit"), Arguments.of(timeout("2 SECONDS", "25 HOURS"), "grace period"),
                Arguments.of(output(true, 0L, null, null), "output characters"), Arguments.of(output(null, null, TestInputOutputManager.CUSTOM, null), "custom"),
                Arguments.of(output(null, null, TestInputOutputManager.CUSTOM, "not a class"), "custom"),
                Arguments.of(output(null, null, null, "de.example.ConsoleManager"), "custom"),
                Arguments.of(output(true, null, TestInputOutputManager.NONE, null), "neither be mirrored nor limited"),
                Arguments.of(visibility("2026-12-24 23:59", null, null, List.of(), List.of()), "time zone"),
                Arguments.of(visibility("2026-12-24 23:59 Nowhere/City", null, null, List.of(), List.of()), "time zone"),
                // The clocks skip this time.
                Arguments.of(visibility("2026-03-29 02:30 Europe/Berlin", null, null, List.of(), List.of()), "time zone"),
                Arguments.of(visibility(deadline, "0 HOURS", null, List.of(), List.of()), "extension"),
                Arguments.of(visibility(deadline, null, deadline, List.of(), List.of()), "before the deadline"),
                Arguments.of(visibility(deadline, null, null, List.of("no test"), List.of()), "test class or Class#method"),
                Arguments.of(visibility(deadline, null, null, List.of("de.example.SortingTest"), List.of("de.example.SortingTest")), "both hidden and public"));
    }

    @ParameterizedTest
    @MethodSource("invalidSettings")
    void refusesWhatAresWouldRefuse(SandboxTestBehaviorDTO behavior, String problem) {
        assertThat(problemsOf(behavior)).singleElement().asString().contains(problem);
    }
}
