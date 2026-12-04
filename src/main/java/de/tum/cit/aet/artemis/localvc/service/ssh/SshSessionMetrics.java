package de.tum.cit.aet.artemis.localvc.service.ssh;

import java.util.Map;
import java.util.regex.Pattern;

import org.apache.sshd.common.AttributeRepository.AttributeKey;
import org.apache.sshd.common.kex.KexProposalOption;
import org.apache.sshd.common.session.Session;
import org.apache.sshd.common.session.SessionListener;
import org.apache.sshd.server.session.ServerSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.micrometer.core.instrument.MeterRegistry;

/**
 * Counts the SSH sessions of the Git server by the key exchange that they negotiated and by the client software that they came from. It answers one question: which
 * clients could keep working if the server accepted only post-quantum key exchanges. It counts sessions, not users, and neither a user nor an address is ever recorded. The client
 * is reduced to a label from a closed set
 * (see {@link SshClientLabels}) and the key exchange to a name that the server itself offers, so the number of series stays small whatever a client sends.
 * <p>
 * {@value #SESSIONS_METER} counts the sessions that completed the key exchange, with the tags {@code client}, {@code kex} and {@code postquantum}. A client that offers
 * no key exchange that the server supports is counted by {@value #NEGOTIATION_FAILURES_METER}, with the tags {@code client} and {@code offersPostQuantum}. Without it
 * the clients that are shut out by a restriction would be invisible, because they never reach the point where a session is counted.
 */
public class SshSessionMetrics implements SessionListener {

    /** The sessions that completed the key exchange. */
    static final String SESSIONS_METER = "artemis.ssh.sessions";

    /** The sessions whose key exchange failed, usually because client and server share no algorithm. */
    static final String NEGOTIATION_FAILURES_METER = "artemis.ssh.negotiation.failures";

    private static final Logger log = LoggerFactory.getLogger(SshSessionMetrics.class);

    /** Marks a session that was counted, because a session negotiates again after some time or amount of data and must be counted once. */
    private static final AttributeKey<Boolean> COUNTED = new AttributeKey<>();

    /** The longest name of a key exchange that is used as a tag. The names that the server offers are shorter. */
    private static final Pattern KEY_EXCHANGE_NAME = Pattern.compile("[A-Za-z0-9@._-]{1,64}");

    private final MeterRegistry meterRegistry;

    public SshSessionMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    @Override
    public void sessionNegotiationEnd(Session session, Map<KexProposalOption, String> clientProposal, Map<KexProposalOption, String> serverProposal,
            Map<KexProposalOption, String> negotiatedOptions, Throwable reason) {
        if (!(session instanceof ServerSession) || session.setAttribute(COUNTED, Boolean.TRUE) != null) {
            return;
        }
        String client = SshClientLabels.labelOf(session.getClientVersion());
        if (reason != null) {
            boolean offersPostQuantum = clientProposal != null && isPostQuantumOffered(clientProposal.get(KexProposalOption.ALGORITHMS));
            meterRegistry.counter(NEGOTIATION_FAILURES_METER, "client", client, "offersPostQuantum", String.valueOf(offersPostQuantum)).increment();
            log.debug("The key exchange with an SSH client {} failed", client);
            return;
        }
        String kex = nameOf(negotiatedOptions == null ? null : negotiatedOptions.get(KexProposalOption.ALGORITHMS));
        meterRegistry.counter(SESSIONS_METER, "client", client, "kex", kex, "postquantum", String.valueOf(isPostQuantum(kex))).increment();
        log.debug("An SSH client {} negotiated the key exchange {}", client, kex);
    }

    /**
     * Whether a key exchange is post-quantum. Every one that OpenSSH and the SSH library of the server know under such a name is a hybrid of ML-KEM or NTRU Prime with an
     * elliptic curve exchange.
     */
    private static boolean isPostQuantum(String kex) {
        return kex.startsWith("mlkem") || kex.startsWith("sntrup");
    }

    /** The client offers its algorithms as a list. A name that starts like a post-quantum one is enough, and the list is not split because the client controls its length. */
    private static boolean isPostQuantumOffered(String clientAlgorithms) {
        return clientAlgorithms != null
                && (clientAlgorithms.startsWith("mlkem") || clientAlgorithms.startsWith("sntrup") || clientAlgorithms.contains(",mlkem") || clientAlgorithms.contains(",sntrup"));
    }

    private static String nameOf(String kex) {
        return kex != null && KEY_EXCHANGE_NAME.matcher(kex).matches() ? kex : SshClientLabels.OTHER;
    }
}
