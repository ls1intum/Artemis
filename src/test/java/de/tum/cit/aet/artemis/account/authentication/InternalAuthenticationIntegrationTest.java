package de.tum.cit.aet.artemis.account.authentication;

import static de.tum.cit.aet.artemis.account.domain.User.IRIS_BOT_LOGIN;
import static de.tum.cit.aet.artemis.account.util.UserFactory.USER_PASSWORD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.LinkedMultiValueMap;

import tools.jackson.core.type.TypeReference;

import de.tum.cit.aet.artemis.account.domain.Authority;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.AuthorityRepository;
import de.tum.cit.aet.artemis.account.security.ArtemisInternalAuthenticationProvider;
import de.tum.cit.aet.artemis.account.service.user.PasswordService;
import de.tum.cit.aet.artemis.account.service.user.UserService;
import de.tum.cit.aet.artemis.account.util.UserFactory;
import de.tum.cit.aet.artemis.admin.service.RateLimitConfigurationService;
import de.tum.cit.aet.artemis.admin.service.RateLimitService;
import de.tum.cit.aet.artemis.core.config.RateLimitConfig;
import de.tum.cit.aet.artemis.core.config.RateLimitingProperties;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.dto.UserDTO;
import de.tum.cit.aet.artemis.core.dto.vm.LoginVM;
import de.tum.cit.aet.artemis.core.dto.vm.ManagedUserVM;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.allowedTools.ToolTokenType;
import de.tum.cit.aet.artemis.core.security.jwt.JWTCookieService;
import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.core.util.CourseFactory;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationJenkinsLocalVCTest;

class InternalAuthenticationIntegrationTest extends AbstractSpringIntegrationJenkinsLocalVCTest {

    private static final String TEST_PREFIX = "internalauth";

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private PasswordService passwordService;

    @Autowired
    private UserService userService;

    @Autowired
    private TokenProvider tokenProvider;

    @Autowired
    private JWTCookieService jwtCookieService;

    @Autowired
    private AuthorityRepository authorityRepository;

    @Autowired
    private ArtemisInternalAuthenticationProvider artemisInternalAuthenticationProvider;

    private User student;

    private static final String USERNAME = TEST_PREFIX + "student1";

    @BeforeEach
    void setUp() {
        jenkinsRequestMockProvider.enableMockingOfRequests();

        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);

        final var userAuthority = new Authority(Role.STUDENT.getAuthority());
        final var adminAuthority = new Authority(Role.ADMIN.getAuthority());
        authorityRepository.saveAll(List.of(userAuthority, adminAuthority));

