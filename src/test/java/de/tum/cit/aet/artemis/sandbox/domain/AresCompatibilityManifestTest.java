package de.tum.cit.aet.artemis.sandbox.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.sandbox.util.SecurityPolicySchema;

/**
 * Tests the compatibility manifest of decision B10 of Ares2 issue #386: the bundled manifest, how a policy is checked against a release, and which manifests
 * are refused.
 */
class AresCompatibilityManifestTest {

    private static final Path MANIFEST = Path.of("src", "main", "resources", "sandbox", "ares-compatibility.yml");

    private static final List<Path> TEMPLATE_POLICIES = List.of(
            Path.of("src", "main", "resources", "templates", "java", "test", "gradle", "projectTemplate", "SecurityPolicy.yaml"),
            Path.of("src", "main", "resources", "templates", "java", "test", "maven", "projectTemplate", "SecurityPolicy.yaml"),
            Path.of("src", "main", "resources", "templates", "java", "test", "stageSecurityPolicy.yaml"));

    /** The start of a manifest with one release, whose fields follow. */
    private static final String RELEASE = "manifestVersion: 1\nreleases:\n  - ";

    /** Uses every field Ares 2.2.1 accepts, including every key of every resource permission. */
    private static final String FULL_POLICY = """
            thisPolicyFileCompliesToThePolicyVersion: 1
            regardingTheSupervisedCode:
              theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ
              theSupervisedCodeUsesTheFollowingPackage: "de.example"
              theMainClassInsideThisPackageIs: "Client"
              theFollowingClassesAreTestClasses: [ "de.example.SortingTest" ]
              theFollowingTestBehaviorIsConfigured: { }
              theFollowingResourceAccessesArePermitted:
                regardingFileSystemInteractions:
                  - onThisPathAndAllPathsBelow: "data.txt"
                    readAllFiles: true
                    overwriteAllFiles: false
                    createAllFiles: false
                    executeAllFiles: false
                    deleteAllFiles: false
                regardingNetworkConnections:
                  - onTheHost: "localhost"
                    onThePort: 8080
                    openConnections: true
                    sendData: true
                    receiveData: true
                regardingCommandExecutions:
                  - executeTheCommand: "echo"
                    withTheseArguments: [ "hello" ]
                regardingThreadCreations:
                  - createTheFollowingNumberOfThreads: 1
                    ofThisClass: "java.lang.Thread"
                regardingPackageImports:
                  - importTheFollowingPackage: "java.util"
                regardingTimeouts:
                  - timeout: 10
            """;

    private static AresCompatibilityManifest manifest;

    @BeforeAll
    static void readTheBundledManifest() throws IOException {
        manifest = AresCompatibilityManifest.parse(Files.readString(MANIFEST, StandardCharsets.UTF_8));
    }

    @Test
    void theBundledManifestListsTheVersionTheSchemaWasVerifiedAgainst() {
        assertThat(manifest.release(SecurityPolicySchema.VERIFIED_ARES_VERSION)).hasValueSatisfying(release -> {
            assertThat(release.minimumFormatVersion()).isEqualTo(1);
            assertThat(release.maximumFormatVersion()).isEqualTo(1);
        });
    }

    @Test
    void onlyAReleaseWithEveryCategoryInPolicyFormatTwoAcceptsTestBehavior() {
        Set<String> categories = Stream
                .of("regardingTheStrictTimeoutForTheTestCases", "regardingTheOutputOfTheTestCases", "regardingTheFailureFeedbackForTheTestCases",
                        "regardingTheVisibilityAndScheduleOfTheTestCases")
                .map(category -> "regardingTheSupervisedCode.theFollowingTestBehaviorIsConfigured." + category).collect(Collectors.toSet());

        assertThat(manifest.release(SecurityPolicySchema.VERIFIED_ARES_VERSION)).hasValueSatisfying(release -> assertThat(release.acceptsTestBehavior()).isFalse());
        assertThat(new AresRelease("9.0.0", 1, 2, categories, List.of()).acceptsTestBehavior()).isTrue();
        assertThat(new AresRelease("9.0.0", 1, 1, categories, List.of()).acceptsTestBehavior()).isFalse();
        assertThat(new AresRelease("9.0.0", 1, 2, Set.of(categories.iterator().next()), List.of()).acceptsTestBehavior()).isFalse();
    }

    @Test
    void theVerifiedVersionAcceptsEveryFieldItsSchemaAccepts() {
        assertThat(SecurityPolicySchema.isValid(FULL_POLICY)).isTrue();
        assertThat(manifest.check(SecurityPolicySchema.VERIFIED_ARES_VERSION, FULL_POLICY)).isEqualTo(CompatibilityCheck.COMPATIBLE);
    }

