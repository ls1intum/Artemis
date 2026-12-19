package de.tum.cit.aet.artemis.account.security;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.Base64;

import jakarta.servlet.http.HttpServletResponse;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

/**
 * The HTML page that hands the result of an OIDC login back to Visual Studio Code.
 * <p>
 * It is a 200 OK page that opens the custom URI scheme with a script, because a 302 redirect to a non-HTTP protocol makes the fetch of the service worker fail. The
 * application-wide Content Security Policy forbids inline scripts, so the page sets a policy of its own that allows exactly this script, identified by a nonce that is new
 * for every response.
 */
final class VsCodeCallbackPage {

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final String TEMPLATE = "account/vscode-callback";

    private static final String CONTENT_SECURITY_POLICY = "Content-Security-Policy";

    private VsCodeCallbackPage() {
    }

    /**
     * Writes the page into the response.
     *
     * @param templateEngine the engine that renders the template
     * @param response       the response to write the status, headers and body of the page to
     * @param deepLink       the custom URI scheme link that opens Visual Studio Code, with the result of the login as parameter
     * @param isError        whether the login failed
     * @param errorMessage   the message to show for a failed login
     * @throws IOException if the body cannot be written
     */
    static void render(TemplateEngine templateEngine, HttpServletResponse response, String deepLink, boolean isError, @Nullable String errorMessage) throws IOException {
        byte[] nonceBytes = new byte[16];
        RANDOM.nextBytes(nonceBytes);
        String nonce = Base64.getEncoder().encodeToString(nonceBytes);

        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("text/html;charset=UTF-8");
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader(HttpHeaders.PRAGMA, "no-cache");
        // Set before the security headers are written, which leave a policy that is already present alone.
        response.setHeader(CONTENT_SECURITY_POLICY, "script-src 'nonce-" + nonce + "'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'");

        Context context = new Context();
        context.setVariable("deepLink", deepLink);
        context.setVariable("isError", isError);
        context.setVariable("errorMessage", errorMessage);
        context.setVariable("nonce", nonce);

        response.getWriter().write(templateEngine.process(TEMPLATE, context));
        response.getWriter().flush();
    }
}
