package de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.verification;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.RepositoryRole;

class GradleFeedbackTest {

    private final GradleFeedback feedback = new GradleFeedback("job");

    private final List<String> commands = new ArrayList<>();

    private int restores;

    private static final BuildSummary PASS = new BuildSummary(1, 0, 0, false, List.of("boundary"), List.of(), List.of(), "");

    private static final BuildSummary FAIL = new BuildSummary(1, 1, 1, false, List.of("boundary"), List.of("boundary"), List.of(), "");

    @Test
    void stoppedWorkerLeavesTheSessionAvailableForOrdinaryBuilds() {
        var stopped = new BuildSummary(0, 0, 3, false, List.of(), List.of(), List.of(), "worker stopped");
        assertThat(feedback.execute(RepositoryRole.SOLUTION, "all", _ -> stopped)).isSameAs(stopped);
        assertThat(feedback.activeFor("job")).isFalse();
    }

    @Test
    void reuseResultsOnlyForTheUnchangedSide() {
        var original = sources("correct", "starter", "test", "policy");
        checkBoth(original);
        checkBoth(original);
        assertThat(restores).isEqualTo(2);
        checkBoth(sources("changed", "starter", "test", "policy"));
        checkBoth(sources("changed", "changed", "test", "policy"));
        assertThat(commands).containsExactly("solution all", "template all", "solution all", "template all");
    }

    @Test
    void testAndPolicyChangesRunBothSidesWithoutRebuildingUnchangedAssignments() {
        checkBoth(sources("correct", "starter", "test", "policy"));
        commands.clear();
        checkBoth(sources("correct", "starter", "edited", "policy"));
        checkBoth(sources("correct", "starter", "edited", "changed"));
        assertThat(commands).containsExactly("solution tests", "template tests", "solution tests", "template tests");
    }

    @Test
    void shellAccessDiscardsBothResultsAndCacheIsLocalToOneSession() {
        var original = sources("correct", "starter", "test", "policy");
        checkBoth(original);
        commands.clear();
        feedback.invalidate();
        checkBoth(original);
        assertThat(commands).containsExactly("solution all", "template all");
        assertThat(feedback.activeFor("job")).isTrue();
        assertThat(feedback.activeFor("another")).isFalse();
    }

    @Test
    void incompleteBuildCannotReuseAnOlderResultOrItsCompiledClasses() {
        var original = sources("correct", "starter", "test", "policy");
        var broken = sources("broken", "starter", "test", "policy");
        feedback.check(RepositoryRole.SOLUTION, original, _ -> PASS, () -> restores++);
        feedback.check(RepositoryRole.SOLUTION, broken, _ -> BuildSummary.STOPPED, () -> restores++);
        feedback.check(RepositoryRole.SOLUTION, broken, _ -> BuildSummary.STOPPED, () -> restores++);
        assertThat(feedback.check(RepositoryRole.SOLUTION, original, command -> record(command, FAIL), () -> restores++)).isSameAs(FAIL);
        assertThat(commands).containsExactly("solution all");
    }

    private void checkBoth(JavaSourceSnapshot sources) {
        assertThat(feedback.check(RepositoryRole.SOLUTION, sources, command -> record(command, PASS), () -> restores++)).isSameAs(PASS);
        assertThat(feedback.check(RepositoryRole.TEMPLATE, sources, command -> record(command, FAIL), () -> restores++)).isSameAs(FAIL);
    }

    private BuildSummary record(String command, BuildSummary result) {
        commands.add(command.substring(command.indexOf(".sh ") + 4));
        return result;
    }

    private static JavaSourceSnapshot sources(String solution, String template, String test, String policy) {
        return new JavaSourceSnapshot(Map.of("test/ExampleTest.java", test, "SecurityPolicy.yaml", policy), Map.of("src/Example.java", template),
                Map.of("src/Example.java", solution), Map.of());
    }
}
