package de.tum.cit.aet.artemis.lti;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.Set;

import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.util.UriComponents;
import org.springframework.web.util.UriComponentsBuilder;

import de.tum.cit.aet.artemis.account.domain.Authority;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.service.UserRecoveryKeyService;
import de.tum.cit.aet.artemis.account.service.ldap.LdapUserDto;
import de.tum.cit.aet.artemis.account.service.ldap.LdapUserService;
import de.tum.cit.aet.artemis.account.service.user.UserCreationService;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.UserCourseRole;
import de.tum.cit.aet.artemis.core.exception.LtiEmailAlreadyInUseException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.security.jwt.JWTCookieService;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.lti.domain.OnlineCourseConfiguration;
import de.tum.cit.aet.artemis.lti.domain.UserLti;
import de.tum.cit.aet.artemis.lti.repository.UserLtiRepository;
import de.tum.cit.aet.artemis.lti.service.LtiService;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

class LtiServiceTest {

    @Mock
    private UserCreationService userCreationService;

    @Mock
    private UserTestRepository userRepository;

    @Mock
    private UserCourseRoleTestRepository userCourseRoleTestRepository;

    @Mock
    private LdapUserService ldapUserService;

    @Mock
    private JWTCookieService jwtCookieService;

    @Mock
    private UserLtiRepository userLtiRepository;

    @Mock
    private UserRecoveryKeyService userRecoveryKeyService;

    private Exercise exercise;

    private LtiService ltiService;

    private OnlineCourseConfiguration onlineCourseConfiguration;

    private User user;

    private AutoCloseable closeable;

    @BeforeEach
    void init() {
        closeable = MockitoAnnotations.openMocks(this);
        SecurityContextHolder.clearContext();
        ltiService = new LtiService(userCreationService, userRepository, userCourseRoleTestRepository, Optional.of(ldapUserService), jwtCookieService, userLtiRepository,
                userRecoveryKeyService);
        Course course = new Course();
        course.setId(100L);
        onlineCourseConfiguration = new OnlineCourseConfiguration();
        onlineCourseConfiguration.setCourse(course);
        exercise = new TextExercise();
        exercise.setCourse(course);
        user = new User();
        // The launch marker is a row keyed on the user id, so the fixture needs one.
        user.setId(1L);
        user.setLogin("login");
        user.setPassword("password");
    }

    @AfterEach
    void tearDown() throws Exception {
        if (closeable != null) {
            closeable.close();
        }
        reset(userCreationService, userRepository, userCourseRoleTestRepository, ldapUserService, jwtCookieService, userLtiRepository, userRecoveryKeyService);
    }

    @Test
    void addLtiQueryParamsNewUser() {
        when(userRepository.getUser()).thenReturn(user);
        // The dialog is offered on the launch's own marker, not on `activated`: a deactivated account is inactive too, and
        // offering it the dialog only produces a request the endpoint refuses.
        when(userLtiRepository.existsByUserIdAndCreatedByLaunchIsTrueAndInitializedIsFalse(user.getId())).thenReturn(true);
        when(jwtCookieService.buildLoginCookie(true)).thenReturn(mock(ResponseCookie.class));

        UriComponentsBuilder uriComponentsBuilder = UriComponentsBuilder.newInstance();
        HttpServletResponse response = mock(HttpServletResponse.class);

        ltiService.buildLtiResponse(uriComponentsBuilder, response);

        UriComponents uriComponents = uriComponentsBuilder.build();

        verify(jwtCookieService).buildLoginCookie(true);
        verify(response).addHeader(any(), any());

        String initialize = uriComponents.getQueryParams().getFirst("initialize");
        assertThat(initialize).isEmpty();
    }

    @Test
    void addLtiQueryParamsExistingUser() {
        when(userRepository.getUser()).thenReturn(user);
        // Nothing outstanding, so no dialog.
        when(userLtiRepository.existsByUserIdAndCreatedByLaunchIsTrueAndInitializedIsFalse(user.getId())).thenReturn(false);
        when(jwtCookieService.buildLoginCookie(true)).thenReturn(mock(ResponseCookie.class));

        UriComponentsBuilder uriComponentsBuilder = UriComponentsBuilder.newInstance();
        HttpServletResponse response = mock(HttpServletResponse.class);

        ltiService.buildLtiResponse(uriComponentsBuilder, response);

        UriComponents uriComponents = uriComponentsBuilder.build();

        verify(jwtCookieService).buildLoginCookie(true);
        verify(response).addHeader(any(), any());

        String initialize = uriComponents.getQueryParams().getFirst("initialize");
        assertThat(initialize).isNull();
    }

