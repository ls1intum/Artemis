package de.tum.cit.aet.artemis.localvc.service.ssh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;

import org.apache.sshd.client.SshClient;
import org.apache.sshd.client.keyverifier.AcceptAllServerKeyVerifier;
import org.apache.sshd.client.session.ClientSession;
import org.apache.sshd.common.kex.KexProposalOption;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.core.config.SshProxyProtocolConfiguration;
import de.tum.cit.aet.artemis.localvc.service.GitPublickeyAuthenticatorService;
import de.tum.cit.aet.artemis.localvc.service.SshGitCommandFactoryService;
import de.tum.cit.aet.artemis.localvc.service.SshGitLocationResolverService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * The listener is only useful if the server of the application has it. This starts the server that {@link SshConfiguration} builds, with the defaults of the library for key
 * exchange, and checks that a session of a real client is counted.
 */
class SshConfigurationMetricsTest {

    @TempDir
    Path tempDir;

    @Test
    void theConfiguredServerCountsASessionByKeyExchangeAndClient() throws Exception {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        SshConfiguration configuration = new SshConfiguration(mock(GitPublickeyAuthenticatorService.class), mock(SshGitCommandFactoryService.class, RETURNS_SELF),
                mock(SshGitLocationResolverService.class), new ProxyProtocolAcceptor(new SshProxyProtocolConfiguration()), registry);
        ReflectionTestUtils.setField(configuration, "sshPort", 0);
        ReflectionTestUtils.setField(configuration, "sshHostKeyPath", Optional.empty());
        ReflectionTestUtils.setField(configuration, "artemisServerUrl", "http://localhost");
        ReflectionTestUtils.setField(configuration, "maxSessionsPerAddress", 0);
        SshServer server = configuration.sshServer();
        // The configuration keeps its generated host key in a fixed place, which tests running side by side would share
        server.setKeyPairProvider(new SimpleGeneratorHostKeyProvider(tempDir.resolve("hostkey.ser")));
        server.start();
        try (SshClient client = SshClient.setUpDefaultClient()) {
            client.setServerKeyVerifier(AcceptAllServerKeyVerifier.INSTANCE);
            client.start();

            try (ClientSession session = client.connect("someone", "127.0.0.1", server.getPort()).verify(Duration.ofSeconds(20)).getSession()) {
                await().atMost(Duration.ofSeconds(20)).until(() -> !registry.getMeters().isEmpty());
                assertThat(registry.getMeters().stream().map(meter -> meter.getId().toString()).toList()).as("all meters").hasSize(1).first().asString()
                        .startsWith("MeterId{name='artemis.ssh.sessions'");
                // The client knows the result only once the key exchange is over, which the server has noticed by now
                String negotiated = session.getNegotiatedKexParameter(KexProposalOption.ALGORITHMS);
                assertThat(registry.find(SshSessionMetrics.SESSIONS_METER).counters()).singleElement().satisfies(counter -> {
                    assertThat(counter.getId().getTag("kex")).isEqualTo(negotiated);
                    assertThat(counter.getId().getTag("client")).isEqualTo("Apache-MINA");
                });
            }
        }
        finally {
            server.stop();
        }
    }
}
