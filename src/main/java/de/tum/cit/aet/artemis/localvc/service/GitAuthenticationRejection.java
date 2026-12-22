package de.tum.cit.aet.artemis.localvc.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import jakarta.servlet.http.HttpServletResponse;

import de.tum.cit.aet.artemis.localvc.exception.LocalVCPasswordNotSupportedException;

/**
 * Tells the user behind a git client why the credentials were refused, where the reason is something the user can act on.
 * <p>
 * Git prints the body of a rejected request as {@code remote:} lines when it is plain text, and shows nothing else but "Authentication failed" without one. The body is written
 * only for the reasons that are safe to show, so a rejection never says whether a user or a token exists: it depends on the credential alone.
 */
final class GitAuthenticationRejection {

    private GitAuthenticationRejection() {
    }

    /**
     * Writes the explanation of a rejection to the response, if the rejection has one.
     *
     * @param response  the response whose status is already set
     * @param exception the exception that rejected the request
     * @throws IOException if the body cannot be written
     */
    static void explain(HttpServletResponse response, Exception exception) throws IOException {
        if (exception instanceof LocalVCPasswordNotSupportedException) {
            byte[] body = (LocalVCPasswordNotSupportedException.CLIENT_MESSAGE + "\n").getBytes(StandardCharsets.UTF_8);
            response.setContentType("text/plain;charset=UTF-8");
            response.setContentLength(body.length);
            response.getOutputStream().write(body);
        }
    }
}
