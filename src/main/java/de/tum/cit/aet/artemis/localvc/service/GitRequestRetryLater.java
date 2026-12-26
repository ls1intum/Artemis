package de.tum.cit.aet.artemis.localvc.service;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

import de.tum.cit.aet.artemis.core.exception.RateLimitExceededException;

/**
 * The answer of the git filters to a request over HTTP that git should try again later. The git servlet runs outside Spring MVC, so the ExceptionTranslator never
 * sees the exception: answered here, or it leaves the servlet uncaught and the client gets a generic error.
 */
final class GitRequestRetryLater {

    private static final Logger log = LoggerFactory.getLogger(GitRequestRetryLater.class);

    private GitRequestRetryLater() {
    }

    /**
     * Answers a rate limited request with 429, which the rate limit service has already logged with the client address.
     *
     * @param request   the git request
     * @param response  the response to the git request
     * @param exception the {@link RateLimitExceededException}
     */
    static void answer(HttpServletRequest request, HttpServletResponse response, RateLimitExceededException exception) {
        log.debug("LocalVC rate limited for {}, retry after {} seconds", request.getRequestURI(), exception.getRetryAfterSeconds());
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        if (exception.getRetryAfterSeconds() > 0) {
            response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(exception.getRetryAfterSeconds()));
        }
    }
}
