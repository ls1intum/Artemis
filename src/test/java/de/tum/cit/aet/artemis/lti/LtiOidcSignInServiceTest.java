package de.tum.cit.aet.artemis.lti;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.lti.domain.LtiPlatformConfiguration;
import de.tum.cit.aet.artemis.lti.dto.Lti13LaunchRequest;
import de.tum.cit.aet.artemis.lti.service.LtiOidcSignInService;
import de.tum.cit.aet.artemis.lti.service.LtiOidcSignInService.PendingLaunch;
import de.tum.cit.aet.artemis.lti.test_repository.LtiPlatformConfigurationTestRepository;

class LtiOidcSignInServiceTest {

    private static final String REGISTRATION_ID = "edx";

    private static final String EMAIL = "learner@example.org";

    private final DistributedDataProvider distributedDataProvider = mock(DistributedDataProvider.class);

    @SuppressWarnings("unchecked")
    private final DistributedMap<String, PendingLaunch> pendingLaunches = mock(DistributedMap.class);

    private final LtiPlatformConfigurationTestRepository platformRepository = mock(LtiPlatformConfigurationTestRepository.class);

    private final UserTestRepository userRepository = mock(UserTestRepository.class);

    @BeforeEach
    void setUp() {
        doReturn(pendingLaunches).when(distributedDataProvider).getExpiringMap(anyString(), any());
        doReturn(Optional.of(platform(true))).when(platformRepository).findByRegistrationId(REGISTRATION_ID);
        doReturn(Optional.empty()).when(userRepository).findOneByEmailIgnoreCase(EMAIL);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void isSignInRequired_withoutAccount_isTrue() {
        assertThat(service(true).isSignInRequired(REGISTRATION_ID, EMAIL)).isTrue();
    }

    @Test
    void isSignInRequired_forAccountOfTheIdentityProvider_isTrue() {
        doReturn(Optional.of(account(EMAIL, false))).when(userRepository).findOneByEmailIgnoreCase(EMAIL);

        assertThat(service(true).isSignInRequired(REGISTRATION_ID, EMAIL)).isTrue();
    }

    @Test
    void isSignInRequired_forInternalAccount_keepsThePasswordSignIn() {
        doReturn(Optional.of(account(EMAIL, true))).when(userRepository).findOneByEmailIgnoreCase(EMAIL);

        assertThat(service(true).isSignInRequired(REGISTRATION_ID, EMAIL)).isFalse();
    }

    @Test
    void isSignInRequired_whenOidcSignInIsDisabled_isFalse() {
        assertThat(service(false).isSignInRequired(REGISTRATION_ID, EMAIL)).isFalse();
    }

    @Test
    void isSignInRequired_forPlatformWithoutTheSetting_isFalse() {
        doReturn(Optional.of(platform(false))).when(platformRepository).findByRegistrationId(REGISTRATION_ID);

        assertThat(service(true).isSignInRequired(REGISTRATION_ID, EMAIL)).isFalse();
    }

    @Test
    void isSignInRequired_forUnknownPlatform_isFalse() {
        assertThat(service(true).isSignInRequired("unknown", EMAIL)).isFalse();
    }

    @Test
    void isSignInRequired_whenSignedInWithTheEmailAddressOfTheLaunch_isFalse() {
        signIn(account("LEARNER@example.org", false));

        assertThat(service(true).isSignInRequired(REGISTRATION_ID, EMAIL)).isFalse();
    }

    @Test
    void isSignInRequired_whenSignedInAsSomebodyElse_isTrue() {
        signIn(account("other@example.org", false));

        assertThat(service(true).isSignInRequired(REGISTRATION_ID, EMAIL)).isTrue();
    }

    @Test
    void keepUntilSignIn_storesTheLaunchUnderARandomHandleWithATimeToLive() {
        Lti13LaunchRequest launchRequest = new Lti13LaunchRequest("iss", "sub", "deployment", "resource", "https://artemis/courses/1/exercises/2", null, REGISTRATION_ID);

        String handle = service(true).keepUntilSignIn(EMAIL, launchRequest, "lti-id-token");
        String otherHandle = service(true).keepUntilSignIn(EMAIL, launchRequest, "lti-id-token");

        ArgumentCaptor<PendingLaunch> stored = ArgumentCaptor.forClass(PendingLaunch.class);
        verify(pendingLaunches).put(eq(handle), stored.capture(), any());
        assertThat(stored.getValue()).isEqualTo(new PendingLaunch(EMAIL, launchRequest, "lti-id-token"));
        assertThat(handle).isNotBlank().isNotEqualTo(otherHandle);
    }

    @Test
    void take_removesTheLaunchSoThatAHandleIsUsedOnce() {
        PendingLaunch pendingLaunch = new PendingLaunch(EMAIL, null, "lti-id-token");
        doReturn(pendingLaunch).when(pendingLaunches).remove("handle");

        assertThat(service(true).take("handle")).contains(pendingLaunch);
        assertThat(service(true).take(" ")).isEmpty();
        verify(pendingLaunches, never()).remove(" ");
    }

    @Test
    void isLaunchFor_comparesTheEmailAddressIgnoringCase() {
        PendingLaunch pendingLaunch = new PendingLaunch(EMAIL, null, "lti-id-token");

        assertThat(LtiOidcSignInService.isLaunchFor(pendingLaunch, account("Learner@Example.org", false))).isTrue();
        assertThat(LtiOidcSignInService.isLaunchFor(pendingLaunch, account("other@example.org", false))).isFalse();
        assertThat(LtiOidcSignInService.isLaunchFor(pendingLaunch, account(null, false))).isFalse();
    }

    private LtiOidcSignInService service(boolean oidcEnabled) {
        var environment = new MockEnvironment().withProperty("artemis.user-management.oidc.enabled", String.valueOf(oidcEnabled));
        return new LtiOidcSignInService(distributedDataProvider, platformRepository, userRepository, environment);
    }

    private void signIn(User user) {
        doReturn(user).when(userRepository).getUser();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user.getLogin(), null, List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    private static LtiPlatformConfiguration platform(boolean oidcSignIn) {
        LtiPlatformConfiguration platform = new LtiPlatformConfiguration();
        platform.setRegistrationId(REGISTRATION_ID);
        platform.setOidcSignIn(oidcSignIn);
        return platform;
    }

    private static User account(String email, boolean internal) {
        User user = new User();
        user.setId(7L);
        user.setLogin("learner");
        user.setEmail(email);
        user.setInternal(internal);
        return user;
    }
}
