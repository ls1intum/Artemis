package de.tum.cit.aet.artemis.localvc.service.ssh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

import org.apache.sshd.client.ClientBuilder;
import org.apache.sshd.client.SshClient;
import org.apache.sshd.client.keyverifier.AcceptAllServerKeyVerifier;
import org.apache.sshd.client.session.ClientSession;
import org.apache.sshd.common.kex.BuiltinDHFactories;
import org.apache.sshd.common.kex.KexProposalOption;
import org.apache.sshd.common.kex.KeyExchangeFactory;
import org.apache.sshd.server.ServerBuilder;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * Runs the listener against a real SSH server and client, so that what the library reports in the callback is verified and not assumed: the key exchange that the two
 * agreed on, the identification string of the client, and which of the two proposals belongs to the client.
 */
class SshSessionMetricsRealServerTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    @TempDir
    Path tempDir;

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    private SshServer server;

    private SshClient client;

    @BeforeEach
    void setUp() {
        server = SshServer.setUpDefaultServer();
        server.setPort(0);
        SimpleGeneratorHostKeyProvider hostKeys = new SimpleGeneratorHostKeyProvider(tempDir.resolve("hostkey.ser"));
        hostKeys.setAlgorithm("EC");
        hostKeys.setKeySize(256);
        server.setKeyPairProvider(hostKeys);
        server.addSessionListener(new SshSessionMetrics(registry));
        client = SshClient.setUpDefaultClient();
        client.setServerKeyVerifier(AcceptAllServerKeyVerifier.INSTANCE);
    }

    @AfterEach
    void tearDown() throws Exception {
        client.stop();
        server.stop();
    }

    private static List<KeyExchangeFactory> clientKex(BuiltinDHFactories... factories) {
        return Arrays.stream(factories).map(ClientBuilder.DH2KEX).toList();
    }

    private static List<KeyExchangeFactory> serverKex(BuiltinDHFactories... factories) {
        return Arrays.stream(factories).map(ServerBuilder.DH2KEX).toList();
    }

    private ClientSession connect() throws Exception {
        server.start();
        client.start();
        return client.connect("someone", "127.0.0.1", server.getPort()).verify(TIMEOUT).getSession();
    }

    private void awaitMeter(String name) {
        await().atMost(TIMEOUT).until(() -> !registry.find(name).meters().isEmpty());
    }

    @Test
    void recordsTheKeyExchangeThatClientAndServerAgreedOnAndTheClientProduct() throws Exception {
        client.setKeyExchangeFactories(clientKex(BuiltinDHFactories.mlkem768x25519, BuiltinDHFactories.curve25519));
        server.setKeyExchangeFactories(serverKex(BuiltinDHFactories.mlkem768x25519, BuiltinDHFactories.curve25519));

        try (ClientSession session = connect()) {
            awaitMeter(SshSessionMetrics.SESSIONS_METER);
            String negotiated = session.getNegotiatedKexParameter(KexProposalOption.ALGORITHMS);

            assertThat(negotiated).startsWith("mlkem");
            assertThat(registry.find(SshSessionMetrics.SESSIONS_METER).counters()).singleElement().satisfies(counter -> {
                assertThat(counter.getId().getTag("kex")).isEqualTo(negotiated);
                assertThat(counter.getId().getTag("postquantum")).isEqualTo("true");
                assertThat(counter.getId().getTag("client")).isEqualTo("Apache-MINA");
                assertThat(counter.count()).isEqualTo(1);
            });
        }
    }

    @Test
    void recordsAClassicalKeyExchangeAsNotPostQuantum() throws Exception {
        client.setKeyExchangeFactories(clientKex(BuiltinDHFactories.ecdhp256));

        try (ClientSession session = connect()) {
            awaitMeter(SshSessionMetrics.SESSIONS_METER);

            assertThat(registry.find(SshSessionMetrics.SESSIONS_METER).counters()).singleElement().satisfies(counter -> {
                assertThat(counter.getId().getTag("kex")).isEqualTo("ecdh-sha2-nistp256");
                assertThat(counter.getId().getTag("postquantum")).isEqualTo("false");
            });
        }
    }

    @Test
    void recordsAClientThatCannotDoPostQuantumWhenTheServerRequiresIt() throws Exception {
        client.setKeyExchangeFactories(clientKex(BuiltinDHFactories.ecdhp256));
        server.setKeyExchangeFactories(serverKex(BuiltinDHFactories.mlkem768x25519));
        server.start();
        client.start();

        // The connection is refused, which is the point: the client would be shut out.
        try (ClientSession session = client.connect("someone", "127.0.0.1", server.getPort()).verify(TIMEOUT).getSession()) {
            session.auth().verify(TIMEOUT);
        }
        catch (Exception expected) {
            // the key exchange fails
        }

        awaitMeter(SshSessionMetrics.NEGOTIATION_FAILURES_METER);
        assertThat(registry.find(SshSessionMetrics.SESSIONS_METER).meters()).isEmpty();
        assertThat(registry.find(SshSessionMetrics.NEGOTIATION_FAILURES_METER).counters()).singleElement().satisfies(counter -> {
            assertThat(counter.getId().getTag("offersPostQuantum")).isEqualTo("false");
            assertThat(counter.getId().getTag("client")).isEqualTo("Apache-MINA");
        });
    }

    @Test
    void recordsAClientThatOffersPostQuantumWhichTheServerDoesNotSupport() throws Exception {
        client.setKeyExchangeFactories(clientKex(BuiltinDHFactories.mlkem768x25519));
        server.setKeyExchangeFactories(serverKex(BuiltinDHFactories.ecdhp256));
        server.start();
        client.start();

        try (ClientSession session = client.connect("someone", "127.0.0.1", server.getPort()).verify(TIMEOUT).getSession()) {
            session.auth().verify(TIMEOUT);
        }
        catch (Exception expected) {
            // the key exchange fails
        }

        awaitMeter(SshSessionMetrics.NEGOTIATION_FAILURES_METER);
        assertThat(registry.find(SshSessionMetrics.NEGOTIATION_FAILURES_METER).counters()).singleElement()
                .satisfies(counter -> assertThat(counter.getId().getTag("offersPostQuantum")).isEqualTo("true"));
        assertThat(registry.getMeters()).extracting(meter -> meter.getId().getName()).doesNotContain(SshSessionMetrics.SESSIONS_METER);
        assertThat(registry.getMeters().stream().map(Meter::getId).toList()).hasSize(1);
    }
}
