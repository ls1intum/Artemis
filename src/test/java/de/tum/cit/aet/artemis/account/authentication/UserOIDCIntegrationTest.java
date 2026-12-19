package de.tum.cit.aet.artemis.account.authentication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.thymeleaf.TemplateEngine;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import de.tum.cit.aet.artemis.account.config.OIDCConstants;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.account.security.OIDCAuthenticationFailureHandler;
import de.tum.cit.aet.artemis.account.security.OIDCAuthenticationSuccessHandler;
import de.tum.cit.aet.artemis.account.security.OIDCService;
import de.tum.cit.aet.artemis.account.service.ArtemisSuccessfulLoginService;
import de.tum.cit.aet.artemis.account.service.OIDCExchangeCodeService;
import de.tum.cit.aet.artemis.account.service.ldap.LdapUserDto;
import de.tum.cit.aet.artemis.account.service.ldap.LdapUserService;
import de.tum.cit.aet.artemis.account.service.user.PasswordService;
import de.tum.cit.aet.artemis.account.service.user.UserCreationService;
import de.tum.cit.aet.artemis.core.dto.vm.LoginVM;
import de.tum.cit.aet.artemis.core.exception.EmailAlreadyUsedException;
import de.tum.cit.aet.artemis.core.security.jwt.JWTCookieService;
import de.tum.cit.aet.artemis.core.security.jwt.TokenProvider;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationLocalVCSamlTest;

/**
 * Integrated business-logic tests for OIDC Authentication and JIT provisioning features.
 * Bypasses network filter restrictions by executing the OIDCService module directly.
 */
class UserOIDCIntegrationTest extends AbstractSpringIntegrationLocalVCSamlTest {

    private static final String STUDENT_NAME = "student_oidc_test";

    private static final String STUDENT_PASSWORD = "test1234";

    private static final String STUDENT_REGISTRATION_NUMBER = "12345678";

    private static final String OTHER_STUDENT_NAME = "other_student_oidc_test";

    @Autowired
    private UserCreationService userCreationService;

    @Autowired
    private PasswordService passwordService;

    @Autowired
    private JWTCookieService jwtCookieService;

    @Autowired
    private ArtemisSuccessfulLoginService artemisSuccessfulLoginService;

    @Autowired
    private TemplateEngine templateEngine;

    @Autowired
    private TokenProvider tokenProvider;

    private OIDCService oidcService;

    private OIDCExchangeCodeService oidcExchangeCodeService;

    private OIDCAuthenticationSuccessHandler successHandler;

    private OIDCAuthenticationFailureHandler failureHandler;

    private LdapUserService ldapUserServiceMock;

    @BeforeEach
    void initManualMocks() {
        ldapUserServiceMock = mock(LdapUserService.class);
        oidcExchangeCodeService = mock(OIDCExchangeCodeService.class);
        oidcService = createOidcService(userTestRepository);

        successHandler = new OIDCAuthenticationSuccessHandler(jwtCookieService, userTestRepository, artemisSuccessfulLoginService, oidcExchangeCodeService, templateEngine);
        failureHandler = new OIDCAuthenticationFailureHandler(templateEngine);
        ReflectionTestUtils.setField(successHandler, "usernameClaimKey", "preferred_username");
    }

    @AfterEach
    void clearTestData() {
        userTestRepository.findOneByLogin(STUDENT_NAME).ifPresent(userTestRepository::delete);
        userTestRepository.findOneByLogin(OTHER_STUDENT_NAME).ifPresent(userTestRepository::delete);
        TestSecurityContextHolder.clearContext();
    }

