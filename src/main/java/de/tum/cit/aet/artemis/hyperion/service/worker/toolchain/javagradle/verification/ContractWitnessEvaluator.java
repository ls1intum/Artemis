package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.tum.cit.aet.artemis.aiworker.api.InteractiveSandbox;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.GenerationInput;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.critic.ContractWitness;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification.DifferentialVerifier.VerificationInfrastructureException;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.GenerationWorkspace;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.WorkspaceArchive;

/** Checks instructor examples and model-authored contract witnesses against pristine reference and starter builds. */
final class ContractWitnessEvaluator {

    private static final Logger log = LoggerFactory.getLogger(ContractWitnessEvaluator.class);

    private ContractWitnessEvaluator() {
    }

    static VerificationResult checkInstructorExamples(GenerationInput exercise, VerificationResult result, Function<List<ContractWitness>, List<ContractWitnessOutcome>> evaluate) {
        if (!result.mechanicallyVerified() || exercise.examples().isEmpty()) {
            return result;
        }
        List<String> failures = new ArrayList<>();
        List<ContractWitness> examples = instructorWitnesses(exercise);
        var results = evaluate.apply(examples);
        for (var example : examples) {
            var disposition = results.stream().filter(outcome -> example.equals(outcome.witness())).map(ContractWitnessOutcome::disposition).findFirst()
                    .orElse(ContractWitnessOutcome.Disposition.INCONCLUSIVE);
            if (disposition != ContractWitnessOutcome.Disposition.EXAMPLE_PASSED) {
                String issue = disposition == ContractWitnessOutcome.Disposition.REFERENCE_TEST_FAILED ? "did not match the solution" : "could not run on the solution";
                failures.add("Instructor example " + example.exampleQuote() + " " + issue + ". Preserve the expected result and check the API and implementation.");
            }
        }
        boolean passed = failures.isEmpty();
        return new VerificationResult(passed, passed, result.templateFailed(), result.testCount(), failures, result.templateFailureEvidence(), passed ? examples.size() : 0);
    }

    // Only the validated class and method, numeric arguments and scalar result enter the temporary Ares probe.
    static List<ContractWitness> instructorWitnesses(GenerationInput exercise) {
        List<ContractWitness> witnesses = new ArrayList<>();
        for (var example : exercise.examples()) {
            String name = "instructorExample" + (witnesses.size() + 1);
            String call = exercise.packageName() + "." + example.input();
            String code = "@Test void " + name + "() { assertEquals(" + example.expected() + ", " + call + "); }";
            witnesses.add(new ContractWitness("Instructor example", name, code, "Wrong return value", example.input() + " => " + example.expected()));
        }
        return witnesses;
    }

