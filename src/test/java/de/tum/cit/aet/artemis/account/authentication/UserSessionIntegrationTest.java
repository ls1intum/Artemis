package de.tum.cit.aet.artemis.account.authentication;

import static de.tum.cit.aet.artemis.account.util.UserFactory.USER_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import jakarta.servlet.http.Cookie;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.domain.UserSession;
import de.tum.cit.aet.artemis.account.dto.UserDeletionResultStatus;
import de.tum.cit.aet.artemis.account.repository.UserSessionRepository;
import de.tum.cit.aet.artemis.account.service.UserSessionScheduleService;
import de.tum.cit.aet.artemis.account.service.UserSessionService;
import de.tum.cit.aet.artemis.account.service.user.PasswordService;
import de.tum.cit.aet.artemis.account.service.user.UserCreationService;
import de.tum.cit.aet.artemis.account.service.user.UserService;
import de.tum.cit.aet.artemis.account.service.user.deletion.PermanentUserDeletionService;
import de.tum.cit.aet.artemis.account.service.user.deletion.UserDeletionMode;
import de.tum.cit.aet.artemis.account.service.user.deletion.UserDeletionPlanService;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.dto.CredentialRevocationChoiceDTO;
import de.tum.cit.aet.artemis.core.dto.PasswordChangeDTO;
import de.tum.cit.aet.artemis.core.dto.PasswordResetKeyDTO;
import de.tum.cit.aet.artemis.core.dto.vm.LoginVM;
import de.tum.cit.aet.artemis.core.dto.vm.ManagedUserVM;
import de.tum.cit.aet.artemis.core.security.allowedTools.ToolTokenType;
import de.tum.cit.aet.artemis.core.security.jwt.JWTFilter;
import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;
import de.tum.cit.aet.artemis.core.service.WebsocketConnectionService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

/**
 * Follows a session from the login to its end: a token stops working as soon as its session has ended, although its signature and expiration are still valid.
 */
class UserSessionIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String LOGIN = "usersessionstudent1";

    private static final String PROTECTED_ENDPOINT = "/api/account/agent-tokens";

    private static final String SESSIONS = "/api/account/sessions";

    private static final String USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64; rv:146.0) Gecko/20100101 Firefox/146.0";

    /** Unlike {@link #PROTECTED_ENDPOINT}, it accepts tool tokens. */
    private static final String TOOL_ENDPOINT = "/api/course/courses/for-archive";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private PasswordService passwordService;

    @Autowired
    private TokenProvider tokenProvider;

    @Autowired
    private UserSessionRepository userSessionRepository;

    @Autowired
    private UserSessionScheduleService userSessionScheduleService;

    @Autowired
    private FilterChainProxy filterChainProxy;

    @Autowired
    private UserSessionService userSessionService;

    @Autowired
    private WebsocketConnectionService websocketConnectionService;

    @Autowired
    private UserService userService;

    @Autowired
    private UserCreationService userCreationService;

    @Autowired
    private UserDeletionPlanService userDeletionPlanService;

    @Autowired
    private PermanentUserDeletionService permanentUserDeletionService;

    @Autowired
    private JsonMapper jsonMapper;

    private User user;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers("usersession", 2, 0, 0, 0);
        user = userUtilService.getUserByLogin(LOGIN);
        user.setPassword(passwordService.hashPassword(USER_PASSWORD));
        user.setInternal(true);
        user = userTestRepository.save(user);
        userSessionRepository.deleteAllByUserId(user.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithAnonymousUser
    void logoutEndsOnlyTheSessionOfTheRequest(boolean asBearer) throws Exception {
        String token = login();
        String tokenOfOtherLogin = login();
        mvc.perform(authenticated(get(PROTECTED_ENDPOINT), token, asBearer)).andExpect(status().isOk());

        mvc.perform(authenticated(post("/api/core/public/logout"), token, asBearer)).andExpect(status().isOk());

        mvc.perform(authenticated(get(PROTECTED_ENDPOINT), token, asBearer)).andExpect(status().isUnauthorized());
        mvc.perform(authenticated(get("/api/core/public/account"), token, asBearer)).andExpect(status().isNoContent());
        mvc.perform(authenticated(get(PROTECTED_ENDPOINT), tokenOfOtherLogin, asBearer)).andExpect(status().isOk());
        assertThat(userSessionRepository.findById(tokenProvider.getSessionId(token)).orElseThrow().getEndedAt()).isNotNull();
    }

    @Test
    @WithAnonymousUser
    void aTokenOfAnExpiredSessionIsRefused() throws Exception {
        UserSession expired = userSessionRepository.save(new UserSession(user.getId(), Instant.now().minus(Duration.ofDays(2)), Instant.now().minus(Duration.ofDays(1)), null));

        mvc.perform(authenticated(get(PROTECTED_ENDPOINT), tokenOf(expired.getId()), true)).andExpect(status().isUnauthorized());
    }

    /** A browser that is not used any more is signed out when its token expires, so its session must not stay active longer than that. */
    @Test
    @WithAnonymousUser
    void aLoginStartsASessionThatExpiresWithItsToken() throws Exception {
        assertThatSessionExpiresWith(login());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithAnonymousUser
    void aRenewalKeepsTheSessionUntilTheNewTokenExpires(boolean issuedBeforeSessionsWereStored) throws Exception {
        Instant now = Instant.now();
        Instant expiresSoon = now.plusSeconds(120);
        String sessionId = issuedBeforeSessionsWereStored ? null : userSessionService.startSession(LOGIN, now, expiresSoon);

        String renewed = renew(rememberMeToken(expiresSoon, sessionId));

        assertThat(tokenProvider.getExpirationDate(renewed)).isAfter(Date.from(expiresSoon));
        assertThatSessionExpiresWith(renewed);
        // several requests can renew the same token, and the one that ends last does not have to be the latest
        userSessionService.extendSession(tokenProvider.getSessionId(renewed), expiresSoon);
        assertThatSessionExpiresWith(renewed);
    }

    private void assertThatSessionExpiresWith(String token) {
        String sessionId = tokenProvider.getSessionId(token);
        Instant tokenExpiration = tokenProvider.getExpirationDate(token).toInstant();
        assertThat(userSessionRepository.existsByIdAndEndedAtIsNullAndExpiresAtAfter(sessionId, tokenExpiration.minusSeconds(10))).isTrue();
        assertThat(userSessionRepository.existsByIdAndEndedAtIsNullAndExpiresAtAfter(sessionId, tokenExpiration.plusSeconds(10))).isFalse();
    }

    @Test
    @WithAnonymousUser
    void aTokenIssuedBeforeSessionsWereStoredStillWorks() throws Exception {
        mvc.perform(authenticated(get(PROTECTED_ENDPOINT), tokenOf(null), true)).andExpect(status().isOk());
        // there is no session to end, but the logout still has to succeed and clear the cookie
        mvc.perform(authenticated(post("/api/core/public/logout"), tokenOf(null), false)).andExpect(status().isOk()).andExpect(cookie().maxAge(Constants.JWT_COOKIE_NAME, 0));
    }

    @Test
    @WithAnonymousUser
    void aPasswordChangeEndsAllOtherSessions() throws Exception {
        String token = login();
        String tokenOfOtherLogin = login();
        var passwordChange = new PasswordChangeDTO(USER_PASSWORD, "a-new-password-12", null);

        mvc.perform(
                authenticated(post("/api/account/change-password"), token, false).contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(passwordChange)))
                .andExpect(status().isOk());

        mvc.perform(authenticated(get(PROTECTED_ENDPOINT), token, false)).andExpect(status().isOk());
        mvc.perform(authenticated(get(PROTECTED_ENDPOINT), tokenOfOtherLogin, false)).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @EnumSource
    @WithAnonymousUser
    void everySessionEndsWhenTheAccountIsTakenBackOrClosed(AccountEvent event) throws Exception {
        String token = login();
        String tokenOfOtherLogin = login();
        User otherUser = userUtilService.getUserByLogin("usersessionstudent2");
        String sessionOfOtherUser = userSessionRepository.save(new UserSession(otherUser.getId(), Instant.now(), Instant.now().plus(Duration.ofDays(1)), null)).getId();

        switch (event) {
            case PASSWORD_RESET -> {
                PasswordResetKeyDTO resetKey = userService.prepareUserForPasswordReset(user).orElseThrow();
                userService.completePasswordReset("a-new-password-12", resetKey.id(), resetKey.secret(), CredentialRevocationChoiceDTO.none()).orElseThrow();
            }
            case DEACTIVATION -> userCreationService.deactivateUser(user);
            case LOGIN_CHANGE -> {
                User existing = userTestRepository.findByIdWithCourseRolesAndAuthoritiesAndOrganizationsElseThrow(user.getId());
                ManagedUserVM update = new ManagedUserVM(existing);
                update.setLogin("renameduser");
                User renamed = userCreationService.updateUser(existing, update);
                // The old token must stay invalid even when the original login is in use again.
                renamed.setLogin(LOGIN);
                userTestRepository.save(renamed);
            }
            case SOFT_DELETION -> userService.softDeleteUser(LOGIN);
            case PERMANENT_DELETION -> {
                var impact = userDeletionPlanService.createImpact(userTestRepository.findByIdForDeletion(user.getId()).orElseThrow(), UserDeletionMode.ADMIN_FORCED);
                assertThat(permanentUserDeletionService.deleteByAdmin(user.getId(), impact.impactFingerprint(), "an-admin").status()).isEqualTo(UserDeletionResultStatus.DELETED);
            }
        }

        for (String endedToken : List.of(token, tokenOfOtherLogin)) {
            assertThat(userSessionService.isActive(tokenProvider.getSessionId(endedToken))).isFalse();
            mvc.perform(authenticated(get(PROTECTED_ENDPOINT), endedToken, true)).andExpect(status().isUnauthorized());
        }
        assertThat(userSessionService.isActive(sessionOfOtherUser)).as("the session of another user").isTrue();
    }

    private enum AccountEvent {
        PASSWORD_RESET, DEACTIVATION, LOGIN_CHANGE, SOFT_DELETION, PERMANENT_DELETION
    }

    @Test
    @WithAnonymousUser
    void aToolTokenEndsWithTheSessionItWasCreatedFrom() throws Exception {
        String token = login();
        String toolToken = mvc.perform(authenticated(post("/api/account/tool-token").param("tool", "SCORPIO"), token, false)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
        assertThat(tokenProvider.getSessionId(toolToken)).isEqualTo(tokenProvider.getSessionId(token));
        mvc.perform(authenticated(get(TOOL_ENDPOINT), toolToken, true)).andExpect(status().isOk());

        mvc.perform(authenticated(post("/api/core/public/logout"), token, false)).andExpect(status().isOk());

        mvc.perform(authenticated(get(TOOL_ENDPOINT), toolToken, true)).andExpect(status().isUnauthorized());
    }

    @Test
    @WithAnonymousUser
    void logoutDoesNotRenewALegacyCookie() throws Exception {
        String legacy = rememberMeToken(Instant.now().plusSeconds(120), null);
        String otherLogin = login();
        String renewed = renew(legacy);
        mvc.perform(authenticated(post("/api/core/public/logout"), legacy, false)).andExpect(status().isOk()).andExpect(cookie().maxAge(Constants.JWT_COOKIE_NAME, 0));
        mvc.perform(authenticated(get(PROTECTED_ENDPOINT), otherLogin, false)).andExpect(status().isOk());
        mvc.perform(authenticated(get(PROTECTED_ENDPOINT), renewed, false)).andExpect(status().isUnauthorized());
    }

    @Test
    @WithAnonymousUser
    void aToolTokenSharesTheSessionStartedByTheSameRequest() throws Exception {
        String legacy = rememberMeToken(Instant.now().plusSeconds(120), null);
        var response = mvc.perform(authenticated(post("/api/account/tool-token").param("tool", "SCORPIO"), legacy, false)).andExpect(status().isOk()).andReturn().getResponse();
        String renewed = response.getCookie(Constants.JWT_COOKIE_NAME).getValue();
        String toolToken = response.getContentAsString();
        assertThat(tokenProvider.getSessionId(toolToken)).isNotNull().isEqualTo(tokenProvider.getSessionId(renewed));

        mvc.perform(authenticated(post("/api/core/public/logout"), renewed, false)).andExpect(status().isOk());
        mvc.perform(authenticated(get(TOOL_ENDPOINT), toolToken, true)).andExpect(status().isUnauthorized());
    }

    @Test
    @WithAnonymousUser
    void repeatedRenewalsOfTheSameLegacyCookieShareTheLogout() throws Exception {
        // The filter caches the refusal below. Use a distinct expiry so other tests in the same second cannot issue the same token.
        String legacy = rememberMeToken(Instant.now().plusSeconds(90), null);
        String first = renew(legacy);
        String second = renew(legacy);
        assertThat(tokenProvider.getSessionId(first)).isNotNull().isEqualTo(tokenProvider.getSessionId(second));
        assertThat(userSessionService.findActiveSessions(user.getId())).extracting(UserSession::getClientName).contains("Mozilla Firefox, Linux");

        mvc.perform(authenticated(post("/api/core/public/logout"), first, false)).andExpect(status().isOk());
        mvc.perform(authenticated(get(PROTECTED_ENDPOINT), second, false)).andExpect(status().isUnauthorized());
        // The original token remains valid until expiry, but must never reopen the ended session.
        mvc.perform(authenticated(get(PROTECTED_ENDPOINT), legacy, false)).andExpect(status().isOk()).andExpect(cookie().doesNotExist(Constants.JWT_COOKIE_NAME));
    }

    @Test
    void concurrentLegacyRenewalsNeverReplaceTheSession() throws Exception {
        Instant now = Instant.now();
        Instant expires = now.plus(Duration.ofHours(1));
        String digest = UUID.randomUUID().toString().replace("-", "").repeat(2);
        var ready = new CyclicBarrier(2);
        Callable<String> renew = () -> {
            ready.await(10, TimeUnit.SECONDS);
            return userSessionService.sessionForLegacyToken(digest, LOGIN, now, expires);
        };
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(renew);
            var second = executor.submit(renew);
            assertThat(first.get(30, TimeUnit.SECONDS)).isEqualTo(digest);
            assertThat(second.get(30, TimeUnit.SECONDS)).isEqualTo(digest);
        }
        userSessionService.endSession(digest);
        assertThat(userSessionService.sessionForLegacyToken(digest, LOGIN, now, expires)).isNull();
        assertThat(userSessionService.isActive(digest)).isFalse();
    }

    private String renew(String token) throws Exception {
        return mvc.perform(authenticated(get(PROTECTED_ENDPOINT), token, false).header(HttpHeaders.USER_AGENT, USER_AGENT)).andExpect(status().isOk())
                .andExpect(cookie().exists(Constants.JWT_COOKIE_NAME)).andReturn().getResponse().getCookie(Constants.JWT_COOKIE_NAME).getValue();
    }

    @Test
    @WithAnonymousUser
    void aUserSeesAndEndsOnlyTheirOwnActiveSessions() throws Exception {
        String token = login();
        String tokenOfOtherLogin = login();
        String otherSessionId = tokenProvider.getSessionId(tokenOfOtherLogin);
        Instant now = Instant.now();
        userSessionRepository.save(new UserSession(user.getId(), now.minus(Duration.ofDays(2)), now.minus(Duration.ofDays(1)), null));
        User otherUser = userUtilService.getUserByLogin("usersessionstudent2");
        String sessionOfOtherUser = userSessionRepository.save(new UserSession(otherUser.getId(), now, now.plus(Duration.ofDays(1)), null)).getId();

        mvc.perform(authenticated(get(SESSIONS), token, false)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(otherSessionId)).andExpect(jsonPath("$[0].current").value(false)).andExpect(jsonPath("$[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$[0].clientName").value("Mozilla Firefox, Linux")).andExpect(jsonPath("$[1].id").value(tokenProvider.getSessionId(token)))
                .andExpect(jsonPath("$[1].current").value(true));

        mvc.perform(authenticated(delete(SESSIONS + "/" + sessionOfOtherUser), token, false)).andExpect(status().isNotFound());
        assertThat(userSessionService.isActive(sessionOfOtherUser)).isTrue();

        mvc.perform(authenticated(delete(SESSIONS + "/" + otherSessionId), token, false)).andExpect(status().isNoContent());
        mvc.perform(authenticated(get(PROTECTED_ENDPOINT), tokenOfOtherLogin, false)).andExpect(status().isUnauthorized());
        mvc.perform(authenticated(get(SESSIONS), token, false)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].current").value(true));
    }

    @Test
    @WithAnonymousUser
    void logoutWithTheReplacementToolCookieEndsTheOriginalLogin() throws Exception {
        String login = login();
        var exchange = post("/api/account/tool-token").param("tool", ToolTokenType.SCORPIO.toString()).param("as-cookie", "true");
        var response = mvc.perform(authenticated(exchange, login, false)).andExpect(status().isOk()).andReturn().getResponse();
        String replacement = response.getCookie(Constants.JWT_COOKIE_NAME).getValue();
        assertThat(tokenProvider.getSessionId(replacement)).isEqualTo(tokenProvider.getSessionId(login));
        mvc.perform(authenticated(post("/api/core/public/logout"), replacement, false)).andExpect(status().isOk());
        mvc.perform(authenticated(get(PROTECTED_ENDPOINT), login, false)).andExpect(status().isUnauthorized());
    }

    @Test
    @WithAnonymousUser
    void aUserEndsAllTheirSessions() throws Exception {
        String token = login();
        String tokenOfOtherLogin = login();

        mvc.perform(authenticated(delete(SESSIONS), token, false)).andExpect(status().isNoContent());

        mvc.perform(authenticated(get(PROTECTED_ENDPOINT), token, false)).andExpect(status().isUnauthorized());
        mvc.perform(authenticated(get(PROTECTED_ENDPOINT), tokenOfOtherLogin, false)).andExpect(status().isUnauthorized());
    }

    /** A tool token can only do what its tool needs, which does not include signing the user out elsewhere. */
    @Test
    @WithAnonymousUser
    void aToolTokenCannotSeeOrEndSessions() throws Exception {
        String toolToken = mvc.perform(authenticated(post("/api/account/tool-token").param("tool", "SCORPIO"), login(), false)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();

        mvc.perform(authenticated(get(SESSIONS), toolToken, true)).andExpect(status().isForbidden());
        mvc.perform(authenticated(delete(SESSIONS), toolToken, true)).andExpect(status().isForbidden());
    }

    @Test
    @WithAnonymousUser
    void endingSessionsClosesTheirWebsocketConnections() throws Exception {
        String sessionId = tokenProvider.getSessionId(login());
        String otherSessionId = tokenProvider.getSessionId(login());
        WebSocketSession connection = mock(WebSocketSession.class);
        WebSocketSession connectionOfOtherSession = mock(WebSocketSession.class);
        websocketConnectionService.add(sessionId, connection);
        websocketConnectionService.add(otherSessionId, connectionOfOtherSession);

        userSessionService.endSessions(user.getId(), otherSessionId);
        verify(connection, timeout(5000)).close(CloseStatus.POLICY_VIOLATION);
        verify(connectionOfOtherSession, never()).close(any());

        userSessionService.endSession(otherSessionId);
        verify(connectionOfOtherSession, timeout(5000)).close(CloseStatus.POLICY_VIOLATION);
    }

    /** Telling the other nodes takes long if the shared data store does not answer. A logout must not wait for that. */
    @Test
    void endingASessionDoesNotWaitUntilItsConnectionsAreClosed() throws Exception {
        String sessionId = userSessionService.startSession(LOGIN, Instant.now(), Instant.now().plus(Duration.ofHours(1)));
        var sessionHasEnded = new CountDownLatch(1);
        var closedAfterwards = new CompletableFuture<Boolean>();
        WebSocketSession connection = mock(WebSocketSession.class);
        doAnswer(_ -> closedAfterwards.complete(sessionHasEnded.await(5, TimeUnit.SECONDS))).when(connection).close(any());
        websocketConnectionService.add(sessionId, connection);

        userSessionService.endSession(sessionId);
        sessionHasEnded.countDown();

        assertThat(closedAfterwards.get(30, TimeUnit.SECONDS)).isTrue();
    }

    /** A connection can outlive its session until the nightly cleanup. */
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void endingAllSessionsClosesTheConnectionOfAnExpiredSession(boolean isAccountDeleted) throws Exception {
        Instant now = Instant.now();
        String expired = userSessionRepository.save(new UserSession(user.getId(), now.minus(Duration.ofDays(2)), now.minus(Duration.ofHours(1)), null)).getId();
        WebSocketSession connection = mock(WebSocketSession.class);
        websocketConnectionService.add(expired, connection);

        if (isAccountDeleted) {
            userSessionService.deleteSessions(user.getId());
        }
        else {
            userSessionService.endSessions(user.getId(), null);
        }

        verify(connection, timeout(5000)).close(CloseStatus.POLICY_VIOLATION);
    }

    /** The filter reads the session from the database, and a rotation in it starts one for an older token, so it must not run twice. */
    @Test
    void aRequestPassesTheTokenFilterOnce() {
        assertThat(filterChainProxy.getFilters(PROTECTED_ENDPOINT)).filteredOn(JWTFilter.class::isInstance).hasSize(1);
    }

    @Test
    void theCleanupKeepsAnEndedSessionUntilItExpires() throws Exception {
        Instant now = Instant.now();
        String expired = userSessionRepository.save(new UserSession(user.getId(), now.minus(Duration.ofDays(2)), now.minus(Duration.ofDays(1)), null)).getId();
        String ended = userSessionRepository.save(new UserSession(user.getId(), now, now.plus(Duration.ofDays(1)), null)).getId();
        userSessionRepository.endById(ended, now);
        String endedAndExpired = userSessionRepository.save(new UserSession(user.getId(), now.minus(Duration.ofDays(2)), now.minus(Duration.ofDays(1)), null)).getId();
        userSessionRepository.endById(endedAndExpired, now);
        WebSocketSession connectionOfExpiredSession = mock(WebSocketSession.class);
        websocketConnectionService.add(expired, connectionOfExpiredSession);
        WebSocketSession connectionOfEndedAndExpiredSession = mock(WebSocketSession.class);
        websocketConnectionService.add(endedAndExpired, connectionOfEndedAndExpiredSession);
        // still open because this node missed that the session ended
        WebSocketSession connectionOfEndedSession = mock(WebSocketSession.class);
        websocketConnectionService.add(ended, connectionOfEndedSession);

        userSessionScheduleService.deleteExpiredSessions();

        verify(connectionOfExpiredSession, timeout(5000)).close(CloseStatus.POLICY_VIOLATION);
        verify(connectionOfEndedAndExpiredSession, timeout(5000)).close(CloseStatus.POLICY_VIOLATION);
        verify(connectionOfEndedSession, timeout(5000)).close(CloseStatus.POLICY_VIOLATION);

        assertThat(userSessionRepository.existsById(expired)).isFalse();
        assertThat(userSessionRepository.existsById(endedAndExpired)).isFalse();
        assertThat(userSessionRepository.existsById(ended)).isTrue();
    }

    private String login() throws Exception {
        LoginVM loginVM = new LoginVM();
        loginVM.setUsername(LOGIN);
        loginVM.setPassword(USER_PASSWORD);
        loginVM.setRememberMe(true);
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.USER_AGENT, USER_AGENT);
        return request.postWithoutResponseBody("/api/core/public/authenticate", loginVM, HttpStatus.OK, headers).getCookie(Constants.JWT_COOKIE_NAME).getValue();
    }

    private String tokenOf(String sessionId) {
        var authentication = new UsernamePasswordAuthenticationToken(LOGIN, "token", List.of(new SimpleGrantedAuthority("ROLE_USER")));
        return tokenProvider.createToken(authentication, Duration.ofHours(1).toMillis(), null, false, sessionId);
    }

    /** A token of a login with "remember me". The next request renews it if it expires soon. */
    private String rememberMeToken(Instant expiresAt, @Nullable String sessionId) {
        var authentication = new UsernamePasswordAuthenticationToken(LOGIN, "token", List.of(new SimpleGrantedAuthority("ROLE_USER")));
        return tokenProvider.createToken(authentication, new Date(), Date.from(expiresAt), null, false, null, false, true, sessionId);
    }

    private static MockHttpServletRequestBuilder authenticated(MockHttpServletRequestBuilder builder, String token, boolean asBearer) {
        // MockMvc would otherwise carry the authentication of an earlier request on this thread into this one, which a server never does
        TestSecurityContextHolder.clearContext();
        return asBearer ? builder.header(HttpHeaders.AUTHORIZATION, Constants.BEARER_PREFIX + token) : builder.cookie(new Cookie(Constants.JWT_COOKIE_NAME, token));
    }
}
