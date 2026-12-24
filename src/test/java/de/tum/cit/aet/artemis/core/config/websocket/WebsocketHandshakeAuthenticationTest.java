package de.tum.cit.aet.artemis.core.config.websocket;

import static de.tum.cit.aet.artemis.core.config.Constants.JWT_COOKIE_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import org.springframework.web.socket.handler.WebSocketHandlerDecoratorFactory;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.service.UserSessionService;
import de.tum.cit.aet.artemis.core.config.ArtemisProperties;
import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;
import de.tum.cit.aet.artemis.core.service.UserSessionsEndedEvent;
import de.tum.cit.aet.artemis.core.service.WebsocketConnectionService;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;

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

    private final WebsocketConnectionService websocketConnectionService = spy(new WebsocketConnectionService(new LocalDataProviderService(), mock()));

    @BeforeEach
    void setUp() {
        websocketConnectionService.subscribe();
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

    /** Without this, a connection would stay open after its user session ended. */
    @Test
    void testAnOpenConnectionIsKnownByItsUserSessionUntilItCloses() throws Exception {
        var request = request();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + VALID_TOKEN);
        var connection = mock(WebSocketSession.class);
        var attributes = handshake(request).attributes();
        when(connection.getAttributes()).thenReturn(attributes);
        var handler = decorate(mock(WebSocketHandler.class));

        handler.afterConnectionEstablished(connection);
        verify(websocketConnectionService).add(SESSION_ID, connection);
        verify(userSessionService).isActive(SESSION_ID);

        handler.afterConnectionClosed(connection, CloseStatus.NORMAL);
        verify(websocketConnectionService).remove(SESSION_ID, connection);
    }

    @Test
    void closesAConnectionWhenLogoutHappensBetweenAuthenticationAndRegistration() throws Exception {
        var request = request();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + VALID_TOKEN);
        var connection = mock(WebSocketSession.class);
        var attributes = handshake(request).attributes();
        when(connection.getAttributes()).thenReturn(attributes);
        var delegate = mock(WebSocketHandler.class);

        when(userSessionService.isActive(SESSION_ID)).thenReturn(false);
        websocketConnectionService.closeConnections(new UserSessionsEndedEvent(Set.of(SESSION_ID)));
        decorate(delegate).afterConnectionEstablished(connection);

        verify(connection).close(WebsocketConnectionService.SESSION_ENDED);
        verify(delegate, never()).afterConnectionEstablished(connection);
        verify(websocketConnectionService).remove(SESSION_ID, connection);
    }

    @Test
    void anUnrelatedLogoutDoesNotCloseAConnectionBeingOpened() throws Exception {
        var request = request();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + VALID_TOKEN);
        var connection = mock(WebSocketSession.class);
        var attributes = handshake(request).attributes();
        when(connection.getAttributes()).thenReturn(attributes);
        var delegate = mock(WebSocketHandler.class);

        websocketConnectionService.closeConnections(new UserSessionsEndedEvent(Set.of("other")));
        decorate(delegate).afterConnectionEstablished(connection);

        verify(connection, never()).close(WebsocketConnectionService.SESSION_ENDED);
        verify(delegate).afterConnectionEstablished(connection);
    }

    private WebSocketHandler decorate(WebSocketHandler handler) {
        var transport = new InspectableTransportRegistration();
        configuration().configureWebSocketTransport(transport);
        for (var factory : transport.getDecoratorFactories()) {
            handler = factory.decorate(handler);
        }
        return handler;
    }

    private static class InspectableTransportRegistration extends WebSocketTransportRegistration {

        @Override
        protected List<WebSocketHandlerDecoratorFactory> getDecoratorFactories() {
            return super.getDecoratorFactories();
        }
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

    private record Outcome(boolean accepted, int status, Map<String, Object> attributes) {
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
    private WebsocketConfiguration configuration() {
        var properties = new ArtemisProperties();
        ObjectProvider<UserSessionService> sessionProvider = mock(ObjectProvider.class);
        when(sessionProvider.getObject()).thenReturn(userSessionService);
        ObjectProvider<WebsocketConnectionService> connectionProvider = mock(ObjectProvider.class);
        when(connectionProvider.getObject()).thenReturn(websocketConnectionService);
        properties.setCors(new CorsConfiguration());
        return new WebsocketConfiguration(JsonMapper.builder().build(), mock(TaskScheduler.class), tokenProvider, mock(ObjectProvider.class), sessionProvider, connectionProvider,
                SERVER_ORIGIN + "/", properties);
    }

    private Outcome handshake(MockHttpServletRequest request) throws Exception {
        var response = new MockHttpServletResponse();
        var attributes = new HashMap<String, Object>();
        boolean accepted = configuration().httpSessionHandshakeInterceptor().beforeHandshake(new ServletServerHttpRequest(request), new ServletServerHttpResponse(response),
                mock(WebSocketHandler.class), attributes);
        return new Outcome(accepted, response.getStatus(), attributes);
    }
}