    @Test
    void successFullAuthentication() {
        Course course = exercise.getCourseViaExerciseGroupOrCourseMember();
        when(userCourseRoleTestRepository.existsByUser_IdAndCourse_IdAndRole(any(), any(), any())).thenReturn(false);

        ltiService.onSuccessfulLtiAuthentication(user, exercise);

        ArgumentCaptor<UserCourseRole> ucrCaptor = ArgumentCaptor.forClass(UserCourseRole.class);
        verify(userCourseRoleTestRepository).save(ucrCaptor.capture());
        UserCourseRole savedUcr = ucrCaptor.getValue();
        assertThat(savedUcr.getUser()).isEqualTo(user);
        assertThat(savedUcr.getCourse()).isEqualTo(course);
        assertThat(savedUcr.getRole()).isEqualTo(CourseRole.STUDENT);
    }

    @Test
    void authenticateLtiUser_AlreadyAuthenticatedSameEmail() {
        Authentication auth = SecurityUtils.makeAuthorizationObject("student1");
        SecurityContextHolder.getContext().setAuthentication(auth);
        user.setEmail("useremail@tum.de");
        when(userRepository.getUser()).thenReturn(user);

        ltiService.authenticateLtiUser("useremail@tum.de", "username", "firstname", "lastname", onlineCourseConfiguration.isRequireExistingUser());

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isEqualTo(auth);
    }

    @Test
    void authenticateLtiUser_AlreadyAuthenticatedDifferentEmail() {
        Authentication auth = SecurityUtils.makeAuthorizationObject("user");
        SecurityContextHolder.getContext().setAuthentication(auth);
        user.setEmail("useremail@tum.de");
        when(userRepository.getUser()).thenReturn(user);
        when(userRepository.findOneByLogin("username")).thenReturn(Optional.empty());
        when(userCreationService.createUser(any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean())).thenReturn(user);

        ltiService.authenticateLtiUser("email", "username", "firstname", "lastname", onlineCourseConfiguration.isRequireExistingUser());

        auth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(auth.getPrincipal()).isEqualTo(user.getLogin());
    }

    @Test
    void authenticateLtiUser_noEmail() {
        SecurityContextHolder.getContext().setAuthentication(null);

        assertThatExceptionOfType(InternalAuthenticationServiceException.class)
                .isThrownBy(() -> ltiService.authenticateLtiUser("", "username", "firstname", "lastname", onlineCourseConfiguration.isRequireExistingUser()));
    }

    @Test
    void authenticateLtiUser_lookupUserByEmail() {
        SecurityContextHolder.getContext().setAuthentication(null);

        when(userRepository.findOneByLogin("username")).thenReturn(Optional.empty());
        when(userCreationService.createUser(any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean())).thenReturn(user);

        ltiService.authenticateLtiUser("email", "username", "firstname", "lastname", onlineCourseConfiguration.isRequireExistingUser());

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(auth.getPrincipal()).isEqualTo(user.getLogin());
    }

    @Test
    void authenticateLtiUser_newUser() {
        SecurityContextHolder.getContext().setAuthentication(null);

        when(ldapUserService.findLoginByAnyEmail("email")).thenReturn(Optional.of("username"));
        when(userRepository.findOneByEmailIgnoreCase("email")).thenReturn(Optional.ofNullable(user));

        assertThatExceptionOfType(InternalAuthenticationServiceException.class)
                .isThrownBy(() -> ltiService.authenticateLtiUser("email", "username", "firstname", "lastname", onlineCourseConfiguration.isRequireExistingUser()));
    }

    @Test
    void authenticateLtiUser_emailOnlyKnownToTheDirectoryIsInUse() {
        SecurityContextHolder.getContext().setAuthentication(null);
        when(ldapUserService.findLoginByAnyEmail("directory@test.com")).thenReturn(Optional.of("directorylogin"));
        when(userRepository.findOneByEmailIgnoreCase("directory@test.com")).thenReturn(Optional.empty());

        assertThatExceptionOfType(LtiEmailAlreadyInUseException.class).isThrownBy(() -> ltiService.authenticateLtiUser("directory@test.com", "username", "first", "last", false));

        verify(userCreationService, never()).createUser(any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean());
    }

