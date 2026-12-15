package de.tum.cit.aet.artemis.localvc.service;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

import de.tum.cit.aet.artemis.core.exception.RateLimitExceededException;

/**
 * The answers of the git filters to a request over HTTP that git should try again later. The git servlet runs outside Spring MVC, so the ExceptionTranslator never
 * sees these exceptions: answered here, or they leave the servlet uncaught and the client gets a generic error.
 */
final class GitRequestRetryLater {

    private static final Logger log = LoggerFactory.getLogger(GitRequestRetryLater.class);

    /** How long git is told to wait when the credentials could not be checked. */
    static final int AUTHENTICATION_UNAVAILABLE_RETRY_AFTER_SECONDS = 60;

    private GitRequestRetryLater() {
    }

    /**
     * Answers a rate limited request with 429, which the rate limit service has already logged with the client address, and a request whose credentials could
     * not be checked, for example because the LDAP directory is not available, with 503. Answering that with 401 would tell the user that the password is wrong.
     *
     * @param request   the git request
     * @param response  the response to the git request
     * @param operation the git operation, fetch or push, for the log
     * @param exception the {@link RateLimitExceededException}, or the authentication service exception of credentials that could not be checked
     */
    static void answer(HttpServletRequest request, HttpServletResponse response, String operation, RuntimeException exception) {
        if (exception instanceof RateLimitExceededException rateLimit) {
            log.debug("LocalVC {} rate limited for {}, retry after {} seconds", operation, request.getRequestURI(), rateLimit.getRetryAfterSeconds());
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            if (rateLimit.getRetryAfterSeconds() > 0) {
                response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(rateLimit.getRetryAfterSeconds()));
            }
            return;
        }
        log.warn("LocalVC {} for {} could not be authenticated: {}", operation, request.getRequestURI(), exception.getMessage());
        response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(AUTHENTICATION_UNAVAILABLE_RETRY_AFTER_SECONDS));
    }
}
