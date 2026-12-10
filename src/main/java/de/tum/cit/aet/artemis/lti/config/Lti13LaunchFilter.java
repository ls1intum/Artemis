package de.tum.cit.aet.artemis.lti.config;

import java.io.IOException;
import java.io.PrintWriter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UriComponentsBuilder;

import de.tum.cit.aet.artemis.core.exception.HttpStatusException;
import de.tum.cit.aet.artemis.core.exception.LtiEmailAlreadyInUseException;
import de.tum.cit.aet.artemis.core.exception.LtiOidcSignInRequiredException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.lti.dto.Claims;
import de.tum.cit.aet.artemis.lti.dto.Lti13AuthenticationResponse;
import de.tum.cit.aet.artemis.lti.service.Lti13Service;
import uk.ac.ox.ctl.lti13.security.oauth2.client.lti.authentication.OidcAuthenticationToken;
import uk.ac.ox.ctl.lti13.security.oauth2.client.lti.web.OAuth2LoginAuthenticationFilter;

/**
 * Filter for processing an LTI 1.3 Authorization Request response.
 * It listens for LTI login attempts {@see CustomLti13Configurer#LTI13_LOGIN_PATH} and processes them.
 * Step 3. of OpenID Connect Third Party Initiated Login is handled solely by spring-security-lti13
 * OAuth2LoginAuthenticationFilter.
 */
@Conditional(LtiEnabled.class)
public class Lti13LaunchFilter extends OncePerRequestFilter {

    private final OAuth2LoginAuthenticationFilter defaultFilter;

    private final Lti13Service lti13Service;

    private final PathPatternRequestMatcher requestMatcher;

    private static final Logger log = LoggerFactory.getLogger(Lti13LaunchFilter.class);