    static List<ContractWitnessOutcome> evaluate(InteractiveSandbox sandbox, String sessionId, Long exerciseId, Map<String, String> producedTestsFiles,
            List<ContractWitness> candidates, Runnable restoreCandidate, boolean batch, IntFunction<BuildSummary> solutionBuild, IntFunction<BuildSummary> templateBuild) {
        if (candidates.isEmpty()) {
            return List.of();
        }
        if (producedTestsFiles.isEmpty()) {
            return inconclusive(candidates, "No executable Java test host was available.");
        }
        Set<String> duplicateNames = candidates.stream().collect(Collectors.groupingBy(ContractWitness::testName, Collectors.counting())).entrySet().stream()
                .filter(entry -> entry.getValue() > 1).map(Map.Entry::getKey).collect(Collectors.toSet());
        List<ContractWitnessOutcome> outcomes = new ArrayList<>();
        List<ContractWitness> runnable = new ArrayList<>();
        for (ContractWitness candidate : candidates) {
            if (duplicateNames.contains(candidate.testName())) {
                outcomes.add(new ContractWitnessOutcome(candidate, ContractWitnessOutcome.Disposition.INCONCLUSIVE, "The witness test name collides with another proposal."));
            }
            else {
                runnable.add(candidate);
            }
        }
        if (runnable.isEmpty()) {
            return List.copyOf(outcomes);
        }
        Optional<Map.Entry<String, String>> host = ContractWitnessProbe.host(producedTestsFiles);
        if (host.isEmpty()) {
            outcomes.addAll(inconclusive(runnable, "No assertion-based test source could host the witness probe."));
            return List.copyOf(outcomes);
        }
        String probePath = ContractWitnessProbe.probePath(host.get().getKey(), producedTestsFiles.keySet());
        if (probePath == null) {
            outcomes.addAll(inconclusive(runnable, "The contract-witness probe path was unavailable."));
            return List.copyOf(outcomes);
        }
        Map<ContractWitness, ContractWitness> executions = new LinkedHashMap<>();
        for (ContractWitness candidate : runnable) {
            try {
                executions.put(candidate, ContractWitnessProbe.forExecution(candidate, producedTestsFiles));
            }
            catch (IllegalArgumentException invalidWitness) {
                outcomes.add(new ContractWitnessOutcome(candidate, ContractWitnessOutcome.Disposition.INCONCLUSIVE, invalidWitness.getMessage()));
            }
        }
        try {
            // Only the warm runner gives each probe an independent compiler output and class loader within a single call.
            boolean distinctNames = executions.values().stream().map(ContractWitness::testName).distinct().count() == executions.size();
            int size = batch && distinctNames && producedTestsFiles.keySet().stream().noneMatch(path -> path.startsWith(probePath + ".")) ? runnable.size() : 1;
            var valid = List.copyOf(executions.keySet());
            for (int start = 0; start < valid.size(); start += size) {
                var group = valid.subList(start, Math.min(start + size, valid.size()));
                var probes = group.stream().map(executions::get).toList();
                restoreCandidate.run();
                install(sandbox, sessionId, producedTestsFiles, probePath, host.get().getValue(), probes);
                BuildSummary solution = solutionBuild.apply(group.size());
                List<ContractWitness> passed = new ArrayList<>();
                for (ContractWitness candidate : group) {
                    var execution = executions.get(candidate);
                    if (solution.timedOut() || !ContractWitnessProbe.executed(execution, solution.testNames())) {
                        outcomes.add(new ContractWitnessOutcome(candidate, ContractWitnessOutcome.Disposition.INCONCLUSIVE, solution.buildDiagnostic()));
                    }
                    else if (ContractWitnessProbe.failed(execution, solution.testFailedNames())) {
                        outcomes.add(outcome(candidate, execution, ContractWitnessOutcome.Disposition.REFERENCE_TEST_FAILED, solution));
                    }
                    else if ((solution.exitCode() == 0 && solution.failures() == 0) || (group.size() > 1 && solution.exitCode() == 1)) {
                        if (candidate.exampleQuote() != null) {
                            outcomes.add(new ContractWitnessOutcome(candidate, ContractWitnessOutcome.Disposition.EXAMPLE_PASSED, ""));
                        }
                        else {
                            passed.add(candidate);
                        }
                    }
                    else {
                        outcomes.add(new ContractWitnessOutcome(candidate, ContractWitnessOutcome.Disposition.INCONCLUSIVE, solution.buildDiagnostic()));
                    }
                }
                if (passed.isEmpty()) {
                    continue;
                }
                restoreCandidate.run();
                install(sandbox, sessionId, producedTestsFiles, probePath, host.get().getValue(), passed.stream().map(executions::get).toList());
                BuildSummary template = templateBuild.apply(passed.size());
                for (ContractWitness candidate : passed) {
                    var execution = executions.get(candidate);
                    if (template.timedOut() || !ContractWitnessProbe.executed(execution, template.testNames())) {
                        outcomes.add(new ContractWitnessOutcome(candidate, ContractWitnessOutcome.Disposition.INCONCLUSIVE, template.buildDiagnostic()));
                    }
                    else if (ContractWitnessProbe.failed(execution, template.testFailedNames())) {
                        outcomes.add(outcome(candidate, execution, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_FAILED, template));
                    }
                    else {
                        outcomes.add(new ContractWitnessOutcome(candidate, ContractWitnessOutcome.Disposition.REFERENCE_PASSED_STARTER_NOT_FAILED, ""));
                    }
                }
            }
            Map<ContractWitnessOutcome.Disposition, Long> counts = outcomes.stream().collect(Collectors.groupingBy(ContractWitnessOutcome::disposition, Collectors.counting()));
            log.info("Contract-witness probe for exercise {}: {} proposal outcomes {}", exerciseId, outcomes.size(), counts);
        }
        catch (RuntimeException exception) {
            VerificationInfrastructureException failure = exception instanceof VerificationInfrastructureException infrastructure ? infrastructure
                    : new VerificationInfrastructureException("The contract-witness probe could not restore the verified candidate", exception);
            try {
                restoreCandidate.run();
            }
            catch (RuntimeException restoreFailure) {
                failure.addSuppressed(restoreFailure);
            }
            throw failure;
        }
        try {
            restoreCandidate.run();
        }
        catch (RuntimeException exception) {
            throw new VerificationInfrastructureException("The contract-witness probe could not restore the verified candidate", exception);
        }
        return List.copyOf(outcomes);
    }

    private static void install(InteractiveSandbox sandbox, String sessionId, Map<String, String> tests, String path, String host, List<ContractWitness> probes) {
        var sources = probes.stream().map(probe -> ContractWitnessProbe.buildProbeSource(host, List.of(probe))).toList();
        var overlay = ContractWitnessProbe.workspaceOverlay(tests, path, sources);
        sandbox.copyIn(sessionId, GenerationWorkspace.WORKSPACE, WorkspaceArchive.buildWorkspaceTarStream(overlay, Map.of()));
    }

    static List<ContractWitnessOutcome> inconclusive(List<ContractWitness> candidates, String diagnostic) {
        return candidates.stream().map(candidate -> new ContractWitnessOutcome(candidate, ContractWitnessOutcome.Disposition.INCONCLUSIVE, diagnostic)).toList();
    }

    private static ContractWitnessOutcome outcome(ContractWitness candidate, ContractWitness execution, ContractWitnessOutcome.Disposition disposition, BuildSummary summary) {
        return new ContractWitnessOutcome(candidate, disposition, ContractWitnessProbe.failureDiagnostic(execution, summary));
    }
}
