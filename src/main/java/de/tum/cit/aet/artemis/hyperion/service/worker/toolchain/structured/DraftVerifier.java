package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.structured;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import tools.jackson.core.JacksonException;

import de.tum.cit.aet.artemis.aiworker.api.InteractiveSandbox;
import de.tum.cit.aet.artemis.aiworker.api.JUnitXmlParser;
import de.tum.cit.aet.artemis.aiworker.api.JUnitXmlParser.TestCaseResult;
import de.tum.cit.aet.artemis.aiworker.api.SandboxUnavailableException;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationBuildTool;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult.TestFailureEvidence;
import de.tum.cit.aet.artemis.hyperion.runtime.security.HyperionSecretMaterialPolicy;
import de.tum.cit.aet.artemis.hyperion.runtime.verification.PythonTestHarness;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.WorkspaceArchive;

/** Grades only immutable inputs supplied by the supervisor. No model-supplied commands, reports or working tree are reused. */
final class DraftVerifier {

    private static final String SOLUTION_PREFIX = "solution/";

    private static final String PYTEST = PythonTestHarness.COMPILE + " || exit 65\n" + PythonTestHarness.TEST;

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private static final HyperionSecretMaterialPolicy SECRETS = new HyperionSecretMaterialPolicy();

    // LocalCI invokes Tests.py from tests/. The harness compiles main.c with the standard shadow source before running the cases.
    private static final String GCC = "gcc -c -Wall assignment/*.c && mkdir test-reports && cd tests || exit 65\npython3 Tests.py";

    // The standard Dune harness links both repositories and reports assertion failures in XML with exit code zero.
    private static final String DUNE = "cd tests && bash run.sh -s --only compile && bash run.sh -s --only test";

    private final GenerationBuildTool buildTool;

    private final InteractiveSandbox sandbox;

    private final String session;

    private final BooleanSupplier stopped;

    DraftVerifier(InteractiveSandbox sandbox, String session, BooleanSupplier stopped, GenerationBuildTool buildTool) {
        this.buildTool = buildTool;
        this.sandbox = sandbox;
        this.session = session;
        this.stopped = stopped;
    }

    VerificationResult verify(GradedDraft draft) {
        boolean solutionPassed = false;
        try {
            build(draft, Target.SOLUTION);
            solutionPassed = true;
            List<TestFailureEvidence> failures = build(draft, Target.STARTER);
            return new VerificationResult(true, true, true, draft.tests().size(), List.of(), failures);
        }
        catch (IllegalArgumentException rejection) {
            return new VerificationResult(false, solutionPassed, false, 0, List.of(rejection.getMessage()));
        }
        catch (IOException | UncheckedIOException | JacksonException | WorkspaceArchive.RejectedWorkspaceEntryException _) {
            return new VerificationResult(false, solutionPassed, false, 0, List.of("The build did not produce a readable JUnit report."));
        }
    }

    private enum Target {
        SOLUTION, STARTER, REVIEW
    }

    /** A review can pass some cases and fail others. Only assertion failures count as counterexamples. */
    List<TestFailureEvidence> review(GradedDraft draft) throws IOException {
        return build(draft, Target.REVIEW);
    }

    private List<TestFailureEvidence> build(GradedDraft draft, Target target) throws IOException {
        String role = target == Target.STARTER ? "template/" : SOLUTION_PREFIX;
        requireActive();
        // resetSession kills children and independently clears every writable mount. Do this even before the first build of a resubmitted draft.
        sandbox.resetSession(session);
        sandbox.replaceWorkspace(session, WorkspaceArchive.buildFilesTarStream(Map.of(), buildFiles(draft, role), Set.of()));
        requireActive();
        String command = switch (buildTool) {
            case GCC -> GCC;
            case DUNE -> DUNE;
            case PYTEST -> PYTEST;
            default -> throw new IllegalArgumentException("Unsupported structured build");
        };
        var result = sandbox.exec(session, TIMEOUT, "sh", "-c", command);
        if (result.timedOut()) {
            throw new SandboxUnavailableException("The build timed out");
        }
        requireActive();
        return collect(draft, target, result.exitCode(), result.combinedOutput());
    }

