package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import de.tum.cit.aet.artemis.aiworker.api.InteractiveSandbox;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.GenerationResources;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.RepositoryRole;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.DifferentialVerifier.VerificationInfrastructureException;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.SandboxBuildCommands;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.WorkspaceArchive;

/** One generation's advisory results. Neither the compiler nor the generated tests run in the worker JVM. */
final class GradleFeedback {

    private static final String COMMAND = "bash /tmp/hyperion-feedback/feedback.sh ";

    private final String sessionId;

    private final Map<RepositoryRole, Check> checks = new EnumMap<>(RepositoryRole.class);

    private boolean stopped;

    private record Check(Map<String, String> tests, Map<String, String> assignment, BuildSummary result) {
    }

    GradleFeedback(String sessionId) {
        this.sessionId = sessionId;
    }

    void start(InteractiveSandbox sandbox) {
        var resources = new GenerationResources();
        Map<String, String> files = new LinkedHashMap<>();
        try {
            for (String file : List.of("JavaFeedback.java", "feedback.gradle", "feedback.sh")) {
                var resource = resources.getResource(Path.of("templates/hyperion/java/feedback", file));
                files.put("hyperion-feedback/" + file, resource.getContentAsString(StandardCharsets.UTF_8));
            }
        }
        catch (IOException e) {
            throw new VerificationInfrastructureException("Could not load the Java feedback tools", e);
        }
        files.put("hyperion-feedback/isolate.sh", SandboxBuildCommands.isolateTestSources());
        sandbox.copyIn(sessionId, "/tmp", WorkspaceArchive.buildWorkspaceTarStream(files, Map.of()));
        var start = sandbox.exec(sessionId, Duration.ofMinutes(1), "sh", "-c", COMMAND + "start");
        if (!start.isSuccess()) {
            throw new VerificationInfrastructureException("Could not prepare Java feedback: " + DifferentialVerifier.boundedReadinessDiagnostic(start.combinedOutput()), null);
        }
    }

    boolean activeFor(String session) {
        return !stopped && sessionId.equals(session);
    }

    void invalidate() {
        checks.clear();
    }

    BuildSummary check(RepositoryRole role, JavaSourceSnapshot sources, Function<String, BuildSummary> build, Runnable restoreSources) {
        Map<String, String> assignment = role == RepositoryRole.SOLUTION ? sources.solutionFiles() : sources.templateFiles();
        Check last = checks.get(role);
        boolean sameAssignment = last != null && last.assignment().equals(assignment);
        if (sameAssignment && last.tests().equals(sources.testsFiles())) {
            return last.result();
        }
        BuildSummary result;
        try {
            result = execute(role, sameAssignment ? "tests" : "all", build);
        }
        finally {
            restoreSources.run();
        }
        if (result.tests() > 0 && !result.timedOut() && result.exitCode() == (result.failures() == 0 ? 0 : 1)) {
            checks.put(role, new Check(sources.testsFiles(), assignment, result));
        }
        return result;
    }

    // Probes overlay temporary files outside the editor. Always compile them and invalidate the affected side before a repair can reuse it.
    BuildSummary execute(RepositoryRole role, String change, Function<String, BuildSummary> build) {
        checks.remove(role);
        String command = COMMAND + (role == RepositoryRole.SOLUTION ? "solution" : "template") + " " + change;
        BuildSummary result = build.apply(command);
        if (result.exitCode() == 3) {
            // Only the feedback process stopped. Subsequent checks can still use Gradle in this sandbox.
            stopped = true;
        }
        return result;
    }
}
