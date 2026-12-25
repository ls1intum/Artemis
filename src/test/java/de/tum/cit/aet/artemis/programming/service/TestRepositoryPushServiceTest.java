package de.tum.cit.aet.artemis.programming.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.ZonedDateTime;

import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataAccessResourceFailureException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.localci.domain.BuildJob;
import de.tum.cit.aet.artemis.localci.service.ci.ContinuousIntegrationTriggerService;
import de.tum.cit.aet.artemis.localvc.service.BareGitRepositoryService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPush;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.Dispatch;
import de.tum.cit.aet.artemis.programming.domain.TestRepositoryPushBuild.TestPushBuildContext;
import de.tum.cit.aet.artemis.programming.domain.build.BuildStatus;
import de.tum.cit.aet.artemis.programming.dto.TestRepositoryPushPageDTO.BuildDTO;
import de.tum.cit.aet.artemis.programming.exception.ContinuousIntegrationException;
import de.tum.cit.aet.artemis.programming.repository.TestRepositoryPushBuildRepository;
import de.tum.cit.aet.artemis.programming.repository.TestRepositoryPushRepository;

class TestRepositoryPushServiceTest {

    private static final String SHA = "9".repeat(40);

    @Test
    void historyFailuresDoNotInterruptGradingOrRetryALink() {
        var pushes = mock(TestRepositoryPushRepository.class);
        var builds = mock(TestRepositoryPushBuildRepository.class);
        var history = new TestRepositoryPushService(pushes, builds, mock(BareGitRepositoryService.class));
        var push = new TestRepositoryPush(new ProgrammingExercise(), null, TestRepositoryPush.Origin.EDITOR, "main", null, SHA);
        var job = mock(BuildJob.class);
        var failure = new DataAccessResourceFailureException("history unavailable");
        when(pushes.save(push)).thenThrow(failure);
        when(pushes.getReferenceById(7L)).thenReturn(push);
        when(builds.save(any())).thenThrow(failure);
        doThrow(failure).when(builds).attachJob(1L, job);
        doThrow(failure).when(builds).setDispatch(1L, Dispatch.SUBMITTED);
        doThrow(failure).when(builds).recordCheckout(job, SHA);
        when(builds.findContext(2L, "job")).thenThrow(failure);

        assertThat(history.recordPush(push)).isNull();
        assertThat(history.request(new TestPushBuildContext(7, 3L), RepositoryType.SOLUTION, 0, SHA)).isNull();
        assertThatCode(() -> history.link(1L, job)).doesNotThrowAnyException();
        assertThatCode(() -> history.dispatched(1L, Dispatch.SUBMITTED)).doesNotThrowAnyException();
        assertThatCode(() -> history.recordCheckout(job, SHA)).doesNotThrowAnyException();
        assertThat(history.context(2L, "job")).isNull();
        verify(builds).attachJob(1L, job);
        verify(builds).setDispatch(1L, Dispatch.SUBMITTED);
        verify(builds).recordCheckout(job, SHA);
        verify(builds).findContext(2L, "job");
        verify(builds).save(any());
        verifyNoMoreInteractions(builds);
    }

    @Test
    void editorRequiresReachableCommitEvenWhenTheRemoteHasAdvanced(@TempDir Path path) throws Exception {
        var pushes = mock(TestRepositoryPushRepository.class);
        var repositories = mock(BareGitRepositoryService.class);
        var history = new TestRepositoryPushService(pushes, mock(TestRepositoryPushBuildRepository.class), repositories);
        var exercise = mock(ProgrammingExercise.class);
        var uri = new LocalVCRepositoryUri("https://artemis.tum.de/git/PROJECT/project-tests.git");
        when(exercise.getRepositoryURI(RepositoryType.TESTS)).thenReturn(uri);
        try (var git = Git.init().setDirectory(path.toFile()).setInitialBranch("main").call()) {
            String first = GitService.commit(git).setMessage("First").setAllowEmpty(true).call().name();
            String second = GitService.commit(git).setMessage("Second").setAllowEmpty(true).call().name();
            git.checkout().setCreateBranch(true).setName("unmerged").call();
            String rejected = GitService.commit(git).setMessage("Other branch").setAllowEmpty(true).call().name();
            when(repositories.getBareRepository(uri, "main", false)).thenAnswer(invocation -> new Repository(git.getRepository().getDirectory().getPath(), uri));
            when(pushes.save(any())).thenAnswer(invocation -> {
                TestRepositoryPush push = invocation.getArgument(0);
                push.setId(push.getNewSha().equals(first) ? 1L : 2L);
                return push;
            });
            var user = new User();
            doThrow(new IllegalStateException("Tests repository unavailable")).when(repositories).getBareRepository(uri, "missing", false);
            assertThat(history.recordWorkingCopyPush(exercise, user, TestRepositoryPush.Origin.EDITOR, "missing", second)).isNull();
            assertThat(history.recordWorkingCopyPush(exercise, user, TestRepositoryPush.Origin.EDITOR, "main", rejected)).isNull();
            assertThat(history.recordWorkingCopyPush(exercise, user, TestRepositoryPush.Origin.EDITOR, "main", SHA)).isNull();
            verifyNoMoreInteractions(pushes);
            assertThat(history.recordWorkingCopyPush(exercise, user, TestRepositoryPush.Origin.EDITOR, "main", first)).isEqualTo(1L);
            assertThat(history.recordWorkingCopyPush(exercise, user, TestRepositoryPush.Origin.EDITOR, "main", second)).isEqualTo(2L);
        }
    }

    @Test
    void conflictingSubmissionHidesOnlyTheResultOutcome() {
        var outcome = new BuildDTO(1, 2, RepositoryType.SOLUTION, ZonedDateTime.now(), Dispatch.SUBMITTED, BuildStatus.SUCCESSFUL, 0, SHA, SHA, true, true);
        assertThat(outcome.requestedTestsCommitHash()).isEqualTo(SHA);
        assertThat(outcome.checkedOutTestsCommitHash()).isEqualTo(SHA);
        assertThat(outcome.resultSuccessful()).isNull();
        assertThat(outcome.status()).isEqualTo(BuildStatus.SUCCESSFUL);
        assertThat(outcome.attributionConflict()).isTrue();
    }

    @Test
    void otherCiImplementationsKeepTheirOriginalTriggerAndRestriction() {
        var ci = mock(ContinuousIntegrationTriggerService.class, CALLS_REAL_METHODS);
        var participation = new SolutionProgrammingExerciseParticipation();
        var context = new TestPushBuildContext(1, 3L);

        ci.triggerTestBuild(participation, SHA, context, false);
        verify(ci).triggerBuild(participation, SHA, RepositoryType.TESTS);
        assertThatThrownBy(() -> ci.triggerTestBuild(participation, SHA, context, true)).isInstanceOf(ContinuousIntegrationException.class);
        verify(ci).triggerRestrictedBuild(participation, SHA, RepositoryType.TESTS);
    }
}
