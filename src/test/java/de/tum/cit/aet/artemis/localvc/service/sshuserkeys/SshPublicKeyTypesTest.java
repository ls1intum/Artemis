package de.tum.cit.aet.artemis.localvc.service.sshuserkeys;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.NamedParameterSpec;
import java.security.spec.RSAPublicKeySpec;

import org.apache.sshd.certificate.OpenSshCertificateBuilder;
import org.apache.sshd.common.config.keys.u2f.SkED25519PublicKey;
import org.apache.sshd.common.config.keys.u2f.SkEcdsaPublicKey;
import org.apache.sshd.common.util.security.SecurityUtils;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.tum.cit.aet.artemis.localvc.service.sshuserkeys.SshPublicKeyTypes.Acceptance;

/**
 * Unit tests for the rule that decides which SSH public keys a user can add.
 */
class SshPublicKeyTypesTest {

    /**
     * The length of an RSA key is the number of bits of its modulus, so the limit lies between a modulus of 3071 and one of 3072 bits.
     */
    @ParameterizedTest
    @CsvSource({ "1024,RSA_KEY_TOO_SHORT", "2048,RSA_KEY_TOO_SHORT", "3071,RSA_KEY_TOO_SHORT", "3072,ACCEPTED", "3073,ACCEPTED", "4096,ACCEPTED", "8192,ACCEPTED" })
    void classify_anRsaKey_byTheBitsOfItsModulus(int modulusBits, Acceptance expected) throws Exception {
        // The smallest odd number with that many bits. It is no modulus that a key pair could have, but the rule only reads its length.
        BigInteger modulus = BigInteger.ONE.shiftLeft(modulusBits - 1).or(BigInteger.ONE);
        PublicKey rsaKey = KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(modulus, BigInteger.valueOf(65537)));

        assertThat(modulus.bitLength()).isEqualTo(modulusBits);
        assertThat(SshPublicKeyTypes.classify(rsaKey)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({ "secp256r1,KEY_TYPE_NOT_ACCEPTED", "secp384r1,ACCEPTED", "secp521r1,ACCEPTED" })
    void classify_anEcdsaKey_byItsCurve(String curve, Acceptance expected) throws Exception {
        assertThat(SshPublicKeyTypes.classify(ecKey(curve))).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({ "Ed25519", "DSA", "sk-ecdsa", "sk-ed25519" })
    void classify_aKeyOfAnotherType_asNotAccepted(String kind) throws Exception {
        PublicKey key = switch (kind) {
            case "Ed25519" -> ed25519Key();
            case "DSA" -> KeyPairGenerator.getInstance("DSA").generateKeyPair().getPublic();
            case "sk-ecdsa" -> new SkEcdsaPublicKey("ssh:", false, ecKey("secp256r1"));
            default -> new SkED25519PublicKey("ssh:", false, ed25519Key());
        };

        assertThat(SshPublicKeyTypes.classify(key)).isEqualTo(Acceptance.KEY_TYPE_NOT_ACCEPTED);
    }

    /**
     * A certificate is refused whatever key it names, also a key that could be added on its own.
     */
    @ParameterizedTest
    @CsvSource({ "secp256r1", "secp384r1", "secp521r1" })
    void classify_aCertificate_asNotAcceptedWhateverKeyItNames(String curve) throws Exception {
        var certificateAuthority = KeyPairGenerator.getInstance("EC").generateKeyPair();
        PublicKey certificate = OpenSshCertificateBuilder.userCertificate().id("test").publicKey(ecKey(curve)).sign(certificateAuthority);

        assertThat(SshPublicKeyTypes.classify(certificate)).isEqualTo(Acceptance.CERTIFICATE_NOT_ACCEPTED);
    }

    private static ECPublicKey ecKey(String curve) throws Exception {
        var generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec(curve));
        return (ECPublicKey) generator.generateKeyPair().getPublic();
    }

    private static PublicKey ed25519Key() throws Exception {
        var generator = SecurityUtils.getKeyPairGenerator(SecurityUtils.EDDSA);
        generator.initialize(NamedParameterSpec.ED25519);
        return generator.generateKeyPair().getPublic();
    }
}
