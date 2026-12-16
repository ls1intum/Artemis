package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.CommandAccess;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.FileAccess;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.Finding;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.FindingVerdict;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.NetworkAccess;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.PackageAccess;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.TestPermissions;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.ThreadAccess;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO.TestClassDTO;

/**
 * Tests that {@link PolicySuggestionAnswers} treats the answer of the language model as untrusted input: only tests of the repository, valid values and
 * nothing that permits everything pass the check.
 */
class PolicySuggestionAnswersTest {

    private static final String SORTING_TEST = "de.example.SortingTest";

    private static final SandboxTestStructureDTO STRUCTURE = new SandboxTestStructureDTO(
            List.of(new TestClassDTO(SORTING_TEST, List.of("sorts", "sortsManyElements", "sortsWithoutSandbox"), true, false, List.of("sortsWithoutSandbox"), List.of(), List.of()),
                    new TestClassDTO("de.example.MoreSortingTest", List.of("sortsDates"), true, false, List.of(), List.of(), List.of("sorts")),
                    new TestClassDTO("de.example.SwitchedOffTest", List.of("runs"), true, true, List.of(), List.of(), List.of()),
                    new TestClassDTO("de.example.OnlyFixedTest", List.of("runs"), true, false, List.of("runs"), List.of(), List.of()),
                    new TestClassDTO("de.example.TestHelper", List.of(), false, false, List.of(), List.of(), List.of())));

    private static final FileAccess READ_INPUT = new FileAccess("data/input.txt", true, false, false, false, false, "The solution reads the input.");

    private static TestPermissions files(String test, FileAccess... files) {
        return new TestPermissions(test, List.of(files), List.of(), List.of(), List.of(), List.of());
    }

    private static PolicySuggestionAnswers.Checked check(TestPermissions... tests) {
        return PolicySuggestionAnswers.check(new PolicySuggestionAnswer(List.of(tests), List.of()), STRUCTURE);
    }

    @Test
    void acceptsTheAccessesOfATestClassAndOfASingleTestCase() {
        TestPermissions wholeClass = new TestPermissions(SORTING_TEST, List.of(READ_INPUT),
                List.of(new NetworkAccess("localhost", 8080, true, true, false, "The client connects.")), List.of(new CommandAccess("python3", List.of("check.py"), null)),
                List.of(new ThreadAccess("java.lang.Thread", 2, null)), List.of(new PackageAccess("java.util.concurrent", null)));
        TestPermissions inherited = files("de.example.MoreSortingTest#sorts", READ_INPUT);

        PolicySuggestionAnswers.Checked checked = check(wholeClass, inherited);

        assertThat(checked.isValid()).isTrue();
        assertThat(checked.problems()).isEmpty();
        assertThat(checked.answer().tests()).containsExactly(wholeClass, inherited);
    }

    @ParameterizedTest
    @ValueSource(strings = { "de.tum.cit.ase.ares", "de.tum.cit.ase.ares.api", "de.tum.cit.ase.ares.api.policy", "de.tum", "de" })
    void refusesThePackageOfAresAndEveryPackageThatContainsIt(String packageName) {
        PolicySuggestionAnswers.Checked checked = check(packages(packageName));

        assertThat(checked.isValid()).isFalse();
        assertThat(checked.problems()).singleElement().asString().contains(packageName, "de.tum.cit.ase.ares");
    }

    @Test
    void acceptsAPackageThatOnlyStartsLikeThePackageOfAres() {
        PolicySuggestionAnswers.Checked checked = check(packages("de.tum.cit.ase.aresx", "de.tum.cit.aset"));

        assertThat(checked.isValid()).isTrue();
        assertThat(checked.warnings()).isEmpty();
    }

