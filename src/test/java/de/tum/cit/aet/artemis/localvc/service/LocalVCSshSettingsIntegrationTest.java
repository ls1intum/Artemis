package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.KeyPairGenerator;
import java.security.spec.NamedParameterSpec;
import java.time.Duration;
import java.time.Instant;

import org.apache.sshd.certificate.OpenSshCertificateBuilder;
import org.apache.sshd.common.config.keys.PublicKeyEntry;
import org.apache.sshd.common.util.security.SecurityUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

    private static final String SSH_KEY = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIJxKWdvcbNTWl4vBjsijoY5HN5dpjxU40huy1PFpdd2o keyComment1 many comments";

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
    @CsvSource({ "1024,false", "2048,false", "2048,true", "4096,false" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void rejectRsaKey(int bits, boolean useCertificate) throws Exception {
        User student = userTestRepository.getUser();
        String key = publicKey("RSA", bits, useCertificate);

        var response = request.postWithoutResponseBody("/api/programming/ssh-settings/public-keys", SshSettingsTestService.createNewValidSSHKey(student, key),
                HttpStatus.BAD_REQUEST, null);

        assertThat(response.getContentAsString()).contains("rsaKeyNotAllowed");
        assertThat(userSshPublicKeyRepository.findAllByUserId(student.getId())).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({ "Ed25519,false", "Ed25519,true", "EC,false", "EC,true" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void acceptKeysThatAreNotRsa(String algorithm, boolean useCertificate) throws Exception {
        User student = userTestRepository.getUser();
        String key = publicKey(algorithm, 0, useCertificate);

        request.postWithoutResponseBody("/api/programming/ssh-settings/public-keys", SshSettingsTestService.createNewValidSSHKey(student, key), HttpStatus.OK, null);

        assertThat(userSshPublicKeyRepository.findAllByUserId(student.getId())).singleElement().satisfies(stored -> assertThat(stored.getPublicKey()).isEqualTo(key));
    }

    private static String publicKey(String algorithm, int bits, boolean useCertificate) throws Exception {
        var generator = "Ed25519".equals(algorithm) ? SecurityUtils.getKeyPairGenerator(SecurityUtils.EDDSA) : KeyPairGenerator.getInstance(algorithm);
        if ("Ed25519".equals(algorithm)) {
            generator.initialize(NamedParameterSpec.ED25519);
        }
        else if (bits > 0) {
            generator.initialize(bits);
        }
        var publicKey = generator.generateKeyPair().getPublic();
        if (useCertificate) {
            var certificateAuthority = KeyPairGenerator.getInstance("EC").generateKeyPair();
            publicKey = OpenSshCertificateBuilder.userCertificate().id("test").publicKey(publicKey).sign(certificateAuthority);
        }
        return PublicKeyEntry.toString(publicKey);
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
