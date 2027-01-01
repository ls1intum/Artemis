package de.tum.cit.aet.artemis.hyperion.service.exercisegeneration.orchestration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.hyperion.domain.ExerciseRefinementScope;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseRefinementPreviewDTO;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseRefinementPreviewDTO.ExerciseRefinementChangeDTO;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceFile;
import de.tum.cit.aet.artemis.hyperion.protocol.WorkspaceSnapshot;

class GenerationRefinementsTest {

    private final LocalDataProviderService data = new LocalDataProviderService();

    private final GenerationRefinements original = new GenerationRefinements(data, Duration.ofMinutes(5));

    private final GenerationRefinements receiving = new GenerationRefinements(data, Duration.ofMinutes(5));

    private static WorkspaceFile file(String path, String content) {
        return new WorkspaceFile(path, content.getBytes(StandardCharsets.UTF_8), false);
    }

    private static ExerciseRefinementPreviewDTO proposal(Instant expiresAt) {
        return new ExerciseRefinementPreviewDTO("job", "digest", ExerciseRefinementScope.STATEMENT, expiresAt, 3, 0,
                List.of(new ExerciseRefinementChangeDTO("problem-statement.md", "old", "new")));
    }

    @Test
    void crossNodeApprovalRequiresTheExactJobOwnerExerciseAndDigest() {
        var proposal = proposal(Instant.now().plusSeconds(10));
        assertThat(original.await(3, 7, proposal, () -> {
            assertThat(receiving.preview(3, 7, "job")).contains(proposal);
            assertThat(receiving.preview(3, 8, "job")).isEmpty();
            assertThat(receiving.preview(4, 7, "job")).isEmpty();
            assertThat(receiving.approve(3, 8, "job", "digest")).isFalse();
            assertThat(receiving.approve(3, 7, "previous", "digest")).isFalse();
            assertThat(receiving.approve(3, 7, "job", "wrong")).isFalse();
            assertThat(receiving.approve(3, 7, "job", "digest")).isTrue();
            assertThat(receiving.approve(3, 7, "job", "digest")).isFalse();
        }, () -> false)).isTrue();
        assertThat(receiving.preview(3, 7, "job")).isEmpty();
        assertThat(receiving.approve(3, 7, "job", "digest")).isFalse();
    }

    @Test
    void expirationCancellationAndAnnouncementFailureAllDiscardThePreview() {
        assertThat(original.await(3, 7, proposal(Instant.EPOCH), () -> assertThat(receiving.approve(3, 7, "job", "digest")).isFalse(), () -> false)).isFalse();
        var proposal = proposal(Instant.now().plusSeconds(10));
        assertThat(original.await(3, 7, proposal, () -> assertThat(receiving.approve(3, 7, "job", "digest")).isTrue(), () -> true)).isFalse();
        assertThat(receiving.preview(3, 7, "job")).isEmpty();
        assertThatThrownBy(() -> original.await(3, 7, proposal, () -> {
            throw new IllegalStateException("Disconnected");
        }, () -> false)).isInstanceOf(IllegalStateException.class);
        assertThat(receiving.preview(3, 7, "job")).isEmpty();
    }

    @Test
    void distinguishesEmptyFilesFromDeletionsAndIncludesTheGradingPlan() {
        var binary = new WorkspaceFile("tests/tool.jar", new byte[] { 0, 1, 2 }, false);
        var originalFiles = new WorkspaceSnapshot(List.of(file("tests/old", "old"), file("problem-statement.md", "before"), binary));
        var proposed = new WorkspaceSnapshot(
                List.of(file("tests/new", ""), file("problem-statement.md", "after"), binary, file("SPEC.md", "private"), file("test-plan.json", "{}")));
        assertThat(GenerationRefinements.compare(originalFiles, proposed, ExerciseRefinementScope.TESTS)).containsExactly(
                new ExerciseRefinementChangeDTO("problem-statement.md", "before", "after"), new ExerciseRefinementChangeDTO("test-plan.json", null, "{}"),
                new ExerciseRefinementChangeDTO("tests/new", null, ""), new ExerciseRefinementChangeDTO("tests/old", "old", null));
        assertThatThrownBy(() -> GenerationRefinements.compare(originalFiles, proposed, ExerciseRefinementScope.STATEMENT)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void doesNotHideAnUnrelatedSolutionChangeOrOfferAnIncompleteComparison() {
        var baseline = new WorkspaceSnapshot(List.of(file("solution/Task.java", "return 1;")));
        var changed = new WorkspaceSnapshot(List.of(file("solution/Task.java", "return 2;")));
        assertThat(GenerationRefinements.compare(baseline, changed, ExerciseRefinementScope.EXERCISE)).hasSize(1);
        assertThatThrownBy(() -> GenerationRefinements.compare(baseline, changed, ExerciseRefinementScope.TESTS)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GenerationRefinements.compare(baseline, baseline, ExerciseRefinementScope.EXERCISE)).isInstanceOf(IllegalArgumentException.class);
        var large = new WorkspaceSnapshot(List.of(file("solution/Task.java", "x".repeat(RetainedArtifacts.MAX_FILE_CHARS + 1))));
        assertThatThrownBy(() -> GenerationRefinements.compare(baseline, large, ExerciseRefinementScope.EXERCISE)).isInstanceOf(IllegalArgumentException.class);
    }
}