    @Test
    void refusesMoreThreadsOfAClassThanASuggestionMayPermit() {
        TestPermissions tooMany = new TestPermissions(SORTING_TEST, List.of(), List.of(), List.of(),
                List.of(new ThreadAccess("java.lang.Thread", PolicySuggestionAnswers.MAX_THREADS + 1, null)), List.of());
        TestPermissions atTheLimit = new TestPermissions(SORTING_TEST, List.of(), List.of(), List.of(),
                List.of(new ThreadAccess("java.lang.Thread", PolicySuggestionAnswers.MAX_THREADS, null)), List.of());

        assertThat(check(tooMany).problems()).singleElement().asString().contains(String.valueOf(PolicySuggestionAnswers.MAX_THREADS + 1));
        assertThat(check(atTheLimit).isValid()).isTrue();
    }

    @Test
    void warnsAboutAShellAndTheInternalsOfTheJdkButAcceptsThem() {
        TestPermissions test = new TestPermissions(SORTING_TEST, List.of(), List.of(),
                List.of(new CommandAccess("/bin/sh", List.of("-c", "make"), null), new CommandAccess("C:\\Windows\\System32\\CMD.EXE", List.of(), null),
                        new CommandAccess("/usr/bin/env", List.of("bash", "-c", "make"), null), new CommandAccess("busybox", List.of("sh"), null),
                        new CommandAccess("/bin/ash", List.of(), null), new CommandAccess("/usr/bin/env", List.of("-S", "bash -c make"), null),
                        new CommandAccess("python3", List.of("check.py"), null), new CommandAccess("shellcheck", List.of("run.sh"), null)),
                List.of(),
                List.of(new PackageAccess("sun.misc", null), new PackageAccess("java.lang.reflect", null), new PackageAccess("java.lang.invoke.util", null),
                        new PackageAccess("java.lang", null), new PackageAccess("jdk", null), new PackageAccess("com", null), new PackageAccess("sunny.days", null),
                        new PackageAccess("java.util", null), new PackageAccess("com.example", null)));

        PolicySuggestionAnswers.Checked checked = check(test);

        assertThat(checked.isValid()).isTrue();
        assertThat(checked.answer().tests()).hasSize(1);
        assertThat(checked.warnings()).hasSize(12).allSatisfy(warning -> assertThat(warning).startsWith(SORTING_TEST + ": "));
        assertThat(String.join("\n", checked.warnings())).contains("\"/bin/sh\"", "CMD.EXE", "\"/usr/bin/env\"", "\"busybox\"", "\"/bin/ash\"", "\"sun.misc\"",
                "\"java.lang.reflect\"", "\"java.lang.invoke.util\"", "\"java.lang\"", "\"jdk\"", "\"com\"")
                .doesNotContain("python3", "shellcheck", "sunny.days", "java.util", "com.example");
    }

    private static TestPermissions packages(String... packageNames) {
        return new TestPermissions(SORTING_TEST, List.of(), List.of(), List.of(), List.of(),
                Arrays.stream(packageNames).map(packageName -> new PackageAccess(packageName, null)).toList());
    }

    @ParameterizedTest
    @ValueSource(strings = { "de.example.UnknownTest", "de.example.SortingTest#unknown", "de.example.TestHelper", "de.example.SwitchedOffTest", "de.example.SwitchedOffTest#runs",
            "de.example.SortingTest#sortsWithoutSandbox", "de.example.OnlyFixedTest", "SortingTest", "" })
    void refusesATestThatDoesNotExistOrCannotUseAPolicy(String test) {
        PolicySuggestionAnswers.Checked checked = check(files(test, READ_INPUT));

        assertThat(checked.isValid()).isFalse();
        assertThat(checked.problems()).hasSize(1);
        assertThat(checked.answer().tests()).isEmpty();
    }

    @Test
    void namesTheTestsACheckedClassStandsFor() {
        assertThat(PolicySuggestionAnswers.assignableCases(STRUCTURE.testClasses().getFirst())).containsExactly("sorts", "sortsManyElements");
        assertThat(PolicySuggestionAnswers.assignableCases(STRUCTURE.testClasses().get(1))).containsExactly("sortsDates", "sorts");
    }

