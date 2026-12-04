package de.tum.cit.aet.artemis.localvc.service.ssh;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.Map;

import org.apache.sshd.common.AttributeRepository.AttributeKey;
import org.apache.sshd.common.kex.KexProposalOption;
import org.apache.sshd.common.session.Session;
import org.apache.sshd.server.session.ServerSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class SshSessionMetricsTest {

    private SimpleMeterRegistry registry;

    private SshSessionMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new SshSessionMetrics(registry);
    }

    /** A session that keeps its attributes, as a real one does. */
    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static ServerSession serverSession(String clientVersion) {
        ServerSession session = mock(ServerSession.class);
        when(session.getClientVersion()).thenReturn(clientVersion);
        Map<AttributeKey<?>, Object> attributes = new HashMap<>();
        doAnswer(invocation -> attributes.put(invocation.getArgument(0), invocation.getArgument(1))).when(session).setAttribute(any(AttributeKey.class), any());
        return session;
    }

    private static Map<KexProposalOption, String> negotiated(String kex) {
        return Map.of(KexProposalOption.ALGORITHMS, kex);
    }

    private double sessions(String client, String kex, String postQuantum) {
        var counter = registry.find(SshSessionMetrics.SESSIONS_METER).tags("client", client, "kex", kex, "postquantum", postQuantum).counter();
        return counter == null ? 0 : counter.count();
    }

    private double failures(String client, String offersPostQuantum) {
        var counter = registry.find(SshSessionMetrics.NEGOTIATION_FAILURES_METER).tags("client", client, "offersPostQuantum", offersPostQuantum).counter();
        return counter == null ? 0 : counter.count();
    }

    @ParameterizedTest
    @CsvSource({ "mlkem768x25519-sha256,true", "mlkem768nistp256-sha256,true", "mlkem1024nistp384-sha384,true", "sntrup761x25519-sha512,true",
            "sntrup761x25519-sha512@openssh.com,true", "curve25519-sha256,false", "curve25519-sha256@libssh.org,false", "ecdh-sha2-nistp256,false",
            "diffie-hellman-group14-sha256,false" })
    void countsASessionByClientAndKeyExchange(String kex, String postQuantum) {
        ServerSession session = serverSession("SSH-2.0-OpenSSH_9.6p1 Ubuntu-3ubuntu13.5");

        metrics.sessionNegotiationEnd(session, Map.of(), Map.of(), negotiated(kex), null);

        assertThat(sessions("OpenSSH_9.6", kex, postQuantum)).isEqualTo(1);
    }

    @Test
    void aSessionIsCountedOnceEvenIfItNegotiatesAgain() {
        ServerSession session = serverSession("SSH-2.0-OpenSSH_10.0");

        metrics.sessionNegotiationEnd(session, Map.of(), Map.of(), negotiated("mlkem768x25519-sha256"), null);
        metrics.sessionNegotiationEnd(session, Map.of(), Map.of(), negotiated("curve25519-sha256"), null);

        assertThat(sessions("OpenSSH_10.0", "mlkem768x25519-sha256", "true")).isEqualTo(1);
        assertThat(registry.find(SshSessionMetrics.SESSIONS_METER).counters()).hasSize(1);
    }

    @Test
    void sessionsOfTheSameKindAddUp() {
        for (int i = 0; i < 3; i++) {
            metrics.sessionNegotiationEnd(serverSession("SSH-2.0-APACHE-SSHD-2.20.1"), Map.of(), Map.of(), negotiated("mlkem768x25519-sha256"), null);
        }

        assertThat(sessions("Apache-MINA", "mlkem768x25519-sha256", "true")).isEqualTo(3);
    }

    @Test
    void aFailedKeyExchangeRecordsWhetherTheClientOffersPostQuantum() {
        Throwable reason = new IllegalStateException("no common algorithm");
        Map<KexProposalOption, String> classicalOnly = Map.of(KexProposalOption.ALGORITHMS, "curve25519-sha256,ecdh-sha2-nistp256");
        Map<KexProposalOption, String> hybridFirst = Map.of(KexProposalOption.ALGORITHMS, "mlkem768x25519-sha256,curve25519-sha256");
        Map<KexProposalOption, String> hybridLater = Map.of(KexProposalOption.ALGORITHMS, "curve25519-sha256,sntrup761x25519-sha512");

        metrics.sessionNegotiationEnd(serverSession("SSH-2.0-OpenSSH_8.9p1"), classicalOnly, Map.of(), Map.of(), reason);
        metrics.sessionNegotiationEnd(serverSession("SSH-2.0-OpenSSH_9.9"), hybridFirst, Map.of(), null, reason);
        metrics.sessionNegotiationEnd(serverSession("SSH-2.0-OpenSSH_9.9"), hybridLater, Map.of(), null, reason);

        assertThat(failures("OpenSSH_8.9", "false")).isEqualTo(1);
        assertThat(failures("OpenSSH_9.9", "true")).isEqualTo(2);
        assertThat(registry.find(SshSessionMetrics.SESSIONS_METER).counters()).isEmpty();
    }

    @Test
    void aFailureWithoutAProposalCountsAsNotOfferingPostQuantum() {
        metrics.sessionNegotiationEnd(serverSession("SSH-2.0-OpenSSH_8.9p1"), null, null, null, new IllegalStateException("broken"));

        assertThat(failures("OpenSSH_8.9", "false")).isEqualTo(1);
    }

    @Test
    void aFailureIsCountedOnceAndNotAgainAsSession() {
        ServerSession session = serverSession("SSH-2.0-OpenSSH_8.9p1");

        metrics.sessionNegotiationEnd(session, Map.of(), Map.of(), Map.of(), new IllegalStateException("broken"));
        metrics.sessionNegotiationEnd(session, Map.of(), Map.of(), negotiated("curve25519-sha256"), null);

        assertThat(failures("OpenSSH_8.9", "false")).isEqualTo(1);
        assertThat(registry.find(SshSessionMetrics.SESSIONS_METER).counters()).isEmpty();
    }

    @Test
    void aNameThatIsNotAKeyExchangeNameIsNotUsedAsATag() {
        metrics.sessionNegotiationEnd(serverSession("SSH-2.0-OpenSSH_9.6"), Map.of(), Map.of(), negotiated("x".repeat(10_000)), null);
        metrics.sessionNegotiationEnd(serverSession("SSH-2.0-OpenSSH_9.6"), Map.of(), Map.of(), negotiated("curve25519 sha256\n\u0000"), null);
        metrics.sessionNegotiationEnd(serverSession("SSH-2.0-OpenSSH_9.6"), Map.of(), Map.of(), Map.of(), null);

        assertThat(sessions("OpenSSH_9.6", "other", "false")).isEqualTo(3);
        assertThat(registry.find(SshSessionMetrics.SESSIONS_METER).counters()).hasSize(1);
    }

    @Test
    void aHostileClientCannotCreateManySeries() {
        for (int i = 0; i < 500; i++) {
            metrics.sessionNegotiationEnd(serverSession("SSH-2.0-Product" + i + "_" + i), Map.of(), Map.of(), negotiated("curve25519-sha256"), null);
        }

        assertThat(sessions("other", "curve25519-sha256", "false")).isEqualTo(500);
        assertThat(registry.find(SshSessionMetrics.SESSIONS_METER).counters()).hasSize(1);
    }

    @Test
    void sessionsOfAClientAreNotCounted() {
        Session clientSession = mock(Session.class);

        metrics.sessionNegotiationEnd(clientSession, Map.of(), Map.of(), negotiated("curve25519-sha256"), null);

        assertThat(registry.getMeters()).isEmpty();
    }

    @Test
    void theMetricsContainNoPersonalData() {
        metrics.sessionNegotiationEnd(serverSession("SSH-2.0-OpenSSH_9.6p1 Ubuntu-3ubuntu13.5"), Map.of(), Map.of(), negotiated("curve25519-sha256"), null);

        assertThat(registry.find(SshSessionMetrics.SESSIONS_METER).counters()).singleElement()
                .satisfies(counter -> assertThat(counter.getId().getTags()).extracting(tag -> tag.getKey()).containsExactlyInAnyOrder("client", "kex", "postquantum"));
    }
}