    @Test
    void testValidOidcRegistration() {
        assertStudentNotExists();

        oidcService.loadUser(createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName")));

        assertStudentExists();
        assertRegistrationNumber(STUDENT_REGISTRATION_NUMBER);
    }

    @Test
    void testOidcRegistrationWithLdapFallback() {
        assertStudentNotExists();

        // 1. IdP provided no registration number
        Map<String, Object> claimsWithoutMatriculation = createClaimsMap(null, "FirstName", "LastName");
        claimsWithoutMatriculation.remove("matriculation_number");

        // 2. User which will be returned from LdapService
        LdapUserDto mockLdapUser = new LdapUserDto().login(STUDENT_NAME).registrationNumber(STUDENT_REGISTRATION_NUMBER).firstName("FirstName").lastName("LastName")
                .email(STUDENT_NAME + "@artemis.local");

        when(ldapUserServiceMock.loadUserDetailsFromLdap(STUDENT_NAME)).thenReturn(mockLdapUser);

        // 3. Start authentication
        oidcService.loadUser(createMockUserRequest(claimsWithoutMatriculation));

        // 4. Verify that user is created and registration number is fetched from ldap
        assertStudentExists();
        assertRegistrationNumber(STUDENT_REGISTRATION_NUMBER);

        // 5. Verify ldapUserService was used only 1 time
        verify(ldapUserServiceMock, times(1)).loadUserDetailsFromLdap(STUDENT_NAME);
    }

    @Test
    void testValidOidcLogin() {
        assertStudentNotExists();

        String identifyingEmail = STUDENT_NAME + "@other.domain.invalid";
        createUser(identifyingEmail);
        assertStudentExists();

        oidcService.loadUser(createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName")));

        assertStudentExists();
        assertThat(userUtilService.getUserByLogin(STUDENT_NAME).getEmail()).as("Email synchronizes with identity provider").isEqualTo(STUDENT_NAME + "@artemis.local");
    }

    @Test
    void testRepeatedOidcLoginWithMixedCaseUsernameClaim() {
        assertStudentNotExists();
        Map<String, Object> mixedCaseClaims = createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName");
        mixedCaseClaims.put("preferred_username", STUDENT_NAME.toUpperCase(Locale.ENGLISH));

        // The claim is stored lowercase, so a second login has to find the account the first one created rather than
        // trying to create it again and failing on the email that is already taken.
        oidcService.loadUser(createMockUserRequest(mixedCaseClaims));
        assertStudentExists();

        // Before the login was canonicalized this second call created the account again and failed on the email that the
        // first one had already taken.
        assertThatCode(() -> oidcService.loadUser(createMockUserRequest(mixedCaseClaims))).doesNotThrowAnyException();

        assertStudentExists();
        assertThat(userTestRepository.findOneByLogin(STUDENT_NAME.toUpperCase(Locale.ENGLISH))).as("no account is stored under the uncanonicalized claim").isEmpty();
    }

    @Test
    void testOidcSuccessHandlerResolvesMixedCaseUsernameClaim() throws Exception {
        Map<String, Object> mixedCaseClaims = createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName");
        mixedCaseClaims.put("preferred_username", "Student_OIDC_Test");

        OidcUser oidcUser = oidcService.loadUser(createMockUserRequest(mixedCaseClaims));
        var authentication = new OAuth2AuthenticationToken(oidcUser, oidcUser.getAuthorities(), "oidc");

        MockHttpServletResponse response = new MockHttpServletResponse();
        successHandler.onAuthenticationSuccess(new MockHttpServletRequest(), response, authentication);

        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).isNotNull();
    }

    @Test
    void testOidcRegistrationRejectsEmailUsedByAnotherAccount() {
        createOtherUser(STUDENT_NAME + "@artemis.local");

        assertThatExceptionOfType(EmailAlreadyUsedException.class)
                .isThrownBy(() -> oidcService.loadUser(createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName"))));

        assertStudentNotExists();
    }

    @Test
    void testOidcUpdateRejectsEmailUsedByAnotherAccount() {
        String originalEmail = STUDENT_NAME + "@other.domain.invalid";
        createUser(originalEmail);
        createOtherUser(STUDENT_NAME + "@artemis.local");

        assertThatExceptionOfType(EmailAlreadyUsedException.class)
                .isThrownBy(() -> oidcService.loadUser(createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName"))));

        assertThat(userUtilService.getUserByLogin(STUDENT_NAME).getEmail()).isEqualTo(originalEmail);
    }

    @Test
    void testOidcUpdateUserData() {
        assertStudentNotExists();

        String identifyingEmail = STUDENT_NAME + "@other.domain.invalid";
        createUser(identifyingEmail);
        assertStudentExists();

        oidcService.loadUser(createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName")));
        assertStudentExists();
        assertThat(userUtilService.getUserByLogin(STUDENT_NAME).getFirstName()).isEqualTo("FirstName");
        assertThat(userUtilService.getUserByLogin(STUDENT_NAME).getLastName()).isEqualTo("LastName");

        oidcService.loadUser(createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "NewFirstName", "NewLastName")));
        assertThat(userUtilService.getUserByLogin(STUDENT_NAME).getFirstName()).isEqualTo("NewFirstName");
        assertThat(userUtilService.getUserByLogin(STUDENT_NAME).getLastName()).isEqualTo("NewLastName");
    }

    @Test
    void testOidcUpdateSyncsMatriculationNumber() {
        createUser(STUDENT_NAME + "@other.domain.invalid");
        assertRegistrationNumber(null);

        oidcService.loadUser(createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName")));
        assertRegistrationNumber(STUDENT_REGISTRATION_NUMBER);

        oidcService.loadUser(createMockUserRequest(createClaimsMap("87654321", "FirstName", "LastName")));
        assertRegistrationNumber("87654321");
    }

    @Test
    void testOidcUpdateKeepsMatriculationNumberWhenClaimIsMissingOrBlank() {
        createUser(STUDENT_NAME + "@other.domain.invalid");
        oidcService.loadUser(createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName")));
        assertRegistrationNumber(STUDENT_REGISTRATION_NUMBER);

        Map<String, Object> claimsWithoutMatriculation = createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName");
        claimsWithoutMatriculation.remove("matriculation_number");
        oidcService.loadUser(createMockUserRequest(claimsWithoutMatriculation));
        assertRegistrationNumber(STUDENT_REGISTRATION_NUMBER);

        oidcService.loadUser(createMockUserRequest(createClaimsMap("  ", "FirstName", "LastName")));
        assertRegistrationNumber(STUDENT_REGISTRATION_NUMBER);
    }

    @Test
    void testOidcUpdateSkipsMatriculationNumberUsedByAnotherAccount() {
        createUser(STUDENT_NAME + "@other.domain.invalid");
        createOtherUser(OTHER_STUDENT_NAME + "@other.domain.invalid");
        User otherUser = userTestRepository.findOneByLogin(OTHER_STUDENT_NAME).orElseThrow();
        otherUser.setRegistrationNumber(STUDENT_REGISTRATION_NUMBER);
        userTestRepository.save(otherUser);

        // the login must still succeed: the unique constraint on the registration number may not turn a name sync into a failed login
        assertThatCode(() -> oidcService.loadUser(createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName")))).doesNotThrowAnyException();

        assertThat(userUtilService.getUserByLogin(STUDENT_NAME).getFirstName()).isEqualTo("FirstName");
        assertRegistrationNumber(null);
        assertThat(userUtilService.getUserByLogin(OTHER_STUDENT_NAME).getRegistrationNumber()).isEqualTo(STUDENT_REGISTRATION_NUMBER);
    }

    @Test
    void testOidcUpdateRecoversWhenAnotherAccountClaimsTheMatriculationNumberConcurrently() {
        createUser(STUDENT_NAME + "@other.domain.invalid");
        createOtherUser(OTHER_STUDENT_NAME + "@other.domain.invalid");
        User otherUser = userTestRepository.findOneByLogin(OTHER_STUDENT_NAME).orElseThrow();
        otherUser.setRegistrationNumber(STUDENT_REGISTRATION_NUMBER);
        userTestRepository.save(otherUser);

        // The ownership lookup of the signing-in account still sees the number as free, as if the other account had claimed it right after the lookup.
        // The save then hits the unique constraint. Every later lookup sees the real state.
        UserRepository racingRepository = mock(UserRepository.class, AdditionalAnswers.delegatesTo(userTestRepository));
        doReturn(Optional.empty()).doCallRealMethod().when(racingRepository).findUserWithAuthoritiesByRegistrationNumber(STUDENT_REGISTRATION_NUMBER);
        OIDCService racingOidcService = createOidcService(racingRepository);

        assertThatCode(() -> racingOidcService.loadUser(createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName")))).doesNotThrowAnyException();

        // the contested number is skipped and the other profile updates are kept
        User signedInUser = userUtilService.getUserByLogin(STUDENT_NAME);
        assertThat(signedInUser.getFirstName()).isEqualTo("FirstName");
        assertThat(signedInUser.getLastName()).isEqualTo("LastName");
        assertThat(signedInUser.getRegistrationNumber()).isNull();
        assertThat(userUtilService.getUserByLogin(OTHER_STUDENT_NAME).getRegistrationNumber()).isEqualTo(STUDENT_REGISTRATION_NUMBER);
    }

    @Test
    void testOidcUpdateRefusesAnAccountThatBecameInternalBeforeTheReloadAfterAMatriculationNumberConflict() {
        createUser(STUDENT_NAME + "@other.domain.invalid");
        createOtherUser(OTHER_STUDENT_NAME + "@other.domain.invalid");
        User otherUser = userTestRepository.findOneByLogin(OTHER_STUDENT_NAME).orElseThrow();
        otherUser.setRegistrationNumber(STUDENT_REGISTRATION_NUMBER);
        userTestRepository.save(otherUser);

        // The save hits the unique constraint as in the test above. The account that is reloaded afterwards has become an internal one in the meantime.
        UserRepository racingRepository = mock(UserRepository.class, AdditionalAnswers.delegatesTo(userTestRepository));
        doReturn(Optional.empty()).doCallRealMethod().when(racingRepository).findUserWithAuthoritiesByRegistrationNumber(STUDENT_REGISTRATION_NUMBER);
        doAnswer(invocation -> userTestRepository.findOneWithAuthoritiesByLogin(STUDENT_NAME)).doAnswer(invocation -> {
            User reloaded = userTestRepository.findOneWithAuthoritiesByLogin(STUDENT_NAME).orElseThrow();
            reloaded.setInternal(true);
            return Optional.of(reloaded);
        }).when(racingRepository).findOneWithAuthoritiesByLogin(STUDENT_NAME);
        OIDCService racingOidcService = createOidcService(racingRepository);

        assertThatExceptionOfType(OAuth2AuthenticationException.class)
                .isThrownBy(() -> racingOidcService.loadUser(createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "ChangedFirstName", "LastName"))))
                .matches(ex -> "internal_account".equals(ex.getError().getErrorCode()));

        // no claim reached the stored account
        assertThat(userUtilService.getUserByLogin(STUDENT_NAME).getFirstName()).isNotEqualTo("ChangedFirstName");
    }

    @Test
    void testOidcUpdateRethrowsSaveFailureThatIsNotAMatriculationNumberConflict() {
        createUser(STUDENT_NAME + "@other.domain.invalid");

        UserRepository failingRepository = mock(UserRepository.class, AdditionalAnswers.delegatesTo(userTestRepository));
        doThrow(new DataIntegrityViolationException("another constraint")).when(failingRepository).save(any(User.class));
        OIDCService failingOidcService = createOidcService(failingRepository);

        // nobody else owns the number, so the failure cannot be blamed on it and must not be swallowed
        assertThatExceptionOfType(DataIntegrityViolationException.class)
                .isThrownBy(() -> failingOidcService.loadUser(createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName"))));

        assertRegistrationNumber(null);
    }

    @Test
    void testOidcLoginLogsClaimNamesButNoClaimValues() {
        String message = captureClaimLogMessage(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName"));

        assertThat(message).contains("[email, family_name, given_name, matriculation_number, preferred_username, sub] in the ID token", "and [] in the userinfo response",
                "'matriculation_number' is present");
        // the values are personal data and must never reach the log, and the login is the value of the username claim
        assertThat(message).doesNotContain(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName", STUDENT_NAME, STUDENT_NAME + "@artemis.local");
    }

    @Test
    void testOidcLoginLogsMissingMatriculationClaim() {
        Map<String, Object> claimsWithoutMatriculation = createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName");
        claimsWithoutMatriculation.remove("matriculation_number");

        String message = captureClaimLogMessage(claimsWithoutMatriculation);

        assertThat(message).contains("[email, family_name, given_name, preferred_username, sub] in the ID token", "'matriculation_number' is missing or blank");
    }

    @Test
    void testPasswordLoginAfterOidcRegistration() throws Exception {
        assertStudentNotExists();

        oidcService.loadUser(createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName")));
        assertStudentExists();

        User student = userTestRepository.findOneWithAuthoritiesByLogin(STUDENT_NAME).orElseThrow();
        student.setPassword(passwordService.hashPassword(STUDENT_PASSWORD));
        student.setInternal(true); // OIDC users are external by default; make internal for password auth test
        userTestRepository.saveAndFlush(student);

        HttpHeaders httpHeaders = new HttpHeaders();
        httpHeaders.add("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7)");

        request.postWithoutResponseBody("/api/core/public/authenticate", createLoginVM(), HttpStatus.OK, httpHeaders);
    }

    @Test
    void testOidcLogin_withRememberMeTrue_issuesLongTermCookie() throws Exception {
        assertStudentNotExists();
        createUser(STUDENT_NAME + "@artemis.local");

        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        withAuthorizationRequest(request, Map.of(OIDCConstants.OIDC_REMEMBER_ME_ATTRIBUTE, true));

        var mockUserRequest = createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName"));
        var oidcUser = oidcService.loadUser(mockUserRequest);
        var auth = new OAuth2AuthenticationToken(oidcUser, oidcUser.getAuthorities(), "oidc");

        successHandler.onAuthenticationSuccess(request, response, auth);

        String cookieHeader = response.getHeader(HttpHeaders.SET_COOKIE);
        assertThat(cookieHeader).isNotNull();
        assertThat(cookieHeader).contains("Max-Age=" + tokenProvider.getTokenValidity(true) / 1000);
    }

    @Test
    void testOidcLogin_withRememberMeFalse_issuesShortTermCookie() throws Exception {
        assertStudentNotExists();
        createUser(STUDENT_NAME + "@artemis.local");

        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        withAuthorizationRequest(request, Map.of(OIDCConstants.OIDC_REMEMBER_ME_ATTRIBUTE, false));

        var mockUserRequest = createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName"));
        var oidcUser = oidcService.loadUser(mockUserRequest);
        var auth = new OAuth2AuthenticationToken(oidcUser, oidcUser.getAuthorities(), "oidc");

        successHandler.onAuthenticationSuccess(request, response, auth);

        String cookieHeader = response.getHeader(HttpHeaders.SET_COOKIE);
        assertThat(cookieHeader).isNotNull();
        assertThat(cookieHeader).contains("Max-Age=" + tokenProvider.getTokenValidity(false) / 1000);
    }

    @Test
    void testOidcLogin_withRedirectVsCode_generatesExchangeCodeAndRedirectsToVsCode() throws Exception {
        assertStudentNotExists();
        createUser(STUDENT_NAME + "@artemis.local");

        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        // Valid 43-character S256 code challenge (RFC 7636)
        String expectedChallenge = "E9Melhoa2OwvFrGMTJguCH5A_lUhKw6YGzaWzkTCdcM";
        withAuthorizationRequest(request, Map.of(OIDCConstants.OIDC_REDIRECT_TARGET_ATTRIBUTE, "vscode", OIDCConstants.OIDC_CODE_CHALLENGE_ATTRIBUTE, expectedChallenge));

        String expectedCode = "mock-exchange-code-123";
        when(oidcExchangeCodeService.isValidCodeChallenge(expectedChallenge)).thenReturn(true);
        when(oidcExchangeCodeService.storeJwtAndGenerateCode(anyString(), anyString())).thenReturn(expectedCode);

        // Construct OidcUser directly to keep the handler test focused
        Map<String, Object> claims = createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName");
        OidcIdToken idToken = new OidcIdToken("mock-raw-id-token-string", Instant.now(), Instant.now().plusSeconds(3600), claims);
        OidcUser oidcUser = new DefaultOidcUser(Set.of(new SimpleGrantedAuthority("ROLE_USER")), idToken, "preferred_username");
        var auth = new OAuth2AuthenticationToken(oidcUser, oidcUser.getAuthorities(), "oidc");

        successHandler.onAuthenticationSuccess(request, response, auth);

        // 1. Verify redirect URL
        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getContentAsString()).contains("vscode://aet-tum.iris-thaumantias/auth-callback?code=" + expectedCode);
        assertCallbackPageScriptIsAllowedByItsOwnPolicy(response);

        // 2. Verify exact JWT token and challenge passed to exchange-code service
        ArgumentCaptor<String> jwtCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> challengeCaptor = ArgumentCaptor.forClass(String.class);
        verify(oidcExchangeCodeService, times(1)).storeJwtAndGenerateCode(jwtCaptor.capture(), challengeCaptor.capture());
        String storedJwt = jwtCaptor.getValue();
        assertThat(storedJwt).isNotNull().isNotBlank();
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).contains(storedJwt);
        assertThat(challengeCaptor.getValue()).isEqualTo(expectedChallenge);
    }

    @Test
    void testOidcLogin_withRedirectVsCode_missingCodeChallenge_redirectsWithInvalidRequestError() throws Exception {
        assertStudentNotExists();
        createUser(STUDENT_NAME + "@artemis.local");

        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        // No OIDC_CODE_CHALLENGE set in the authorization request
        withAuthorizationRequest(request, Map.of(OIDCConstants.OIDC_REDIRECT_TARGET_ATTRIBUTE, "vscode"));

        Map<String, Object> claims = createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName");
        OidcIdToken idToken = new OidcIdToken("mock-raw-id-token-string", Instant.now(), Instant.now().plusSeconds(3600), claims);
        OidcUser oidcUser = new DefaultOidcUser(Set.of(new SimpleGrantedAuthority("ROLE_USER")), idToken, "preferred_username");
        var auth = new OAuth2AuthenticationToken(oidcUser, oidcUser.getAuthorities(), "oidc");

        successHandler.onAuthenticationSuccess(request, response, auth);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getContentAsString()).contains("vscode://aet-tum.iris-thaumantias/auth-callback?error=invalid_request");
    }

    @Test
    void testInvalidAuthenticationOidcLogin() {
        assertStudentNotExists();

        Map<String, Object> brokenClaims = new HashMap<>();
        brokenClaims.put("sub", "1234567890");
        brokenClaims.put("email", "artemis_test_userr@artemis.local");

        OidcUserRequest brokenRequest = createMockUserRequest(brokenClaims);

        assertThatExceptionOfType(OAuth2AuthenticationException.class).isThrownBy(() -> oidcService.loadUser(brokenRequest))
                .satisfies(exception -> assertThat(exception.getError().getErrorCode()).isEqualTo("missing_username_claim"));

        assertStudentNotExists();
    }

    @Test
    void testOidcLogin_failsForDeactivatedUser() {
        assertStudentNotExists();
        createUser(STUDENT_NAME + "@artemis.local");

        // Deactivate user
        User student = userTestRepository.findOneWithAuthoritiesByLogin(STUDENT_NAME).orElseThrow();
        student.setActivated(false);
        userTestRepository.saveAndFlush(student);

        var mockUserRequest = createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName"));

        assertThatExceptionOfType(OAuth2AuthenticationException.class).isThrownBy(() -> oidcService.loadUser(mockUserRequest))
                .matches(ex -> "user_deactivated".equals(ex.getError().getErrorCode()));
    }

    @Test
    void testOidcLogin_isRefusedForAnInternalAccount() {
        createUser(STUDENT_NAME + "@artemis.local");
        User student = userTestRepository.findOneWithAuthoritiesByLogin(STUDENT_NAME).orElseThrow();
        student.setInternal(true);
        userTestRepository.saveAndFlush(student);

        var mockUserRequest = createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "ChangedFirstName", "LastName"));

        assertThatExceptionOfType(OAuth2AuthenticationException.class).isThrownBy(() -> oidcService.loadUser(mockUserRequest))
                .matches(ex -> "internal_account".equals(ex.getError().getErrorCode()));
        assertThat(userTestRepository.findOneWithAuthoritiesByLogin(STUDENT_NAME).orElseThrow().getFirstName()).isNotEqualTo("ChangedFirstName");
    }

    @Test
    void testOidcLogin_isRefusedForAnInternalAccountThatAConcurrentRequestCreated() {
        createUser(STUDENT_NAME + "@artemis.local");
        User student = userTestRepository.findOneWithAuthoritiesByLogin(STUDENT_NAME).orElseThrow();
        student.setInternal(true);
        userTestRepository.saveAndFlush(student);

        // The first lookup sees no account and the creation hits the unique constraint, as if another request had created the account in between.
        // The account that is read afterwards is an internal one and has to be refused like in the regular path.
        UserRepository racingRepository = mock(UserRepository.class, AdditionalAnswers.delegatesTo(userTestRepository));
        doReturn(Optional.empty()).doAnswer(invocation -> userTestRepository.findOneWithAuthoritiesByLogin(STUDENT_NAME)).when(racingRepository)
                .findOneWithAuthoritiesByLogin(STUDENT_NAME);
        UserCreationService failingCreationService = mock(UserCreationService.class);
        doThrow(new DataIntegrityViolationException("duplicate login")).when(failingCreationService).createUser(any());
        OIDCService racingOidcService = new OIDCService(racingRepository, failingCreationService, Optional.empty());
        ReflectionTestUtils.setField(racingOidcService, "usernameClaimKey", "preferred_username");
        ReflectionTestUtils.setField(racingOidcService, "matriculationClaimKey", "matriculation_number");
        ReflectionTestUtils.setField(racingOidcService, "firstNameClaimKey", "given_name");
        ReflectionTestUtils.setField(racingOidcService, "lastNameClaimKey", "family_name");
        ReflectionTestUtils.setField(racingOidcService, "emailClaimKey", "email");

        var mockUserRequest = createMockUserRequest(createClaimsMap(STUDENT_REGISTRATION_NUMBER, "ChangedFirstName", "LastName"));

        assertThatExceptionOfType(OAuth2AuthenticationException.class).isThrownBy(() -> racingOidcService.loadUser(mockUserRequest))
                .matches(ex -> "internal_account".equals(ex.getError().getErrorCode()));
    }

    @Test
    void testOidcFailureHandler_withVsCodeTarget_rendersCallbackPageWithItsOwnScriptPolicy() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        withAuthorizationRequest(request, Map.of(OIDCConstants.OIDC_REDIRECT_TARGET_ATTRIBUTE, "vscode"));

        failureHandler.onAuthenticationFailure(request, response, new OAuth2AuthenticationException(new OAuth2Error("user_deactivated"), "Deactivated"));

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getContentAsString()).contains("vscode://aet-tum.iris-thaumantias/auth-callback?error=deactivated");
        assertCallbackPageScriptIsAllowedByItsOwnPolicy(response);
    }

    /**
     * The application-wide policy forbids inline scripts, so the page that opens Visual Studio Code has to carry a policy that allows its one script by a nonce,
     * and every response needs another nonce.
     */
    private static void assertCallbackPageScriptIsAllowedByItsOwnPolicy(MockHttpServletResponse response) throws Exception {
        String policy = response.getHeader("Content-Security-Policy");
        assertThat(policy).isNotNull().doesNotContain("unsafe-inline").contains("object-src 'none'");
        var nonceMatcher = Pattern.compile("script-src 'nonce-([A-Za-z0-9+/=]{22,})'").matcher(policy);
        assertThat(nonceMatcher.find()).as("the policy names a nonce for scripts: %s", policy).isTrue();
        assertThat(response.getContentAsString()).contains("<script nonce=\"" + nonceMatcher.group(1) + "\">");
    }

    @Test
    void testOidcFailureHandler_withDeactivatedUserException_redirectsToDeactivatedError() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        withAuthorizationRequest(request, Map.of());

        OAuth2AuthenticationException exception = new OAuth2AuthenticationException(new OAuth2Error("user_deactivated"), "Deactivated");

        failureHandler.onAuthenticationFailure(request, response, exception);

        assertThat(response.getRedirectedUrl()).isEqualTo("/sign-in?loginError=deactivated");
    }

    @Test
    void testOidcFailureHandler_withInternalAccountException_redirectsToInternalAccountError() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        withAuthorizationRequest(request, Map.of());

        failureHandler.onAuthenticationFailure(request, response, new OAuth2AuthenticationException(new OAuth2Error("internal_account"), "Not managed"));

        assertThat(response.getRedirectedUrl()).isEqualTo("/sign-in?loginError=internalAccount");
    }

    @Test
    void testOidcFailureHandler_withInternalAccountException_logsWarningWithoutStackTrace() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        withAuthorizationRequest(request, Map.of());
        Logger handlerLogger = (Logger) LoggerFactory.getLogger(OIDCAuthenticationFailureHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        handlerLogger.addAppender(appender);
        try {
            failureHandler.onAuthenticationFailure(request, response, new OAuth2AuthenticationException(new OAuth2Error("internal_account"), "Not managed"));
        }
        finally {
            handlerLogger.detachAppender(appender);
        }

        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.getFirst().getLevel()).isEqualTo(Level.WARN);
        assertThat(appender.list.getFirst().getThrowableProxy()).isNull();
    }

    @Test
    void testOidcFailureHandler_withGenericException_redirectsToGenericOidcError() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        withAuthorizationRequest(request, Map.of());

        OAuth2AuthenticationException exception = new OAuth2AuthenticationException(new OAuth2Error("invalid_issuer"), "Wrong Issuer");

        failureHandler.onAuthenticationFailure(request, response, exception);

        assertThat(response.getRedirectedUrl()).isEqualTo("/sign-in?loginError=oidcFailure");
    }

    @Test
    void testOidcFailureHandler_withAuthorizationRequestNotFound_logsWarningWithoutStackTrace() throws Exception {
        // The callback of a browser that lost its state cookie is no defect of the server, so it must not show up as an error with a stack trace
        ILoggingEvent event = logFailureOf(new OAuth2AuthenticationException(new OAuth2Error("authorization_request_not_found"), "[authorization_request_not_found]"));

        assertThat(event.getLevel()).isEqualTo(Level.WARN);
        assertThat(event.getThrowableProxy()).isNull();
    }

    @Test
    void testOidcFailureHandler_withMissingUsernameClaim_logsWarningWithoutStackTrace() throws Exception {
        // the identity provider decides which claims it releases for an account
        ILoggingEvent event = logFailureOf(new OAuth2AuthenticationException(new OAuth2Error("missing_username_claim"), "Required username claim is missing"));

        assertThat(event.getLevel()).isEqualTo(Level.WARN);
        assertThat(event.getThrowableProxy()).isNull();
    }

    @Test
    void testOidcFailureHandler_withAnErrorOfTheIdentityProvider_logsWarningWithoutStackTrace() throws Exception {
        // the identity provider refused the login and says so in the callback, as with error=invalid_request&error_description=InvalidSubject
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setParameter("error", "invalid_request");
        request.setParameter("error_description", "InvalidSubject");
        ILoggingEvent event = logFailureOf(request, new OAuth2AuthenticationException(new OAuth2Error("invalid_request"), "[invalid_request] InvalidSubject"));

        assertThat(event.getLevel()).isEqualTo(Level.WARN);
        assertThat(event.getThrowableProxy()).isNull();
    }

    @Test
    void testOidcFailureHandler_withOtherFailure_logsError() throws Exception {
        ILoggingEvent event = logFailureOf(new OAuth2AuthenticationException(new OAuth2Error("invalid_issuer"), "Wrong Issuer"));

        assertThat(event.getLevel()).isEqualTo(Level.ERROR);
        assertThat(event.getThrowableProxy()).isNotNull();
    }

    private ILoggingEvent logFailureOf(OAuth2AuthenticationException exception) throws Exception {
        return logFailureOf(new MockHttpServletRequest(), exception);
    }

    private ILoggingEvent logFailureOf(MockHttpServletRequest request, OAuth2AuthenticationException exception) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        withAuthorizationRequest(request, Map.of());
        Logger handlerLogger = (Logger) LoggerFactory.getLogger(OIDCAuthenticationFailureHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        handlerLogger.addAppender(appender);
        try {
            failureHandler.onAuthenticationFailure(request, response, exception);
        }
        finally {
            handlerLogger.detachAppender(appender);
        }
        assertThat(response.getRedirectedUrl()).isEqualTo("/sign-in?loginError=oidcFailure");
        assertThat(appender.list).hasSize(1);
        return appender.list.getFirst();
    }

    @Test
    void testOidcFailureHandler_withRedirectVsCode_deactivatedUser_redirectsToVsCodeWithError() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        withAuthorizationRequest(request, Map.of(OIDCConstants.OIDC_REDIRECT_TARGET_ATTRIBUTE, "vscode"));

        OAuth2AuthenticationException exception = new OAuth2AuthenticationException(new OAuth2Error("user_deactivated"), "Deactivated");

        failureHandler.onAuthenticationFailure(request, response, exception);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getContentAsString()).contains("vscode://aet-tum.iris-thaumantias/auth-callback?error=deactivated");
    }