    @ParameterizedTest
    // Besides the plain forms: paths that only become the wildcard once they are brought into one form, and the placeholders Ares replaces by a directory.
    @ValueSource(strings = { "*", "/", "//", ".", "./", "../secret.txt", "data/../../etc/passwd", "/tmp/..", "", "  ", "./*", "*/", " * ", "/*", "data/*", "${PROJECT_ROOT}",
            "./${PROJECT_ROOT}/", "${user.home}", "${java.io.tmpdir}", "${java.home}", "${user.dir}", "/${PROJECT_ROOT}/./${user.home}//" })
    void refusesAPathThatPermitsFarMoreThanATestNeeds(String path) {
        PolicySuggestionAnswers.Checked checked = check(files(SORTING_TEST, new FileAccess(path, true, false, false, false, false, null)));

        assertThat(checked.isValid()).isFalse();
        assertThat(checked.answer().tests()).isEmpty();
    }

    @Test
    void acceptsAPathBelowADirectoryThatAresFillsIn() {
        PolicySuggestionAnswers.Checked checked = check(files(SORTING_TEST, new FileAccess("${java.io.tmpdir}/sorting/out.txt", false, false, true, false, false, null),
                new FileAccess("${PROJECT_ROOT}/data/", true, false, false, false, false, null)));

        assertThat(checked.problems()).isEmpty();
        assertThat(checked.answer().tests().getFirst().files()).extracting(FileAccess::path).containsExactly("${java.io.tmpdir}/sorting/out.txt", "${PROJECT_ROOT}/data");
    }

    @Test
    void bringsPathsIntoOneFormAndJoinsTheAccessesToTheSameFile() {
        PolicySuggestionAnswers.Checked checked = check(files(SORTING_TEST, new FileAccess("./data//input.txt", true, false, false, false, false, "first reason"),
                new FileAccess(" data/input.txt ", false, true, false, false, false, "second reason"), new FileAccess("/tmp/out/", false, false, true, false, false, " ")));

        assertThat(checked.problems()).isEmpty();
        assertThat(checked.answer().tests().getFirst().files()).containsExactly(new FileAccess("data/input.txt", true, true, false, false, false, "first reason"),
                new FileAccess("/tmp/out", false, false, true, false, false, null));
    }

    @Test
    void refusesWildcardsAndThePortThatStandsForEveryPort() {
        TestPermissions test = new TestPermissions(SORTING_TEST, List.of(),
                List.of(new NetworkAccess("*", 443, true, false, false, null), new NetworkAccess("example.org", 0, true, false, false, null)),
                List.of(new CommandAccess("*", List.of(), null), new CommandAccess("ls", List.of("*"), null)), List.of(new ThreadAccess("*", 1, null)),
                List.of(new PackageAccess("*", null)));

        PolicySuggestionAnswers.Checked checked = check(test);

        assertThat(checked.problems()).hasSize(6).allSatisfy(problem -> assertThat(problem).startsWith(SORTING_TEST + ": "));
        assertThat(checked.answer().tests()).isEmpty();
    }