    @Test
    void authenticateLtiUser_trustedPlatformCreatesTheAccountOfAPersonOnlyTheDirectoryKnows() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(null);
        trustExternalSystems();
        LdapUserDto person = new LdapUserDto().login("directorylogin").firstName("First").lastName("Last").email("main@test.com").registrationNumber("12345678");
        when(ldapUserService.findLoginByAnyEmail("alias@test.com")).thenReturn(Optional.of("directorylogin"));
        when(ldapUserService.findByAnyEmail("alias@test.com")).thenReturn(Optional.of(person));
        User created = new User();
        created.setId(42L);
        created.setLogin("directorylogin");
        created.setActivated(true);
        created.setAuthorities(Set.of());
        when(userCreationService.createUser("directorylogin", "", "First", "Last", "main@test.com", "12345678", null, "en", false)).thenReturn(created);
        when(userRepository.findOneWithAuthoritiesById(42L)).thenReturn(Optional.of(created));

        ltiService.authenticateLtiUser("alias@test.com", "username", "first", "last", false);

        assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo("directorylogin");
    }

    /**
     * The directory knows the address "alias" as another address of a person whose primary address is "main". The account that a launch created from the directory has the
     * primary address, so the alias reaches it. An account under the same login with another address does not: the platform asserts an address, and the account has another one.
     */
    @Test
    void authenticateLtiUser_trustedPlatformSignsInTheAccountThatHasThePrimaryAddressOfTheDirectory() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(null);
        trustExternalSystems();
        knowAliasInTheDirectory();
        user.setLogin("directorylogin");
        user.setEmail("main@test.com");
        user.setActivated(true);
        user.setAuthorities(Set.of());
        when(userRepository.findOneWithAuthoritiesByLogin("directorylogin")).thenReturn(Optional.of(user));

        ltiService.authenticateLtiUser("alias@test.com", "username", "first", "last", false);

        assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo("directorylogin");
        verify(userCreationService, never()).createUser(any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean());
    }

    @Test
    void authenticateLtiUser_trustedPlatformDoesNotSignInAnAccountThroughAnAliasOfItsLogin() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(null);
        trustExternalSystems();
        knowAliasInTheDirectory();
        user.setLogin("directorylogin");
        user.setEmail("other@test.com");
        user.setActivated(true);
        user.setAuthorities(Set.of());
        when(userRepository.findOneWithAuthoritiesByLogin("directorylogin")).thenReturn(Optional.of(user));

        assertThatExceptionOfType(LtiEmailAlreadyInUseException.class).isThrownBy(() -> ltiService.authenticateLtiUser("alias@test.com", "username", "first", "last", false));

        verify(userCreationService, never()).createUser(any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean());
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void authenticateLtiUser_trustedPlatformDoesNotSignInTheOwnerOfAnAddressThatTheDirectoryKnowsForAnotherLogin() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(null);
        trustExternalSystems();
        knowAliasInTheDirectory();
        user.setLogin("locallogin");
        user.setEmail("alias@test.com");
        user.setActivated(true);
        user.setAuthorities(Set.of());
        when(userRepository.findOneWithAuthoritiesByEmailIgnoreCase("alias@test.com")).thenReturn(Optional.of(user));

        assertThatExceptionOfType(LtiEmailAlreadyInUseException.class).isThrownBy(() -> ltiService.authenticateLtiUser("alias@test.com", "username", "first", "last", false));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void authenticateLtiUser_trustedPlatformDoesNotCreateAnAccountForAPrimaryAddressThatIsTaken() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(null);
        trustExternalSystems();
        knowAliasInTheDirectory();
        user.setEmail("main@test.com");
        when(userRepository.findOneByEmailIgnoreCase("main@test.com")).thenReturn(Optional.of(user));

        assertThatExceptionOfType(LtiEmailAlreadyInUseException.class).isThrownBy(() -> ltiService.authenticateLtiUser("alias@test.com", "username", "first", "last", false));

        verify(userCreationService, never()).createUser(any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean());
    }

    @Test
    void authenticateLtiUser_trustedPlatformDoesNotCreateAnAccountWhenAnExistingUserIsRequired() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(null);
        trustExternalSystems();
        knowAliasInTheDirectory();

        assertThatExceptionOfType(LtiEmailAlreadyInUseException.class).isThrownBy(() -> ltiService.authenticateLtiUser("alias@test.com", "username", "first", "last", true));

        verify(userCreationService, never()).createUser(any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean());
    }

    @Test
    void findOrCreateUserOfDirectory_platformThatIsNotTrustedCreatesNoAccount() {
        knowAliasInTheDirectory();

        assertThat(ltiService.findOrCreateUserOfDirectory("alias@test.com", false)).isEmpty();

        verify(userCreationService, never()).createUser(any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean());
    }

    private void knowAliasInTheDirectory() {
        LdapUserDto person = new LdapUserDto().login("directorylogin").firstName("First").lastName("Last").email("main@test.com");
        when(ldapUserService.findLoginByAnyEmail("alias@test.com")).thenReturn(Optional.of("directorylogin"));
        when(ldapUserService.findByAnyEmail("alias@test.com")).thenReturn(Optional.of(person));
    }

    @Test
    void authenticateLtiUser_trustedPlatformRefusesWhenTheAccountCannotBeCreated() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(null);
        trustExternalSystems();
        when(ldapUserService.findLoginByAnyEmail("alias@test.com")).thenReturn(Optional.of("directorylogin"));
        when(ldapUserService.findByAnyEmail("alias@test.com")).thenReturn(Optional.empty());

        assertThatExceptionOfType(InternalAuthenticationServiceException.class)
                .isThrownBy(() -> ltiService.authenticateLtiUser("alias@test.com", "username", "first", "last", false));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void authenticateLtiUser_noAuth() {
        SecurityContextHolder.getContext().setAuthentication(null);
        onlineCourseConfiguration.setRequireExistingUser(true);

        assertThatExceptionOfType(InternalAuthenticationServiceException.class)
                .isThrownBy(() -> ltiService.authenticateLtiUser("email", "username", "firstname", "lastname", onlineCourseConfiguration.isRequireExistingUser()));
    }

    /**
     * A launch that provisions a new account has to leave two things behind: the marker row in {@code user_lti}, and no
     * activation key. {@code createUser} issues one for every internal account, but a launch-provisioned account never
     * receives the activation mail, so a key left in place would be a link nobody sent that still flips {@code activated}
     * back on. See {@link de.tum.cit.aet.artemis.account.domain.User#activated}.
     */
    @Test
    void authenticateLtiUser_createsTheLaunchMarkerAndDropsTheActivationKey() {
        SecurityContextHolder.getContext().setAuthentication(null);
        when(ldapUserService.findLoginByAnyEmail("email")).thenReturn(Optional.empty());
        when(userRepository.findOneByEmailIgnoreCase("email")).thenReturn(Optional.empty());
        when(userRepository.findOneByLogin("username")).thenReturn(Optional.empty());
        User created = new User();
        created.setId(42L);
        created.setLogin("username");
        created.setPassword("password");
        when(userCreationService.createUser(eq("username"), anyString(), eq("firstname"), eq("lastname"), eq("email"), isNull(), isNull(), anyString(), eq(true)))
                .thenReturn(created);

        ltiService.authenticateLtiUser("email", "username", "firstname", "lastname", false);

        var marker = ArgumentCaptor.forClass(UserLti.class);
        verify(userLtiRepository).save(marker.capture());
        assertThat(marker.getValue().getUserId()).isEqualTo(42L);
        assertThat(marker.getValue().isCreatedByLaunch()).isTrue();
        verify(userRecoveryKeyService).clearActivationKey(42L);
        // createUser already persisted the account; saving it again here would be a redundant write.
        verify(userRepository, never()).save(created);
    }

    @Test
    void isLtiCreatedUser() {
        when(userLtiRepository.existsByUserIdAndCreatedByLaunchIsTrue(user.getId())).thenReturn(true);

        assertThat(ltiService.isLtiCreatedUser(user)).isTrue();
    }

    @Test
    void authenticateLtiUser_caseInsensitiveEmailLookup() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(null);

        // Set trustExternalLTISystems to true via reflection
        var field = LtiService.class.getDeclaredField("trustExternalLTISystems");
        field.setAccessible(true);
        field.set(ltiService, true);

        String emailInDb = "John.Doe@test.com";
        String emailFromLti = "john.doe@test.com";
        user.setEmail(emailInDb);
        user.setActivated(true);

        when(userRepository.findOneByEmailIgnoreCase(emailFromLti)).thenReturn(Optional.of(user));
        when(userRepository.findOneWithAuthoritiesByEmailIgnoreCase(emailFromLti)).thenReturn(Optional.of(user));

        ltiService.authenticateLtiUser(emailFromLti, "username", "firstname", "lastname", false);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(auth.getPrincipal()).isEqualTo(user.getLogin());
    }

    @Test
    void authenticateLtiUser_trustedPlatformCannotSignInAnAdministrator() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(null);
        trustExternalSystems();
        user.setEmail("admin@test.com");
        user.setActivated(true);
        Authority adminAuthority = new Authority();
        adminAuthority.setName(Role.ADMIN.getAuthority());
        user.setAuthorities(Set.of(adminAuthority));
        when(userRepository.findOneByEmailIgnoreCase("admin@test.com")).thenReturn(Optional.of(user));
        when(userRepository.findOneWithAuthoritiesByEmailIgnoreCase("admin@test.com")).thenReturn(Optional.of(user));

        assertThatExceptionOfType(LtiEmailAlreadyInUseException.class).isThrownBy(() -> ltiService.authenticateLtiUser("admin@test.com", "username", "first", "last", false));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void authenticateLtiUser_trustedPlatformCannotSignInAnAccountThatIsNotActive() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(null);
        trustExternalSystems();
        user.setEmail("inactive@test.com");
        user.setActivated(false);
        when(userRepository.findOneByEmailIgnoreCase("inactive@test.com")).thenReturn(Optional.of(user));
        when(userRepository.findOneWithAuthoritiesByEmailIgnoreCase("inactive@test.com")).thenReturn(Optional.of(user));

        assertThatExceptionOfType(LtiEmailAlreadyInUseException.class).isThrownBy(() -> ltiService.authenticateLtiUser("inactive@test.com", "username", "first", "last", false));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void authenticateLtiUser_trustedPlatformCannotSignInAnAccountThatAnEarlierLaunchCreatedAndNobodyInitialisedYet() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(null);
        trustExternalSystems();
        user.setEmail("student@test.com");
        user.setActivated(false);
        when(userRepository.findOneByEmailIgnoreCase("student@test.com")).thenReturn(Optional.of(user));
        when(userRepository.findOneWithAuthoritiesByEmailIgnoreCase("student@test.com")).thenReturn(Optional.of(user));

        // Such an account cannot be told from one that an administrator deactivated
        assertThatExceptionOfType(LtiEmailAlreadyInUseException.class).isThrownBy(() -> ltiService.authenticateLtiUser("student@test.com", "username", "first", "last", false));
    }

    @Test
    void authenticateLtiUser_trustedPlatformCannotSignInASuperAdministrator() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(null);
        trustExternalSystems();
        user.setEmail("root@test.com");
        user.setActivated(true);
        Authority authority = new Authority();
        authority.setName(Role.SUPER_ADMIN.getAuthority());
        user.setAuthorities(Set.of(authority));
        when(userRepository.findOneByEmailIgnoreCase("root@test.com")).thenReturn(Optional.of(user));
        when(userRepository.findOneWithAuthoritiesByEmailIgnoreCase("root@test.com")).thenReturn(Optional.of(user));

        assertThatExceptionOfType(LtiEmailAlreadyInUseException.class).isThrownBy(() -> ltiService.authenticateLtiUser("root@test.com", "username", "first", "last", false));
    }

    @Test
    void authenticateLtiUser_doesNotSignInAsTheOwnerOfTheDerivedLogin() {
        SecurityContextHolder.getContext().setAuthentication(null);
        User owner = new User();
        owner.setId(2L);
        owner.setLogin("username");
        owner.setEmail("owner@test.com");
        when(userRepository.findOneByLogin("username")).thenReturn(Optional.of(owner));
        when(userRepository.findOneByLogin("username2")).thenReturn(Optional.empty());
        User created = new User();
        created.setId(3L);
        created.setLogin("username2");
        created.setPassword("password");
        when(userCreationService.createUser(any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean())).thenReturn(created);

        ltiService.authenticateLtiUser("someone.else@test.com", "username", "first", "last", false);

        ArgumentCaptor<String> loginCaptor = ArgumentCaptor.forClass(String.class);
        verify(userCreationService).createUser(loginCaptor.capture(), any(), any(), any(), eq("someone.else@test.com"), any(), any(), any(), anyBoolean());
        assertThat(loginCaptor.getValue()).isEqualTo("username2");
        assertThat(SecurityContextHolder.getContext().getAuthentication().getPrincipal()).isEqualTo("username2");
    }

    @Test
    void authenticateLtiUser_longLoginKeepsTheSuffixWithinTheMaximumLength() {
        SecurityContextHolder.getContext().setAuthentication(null);
        String login = "l".repeat(Constants.USERNAME_MAX_LENGTH);
        User owner = new User();
        owner.setEmail("owner@test.com");
        when(userRepository.findOneByLogin(login)).thenReturn(Optional.of(owner));
        when(userRepository.findOneByLogin(login.substring(0, Constants.USERNAME_MAX_LENGTH - 1) + "2")).thenReturn(Optional.empty());
        User created = new User();
        created.setId(3L);
        created.setLogin("created");
        created.setPassword("password");
        when(userCreationService.createUser(any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean())).thenReturn(created);

        ltiService.authenticateLtiUser("someone.else@test.com", login, "first", "last", false);

        ArgumentCaptor<String> loginCaptor = ArgumentCaptor.forClass(String.class);
        verify(userCreationService).createUser(loginCaptor.capture(), any(), any(), any(), any(), any(), any(), any(), anyBoolean());
        assertThat(loginCaptor.getValue()).hasSize(Constants.USERNAME_MAX_LENGTH).endsWith("2");
    }

    @Test
    void authenticateLtiUser_retriesWhenAnotherLaunchTookTheLoginInTheMeantime() {
        SecurityContextHolder.getContext().setAuthentication(null);
        User owner = new User();
        owner.setEmail("owner@test.com");
        // The login is free when it is looked up, but taken when the account is saved. The second lookup finds the other launch's account.
        when(userRepository.findOneByLogin("username")).thenReturn(Optional.empty(), Optional.empty(), Optional.of(owner));
        when(userRepository.findOneByLogin("username2")).thenReturn(Optional.empty());
        User created = new User();
        created.setId(3L);
        created.setLogin("username2");
        created.setPassword("password");
        when(userCreationService.createUser(eq("username"), any(), any(), any(), any(), any(), any(), any(), anyBoolean()))
                .thenThrow(new DataIntegrityViolationException("duplicate"));
        when(userCreationService.createUser(eq("username2"), any(), any(), any(), any(), any(), any(), any(), anyBoolean())).thenReturn(created);

        ltiService.authenticateLtiUser("someone.else@test.com", "username", "first", "last", false);

        assertThat(SecurityContextHolder.getContext().getAuthentication().getPrincipal()).isEqualTo("username2");
    }

    @Test
    void authenticateLtiUser_givesUpAfterRepeatedCollisions() {
        SecurityContextHolder.getContext().setAuthentication(null);
        when(userRepository.findOneByLogin(any())).thenReturn(Optional.empty());
        when(userCreationService.createUser(any(), any(), any(), any(), any(), any(), any(), any(), anyBoolean())).thenThrow(new DataIntegrityViolationException("duplicate"));

        assertThatExceptionOfType(DataIntegrityViolationException.class)
                .isThrownBy(() -> ltiService.authenticateLtiUser("someone.else@test.com", "username", "first", "last", false));
    }

    private void trustExternalSystems() throws Exception {
        var field = LtiService.class.getDeclaredField("trustExternalLTISystems");
        field.setAccessible(true);
        field.set(ltiService, true);
    }

    @Test
    void isNotLtiCreatedUser() {
        // No row at all, which is how an account that no launch created is represented.
        when(userLtiRepository.existsByUserIdAndCreatedByLaunchIsTrue(user.getId())).thenReturn(false);

        assertThat(ltiService.isLtiCreatedUser(user)).isFalse();
    }
}