    private List<TestFailureEvidence> collect(GradedDraft draft, Target target, int exit, String output) throws IOException {
        int failureExit = buildTool == GenerationBuildTool.DUNE ? 0 : 1;
        if (target == Target.REVIEW && exit != 0 && exit != failureExit) {
            throw new IllegalArgumentException("The independent build failed.");
        }
        // The C harness writes mismatches only to JUnit XML and exits with 1. Compiler errors use a different exit code.
        boolean failedCExample = target == Target.SOLUTION && buildTool == GenerationBuildTool.GCC && exit == failureExit;
        if (target != Target.REVIEW && !failedCExample && exit != (target == Target.SOLUTION ? 0 : failureExit)) {
            String expected = target == Target.SOLUTION ? "The solution must compile and pass all tests." : "The starter must compile, collect the same tests and fail every test.";
            throw new IllegalArgumentException(expected + " Build output: " + diagnostic(output));
        }
        try (var tar = sandbox.copyOut(session, "/workspace/test-reports/results.xml")) {
            String report = WorkspaceArchive.readTar(tar, "").get("results.xml");
            if (target != Target.REVIEW) {
                var failures = checkReport(report, draft.tests(), target == Target.SOLUTION, buildTool);
                if (failedCExample) {
                    throw new IllegalArgumentException("Solution exit code disagrees with the passing test report.");
                }
                return failures;
            }
            var failures = readReport(report, draft.tests(), buildTool, false);
            if (exit != (failures.isEmpty() ? 0 : failureExit)) {
                throw new IllegalArgumentException("Review exit code disagrees with the test report.");
            }
            return failures;
        }
    }

    private Map<String, byte[]> buildFiles(GradedDraft draft, String role) {
        Map<String, byte[]> files = new LinkedHashMap<>();
        for (var file : draft.snapshot().files()) {
            if (buildTool == GenerationBuildTool.DUNE && file.path().startsWith(SOLUTION_PREFIX)) {
                files.put(file.path(), file.content());
            }
            if (file.path().startsWith(role)) {
                files.put(PythonTestHarness.ASSIGNMENT + "/" + file.path().substring(role.length()), file.content());
            }
            else if (file.path().startsWith("tests/")) {
                files.put(buildTool == GenerationBuildTool.PYTEST ? file.path().substring("tests/".length()) : file.path(), file.content());
            }
        }
        return files;
    }

    static List<TestFailureEvidence> checkReport(String report, Set<String> expected, boolean solution, GenerationBuildTool buildTool) throws IOException {
        var failed = readReport(report, expected, buildTool, !solution);
        if (solution && !failed.isEmpty()) {
            var first = failed.getFirst();
            throw new IllegalArgumentException("Solution failed " + first.testName() + ": " + first.message());
        }
        if (!solution && failed.size() != expected.size()) {
            throw new IllegalArgumentException("Starter already passes at least one test.");
        }
        return failed;
    }

    private static List<TestFailureEvidence> readReport(String report, Set<String> expected, GenerationBuildTool buildTool, boolean starter) throws IOException {
        // LocalCI omits skipped cases and treats setup errors as failures. Neither is evidence of a test distinguishing the starter.
        if (report == null || report.isBlank() || report.contains("<skipped") || report.contains("<error")) {
            throw new IllegalArgumentException("Expected a complete JUnit report without skips or collection/setup errors.");
        }
        List<TestCaseResult> passed = new ArrayList<>();
        List<TestCaseResult> failed = new ArrayList<>();
        JUnitXmlParser.processTestResultFile(report, 500, failed::add, passed::add);
        var graded = new ArrayList<>(passed);
        graded.addAll(failed);
        String testClass = switch (buildTool) {
            case GCC -> "CProgram";
            case DUNE -> "Exercise";
            default -> "behavior.test_exercise";
        };
        if (graded.isEmpty() || graded.size() != expected.size() || !graded.stream().map(TestCaseResult::name).collect(Collectors.toSet()).equals(expected)
                || graded.stream().anyMatch(test -> !testClass.equals(test.testClass()))) {
            throw new IllegalArgumentException("The collected test names must match the statement exactly, without duplicates or parameterization.");
        }
        // A missing parameter, broken import or unexpected exception in every case would otherwise look like a useful starter.
        for (var test : failed) {
            String message = test.testMessages().isEmpty() ? "" : test.testMessages().getFirst();
            if (!expectedFailure(buildTool, message, starter)) {
                throw new IllegalArgumentException("Unexpected test failure in " + test.name() + ". Got: " + diagnostic(message));
            }
        }
        return failed.stream().map(test -> new TestFailureEvidence(test.name(), diagnostic(String.join("\n", test.testMessages())))).toList();
    }

    private static boolean expectedFailure(GenerationBuildTool tool, String message, boolean starter) {
        if (tool == GenerationBuildTool.DUNE) {
            return (starter && message.equals("Not implemented")) || message.equals("Output mismatch");
        }
        if (tool == GenerationBuildTool.GCC) {
            return message.startsWith("Output mismatch");
        }
        return (starter && message.startsWith("NotImplementedError")) || message.startsWith("AssertionError") || message.startsWith("assert ")
                || message.startsWith("Failed: DID NOT RAISE");
    }

    private void requireActive() {
        if (stopped.getAsBoolean()) {
            throw new SandboxUnavailableException("Draft verification stopped");
        }
    }

    private static String diagnostic(String output) {
        var assessment = SECRETS.assess("grading/diagnostics", output.getBytes(StandardCharsets.UTF_8));
        if (!assessment.isSafe()) {
            return SECRETS.blockedObservation(assessment);
        }
        return output.substring(0, Math.min(2_000, output.length()));
    }
}
