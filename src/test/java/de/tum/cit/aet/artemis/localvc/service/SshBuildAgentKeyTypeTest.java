package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.security.KeyPair;
import java.security.PublicKey;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.sshd.client.SshClient;
import org.apache.sshd.client.config.hosts.HostConfigEntryResolver;
import org.apache.sshd.client.keyverifier.AcceptAllServerKeyVerifier;
import org.apache.sshd.client.session.ClientSession;
import org.apache.sshd.common.SshException;
import org.apache.sshd.common.config.keys.KeyUtils;
import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.keyprovider.KeyIdentityProvider;
import org.apache.sshd.common.keyprovider.KeyPairProvider;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.env.MockEnvironment;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.admin.service.RateLimitService;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentInformation;
import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentStatus;
import de.tum.cit.aet.artemis.core.config.BuildAgentNetworkConfiguration;
import de.tum.cit.aet.artemis.core.config.BuildAgentNetworkPolicy;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.localci.service.BuildAgentAddressRegistryService;
import de.tum.cit.aet.artemis.localci.service.DistributedDataAccessService;
import de.tum.cit.aet.artemis.localvc.service.ssh.SshConstants;
import de.tum.cit.aet.artemis.programming.repository.UserSshPublicKeyRepository;

/**
 * A core node accepts the key that a build agent registered, whatever the type of the key. That lets build agents of different versions work side by side while an
 * installation is upgraded: build agents up to 10.8 register an RSA key, later ones an Ed25519 key, and current ones an ECDSA key on P-521.
 * <p>
 * Every case runs a real SSH client against a real SSH server that asks {@link GitPublickeyAuthenticatorService}, so the signature of the key type is negotiated and
 * verified, and the key is not only compared.
 */
class SshBuildAgentKeyTypeTest {

    private static final String AGENT_NAME = "artemis-build-agent-1";

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private final DistributedDataAccessService distributedDataAccessService = mock(DistributedDataAccessService.class);

    /** The names of the build agents that the server authenticated a session for. */
    private final List<String> authenticatedAgents = new CopyOnWriteArrayList<>();

    private SshServer server;

    private SshClient client;

    @BeforeEach
    void startServer() throws Exception {
        var userSshPublicKeyRepository = mock(UserSshPublicKeyRepository.class);
        // No user owns the key, so the authentication goes on to the build agents
        when(userSshPublicKeyRepository.findByKeyHash(any())).thenReturn(Optional.empty());
        var buildAgentAddressRegistryService = mock(BuildAgentAddressRegistryService.class);
        when(buildAgentAddressRegistryService.isRegisteredAddressOfAgent(AGENT_NAME, "127.0.0.1")).thenReturn(true);
        // Every feature reads as switched off, so this also shows that the switches for the keys of users do not apply to build agents
        var authenticator = new GitPublickeyAuthenticatorService(mock(UserRepository.class), Optional.of(distributedDataAccessService), userSshPublicKeyRepository,
                mock(RateLimitService.class), new BuildAgentNetworkPolicy(new BuildAgentNetworkConfiguration(), new MockEnvironment()),
                Optional.of(buildAgentAddressRegistryService), mock(FeatureToggleService.class));

        server = SshServer.setUpDefaultServer();
        server.setHost("127.0.0.1");
        server.setPort(0);
        server.setKeyPairProvider(new SimpleGeneratorHostKeyProvider());
        server.setPublickeyAuthenticator((username, key, session) -> {
            boolean authenticated = authenticator.authenticate(username, key, session);
            if (authenticated) {
                authenticatedAgents.add(session.getAttribute(SshConstants.BUILD_AGENT_NAME_KEY));
            }
            return authenticated;
        });
        server.start();
        client = SshClient.setUpDefaultClient();
        client.setServerKeyVerifier(AcceptAllServerKeyVerifier.INSTANCE);
        // Only the key of the test is offered, not the keys and the host configuration of whoever runs the test
        client.setKeyIdentityProvider(KeyIdentityProvider.EMPTY_KEYS_PROVIDER);
        client.setHostConfigEntryResolver(HostConfigEntryResolver.EMPTY);
        client.start();
    }

    @AfterEach
    void stopServer() throws Exception {
        client.stop();
        server.stop();
    }

    private void registerBuildAgentWith(PublicKey publicKey) {
        var agent = new BuildAgentInformation(new BuildAgentDTO(AGENT_NAME, "[127.0.0.1]:5701", AGENT_NAME), 1, 0, List.of(), BuildAgentStatus.IDLE,
                PublicKeyEntry.toString(publicKey), null, 0);
        when(distributedDataAccessService.getBuildAgentInformation()).thenReturn(List.of(agent));
    }

    private ClientSession connectWith(KeyPair keyPair) throws Exception {
        ClientSession session = client.connect("git", "127.0.0.1", server.getPort()).verify(TIMEOUT).getSession();
        session.addPublicKeyIdentity(keyPair);
        return session;
    }

    @ParameterizedTest
    @CsvSource({ "ssh-rsa,4096", "ssh-ed25519,256", "ecdsa-sha2-nistp521,521" })
    void aBuildAgentAuthenticatesWithTheKeyTypeOfItsVersion(String keyType, int keySize) throws Exception {
        KeyPair agentKey = KeyUtils.generateKeyPair(keyType, keySize);
        registerBuildAgentWith(agentKey.getPublic());

        try (ClientSession session = connectWith(agentKey)) {
            session.auth().verify(TIMEOUT);

            assertThat(session.isAuthenticated()).isTrue();
        }
        // The server asks twice for one authentication: whether it would accept the key, and then with the signature
        assertThat(authenticatedAgents).isNotEmpty().containsOnly(AGENT_NAME);
    }

    @Test
    void aKeyOfTheSameTypeThatNoBuildAgentRegisteredIsRefused() throws Exception {
        registerBuildAgentWith(KeyUtils.generateKeyPair(KeyPairProvider.ECDSA_SHA2_NISTP521, 521).getPublic());
        KeyPair otherKey = KeyUtils.generateKeyPair(KeyPairProvider.ECDSA_SHA2_NISTP521, 521);

        try (ClientSession session = connectWith(otherKey)) {
            assertThatThrownBy(() -> session.auth().verify(TIMEOUT)).isInstanceOf(SshException.class);

            assertThat(session.isAuthenticated()).isFalse();
        }
        assertThat(authenticatedAgents).isEmpty();
    }
}