    @Test
    void refusesValuesNoPolicyAccepts() {
        TestPermissions test = new TestPermissions(SORTING_TEST, List.of(new FileAccess("data/input.txt", false, false, false, false, false, null)),
                List.of(new NetworkAccess("example org", 443, true, false, false, null), new NetworkAccess("example.org", 70_000, true, false, false, null),
                        new NetworkAccess("localhost", 80, false, false, false, null)),
                List.of(new CommandAccess("ls\n-la", List.of(), null), new CommandAccess("ls", Collections.singletonList(null), null)),
                List.of(new ThreadAccess("java.lang.Thread", -1, null)), List.of(new PackageAccess("java util", null)));

        PolicySuggestionAnswers.Checked checked = check(test);

        assertThat(checked.isValid()).isFalse();
        assertThat(checked.problems()).anySatisfy(problem -> assertThat(problem).contains("data/input.txt grants no permission"))
                .anySatisfy(problem -> assertThat(problem).contains("A host of the network permissions is not valid"))
                .anySatisfy(problem -> assertThat(problem).contains("The port 70000 is not between 0 and 65535"))
                .anySatisfy(problem -> assertThat(problem).contains("localhost:80 grants no permission"))
                .anySatisfy(problem -> assertThat(problem).contains("A command of the command permissions is not valid"))
                .anySatisfy(problem -> assertThat(problem).contains("An argument of the command \"ls\" is missing"))
                .anySatisfy(problem -> assertThat(problem).contains("must not be negative"))
                .anySatisfy(problem -> assertThat(problem).contains("A package of the package imports is not valid"));
    }

    @Test
    void refusesMissingAndHugeValuesAndEmptyEntries() {
        List<FileAccess> files = new ArrayList<>();
        files.add(null);
        files.add(new FileAccess(null, true, false, false, false, false, null));
        files.add(new FileAccess("a".repeat(PolicySuggestionAnswers.MAX_NAME_LENGTH + 1), true, false, false, false, false, null));
        List<TestPermissions> tests = new ArrayList<>();
        tests.add(null);
        tests.add(new TestPermissions(null, List.of(), List.of(), List.of(), List.of(), List.of()));
        tests.add(new TestPermissions(SORTING_TEST, files, List.of(), List.of(), List.of(), List.of()));

        PolicySuggestionAnswers.Checked checked = PolicySuggestionAnswers.check(new PolicySuggestionAnswer(tests, null), STRUCTURE);

        assertThat(checked.problems()).containsExactly("An entry of tests names no test.", "An entry of tests names no test.", SORTING_TEST + ": An entry of the files is empty.",
                SORTING_TEST + ": A path is missing.", SORTING_TEST + ": A path is longer than 500 characters.");
    }

    @Test
    void refusesMoreTestsAccessesAndFindingsThanItAccepts() {
        List<TestPermissions> tests = IntStream.rangeClosed(0, PolicySuggestionAnswers.MAX_TESTS).mapToObj(_ -> files(SORTING_TEST + "#sorts")).toList();
        FileAccess[] manyFiles = IntStream.rangeClosed(0, PolicySuggestionAnswers.MAX_ACCESSES_PER_KIND)
                .mapToObj(index -> new FileAccess("data/" + index + ".txt", true, false, false, false, false, null)).toArray(FileAccess[]::new);
        List<Finding> findings = IntStream.rangeClosed(0, PolicySuggestionAnswers.MAX_FINDINGS)
                .mapToObj(index -> new Finding(null, "read /etc/" + index, FindingVerdict.SHOULD_NOT_BE_ALLOWED, null)).toList();

        assertThat(PolicySuggestionAnswers.check(new PolicySuggestionAnswer(tests, List.of()), STRUCTURE).problems()).singleElement().asString().contains("at most 200");
        assertThat(check(files(SORTING_TEST, manyFiles)).problems()).singleElement().asString().contains("31 files are listed; at most 30");
        PolicySuggestionAnswers.Checked checked = PolicySuggestionAnswers.check(new PolicySuggestionAnswer(List.of(), findings), STRUCTURE);
        assertThat(checked.problems()).singleElement().asString().contains("101 findings; at most 100");
        assertThat(checked.answer().findings()).hasSize(PolicySuggestionAnswers.MAX_FINDINGS);
    }

    @Test
    void reportsOnlySoManyProblemsThatTheNextRequestStaysShort() {
        List<TestPermissions> tests = IntStream.range(0, 50).mapToObj(index -> files("de.example.Unknown" + index, READ_INPUT)).toList();

        assertThat(PolicySuggestionAnswers.check(new PolicySuggestionAnswer(tests, List.of()), STRUCTURE).problems()).hasSize(PolicySuggestionAnswers.MAX_PROBLEMS);
    }

