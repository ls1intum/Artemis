package de.tum.cit.aet.artemis.shared.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.TreeSet;

/**
 * The violations of a rule that existed when the rule was introduced, one per line. The list may only become shorter.
 */
record KnownViolations(Path file) {

    KnownViolations(String fileName) {
        this(Path.of("src/test/resources/architecture", fileName));
    }

    /**
     * Fails for each violation that is not in the list, and for each line of the list that is no longer a violation.
     *
     * @param violations the violations found now
     * @param advice     what to do about a new violation
     */
    void assertNoneAdded(Collection<String> violations, String advice) throws IOException {
        var known = new TreeSet<>(Files.readAllLines(file));

        var added = new TreeSet<>(violations);
        added.removeAll(known);
        assertThat(added).as("%s Do not add new code to %s. If you only renamed or moved the code, change its line.", advice, file).isEmpty();

        known.removeAll(violations);
        assertThat(known).as("These lines are no longer violations. Remove them from %s", file).isEmpty();
    }
}
