package de.tum.cit.aet.artemis.localvc.service.sshuserkeys;

import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.util.EnumSet;
import java.util.Set;

import org.apache.sshd.common.cipher.ECCurves;
import org.apache.sshd.common.config.keys.OpenSshCertificate;

/**
 * Decides which SSH public keys a user can add, by the algorithm and size of the key.
 * <p>
 * The rule is an allowlist: ECDSA on the curves P-384 and P-521, and RSA with a modulus of at least {@value #MINIMUM_RSA_KEY_BITS} bits. Every other key is
 * refused, including a key of a type that is not known here.
 * <p>
 * An OpenSSH certificate is refused whatever key it names, because a user cannot authenticate with one. A certificate is meant to be trusted through the
 * authority that signed it, and Artemis knows no such authority, so {@code GitPublickeyAuthenticatorService} refuses every certificate. The holder adds the
 * public key itself instead.
 */
public final class SshPublicKeyTypes {

    /**
     * The shortest RSA modulus, in bits, of a key that can be added.
     */
    public static final int MINIMUM_RSA_KEY_BITS = 3072;

    private static final Set<ECCurves> ACCEPTED_CURVES = EnumSet.of(ECCurves.nistp384, ECCurves.nistp521);

    /**
     * Whether a key can be added, and if not, which of the reasons applies.
     */
    public enum Acceptance {
        ACCEPTED, CERTIFICATE_NOT_ACCEPTED, RSA_KEY_TOO_SHORT, KEY_TYPE_NOT_ACCEPTED
    }

    private SshPublicKeyTypes() {
    }

    /**
     * Classifies a key.
     *
     * @param publicKey the key a user wants to add or presents when authenticating
     * @return whether the key can be added, and otherwise why not
     */
    public static Acceptance classify(PublicKey publicKey) {
        if (publicKey instanceof OpenSshCertificate) {
            return Acceptance.CERTIFICATE_NOT_ACCEPTED;
        }
        if (publicKey instanceof RSAPublicKey rsaKey) {
            return rsaKey.getModulus().bitLength() >= MINIMUM_RSA_KEY_BITS ? Acceptance.ACCEPTED : Acceptance.RSA_KEY_TOO_SHORT;
        }
        // A security key (sk-ecdsa-sha2-nistp256@openssh.com) is not an ECPublicKey, so it is refused like every other type that is not listed here.
        if (publicKey instanceof ECPublicKey ecKey && ACCEPTED_CURVES.contains(ECCurves.fromECKey(ecKey))) {
            return Acceptance.ACCEPTED;
        }
        return Acceptance.KEY_TYPE_NOT_ACCEPTED;
    }
}