    @ParameterizedTest
    @ValueSource(strings = { "2.2.1", "2.2.2" })
    void theBundledReleasesAcceptThePoliciesOfTheTemplates(String version) throws IOException {
        for (Path templatePolicy : TEMPLATE_POLICIES) {
            String policy = Files.readString(templatePolicy, StandardCharsets.UTF_8);
            assertThat(manifest.check(version, policy).verdict()).as(templatePolicy.toString()).isEqualTo(CompatibilityVerdict.COMPATIBLE);
        }
    }

    @Test
    void anUnknownFieldIsReportedOnceByItsOutermostPath() {
        String policy = FULL_POLICY.replace("theFollowingTestBehaviorIsConfigured: { }", """
                theFollowingTestBehaviorIsConfigured:
                    regardingStrictTimeouts:
                      theTimeoutIs: 2
                      theTimeUnitIs: SECONDS
                """.indent(2).stripTrailing().stripLeading());

        CompatibilityCheck check = manifest.check(SecurityPolicySchema.VERIFIED_ARES_VERSION, policy);

        assertThat(check.verdict()).isEqualTo(CompatibilityVerdict.INCOMPATIBLE);
        assertThat(check.unsupportedFields()).containsExactly("regardingTheSupervisedCode.theFollowingTestBehaviorIsConfigured.regardingStrictTimeouts");
        assertThat(check.unsupportedFormatVersion()).isNull();
        // Ares 2.2.1 itself refuses the same policy.
        assertThat(SecurityPolicySchema.isValid(policy)).isFalse();
    }

    @Test
    void unknownFieldsAtTheRootAndInListEntriesAreReportedWithTheirPath() {
        String policy = "basedOnTheFollowingPreset: SMOKE_TEST\n" + FULL_POLICY.replace("readAllFiles: true", "readAllFiles: true\n        followSymbolicLinks: true")
                .replace("onThePort: 8080", "onThePort: 8080\n        followSymbolicLinks: true");

        CompatibilityCheck check = manifest.check(SecurityPolicySchema.VERIFIED_ARES_VERSION, policy);

        assertThat(check.verdict()).isEqualTo(CompatibilityVerdict.INCOMPATIBLE);
        assertThat(check.unsupportedFields()).containsExactly("basedOnTheFollowingPreset",
                "regardingTheSupervisedCode.theFollowingResourceAccessesArePermitted.regardingFileSystemInteractions[].followSymbolicLinks",
                "regardingTheSupervisedCode.theFollowingResourceAccessesArePermitted.regardingNetworkConnections[].followSymbolicLinks");
    }

    @Test
    void theSameUnknownFieldInSeveralListEntriesIsReportedOnce() {
        String policy = FULL_POLICY.replace("""
                    regardingPackageImports:
                      - importTheFollowingPackage: "java.util"
                """, """
                    regardingPackageImports:
                      - importTheFollowingPackage: "java.util"
                        transitively: true
                      - importTheFollowingPackage: "java.io"
                        transitively: true
                """);

        assertThat(manifest.check(SecurityPolicySchema.VERIFIED_ARES_VERSION, policy).unsupportedFields())
                .containsExactly("regardingTheSupervisedCode.theFollowingResourceAccessesArePermitted.regardingPackageImports[].transitively");
    }

