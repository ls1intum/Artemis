package de.tum.cit.aet.artemis.localvc.util;

import static de.tum.cit.aet.artemis.core.config.ArtemisConstants.SPRING_PROFILE_TEST;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.List;

import org.apache.sshd.common.config.keys.AuthorizedKeyEntry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.core.util.RequestUtilService;
import de.tum.cit.aet.artemis.localvc.service.ssh.HashUtils;
import de.tum.cit.aet.artemis.localvc.service.sshuserkeys.UserSshPublicKeyService;
import de.tum.cit.aet.artemis.programming.domain.UserSshPublicKey;
import de.tum.cit.aet.artemis.programming.dto.CreateUserSshPublicKeyDTO;
import de.tum.cit.aet.artemis.programming.dto.GetUserSshPublicKeyDTO;
import de.tum.cit.aet.artemis.programming.repository.UserSshPublicKeyRepository;

@Lazy
@Service
@Profile(SPRING_PROFILE_TEST)
public class SshSettingsTestService {

    @Autowired
    private UserTestRepository userTestRepository;

    @Autowired
    protected RequestUtilService request;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private UserSshPublicKeyRepository userSshPublicKeyRepository;

    private final String requestPrefix = "/api/programming/ssh-settings/";

    /**
     * An ECDSA key on P-521 with a comment, which is a key type that users can add.
     */
    public static final String SSH_KEY_WITH_COMMENT = "ecdsa-sha2-nistp521 AAAAE2VjZHNhLXNoYTItbmlzdHA1MjEAAAAIbmlzdHA1MjEAAACFBAECLnO8fgpPrFqriJmyLoGofKt9oB7rBAWpbkgNb1exMxxwxgCumMQCSnLJQzbYQWyoueWT5PjdLqXgyMXfUdvuPAGrxfyab+1kGFkCFNLGFvKPCSZia8BM/moTqRaswbz0VyXDZjhrCTWMrn/hLv62L/ARtUcpHnhGmrLv6pxkhGs4Xw== keyComment1 many comments";

    private static final String sshKey1 = SSH_KEY_WITH_COMMENT;

    private static final String sshKey2 = "ecdsa-sha2-nistp521 AAAAE2VjZHNhLXNoYTItbmlzdHA1MjEAAAAIbmlzdHA1MjEAAACFBABjNrHsQKf4jwznZqkveoH1ASE/MvZ0UUC00iTiA19B2pZ8maz5F3ZsCjG0ftu541LkB5VEGFR+yizoMJLg7vw/SADWqli+uj4nXAKsQUaE+Lc1mxadfCvSUj0ytpxL57H54YfnntGrZHV8+/OXJjh1M6sPiMvPuMxmVhcYA9usiwVV5Q==";

    User student;

    public void setup(String testPrefix) throws Exception {
        userUtilService.addUsers(testPrefix, 1, 1, 1, 1);
        student = userTestRepository.getUserByLoginElseThrow(testPrefix + "student1");
        student.setInternal(true);
        userTestRepository.save(student);
    }

    public void tearDown(String testPrefix) throws IOException {
        userSshPublicKeyRepository.deleteAll();
        userTestRepository.deleteAll(userTestRepository.searchAllByLoginOrName(Pageable.unpaged(), testPrefix));
    }