    @Test
    void joinsATestThatIsListedTwiceAndLeavesOutATestThatNeedsNothing() {
        PolicySuggestionAnswers.Checked checked = check(files(SORTING_TEST + "#sorts", READ_INPUT), files(SORTING_TEST + "#sortsManyElements"),
                files(" " + SORTING_TEST + "#sorts ", new FileAccess("data/input.txt", false, false, false, false, true, null),
                        new FileAccess("logs", false, false, true, false, false, null)));

        assertThat(checked.problems()).isEmpty();
        assertThat(checked.answer().tests()).containsExactly(files(SORTING_TEST + "#sorts", new FileAccess("data/input.txt", true, false, false, false, true, READ_INPUT.reason()),
                new FileAccess("logs", false, false, true, false, false, null)));
    }

    @Test
    void joinsThreadsOfAClassToTheLargerNumberAndKeepsACommandOnce() {
        TestPermissions test = new TestPermissions(SORTING_TEST, List.of(), List.of(),
                List.of(new CommandAccess("ls", List.of("-la"), "first"), new CommandAccess("ls", List.of("-la"), "second"), new CommandAccess("ls", List.of(), null)),
                List.of(new ThreadAccess("java.lang.Thread", 1, "first"), new ThreadAccess("java.lang.Thread", 4, "second")),
                List.of(new PackageAccess("java.io", "first"), new PackageAccess("java.io", "second")));

        TestPermissions checked = check(test).answer().tests().getFirst();

        assertThat(checked.commands()).containsExactly(new CommandAccess("ls", List.of("-la"), "first"), new CommandAccess("ls", List.of(), null));
        assertThat(checked.threads()).containsExactly(new ThreadAccess("java.lang.Thread", 4, "first"));
        assertThat(checked.packages()).containsExactly(new PackageAccess("java.io", "first"));
    }

    @Test
    void keepsFindingsAboutKnownTestsAndCutsLongTexts() {
        String longText = "x".repeat(2_000);
        List<Finding> findings = new ArrayList<>();
        findings.add(null);
        findings.add(new Finding(SORTING_TEST + "#sortsWithoutSandbox", " read /etc/passwd ", FindingVerdict.SHOULD_NOT_BE_ALLOWED, longText));
        findings.add(new Finding(" ", "use reflection", FindingVerdict.CANNOT_BE_ALLOWED, null));
        findings.add(new Finding("de.example.UnknownTest", "read x", FindingVerdict.SHOULD_NOT_BE_ALLOWED, null));
        findings.add(new Finding(SORTING_TEST + "#unknown", "read x", FindingVerdict.SHOULD_NOT_BE_ALLOWED, null));
        findings.add(new Finding(SORTING_TEST, "read x", null, null));
        findings.add(new Finding(SORTING_TEST, " ", FindingVerdict.CANNOT_BE_ALLOWED, null));

        PolicySuggestionAnswers.Checked checked = PolicySuggestionAnswers.check(new PolicySuggestionAnswer(null, findings), STRUCTURE);

        assertThat(checked.answer().findings()).containsExactly(
                new Finding(SORTING_TEST + "#sortsWithoutSandbox", "read /etc/passwd", FindingVerdict.SHOULD_NOT_BE_ALLOWED, "x".repeat(PolicySuggestionAnswers.MAX_REASON_LENGTH)),
                new Finding(null, "use reflection", FindingVerdict.CANNOT_BE_ALLOWED, null));
        assertThat(checked.problems()).hasSize(4);
    }

    @Test
    void cutsAValueOfTheModelInAProblem() {
        String problem = check(files("de.example." + "X".repeat(1_000), READ_INPUT)).problems().getFirst();

        assertThat(problem).hasSizeLessThan(250).contains("…");
    }
}
