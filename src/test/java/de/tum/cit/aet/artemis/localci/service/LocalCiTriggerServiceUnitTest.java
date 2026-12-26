package de.tum.cit.aet.artemis.localci.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.localci.exception.LocalCIException;
import de.tum.cit.aet.artemis.localci.service.ci.BulkTriggerThrottle;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseBuildConfig;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.Dispatch;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.TestPushBuildContext;
import de.tum.cit.aet.artemis.programming.service.TestRepositoryPushService;

/**
 * Unit tests for guards in {@link LocalCITriggerService} that do not need a Spring context.
 * <p>
 * The class name must not contain the upper case letters "IT" ("LocalCI" followed by "Trigger" does), because the Gradle
 * test task excludes every class matching {@code *IT*} as an integration test and would silently skip it.
 */
class LocalCiTriggerServiceUnitTest {

    private LocalCITriggerService service;

    @BeforeEach
    void setUp() {
        service = serviceWithBulkTriggerSettings(0, 0);
    }

    private static LocalCITriggerService serviceWithBulkTriggerSettings(int maxBuildSlotSharePercent, int maxWaitMinutes) {
        return new LocalCITriggerService(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, maxBuildSlotSharePercent,
                maxWaitMinutes);
    }

    @Test
    void testPushDistinguishesUnavailableCommitsFromFailedDispatch() {
        var git = mock(GitService.class);
        var history = mock(TestRepositoryPushService.class);
        var trigger = new LocalCITriggerService(null, null, null, null, git, null, null, null, null, null, null, null, null, null, history, null, null, 0, 0);
        var participation = mock(SolutionProgrammingExerciseParticipation.class);
        var context = new TestPushBuildContext(2L, 3L);
        when(history.request(context, RepositoryType.SOLUTION, 0, "abc", null)).thenReturn(7L, 8L);
        when(git.getLastCommitHash(participation.getVcsRepositoryUri())).thenReturn(null).thenThrow(new IllegalStateException("Repository unavailable"));

        trigger.triggerTestBuild(participation, "abc", context, false);
        verify(history).dispatched(7L, Dispatch.SKIPPED);

        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> trigger.triggerTestBuild(participation, "abc", context, false))
                .withMessage("Repository unavailable");
        verify(history).dispatched(8L, Dispatch.FAILED);
    }

    @Test
    void editorRequestKeepsTheResolvedTestsRevisionEvenWhenTheAssignmentIsMissing() {
        var git = mock(GitService.class);
        var history = mock(TestRepositoryPushService.class);
        var trigger = new LocalCITriggerService(null, null, null, null, git, null, null, null, null, null, null, null, null, null, history, null, null, 0, 0);
        var participation = mock(SolutionProgrammingExerciseParticipation.class);
        var exercise = mock(ProgrammingExercise.class);
        var tests = mock(LocalVCRepositoryUri.class);
        when(participation.getProgrammingExerciseElseThrow()).thenReturn(exercise);
        when(exercise.getVcsTestRepositoryUri()).thenReturn(tests);
        when(git.getLastCommitHash(tests)).thenReturn("resolved");
        var context = new TestPushBuildContext(2L, 3L);
        when(history.request(context, RepositoryType.SOLUTION, 0, "resolved", null)).thenReturn(7L);

        trigger.triggerTestBuild(participation, null, context, false);

        verify(git).getLastCommitHash(tests);
        verify(history).request(context, RepositoryType.SOLUTION, 0, "resolved", null);
        verify(history).dispatched(7L, Dispatch.SKIPPED);
    }

    @Test
    void getRepositoryInfoFailsIfTheRepositoryUriIsMissing() {
        var exercise = new ProgrammingExercise();
        exercise.setId(1L);
        var participation = new ProgrammingExerciseStudentParticipation();
        participation.setId(5L);
        participation.setProgrammingExercise(exercise);

        assertThatExceptionOfType(LocalCIException.class)
                .isThrownBy(() -> ReflectionTestUtils.invokeMethod(service, "getRepositoryInfo", participation, RepositoryType.USER, new ProgrammingExerciseBuildConfig()))
                .withMessageContaining("participation 5");
    }

    @Test
    void testCoursePenaltyIsAppliedOnlyForTestCourses() {
        var course = new Course();
        course.setTestCourse(true);

        Integer penalized = ReflectionTestUtils.invokeMethod(service, "addPenaltyIfTestCourse", course, 4);
        course.setTestCourse(false);
        Integer regular = ReflectionTestUtils.invokeMethod(service, "addPenaltyIfTestCourse", course, 4);

        assertThat(penalized).isGreaterThan(4);
        assertThat(regular).isEqualTo(4);
    }

    @Test
    void createBulkTriggerThrottle_withAShareOfZero_neverWaits() {
        // 0 is how an operator switches the wait off.
        assertThat(service.createBulkTriggerThrottle()).isSameAs(BulkTriggerThrottle.NONE);
    }

    @Test
    void createBulkTriggerThrottle_withAShare_createsAThrottleOfItsOwnForEveryRun() {
        service = serviceWithBulkTriggerSettings(80, 180);

        var first = service.createBulkTriggerThrottle();
        var second = service.createBulkTriggerThrottle();

        assertThat(first).isInstanceOf(LocalCIBulkTriggerThrottle.class).isNotSameAs(BulkTriggerThrottle.NONE);
        assertThat(second).as("a throttle remembers what its run already waited, so runs must not share one").isNotSameAs(first);
    }

    @Test
    void constructor_rejectsANegativeShareOfBuildSlots() {
        assertThatExceptionOfType(IllegalArgumentException.class).isThrownBy(() -> serviceWithBulkTriggerSettings(-1, 180)).withMessageContaining("max-build-slot-share-percent")
                .withMessageContaining("-1");
    }

    @Test
    void constructor_rejectsAShareOfBuildSlotsAboveOneHundredPercent() {
        assertThatExceptionOfType(IllegalArgumentException.class).isThrownBy(() -> serviceWithBulkTriggerSettings(101, 180)).withMessageContaining("max-build-slot-share-percent")
                .withMessageContaining("101");
    }

    @ParameterizedTest
    @ValueSource(ints = { 1, 100 })
    void createBulkTriggerThrottle_withTheLowestAndTheHighestShare_isAccepted(int sharePercent) {
        assertThat(serviceWithBulkTriggerSettings(sharePercent, 180).createBulkTriggerThrottle()).isInstanceOf(LocalCIBulkTriggerThrottle.class);
    }

    @Test
    void constructor_rejectsANegativeMaximumWait() {
        assertThatExceptionOfType(IllegalArgumentException.class).isThrownBy(() -> serviceWithBulkTriggerSettings(80, -1)).withMessageContaining("max-wait-minutes")
                .withMessageContaining("-1");
    }

    @Test
    void createBulkTriggerThrottle_withAMaximumWaitOfZero_isAccepted() {
        // 0 minutes is a valid way to say "never wait for room", unlike a negative number.
        assertThat(serviceWithBulkTriggerSettings(80, 0).createBulkTriggerThrottle()).isInstanceOf(LocalCIBulkTriggerThrottle.class);
    }
}