    @Test
    void testOidcFailureHandler_withRedirectVsCode_genericError_redirectsToVsCodeWithError() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        withAuthorizationRequest(request, Map.of(OIDCConstants.OIDC_REDIRECT_TARGET_ATTRIBUTE, "vscode"));

        OAuth2AuthenticationException exception = new OAuth2AuthenticationException(new OAuth2Error("invalid_issuer"), "Wrong Issuer");

        failureHandler.onAuthenticationFailure(request, response, exception);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getContentAsString()).contains("vscode://aet-tum.iris-thaumantias/auth-callback?error=oidcFailure");
    }

    /**
     * Sets up the request the way the callback leaves it after the authorization request it belongs to was taken out of the store.
     */
    private static void withAuthorizationRequest(MockHttpServletRequest request, Map<String, Object> attributes) {
        OAuth2AuthorizationRequest authorizationRequest = OAuth2AuthorizationRequest.authorizationCode().authorizationUri("http://localhost/authorize")
                .clientId("artemis-oidc-client").state("test-state").attributes(builderAttributes -> builderAttributes.putAll(attributes)).build();
        request.setAttribute(OIDCConstants.OIDC_AUTHORIZATION_REQUEST_ATTRIBUTE, authorizationRequest);
    }

    private static final Instant FIXED_TIMESTAMP = Instant.parse("2026-08-15T00:00:00Z");

    private OidcUserRequest createMockUserRequest(Map<String, Object> claims) {
        ClientRegistration localRegistration = ClientRegistration.withRegistrationId("oidc").clientId("artemis-oidc-client")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).redirectUri("{baseUrl}/login/oauth2/code/{registrationId}").tokenUri("http://localhost/token")
                .authorizationUri("http://localhost/authorize").build();

        OAuth2AccessToken accessToken = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "mock-token", FIXED_TIMESTAMP, FIXED_TIMESTAMP.plusSeconds(3600));

        OidcIdToken idToken = new OidcIdToken("mock-raw-id-token-string", FIXED_TIMESTAMP, FIXED_TIMESTAMP.plusSeconds(3600), claims);
        return new OidcUserRequest(localRegistration, accessToken, idToken);
    }

    private Map<String, Object> createClaimsMap(String registrationNumber, String firstName, String lastName) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("sub", "1234567890");
        claims.put("preferred_username", STUDENT_NAME);
        claims.put("given_name", firstName);
        claims.put("family_name", lastName);
        claims.put("email", STUDENT_NAME + "@artemis.local");
        claims.put("matriculation_number", registrationNumber);
        return claims;
    }

    /**
     * Creates the service the way Spring wires it, but on the given repository, so that a test can interleave another account's changes with a sign-in.
     */
    private OIDCService createOidcService(UserRepository repository) {
        OIDCService service = new OIDCService(repository, userCreationService, Optional.of(ldapUserServiceMock));
        ReflectionTestUtils.setField(service, "usernameClaimKey", "preferred_username");
        ReflectionTestUtils.setField(service, "matriculationClaimKey", "matriculation_number");
        ReflectionTestUtils.setField(service, "firstNameClaimKey", "given_name");
        ReflectionTestUtils.setField(service, "lastNameClaimKey", "family_name");
        ReflectionTestUtils.setField(service, "emailClaimKey", "email");
        return service;
    }

    /**
     * Signs in with the given claims and returns the single log message that reports which claims were received.
     */
    private String captureClaimLogMessage(Map<String, Object> claims) {
        Logger oidcLogger = (Logger) LoggerFactory.getLogger(OIDCService.class);
        ListAppender<ILoggingEvent> logAppender = new ListAppender<>();
        logAppender.start();
        oidcLogger.addAppender(logAppender);
        try {
            oidcService.loadUser(createMockUserRequest(claims));
        }
        finally {
            oidcLogger.detachAppender(logAppender);
        }
        return logAppender.list.stream().map(ILoggingEvent::getFormattedMessage).filter(message -> message.contains("received the claims")).reduce((first, second) -> {
            throw new IllegalStateException("Expected exactly one claim log message but found several");
        }).orElseThrow(() -> new IllegalStateException("No claim log message was written"));
    }

    private LoginVM createLoginVM() {
        LoginVM user = new LoginVM();
        user.setUsername(STUDENT_NAME);
        user.setPassword(STUDENT_PASSWORD);
        user.setRememberMe(true);
        return user;
    }

    private void createUser(String identifyingEmail) {
        User user = new User();
        user.setLogin(STUDENT_NAME);
        user.setActivated(true);
        user.setInternal(false);
        user.setEmail(identifyingEmail);
        userTestRepository.save(user);
    }

    private void createOtherUser(String email) {
        User user = new User();
        user.setLogin(OTHER_STUDENT_NAME);
        user.setActivated(true);
        user.setInternal(false);
        user.setEmail(email);
        userTestRepository.save(user);
    }

    private void assertStudentNotExists() {
        assertThatIllegalArgumentException().isThrownBy(() -> userUtilService.getUserByLogin(STUDENT_NAME))
                .withMessage("Provided login " + STUDENT_NAME + " does not exist in database");
    }

    private void assertStudentExists() {
        assertThat(userUtilService.getUserByLogin(STUDENT_NAME)).as("User shall exist").isNotNull();
    }

    private void assertRegistrationNumber(String registrationNumber) {
        assertThat(userUtilService.getUserByLogin(STUDENT_NAME).getRegistrationNumber()).isEqualTo(registrationNumber);
    }

    @Test
    void testOidcLogin_withRedirectVsCode_storeJwtFails_redirectsWithServerError() throws Exception {
        assertStudentNotExists();
        createUser(STUDENT_NAME + "@artemis.local");

        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        String expectedChallenge = "E9Melhoa2OwvFrGMTJguCH5A_lUhKw6YGzaWzkTCdcM";
        withAuthorizationRequest(request, Map.of(OIDCConstants.OIDC_REDIRECT_TARGET_ATTRIBUTE, "vscode", OIDCConstants.OIDC_CODE_CHALLENGE_ATTRIBUTE, expectedChallenge));

        when(oidcExchangeCodeService.isValidCodeChallenge(expectedChallenge)).thenReturn(true);
        // Simulate failure in distributed cache store
        when(oidcExchangeCodeService.storeJwtAndGenerateCode(anyString(), anyString())).thenReturn(null);

        Map<String, Object> claims = createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName");
        OidcIdToken idToken = new OidcIdToken("mock-raw-id-token-string", Instant.now(), Instant.now().plusSeconds(3600), claims);
        OidcUser oidcUser = new DefaultOidcUser(Set.of(new SimpleGrantedAuthority("ROLE_USER")), idToken, "preferred_username");
        var auth = new OAuth2AuthenticationToken(oidcUser, oidcUser.getAuthorities(), "oidc");

        successHandler.onAuthenticationSuccess(request, response, auth);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getContentAsString()).contains("vscode://aet-tum.iris-thaumantias/auth-callback?error=server_error");
    }

    /**
     * Creates an OIDCAuthenticationSuccessHandler fixture with a mocked UserRepository
     * to avoid persisting users to the database for focused handler unit tests.
     */
    private OIDCAuthenticationSuccessHandler createHandlerWithMockedUser() {
        UserRepository mockUserRepository = mock(UserRepository.class);
        User mockUser = new User();
        mockUser.setLogin(STUDENT_NAME);
        mockUser.setPassword(STUDENT_PASSWORD);
        mockUser.setAuthorities(Set.of());
        when(mockUserRepository.findOneWithAuthoritiesByLogin(STUDENT_NAME)).thenReturn(Optional.of(mockUser));

        OIDCAuthenticationSuccessHandler handler = new OIDCAuthenticationSuccessHandler(jwtCookieService, mockUserRepository, artemisSuccessfulLoginService,
                oidcExchangeCodeService, templateEngine);
        ReflectionTestUtils.setField(handler, "usernameClaimKey", "preferred_username");
        return handler;
    }

    @Test
    void testOidcLogin_withRedirectIOS_generatesExchangeCodeAndRedirectsToIOS() throws Exception {
        OIDCAuthenticationSuccessHandler handler = createHandlerWithMockedUser();

        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        String expectedChallenge = "E9Melhoa2OwvFrGMTJguCH5A_lUhKw6YGzaWzkTCdcM";
        withAuthorizationRequest(request, Map.of(OIDCConstants.OIDC_REDIRECT_TARGET_ATTRIBUTE, "ios", OIDCConstants.OIDC_CODE_CHALLENGE_ATTRIBUTE, expectedChallenge));

        String expectedCode = "mock-exchange-code-ios-123";
        when(oidcExchangeCodeService.isValidCodeChallenge(expectedChallenge)).thenReturn(true);
        when(oidcExchangeCodeService.storeJwtAndGenerateCode(anyString(), anyString())).thenReturn(expectedCode);

        Map<String, Object> claims = createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName");
        OidcIdToken idToken = new OidcIdToken("mock-raw-id-token-string", FIXED_TIMESTAMP, FIXED_TIMESTAMP.plusSeconds(3600), claims);
        OidcUser oidcUser = new DefaultOidcUser(Set.of(new SimpleGrantedAuthority("ROLE_USER")), idToken, "preferred_username");
        var auth = new OAuth2AuthenticationToken(oidcUser, oidcUser.getAuthorities(), "oidc");

        handler.onAuthenticationSuccess(request, response, auth);

        // 1. Verify redirect URL
        assertThat(response.getStatus()).isEqualTo(HttpStatus.FOUND.value());
        assertThat(response.getRedirectedUrl()).isEqualTo(OIDCConstants.IOS_DEEP_LINK_BASE + "?code=" + expectedCode);

        // 2. Verify exact JWT token and challenge passed to exchange-code service
        ArgumentCaptor<String> jwtCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> challengeCaptor = ArgumentCaptor.forClass(String.class);
        verify(oidcExchangeCodeService, times(1)).storeJwtAndGenerateCode(jwtCaptor.capture(), challengeCaptor.capture());
        String storedJwt = jwtCaptor.getValue();
        assertThat(storedJwt).isNotNull().isNotBlank();
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).contains(storedJwt);
        assertThat(challengeCaptor.getValue()).isEqualTo(expectedChallenge);
    }

    @Test
    void testOidcLogin_withRedirectIOS_missingCodeChallenge_redirectsWithInvalidRequestError() throws Exception {
        OIDCAuthenticationSuccessHandler handler = createHandlerWithMockedUser();

        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        // No OIDC_CODE_CHALLENGE set in the authorization request
        withAuthorizationRequest(request, Map.of(OIDCConstants.OIDC_REDIRECT_TARGET_ATTRIBUTE, "ios"));

        Map<String, Object> claims = createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName");
        OidcIdToken idToken = new OidcIdToken("mock-raw-id-token-string", FIXED_TIMESTAMP, FIXED_TIMESTAMP.plusSeconds(3600), claims);
        OidcUser oidcUser = new DefaultOidcUser(Set.of(new SimpleGrantedAuthority("ROLE_USER")), idToken, "preferred_username");
        var auth = new OAuth2AuthenticationToken(oidcUser, oidcUser.getAuthorities(), "oidc");

        handler.onAuthenticationSuccess(request, response, auth);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.FOUND.value());
        assertThat(response.getRedirectedUrl()).isEqualTo(OIDCConstants.IOS_DEEP_LINK_BASE + "?error=invalid_request");
    }

    @Test
    void testOidcLogin_withRedirectIOS_storeJwtFails_redirectsWithServerError() throws Exception {
        OIDCAuthenticationSuccessHandler handler = createHandlerWithMockedUser();

        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        String expectedChallenge = "E9Melhoa2OwvFrGMTJguCH5A_lUhKw6YGzaWzkTCdcM";
        withAuthorizationRequest(request, Map.of(OIDCConstants.OIDC_REDIRECT_TARGET_ATTRIBUTE, "ios", OIDCConstants.OIDC_CODE_CHALLENGE_ATTRIBUTE, expectedChallenge));

        when(oidcExchangeCodeService.isValidCodeChallenge(expectedChallenge)).thenReturn(true);
        when(oidcExchangeCodeService.storeJwtAndGenerateCode(anyString(), anyString())).thenReturn(null);

        Map<String, Object> claims = createClaimsMap(STUDENT_REGISTRATION_NUMBER, "FirstName", "LastName");
        OidcIdToken idToken = new OidcIdToken("mock-raw-id-token-string", FIXED_TIMESTAMP, FIXED_TIMESTAMP.plusSeconds(3600), claims);
        OidcUser oidcUser = new DefaultOidcUser(Set.of(new SimpleGrantedAuthority("ROLE_USER")), idToken, "preferred_username");
        var auth = new OAuth2AuthenticationToken(oidcUser, oidcUser.getAuthorities(), "oidc");

        handler.onAuthenticationSuccess(request, response, auth);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.FOUND.value());
        assertThat(response.getRedirectedUrl()).isEqualTo(OIDCConstants.IOS_DEEP_LINK_BASE + "?error=server_error");
    }

    @Test
    void testOidcFailureHandler_withRedirectIOS_deactivatedUser_redirectsToIOSWithError() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        withAuthorizationRequest(request, Map.of(OIDCConstants.OIDC_REDIRECT_TARGET_ATTRIBUTE, "ios"));

        OAuth2AuthenticationException exception = new OAuth2AuthenticationException(new OAuth2Error("user_deactivated"), "Deactivated");

        failureHandler.onAuthenticationFailure(request, response, exception);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.FOUND.value());
        assertThat(response.getRedirectedUrl()).isEqualTo(OIDCConstants.IOS_DEEP_LINK_BASE + "?error=deactivated");
    }

    @Test
    void testOidcFailureHandler_withRedirectIOS_genericError_redirectsToIOSWithError() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        withAuthorizationRequest(request, Map.of(OIDCConstants.OIDC_REDIRECT_TARGET_ATTRIBUTE, "ios"));

        OAuth2AuthenticationException exception = new OAuth2AuthenticationException(new OAuth2Error("invalid_issuer"), "Wrong Issuer");

        failureHandler.onAuthenticationFailure(request, response, exception);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.FOUND.value());
        assertThat(response.getRedirectedUrl()).isEqualTo(OIDCConstants.IOS_DEEP_LINK_BASE + "?error=oidcFailure");
    }
}