    // Test
    public void getUserSshPublicKeys() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.TEXT_PLAIN);

        var validKey = createKeyRequest(sshKey1);
        request.postWithResponseBody(requestPrefix + "public-keys", validKey, Void.class, HttpStatus.OK);

        List<GetUserSshPublicKeyDTO> response = request.getList(requestPrefix + "public-keys", HttpStatus.OK, GetUserSshPublicKeyDTO.class);
        assertThat(response).hasSize(1);
        GetUserSshPublicKeyDTO userKey = response.getFirst();

        request.get(requestPrefix + "public-keys/" + userKey.id(), HttpStatus.OK, GetUserSshPublicKeyDTO.class);
    }

    // Test
    public void addUserSshPublicKey() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.TEXT_PLAIN);
        User user = userTestRepository.getUser();

        var validKey = createKeyRequest(sshKey1);
        request.postWithResponseBody(requestPrefix + "public-keys", validKey, Void.class, HttpStatus.OK);

        var storedUserKey = userSshPublicKeyRepository.findAllByUserId(user.getId()).getFirst();
        assertThat(storedUserKey).isNotNull();
        assertThat(storedUserKey.publicKey()).isEqualTo(validKey.publicKey());
    }

    // Test
    public void addUserSshPublicKeyWithOutLabel() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.TEXT_PLAIN);
        User user = userTestRepository.getUser();

        var validKey = new CreateUserSshPublicKeyDTO(null, sshKey1, null);
        request.postWithResponseBody(requestPrefix + "public-keys", validKey, Void.class, HttpStatus.OK);

        var validKey2 = new CreateUserSshPublicKeyDTO(" ", sshKey2, null);
        request.postWithResponseBody(requestPrefix + "public-keys", validKey2, Void.class, HttpStatus.OK);

        var storedUserKeys = userSshPublicKeyRepository.findAllByUserId(user.getId());
        assertThat(storedUserKeys).hasSize(2);
    }

    // Test
    public void failToAddPublicSSHkeyTwice() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.TEXT_PLAIN);

        var validKey = createKeyRequest(sshKey1);

        request.postWithResponseBody(requestPrefix + "public-keys", validKey, Void.class, HttpStatus.OK);
        request.postWithResponseBody(requestPrefix + "public-keys", validKey, Void.class, HttpStatus.BAD_REQUEST);
    }

    // Test
    public void duplicateKeyOfAnotherUserGetsTheSameAnswerAsOwnDuplicate() throws Exception {
        User user = userTestRepository.getUser();
        var otherUser = userTestRepository.getUserByLoginElseThrow(user.getLogin().replace("student1", "tutor1"));
        var keyOfOtherUser = createNewValidSSHKey(otherUser, sshKey1);
        keyOfOtherUser.setKeyHash(HashUtils.getSha512Fingerprint(AuthorizedKeyEntry.parseAuthorizedKeyEntry(sshKey1).resolvePublicKey(null, null, null)));
        keyOfOtherUser.setCreationDate(ZonedDateTime.now());
        userSshPublicKeyRepository.save(keyOfOtherUser);

        var answerForKeyOfOtherUser = request.postWithoutResponseBody(requestPrefix + "public-keys", createKeyRequest(sshKey1), HttpStatus.BAD_REQUEST, null);
        request.postWithResponseBody(requestPrefix + "public-keys", createKeyRequest(sshKey2), Void.class, HttpStatus.OK);
        var answerForOwnKey = request.postWithoutResponseBody(requestPrefix + "public-keys", createKeyRequest(sshKey2), HttpStatus.BAD_REQUEST, null);

        assertThat(answerForKeyOfOtherUser.getContentAsString()).contains("keyNotAccepted").doesNotContain("already");
        assertThat(answerForOwnKey.getContentAsString()).contains("keyNotAccepted").doesNotContain("already");
        assertThat(userSshPublicKeyRepository.findAllByUserId(user.getId())).hasSize(1);
    }

    // Test
    public void failToDeleteTheKeyOfAnotherUser() throws Exception {
        User user = userTestRepository.getUser();
        var otherUser = userTestRepository.getUserByLoginElseThrow(user.getLogin().replace("student1", "tutor1"));
        var keyOfOtherUser = createNewValidSSHKey(otherUser, sshKey1);
        keyOfOtherUser.setKeyHash(HashUtils.getSha512Fingerprint(AuthorizedKeyEntry.parseAuthorizedKeyEntry(sshKey1).resolvePublicKey(null, null, null)));
        keyOfOtherUser.setCreationDate(ZonedDateTime.now());
        keyOfOtherUser = userSshPublicKeyRepository.save(keyOfOtherUser);

        request.delete(requestPrefix + "public-keys/" + keyOfOtherUser.getId(), HttpStatus.FORBIDDEN);

        assertThat(userSshPublicKeyRepository.existsById(keyOfOtherUser.getId())).isTrue();
    }

    // Test
    public void failToAddKeyWithExpiryDateInThePast() throws Exception {
        User user = userTestRepository.getUser();
        var expiredKey = new CreateUserSshPublicKeyDTO("Key 1", sshKey1, ZonedDateTime.now().minusDays(1));

        var answer = request.postWithoutResponseBody(requestPrefix + "public-keys", expiredKey, HttpStatus.BAD_REQUEST, null);

        assertThat(answer.getContentAsString()).contains("fieldErrors", "expiryDate", "Future");
        assertThat(userSshPublicKeyRepository.findAllByUserId(user.getId())).isEmpty();

        var validKey = new CreateUserSshPublicKeyDTO("Key 1", sshKey1, ZonedDateTime.now().plusDays(1));
        request.postWithResponseBody(requestPrefix + "public-keys", validKey, Void.class, HttpStatus.OK);
    }

    // Test
    public void failToAddMoreKeysThanTheLimit() throws Exception {
        User user = userTestRepository.getUser();
        for (int i = 0; i < UserSshPublicKeyService.MAX_KEYS_PER_USER; i++) {
            var key = createNewValidSSHKey(user, sshKey2);
            key.setKeyHash("limit-test-hash-" + i);
            key.setCreationDate(ZonedDateTime.now());
            userSshPublicKeyRepository.save(key);
        }

        var answer = request.postWithoutResponseBody(requestPrefix + "public-keys", createKeyRequest(sshKey1), HttpStatus.BAD_REQUEST, null);

        assertThat(answer.getContentAsString()).contains("tooManyKeys");
        assertThat(userSshPublicKeyRepository.countByUserId(user.getId())).isEqualTo(UserSshPublicKeyService.MAX_KEYS_PER_USER);
    }

    // Test
    public void failToAddOrDeleteWithInvalidKeyId() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.TEXT_PLAIN);

        var validKey = createKeyRequest(sshKey1);
        request.postWithResponseBody(requestPrefix + "public-keys", validKey, Void.class, HttpStatus.OK);

        request.delete(requestPrefix + "public-keys/3443", HttpStatus.FORBIDDEN);
        request.get(requestPrefix + "public-keys/43443", HttpStatus.FORBIDDEN, GetUserSshPublicKeyDTO.class);
    }

    // Test
    public void failToAddInvalidPublicSSHkey() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.TEXT_PLAIN);

        var invalidKey = createKeyRequest("Invalid Key");

        request.postWithResponseBody(requestPrefix + "public-keys", invalidKey, Void.class, HttpStatus.BAD_REQUEST);
    }

    // Test
    public void addAndDeleteSshPublicKey() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.TEXT_PLAIN);
        User user = userTestRepository.getUser();

        var validKey = createKeyRequest(sshKey1);

        request.postWithResponseBody(requestPrefix + "public-keys", validKey, Void.class, HttpStatus.OK);

        var storedUserKey = userSshPublicKeyRepository.findAllByUserId(user.getId()).getFirst();
        assertThat(storedUserKey).isNotNull();
        assertThat(storedUserKey.publicKey()).isEqualTo(validKey.publicKey());

        // deleting the key should work correctly
        request.delete(requestPrefix + "public-keys/" + storedUserKey.id(), HttpStatus.OK);
        assertThat(userSshPublicKeyRepository.findAllByUserId(user.getId())).isEmpty();
    }

    public static CreateUserSshPublicKeyDTO createKeyRequest(String keyString) {
        return new CreateUserSshPublicKeyDTO("Key 1", keyString, null);
    }

    private static UserSshPublicKey createNewValidSSHKey(User user, String keyString) {
        UserSshPublicKey userSshPublicKey = new UserSshPublicKey();
        userSshPublicKey.setPublicKey(keyString);
        userSshPublicKey.setLabel("Key 1");
        userSshPublicKey.setUserId(user.getId());
        return userSshPublicKey;
    }
}
