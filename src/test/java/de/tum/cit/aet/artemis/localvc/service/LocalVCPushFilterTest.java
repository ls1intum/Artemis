package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.servlet.FilterChain;

import org.eclipse.jgit.http.server.ServletUtils;
import org.eclipse.jgit.lib.Repository;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.programming.dto.GitRepositoryAccessDTO;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService;

class LocalVCPushFilterTest {

    @Test
    void authorizedReceivePackHoldsMutationLeaseForCompleteFilterChain() throws Exception {
        LocalVCServletService localVCServletService = mock(LocalVCServletService.class);
        LocalVCPushProcessingService pushProcessingService = mock(LocalVCPushProcessingService.class);
        LocalVCPushFilter filter = new LocalVCPushFilter(localVCServletService, mock(LocalVCAccessLogRecorderService.class), pushProcessingService,
                mock(LocalVCUsageTrackingService.class));
        MockHttpServletRequest request = receivePackRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        GitRepositoryAccessDTO exercise = exercise();
        Repository repository = mock(Repository.class);
        AtomicBoolean released = new AtomicBoolean();
        var lease = new ProgrammingExerciseMutationGuardService.MutationLease(() -> released.set(true));
        request.setAttribute(ServletUtils.ATTRIBUTE_REPOSITORY, repository);
        request.setAttribute(LocalVCServletService.AUTHORIZED_EXERCISE_ATTRIBUTE, exercise);
        when(pushProcessingService.claimProgrammingExerciseMutation(repository, exercise.exerciseId())).thenReturn(lease);
        FilterChain filterChain = (_, _) -> assertThat(released).isFalse();

        filter.doFilterInternal(request, response, filterChain);

        assertThat(released).isTrue();
    }

    @Test
    void authorizedReceivePackReleasesMutationLeaseWhenFilterChainThrows() throws Exception {
        LocalVCServletService localVCServletService = mock(LocalVCServletService.class);
        LocalVCPushProcessingService pushProcessingService = mock(LocalVCPushProcessingService.class);
        LocalVCPushFilter filter = new LocalVCPushFilter(localVCServletService, mock(LocalVCAccessLogRecorderService.class), pushProcessingService,
                mock(LocalVCUsageTrackingService.class));
        MockHttpServletRequest request = receivePackRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        GitRepositoryAccessDTO exercise = exercise();
        Repository repository = mock(Repository.class);
        AtomicBoolean released = new AtomicBoolean();
        request.setAttribute(ServletUtils.ATTRIBUTE_REPOSITORY, repository);
        request.setAttribute(LocalVCServletService.AUTHORIZED_EXERCISE_ATTRIBUTE, exercise);
        when(pushProcessingService.claimProgrammingExerciseMutation(repository, exercise.exerciseId()))
                .thenReturn(new ProgrammingExerciseMutationGuardService.MutationLease(() -> released.set(true)));
        FilterChain filterChain = (_, _) -> {
            throw new IllegalStateException("disconnect");
        };

        assertThatThrownBy(() -> filter.doFilterInternal(request, response, filterChain)).isInstanceOf(IllegalStateException.class).hasMessage("disconnect");
        assertThat(released).isTrue();
    }

    @Test
    void busyExerciseReturnsRetryableConflictWithoutEnteringReceivePack() throws Exception {
        LocalVCServletService localVCServletService = mock(LocalVCServletService.class);
        LocalVCPushProcessingService pushProcessingService = mock(LocalVCPushProcessingService.class);
        LocalVCAccessLogRecorderService accessLogRecorder = mock(LocalVCAccessLogRecorderService.class);
        GitOperationAudit audit = new GitOperationAudit();
        LocalVCPushFilter filter = new LocalVCPushFilter(localVCServletService, accessLogRecorder, pushProcessingService, mock(LocalVCUsageTrackingService.class));
        MockHttpServletRequest request = receivePackRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        GitRepositoryAccessDTO exercise = exercise();
        Repository repository = mock(Repository.class);
        FilterChain filterChain = mock(FilterChain.class);
        request.setAttribute(ServletUtils.ATTRIBUTE_REPOSITORY, repository);
        request.setAttribute(LocalVCServletService.AUTHORIZED_EXERCISE_ATTRIBUTE, exercise);
        when(accessLogRecorder.auditOf(request)).thenReturn(audit);
        when(pushProcessingService.claimProgrammingExerciseMutation(repository, exercise.exerciseId()))
                .thenThrow(new ConflictException("Exercise generation is running", "programmingExercise", "exerciseGenerationRunning"));

        filter.doFilterInternal(request, response, filterChain);

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(response.getErrorMessage()).contains("retry");
        verify(filterChain, never()).doFilter(request, response);
        // the push was attempted and refused, so it is written as a failed push and not left as the advertisement of a push with nothing new
        assertThat(audit.isPushReceived()).isTrue();
        verify(accessLogRecorder).recordPushHTTPS(request);
    }

    @Test
    void getRequestSkipsTheMutationGuardAndPassesThroughTheFilterChain() throws Exception {
        LocalVCServletService localVCServletService = mock(LocalVCServletService.class);
        LocalVCPushProcessingService pushProcessingService = mock(LocalVCPushProcessingService.class);
        LocalVCAccessLogRecorderService accessLogRecorder = mock(LocalVCAccessLogRecorderService.class);
        GitOperationAudit audit = new GitOperationAudit();
        LocalVCPushFilter filter = new LocalVCPushFilter(localVCServletService, accessLogRecorder, pushProcessingService, mock(LocalVCUsageTrackingService.class));
        MockHttpServletRequest request = new MockHttpServletRequest(HttpMethod.GET.name(), "/git/TEST/test-exercise.git/info/refs");
        when(accessLogRecorder.auditOf(request)).thenReturn(audit);
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain filterChain = mock(FilterChain.class);

        filter.doFilterInternal(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        verify(pushProcessingService, never()).claimProgrammingExerciseMutation(any(), anyLong());
        // The advertisement is all there is of a push that has nothing new, so it is handed over to be written
        assertThat(audit.isAccessed()).isTrue();
        verify(accessLogRecorder).recordPushHTTPS(request);
    }

    private static MockHttpServletRequest receivePackRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest(HttpMethod.POST.name(), "/git/TEST/test-exercise.git/git-receive-pack");
        request.addHeader("Authorization", "Basic credentials");
        return request;
    }

    private static GitRepositoryAccessDTO exercise() {
        return new GitRepositoryAccessDTO(1L, 2L, null, null, true, null, null, null, null, null, null, null, null, null, null);
    }
}
