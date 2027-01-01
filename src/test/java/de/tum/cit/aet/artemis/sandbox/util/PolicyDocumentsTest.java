package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.sandbox.domain.BuildFiles;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileProblem;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyReadOnlyReason;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.CommandPermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.FilePermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.NetworkPermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.PackagePermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.ThreadPermissionDTO;

/**
 * Tests that {@link PolicyDocuments} reads policy files into documents only if rewriting them keeps everything Ares reads, and renders documents into
 * policy files that read back as the same document.
 */
class PolicyDocumentsTest {

    /** The policy of the Java Gradle template, with its comments. */
    private static final String TEMPLATE_POLICY = """
            # Ares 2 security policy for the tests of this repository, referenced by @Policy in the test classes.
            # Docs: https://ls1intum.github.io/Ares2/instructor/policy-reference

            thisPolicyFileCompliesToThePolicyVersion: 1
            regardingTheSupervisedCode:
              theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ
              theSupervisedCodeUsesTheFollowingPackage: "de.example"
              theMainClassInsideThisPackageIs: "Client"
              theFollowingClassesAreTestClasses:
                - "de.example.AttributeTest"
                - "de.example.SortingExampleBehaviorTest"
              theFollowingResourceAccessesArePermitted:
                regardingFileSystemInteractions: [ ]
                regardingNetworkConnections: [ ]
                regardingCommandExecutions: [ ]
                # The sorting exercise uses ThreadLocalRandom to create random dates
                regardingThreadCreations:
                  - createTheFollowingNumberOfThreads: 1
                    ofThisClass: "java.util.concurrent.ThreadLocalRandom"
                regardingPackageImports:
                  - importTheFollowingPackage: "org.apache.commons.lang3"
                regardingTimeouts: [ ]
            """;

    private static SandboxPolicyDocumentDTO fullDocument() {
        return new SandboxPolicyDocumentDTO("SecurityPolicy.yaml", "JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ", "de.example", "Client",
                List.of("de.example.SortingTest", "de.example.NewBehaviorTest"),
                List.of(new FilePermissionDTO("data/input.txt", true, false, false, false, false), new FilePermissionDTO("logs/", false, true, true, false, false)),
                List.of(new NetworkPermissionDTO("localhost", 8080, true, true, true)), List.of(new CommandPermissionDTO("python3", List.of("scripts/check.py"))),
                List.of(new ThreadPermissionDTO("java.lang.Thread", 2)), List.of(new PackagePermissionDTO("org.apache.commons.lang3")), List.of("3000"), null);
    }

    @Test
    void readsTheTemplatePolicy() {
        PolicyDocuments.Parsed parsed = PolicyDocuments.parse("SecurityPolicy.yaml", TEMPLATE_POLICY, null);

        assertThat(parsed.reason()).isNull();
        SandboxPolicyDocumentDTO document = parsed.document();
        assertThat(document).isNotNull();
        assertThat(document.policyPath()).isEqualTo("SecurityPolicy.yaml");
        assertThat(document.languageConfiguration()).isEqualTo("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ");
        assertThat(document.supervisedPackage()).isEqualTo("de.example");
        assertThat(document.mainClass()).isEqualTo("Client");
        assertThat(document.testClasses()).containsExactly("de.example.AttributeTest", "de.example.SortingExampleBehaviorTest");
        assertThat(document.threads()).containsExactly(new ThreadPermissionDTO("java.util.concurrent.ThreadLocalRandom", 1));
        assertThat(document.packages()).containsExactly(new PackagePermissionDTO("org.apache.commons.lang3"));
        assertThat(document.files()).isEmpty();
    }

    @Test
    void renderingKeepsTheLeadingCommentsAndReadsBackAsTheSameDocument() {
        SandboxPolicyDocumentDTO document = PolicyDocuments.parse("SecurityPolicy.yaml", TEMPLATE_POLICY, null).document();

        String rendered = PolicyDocuments.render(document, TEMPLATE_POLICY);

        assertThat(rendered).startsWith("""
                # Ares 2 security policy for the tests of this repository, referenced by @Policy in the test classes.
                # Docs: https://ls1intum.github.io/Ares2/instructor/policy-reference

                thisPolicyFileCompliesToThePolicyVersion: 1
                """);
        assertThat(PolicyDocuments.parse("SecurityPolicy.yaml", rendered, null).document()).isEqualTo(document);
        // The rules of Ares 2.2.1 accept the rendered file.
        assertThat(SecurityPolicySchema.read(rendered).valid()).isTrue();
    }

