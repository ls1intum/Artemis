package de.tum.cit.aet.artemis.core.security;

import java.util.Arrays;
import java.util.function.Supplier;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.server.PathContainer;
import org.springframework.security.web.header.HeaderWriter;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * Keeps interactive slides in their sandbox.
 * <p>
 * Interactive slides are a web application that a lecturer built, and they have to run scripts. They are served from the origin of Artemis, so without a restriction a script
 * of the slides would run with the session of whoever opens them. The {@code sandbox} directive without {@code allow-same-origin} gives the document an opaque origin: it can
 * not read the cookies or the storage of Artemis, and the browser does not send them with its requests, whether the address is shown in a frame of Artemis or opened on its
 * own. Because it is a response header, it also applies to a user who opens the address directly.
 * <p>
 * The rest of the policy keeps the slides to the files of their own bundle. It forbids requests to other servers and forms, so a deck does not load third party scripts or
 * report what students do, and it can only be framed by Artemis itself or by the sites that may embed the client, such as a learning management system.
 * {@code allow-popups-to-escape-sandbox} lets a link of the slides open another site normally,
 * instead of running that site in the sandbox of the slides.
 * <p>
 * The writer runs when the response is committed, after the application-wide policy, so it replaces that policy for these paths.
 */
public class InteractiveSlidesHeaderWriter implements HeaderWriter {

    static final String POLICY_DIRECTIVES = "sandbox allow-scripts allow-popups allow-popups-to-escape-sandbox; default-src 'none'; script-src 'self' 'unsafe-inline'; "
            + "style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; media-src 'self' blob:; font-src 'self' data:; connect-src 'self'; worker-src 'self' blob:; "
            + "frame-src 'none'; object-src 'none'; base-uri 'none'; form-action 'none'";

    private static final String OWN_FRAME_ANCESTORS = "frame-ancestors 'self'";

    /**
     * The path the files of interactive slides are served at. It has to match {@code InteractiveSlidesResource.SERVED_PATH}, which the lecture module owns.
     */
    private static final PathPattern SERVED_PATH = PathPatternParser.defaultInstance.parse("/api/lecture/public/interactive-slides/**");

    private final Supplier<String> applicationPolicy;

    /**
     * @param applicationPolicy supplies the Content Security Policy of the application. Its {@code frame-ancestors} directive names the sites that may embed the client, and the
     *                              slides inside the client have to be embeddable by the same sites, because the browser checks every ancestor of a frame, not only its parent
     */
    public InteractiveSlidesHeaderWriter(Supplier<String> applicationPolicy) {
        this.applicationPolicy = applicationPolicy;
    }

    @Override
    public void writeHeaders(HttpServletRequest request, HttpServletResponse response) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (SERVED_PATH.matches(PathContainer.parsePath(path))) {
            String frameAncestors = frameAncestorsDirective();
            response.setHeader("Content-Security-Policy", POLICY_DIRECTIVES + "; " + frameAncestors);
            if (OWN_FRAME_ANCESTORS.equals(frameAncestors)) {
                // The application-wide header forbids all framing. Artemis frames the slides, and nothing else may. When other sites may embed the client, the header is absent
                // and the directive above states who may frame the slides.
                response.setHeader("X-Frame-Options", "SAMEORIGIN");
            }
            // The address contains the token, which must not reach other sites through the Referer header of a link or a request
            response.setHeader("Referrer-Policy", "no-referrer");
        }
    }

    /**
     * The sites that may frame the slides: the ones that may embed the client, and Artemis itself.
     */
    private String frameAncestorsDirective() {
        return Arrays.stream(applicationPolicy.get().split(";")).map(String::strip)
                .filter(directive -> directive.startsWith("frame-ancestors 'self' ") || OWN_FRAME_ANCESTORS.equals(directive)).findFirst().orElse(OWN_FRAME_ANCESTORS);
    }
}
