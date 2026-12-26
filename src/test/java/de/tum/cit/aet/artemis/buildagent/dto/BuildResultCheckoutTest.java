package de.tum.cit.aet.artemis.buildagent.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class BuildResultCheckoutTest {

    private static final String TESTS = "a".repeat(40);

    @Test
    void distinguishesPinnedCheckoutsFromMatchingHintsAndSyntheticResults() {
        var executed = new BuildResult("main", null, TESTS, false, null, List.of(), null, null, false, 1);
        assertThat(executed.checkedOutTestsCommitHash(job("tests.git", TESTS))).isEqualTo(TESTS);
        assertThat(executed.checkedOutTestsCommitHash(job(null, TESTS))).isNull();
        assertThat(executed.checkedOutTestsCommitHash(job("tests.git", null))).isNull();
        assertThat(executed.checkedOutTestsCommitHash(job("tests.git", "b".repeat(40)))).isNull();
        var failed = new BuildResult("main", null, TESTS, List.of(), false);
        assertThat(failed.checkedOutTestsCommitHash(job("tests.git", TESTS))).isNull();
    }

    private BuildJobQueueItem job(String testsUri, String revision) {
        var repositories = new RepositoryInfo("slug", null, null, "assignment.git", testsUri, null, null, null);
        var config = new BuildConfig(null, "image", null, null, revision, null, null, null, false, false, null, 0, null, null, null, null);
        return new BuildJobQueueItem("job", "plan", new BuildAgentDTO(null, null, null), 1, 2, 3, 0, 0, null, repositories, new JobTimingInfo(null, null, null, null, 0), config,
                null);
    }
}
