package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;

import de.tum.cit.aet.artemis.core.exception.RateLimitExceededException;
import de.tum.cit.aet.artemis.localvc.exception.LocalVCAuthException;
import de.tum.cit.aet.artemis.localvc.exception.LocalVCForbiddenException;
import de.tum.cit.aet.artemis.programming.web.repository.RepositoryActionType;

class LocalVCGitHttpFilterTest {

    private final LocalVCServletService auth = mock(LocalVCServletService.class);

    private final LocalVCAccessLogRecorderService recorder = mock(LocalVCAccessLogRecorderService.class);

    private final LocalVCUsageTrackingService usage = mock(LocalVCUsageTrackingService.class);

    private final LocalVCPushProcessingService pushes = mock(LocalVCPushProcessingService.class);

    @ParameterizedTest
    @CsvSource({ "READ,401", "READ,403", "READ,429", "WRITE,401", "WRITE,403", "WRITE,429" })
    void anAuthorizationForAnotherOperationDoesNotAdmitTheTransfer(RepositoryActionType action, int status) throws Exception {
        boolean fetch = action == RepositoryActionType.READ;
        Filter filter = fetch ? new LocalVCFetchFilter(auth, recorder, usage) : new LocalVCPushFilter(auth, recorder, pushes, usage);
        String service = fetch ? "git-upload-pack" : "git-receive-pack";
        var request = new MockHttpServletRequest("POST", "/git/TEST/test-student.git/" + service);
        request.setAttribute(ArtemisGitServletService.AUTHENTICATED_ACTION, fetch ? RepositoryActionType.WRITE : RepositoryActionType.READ);
        Exception failure = switch (status) {
            case 401 -> new LocalVCAuthException("Missing credentials", true);
            case 403 -> new LocalVCForbiddenException("Repository access refused");
            default -> new RateLimitExceededException(30);
        };
        doThrow(failure).when(auth).authenticateAndAuthorizeGitRequest(request, action);
        when(auth.getHttpStatusForException(failure, request.getRequestURI())).thenCallRealMethod();
        var response = new MockHttpServletResponse();
        var transfer = mock(FilterChain.class);

        filter.doFilter(request, response, transfer);

        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getHeader(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Basic");
        assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo(status == 429 ? "30" : null);
        verifyNoInteractions(transfer, pushes, recorder, usage);
    }

    @Test
    void fetchPropagatesCredentialProviderFailureWithoutStartingNegotiation() throws Exception {
        var request = new MockHttpServletRequest("GET", "/git/TEST/test-student.git/info/refs");
        var failure = new BadCredentialsException("Credentials expired");
        doThrow(failure).when(auth).authenticateAndAuthorizeGitRequest(request, RepositoryActionType.READ);
        var transfer = mock(FilterChain.class);
        var filter = new LocalVCFetchFilter(auth, recorder, usage);

        assertThatThrownBy(() -> filter.doFilter(request, new MockHttpServletResponse(), transfer)).isSameAs(failure);
        verifyNoInteractions(transfer, recorder, usage);
    }

    @Test
    void disconnectedAuthenticatedFetchIsCountedAsFailedAndItsAuditIsFlushed() throws Exception {
        var request = new MockHttpServletRequest("POST", "/git/TEST/test-student.git/git-upload-pack");
        request.setAttribute(ArtemisGitServletService.AUTHENTICATED_ACTION, RepositoryActionType.READ);
        var response = new MockHttpServletResponse();
        var filter = new LocalVCFetchFilter(auth, recorder, usage);
        var disconnected = new IOException("Client disconnected");
        FilterChain transfer = (_, _) -> {
            throw disconnected;
        };

        assertThatThrownBy(() -> filter.doFilter(request, response, transfer)).isSameAs(disconnected);
        verifyNoInteractions(auth);
        verify(usage).recordFetch(eq(request), anyLong(), eq(true));
        verify(recorder).recordFetchHTTPS(request);
    }
}
