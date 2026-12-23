package de.tum.cit.aet.artemis.core.config.websocket;

import static de.tum.cit.aet.artemis.core.config.Constants.JWT_COOKIE_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.socket.WebSocketHandler;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.service.UserSessionService;
import de.tum.cit.aet.artemis.core.config.ArtemisProperties;
import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;

/**
 * Checks how a websocket handshake answers a missing, invalid or ambiguous credential. A client relies on the status to tell an ended session from a server problem.
 */
class WebsocketHandshakeAuthenticationTest {

    private static final String SERVER_ORIGIN = "https://artemis.example.org";

    private static final String VALID_TOKEN = "valid.payload.signature";

    private static final String INVALID_TOKEN = "invalid.payload.signature";

    private static final String SESSION_ID = "test-session";

    private TokenProvider tokenProvider;

    private UserSessionService userSessionService;

    @BeforeEach
    void setUp() {
        tokenProvider = mock(TokenProvider.class);
        userSessionService = mock(UserSessionService.class);
        when(tokenProvider.getSessionId(VALID_TOKEN)).thenReturn(SESSION_ID);
        when(userSessionService.isActive(SESSION_ID)).thenReturn(true);
        when(tokenProvider.validateTokenForAuthority(eq(VALID_TOKEN), anyString())).thenReturn(true);
        when(tokenProvider.validateTokenForAuthority(eq(INVALID_TOKEN), anyString())).thenReturn(false);
    }

    @Test
    void testValidTokenIsAccepted() throws Exception {
        var request = request();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + VALID_TOKEN);
        assertThat(handshake(request).accepted()).isTrue();

        var cookieRequest = request();
        cookieRequest.setCookies(new Cookie(JWT_COOKIE_NAME, VALID_TOKEN));
        assertThat(handshake(cookieRequest).accepted()).isTrue();
    }

    @Test
    void testTokenOfAnEndedSessionIsAnsweredWithUnauthorized() throws Exception {
        when(userSessionService.isActive(SESSION_ID)).thenReturn(false);
        var request = request();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + VALID_TOKEN);
        var outcome = handshake(request);
        assertThat(outcome.accepted()).isFalse();
        assertThat(outcome.status()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
    }

    @Test
    void testMissingTokenIsAnsweredWithUnauthorized() throws Exception {
        var outcome = handshake(request());
        assertThat(outcome.accepted()).isFalse();
        assertThat(outcome.status()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
    }

    @Test
    void testInvalidBearerTokenIsAnsweredWithUnauthorized() throws Exception {
        var request = request();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + INVALID_TOKEN);
        var outcome = handshake(request);
        assertThat(outcome.accepted()).isFalse();
        assertThat(outcome.status()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
    }

    @Test
    void testInvalidCookieTokenIsAnsweredWithUnauthorized() throws Exception {
        // an expired or ended session leaves a stale cookie in the browser
        var request = request();
        request.setCookies(new Cookie(JWT_COOKIE_NAME, INVALID_TOKEN));
        var outcome = handshake(request);
        assertThat(outcome.accepted()).isFalse();
        assertThat(outcome.status()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
    }

    @Test
    void testCookieAndBearerTogetherAreAnsweredWithBadRequest() throws Exception {
        var request = request();
        request.setCookies(new Cookie(JWT_COOKIE_NAME, VALID_TOKEN));
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + VALID_TOKEN);
        var outcome = handshake(request);
        assertThat(outcome.accepted()).isFalse();
        assertThat(outcome.status()).isEqualTo(HttpStatus.BAD_REQUEST.value());
    }

    @Test
    void testRefusedOriginIsStillAnsweredWithForbidden() throws Exception {
        var request = request();
        request.addHeader(HttpHeaders.ORIGIN, "https://evil.example");
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + INVALID_TOKEN);
        var outcome = handshake(request);
        assertThat(outcome.accepted()).isFalse();
        assertThat(outcome.status()).isEqualTo(HttpStatus.FORBIDDEN.value());
    }

    private record Outcome(boolean accepted, int status) {
    }

    private static MockHttpServletRequest request() {
        var request = new MockHttpServletRequest("GET", "/websocket/websocket");
        request.setScheme("https");
        request.setServerName("artemis.example.org");
        request.setServerPort(443);
        request.addHeader(HttpHeaders.HOST, "artemis.example.org");
        return request;
    }

    @SuppressWarnings("unchecked")
    private Outcome handshake(MockHttpServletRequest request) throws Exception {
        var properties = new ArtemisProperties();
        ObjectProvider<UserSessionService> sessionProvider = mock(ObjectProvider.class);
        when(sessionProvider.getObject()).thenReturn(userSessionService);
        properties.setCors(new CorsConfiguration());
        var configuration = new WebsocketConfiguration(JsonMapper.builder().build(), mock(TaskScheduler.class), tokenProvider, mock(ObjectProvider.class), sessionProvider,
                SERVER_ORIGIN + "/", properties);
        var response = new MockHttpServletResponse();
        boolean accepted = configuration.httpSessionHandshakeInterceptor().beforeHandshake(new ServletServerHttpRequest(request), new ServletServerHttpResponse(response),
                mock(WebSocketHandler.class), new HashMap<>());
        return new Outcome(accepted, response.getStatus());
    }
}
