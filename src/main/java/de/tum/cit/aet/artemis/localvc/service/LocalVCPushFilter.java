package de.tum.cit.aet.artemis.localvc.service;

import java.io.IOException;
import java.time.ZonedDateTime;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.eclipse.jgit.http.server.ServletUtils;
import org.eclipse.jgit.lib.Repository;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.web.filter.OncePerRequestFilter;

import de.tum.cit.aet.artemis.core.exception.HttpStatusException;
import de.tum.cit.aet.artemis.core.exception.RateLimitExceededException;
import de.tum.cit.aet.artemis.localvc.exception.LocalVCAuthException;
import de.tum.cit.aet.artemis.localvc.exception.LocalVCForbiddenException;
import de.tum.cit.aet.artemis.localvc.exception.LocalVCInternalException;
import de.tum.cit.aet.artemis.programming.dto.GitRepositoryAccessDTO;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService;
import de.tum.cit.aet.artemis.programming.web.repository.RepositoryActionType;

/**
 * Filters incoming push requests reaching the local Version Control implementation.
 */
public class LocalVCPushFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(LocalVCPushFilter.class);

    private final LocalVCServletService localVCServletService;

    private final LocalVCAccessLogRecorderService accessLogRecorder;

    private final LocalVCPushProcessingService pushProcessingService;

    private final LocalVCUsageTrackingService usageTrackingService;

    public LocalVCPushFilter(LocalVCServletService localVCServletService, LocalVCAccessLogRecorderService accessLogRecorder, LocalVCPushProcessingService pushProcessingService,
            LocalVCUsageTrackingService usageTrackingService) {
        this.localVCServletService = localVCServletService;
        this.accessLogRecorder = accessLogRecorder;
        this.pushProcessingService = pushProcessingService;
        this.usageTrackingService = usageTrackingService;
    }

    /**
     * Filters incoming push requests performing authentication and authorization.
     */
    @Override
    public void doFilterInternal(HttpServletRequest servletRequest, HttpServletResponse servletResponse, @NonNull FilterChain filterChain) throws IOException, ServletException {
        log.debug("Trying to push to repository {}", servletRequest.getRequestURI());

        servletResponse.setHeader("WWW-Authenticate", "Basic");

        try {
            localVCServletService.authenticateAndAuthorizeGitRequest(servletRequest, RepositoryActionType.WRITE);
        }
        catch (LocalVCAuthException | LocalVCForbiddenException | LocalVCInternalException e) {
            servletResponse.setStatus(localVCServletService.getHttpStatusForException(e, servletRequest.getRequestURI()));
            return;
        }
        catch (RateLimitExceededException e) {
            // The git servlet runs outside Spring MVC, so the ExceptionTranslator never sees this exception: answered
            // here, or it leaves the servlet uncaught and the client gets a generic error instead of 429. The rate limit
            // service has already logged the rejection with the client address.
            log.debug("LocalVC push rate limited for {}, retry after {} seconds", servletRequest.getRequestURI(), e.getRetryAfterSeconds());
            servletResponse.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            if (e.getRetryAfterSeconds() > 0) {
                servletResponse.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(e.getRetryAfterSeconds()));
            }
            return;
        }
        catch (AuthenticationServiceException e) {
            // The credentials could not be checked, for example because the LDAP directory is not available, which the authentication provider has
            // already logged. Answering 401 would tell the user that the password is wrong, and an uncaught exception would be answered with 500.
            log.warn("LocalVC push for {} could not be authenticated: {}", servletRequest.getRequestURI(), e.getMessage());
            servletResponse.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
            servletResponse.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(LocalVCServletService.AUTHENTICATION_UNAVAILABLE_RETRY_AFTER_SECONDS));
            return;
        }

        if (!"POST".equals(servletRequest.getMethod())) {
            // The request that advertises the references is the first of every push, and all there is of one that has nothing new.
            String commitHashBefore = LocalVCAccessLogRecorderService.headCommitOf(servletRequest);
            // The entry is written after the response was sent, so it carries the time of the request, not the time of the write
            ZonedDateTime requestStarted = ZonedDateTime.now();
            filterChain.doFilter(servletRequest, servletResponse);
            if (servletResponse.getStatus() < HttpServletResponse.SC_BAD_REQUEST) {
                accessLogRecorder.auditOf(servletRequest).onAccessed(commitHashBefore, requestStarted);
                accessLogRecorder.recordPushHTTPS(servletRequest);
            }
            return;
        }

        Repository repository = ServletUtils.getRepository(servletRequest);
        GitRepositoryAccessDTO exercise = (GitRepositoryAccessDTO) servletRequest.getAttribute(LocalVCServletService.AUTHORIZED_EXERCISE_ATTRIBUTE);
        final ProgrammingExerciseMutationGuardService.MutationLease mutationLease;
        try {
            mutationLease = pushProcessingService.claimProgrammingExerciseMutation(repository, exercise.exerciseId());
        }
        catch (HttpStatusException e) {
            servletResponse.sendError(e.getStatusCode().value(), e.getMessage() + " Please retry the push later.");
            // The push was attempted and refused, so it is a failed push, which the log joins to the advertisement that came before it.
            accessLogRecorder.auditOf(servletRequest).onPushReceived(LocalVCAccessLogRecorderService.headCommitOf(servletRequest));
            accessLogRecorder.recordPushHTTPS(servletRequest);
            return;
        }
        long startNanos = System.nanoTime();
        boolean failed = true;
        try (mutationLease) {
            filterChain.doFilter(servletRequest, servletResponse);
            failed = servletResponse.getStatus() >= HttpServletResponse.SC_BAD_REQUEST;
        }
        finally {
            usageTrackingService.recordPush(servletRequest, (System.nanoTime() - startNanos) / 1_000_000, failed);
            // the push is over, so everything about it is known: it is written if it brought commands
            accessLogRecorder.recordPushHTTPS(servletRequest);
        }
    }
}
