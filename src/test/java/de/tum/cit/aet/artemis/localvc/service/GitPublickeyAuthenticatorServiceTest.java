package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyByte;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.UnknownHostException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.NamedParameterSpec;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import org.apache.sshd.certificate.OpenSshCertificateBuilder;
import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.util.buffer.Buffer;
import org.apache.sshd.common.util.buffer.ByteArrayBuffer;
import org.apache.sshd.common.util.security.SecurityUtils;
import org.apache.sshd.server.session.ServerSession;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.admin.service.RateLimitConfigurationService;
import de.tum.cit.aet.artemis.admin.service.RateLimitService;
import de.tum.cit.aet.artemis.communication.service.WebsocketMessagingService;
import de.tum.cit.aet.artemis.core.config.BuildAgentNetworkPolicy;
import de.tum.cit.aet.artemis.core.security.RateLimitType;
import de.tum.cit.aet.artemis.core.service.ProfileService;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.localci.service.BuildAgentAddressRegistryService;
import de.tum.cit.aet.artemis.localci.service.DistributedDataAccessService;
import de.tum.cit.aet.artemis.localvc.service.ssh.SshConstants;
import de.tum.cit.aet.artemis.programming.domain.UserSshPublicKey;
import de.tum.cit.aet.artemis.programming.repository.UserSshPublicKeyRepository;
import inet.ipaddr.IPAddress;

/**
 * Unit tests for authenticating a git operation over SSH by public key.
 * <p>
 * An SSH key is a credential of its own: nothing else on this path consults the account, so whatever this method accepts
 * gets read and write access to the user's repositories. The interesting cases are therefore the ones where a key exists
 * but must still be refused - because it expired, because it does not match, or because the account behind it is no
 * longer allowed to log in at all.
 */
@ExtendWith(MockitoExtension.class)
class GitPublickeyAuthenticatorServiceTest {

    private static final long USER_ID = 42L;

    private static final String SERVER_URL = "https://artemis.example.org";

    private static KeyPair keyPair;

    private static KeyPair otherKeyPair;

    @Mock
    private UserTestRepository userRepository;

    @Mock
    private UserSshPublicKeyRepository userSshPublicKeyRepository;

    @Mock
    private RateLimitService rateLimitService;

    @Mock
    private BuildAgentNetworkPolicy buildAgentNetworkPolicy;

    @Mock
    private DistributedDataAccessService distributedDataAccessService;

    @Mock
    private BuildAgentAddressRegistryService buildAgentAddressRegistryService;

    @Mock
    private FeatureToggleService featureToggleService;

    @Mock
    private ServerSession session;

    private GitPublickeyAuthenticatorService authenticatorService;

