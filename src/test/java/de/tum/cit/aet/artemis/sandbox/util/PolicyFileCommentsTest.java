package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Tests that {@link PolicyFileComments} keeps the comments of a policy file above the lines they describe when the policy editor writes the file again.
 */
class PolicyFileCommentsTest {

    private static final String PREVIOUS = """
            # The policy of the sorting exercise.

            thisPolicyFileCompliesToThePolicyVersion: 1
            regardingTheSupervisedCode:
              theFollowingResourceAccessesArePermitted:
                regardingFileSystemInteractions:
                  # Reads the input of the exercise
                  - onThisPathAndAllPathsBelow: 'data/'
                    # Only reading
                    readAllFiles: true
                  # Writes the logs of the tests
                  - onThisPathAndAllPathsBelow: "logs/"
                    readAllFiles: false
                # Commons Lang for the dates
                regardingPackageImports: [ ]
            # Checked by the template build
            """;

    @Test
    void keepsTheCommentOfEachOfTwoEntriesWhoseValuesDifferOnlyInTheirSpacing() {
        String previous = """
                files:
                  # the first
                  - onThisPathAndAllPathsBelow: "data/a b"
                  # the second
                  - onThisPathAndAllPathsBelow: "data/a  b"
                """;
        String written = """
                files:
                  - onThisPathAndAllPathsBelow: 'data/a  b'
                  - onThisPathAndAllPathsBelow: 'data/a b'
                """;

        // Other quotes are the same value, so each comment moves with its entry.
        assertThat(PolicyFileComments.keep(previous, written)).isEqualTo("""
                files:
                  # the second
                  - onThisPathAndAllPathsBelow: 'data/a  b'
                  # the first
                  - onThisPathAndAllPathsBelow: 'data/a b'
                """);
    }

    @Test
    void keepsTheCommentsOfArgumentListsThatDifferOnlyInTheirSplitting() {
        String previous = """
                commands:
                  # one argument
                  - executeTheCommand: "run"
                    withTheseArguments: ["a, b"]
                  # two arguments
                  - executeTheCommand: "run"
                    withTheseArguments: ["a", "b"]
                """;
        String written = """
                commands:
                  - executeTheCommand: "run"
                    withTheseArguments: ["a", "b"]
                  - executeTheCommand: "run"
                    withTheseArguments: ["a, b"]
                """;

        assertThat(PolicyFileComments.keep(previous, written)).isEqualTo("""
                commands:
                  # two arguments
                  - executeTheCommand: "run"
                    withTheseArguments: ["a", "b"]
                  # one argument
                  - executeTheCommand: "run"
                    withTheseArguments: ["a, b"]
                """);
    }

    @Test
    void aNewFileHasNoComments() {
        assertThat(PolicyFileComments.keep(null, "thisPolicyFileCompliesToThePolicyVersion: 1\n")).isEqualTo("thisPolicyFileCompliesToThePolicyVersion: 1\n");
    }

    @Test
    void keepsEveryCommentAboveTheLineItDescribesAlsoWhenAnEntryMoves() {
        String written = """
                thisPolicyFileCompliesToThePolicyVersion: 1
                regardingTheSupervisedCode:
                  theFollowingResourceAccessesArePermitted:
                    regardingFileSystemInteractions:
                      - onThisPathAndAllPathsBelow: "logs/"
                        readAllFiles: false
                      - onThisPathAndAllPathsBelow: "data/"
                        readAllFiles: true
                    regardingPackageImports:
                      - importTheFollowingPackage: "org.apache.commons.lang3"
                """;

        assertThat(PolicyFileComments.keep(PREVIOUS, written)).isEqualTo("""
                # The policy of the sorting exercise.

                thisPolicyFileCompliesToThePolicyVersion: 1
                regardingTheSupervisedCode:
                  theFollowingResourceAccessesArePermitted:
                    regardingFileSystemInteractions:
                      # Writes the logs of the tests
                      - onThisPathAndAllPathsBelow: "logs/"
                        readAllFiles: false
                      # Reads the input of the exercise
                      - onThisPathAndAllPathsBelow: "data/"
                        # Only reading
                        readAllFiles: true
                    # Commons Lang for the dates
                    regardingPackageImports:
                      - importTheFollowingPackage: "org.apache.commons.lang3"
                # Checked by the template build
                """);
    }

    @Test
    void dropsTheCommentsOfAnEntryThatIsRemovedOrChanged() {
        String written = """
                thisPolicyFileCompliesToThePolicyVersion: 1
                regardingTheSupervisedCode:
                  theFollowingResourceAccessesArePermitted:
                    regardingFileSystemInteractions:
                      - onThisPathAndAllPathsBelow: "data/"
                        readAllFiles: false
                    regardingPackageImports: [ ]
                """;

        // The entry for data/ no longer only reads, so its comments may no longer be true.
        assertThat(PolicyFileComments.keep(PREVIOUS, written)).isEqualTo("""
                # The policy of the sorting exercise.

                thisPolicyFileCompliesToThePolicyVersion: 1
                regardingTheSupervisedCode:
                  theFollowingResourceAccessesArePermitted:
                    regardingFileSystemInteractions:
                      - onThisPathAndAllPathsBelow: "data/"
                        readAllFiles: false
                    # Commons Lang for the dates
                    regardingPackageImports: [ ]
                # Checked by the template build
                """);
    }

    @Test
    void keepsTheCommentOfAnEntryOfAListAtTheIndentationOfItsKey() {
        String previous = """
                theFollowingClassesAreTestClasses:
                # Required test class
                - "de.example.AttributeTest"
                other: 1
                """;
        String written = "theFollowingClassesAreTestClasses:\n  - \"de.example.AttributeTest\"\nother: 1\n";

        assertThat(PolicyFileComments.keep(previous, written))
                .isEqualTo("theFollowingClassesAreTestClasses:\n  # Required test class\n  - \"de.example.AttributeTest\"\nother: 1\n");
    }

    @Test
    void keepsTheCommentOfAnEntryWhoseFieldsAreWrittenInAnotherOrder() {
        String previous = """
                files:
                  # Logs of the tests
                  - overwriteAllFiles: false
                    readAllFiles: true
                """;
        String written = "files:\n  - readAllFiles: true\n    overwriteAllFiles: false\n";

        assertThat(PolicyFileComments.keep(previous, written)).isEqualTo("files:\n  # Logs of the tests\n  - readAllFiles: true\n    overwriteAllFiles: false\n");
        // Another value is another entry, whose comment described the old one.
        assertThat(PolicyFileComments.keep(previous, written.replace("true", "false"))).doesNotContain("# Logs of the tests");
    }

    @Test
    void keepsTheCommentOfAFieldThatIsWrittenOnTheLineOfItsEntry() {
        String previous = """
                files:
                  - overwriteAllFiles: false
                    # Read access
                    readAllFiles: true
                """;
        String written = "files:\n  - readAllFiles: true\n    overwriteAllFiles: false\n";

        assertThat(PolicyFileComments.keep(previous, written)).isEqualTo("files:\n  # Read access\n  - readAllFiles: true\n    overwriteAllFiles: false\n");
    }

    @Test
    void keepsTheCommentsOfASectionWhoseKeyIsQuoted() {
        String previous = """
                resources:
                  # Threads of the tests
                  "regardingThreadCreations": [ ]
                """;

        assertThat(PolicyFileComments.keep(previous, "resources:\n  regardingThreadCreations: [ ]\n"))
                .isEqualTo("resources:\n  # Threads of the tests\n  regardingThreadCreations: [ ]\n");
    }

}