    @Test
    void renderingAnUnchangedTemplatePolicyKeepsItsCommentsAndChangesNothing() {
        SandboxPolicyDocumentDTO document = PolicyDocuments.parse("SecurityPolicy.yaml", TEMPLATE_POLICY, null).document();

        assertThat(PolicyDocuments.render(document, TEMPLATE_POLICY)).isEqualTo(TEMPLATE_POLICY);
    }

    @Test
    void aCommentStaysAboveTheKeyItDescribesWhenTheEntriesBelowChange() {
        SandboxPolicyDocumentDTO document = PolicyDocuments.parse("SecurityPolicy.yaml", TEMPLATE_POLICY, null).document();
        SandboxPolicyDocumentDTO changed = new SandboxPolicyDocumentDTO(document.policyPath(), document.languageConfiguration(), document.supervisedPackage(), document.mainClass(),
                document.testClasses(), List.of(new FilePermissionDTO("logs/", false, true, true, false, false)), document.network(), document.commands(), List.of(),
                document.packages(), document.timeouts(), null);

        String rendered = PolicyDocuments.render(changed, TEMPLATE_POLICY);

        assertThat(rendered).contains("""
                    # The sorting exercise uses ThreadLocalRandom to create random dates
                    regardingThreadCreations: [ ]
                """);
        assertThat(PolicyDocuments.parse("SecurityPolicy.yaml", rendered, null).document()).isEqualTo(changed);
    }

    @Test
    void rendersEveryResourceAccessInTheFormatOfAres() {
        String rendered = PolicyDocuments.render(fullDocument(), null);

        assertThat(rendered).isEqualTo("""
                thisPolicyFileCompliesToThePolicyVersion: 1
                regardingTheSupervisedCode:
                  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ
                  theSupervisedCodeUsesTheFollowingPackage: "de.example"
                  theMainClassInsideThisPackageIs: "Client"
                  theFollowingClassesAreTestClasses:
                    - "de.example.SortingTest"
                    - "de.example.NewBehaviorTest"
                  theFollowingResourceAccessesArePermitted:
                    regardingFileSystemInteractions:
                      - onThisPathAndAllPathsBelow: "data/input.txt"
                        readAllFiles: true
                        overwriteAllFiles: false
                        createAllFiles: false
                        executeAllFiles: false
                        deleteAllFiles: false
                      - onThisPathAndAllPathsBelow: "logs/"
                        readAllFiles: false
                        overwriteAllFiles: true
                        createAllFiles: true
                        executeAllFiles: false
                        deleteAllFiles: false
                    regardingNetworkConnections:
                      - onTheHost: "localhost"
                        onThePort: 8080
                        openConnections: true
                        sendData: true
                        receiveData: true
                    regardingCommandExecutions:
                      - executeTheCommand: "python3"
                        withTheseArguments: ["scripts/check.py"]
                    regardingThreadCreations:
                      - createTheFollowingNumberOfThreads: 2
                        ofThisClass: "java.lang.Thread"
                    regardingPackageImports:
                      - importTheFollowingPackage: "org.apache.commons.lang3"
                    regardingTimeouts:
                      - timeout: 3000
                """);
        assertThat(SecurityPolicySchema.read(rendered).valid()).isTrue();
        assertThat(PolicyDocuments.parse("SecurityPolicy.yaml", rendered, null).document()).isEqualTo(fullDocument());
    }

    @Test
    void quotesStringsSoTheyReadBackExactly() {
        assertThat(PolicyDocuments.quote("a\"b\\c\nd\te\u0007")).isEqualTo("\"a\\\"b\\\\c\\nd\\te\\u0007\"");
        SandboxPolicyDocumentDTO base = fullDocument();
        SandboxPolicyDocumentDTO document = new SandboxPolicyDocumentDTO(base.policyPath(), base.languageConfiguration(), base.supervisedPackage(), null, base.testClasses(),
                List.of(new FilePermissionDTO("data/\"quoted\" #not a comment: yes", true, false, false, false, false)), List.of(), List.of(), List.of(), List.of(), List.of(),
                null);

        assertThat(PolicyDocuments.parse("SecurityPolicy.yaml", PolicyDocuments.render(document, null), null).document()).isEqualTo(document);
    }

