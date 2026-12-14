package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.NamedParameterSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.stream.Stream;

import org.apache.sshd.certificate.OpenSshCertificateBuilder;
import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.config.keys.u2f.SkED25519PublicKey;
import org.apache.sshd.common.config.keys.u2f.SkEcdsaPublicKey;
import org.apache.sshd.common.util.buffer.ByteArrayBuffer;
import org.apache.sshd.common.util.security.SecurityUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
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
            "P-521,true,certificateNotAccepted", "RSA-2048,true,certificateNotAccepted", "Ed25519,true,certificateNotAccepted" })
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
     * A line that is not a key, or whose data is not a key of the type it names, gets an answer that says so. The parser and the decoders of the SSH library
     * report such lines in many ways (no entry at all, an illegal argument, an end of data, an invalid key), none of which may end in a server error.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("linesThatAreNotAKey")
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void rejectLineThatIsNotAKey(String description, String keyLine, String expectedErrorKey) throws Exception {
        User student = userTestRepository.getUser();

        var response = request.postWithoutResponseBody("/api/programming/ssh-settings/public-keys", SshSettingsTestService.createNewValidSSHKey(student, keyLine),
                HttpStatus.BAD_REQUEST, null);

        assertThat(response.getContentAsString()).contains(expectedErrorKey);
        assertThat(userSshPublicKeyRepository.findAllByUserId(student.getId())).isEmpty();
    }

    private static Stream<Arguments> linesThatAreNotAKey() throws Exception {
        String ecdsaKey = publicKey("P-521", false);
        String ecdsaKeyData = ecdsaKey.split(" ")[1];
        String ed25519Key = publicKey("Ed25519", false);
        String rsaKeyData = publicKey("RSA-3072", false).split(" ")[1];
        byte[] publicExponent = { 1, 0, 1 };
        // A number whose first bit is set and that has no zero byte in front of it is negative in the encoding of SSH.
        byte[] negativeModulus = new byte[384];
        Arrays.fill(negativeModulus, (byte) 0xAB);
        return Stream.of(Arguments.of("a comment line", "# comment", "invalidKeyFormat"), Arguments.of("a single word", "hello", "invalidKeyFormat"),
                Arguments.of("key data that is not Base64", "ssh-rsa not*base64 comment", "invalidKeyFormat"),
                Arguments.of("ECDSA key data that ends too early", "ecdsa-sha2-nistp521 AAAA", "invalidKeyFormat"),
                Arguments.of("RSA key data that ends too early", "ssh-rsa AAAA", "invalidKeyFormat"),
                Arguments.of("ECDSA key data in a line that names RSA", "ssh-rsa " + ecdsaKeyData, "invalidKeyFormat"),
                Arguments.of("Ed25519 key data in a line that names RSA", "ssh-rsa " + ed25519Key.split(" ")[1], "invalidKeyFormat"),
                Arguments.of("RSA key data in a line that names Ed25519", "ssh-ed25519 " + rsaKeyData, "invalidKeyFormat"),
                // A second line would otherwise be read as the comment of the first key and stored with it.
                Arguments.of("a NUL in the comment", ecdsaKey + " laptop\0", "invalidKeyFormat"),
                Arguments.of("an accepted key followed by a second key", ecdsaKey + "\n" + ed25519Key, "invalidKeyFormat"),
                Arguments.of("two accepted keys, separated as on Windows", ecdsaKey + "\r\n" + ecdsaKey, "invalidKeyFormat"),
                Arguments.of("two accepted keys, separated by a form feed", ecdsaKey + "\f" + ecdsaKey, "invalidKeyFormat"),
                Arguments.of("a key after a comment line, as in an authorized_keys file", "# my keys\n" + ecdsaKey, "invalidKeyFormat"),
                Arguments.of("an RSA key with a negative modulus", rsaKeyLine(publicExponent, negativeModulus), "invalidKeyFormat"),
                Arguments.of("a key type that the SSH library does not know", "ssh-foo AAAAB3NzaC1yc2E=", "keyTypeNotAccepted"));
    }

    /**
     * Builds the line of an RSA key from its two numbers, in the encoding of SSH: the key type, the public exponent and the modulus, each as its length in four
     * bytes followed by its bytes.
     */
    private static String rsaKeyLine(byte[] publicExponent, byte[] modulus) {
        var keyData = new ByteArrayBuffer();
        keyData.putString("ssh-rsa");
        keyData.putBytes(publicExponent);
        keyData.putBytes(modulus);
        return "ssh-rsa " + Base64.getEncoder().encodeToString(keyData.getCompactData());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("keyLinesRejectedByRequestValidation")
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void rejectKeyLineThatViolatesRequestConstraints(String description, String keyLine, String constraint) throws Exception {
        User student = userTestRepository.getUser();

        var response = request.postWithoutResponseBody("/api/programming/ssh-settings/public-keys", SshSettingsTestService.createNewValidSSHKey(student, keyLine),
                HttpStatus.BAD_REQUEST, null);

        var problem = request.getObjectMapper().readTree(response.getContentAsString());
        var fieldError = problem.path("fieldErrors").path(0);
        assertThat(problem.path("message").asString()).isEqualTo("error.validation");
        assertThat(fieldError.path("field").asString()).isEqualTo("publicKey");
        assertThat(fieldError.path("message").asString()).isEqualTo(constraint);
        assertThat(userSshPublicKeyRepository.findAllByUserId(student.getId())).isEmpty();
    }

    private static Stream<Arguments> keyLinesRejectedByRequestValidation() throws Exception {
        byte[] oversizedModulus = BigInteger.ONE.shiftLeft(16384).or(BigInteger.ONE).toByteArray();
        return Stream.of(Arguments.of("no line", null, "NotBlank"), Arguments.of("an empty line", "", "NotBlank"), Arguments.of("a line of whitespace", "  \n ", "NotBlank"),
                Arguments.of("an RSA key with a modulus of 16385 bits", rsaKeyLine(new byte[] { 1, 0, 1 }, oversizedModulus), "Size"),
                Arguments.of("a 1001-character key line", keyLineWithLength(1001), "Size"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void storeKeyLineAtColumnLimit() throws Exception {
        User student = userTestRepository.getUser();
        String key = keyLineWithLength(1000);

        request.postWithoutResponseBody("/api/programming/ssh-settings/public-keys", SshSettingsTestService.createNewValidSSHKey(student, key), HttpStatus.OK, null);

        assertThat(key).hasSize(1000);
        assertThat(userSshPublicKeyRepository.findAllByUserId(student.getId())).singleElement().satisfies(stored -> assertThat(stored.getPublicKey()).isEqualTo(key));
    }

    private static String keyLineWithLength(int length) throws Exception {
        String keyWithoutComment = publicKey("P-521", false) + " ";
        return keyWithoutComment + "c".repeat(length - keyWithoutComment.length());
    }

    /**
     * A pasted file has a line break at its end, and a copied line may have blank space around it. Both are accepted, and the line is stored without them.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("singleLinesWithBlankSpace")
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void keyLineIsStoredWithoutTheBlankSpaceAroundIt(String description, String keyLine) throws Exception {
        User student = userTestRepository.getUser();

        request.postWithoutResponseBody("/api/programming/ssh-settings/public-keys", SshSettingsTestService.createNewValidSSHKey(student, keyLine), HttpStatus.OK, null);

        assertThat(userSshPublicKeyRepository.findAllByUserId(student.getId())).singleElement()
                .satisfies(stored -> assertThat(stored.getPublicKey()).isEqualTo(keyLine.strip()).doesNotContain("\n", "\r"));
    }

    private static Stream<Arguments> singleLinesWithBlankSpace() throws Exception {
        String key = publicKey("P-521", false) + " student laptop";
        return Stream.of(Arguments.of("spaces and a tab around the line", "  " + key + " \t"), Arguments.of("a line feed at the end", key + "\n"),
                Arguments.of("a carriage return and a line feed at the end", key + "\r\n"), Arguments.of("empty lines around the line", "\n\n" + key + "\n\n"),
                Arguments.of("tabs between the parts of the line", key.replace(' ', '\t')));
    }

    /**
     * Without a label, the comment of the key becomes the label. For a line that starts with options this is the comment after the key data, not the key data.
     */
    @ParameterizedTest
    @ValueSource(strings = { "", "restrict ", "restrict,command=\"git upload-pack\" " })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void keyWithoutLabelIsLabelledByItsComment(String options) throws Exception {
        User student = userTestRepository.getUser();
        var keyWithoutLabel = SshSettingsTestService.createNewValidSSHKey(student, options + publicKey("P-521", false) + " laptop of the student");
        keyWithoutLabel.setLabel(null);

        request.postWithoutResponseBody("/api/programming/ssh-settings/public-keys", keyWithoutLabel, HttpStatus.OK, null);

        assertThat(userSshPublicKeyRepository.findAllByUserId(student.getId())).singleElement()
                .satisfies(stored -> assertThat(stored.getLabel()).isEqualTo("laptop of the student"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void optionPrefixedKeyWithoutCommentOrLabelGetsNumberedLabel() throws Exception {
        User student = userTestRepository.getUser();
        String keyLine = "restrict " + publicKey("P-521", false);
        var key = SshSettingsTestService.createNewValidSSHKey(student, keyLine);
        key.setLabel("");

        request.postWithoutResponseBody("/api/programming/ssh-settings/public-keys", key, HttpStatus.OK, null);

        assertThat(userSshPublicKeyRepository.findAllByUserId(student.getId())).singleElement().satisfies(stored -> {
            assertThat(stored.getPublicKey()).isEqualTo(keyLine);
            assertThat(stored.getLabel()).isEqualTo("Key 1");
        });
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
            case "DSA" -> dsaKey();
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

    /**
     * A DSA key of 1024 bits. The line of a longer one does not fit into the column for the key, so it would be refused for its length before its type is read.
     */
    private static PublicKey dsaKey() throws Exception {
        var generator = KeyPairGenerator.getInstance("DSA");
        generator.initialize(1024);
        return generator.generateKeyPair().getPublic();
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
