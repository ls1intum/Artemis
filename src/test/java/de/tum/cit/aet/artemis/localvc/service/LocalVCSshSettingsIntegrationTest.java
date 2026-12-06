package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.NamedParameterSpec;
import java.time.Duration;
import java.time.Instant;

import org.apache.sshd.certificate.OpenSshCertificateBuilder;
import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.config.keys.u2f.SkED25519PublicKey;
import org.apache.sshd.common.config.keys.u2f.SkEcdsaPublicKey;
import org.apache.sshd.common.util.security.SecurityUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.service.UserActivityService;
import de.tum.cit.aet.artemis.core.util.SessionTestUtil;
import de.tum.cit.aet.artemis.localvc.util.SshSettingsTestService;
import de.tum.cit.aet.artemis.programming.repository.UserSshPublicKeyRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationLocalCILocalVCTest;

class LocalVCSshSettingsIntegrationTest extends AbstractSpringIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "sshsettings";

    private static final String SSH_KEY = SshSettingsTestService.SSH_KEY_WITH_COMMENT;

    @Autowired
    private SshSettingsTestService sshSettingsTestService;

    @Autowired
    private UserActivityService userActivityService;

    @Autowired
    private UserSshPublicKeyRepository userSshPublicKeyRepository;

    @BeforeEach
    void setUp() throws Exception {
        sshSettingsTestService.setup(TEST_PREFIX);
    }

    @AfterEach
    void teardown() throws Exception {
        Mockito.reset(singleUserNotificationService);
        sshSettingsTestService.tearDown(TEST_PREFIX);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getUserSshPublicKeys() throws Exception {
        sshSettingsTestService.getUserSshPublicKeys();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void addSshPublicKeyForUser() throws Exception {
        sshSettingsTestService.addUserSshPublicKey();
    }

    @ParameterizedTest
    @CsvSource({ "RSA-1024,false,rsaKeyTooShort", "RSA-2048,false,rsaKeyTooShort", "Ed25519,false,keyTypeNotAccepted", "P-256,false,keyTypeNotAccepted",
            "DSA,false,keyTypeNotAccepted", "sk-ecdsa,false,keyTypeNotAccepted", "sk-ed25519,false,keyTypeNotAccepted", "P-384,true,certificateNotAccepted",
            "P-521,true,certificateNotAccepted", "RSA-2048,true,certificateNotAccepted", "RSA-3072,true,certificateNotAccepted", "Ed25519,true,certificateNotAccepted" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void rejectCertificateAndKeyOfATypeOrSizeThatIsNotAccepted(String kind, boolean useCertificate, String expectedErrorKey) throws Exception {
        User student = userTestRepository.getUser();
        String key = publicKey(kind, useCertificate);

        var response = request.postWithoutResponseBody("/api/programming/ssh-settings/public-keys", SshSettingsTestService.createNewValidSSHKey(student, key),
                HttpStatus.BAD_REQUEST, null);

        assertThat(response.getContentAsString()).contains(expectedErrorKey);
        assertThat(userSshPublicKeyRepository.findAllByUserId(student.getId())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "P-384", "P-521", "RSA-3072", "RSA-4096" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void acceptKeyOfAnAcceptedTypeAndSize(String kind) throws Exception {
        User student = userTestRepository.getUser();
        String key = publicKey(kind, false);

        request.postWithoutResponseBody("/api/programming/ssh-settings/public-keys", SshSettingsTestService.createNewValidSSHKey(student, key), HttpStatus.OK, null);

        assertThat(userSshPublicKeyRepository.findAllByUserId(student.getId())).singleElement().satisfies(stored -> assertThat(stored.getPublicKey()).isEqualTo(key));
    }

    /**
     * The line of a key can start with options, as in an authorized_keys file. The key behind them decides, which is what the form relies on when it reads the key
     * type.
     */
    @ParameterizedTest
    @CsvSource({ "P-521,OK", "Ed25519,BAD_REQUEST" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void keyLineThatStartsWithOptionsIsJudgedByItsKey(String kind, HttpStatus expectedStatus) throws Exception {
        User student = userTestRepository.getUser();
        String key = "restrict,command=\"git upload-pack\" " + publicKey(kind, false);

        request.postWithoutResponseBody("/api/programming/ssh-settings/public-keys", SshSettingsTestService.createNewValidSSHKey(student, key), expectedStatus, null);

        assertThat(userSshPublicKeyRepository.findAllByUserId(student.getId())).hasSize(expectedStatus == HttpStatus.OK ? 1 : 0);
    }

    /**
     * A key line with a very long comment is longer than the column for the key, so it gets an answer that says so instead of a server error.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void rejectKeyThatIsTooLongToStore() throws Exception {
        User student = userTestRepository.getUser();
        String key = publicKey("P-521", false) + " " + "comment".repeat(120);

        var response = request.postWithoutResponseBody("/api/programming/ssh-settings/public-keys", SshSettingsTestService.createNewValidSSHKey(student, key),
                HttpStatus.BAD_REQUEST, null);

        assertThat(key.length()).isGreaterThan(1000);
        assertThat(response.getContentAsString()).contains("keyTooLong");
        assertThat(userSshPublicKeyRepository.findAllByUserId(student.getId())).isEmpty();
    }

    /**
     * Creates the public key line of a fresh key, as a user would paste it.
     *
     * @param kind           the key type and size, for example {@code RSA-3072}, {@code P-521} or {@code sk-ecdsa}
     * @param useCertificate whether to wrap the key in an OpenSSH certificate that names it as the subject
     */
    private static String publicKey(String kind, boolean useCertificate) throws Exception {
        PublicKey publicKey = switch (kind) {
            case "P-256" -> ecKey("secp256r1");
            case "P-384" -> ecKey("secp384r1");
            case "P-521" -> ecKey("secp521r1");
            case "Ed25519" -> ed25519Key();
            case "DSA" -> KeyPairGenerator.getInstance("DSA").generateKeyPair().getPublic();
            case "sk-ecdsa" -> new SkEcdsaPublicKey("ssh:", false, ecKey("secp256r1"));
            case "sk-ed25519" -> new SkED25519PublicKey("ssh:", false, ed25519Key());
            default -> {
                var generator = KeyPairGenerator.getInstance("RSA");
                generator.initialize(Integer.parseInt(kind.substring("RSA-".length())));
                yield generator.generateKeyPair().getPublic();
            }
        };
        if (useCertificate) {
            var certificateAuthority = KeyPairGenerator.getInstance("EC").generateKeyPair();
            publicKey = OpenSshCertificateBuilder.userCertificate().id("test").publicKey(publicKey).sign(certificateAuthority);
        }
        return PublicKeyEntry.toString(publicKey);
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

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void addSshPublicKeyForUserWithoutLabel() throws Exception {
        sshSettingsTestService.addUserSshPublicKeyWithOutLabel();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void failToAddSameSshPublicKeyTwiceForUser() throws Exception {
        sshSettingsTestService.failToAddPublicSSHkeyTwice();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void duplicateSshPublicKeyOfAnotherUserGetsTheSameAnswerAsOwnDuplicate() throws Exception {
        sshSettingsTestService.duplicateKeyOfAnotherUserGetsTheSameAnswerAsOwnDuplicate();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void failToAddSshPublicKeyWithExpiryDateInThePast() throws Exception {
        sshSettingsTestService.failToAddKeyWithExpiryDateInThePast();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void failToAddMoreSshPublicKeysThanTheLimit() throws Exception {
        sshSettingsTestService.failToAddMoreKeysThanTheLimit();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void failToAddOrDeleteSshPublicKeyWithInvalidKeyId() throws Exception {
        sshSettingsTestService.failToAddOrDeleteWithInvalidKeyId();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void failToAddInvalidSshPublicKeyForUser() throws Exception {
        sshSettingsTestService.failToAddInvalidPublicSSHkey();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void deleteSshPublicKeyByUser() throws Exception {
        sshSettingsTestService.addAndDeleteSshPublicKey();
    }

    /**
     * Regression test: an SSH key is a permanent credential that survives a password reset, so the session that was in use during an
     * intrusion must not be able to add one after the credentials changed.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void aSessionThatStartedBeforeTheCredentialsChangedCannotAddAnSshKey() throws Exception {
        User student = userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "student1");
        userActivityService.recordCredentialsChanged(student.getId(), Instant.now());
        SessionTestUtil.actAsSessionStartedAt(student.getLogin(), Instant.now().minus(Duration.ofHours(1)));

        request.postWithResponseBody("/api/programming/ssh-settings/public-keys", SshSettingsTestService.createNewValidSSHKey(student, SSH_KEY), String.class,
                HttpStatus.UNAUTHORIZED);

        assertThat(userSshPublicKeyRepository.findAllByUserId(student.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void aSessionThatStartedAfterTheCredentialsChangedCanAddAnSshKey() throws Exception {
        User student = userTestRepository.getUserByLoginElseThrow(TEST_PREFIX + "student1");
        userActivityService.recordCredentialsChanged(student.getId(), Instant.now().minus(Duration.ofHours(1)));
        SessionTestUtil.actAsSessionStartedAt(student.getLogin(), Instant.now().minus(Duration.ofMinutes(5)));

        request.postWithResponseBody("/api/programming/ssh-settings/public-keys", SshSettingsTestService.createNewValidSSHKey(student, SSH_KEY), String.class, HttpStatus.OK);

        assertThat(userSshPublicKeyRepository.findAllByUserId(student.getId())).hasSize(1);
    }
}
