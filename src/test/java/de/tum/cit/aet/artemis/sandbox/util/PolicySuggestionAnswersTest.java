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

import de.tum.cit.aet.artemis.sandbox.domain.FindingVerdict;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.AnswerFindingDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.CommandAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.FileAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.NetworkAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.PackageAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.TestPermissionsDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.ThreadAccessDTO;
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

    private static final FileAccessDTO READ_INPUT = new FileAccessDTO("data/input.txt", true, false, false, false, false, "The solution reads the input.");

    private static TestPermissionsDTO files(String test, FileAccessDTO... files) {
        return new TestPermissionsDTO(test, List.of(files), List.of(), List.of(), List.of(), List.of());
    }

    private static PolicySuggestionAnswers.Checked check(TestPermissionsDTO... tests) {
        return PolicySuggestionAnswers.check(new PolicySuggestionAnswerDTO(List.of(tests), List.of()), STRUCTURE);
    }

    @Test
    void acceptsTheAccessesOfATestClassAndOfASingleTestCase() {
        TestPermissionsDTO wholeClass = new TestPermissionsDTO(SORTING_TEST, List.of(READ_INPUT),
                List.of(new NetworkAccessDTO("localhost", 8080, true, true, false, "The client connects.")), List.of(new CommandAccessDTO("python3", List.of("check.py"), null)),
                List.of(new ThreadAccessDTO("java.lang.Thread", 2, null)), List.of(new PackageAccessDTO("java.util.concurrent", null)));
        TestPermissionsDTO inherited = files("de.example.MoreSortingTest#sorts", READ_INPUT);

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
        TestPermissionsDTO tooMany = new TestPermissionsDTO(SORTING_TEST, List.of(), List.of(), List.of(),
                List.of(new ThreadAccessDTO("java.lang.Thread", PolicySuggestionAnswers.MAX_THREADS + 1, null)), List.of());
        TestPermissionsDTO atTheLimit = new TestPermissionsDTO(SORTING_TEST, List.of(), List.of(), List.of(),
                List.of(new ThreadAccessDTO("java.lang.Thread", PolicySuggestionAnswers.MAX_THREADS, null)), List.of());

        assertThat(check(tooMany).problems()).singleElement().asString().contains(String.valueOf(PolicySuggestionAnswers.MAX_THREADS + 1));
        assertThat(check(atTheLimit).isValid()).isTrue();
    }

    @Test
    void warnsAboutAShellAndTheInternalsOfTheJdkButAcceptsThem() {
        TestPermissionsDTO test = new TestPermissionsDTO(SORTING_TEST, List.of(), List.of(),
                List.of(new CommandAccessDTO("/bin/sh", List.of("-c", "make"), null), new CommandAccessDTO("C:\\Windows\\System32\\CMD.EXE", List.of(), null),
                        new CommandAccessDTO("/usr/bin/env", List.of("bash", "-c", "make"), null), new CommandAccessDTO("busybox", List.of("sh"), null),
                        new CommandAccessDTO("/bin/ash", List.of(), null), new CommandAccessDTO("/usr/bin/env", List.of("-S", "bash -c make"), null),
                        new CommandAccessDTO("python3", List.of("check.py"), null), new CommandAccessDTO("shellcheck", List.of("run.sh"), null)),
                List.of(),
                List.of(new PackageAccessDTO("sun.misc", null), new PackageAccessDTO("java.lang.reflect", null), new PackageAccessDTO("java.lang.invoke.util", null),
                        new PackageAccessDTO("java.lang", null), new PackageAccessDTO("jdk", null), new PackageAccessDTO("com", null), new PackageAccessDTO("sunny.days", null),
                        new PackageAccessDTO("java.util", null), new PackageAccessDTO("com.example", null)));

        PolicySuggestionAnswers.Checked checked = check(test);

        assertThat(checked.isValid()).isTrue();
        assertThat(checked.answer().tests()).hasSize(1);
        assertThat(checked.warnings()).hasSize(12).allSatisfy(warning -> assertThat(warning).startsWith(SORTING_TEST + ": "));
        assertThat(String.join("\n", checked.warnings())).contains("\"/bin/sh\"", "CMD.EXE", "\"/usr/bin/env\"", "\"busybox\"", "\"/bin/ash\"", "\"sun.misc\"",
                "\"java.lang.reflect\"", "\"java.lang.invoke.util\"", "\"java.lang\"", "\"jdk\"", "\"com\"")
                .doesNotContain("python3", "shellcheck", "sunny.days", "java.util", "com.example");
    }

    private static TestPermissionsDTO packages(String... packageNames) {
        return new TestPermissionsDTO(SORTING_TEST, List.of(), List.of(), List.of(), List.of(),
                Arrays.stream(packageNames).map(packageName -> new PackageAccessDTO(packageName, null)).toList());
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
        PolicySuggestionAnswers.Checked checked = check(files(SORTING_TEST, new FileAccessDTO(path, true, false, false, false, false, null)));

        assertThat(checked.isValid()).isFalse();
        assertThat(checked.answer().tests()).isEmpty();
    }

    @Test
    void acceptsAPathBelowADirectoryThatAresFillsIn() {
        PolicySuggestionAnswers.Checked checked = check(files(SORTING_TEST, new FileAccessDTO("${java.io.tmpdir}/sorting/out.txt", false, false, true, false, false, null),
                new FileAccessDTO("${PROJECT_ROOT}/data/", true, false, false, false, false, null)));

        assertThat(checked.problems()).isEmpty();
        assertThat(checked.answer().tests().getFirst().files()).extracting(FileAccessDTO::path).containsExactly("${java.io.tmpdir}/sorting/out.txt", "${PROJECT_ROOT}/data");
    }

    @Test
    void bringsPathsIntoOneFormAndJoinsTheAccessesToTheSameFile() {
        PolicySuggestionAnswers.Checked checked = check(files(SORTING_TEST, new FileAccessDTO("./data//input.txt", true, false, false, false, false, "first reason"),
                new FileAccessDTO(" data/input.txt ", false, true, false, false, false, "second reason"), new FileAccessDTO("/tmp/out/", false, false, true, false, false, " ")));

        assertThat(checked.problems()).isEmpty();
        assertThat(checked.answer().tests().getFirst().files()).containsExactly(new FileAccessDTO("data/input.txt", true, true, false, false, false, "first reason"),
                new FileAccessDTO("/tmp/out", false, false, true, false, false, null));
    }

    @Test
    void refusesWildcardsAndThePortThatStandsForEveryPort() {
        TestPermissionsDTO test = new TestPermissionsDTO(SORTING_TEST, List.of(),
                List.of(new NetworkAccessDTO("*", 443, true, false, false, null), new NetworkAccessDTO("example.org", 0, true, false, false, null)),
                List.of(new CommandAccessDTO("*", List.of(), null), new CommandAccessDTO("ls", List.of("*"), null)), List.of(new ThreadAccessDTO("*", 1, null)),
                List.of(new PackageAccessDTO("*", null)));

        PolicySuggestionAnswers.Checked checked = check(test);

        assertThat(checked.problems()).hasSize(6).allSatisfy(problem -> assertThat(problem).startsWith(SORTING_TEST + ": "));
        assertThat(checked.answer().tests()).isEmpty();
    }

    @Test
    void refusesValuesNoPolicyAccepts() {
        TestPermissionsDTO test = new TestPermissionsDTO(SORTING_TEST, List.of(new FileAccessDTO("data/input.txt", false, false, false, false, false, null)),
                List.of(new NetworkAccessDTO("example org", 443, true, false, false, null), new NetworkAccessDTO("example.org", 70_000, true, false, false, null),
                        new NetworkAccessDTO("localhost", 80, false, false, false, null)),
                List.of(new CommandAccessDTO("ls\n-la", List.of(), null), new CommandAccessDTO("ls", Collections.singletonList(null), null)),
                List.of(new ThreadAccessDTO("java.lang.Thread", -1, null)), List.of(new PackageAccessDTO("java util", null)));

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
        List<FileAccessDTO> files = new ArrayList<>();
        files.add(null);
        files.add(new FileAccessDTO(null, true, false, false, false, false, null));
        files.add(new FileAccessDTO("a".repeat(PolicySuggestionAnswers.MAX_NAME_LENGTH + 1), true, false, false, false, false, null));
        List<TestPermissionsDTO> tests = new ArrayList<>();
        tests.add(null);
        tests.add(new TestPermissionsDTO(null, List.of(), List.of(), List.of(), List.of(), List.of()));
        tests.add(new TestPermissionsDTO(SORTING_TEST, files, List.of(), List.of(), List.of(), List.of()));

        PolicySuggestionAnswers.Checked checked = PolicySuggestionAnswers.check(new PolicySuggestionAnswerDTO(tests, null), STRUCTURE);

        assertThat(checked.problems()).containsExactly("An entry of tests names no test.", "An entry of tests names no test.", SORTING_TEST + ": An entry of the files is empty.",
                SORTING_TEST + ": A path is missing.", SORTING_TEST + ": A path is longer than 500 characters.");
    }

    @Test
    void refusesMoreTestsAccessesAndFindingsThanItAccepts() {
        List<TestPermissionsDTO> tests = IntStream.rangeClosed(0, PolicySuggestionAnswers.MAX_TESTS).mapToObj(_ -> files(SORTING_TEST + "#sorts")).toList();
        FileAccessDTO[] manyFiles = IntStream.rangeClosed(0, PolicySuggestionAnswers.MAX_ACCESSES_PER_KIND)
                .mapToObj(index -> new FileAccessDTO("data/" + index + ".txt", true, false, false, false, false, null)).toArray(FileAccessDTO[]::new);
        List<AnswerFindingDTO> findings = IntStream.rangeClosed(0, PolicySuggestionAnswers.MAX_FINDINGS)
                .mapToObj(index -> new AnswerFindingDTO(null, "read /etc/" + index, FindingVerdict.SHOULD_NOT_BE_ALLOWED, null)).toList();

        assertThat(PolicySuggestionAnswers.check(new PolicySuggestionAnswerDTO(tests, List.of()), STRUCTURE).problems()).singleElement().asString().contains("at most 200");
        assertThat(check(files(SORTING_TEST, manyFiles)).problems()).singleElement().asString().contains("31 files are listed; at most 30");
        PolicySuggestionAnswers.Checked checked = PolicySuggestionAnswers.check(new PolicySuggestionAnswerDTO(List.of(), findings), STRUCTURE);
        assertThat(checked.problems()).singleElement().asString().contains("101 findings; at most 100");
        assertThat(checked.answer().findings()).hasSize(PolicySuggestionAnswers.MAX_FINDINGS);
    }

    @Test
    void reportsOnlySoManyProblemsThatTheNextRequestStaysShort() {
        List<TestPermissionsDTO> tests = IntStream.range(0, 50).mapToObj(index -> files("de.example.Unknown" + index, READ_INPUT)).toList();

        assertThat(PolicySuggestionAnswers.check(new PolicySuggestionAnswerDTO(tests, List.of()), STRUCTURE).problems()).hasSize(PolicySuggestionAnswers.MAX_PROBLEMS);
    }

    @Test
    void joinsATestThatIsListedTwiceAndLeavesOutATestThatNeedsNothing() {
        PolicySuggestionAnswers.Checked checked = check(files(SORTING_TEST + "#sorts", READ_INPUT), files(SORTING_TEST + "#sortsManyElements"),
                files(" " + SORTING_TEST + "#sorts ", new FileAccessDTO("data/input.txt", false, false, false, false, true, null),
                        new FileAccessDTO("logs", false, false, true, false, false, null)));

        assertThat(checked.problems()).isEmpty();
        assertThat(checked.answer().tests()).containsExactly(files(SORTING_TEST + "#sorts",
                new FileAccessDTO("data/input.txt", true, false, false, false, true, READ_INPUT.reason()), new FileAccessDTO("logs", false, false, true, false, false, null)));
    }

    @Test
    void joinsThreadsOfAClassToTheLargerNumberAndKeepsACommandOnce() {
        TestPermissionsDTO test = new TestPermissionsDTO(SORTING_TEST, List.of(), List.of(),
                List.of(new CommandAccessDTO("ls", List.of("-la"), "first"), new CommandAccessDTO("ls", List.of("-la"), "second"), new CommandAccessDTO("ls", List.of(), null)),
                List.of(new ThreadAccessDTO("java.lang.Thread", 1, "first"), new ThreadAccessDTO("java.lang.Thread", 4, "second")),
                List.of(new PackageAccessDTO("java.io", "first"), new PackageAccessDTO("java.io", "second")));

        TestPermissionsDTO checked = check(test).answer().tests().getFirst();

        assertThat(checked.commands()).containsExactly(new CommandAccessDTO("ls", List.of("-la"), "first"), new CommandAccessDTO("ls", List.of(), null));
        assertThat(checked.threads()).containsExactly(new ThreadAccessDTO("java.lang.Thread", 4, "first"));
        assertThat(checked.packages()).containsExactly(new PackageAccessDTO("java.io", "first"));
    }

    @Test
    void keepsFindingsAboutKnownTestsAndCutsLongTexts() {
        String longText = "x".repeat(2_000);
        List<AnswerFindingDTO> findings = new ArrayList<>();
        findings.add(null);
        findings.add(new AnswerFindingDTO(SORTING_TEST + "#sortsWithoutSandbox", " read /etc/passwd ", FindingVerdict.SHOULD_NOT_BE_ALLOWED, longText));
        findings.add(new AnswerFindingDTO(" ", "use reflection", FindingVerdict.CANNOT_BE_ALLOWED, null));
        findings.add(new AnswerFindingDTO("de.example.UnknownTest", "read x", FindingVerdict.SHOULD_NOT_BE_ALLOWED, null));
        findings.add(new AnswerFindingDTO(SORTING_TEST + "#unknown", "read x", FindingVerdict.SHOULD_NOT_BE_ALLOWED, null));
        findings.add(new AnswerFindingDTO(SORTING_TEST, "read x", null, null));
        findings.add(new AnswerFindingDTO(SORTING_TEST, " ", FindingVerdict.CANNOT_BE_ALLOWED, null));

        PolicySuggestionAnswers.Checked checked = PolicySuggestionAnswers.check(new PolicySuggestionAnswerDTO(null, findings), STRUCTURE);

        assertThat(checked.answer().findings()).containsExactly(new AnswerFindingDTO(SORTING_TEST + "#sortsWithoutSandbox", "read /etc/passwd",
                FindingVerdict.SHOULD_NOT_BE_ALLOWED, "x".repeat(PolicySuggestionAnswers.MAX_REASON_LENGTH)),
                new AnswerFindingDTO(null, "use reflection", FindingVerdict.CANNOT_BE_ALLOWED, null));
        assertThat(checked.problems()).hasSize(4);
    }

    @Test
    void cutsAValueOfTheModelInAProblem() {
        String problem = check(files("de.example." + "X".repeat(1_000), READ_INPUT)).problems().getFirst();

        assertThat(problem).hasSizeLessThan(250).contains("…");
    }
}