    @BeforeAll
    static void generateKeys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keyPair = generator.generateKeyPair();
        otherKeyPair = generator.generateKeyPair();
    }

    @BeforeEach
    void setUp() {
        authenticatorService = new GitPublickeyAuthenticatorService(userRepository, Optional.of(distributedDataAccessService), userSshPublicKeyRepository, rateLimitService,
                buildAgentNetworkPolicy, Optional.of(buildAgentAddressRegistryService), featureToggleService);
        ReflectionTestUtils.setField(authenticatorService, "artemisServerUrl", SERVER_URL);
        lenient().when(featureToggleService.isFeatureEnabled(Feature.SshLegacyUserKeys)).thenReturn(true);
        // A notice to the client is written into a buffer that the session hands out.
        lenient().when(session.createBuffer(anyByte(), anyInt())).thenAnswer(invocation -> new ByteArrayBuffer());
        // Rate limiting is keyed by the client address, so the session has to report one for every path that reaches it.
        lenient().when(session.getClientAddress()).thenReturn(new InetSocketAddress("192.0.2.10", 52000));
    }

    private static UserSshPublicKey storedKey(PublicKey publicKey, ZonedDateTime expiryDate) {
        UserSshPublicKey storedKey = new UserSshPublicKey();
        storedKey.setUserId(USER_ID);
        storedKey.setLabel("laptop");
        storedKey.setPublicKey(PublicKeyEntry.toString(publicKey));
        storedKey.setExpiryDate(expiryDate);
        return storedKey;
    }

    private static User user(boolean activated, boolean deleted) {
        User user = new User();
        user.setId(USER_ID);
        user.setLogin("ge12abc");
        user.setActivated(activated);
        user.setDeleted(deleted);
        return user;
    }

    private void withStoredKey(UserSshPublicKey storedKey) {
        when(userSshPublicKeyRepository.findByKeyHash(anyString())).thenReturn(Optional.of(storedKey));
    }

    @Test
    void authenticate_withAKeyThatMatchesAnActiveAccount_succeedsAndRemembersTheUser() {
        withStoredKey(storedKey(keyPair.getPublic(), null));
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(true, false)));

        boolean authenticated = authenticatorService.authenticate("ge12abc", keyPair.getPublic(), session);

        assertThat(authenticated).isTrue();
        // Everything downstream reads the user off the session, so authenticating without setting it would let the request through as nobody.
        verify(session).setAttribute(eq(SshConstants.USER_KEY), any(User.class));
        verify(session).setAttribute(SshConstants.IS_BUILD_AGENT_KEY, false);
    }

    @ParameterizedTest
    @ValueSource(strings = { "RSA-2048", "P-256", "Ed25519" })
    void authenticate_withALegacyKeyWhileLegacyKeysAreSwitchedOff_refusesBeforeLookingAtTheAccount(String kind) throws Exception {
        var legacyKey = publicKey(kind);
        when(featureToggleService.isFeatureEnabled(Feature.SshLegacyUserKeys)).thenReturn(false);
        withStoredKey(storedKey(legacyKey, null));

        assertThat(authenticatorService.authenticate("ge12abc", legacyKey, session)).isFalse();

        // The switch must not depend on the account or the rate limit being looked at first.
        verify(userRepository, never()).findById(any());
        verify(session, never()).setAttribute(eq(SshConstants.USER_KEY), any());
    }

    @Test
    void authenticate_withALegacyKeyWhileLegacyKeysAreSwitchedOff_tellsTheClientWhyOnceForEachSession() throws Exception {
        var legacyKey = publicKey("Ed25519");
        when(featureToggleService.isFeatureEnabled(Feature.SshLegacyUserKeys)).thenReturn(false);
        withStoredKey(storedKey(legacyKey, null));
        // The session remembers that it was told: the first time nothing was stored, from then on the mark is.
        when(session.setAttribute(SshConstants.LEGACY_KEY_NOTICE_SENT_KEY, true)).thenReturn(null, true);

        assertThat(authenticatorService.authenticate("ge12abc", legacyKey, session)).isFalse();
        assertThat(authenticatorService.authenticate("ge12abc", legacyKey, session)).isFalse();

        ArgumentCaptor<Buffer> notice = ArgumentCaptor.forClass(Buffer.class);
        verify(session).writePacket(notice.capture());
        assertThat(notice.getValue().getString()).contains("no longer accepts", "ECDSA P-521", "HTTPS", SERVER_URL + "/user-settings/credentials");
        // The client is told and offers its next key. Ending the session here would keep a user with an accepted key from ever offering it.
        verify(session, never()).disconnect(anyInt(), anyString());
    }

    /**
     * The state of the switch is kept in the distributed store, which can be unreachable while a node starts or reconnects. A key that can no longer be added is
     * then refused, and a key of an accepted type is not affected, because it never asks for the switch.
     */
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void authenticate_whileTheStateOfTheSwitchCannotBeRead_refusesLegacyKeysAndStillAcceptsOthers(boolean storeIsRunning) throws Exception {
        var distributedDataProvider = mock(DistributedDataProvider.class);
        when(distributedDataProvider.isInstanceRunning()).thenReturn(storeIsRunning);
        lenient().when(distributedDataProvider.getMap(anyString())).thenThrow(new IllegalStateException("the store does not answer"));
        var unreadableToggles = new FeatureToggleService(mock(WebsocketMessagingService.class), distributedDataProvider, mock(ProfileService.class),
                mock(RateLimitConfigurationService.class), false, true, true, false);
        authenticatorService = new GitPublickeyAuthenticatorService(userRepository, Optional.of(distributedDataAccessService), userSshPublicKeyRepository, rateLimitService,
                buildAgentNetworkPolicy, Optional.of(buildAgentAddressRegistryService), unreadableToggles);
        var legacyKey = publicKey("Ed25519");
        withStoredKey(storedKey(legacyKey, null));

        assertThat(authenticatorService.authenticate("ge12abc", legacyKey, session)).isFalse();
        verify(userRepository, never()).findById(any());

        var acceptedKey = publicKey("P-521");
        withStoredKey(storedKey(acceptedKey, null));
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(true, false)));
        Mockito.clearInvocations(distributedDataProvider);

        assertThat(authenticatorService.authenticate("ge12abc", acceptedKey, session)).isTrue();
        verifyNoInteractions(distributedDataProvider);
    }

    @ParameterizedTest
    @ValueSource(strings = { "RSA-1024", "RSA-2048", "P-256", "Ed25519" })
    void authenticate_withALegacyKeyWhileLegacyKeysAreSwitchedOn_succeeds(String kind) throws Exception {
        var legacyKey = publicKey(kind);
        withStoredKey(storedKey(legacyKey, null));
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(true, false)));

        assertThat(authenticatorService.authenticate("ge12abc", legacyKey, session)).isTrue();
        verify(session).setAttribute(eq(SshConstants.USER_KEY), any(User.class));
    }

    @ParameterizedTest
    @ValueSource(strings = { "RSA-3072", "P-384", "P-521" })
    void authenticate_withAnAcceptedKeyWhileLegacyKeysAreSwitchedOff_stillSucceeds(String kind) throws Exception {
        var acceptedKey = publicKey(kind);
        // The switch is only read for a key that can no longer be added, so a key of an accepted type never consults it.
        lenient().when(featureToggleService.isFeatureEnabled(Feature.SshLegacyUserKeys)).thenReturn(false);
        withStoredKey(storedKey(acceptedKey, null));
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(true, false)));

        assertThat(authenticatorService.authenticate("ge12abc", acceptedKey, session)).isTrue();
        verify(session).setAttribute(eq(SshConstants.USER_KEY), any(User.class));
    }

    @Test
    void authenticate_withACertificateThatWasStoredEarlier_isRefusedBeforeLookingAtTheAccount() throws Exception {
        var certificateAuthority = KeyPairGenerator.getInstance("EC").generateKeyPair();
        PublicKey certificate = OpenSshCertificateBuilder.userCertificate().id("test").publicKey(publicKey("P-521")).sign(certificateAuthority);
        withStoredKey(storedKey(certificate, null));

        // Certificates could be added once but never authenticated. This holds whatever the switch for the earlier keys says, here it is on.
        assertThat(authenticatorService.authenticate("ge12abc", certificate, session)).isFalse();

        verify(userRepository, never()).findById(any());
        verify(session, never()).setAttribute(eq(SshConstants.USER_KEY), any());
    }

    @Test
    void authenticate_withAnUnregisteredLegacyKeyWhileLegacyKeysAreSwitchedOff_receivesTheSamePolicyNotice() throws Exception {
        var legacyKey = publicKey("RSA-2048");
        when(featureToggleService.isFeatureEnabled(Feature.SshLegacyUserKeys)).thenReturn(false);
        when(userSshPublicKeyRepository.findByKeyHash(anyString())).thenReturn(Optional.empty());
        when(distributedDataAccessService.getBuildAgentInformation()).thenReturn(List.of());

        assertThat(authenticatorService.authenticate("git", legacyKey, session)).isFalse();

        verify(distributedDataAccessService).getBuildAgentInformation();
        verify(session).writePacket(any(Buffer.class));
    }

    /**
     * Creates a fresh public key of the given type and size, for example {@code RSA-3072}, {@code P-521} or {@code Ed25519}.
     */
    private static PublicKey publicKey(String kind) throws Exception {
        KeyPairGenerator generator;
        if (kind.startsWith("RSA-")) {
            generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(Integer.parseInt(kind.substring("RSA-".length())));
        }
        else if ("Ed25519".equals(kind)) {
            generator = SecurityUtils.getKeyPairGenerator(SecurityUtils.EDDSA);
            generator.initialize(NamedParameterSpec.ED25519);
        }
        else {
            generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp" + kind.substring("P-".length()) + "r1"));
        }
        return generator.generateKeyPair().getPublic();
    }

    @Test
    void authenticate_withAKeyThatHasNotExpiredYet_succeeds() {
        withStoredKey(storedKey(keyPair.getPublic(), ZonedDateTime.now().plusDays(1)));
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(true, false)));

        assertThat(authenticatorService.authenticate("ge12abc", keyPair.getPublic(), session)).isTrue();
    }

    @Test
    void authenticate_withAnExpiredKey_isRefusedAndTheSessionIsTold() throws Exception {
        // A key that expired has to stop working, and the user has to learn why rather than seeing an unexplained refusal.
        withStoredKey(storedKey(keyPair.getPublic(), ZonedDateTime.now().minusDays(1)));

        assertThat(authenticatorService.authenticate("ge12abc", keyPair.getPublic(), session)).isFalse();
        verify(session).disconnect(anyInt(), contains("expired"));
        verify(userRepository, never()).findById(any());
    }

    @Test
    void authenticate_withAKeyOfADeactivatedAccount_isRefused() {
        // Nothing else on this path consults account state, so without this check a deactivated user would keep access through a key issued earlier.
        withStoredKey(storedKey(keyPair.getPublic(), null));
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(false, false)));

        assertThat(authenticatorService.authenticate("ge12abc", keyPair.getPublic(), session)).isFalse();
        verify(session, never()).setAttribute(eq(SshConstants.USER_KEY), any(User.class));
    }

    @Test
    void authenticate_withAKeyOfADeletedAccount_isRefused() {
        withStoredKey(storedKey(keyPair.getPublic(), null));
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(true, true)));

        assertThat(authenticatorService.authenticate("ge12abc", keyPair.getPublic(), session)).isFalse();
        verify(session, never()).setAttribute(eq(SshConstants.USER_KEY), any(User.class));
    }

    @Test
    void authenticate_withAKeyWhoseOwnerNoLongerExists_isRefused() {
        withStoredKey(storedKey(keyPair.getPublic(), null));
        when(userRepository.findById(USER_ID)).thenReturn(Optional.empty());

        assertThat(authenticatorService.authenticate("ge12abc", keyPair.getPublic(), session)).isFalse();
    }

    @Test
    void authenticate_whenTheStoredKeyDoesNotMatchTheOfferedOne_isRefused() {
        // The lookup is by fingerprint, so a collision or a tampered record must not be enough on its own: the keys themselves have to match.
        withStoredKey(storedKey(keyPair.getPublic(), null));
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(true, false)));

        assertThat(authenticatorService.authenticate("ge12abc", otherKeyPair.getPublic(), session)).isFalse();
        verify(session, never()).setAttribute(eq(SshConstants.USER_KEY), any(User.class));
    }

    @Test
    void authenticate_whenTheClientIsRateLimited_isRefusedWithoutReadingTheAccount() {
        // The rate limit is what makes guessing keys expensive, so it has to be enforced before any account lookup.
        withStoredKey(storedKey(keyPair.getPublic(), null));
        doThrow(new RuntimeException("too many attempts")).when(rateLimitService).enforcePerMinute(any(), any());

        assertThat(authenticatorService.authenticate("ge12abc", keyPair.getPublic(), session)).isFalse();
        verify(userRepository, never()).findById(any());
    }

    @Test
    void authenticate_fromAPeerWhoseAddressCarriesAHostname_stillRateLimitsPerClient() throws UnknownHostException {
        // A reverse-resolved peer reports its hostname from getHostString(), which parses to no address at all. Keying
        // the bucket on that put every such client into one shared bucket, so they spent each other's budget.
        withStoredKey(storedKey(keyPair.getPublic(), null));
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user(true, false)));
        when(session.getClientAddress())
                .thenReturn(new InetSocketAddress(InetAddress.getByAddress("host-192-0-2-10.dialup.example.net", new byte[] { (byte) 192, 0, 2, 10 }), 52000));

        assertThat(authenticatorService.authenticate("ge12abc", keyPair.getPublic(), session)).isTrue();

        ArgumentCaptor<IPAddress> clientId = ArgumentCaptor.forClass(IPAddress.class);
        verify(rateLimitService).enforcePerMinute(clientId.capture(), eq(RateLimitType.GIT_AUTHENTICATION));
        assertThat(clientId.getValue()).isNotNull();
        assertThat(clientId.getValue().toString()).isEqualTo("192.0.2.10");
    }

    @Test
    void authenticate_fromAPeerWithoutAUsableAddress_isRefusedWithoutReadingTheAccount() {
        // Nothing identifies the client, so there is no bucket to charge and no way to bound the guessing.
        withStoredKey(storedKey(keyPair.getPublic(), null));
        when(session.getClientAddress()).thenReturn(new SocketAddress() {
        });

        assertThat(authenticatorService.authenticate("ge12abc", keyPair.getPublic(), session)).isFalse();

        verify(rateLimitService, never()).enforcePerMinute(any(), any());
        verify(userRepository, never()).findById(any());
    }

    @Test
    void authenticate_withAKeyNobodyRegistered_fallsThroughToTheBuildAgents() {
        // An unknown key is not necessarily a user's: build agents authenticate the same way, with keys that are not stored per user.
        when(userSshPublicKeyRepository.findByKeyHash(anyString())).thenReturn(Optional.empty());
        when(distributedDataAccessService.getBuildAgentInformation()).thenReturn(List.of());

        assertThat(authenticatorService.authenticate("buildagent", keyPair.getPublic(), session)).isFalse();
        verify(distributedDataAccessService).getBuildAgentInformation();
    }
}