        student = userTestRepository.findOneWithAuthoritiesByLogin(USERNAME).orElseThrow();
        final var encodedPassword = passwordService.hashPassword(USER_PASSWORD);
        student.setPassword(encodedPassword);
        student.setInternal(true);
        userTestRepository.save(student);
    }

    @Test
    @WithMockUser(username = "ab12cde")
    void registerForCourse_internalAuth_success() throws Exception {
        userUtilService.createAndSaveUser("ab12cde");

        final var pastTimestamp = ZonedDateTime.now().minusDays(5);
        final var futureTimestamp = ZonedDateTime.now().plusDays(5);
        var course1 = CourseFactory.generateCourse(null, pastTimestamp, futureTimestamp, new HashSet<>());
        course1.setEnrollmentEnabled(true);
        course1 = courseRepository.save(course1);
        // enroll endpoint returns Void; verify enrollment via UCR
        request.postWithoutLocation("/api/course/courses/" + course1.getId() + "/enroll", null, HttpStatus.OK, null);
        assertThat(userTestRepository.countByCourseIdAndRole(course1.getId(), CourseRole.STUDENT)).as("User is registered for course as STUDENT").isGreaterThan(0);
    }

    private static LoginVM loginVM(String username, String password) {
        LoginVM loginVM = new LoginVM();
        loginVM.setUsername(username);
        loginVM.setPassword(password);
        loginVM.setRememberMe(false);
        return loginVM;
    }

    private static HttpHeaders browserHeaders() {
        HttpHeaders httpHeaders = new HttpHeaders();
        httpHeaders.add("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/73.0.3683.103 Safari/537.36");
        return httpHeaders;
    }

    /**
     * A refused login has to be answered with 401. Each of the cases below used to end in a 500, because the endpoint only
     * caught {@code BadCredentialsException} while the internal provider signals the others differently: an unknown login
     * ends in a {@code ProviderNotFoundException} (a provider that does not know the user returns null so that the next one
     * can try, and no provider produced a result), a wrong password used to raise an
     * {@code AuthenticationServiceException}, and a deactivated account raises a {@code UserNotActivatedException}.
     */
    @Test
    @WithAnonymousUser
    void testUnknownUserIsRefusedRatherThanCausingAServerError() throws Exception {
        request.postWithoutResponseBody("/api/core/public/authenticate", loginVM(TEST_PREFIX + "nosuchuser", "any-password"), HttpStatus.UNAUTHORIZED, browserHeaders());
    }

    /**
     * An administrator can switch an internal account to external, and the password hash stays in the database. The filter for internal accounts is then the only thing that keeps
     * the old password from signing in, because no other provider checks a password.
     */
    @Test
    @WithAnonymousUser
    void testExternalAccountCannotAuthenticateWithItsOldPassword() throws Exception {
        student.setInternal(false);
        userTestRepository.save(student);

        assertThat(artemisInternalAuthenticationProvider.authenticate(new UsernamePasswordAuthenticationToken(USERNAME, USER_PASSWORD))).isNull();
        assertThat(artemisInternalAuthenticationProvider.authenticate(new UsernamePasswordAuthenticationToken(student.getEmail(), USER_PASSWORD))).isNull();

        MockHttpServletResponse response = request.postWithoutResponseBody("/api/core/public/authenticate", loginVM(USERNAME, USER_PASSWORD), HttpStatus.UNAUTHORIZED,
                browserHeaders());
        assertThat(response.getCookie("jwt")).isNull();
    }

    /**
     * The wrong passwords of one login name are counted whatever the client address: once its budget is used up, further logins for it are answered with 429, also with the
     * correct password and with another spelling of the name, while other accounts are not affected.
     */
    @Test
    @WithAnonymousUser
    void testFailedLoginsOfOneAccountAreThrottled() throws Exception {
        var properties = new RateLimitingProperties();
        properties.setEnabled(true);
        properties.setFailedLoginRequestsPerMinute(2);
        var features = mock(FeatureToggleService.class);
        when(features.isFeatureEnabled(Feature.RateLimit)).thenReturn(true);
        var limiter = new RateLimitService(new RateLimitConfig().localRateLimitProxyManager(), new RateLimitConfigurationService(properties), features);
        Object resource = AopTestUtils.getUltimateTargetObject(applicationContext.getBean("publicUserJwtResource"));
        Object originalLimiter = ReflectionTestUtils.getField(resource, "rateLimitService");
        try {
            ReflectionTestUtils.setField(resource, "rateLimitService", limiter);

            request.postWithoutResponseBody("/api/core/public/authenticate", loginVM(USERNAME, "wrong-password-1"), HttpStatus.UNAUTHORIZED, browserHeaders());
            request.postWithoutResponseBody("/api/core/public/authenticate", loginVM(USERNAME.toUpperCase(Locale.ROOT), "wrong-password-2"), HttpStatus.UNAUTHORIZED,
                    browserHeaders());
            request.postWithoutResponseBody("/api/core/public/authenticate", loginVM(USERNAME, USER_PASSWORD), HttpStatus.TOO_MANY_REQUESTS, browserHeaders());

            request.postWithoutResponseBody("/api/core/public/authenticate", loginVM(TEST_PREFIX + "another-user", "wrong-password"), HttpStatus.UNAUTHORIZED, browserHeaders());
        }
        finally {
            ReflectionTestUtils.setField(resource, "rateLimitService", originalLimiter);
        }
    }

    /**
     * A login that fails after the credentials were accepted gives the reserved token back once. Giving it back twice would restore a token that an earlier wrong password used.
     */
    @Test
    @WithAnonymousUser
    void testAFailureAfterTheCredentialsWereAcceptedGivesTheReservedTokenBackOnlyOnce() throws Exception {
        var properties = new RateLimitingProperties();
        properties.setEnabled(true);
        properties.setFailedLoginRequestsPerMinute(2);
        var features = mock(FeatureToggleService.class);
        when(features.isFeatureEnabled(Feature.RateLimit)).thenReturn(true);
        var limiter = new RateLimitService(new RateLimitConfig().localRateLimitProxyManager(), new RateLimitConfigurationService(properties), features);
        var failingCookieService = mock(JWTCookieService.class);
        doThrow(new IllegalStateException("cookie failed")).when(failingCookieService).buildLoginCookie(anyBoolean(), any());
        Object resource = AopTestUtils.getUltimateTargetObject(applicationContext.getBean("publicUserJwtResource"));
        Object originalLimiter = ReflectionTestUtils.getField(resource, "rateLimitService");
        Object originalCookieService = ReflectionTestUtils.getField(resource, "jwtCookieService");
        try {
            ReflectionTestUtils.setField(resource, "rateLimitService", limiter);

            request.postWithoutResponseBody("/api/core/public/authenticate", loginVM(USERNAME, "wrong-password-1"), HttpStatus.UNAUTHORIZED, browserHeaders());
            ReflectionTestUtils.setField(resource, "jwtCookieService", failingCookieService);
            request.postWithoutResponseBody("/api/core/public/authenticate", loginVM(USERNAME, USER_PASSWORD), HttpStatus.INTERNAL_SERVER_ERROR, browserHeaders());
            ReflectionTestUtils.setField(resource, "jwtCookieService", originalCookieService);

            // One wrong password was counted, so exactly one more is allowed
            request.postWithoutResponseBody("/api/core/public/authenticate", loginVM(USERNAME, "wrong-password-2"), HttpStatus.UNAUTHORIZED, browserHeaders());
            request.postWithoutResponseBody("/api/core/public/authenticate", loginVM(USERNAME, "wrong-password-3"), HttpStatus.TOO_MANY_REQUESTS, browserHeaders());
        }
        finally {
            ReflectionTestUtils.setField(resource, "rateLimitService", originalLimiter);
            ReflectionTestUtils.setField(resource, "jwtCookieService", originalCookieService);
        }
    }

    @Test
    @WithAnonymousUser
    void testWrongPasswordIsRefusedRatherThanCausingAServerError() throws Exception {
        request.postWithoutResponseBody("/api/core/public/authenticate", loginVM(USERNAME, "definitely-the-wrong-password"), HttpStatus.UNAUTHORIZED, browserHeaders());
    }

    @Test
    @WithAnonymousUser
    void testDeactivatedUserIsRefusedRatherThanCausingAServerError() throws Exception {
        User user = userTestRepository.getUserByLoginElseThrow(USERNAME);
        user.setActivated(false);
        userTestRepository.save(user);

        try {
            request.postWithoutResponseBody("/api/core/public/authenticate", loginVM(USERNAME, USER_PASSWORD), HttpStatus.UNAUTHORIZED, browserHeaders());
        }
        finally {
            user.setActivated(true);
            userTestRepository.save(user);
        }
    }

    /**
     * The account the server creates for itself at startup has to be able to log in with the password it was configured
     * with. It could not: the account was stored as external, and the internal provider only authenticates internal users,
     * so the first login on an instance whose admin did not exist yet was refused - with a 500, at that.
     */
    @Test
    @WithAnonymousUser
    void testAFreshlyCreatedInternalAdminCanAuthenticate() throws Exception {
        String adminLogin = TEST_PREFIX + "freshadmin";
        String adminPassword = "a-password-for-the-fresh-admin";
        userService.ensureInternalAdminExists(adminLogin, adminPassword);

        request.postWithoutResponseBody("/api/core/public/authenticate", loginVM(adminLogin, adminPassword), HttpStatus.OK, browserHeaders());
    }

    /**
     * An instance that ran a version which created the admin as an external account keeps an admin whose configured password
     * does not work, and starting the new version alone would not repair it: the account exists, so the update branch runs.
     * The flag is therefore corrected there as well.
     */
    @Test
    @WithAnonymousUser
    void testAnExistingExternalAdminIsRepairedSoItsConfiguredPasswordWorks() throws Exception {
        String adminLogin = TEST_PREFIX + "externaladmin";
        String adminPassword = "a-password-for-the-repaired-admin";
        User externalAdmin = UserFactory.generateActivatedUser(adminLogin);
        externalAdmin.setInternal(false);
        externalAdmin.setPassword(passwordService.hashPassword("some-other-password"));
        userTestRepository.save(externalAdmin);

        userService.ensureInternalAdminExists(adminLogin, adminPassword);

        assertThat(userTestRepository.getUserByLoginElseThrow(adminLogin).isInternal()).isTrue();
        request.postWithoutResponseBody("/api/core/public/authenticate", loginVM(adminLogin, adminPassword), HttpStatus.OK, browserHeaders());
    }

    @Test
    @WithAnonymousUser
    void testJWTAuthentication() throws Exception {
        LoginVM loginVM = new LoginVM();
        loginVM.setUsername(USERNAME);
        loginVM.setPassword(USER_PASSWORD);
        loginVM.setRememberMe(true);

        HttpHeaders httpHeaders = new HttpHeaders();
        httpHeaders.add("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/73.0.3683.103 Safari/537.36");

        MockHttpServletResponse response = request.postWithoutResponseBody("/api/core/public/authenticate", loginVM, HttpStatus.OK, httpHeaders);
        AuthenticationIntegrationTestHelper.authenticationCookieAssertions(response.getCookie("jwt"), false);

        var responseBody = JsonObjectMapper.get().readValue(response.getContentAsString(), new TypeReference<Map<String, Object>>() {
        });
        assertThat(responseBody).doesNotContainKey("access_token");
    }

    @Test
    @WithAnonymousUser
    void testJWTAuthenticationReturnsTheTokenInTheBodyOnlyWhenRequested() throws Exception {
        LoginVM loginVM = new LoginVM();
        loginVM.setUsername(USERNAME);
        loginVM.setPassword(USER_PASSWORD);
        loginVM.setRememberMe(true);

        HttpHeaders httpHeaders = new HttpHeaders();
        httpHeaders.add("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/73.0.3683.103 Safari/537.36");

        MockHttpServletResponse response = request.postWithoutResponseBody("/api/core/public/authenticate?returnToken=true", loginVM, HttpStatus.OK, httpHeaders);
        AuthenticationIntegrationTestHelper.authenticationCookieAssertions(response.getCookie("jwt"), false);

        var responseBody = JsonObjectMapper.get().readValue(response.getContentAsString(), new TypeReference<Map<String, Object>>() {
        });
        String accessToken = responseBody.get("access_token").toString();
        assertThat(tokenProvider.validateTokenForAuthority(accessToken, null)).isTrue();
        assertThat(tokenProvider.getAuthentication(accessToken).getName()).isEqualTo(USERNAME);
        assertThat(accessToken).isEqualTo(response.getCookie("jwt").getValue());
    }

    @Test
    @WithAnonymousUser
    void testJWTAuthenticationWithToolReturnsTheToolTokenInTheBody() throws Exception {
        LoginVM loginVM = new LoginVM();
        loginVM.setUsername(USERNAME);
        loginVM.setPassword(USER_PASSWORD);
        loginVM.setRememberMe(true);

        HttpHeaders httpHeaders = new HttpHeaders();
        httpHeaders.add("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/73.0.3683.103 Safari/537.36");

        // Tools such as Scorpio sign in with the tool parameter only and read the token from the body
        MockHttpServletResponse response = request.postWithoutResponseBody("/api/core/public/authenticate?tool=" + ToolTokenType.SCORPIO, loginVM, HttpStatus.OK, httpHeaders);

        var responseBody = JsonObjectMapper.get().readValue(response.getContentAsString(), new TypeReference<Map<String, Object>>() {
        });
        assertThat(responseBody).containsKey("access_token");
        String token = responseBody.get("access_token").toString();
        assertThat(tokenProvider.validateTokenForAuthority(token, null)).isTrue();
        assertThat(tokenProvider.getAuthentication(token).getName()).isEqualTo(USERNAME);
        assertThat(token).isEqualTo(response.getCookie("jwt").getValue());
        assertThat(tokenProvider.getClaim(token, "tools", String.class).split(",")).contains(ToolTokenType.SCORPIO.toString());
    }

    /**
     * The remember-me flag has to survive the login path, because carrying it in the token is what makes a session
     * extendable. It used to be converted into a token lifetime in {@code JWTCookieService} and then dropped, so no token
     * a real login produced carried the claim and no session was ever extended, while tests that built tokens directly
     * still passed.
     *
     * @param rememberMe what the login form sent
     */
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithAnonymousUser
    void theRememberMeFlagReachesTheIssuedToken(boolean rememberMe) throws Exception {
        LoginVM loginVM = new LoginVM();
        loginVM.setUsername(USERNAME);
        loginVM.setPassword(USER_PASSWORD);
        loginVM.setRememberMe(rememberMe);

        HttpHeaders httpHeaders = new HttpHeaders();
        httpHeaders.add("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/73.0.3683.103 Safari/537.36");
        MockHttpServletResponse response = request.postWithoutResponseBody("/api/core/public/authenticate", loginVM, HttpStatus.OK, httpHeaders);

        assertThat(tokenProvider.isRememberMeSession(response.getCookie("jwt").getValue())).isEqualTo(rememberMe);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testScorpioTokenGeneration() throws Exception {
        ResponseCookie responseCookie = jwtCookieService.buildLoginCookie(true);

        Cookie cookie = new Cookie(responseCookie.getName(), responseCookie.getValue());
        cookie.setMaxAge((int) responseCookie.getMaxAge().toMillis());

        var initialLifetime = tokenProvider.getExpirationDate(cookie.getValue()).getTime() - System.currentTimeMillis();

        LinkedMultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("tool", ToolTokenType.SCORPIO.toString());

        var responseBody = request.performMvcRequest(post("/api/account/tool-token").cookie(cookie).params(params)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();

        AuthenticationIntegrationTestHelper.toolTokenAssertions(tokenProvider, responseBody, initialLifetime, ToolTokenType.SCORPIO);
    }

    @Test
    @WithAnonymousUser
    void testJWTAuthenticationLogoutAnonymous() throws Exception {

        HttpHeaders httpHeaders = new HttpHeaders();
        httpHeaders.add("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/73.0.3683.103 Safari/537.36");

        MockHttpServletResponse response = request.postWithoutResponseBody("/api/core/public/logout", null, HttpStatus.OK, httpHeaders);
        AuthenticationIntegrationTestHelper.authenticationCookieAssertions(response.getCookie("jwt"), true);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testJWTAuthenticationLogout() throws Exception {

        HttpHeaders httpHeaders = new HttpHeaders();
        httpHeaders.add("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/73.0.3683.103 Safari/537.36");

        MockHttpServletResponse response = request.postWithoutResponseBody("/api/core/public/logout", null, HttpStatus.OK, httpHeaders);
        AuthenticationIntegrationTestHelper.authenticationCookieAssertions(response.getCookie("jwt"), true);
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void updateUser_internalAuth_successful() throws Exception {
        // The admin update API does not modify course memberships, which are stored in user_course_role.
        final var managedUserVM = new ManagedUserVM(student);
        managedUserVM.setPassword("12345678");

        final var response = request.putWithResponseBody("/api/account/admin/users", managedUserVM, UserDTO.class, HttpStatus.OK);
        final var updatedUserIndDB = userTestRepository.findOneWithAuthoritiesByLogin(student.getLogin()).orElseThrow();

        assertThat(passwordService.checkPasswordMatch(managedUserVM.getPassword(), updatedUserIndDB.getPassword())).isTrue();

        // Skip passwords for comparison
        updatedUserIndDB.setPassword(null);
        student.setPassword(null);

        assertThat(response.getId()).as("Returned user is equal to sent update").isEqualTo(student.getId());
        assertThat(response.getLogin()).as("Returned user is equal to sent update").isEqualTo(student.getLogin());
        assertThat(student).as("Updated user in DB is equal to sent update").isEqualTo(updatedUserIndDB);
    }

    @Test
    void testAuthenticateWithEmail() {
        // Authenticate using email instead of username
        var authentication = new UsernamePasswordAuthenticationToken(student.getEmail(), USER_PASSWORD);
        var result = artemisInternalAuthenticationProvider.authenticate(authentication);

        assertThat(result).isNotNull();
        assertThat(result.getName()).isEqualTo(student.getLogin());
        assertThat(result.isAuthenticated()).isTrue();
    }

    @Test
    void testAuthenticateWithNonExistentUser() {
        var authentication = new UsernamePasswordAuthenticationToken("nonexistent@example.com", USER_PASSWORD);
        var result = artemisInternalAuthenticationProvider.authenticate(authentication);

        // Should return null for a login without an internal account
        assertThat(result).isNull();
    }

    @Test
    void testAuthenticateWithInactiveUser() {
        // Create a dedicated inactive user to avoid modifying the shared student field
        String inactiveUsername = TEST_PREFIX + "inactive";
        User inactiveUser = userUtilService.createAndSaveUser(inactiveUsername);
        inactiveUser.setPassword(passwordService.hashPassword(USER_PASSWORD));
        inactiveUser.setInternal(true);
        inactiveUser.setActivated(false);
        userTestRepository.save(inactiveUser);

        var authentication = new UsernamePasswordAuthenticationToken(inactiveUsername, USER_PASSWORD);

        assertThatThrownBy(() -> artemisInternalAuthenticationProvider.authenticate(authentication)).hasMessageContaining("was not activated");
    }

    @Test
    void testAuthenticateWithBotUser() {
        String botUsername = IRIS_BOT_LOGIN;
        User botUser = userUtilService.createAndSaveUser(botUsername);
        botUser.setPassword(passwordService.hashPassword(USER_PASSWORD));
        botUser.setInternal(true);
        botUser.setActivated(true);
        userTestRepository.save(botUser);

        var authentication = new UsernamePasswordAuthenticationToken(botUsername, USER_PASSWORD);

        // The type carries the meaning: a bot is refused, which the login endpoint answers with 401. As an
        // AuthenticationServiceException - "the request could not be processed" - it reached the caller as a 500 instead.
        assertThatThrownBy(() -> artemisInternalAuthenticationProvider.authenticate(authentication)).isInstanceOf(BadCredentialsException.class)
                .hasMessageContaining("Bot users cannot authenticate interactively");
    }

    @Test
    void testAuthenticateWithWrongPassword() {
        var authentication = new UsernamePasswordAuthenticationToken(USERNAME, "wrongPassword");

        // The type is what matters: BadCredentialsException is the one the login endpoint answers with 401, where an
        // AuthenticationServiceException reads as "the service broke" and reached the caller as a 500. The message
        // deliberately no longer names the account.
        assertThatThrownBy(() -> artemisInternalAuthenticationProvider.authenticate(authentication)).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void testSupportsUsernamePasswordAuthenticationToken() {
        assertThat(artemisInternalAuthenticationProvider.supports(UsernamePasswordAuthenticationToken.class)).isTrue();
        assertThat(artemisInternalAuthenticationProvider.supports(Object.class)).isFalse();
    }
}