    public Lti13LaunchFilter(OAuth2LoginAuthenticationFilter defaultFilter, String filterProcessingUrl, Lti13Service lti13Service) {
        this.defaultFilter = defaultFilter;
        this.lti13Service = lti13Service;
        this.requestMatcher = PathPatternRequestMatcher.withDefaults().matcher(filterProcessingUrl);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        if (!this.requestMatcher.matches(request)) {
            filterChain.doFilter(request, response);
            return;
        }
        log.info("LTI 1.3 Launch request received for url {}", request.getRequestURL().toString());

        try {
            // Login using the distributed authorization request repository
            OidcAuthenticationToken authToken = finishOidcFlow(request, response);
            OidcIdToken ltiIdToken = ((OidcUser) authToken.getPrincipal()).getIdToken();
            // Normalize legacy Iris deep links (issued as /courses/{id}/dashboard before the dashboard removal) so the
            // client redirect lands on the current Iris page instead of the removed dashboard route. The claim can be
            // absent (e.g. deep-linking requests), so read it null-safely instead of calling toString() on it.
            String targetLink = lti13Service.normalizeLegacyIrisTargetLink(ltiIdToken.getClaim(Claims.TARGET_LINK_URI));
            String oidcSignInHandle = null;

            try {
                // here we need to check if this is a deep-linking request or a launch request
                if (CustomLti13Configurer.LTI13_DEEPLINK_MESSAGE_REQUEST.equals(ltiIdToken.getClaim(Claims.MESSAGE_TYPE))) {
                    // Manually setting the deep linking path is required due to Moodle and edX's inconsistent deep linking implementation.
                    // Unlike standard GET request-based methods, these platforms do not guarantee a uniform approach, necessitating
                    // manual configuration to ensure reliable navigation and resource access compatibility.
                    targetLink = CustomLti13Configurer.LTI13_DEEPLINK_SELECT_COURSE_PATH;
                    lti13Service.startDeepLinking(ltiIdToken, authToken.getAuthorizedClientRegistrationId());
                }
                else {
                    lti13Service.performLaunch(ltiIdToken, authToken.getAuthorizedClientRegistrationId());
                }
            }
            catch (LtiEmailAlreadyInUseException ex) {
                // LtiEmailAlreadyInUseException is thrown in case of user who has email address in use is not authenticated after targetLink is set
                // We need targetLink to redirect user on the client-side after successful authentication
                log.error("LTI 1.3 launch failed due to email already in use: {}", ex.getMessage(), ex);
                handleLtiEmailAlreadyInUseException(response, ltiIdToken);
            }
            catch (LtiOidcSignInRequiredException ex) {
                // The client signs the person in through the identity provider and then completes the launch with the handle
                log.info("LTI 1.3 launch waits for the sign-in through the identity provider");
                oidcSignInHandle = ex.getHandle();
                lti13Service.buildOidcSignInRequiredResponse(response);
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            }

            writeResponse(targetLink, ltiIdToken, authToken.getAuthorizedClientRegistrationId(), oidcSignInHandle, response);
        }
        catch (HttpStatusException ex) {
            // BadRequestAlertException and other Artemis HttpStatusException subclasses carry their own HTTP status
            // (e.g. 400 for "Course not found"). Without this catch they escape the filter as raw RuntimeExceptions
            // since DispatcherServlet's HandlerExceptionResolver does not run for exceptions thrown inside filters.
            log.error("LTI 1.3 launch request failed with status {}: {}", ex.getStatusCode().value(), ex.getMessage(), ex);
            response.sendError(ex.getStatusCode().value(), "LTI 1.3 Launch failed");
        }
        catch (InternalAuthenticationServiceException ex) {
            // The launch cannot be tied to an account: it has no email address, or the course requires an existing account that has this address
            log.warn("LTI 1.3 launch was refused: {}", ex.getMessage());
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "LTI 1.3 Launch failed");
        }
        catch (HttpClientErrorException | OAuth2AuthenticationException | IllegalStateException | IllegalArgumentException ex) {
            // IllegalArgumentException is thrown by Lti13Service.launchRequestFrom when an id_token claim cannot be
            // mapped to a Lti13LaunchRequest — same servlet-filter escape concern as the JwtException and
            // HttpStatusException branches above.
            log.error("Error during LTI 1.3 launch request: {}", ex.getMessage(), ex);
            response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "LTI 1.3 Launch failed");
        }
    }

    private void handleLtiEmailAlreadyInUseException(HttpServletResponse response, OidcIdToken ltiIdToken) {
        this.lti13Service.buildLtiEmailInUseResponse(response, ltiIdToken);
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
    }

    private OidcAuthenticationToken finishOidcFlow(HttpServletRequest request, HttpServletResponse response) {
        OidcAuthenticationToken ltiAuthToken;
        try {
            // call spring-security-lti13 authentication filter to finish the OpenID Connect Third Party Initiated Login
            ltiAuthToken = (OidcAuthenticationToken) defaultFilter.attemptAuthentication(request, response);
            if (ltiAuthToken == null) {
                throw new IllegalStateException("No authentication was returned");
            }
        }
        catch (OAuth2AuthenticationException | JwtException | IllegalStateException | IOException | ServletException ex) {
            // JwtException covers the JWT signature/expiry rejection branches inside NimbusJwtDecoder
            // (BadJwtException for invalid signatures, JwtValidationException for expired/not-yet-valid tokens).
            // Without this catch they would escape the filter as raw servlet exceptions instead of being mapped
            // to the 500 response handled by doFilterInternal.
            throw new IllegalStateException("Failed to attempt LTI 1.3 login authentication: " + ex.getMessage(), ex);
        }

        return ltiAuthToken;
    }

    private void writeResponse(String targetLinkUri, OidcIdToken ltiIdToken, String clientRegistrationId, String oidcSignInHandle, HttpServletResponse response)
            throws IOException {
        PrintWriter writer = response.getWriter();

        UriComponentsBuilder uriBuilder = UriComponentsBuilder.fromUriString(targetLinkUri);
        // A launch that waits for the sign-in through the identity provider never signs anybody in
        if (oidcSignInHandle == null && SecurityUtils.isAuthenticated()) {
            log.info("User is authenticated, building LTI response");
            lti13Service.buildLtiResponse(uriBuilder, response);
        }
        Lti13AuthenticationResponse jsonResponse = new Lti13AuthenticationResponse(uriBuilder.build().toUriString(), ltiIdToken.getTokenValue(), clientRegistrationId,
                oidcSignInHandle);

        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        writer.print(JsonObjectMapper.get().writeValueAsString(jsonResponse));
        writer.flush();
    }
}
