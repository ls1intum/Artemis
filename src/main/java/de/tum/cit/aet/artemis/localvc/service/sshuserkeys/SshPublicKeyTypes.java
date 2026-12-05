package de.tum.cit.aet.artemis.localvc.service.sshuserkeys;

import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;

import org.apache.sshd.common.config.keys.OpenSshCertificate;

/**
 * Classifies SSH public keys by the algorithm of the key that identifies the holder.
 */
public final class SshPublicKeyTypes {

    private SshPublicKeyTypes() {
    }

    /**
     * Checks whether a key is an RSA key. For an OpenSSH certificate, the key of its subject counts, because that is the key the holder proves possession of.
     *
     * @param publicKey the key a user registered or presents when authenticating
     * @return true if the key, or the subject key of a certificate, is an RSA key
     */
    public static boolean isRsa(PublicKey publicKey) {
        PublicKey subjectKey = publicKey instanceof OpenSshCertificate certificate ? certificate.getCertPubKey() : publicKey;
        return subjectKey instanceof RSAPublicKey;
    }
}
