package de.tum.cit.aet.artemis.localvc.service.ssh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.apache.sshd.client.ClientBuilder;
import org.apache.sshd.client.SshClient;
import org.apache.sshd.client.keyverifier.AcceptAllServerKeyVerifier;
import org.apache.sshd.client.session.ClientSession;
import org.apache.sshd.client.session.ClientSession.ClientSessionEvent;
import org.apache.sshd.common.kex.BuiltinDHFactories;
import org.apache.sshd.common.kex.KexProposalOption;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.core.config.SshProxyProtocolConfiguration;
import de.tum.cit.aet.artemis.localvc.service.GitPublickeyAuthenticatorService;
import de.tum.cit.aet.artemis.localvc.service.SshGitCommandFactoryService;
import de.tum.cit.aet.artemis.localvc.service.SshGitLocationResolverService;

/**
 * Starts the server that {@link SshConfiguration} builds and lets real clients negotiate with it, so that the key exchange methods are those that the server really offers
 * and accepts, not those that the configuration lists.
 */
class SshConfigurationKeyExchangeTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private static final List<String> HYBRID_METHODS = List.of("mlkem768x25519-sha256", "sntrup761x25519-sha512", "sntrup761x25519-sha512@openssh.com", "mlkem1024nistp384-sha384",
            "mlkem768nistp256-sha256");

    private static final List<String> CLASSICAL_METHODS = List.of("ecdh-sha2-nistp384", "ecdh-sha2-nistp521", "diffie-hellman-group15-sha512", "diffie-hellman-group16-sha512",
            "diffie-hellman-group17-sha512", "diffie-hellman-group18-sha512");

    /** Not key exchange methods: the server announces two protocol extensions in the same list. */
    private static final List<String> EXTENSION_MARKERS = List.of("ext-info-s", "kex-strict-s-v00@openssh.com");

    @TempDir
    Path tempDir;

    private SshServer server;

    private SshClient client;

    @BeforeEach
    void startServer() throws Exception {
        SshConfiguration configuration = new SshConfiguration(mock(GitPublickeyAuthenticatorService.class), mock(SshGitCommandFactoryService.class, RETURNS_SELF),
                mock(SshGitLocationResolverService.class), new ProxyProtocolAcceptor(new SshProxyProtocolConfiguration()));
        ReflectionTestUtils.setField(configuration, "sshPort", 0);
        ReflectionTestUtils.setField(configuration, "sshHostKeyPath", Optional.empty());
        ReflectionTestUtils.setField(configuration, "artemisServerUrl", "http://localhost");
        ReflectionTestUtils.setField(configuration, "maxSessionsPerAddress", 0);
        server = configuration.sshServer();
        // The configuration keeps its generated host key in a fixed place, which tests running side by side would share
        server.setKeyPairProvider(new SimpleGeneratorHostKeyProvider(tempDir.resolve("hostkey.ser")));
        server.start();
        client = SshClient.setUpDefaultClient();
        client.setServerKeyVerifier(AcceptAllServerKeyVerifier.INSTANCE);
    }

    @AfterEach
    void stopServer() throws Exception {
        client.stop();
        server.stop();
    }

    /**
     * Connects and waits until the key exchange is over. No key is offered, so a session that got through the key exchange waits for authentication, and a session
     * without a common method is closed.
     */
    private ClientSession connect() throws Exception {
        client.start();
        ClientSession session = client.connect("someone", "127.0.0.1", server.getPort()).verify(TIMEOUT).getSession();
        session.waitFor(EnumSet.of(ClientSessionEvent.WAIT_AUTH, ClientSessionEvent.CLOSED), TIMEOUT);
        return session;
    }

    private void restrictClientTo(BuiltinDHFactories method) {
        client.setKeyExchangeFactories(List.of(ClientBuilder.DH2KEX.apply(method)));
    }

    @Test
    void theServerOffersExactlyTheListedMethods() throws Exception {
        try (ClientSession session = connect()) {
            List<String> offered = Arrays.asList(session.getServerKexProposals().get(KexProposalOption.ALGORITHMS).split(","));

            assertThat(offered).containsAll(EXTENSION_MARKERS);
            assertThat(offered.stream().filter(name -> !EXTENSION_MARKERS.contains(name))).containsExactlyElementsOf(concat(HYBRID_METHODS, CLASSICAL_METHODS));
        }
    }

    @Test
    void aClientWithTheDefaultsOfTheLibraryUsesAHybridMethod() throws Exception {
        try (ClientSession session = connect()) {
            assertThat(session.getSessionState()).contains(ClientSessionEvent.WAIT_AUTH);
            assertThat(session.getNegotiatedKexParameter(KexProposalOption.ALGORITHMS)).isIn(HYBRID_METHODS);
        }
    }

    @ParameterizedTest
    @EnumSource(value = BuiltinDHFactories.class, names = { "mlkem768x25519", "sntrup761x25519", "ecdhp384", "ecdhp521", "dhg15_512", "dhg16_512" })
    void aClientThatOnlyKnowsOneOfTheListedMethodsConnects(BuiltinDHFactories method) throws Exception {
        restrictClientTo(method);

        try (ClientSession session = connect()) {
            assertThat(session.getSessionState()).contains(ClientSessionEvent.WAIT_AUTH);
            assertThat(session.getNegotiatedKexParameter(KexProposalOption.ALGORITHMS)).isEqualTo(method.getName());
        }
    }

    @ParameterizedTest
    @EnumSource(value = BuiltinDHFactories.class, names = { "curve25519", "curve25519_libssh", "curve448", "ecdhp256", "dhg14_256", "dhgex256" })
    void aClientThatOnlyKnowsAMethodThatIsNotListedCannotConnect(BuiltinDHFactories method) throws Exception {
        restrictClientTo(method);

        try (ClientSession session = connect()) {
            Set<ClientSessionEvent> state = session.getSessionState();

            assertThat(state).contains(ClientSessionEvent.CLOSED).doesNotContain(ClientSessionEvent.WAIT_AUTH);
            assertThat(session.getNegotiatedKexParameter(KexProposalOption.ALGORITHMS)).isNull();
        }
    }

    private static List<String> concat(List<String> first, List<String> second) {
        return Stream.concat(first.stream(), second.stream()).toList();
    }
}
