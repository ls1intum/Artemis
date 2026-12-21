package de.tum.cit.aet.artemis.localvc.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.programming.domain.AuthenticationMechanism;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseParticipationService;

/**
 * A build agent clones the tests repository for every build. The participation lookup answers the solution participation for that repository, so the clone must not be
 * written through it: the log would show every build as a clone of the solution repository.
 */
class BuildAgentAccessLogAttributionTest {

    private static final String BASE_URI = "http://localhost:8000";

    private static final String AGENT_NAME = "artemis-build-agent-1";

    private static final String BUILD_JOB_ID = "job-1";

    private static final String IP_ADDRESS = "10.0.0.5";

    private static final long EXERCISE_ID = 42L;

    private static final String COMMIT_HASH = "0123456789abcdef0123456789abcdef01234567";

    private LocalVCBuildAgentAuthenticationService service;

    private VcsAccessLogService vcsAccessLogService;

    private ProgrammingExerciseParticipationService participationService;

    private LocalVCRepositoryResolverService repositoryResolver;

    @BeforeEach
    void setUp() {
        vcsAccessLogService = mock(VcsAccessLogService.class);
        participationService = mock(ProgrammingExerciseParticipationService.class);
        repositoryResolver = mock(LocalVCRepositoryResolverService.class);
        var exerciseRepository = mock(ProgrammingExerciseRepository.class);
        var exercise = new ProgrammingExercise();
        exercise.setId(EXERCISE_ID);
        when(exerciseRepository.findOneByProjectKeyOrThrow(anyString(), eq(false))).thenReturn(exercise);
        when(repositoryResolver.getCommitHash(any())).thenReturn(COMMIT_HASH);
        service = new LocalVCBuildAgentAuthenticationService(Optional.empty(), Optional.empty(), Optional.empty(), null, null, repositoryResolver, Optional.of(vcsAccessLogService),
                participationService, exerciseRepository);
    }

    private static LocalVCRepositoryUri repositoryUriOf(String path) {
        return new LocalVCRepositoryUri(URI.create(BASE_URI), Path.of(path));
    }

    @Test
    void shouldLogTheTestsRepositoryCloneAgainstTheExerciseAndNotTheSolution() {
        var testsUri = repositoryUriOf("/git/TESTEXERCISE/testexercise-tests.git");

        service.saveBuildAgentVcsAccessLog(testsUri, AGENT_NAME, BUILD_JOB_ID, IP_ADDRESS, AuthenticationMechanism.BUILD_JOB_TOKEN);

        verify(vcsAccessLogService).saveBuildAgentTestsRepositoryAccessLog(EXERCISE_ID, AGENT_NAME, BUILD_JOB_ID, COMMIT_HASH, IP_ADDRESS, AuthenticationMechanism.BUILD_JOB_TOKEN);
        verify(vcsAccessLogService, never()).saveBuildAgentAccessLog(any(), anyString(), anyString(), anyString(), anyString(), any());
        verify(participationService, never()).fetchParticipationWithSubmissionsByRepository(anyString(), anyString(), anyLong());
        verify(participationService, never()).fetchParticipationWithSubmissionsByRepository(anyString(), anyString(), any(ProgrammingExercise.class));
    }

    @Test
    void shouldStillLogASolutionRepositoryCloneAgainstTheSolutionParticipation() {
        var solutionUri = repositoryUriOf("/git/TESTEXERCISE/testexercise-solution.git");
        var participation = new SolutionProgrammingExerciseParticipation();
        when(participationService.fetchParticipationWithSubmissionsByRepository(eq("solution"), anyString(), any(ProgrammingExercise.class))).thenReturn(participation);

        service.saveBuildAgentVcsAccessLog(solutionUri, AGENT_NAME, BUILD_JOB_ID, IP_ADDRESS, AuthenticationMechanism.SSH);

        verify(vcsAccessLogService).saveBuildAgentAccessLog(participation, AGENT_NAME, BUILD_JOB_ID, COMMIT_HASH, IP_ADDRESS, AuthenticationMechanism.SSH);
        verify(vcsAccessLogService, never()).saveBuildAgentTestsRepositoryAccessLog(anyLong(), anyString(), anyString(), anyString(), anyString(), any());
    }
}
