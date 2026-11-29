package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.RateLimitExceededException;
import de.tum.cit.aet.artemis.localvc.exception.LocalVCAuthException;
import de.tum.cit.aet.artemis.localvc.exception.LocalVCInternalException;
import de.tum.cit.aet.artemis.programming.dto.GitRepositoryAccessDTO;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService;
import de.tum.cit.aet.artemis.programming.web.repository.RepositoryActionType;

class ArtemisGitServletServiceTest {

    private static final String REPOSITORY = "TEST/test-student.git";

    private final LocalVCRepositoryResolverService resolver = spy(new LocalVCRepositoryResolverService());

    private final LocalVCServletService auth = mock(LocalVCServletService.class);

    private final LocalVCAccessLogRecorderService recorder = mock(LocalVCAccessLogRecorderService.class);

    private final LocalVCPushProcessingService pushes = mock(LocalVCPushProcessingService.class);

    private final ArtemisGitServletService servlet = new ArtemisGitServletService(auth, resolver, recorder, pushes, mock(), mock());

    @TempDir
    Path root;

    @BeforeEach
    void configure() throws Exception {
        ReflectionTestUtils.setField(resolver, "localVCBaseUri", URI.create("https://artemis.example.org"));
        ReflectionTestUtils.setField(resolver, "localVCBasePath", root);
        // Spring installs the Artemis resolver and factories before the servlet container initializes JGit.
        servlet.init();
        servlet.init(new MockServletConfig());
    }

    @AfterEach
    void close() {
        servlet.destroy();
    }

    @ParameterizedTest
    @CsvSource({ "GET,git-upload-pack,READ", "GET,git-receive-pack,WRITE", "POST,git-upload-pack,READ", "POST,git-receive-pack,WRITE" })
    void authenticatedRequestsUseTheGitProtocolForThePinnedArchive(String method, String service, RepositoryActionType action) throws Exception {
        Path live = root.resolve(REPOSITORY);
        try (var bare = Git.init().setBare(true).setDirectory(live.toFile()).setInitialBranch("main").call()) {
            assertThat(RepositoryArchive.archive(live)).isTrue();
        }
        var request = request(method, service);
        var response = new MockHttpServletResponse();
        var audit = new GitOperationAudit();
        when(recorder.auditOf(any())).thenReturn(audit);
        request.setAttribute(LocalVCServletService.AUTHORIZED_EXERCISE_ATTRIBUTE,
                new GitRepositoryAccessDTO(1L, 2L, null, null, true, null, null, null, null, null, null, null, null, null, null));
        var uri = new LocalVCRepositoryUri("https://artemis.example.org/git/" + REPOSITORY);
        when(auth.requestRepository(any())).thenReturn(uri);
        when(auth.getUserByAuthHeader("Basic credentials")).thenReturn(new User());
        when(pushes.claimMutationForUri(uri, 1L)).thenReturn(new ProgrammingExerciseMutationGuardService.MutationLease(() -> {
        }));

        servlet.service(request, response);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).startsWith("application/x-" + service);
        if (method.equals("GET")) {
            assertThat(response.getContentAsString()).contains("# service=" + service);
            if (action == RepositoryActionType.WRITE) {
                assertThat(response.getContentAsString()).contains(" atomic");
            }
            assertThat(audit.isAccessed()).isTrue();
        }
        else if (action == RepositoryActionType.WRITE) {
            verify(pushes).claimMutationForUri(uri, 1L);
        }
        verify(auth).authenticateAndAuthorizeGitRequest(request, action);
        verify(resolver).resolveRepository(REPOSITORY);
        assertThat(live).doesNotExist();
        assertThat(RepositoryArchive.zipPath(live)).isRegularFile();
    }

    @ParameterizedTest
    @ValueSource(strings = { "", "HEAD", "/info/refs", "TEST/test-student.git/info/refs", "/OTHER/other-student.git/info/refs" })
    void malformedOrMismatchedDispatcherPathsDoNotReachTheRepository(String pathInfo) throws Exception {
        var request = request("GET", "git-upload-pack");
        request.setPathInfo(pathInfo);
        var response = new MockHttpServletResponse();

        servlet.service(request, response);

        assertThat(response.getStatus()).isEqualTo(404);
        verifyNoInteractions(auth);
        verify(resolver, never()).resolveRepository(any());
    }

    @ParameterizedTest
    @ValueSource(ints = { 401, 404, 429 })
    void failedAdmissionAnswersBeforeOpeningStorage(int status) throws Exception {
        var request = request("GET", "git-receive-pack");
        var response = new MockHttpServletResponse();
        RuntimeException failure = switch (status) {
            case 401 -> new BadCredentialsException("Credentials expired");
            case 404 -> new LocalVCInternalException("Repository no longer exists");
            default -> new RateLimitExceededException(12);
        };
        doThrow(failure).when(auth).authenticateAndAuthorizeGitRequest(request, RepositoryActionType.WRITE);

        servlet.service(request, response);

        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getHeader(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Basic");
        assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo(status == 429 ? "12" : null);
        verify(resolver, never()).resolveRepository(any());
    }

    @Test
    void aPushWhoseAuthenticatedIdentityCannotBeResolvedDoesNotOpenTheReceiveHook() throws Exception {
        Path live = root.resolve(REPOSITORY);
        try (var bare = Git.init().setBare(true).setDirectory(live.toFile()).call()) {
            assertThat(RepositoryArchive.archive(live)).isTrue();
        }
        var request = request("POST", "git-receive-pack");
        var response = new MockHttpServletResponse();
        when(auth.getUserByAuthHeader("Basic credentials")).thenThrow(new LocalVCAuthException("Identity unavailable"));

        servlet.service(request, response);

        assertThat(response.getStatus()).isEqualTo(401);
        verifyNoInteractions(pushes);
        assertThat(live).doesNotExist();
        assertThat(RepositoryArchive.zipPath(live)).isRegularFile();
    }

    private MockHttpServletRequest request(String method, String service) {
        boolean advertisement = method.equals("GET");
        String path = "/" + REPOSITORY + "/" + (advertisement ? "info/refs" : service);
        var request = new MockHttpServletRequest(method, "/git" + path);
        request.setServletPath("/git");
        request.setPathInfo(path);
        request.addHeader(HttpHeaders.AUTHORIZATION, "Basic credentials");
        if (advertisement) {
            request.setParameter("service", service);
        }
        else {
            request.setContentType("application/x-" + service + "-request");
            request.setContent("0000".getBytes(StandardCharsets.US_ASCII));
        }
        return request;
    }
}
