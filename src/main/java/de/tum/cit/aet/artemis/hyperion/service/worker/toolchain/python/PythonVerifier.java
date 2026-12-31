package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.python;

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
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult.TestFailureEvidence;
import de.tum.cit.aet.artemis.hyperion.runtime.security.HyperionSecretMaterialPolicy;
import de.tum.cit.aet.artemis.hyperion.runtime.verification.PythonTestHarness;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.WorkspaceArchive;

/** Grades only immutable inputs supplied by the supervisor. No model-supplied commands, reports or working tree are reused. */
final class PythonVerifier {

    private static final String BUILD = PythonTestHarness.COMPILE + " || exit 65\n" + PythonTestHarness.TEST;

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private static final HyperionSecretMaterialPolicy SECRETS = new HyperionSecretMaterialPolicy();

    private final InteractiveSandbox sandbox;

    private final String session;

    private final BooleanSupplier stopped;

    PythonVerifier(InteractiveSandbox sandbox, String session, BooleanSupplier stopped) {
        this.sandbox = sandbox;
        this.session = session;
        this.stopped = stopped;
    }

    VerificationResult verify(PythonDraft draft) {
        boolean solutionPassed = false;
        try {
            build(draft, "solution/");
            solutionPassed = true;
            List<TestFailureEvidence> failures = build(draft, "template/");
            return new VerificationResult(true, true, true, draft.tests().size(), List.of(), failures);
        }
        catch (IllegalArgumentException rejection) {
            return new VerificationResult(false, solutionPassed, false, 0, List.of(rejection.getMessage()));
        }
        catch (IOException | UncheckedIOException | JacksonException | WorkspaceArchive.RejectedWorkspaceEntryException malformedReport) {
            return new VerificationResult(false, solutionPassed, false, 0, List.of("pytest did not produce a readable JUnit report."));
        }
    }

    private List<TestFailureEvidence> build(PythonDraft draft, String role) throws IOException {
        boolean solution = role.equals("solution/");
        requireActive();
        // resetSession kills children and independently clears every writable mount. Do this even before the first build of a resubmitted draft.
        sandbox.resetSession(session);
        Map<String, byte[]> files = new LinkedHashMap<>();
        for (var file : draft.snapshot().files()) {
            if (file.path().startsWith(role)) {
                files.put(PythonTestHarness.ASSIGNMENT + "/" + file.path().substring(role.length()), file.content());
            }
            else if (file.path().startsWith("tests/")) {
                files.put(file.path().substring("tests/".length()), file.content());
            }
        }
        sandbox.replaceWorkspace(session, WorkspaceArchive.buildFilesTarStream(Map.of(), files, Set.of()));
        requireActive();
        var result = sandbox.exec(session, TIMEOUT, "sh", "-c", BUILD);
        if (result.timedOut()) {
            throw new SandboxUnavailableException("The Python build timed out");
        }
        requireActive();
        if (result.exitCode() != (solution ? 0 : 1)) {
            String expected = solution ? "The solution must compile and pass all tests." : "The starter must compile, collect the same tests and fail every test.";
            throw new IllegalArgumentException(expected + " Build output: " + diagnostic(result.combinedOutput()));
        }
        try (var tar = sandbox.copyOut(session, "/workspace/test-reports/results.xml")) {
            String report = WorkspaceArchive.readTar(tar, "").get("results.xml");
            return checkReport(report, draft.tests(), solution);
        }
    }

    static List<TestFailureEvidence> checkReport(String report, Set<String> expected, boolean solution) throws IOException {
        // LocalCI omits skipped cases and treats setup errors as failures. Neither is evidence of a test distinguishing the starter.
        if (report == null || report.isBlank() || report.contains("<skipped") || report.contains("<error")) {
            throw new IllegalArgumentException("Expected a complete pytest report without skips or collection/setup errors.");
        }
        List<TestCaseResult> passed = new ArrayList<>();
        List<TestCaseResult> failed = new ArrayList<>();
        JUnitXmlParser.processTestResultFile(report, 500, failed::add, passed::add);
        List<TestCaseResult> graded = solution ? passed : failed;
        List<TestCaseResult> unexpected = solution ? failed : passed;
        if (!unexpected.isEmpty()) {
            throw new IllegalArgumentException((solution ? "Solution failed " : "Starter already passes ") + unexpected.getFirst().name());
        }
        if (graded.isEmpty() || graded.size() != expected.size() || !graded.stream().map(TestCaseResult::name).collect(Collectors.toSet()).equals(expected)
                || graded.stream().anyMatch(test -> !"behavior.test_exercise".equals(test.testClass()))) {
            throw new IllegalArgumentException("The collected test names must match the statement exactly, without duplicates or parameterization.");
        }
        // A missing parameter, broken import or unexpected exception in every case would otherwise look like a useful starter.
        for (var test : failed) {
            String message = test.testMessages().getFirst();
            if (!message.startsWith("NotImplementedError") && !message.startsWith("AssertionError") && !message.startsWith("assert ")
                    && !message.startsWith("Failed: DID NOT RAISE")) {
                throw new IllegalArgumentException("Expected an assertion or an unfinished stub in " + test.name() + ". Got: " + diagnostic(message));
            }
        }
        return failed.stream().map(test -> new TestFailureEvidence(test.name(), diagnostic(String.join("\n", test.testMessages())))).toList();
    }

    private void requireActive() {
        if (stopped.getAsBoolean()) {
            throw new SandboxUnavailableException("Python verification stopped");
        }
    }

    private static String diagnostic(String output) {
        var assessment = SECRETS.assess("pytest/diagnostics", output.getBytes(StandardCharsets.UTF_8));
        if (!assessment.isSafe()) {
            return SECRETS.blockedObservation(assessment);
        }
        return output.substring(0, Math.min(2_000, output.length()));
    }
}
