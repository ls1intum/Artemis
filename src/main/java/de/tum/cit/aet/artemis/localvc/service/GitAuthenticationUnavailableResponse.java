package de.tum.cit.aet.artemis.localvc.service;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

/**
 * The answer to a git request over HTTP whose credentials could not be checked, for example because the LDAP directory is not available, which the authentication
 * provider has already logged. Answering 401 would tell the user that the password is wrong, and an uncaught exception would be answered with 500.
 */
final class GitAuthenticationUnavailableResponse {

    /** How long git is told to wait before it tries again. */
    static final int RETRY_AFTER_SECONDS = 60;

    private GitAuthenticationUnavailableResponse() {
    }

    /**
     * Answers the request with 503 and the time after which git may try again.
     *
     * @param response the response to the git request
     */
    static void answer(HttpServletResponse response) {
        response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(RETRY_AFTER_SECONDS));
    }
}