    @ParameterizedTest
    @ValueSource(ints = { 0, 2 })
    void aFormatVersionOutsideTheRangeOfTheReleaseIsIncompatible(int formatVersion) {
        String policy = FULL_POLICY.replace("thisPolicyFileCompliesToThePolicyVersion: 1", "thisPolicyFileCompliesToThePolicyVersion: " + formatVersion);

        CompatibilityCheck check = manifest.check(SecurityPolicySchema.VERIFIED_ARES_VERSION, policy);

        assertThat(check.verdict()).isEqualTo(CompatibilityVerdict.INCOMPATIBLE);
        assertThat(check.unsupportedFields()).isEmpty();
        assertThat(check.unsupportedFormatVersion()).isEqualTo(BigInteger.valueOf(formatVersion));
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "thisPolicyFileCompliesToThePolicyVersion: \"999\"\n", "thisPolicyFileCompliesToThePolicyVersion: 1.5\n" })
    void aPolicyWithoutAWholeNumberAsFormatVersionIsNotVerified(String formatVersion) {
        // The schema check reports the missing or invalid version; the verdict must not claim that the release accepts the file.
        String policy = FULL_POLICY.replace("thisPolicyFileCompliesToThePolicyVersion: 1\n", formatVersion);

        assertThat(manifest.check(SecurityPolicySchema.VERIFIED_ARES_VERSION, policy)).isEqualTo(CompatibilityCheck.UNVERIFIED);
    }

    @ParameterizedTest
    @ValueSource(strings = { "regardingTheSupervisedCode.theSupervisedCodeUsesTheFollowingPackage",
            "regardingTheSupervisedCode.theFollowingResourceAccessesArePermitted.regardingTimeouts[].timeout" })
    void aLiteralKeyInPathNotationIsNoAcceptedNestedField(String literalKey) {
        String policy = FULL_POLICY + "\"" + literalKey + "\": \"de.other\"\n";

        CompatibilityCheck check = manifest.check(SecurityPolicySchema.VERIFIED_ARES_VERSION, policy);

        assertThat(check.verdict()).isEqualTo(CompatibilityVerdict.INCOMPATIBLE);
        assertThat(check.unsupportedFields()).containsExactly(literalKey);
    }

    @Test
    void aLiteralKeyWithTheListEntryMarkerIsNoAcceptedField() {
        // The release lists a field with the list entry marker, so only the marker check keeps the literal key from passing as the entries of that list.
        AresCompatibilityManifest listingAListEntry = AresCompatibilityManifest.parse(
                RELEASE + "aresVersion: \"2.2.1\"\n    policyFormatVersions: { minimum: 1, maximum: 1 }\n    fields: [ thisPolicyFileCompliesToThePolicyVersion, \"entries[]\" ]");

        CompatibilityCheck check = listingAListEntry.check("2.2.1", "thisPolicyFileCompliesToThePolicyVersion: 1\n\"entries[]\": 1\n");

        assertThat(check.verdict()).isEqualTo(CompatibilityVerdict.INCOMPATIBLE);
        assertThat(check.unsupportedFields()).containsExactly("entries[]");
        assertThat(check.unsupportedFormatVersion()).isNull();
    }

    @Test
    void aReleaseTheManifestDoesNotListIsNotVerified() {
        assertThat(manifest.check("9.9.9", FULL_POLICY)).isEqualTo(CompatibilityCheck.UNVERIFIED);
        assertThat(AresCompatibilityManifest.empty().check(SecurityPolicySchema.VERIFIED_ARES_VERSION, FULL_POLICY)).isEqualTo(CompatibilityCheck.UNVERIFIED);
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "- just a list", "a: [unclosed", "--- a: 1\n--- b: 2\n" })
    void aFileThatCannotBeReadAsAPolicyIsNotVerified(String policy) {
        assertThat(manifest.check(SecurityPolicySchema.VERIFIED_ARES_VERSION, policy)).isEqualTo(CompatibilityCheck.UNVERIFIED);
    }

    @Test
    void aManifestWithTwoEntriesForOneReleaseIsRefused() {
        String release = """
                  - aresVersion: "2.2.1"
                    policyFormatVersions: { minimum: 1, maximum: 1 }
                    fields: [ thisPolicyFileCompliesToThePolicyVersion ]
                """;
        assertThatIllegalArgumentException().isThrownBy(() -> AresCompatibilityManifest.parse("manifestVersion: 1\nreleases:\n" + release + release))
                .withMessageContaining("twice");
    }

    @ParameterizedTest
    @ValueSource(strings = { "releases: []", "manifestVersion: 2\nreleases: []", "manifestVersion: 1",
            "manifestVersion: 1\nreleases:\n  - policyFormatVersions: { minimum: 1, maximum: 1 }\n    fields: [ a ]",
            "manifestVersion: 1\nreleases:\n  - aresVersion: \"2.2.1\"\n    policyFormatVersions: { minimum: 2, maximum: 1 }\n    fields: [ a ]",
            "manifestVersion: 1\nreleases:\n  - aresVersion: \"2.2.1\"\n    policyFormatVersions: { minimum: 1, maximum: 1 }\n    fields: [ ]",
            "manifestVersion: 1\nreleases:\n  - aresVersion: \"2.2.1\"\n    policyFormatVersions: { minimum: 1, maximum: 1 }\n    fields: [ \".a\" ]", "a: [unclosed",
            "- manifestVersion: 1", "manifestVersion: 1\nreleases:\n  - \"2.2.1\"",
            RELEASE + "aresVersion: \" \"\n    policyFormatVersions: { minimum: 1, maximum: 1 }\n    fields: [ a ]", RELEASE + "aresVersion: \"2.2.1\"\n    fields: [ a ]",
            RELEASE + "aresVersion: \"2.2.1\"\n    policyFormatVersions: { minimum: one, maximum: 1 }\n    fields: [ a ]",
            RELEASE + "aresVersion: \"2.2.1\"\n    policyFormatVersions: { minimum: 1, maximum: one }\n    fields: [ a ]",
            RELEASE + "aresVersion: \"2.2.1\"\n    policyFormatVersions: { minimum: 0, maximum: 1 }\n    fields: [ a ]",
            RELEASE + "aresVersion: \"2.2.1\"\n    policyFormatVersions: { minimum: 1, maximum: 1 }",
            RELEASE + "aresVersion: \"2.2.1\"\n    policyFormatVersions: { minimum: 1, maximum: 1 }\n    fields: [ 1 ]",
            RELEASE + "aresVersion: \"2.2.1\"\n    policyFormatVersions: { minimum: 1, maximum: 1 }\n    fields: [ \" \" ]",
            RELEASE + "aresVersion: \"2.2.1\"\n    policyFormatVersions: { minimum: 1, maximum: 1 }\n    fields: [ \"a.\" ]", RELEASE + "aresVersion: \"2.2.2\"",
            RELEASE + "aresVersion: \"2.2.2\"\n    upgradeNotes: [ ]", RELEASE + "aresVersion: \"2.2.2\"\n    upgradeNotes: [ \" \" ]",
            RELEASE + "aresVersion: \"2.2.2\"\n    upgradeNotes: [ 1 ]", RELEASE + "aresVersion: \"2.2.2\"\n    upgradeNotes: \"a note\"",
            RELEASE + "aresVersion: \"2.2.2\"\n    upgradeNotes: [ a ]\n    fields: [ a ]",
            RELEASE + "aresVersion: \"2.2.2\"\n    upgradeNotes: [ a ]\n    policyFormatVersions: { minimum: 1, maximum: 1 }" })
    void anInvalidManifestIsRefused(String content) {
        assertThatIllegalArgumentException().isThrownBy(() -> AresCompatibilityManifest.parse(content));
    }

    @Test
    void theBundledManifestChecksAres222AndKeepsItsUpgradeNotes() {
        assertThat(manifest.release("2.2.2")).hasValueSatisfying(release -> {
            assertThat(release.minimumFormatVersion()).isEqualTo(1);
            assertThat(release.maximumFormatVersion()).isEqualTo(1);
            assertThat(release.upgradeNotes()).singleElement().asString().contains("java.lang", "java.io", "regardingPackageImports");
        });
        assertThat(manifest.check("2.2.2", FULL_POLICY)).isEqualTo(CompatibilityCheck.COMPATIBLE);
        assertThat(manifest.release(SecurityPolicySchema.VERIFIED_ARES_VERSION)).hasValueSatisfying(release -> assertThat(release.upgradeNotes()).isEmpty());
    }

    @Test
    void anUpgradeShowsTheNotesOfEveryReleaseItPassesOldestFirst() {
        AresCompatibilityManifest withNotes = AresCompatibilityManifest.parse(RELEASE + """
                aresVersion: "2.10.0"
                    upgradeNotes: [ "ten" ]
                  - aresVersion: "2.2.2"
                    upgradeNotes: [ "two", "two again" ]
                  - aresVersion: "2.3.0"
                    policyFormatVersions: { minimum: 1, maximum: 1 }
                    fields: [ thisPolicyFileCompliesToThePolicyVersion ]
                    upgradeNotes: [ "three" ]
                """);
        assertThat(withNotes.upgradeNotes("2.2.1", "2.10.0")).containsExactly("two", "two again", "three", "ten");
        assertThat(withNotes.upgradeNotes("2.2.2", "2.3.0")).containsExactly("three");
        assertThat(withNotes.upgradeNotes("2.2.1", "2.2.5")).containsExactly("two", "two again");
        assertThat(withNotes.check("2.2.2", FULL_POLICY)).isEqualTo(CompatibilityCheck.UNVERIFIED);
        assertThat(withNotes.release("2.3.0")).hasValueSatisfying(release -> assertThat(release.checkable()).isTrue());
    }

    @Test
    void aDowngradeOrTheSameReleaseHasNothingToCheck() {
        assertThat(manifest.upgradeNotes("2.2.2", "2.2.1")).isEmpty();
        assertThat(manifest.upgradeNotes("2.2.2", "2.2.2")).isEmpty();
        assertThat(manifest.upgradeNotes("2.2.1", "2.2.1")).isEmpty();
    }

    @Test
    void anUnknownPinnedVersionShowsOnlyTheNotesOfTheTarget() {
        assertThat(manifest.upgradeNotes(null, "2.2.2")).hasSize(1);
        assertThat(manifest.upgradeNotes("not a version", "2.2.2")).hasSize(1);
        assertThat(manifest.upgradeNotes(null, "2.3.0")).isEmpty();
        assertThat(manifest.upgradeNotes("2.2.1", "not a version")).isEmpty();
        assertThat(manifest.upgradeNotes("2.2.1", "2.2.2")).hasSize(1);
    }
}
