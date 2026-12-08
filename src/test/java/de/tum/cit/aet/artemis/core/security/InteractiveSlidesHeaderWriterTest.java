package de.tum.cit.aet.artemis.core.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class InteractiveSlidesHeaderWriterTest {

    private static final String APPLICATION_POLICY = "script-src 'self' 'unsafe-inline'";

    private static final String OWN_FRAME_ANCESTORS = "frame-ancestors 'self'";

    private static final String OWN_POLICY = InteractiveSlidesHeaderWriter.POLICY_DIRECTIVES + "; " + OWN_FRAME_ANCESTORS;

    private MockHttpServletResponse writeHeaders(String contextPath, String uri) {
        return writeHeaders(contextPath, uri, APPLICATION_POLICY + "; frame-ancestors 'none'");
    }

    private MockHttpServletResponse writeHeaders(String contextPath, String uri, String applicationPolicy) {
        var writer = new InteractiveSlidesHeaderWriter(() -> applicationPolicy);
        var request = new MockHttpServletRequest("GET", uri);
        request.setContextPath(contextPath);
        var response = new MockHttpServletResponse();
        response.setHeader("Content-Security-Policy", APPLICATION_POLICY);
        response.setHeader("X-Frame-Options", "DENY");
        writer.writeHeaders(request, response);
        return response;
    }

    @ParameterizedTest
    @ValueSource(strings = { "/api/lecture/public/interactive-slides/token/index.html", "/api/lecture/public/interactive-slides/token/s/deck",
            "/api/lecture/public/interactive-slides/token/assets/app.js", "/api/lecture/public/interactive-slides/token/assets/logo.svg",
            "/api/lecture/public/interactive-slides/token/" })
    void sandboxesEveryFileOfTheSlides(String uri) {
        var response = writeHeaders("", uri);

        assertThat(response.getHeader("Content-Security-Policy")).isEqualTo(OWN_POLICY);
        assertThat(response.getHeader("X-Frame-Options")).isEqualTo("SAMEORIGIN");
        assertThat(response.getHeader("Referrer-Policy")).isEqualTo("no-referrer");
    }

    @ParameterizedTest
    @ValueSource(strings = { "/api/lecture/public/interactive-slides/token/x.html", "/api/lecture/lectures/1/attachment-video-units/2/interactive-slides" })
    void honoursAContextPath(String uri) {
        var response = writeHeaders("/artemis", "/artemis" + uri);

        boolean servedFile = uri.contains("/public/");
        assertThat(response.getHeader("Content-Security-Policy")).isEqualTo(servedFile ? OWN_POLICY : APPLICATION_POLICY);
    }

    @ParameterizedTest
    @ValueSource(strings = { "/api/lecture/lectures/1/attachment-video-units/2/interactive-slides", "/api/lecture/public/other/token/x.html", "/api/core/files/x.html", "/",
            "/api/lecture/public/interactive-slides-evil/x.html", "/x/api/lecture/public/interactive-slides/token/x.html" })
    void leavesAnythingElseAlone(String uri) {
        var response = writeHeaders("", uri);

        assertThat(response.getHeader("Content-Security-Policy")).isEqualTo(APPLICATION_POLICY);
        assertThat(response.getHeader("X-Frame-Options")).isEqualTo("DENY");
        assertThat(response.getHeader("Referrer-Policy")).isNull();
    }

    @Test
    void letsTheSitesThatMayEmbedTheClientFrameTheSlidesToo() {
        var response = writeHeaders("", "/api/lecture/public/interactive-slides/token/index.html",
                APPLICATION_POLICY + "; frame-ancestors 'self' https://moodle.example.org https://*.example.com:8443");

        assertThat(response.getHeader("Content-Security-Policy"))
                .isEqualTo(InteractiveSlidesHeaderWriter.POLICY_DIRECTIVES + "; frame-ancestors 'self' https://moodle.example.org https://*.example.com:8443");
        // The header of the application is dropped when sites may embed the client, and SAMEORIGIN would forbid them again, so it is left as the application wrote it
        assertThat(response.getHeader("X-Frame-Options")).isEqualTo("DENY");
    }

    @Test
    void doesNotRestrictFramingWhenTheApplicationDoesNot() {
        // The LTI module is enabled and no platform is configured, so any site may embed the client, and the slides inside it must not be blocked
        var response = writeHeaders("", "/api/lecture/public/interactive-slides/token/index.html", APPLICATION_POLICY);

        assertThat(response.getHeader("Content-Security-Policy")).isEqualTo(InteractiveSlidesHeaderWriter.POLICY_DIRECTIVES);
        assertThat(response.getHeader("X-Frame-Options")).isEqualTo("DENY");
    }

    @Test
    void theSandboxHasNoSameOriginAndNoTopNavigation() {
        var directives = Arrays.asList(InteractiveSlidesHeaderWriter.POLICY_DIRECTIVES.split("; "));

        String sandbox = directives.stream().filter(directive -> directive.startsWith("sandbox")).findFirst().orElseThrow();
        // allow-same-origin would give the slides the cookies and the storage of Artemis, and the top navigation allowances would let them redirect the page of the student.
        assertThat(sandbox).doesNotContain("allow-same-origin").doesNotContain("allow-top-navigation").doesNotContain("allow-forms").doesNotContain("allow-modals");
        assertThat(sandbox).contains("allow-scripts");
        assertThat(directives).contains("default-src 'none'", "frame-src 'none'", "object-src 'none'", "form-action 'none'", "base-uri 'none'");
        assertThat(directives).noneMatch(directive -> directive.startsWith("frame-ancestors"));
    }
}
