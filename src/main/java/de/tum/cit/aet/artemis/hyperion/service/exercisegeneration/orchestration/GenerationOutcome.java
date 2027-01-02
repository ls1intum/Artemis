package de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.hyperion.domain.ExerciseRefinementScope;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseGenerationEventDTO.TerminationReason;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseRefinementPreviewDTO;
import de.tum.cit.aet.artemis.hyperion.protocol.GenerationOutput;
import de.tum.cit.aet.artemis.hyperion.protocol.SpecFidelityReport;
import de.tum.cit.aet.artemis.hyperion.protocol.VerificationResult;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.runtime.agent.AgentLoopResult;
import de.tum.cit.aet.artemis.hyperion.runtime.workspace.BinaryContent;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.persistence.GenerationGrading;
import de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.worker.GenerationSeedService.Seed;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;

/** Frozen worker output adapted to core persistence. It never contains a live sandbox or an executable callback. */
public final class GenerationOutcome {

    private final Seed seed;

    private final AgentLoopResult loopResult;

    @Nullable
    private final GenerationOutput output;

    private final Map<RepositoryType, Map<String, String>> files;

    private final Map<String, String> documents;

    /** @return whether the structured worker revised an existing exercise with an instructor-selected scope */
    public boolean isStructuredRevision() {
        return seed.gradingContext().revision() != null;
    }