    @ParameterizedTest
    @ValueSource(strings = { "9007199254740993", "9223372036854775807" })
    void keepsATimeoutAboveTheExactJavaScriptNumbersDigitForDigit(String timeout) {
        String policy = TEMPLATE_POLICY.replace("regardingTimeouts: [ ]", "regardingTimeouts:\n      - timeout: " + timeout);
        SandboxPolicyDocumentDTO document = PolicyDocuments.parse("SecurityPolicy.yaml", policy, null).document();

        assertThat(document).isNotNull();
        assertThat(document.timeouts()).containsExactly(timeout);
        assertThat(PolicyDocuments.render(document, policy)).contains("- timeout: " + timeout + "\n");
    }

    @Test
    void reportsTheLineOfAYamlError() {
        PolicyDocuments.Parsed parsed = PolicyDocuments.parse("SecurityPolicy.yaml", "thisPolicyFileCompliesToThePolicyVersion: 1\nregardingTheSupervisedCode: [\n", null);

        assertThat(parsed.document()).isNull();
        assertThat(parsed.reason()).isEqualTo(PolicyReadOnlyReason.YAML_ERROR);
        assertThat(parsed.errorLine()).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(strings = { "theFollowingClassesAreTestClasses: [ ]\n  anUnknownField: true", "theFollowingClassesAreTestClasses:\n    - 42",
            "theFollowingClassesAreTestClasses: [ ]\n  theFollowingTestBehaviorIsConfigured:\n    regardingStrictTimeouts:\n      theTimeoutIs: 2\n      theTimeUnitIs: SECONDS",
            "theFollowingClassesAreTestClasses: [ ]\n  theFollowingTestBehaviorIsConfigured:\n    regardingHiddenTests:\n"
                    + "      theDeadlineIs: \"2200-01-01 00:00 UTC\"\n      unlistedTestsAreHidden: true" })
    void keepsAPolicyReadOnlyIfRewritingItWouldChangeIt(String supervisedCodeTail) {
        String policy = """
                thisPolicyFileCompliesToThePolicyVersion: 1
                regardingTheSupervisedCode:
                  theFollowingProgrammingLanguageConfigurationIsUsed: JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ
                  theFollowingResourceAccessesArePermitted:
                    regardingFileSystemInteractions: [ ]
                    regardingNetworkConnections: [ ]
                    regardingCommandExecutions: [ ]
                    regardingThreadCreations: [ ]
                    regardingPackageImports: [ ]
                    regardingTimeouts: [ ]
                """ + "  " + supervisedCodeTail + "\n";

        PolicyDocuments.Parsed parsed = PolicyDocuments.parse("SecurityPolicy.yaml", policy, null);

        assertThat(parsed.document()).isNull();
        assertThat(parsed.reason()).isEqualTo(PolicyReadOnlyReason.UNSUPPORTED_CONTENT);
    }

    @ParameterizedTest
    @ValueSource(strings = { "files", "packages" })
    void keepsAPolicyReadOnlyIfItListsAResourceTwice(String kind) {
        String rendered = PolicyDocuments.render(fullDocument(), null);
        String twice = kind.equals("files") ? rendered.replace("onThisPathAndAllPathsBelow: \"logs/\"", "onThisPathAndAllPathsBelow: \"data/input.txt\"")
                : rendered.replace("      - importTheFollowingPackage: \"org.apache.commons.lang3\"\n",
                        "      - importTheFollowingPackage: \"org.apache.commons.lang3\"\n      - importTheFollowingPackage: \"org.apache.commons.lang3\"\n");
        assertThat(twice).isNotEqualTo(rendered);

        PolicyDocuments.Parsed parsed = PolicyDocuments.parse("SecurityPolicy.yaml", twice, null);

        assertThat(parsed.document()).isNull();
        assertThat(parsed.reason()).isEqualTo(PolicyReadOnlyReason.DUPLICATE_RESOURCE);
        assertThat(PolicyDocuments.parse("SecurityPolicy.yaml", rendered, null).document()).isNotNull();
    }

    @Test
    void reportsWhyAFileCannotBeRead() {
        assertThat(PolicyDocuments.parse("SecurityPolicy.yaml", null, PolicyFileProblem.MISSING).reason()).isEqualTo(PolicyReadOnlyReason.MISSING);
        assertThat(PolicyDocuments.parse("SecurityPolicy.yaml", null, PolicyFileProblem.TOO_LARGE).reason()).isEqualTo(PolicyReadOnlyReason.TOO_LARGE);
        assertThat(PolicyDocuments.parse("../SecurityPolicy.yaml", null, PolicyFileProblem.INVALID_PATH).reason()).isEqualTo(PolicyReadOnlyReason.INVALID_PATH);
    }

    @Test
    void keepsAPolicyBasedOnAPresetReadOnly() {
        String preset = TEMPLATE_POLICY.replace("thisPolicyFileCompliesToThePolicyVersion: 1\n",
                "thisPolicyFileCompliesToThePolicyVersion: 1\nbasedOnTheFollowingPreset: MOCKITO\n");

        PolicyDocuments.Parsed parsed = PolicyDocuments.parse("SecurityPolicy.yaml", preset, null);

        assertThat(parsed.document()).isNull();
        assertThat(parsed.reason()).isEqualTo(PolicyReadOnlyReason.UNSUPPORTED_CONTENT);
    }

    @ParameterizedTest
    @ValueSource(strings = { "  theFollowingTestBehaviorIsConfigured: { }\n", "  theFollowingTestBehaviorIsConfigured:\n" })
    void editsAPolicyWithAnEmptyTestBehaviorSectionAndLeavesItOut(String emptySection) {
        String policy = TEMPLATE_POLICY + emptySection;

        PolicyDocuments.Parsed parsed = PolicyDocuments.parse("SecurityPolicy.yaml", policy, null);

        assertThat(parsed.reason()).isNull();
        assertThat(parsed.document()).isNotNull();
        // A document that keeps its values keeps the file as it is; an edit writes it anew, without the empty section.
        assertThat(PolicyDocuments.render(parsed.document(), policy)).isEqualTo(policy);
        SandboxPolicyDocumentDTO edited = new SandboxPolicyDocumentDTO(parsed.document().policyPath(), parsed.document().languageConfiguration(),
                parsed.document().supervisedPackage(), parsed.document().mainClass(), parsed.document().testClasses(), parsed.document().files(), parsed.document().network(),
                parsed.document().commands(), parsed.document().threads(), List.of(new PackagePermissionDTO("org.example")), parsed.document().timeouts(), null);
        assertThat(PolicyDocuments.render(edited, policy)).doesNotContain("theFollowingTestBehaviorIsConfigured");
    }

    @Test
    void keepsAPolicyAsItIsIfItsValuesDoNotChange() {
        String policy = TEMPLATE_POLICY.replace("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ", "JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ # chosen by the template");
        PolicyDocuments.Parsed parsed = PolicyDocuments.parse("SecurityPolicy.yaml", policy, null);
        assertThat(parsed.document()).isNotNull();

        // A comment behind a value is kept, e.g. when only the assignments of the tests change.
        assertThat(PolicyDocuments.render(parsed.document(), policy)).isEqualTo(policy);
    }

    @Test
    void startsANewPolicyWithTheLanguageConfigurationOfTheBuildToolAndThePackageOfTheExercise() {
        String gradleBuild = "ext {\n    aresVersion = '2.2.1'\n}\n";

        SandboxPolicyDocumentDTO template = PolicyDocuments.newPolicyTemplate(new BuildFiles(gradleBuild, null), "de.example").orElseThrow();

        assertThat(template.languageConfiguration()).isEqualTo("JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ");
        assertThat(template.supervisedPackage()).isEqualTo("de.example");
        assertThat(template.policyPath()).isEmpty();
        assertThat(template.testClasses()).isEmpty();
        assertThat(PolicyDocuments.newPolicyTemplate(new BuildFiles(gradleBuild, null), " ").orElseThrow().supervisedPackage()).isNull();
        assertThat(PolicyDocuments.newPolicyTemplate(new BuildFiles(null, null), "de.example")).isEmpty();
    }

    @Test
    void acceptsAValidDocument() {
        assertThat(PolicyDocuments.validate(fullDocument())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "true", "False", "yes", "off", "null", "123", "0x1F", "1e3" })
    void refusesALanguageConfigurationThatYamlDoesNotReadAsAName(String language) {
        SandboxPolicyDocumentDTO base = fullDocument();
        SandboxPolicyDocumentDTO document = new SandboxPolicyDocumentDTO(base.policyPath(), language, base.supervisedPackage(), base.mainClass(), base.testClasses(), base.files(),
                base.network(), base.commands(), base.threads(), base.packages(), base.timeouts(), null);

        // Written without quotes, the value would be read back as a boolean, a number or nothing, and the saved policy would be read-only.
        assertThat(PolicyDocuments.validate(document)).anySatisfy(problem -> assertThat(problem).contains("programming language configuration " + language));
        assertThat(PolicyDocuments.validate(new SandboxPolicyDocumentDTO(base.policyPath(), "FUTURE_LANGUAGE_2", base.supervisedPackage(), base.mainClass(), base.testClasses(),
                base.files(), base.network(), base.commands(), base.threads(), base.packages(), base.timeouts(), null))).isEmpty();
    }

    @Test
    void acceptsAThreadCountOfZeroLikeTheSchemaOfAres() {
        SandboxPolicyDocumentDTO base = fullDocument();
        SandboxPolicyDocumentDTO document = new SandboxPolicyDocumentDTO(base.policyPath(), base.languageConfiguration(), base.supervisedPackage(), base.mainClass(),
                base.testClasses(), base.files(), base.network(), base.commands(), List.of(new ThreadPermissionDTO("java.lang.Thread", 0)), base.packages(), base.timeouts(), null);

        assertThat(PolicyDocuments.validate(document)).isEmpty();
    }

    @Test
    void rejectsValuesNoAresVersionAccepts() {
        SandboxPolicyDocumentDTO document = new SandboxPolicyDocumentDTO("SecurityPolicy.yaml", " ", null, null, List.of("de.example.A", "de.example.A"),
                List.of(new FilePermissionDTO("logs/", false, false, false, false, false)), List.of(new NetworkPermissionDTO("local host", 70000, false, false, false)),
                List.of(new CommandPermissionDTO("", List.of())), List.of(new ThreadPermissionDTO("java.lang.Thread", -1)),
                List.of(new PackagePermissionDTO("org mockito"), new PackagePermissionDTO("org mockito")), List.of("0"), null);

        List<String> problems = PolicyDocuments.validate(document);

        // Every section reports its own problems, so a missing one is not hidden by another one of the same count.
        assertThat(problems).containsExactly("The programming language configuration is missing.", "The test class de.example.A is listed twice.",
                "A host of the network permissions is not valid.", "The port 70000 is not between 0 and 65535.", "A command of the command permissions is not valid.",
                "The number of threads of the class java.lang.Thread must not be negative.", "A package of the package imports is not valid.",
                "A package of the package imports is not valid.", "A timeout must be a positive whole number of at most 9223372036854775807.",
                "A resource is listed more than once; the editor could not tell the entries apart afterwards.");
    }

    @Test
    void refusesOnlyNewPermissionEntriesThatGrantNothing() {
        FilePermissionDTO noFileAccess = new FilePermissionDTO("logs/", false, false, false, false, false);
        NetworkPermissionDTO noEndpointAccess = new NetworkPermissionDTO("localhost", 8080, false, false, false);
        SandboxPolicyDocumentDTO base = fullDocument();
        SandboxPolicyDocumentDTO withEmptyEntries = new SandboxPolicyDocumentDTO(base.policyPath(), base.languageConfiguration(), base.supervisedPackage(), base.mainClass(),
                base.testClasses(), List.of(noFileAccess), List.of(noEndpointAccess), base.commands(), base.threads(), base.packages(), base.timeouts(), null);

        assertThat(PolicyDocuments.newEntriesWithoutPermission(withEmptyEntries, null)).containsExactly("The path logs/ grants no permission.",
                "The endpoint localhost:8080 grants no permission.");
        // A policy that has such entries already keeps them through an edit of something else, which Ares accepts.
        assertThat(PolicyDocuments.newEntriesWithoutPermission(withEmptyEntries, withEmptyEntries)).isEmpty();
        assertThat(PolicyDocuments.validate(withEmptyEntries)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "-1", "01", "+1", "1.5", "1e3", " 1", "1\n- timeout: 2", "9223372036854775808" })
    void rejectsATimeoutThatIsNoPositiveLongInDecimalDigits(String timeout) {
        SandboxPolicyDocumentDTO base = fullDocument();
        SandboxPolicyDocumentDTO document = new SandboxPolicyDocumentDTO(base.policyPath(), base.languageConfiguration(), base.supervisedPackage(), base.mainClass(),
                base.testClasses(), base.files(), base.network(), base.commands(), base.threads(), base.packages(), List.of(timeout), null);

        assertThat(PolicyDocuments.validate(document)).containsExactly("A timeout must be a positive whole number of at most 9223372036854775807.");
    }

    @Test
    void acceptsTheLargestTimeoutOfTheSchemaOfAres() {
        SandboxPolicyDocumentDTO base = fullDocument();
        SandboxPolicyDocumentDTO document = new SandboxPolicyDocumentDTO(base.policyPath(), base.languageConfiguration(), base.supervisedPackage(), base.mainClass(),
                base.testClasses(), base.files(), base.network(), base.commands(), base.threads(), base.packages(), List.of("9223372036854775807"), null);

        assertThat(PolicyDocuments.validate(document)).isEmpty();
    }

    @Test
    void reportsAMissingHostInsteadOfFailing() {
        SandboxPolicyDocumentDTO document = new SandboxPolicyDocumentDTO("SecurityPolicy.yaml", "JAVA_USING_GRADLE_ARCHUNIT_AND_ASPECTJ", null, null, List.of(), List.of(),
                List.of(new NetworkPermissionDTO(null, 80, true, false, false), new NetworkPermissionDTO(null, 80, true, false, false)), List.of(), List.of(), List.of(), List.of(),
                null);

        assertThat(PolicyDocuments.validate(document)).anySatisfy(problem -> assertThat(problem).contains("host"))
                .anySatisfy(problem -> assertThat(problem).contains("listed more than once"));
    }

    @Test
    void reportsEmptyEntriesInsteadOfFailing() {
        SandboxPolicyDocumentDTO base = fullDocument();
        SandboxPolicyDocumentDTO emptyFile = new SandboxPolicyDocumentDTO(base.policyPath(), base.languageConfiguration(), base.supervisedPackage(), base.mainClass(),
                base.testClasses(), Arrays.asList(base.files().getFirst(), null), base.network(), base.commands(), base.threads(), base.packages(), base.timeouts(), null);
        SandboxPolicyDocumentDTO emptyArgument = new SandboxPolicyDocumentDTO(base.policyPath(), base.languageConfiguration(), base.supervisedPackage(), base.mainClass(),
                base.testClasses(), base.files(), base.network(), List.of(new CommandPermissionDTO("python3", Arrays.asList("check.py", null))), base.threads(), base.packages(),
                base.timeouts(), null);

        assertThat(PolicyDocuments.validate(emptyFile)).containsExactly("A permission entry is empty.");
        assertThat(PolicyDocuments.validate(emptyArgument)).containsExactly("A command of the command permissions is not valid.");
    }

    @Test
    void namesSingleTestCasesAsTheValuesTheRulesOfAresRefuse() {
        String withTestCase = TEMPLATE_POLICY.replace("- \"de.example.AttributeTest\"", "- \"de.example.AttributeTest#testFields\"");

        assertThat(PolicyDocuments.describeInvalidValues(withTestCase)).isEqualTo("single test cases (de.example.AttributeTest#testFields) in theFollowingClassesAreTestClasses");
        // Other values are described in general, since the rules only tell whether a policy is valid.
        assertThat(PolicyDocuments.describeInvalidValues("a: [\n")).isEqualTo("a value that the rules of Ares " + SecurityPolicySchema.VERIFIED_ARES_VERSION + " do not accept");
    }
}
