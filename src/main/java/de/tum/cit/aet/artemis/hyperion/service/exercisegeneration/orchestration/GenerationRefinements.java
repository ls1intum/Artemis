package de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration;

import java.io.Serializable;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;

import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.hyperion.domain.ExerciseRefinementScope;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseRefinementPreviewDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseRefinementPreviewDTO.ExerciseRefinementChangeDTO;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;
import de.tum.cit.aet.artemis.hyperion.runtime.workspace.BinaryContent;

/** One verified proposal per job. The original task owns the candidate and is the only code that can save it. */
final class GenerationRefinements {

    private record Pending(long exerciseId, long ownerId, ExerciseRefinementPreviewDTO preview) implements Serializable {
    }

    private final DistributedMap<String, Pending> previews;

    private final DistributedMap<String, String> approvals;

    GenerationRefinements(DistributedDataProvider provider, Duration ttl) {
        previews = provider.getExpiringMap("hyperion.refinement.previews", ttl);
        approvals = provider.getExpiringMap("hyperion.refinement.approvals", ttl);
    }

    Optional<ExerciseRefinementPreviewDTO> preview(long exerciseId, long ownerId, String jobId) {
        var pending = previews.get(jobId);
        if (pending == null || pending.exerciseId() != exerciseId || pending.ownerId() != ownerId || !Instant.now().isBefore(pending.preview().expiresAt())) {
            return Optional.empty();
        }
        return Optional.of(pending.preview());
    }

    boolean approve(long exerciseId, long ownerId, String jobId, String digest) {
        return preview(exerciseId, ownerId, jobId).filter(proposal -> proposal.digest().equals(digest)).filter(proposal -> approvals.putIfAbsent(jobId, digest) == null)
                .isPresent();
    }

    // The sandbox has already been released. Only the original cancellable job remains until its existing deadline.
    boolean await(long exerciseId, long ownerId, ExerciseRefinementPreviewDTO preview, Runnable announce, BooleanSupplier stopped) {
        String jobId = preview.jobId();
        previews.put(jobId, new Pending(exerciseId, ownerId, preview));
        try {
            announce.run();
            // An approval received just before expiry can be read on the next poll. Cancellation still wins.
            while (!stopped.getAsBoolean()) {
                if (preview.digest().equals(approvals.get(jobId))) {
                    return true;
                }
                if (!Instant.now().isBefore(preview.expiresAt())) {
                    return false;
                }
                Thread.sleep(Duration.ofSeconds(1));
            }
            return false;
        }
        catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
        finally {
            previews.remove(jobId);
            approvals.remove(jobId);
        }
    }

    static List<ExerciseRefinementChangeDTO> compare(WorkspaceSnapshot original, WorkspaceSnapshot candidate, ExerciseRefinementScope scope) {
        var baseline = visibleFiles(original);
        var revision = visibleFiles(candidate);
        var paths = new TreeSet<>(baseline.keySet());
        paths.addAll(revision.keySet());
        List<ExerciseRefinementChangeDTO> changes = new ArrayList<>();
        long size = 0;
        for (String path : paths) {
            String before = baseline.get(path);
            String after = revision.get(path);
            if (Objects.equals(before, after)) {
                continue;
            }
            if (!permitted(scope, path) || !canDisplay(path, before) || !canDisplay(path, after)) {
                throw new IllegalArgumentException("The draft contains changes outside the selected scope or files that cannot be shown safely.");
            }
            size += (before == null ? 0 : before.length()) + (after == null ? 0 : after.length());
            if (changes.size() >= RetainedArtifacts.MAX_FILES || size > RetainedArtifacts.MAX_TOTAL_CHARS) {
                throw new IllegalArgumentException("The changes are too large to preview safely.");
            }
            changes.add(new ExerciseRefinementChangeDTO(path, before, after));
        }
        if (changes.isEmpty()) {
            throw new IllegalArgumentException("The verified draft contains no changes.");
        }
        return List.copyOf(changes);
    }

    private static boolean canDisplay(String path, String content) {
        return content == null || content.length() <= RetainedArtifacts.MAX_FILE_CHARS && RetainedArtifacts.isSafe(path, content);
    }

    private static boolean permitted(ExerciseRefinementScope scope, String path) {
        return switch (scope) {
            case STATEMENT -> path.equals("problem-statement.md");
            case TESTS -> path.startsWith("tests/") || path.equals("test-plan.json") || path.equals("problem-statement.md");
            case EXERCISE -> true;
        };
    }

    private static Map<String, String> visibleFiles(WorkspaceSnapshot snapshot) {
        Map<String, String> result = new HashMap<>();
        for (var file : snapshot.files()) {
            // SPEC.md is internal design context. The outcome already enforces byte-identical binary scaffolding.
            if (!file.path().equals("SPEC.md") && !BinaryContent.isBinary(file.content())) {
                result.put(file.path(), GenerationOutcome.text(file));
            }
        }
        return result;
    }
}