    private GenerationOutcome(AgentLoopResult.Status status, @Nullable GenerationOutput output, Seed seed, String message) {
        this.seed = seed;
        this.output = output;
        this.loopResult = AgentLoopResult.outsideSession(status, message);
        Map<RepositoryType, Map<String, String>> repositories = new EnumMap<>(RepositoryType.class);
        Map<String, String> rootFiles = new HashMap<>();
        Map<String, WorkspaceFile> original = seed.snapshot().files().stream().collect(Collectors.toMap(WorkspaceFile::path, file -> file));
        if (output != null) {
            Map<String, WorkspaceFile> produced = output.candidate().files().stream().collect(Collectors.toMap(WorkspaceFile::path, file -> file));
            var revision = seed.gradingContext().revision();
            if (revision != null && output.verification().mechanicallyVerified() && (!original.keySet().equals(produced.keySet())
                    || original.values().stream().anyMatch(file -> !revision.permits(file.path()) && !file.equals(produced.get(file.path()))))) {
                throw new IllegalArgumentException("The revision changed the file layout or a protected file.");
            }
            // Unverified diagnostic snapshots contain only changed repositories; verified candidates must include every repository.
            Set<String> capturedRoots = produced.keySet().stream().map(path -> path.split("/", 2)[0]).collect(Collectors.toSet());
            for (WorkspaceFile seedFile : seed.snapshot().files()) {
                boolean captured = output.verification().mechanicallyVerified() || capturedRoots.contains(seedFile.path().split("/", 2)[0]);
                if (captured && BinaryContent.isBinary(seedFile.content()) && !seedFile.equals(produced.get(seedFile.path()))) {
                    throw new IllegalArgumentException("Generated output omitted or changed canonical binary scaffolding");
                }
            }
            for (WorkspaceFile file : output.candidate().files()) {
                WorkspaceFile previous = original.get(file.path());
                if (BinaryContent.isBinary(file.content())) {
                    if (!file.equals(previous)) {
                        throw new IllegalArgumentException("Generated binaries cannot replace the canonical seed");
                    }
                    continue;
                }
                if (file.executable() != (previous != null && previous.executable())) {
                    throw new IllegalArgumentException("Generated output changed a repository executable mode");
                }
                int slash = file.path().indexOf('/');
                if (slash < 0) {
                    if (!Set.of("problem-statement.md", "SPEC.md", "test-plan.json").contains(file.path())) {
                        throw new IllegalArgumentException("Unexpected generated document");
                    }
                    rootFiles.put(file.path(), text(file));
                }
                else {
                    RepositoryType role = switch (file.path().substring(0, slash)) {
                        case "template" -> RepositoryType.TEMPLATE;
                        case "solution" -> RepositoryType.SOLUTION;
                        case "tests" -> RepositoryType.TESTS;
                        default -> throw new IllegalArgumentException("Unexpected generated repository");
                    };
                    repositories.computeIfAbsent(role, ignored -> new HashMap<>()).put(file.path().substring(slash + 1), text(file));
                }
            }
        }
        this.files = repositories.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> Map.copyOf(entry.getValue())));
        this.documents = Map.copyOf(rootFiles);
    }

    ExerciseRefinementPreviewDTO preview(String jobId, ExerciseRefinementScope scope, java.time.Instant deadline) {
        if (!isMechanicallyVerified() || output == null) {
            throw new IllegalArgumentException("Only a verified revision can be previewed.");
        }
        var changes = GenerationRefinements.compare(seed.snapshot(), output.candidate(), scope);
        return new ExerciseRefinementPreviewDTO(jobId, output.verifiedDigest(), scope, deadline, verification().testCount(), specFidelityReport().findings().size(), changes);
    }

    static String text(WorkspaceFile file) {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(file.content())).toString();
        }
        catch (CharacterCodingException failure) {
            throw new IllegalArgumentException("Generated text is not valid UTF-8", failure);
        }
    }

    static GenerationOutcome received(GenerationOutput output, Seed seed, boolean cancelled) {
        return new GenerationOutcome(cancelled ? AgentLoopResult.Status.CANCELLED : AgentLoopResult.Status.COMPLETED, output, seed, output.verification().report());
    }

    static GenerationOutcome stopped(Seed seed, boolean cancelled, String message) {
        return new GenerationOutcome(cancelled ? AgentLoopResult.Status.CANCELLED : AgentLoopResult.Status.ERROR, null, seed, message);
    }

    @Nullable
    public TerminationReason terminationReason() {
        return output == null ? TerminationReason.RUN_FAILED : TerminationReason.valueOf(output.terminationReason());
    }

    /**
     * The worker's review, with every finding location the saved candidate cannot resolve removed. Review threads anchor at a location only when its file exists in the frozen
     * candidate and spans its lines; any other finding falls back to the problem statement instead of being dropped by the review-thread service.
     *
     * @return the review whose locations all point into the candidate
     */
    public SpecFidelityReport specFidelityReport() {
        if (output == null) {
            return SpecFidelityReport.empty();
        }
        return new SpecFidelityReport(output.review().findings().stream().map(finding -> finding.location() == null || resolves(finding.location()) ? finding
                : new SpecFidelityReport.Finding(finding.kind(), finding.requirement(), finding.detail())).toList());
    }

    private boolean resolves(SpecFidelityReport.Location location) {
        RepositoryType role = switch (location.repository()) {
            case TEMPLATE -> RepositoryType.TEMPLATE;
            case SOLUTION -> RepositoryType.SOLUTION;
            case TESTS -> RepositoryType.TESTS;
        };
        String content = producedFiles(role).get(location.path());
        return content != null && location.endLine() <= Math.max(1, content.lines().count());
    }

    public boolean isMechanicallyVerified() {
        return output != null && output.verification().mechanicallyVerified();
    }

    public AgentLoopResult loopResult() {
        return loopResult;
    }

    public boolean hasCapturedArtifacts() {
        return !files.isEmpty() || !documents.isEmpty();
    }

    @Nullable
    public VerificationResult verification() {
        return output == null ? null : output.verification();
    }

    public String errorMessage() {
        return loopResult.finalMessage();
    }

    /**
     * Returns every frozen repository path, including canonical binaries excluded from text writes.
     *
     * @param role repository to inspect
     * @return complete candidate paths relative to that repository
     */
    public Set<String> candidatePaths(RepositoryType role) {
        if (output == null) {
            return Set.of();
        }
        String prefix = switch (role) {
            case TEMPLATE -> "template/";
            case SOLUTION -> "solution/";
            case TESTS -> "tests/";
            default -> throw new IllegalArgumentException("Unexpected generated repository");
        };
        return output.candidate().files().stream().map(WorkspaceFile::path).filter(path -> path.startsWith(prefix)).map(path -> path.substring(prefix.length()))
                .collect(Collectors.toUnmodifiableSet());
    }

    public Map<String, String> producedFiles(RepositoryType role) {
        return files.getOrDefault(role, Map.of());
    }

    public Map<RepositoryType, Map<String, String>> capturedProducedFiles() {
        return files;
    }

    public Map<RepositoryType, String> seedRepositoryHeads() {
        return seed.heads();
    }

    /** @return original grading for the conflict check before a revision applies its test plan */
    public GenerationGrading.Snapshot seedGrading() {
        return seed.grading();
    }

    @Nullable
    public String specDocument() {
        return documents.get("SPEC.md");
    }

    @Nullable
    public String testPlanJson() {
        return documents.get("test-plan.json");
    }

    public String producedProblemStatement() {
        return documents.getOrDefault("problem-statement.md", "");
    }

}
