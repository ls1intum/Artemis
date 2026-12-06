package de.tum.cit.aet.artemis.localvc.service.sshuserkeys;

import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.util.EnumSet;
import java.util.Set;

import org.apache.sshd.common.cipher.ECCurves;
import org.apache.sshd.common.config.keys.OpenSshCertificate;

/**
 * Decides which SSH public keys a user can add, by the algorithm and size of the key that identifies the holder.
 * <p>
 * The rule is an allowlist: ECDSA on the curves P-384 and P-521, and RSA with a modulus of at least {@value #MINIMUM_RSA_KEY_BITS} bits. Every other key is
 * refused, including a key of a type that is not known here.
 */
public final class SshPublicKeyTypes {

    /**
     * The shortest RSA modulus, in bits, of a key that can be added.
     */
    public static final int MINIMUM_RSA_KEY_BITS = 3072;

    private static final Set<ECCurves> ACCEPTED_CURVES = EnumSet.of(ECCurves.nistp384, ECCurves.nistp521);

    /**
     * Whether a key can be added, and if not, which of the two reasons applies.
     */
    public enum Acceptance {
        ACCEPTED, RSA_KEY_TOO_SHORT, KEY_TYPE_NOT_ACCEPTED
    }

    private SshPublicKeyTypes() {
    }

    /**
     * Classifies a key. For an OpenSSH certificate, the key of its subject counts, because that is the key the holder proves possession of.
     *
     * @param publicKey the key a user wants to add or presents when authenticating
     * @return whether the key, or the subject key of a certificate, can be added, and otherwise why not
     */
    public static Acceptance classify(PublicKey publicKey) {
        PublicKey subjectKey = publicKey instanceof OpenSshCertificate certificate ? certificate.getCertPubKey() : publicKey;
        if (subjectKey instanceof RSAPublicKey rsaKey) {
            return rsaKey.getModulus().bitLength() >= MINIMUM_RSA_KEY_BITS ? Acceptance.ACCEPTED : Acceptance.RSA_KEY_TOO_SHORT;
        }
        // A security key (sk-ecdsa-sha2-nistp256@openssh.com) is not an ECPublicKey, so it is refused like every other type that is not listed here.
        if (subjectKey instanceof ECPublicKey ecKey && ACCEPTED_CURVES.contains(ECCurves.fromECKey(ecKey))) {
            return Acceptance.ACCEPTED;
        }
        return Acceptance.KEY_TYPE_NOT_ACCEPTED;
    }

    /**
     * Checks whether a key can be added. A key that was added before this rule existed and no longer passes it is a legacy key.
     *
     * @param publicKey the key a user wants to add or presents when authenticating
     * @return true if the key, or the subject key of a certificate, is of an accepted type and size
     */
    public static boolean isAccepted(PublicKey publicKey) {
        return classify(publicKey) == Acceptance.ACCEPTED;
    }
}
