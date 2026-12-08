package de.tum.cit.aet.artemis.core.security;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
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
            Optional<String> frameAncestors = frameAncestorsDirective();
            response.setHeader("Content-Security-Policy", frameAncestors.map(directive -> POLICY_DIRECTIVES + "; " + directive).orElse(POLICY_DIRECTIVES));
            if (frameAncestors.filter(OWN_FRAME_ANCESTORS::equals).isPresent()) {
                // The application-wide header forbids all framing. Artemis frames the slides, and nothing else may. When other sites may embed the client, the header is absent
                // and the directive above states who may frame the slides.
                response.setHeader("X-Frame-Options", "SAMEORIGIN");
            }
            // The address contains the token, which must not reach other sites through the Referer header of a link or a request
            response.setHeader("Referrer-Policy", "no-referrer");
        }
    }

    /**
     * Who may frame the slides, following who may embed the client:
     * <ul>
     * <li>The client may be embedded by listed sites: those sites and Artemis itself.</li>
     * <li>The client may not be embedded at all, as stated by {@code frame-ancestors 'none'}: Artemis itself, which frames the slides inside the client.</li>
     * <li>The application states no restriction, which is the case when the LTI module is enabled and no platform or origin is configured: no restriction for the slides either,
     * as a restriction would block them inside a client that any site may embed.</li>
     * </ul>
     */
    private Optional<String> frameAncestorsDirective() {
        List<String> directives = Arrays.stream(applicationPolicy.get().split(";")).map(String::strip).filter(directive -> directive.startsWith("frame-ancestors")).toList();
        if (directives.isEmpty()) {
            return Optional.empty();
        }
        String directive = directives.getFirst();
        return Optional.of(directive.startsWith("frame-ancestors 'self' ") ? directive : OWN_FRAME_ANCESTORS);
    }
}
