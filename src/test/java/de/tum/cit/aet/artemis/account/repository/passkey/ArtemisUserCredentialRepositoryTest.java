package de.tum.cit.aet.artemis.account.repository.passkey;

import static de.tum.cit.aet.artemis.account.authentication.CredentialRecordFactory.createCredentialRecord;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.web.webauthn.api.CredentialRecord;
import org.springframework.security.web.webauthn.api.ImmutableCredentialRecord;

import de.tum.cit.aet.artemis.account.domain.Authority;
import de.tum.cit.aet.artemis.account.domain.PasskeyCredential;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.PasskeyCredentialsRepository;
import de.tum.cit.aet.artemis.account.test_repository.PasskeyCredentialsTestRepository;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ArtemisUserCredentialRepositoryTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "artemisusercredentialrepository";

    @Autowired
    private ArtemisUserCredentialRepository artemisUserCredentialRepository;

    @Autowired
    private ArtemisPublicKeyCredentialUserEntityRepository userEntityRepository;

    @Autowired
    private PasskeyCredentialsTestRepository passkeyCredentialsRepository;

    private User superAdminUser;

    private User regularUser;

    private User adminUser;

    private User tutorUser;

    private User editorUser;

    private User instructorUser;

    enum UserTestCase {

        SUPER_ADMIN("superadmin-passkey", true), REGULAR_USER("regular-user-passkey", false), ADMIN("admin-user-passkey", false), TUTOR("tutor-passkey", false),
        EDITOR("editor-passkey", false), INSTRUCTOR("instructor-passkey", false);

        private final String label;

        private final boolean expectedAutoApproval;

        UserTestCase(String label, boolean expectedAutoApproval) {
            this.label = label;
            this.expectedAutoApproval = expectedAutoApproval;
        }

        String getLabel() {
            return label;
        }

        boolean isExpectedAutoApproval() {
            return expectedAutoApproval;
        }
    }

    @BeforeAll
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);
        regularUser = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        tutorUser = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        editorUser = userUtilService.getUserByLogin(TEST_PREFIX + "editor1");
        instructorUser = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");

        // Create super admin user
        superAdminUser = userUtilService.createAndSaveUser(TEST_PREFIX + "superadmin");
        superAdminUser.setAuthorities(Set.of(Authority.SUPER_ADMIN_AUTHORITY));
        userTestRepository.save(superAdminUser);

        // Create normal admin user
        adminUser = userUtilService.createAndSaveUser(TEST_PREFIX + "admin");
        adminUser.setAuthorities(Set.of(Authority.ADMIN_AUTHORITY));
        userTestRepository.save(adminUser);
    }

    @AfterAll
    void tearDown() {
        List<User> testUsers = List.of(superAdminUser, regularUser, adminUser, tutorUser, editorUser, instructorUser);
        for (User user : testUsers) {
            List<PasskeyCredential> credentials = passkeyCredentialsRepository.findByUser(user.getId());
            passkeyCredentialsRepository.deleteAll(credentials);
        }
    }

    private User getUserForTestCase(UserTestCase testCase) {
        return switch (testCase) {
            case SUPER_ADMIN -> superAdminUser;
            case REGULAR_USER -> regularUser;
            case ADMIN -> adminUser;
            case TUTOR -> tutorUser;
            case EDITOR -> editorUser;
            case INSTRUCTOR -> instructorUser;
        };
    }

    @ParameterizedTest
    @EnumSource(UserTestCase.class)
    void testSavePasskey(UserTestCase testCase) {
        // Arrange
        User user = getUserForTestCase(testCase);
        CredentialRecord credentialRecord = createCredentialRecord(user, testCase.getLabel());

        // Act
        artemisUserCredentialRepository.save(credentialRecord);

        // Assert
        Optional<PasskeyCredential> savedCredential = passkeyCredentialsRepository.findByCredentialId(credentialRecord.getCredentialId().toBase64UrlString());
        assertThat(savedCredential).isPresent();
        assertThat(savedCredential.get().isSuperAdminApproved()).isEqualTo(testCase.isExpectedAutoApproval());
        assertThat(savedCredential.get().getUser()).isEqualTo(user);
        assertThat(savedCredential.get().getLabel()).isEqualTo(testCase.getLabel());
    }

    private static CredentialRecord afterLogin(CredentialRecord credentialRecord, Instant lastUsed) {
        return ImmutableCredentialRecord.fromCredentialRecord(credentialRecord).signatureCount(7).lastUsed(lastUsed).build();
    }

    @ParameterizedTest
    @EnumSource(UserTestCase.class)
    void testLoginWithPasskey(UserTestCase testCase) {
        User user = getUserForTestCase(testCase);
        CredentialRecord credentialRecord = createCredentialRecord(user, testCase.getLabel());
        artemisUserCredentialRepository.save(credentialRecord);
        // A super administrator can own a passkey that is not approved yet, for example one registered before the promotion
        PasskeyCredential registered = passkeyCredentialsRepository.findByCredentialId(credentialRecord.getCredentialId().toBase64UrlString()).orElseThrow();
        passkeyCredentialsRepository.updateSuperAdminApproval(registered.getId(), false, "test", Instant.now());
        Instant lastUsed = Instant.now().plusSeconds(60).truncatedTo(ChronoUnit.SECONDS);

        artemisUserCredentialRepository.save(afterLogin(artemisUserCredentialRepository.findByCredentialId(credentialRecord.getCredentialId()), lastUsed));

        PasskeyCredential afterLogin = passkeyCredentialsRepository.findByCredentialId(registered.getCredentialId()).orElseThrow();
        assertThat(afterLogin.getSignatureCount()).isEqualTo(7);
        assertThat(afterLogin.getLastUsed()).isEqualTo(lastUsed);
        assertThat(afterLogin.isSuperAdminApproved()).isEqualTo(testCase.isExpectedAutoApproval());
        assertThat(afterLogin.getLabel()).isEqualTo(testCase.getLabel());
    }

    @Test
    void testLoginKeepsLabelAndApprovalThatChangedMeanwhile() {
        CredentialRecord credentialRecord = createCredentialRecord(adminUser, "old label");
        artemisUserCredentialRepository.save(credentialRecord);
        String credentialId = credentialRecord.getCredentialId().toBase64UrlString();
        PasskeyCredentialsRepository repository = mock(PasskeyCredentialsRepository.class, delegatesTo(passkeyCredentialsRepository));
        doAnswer(invocation -> {
            Optional<PasskeyCredential> readBefore = passkeyCredentialsRepository.findByCredentialId(credentialId);
            passkeyCredentialsRepository.updateLabel(readBefore.orElseThrow().getId(), "new label", "test", Instant.now());
            passkeyCredentialsRepository.updateSuperAdminApproval(readBefore.orElseThrow().getId(), true, "test", Instant.now());
            return readBefore;
        }).when(repository).findByCredentialId(credentialId);

        new ArtemisUserCredentialRepository(userEntityRepository, repository).save(afterLogin(credentialRecord, Instant.now()));

        PasskeyCredential afterLogin = passkeyCredentialsRepository.findByCredentialId(credentialId).orElseThrow();
        assertThat(afterLogin.getSignatureCount()).isEqualTo(7);
        assertThat(afterLogin.getLabel()).isEqualTo("new label");
        assertThat(afterLogin.isSuperAdminApproved()).isTrue();
    }

    @Test
    void testLoginFailsIfThePasskeyWasDeletedMeanwhile() {
        CredentialRecord credentialRecord = createCredentialRecord(regularUser, "deleted");
        artemisUserCredentialRepository.save(credentialRecord);
        String credentialId = credentialRecord.getCredentialId().toBase64UrlString();
        PasskeyCredentialsRepository repository = mock(PasskeyCredentialsRepository.class, delegatesTo(passkeyCredentialsRepository));
        doAnswer(invocation -> {
            Optional<PasskeyCredential> readBefore = passkeyCredentialsRepository.findByCredentialId(credentialId);
            passkeyCredentialsRepository.delete(readBefore.orElseThrow());
            return readBefore;
        }).when(repository).findByCredentialId(credentialId);
        var credentialRepository = new ArtemisUserCredentialRepository(userEntityRepository, repository);

        assertThatThrownBy(() -> credentialRepository.save(afterLogin(credentialRecord, Instant.now()))).isInstanceOf(EntityNotFoundException.class);

        assertThat(passkeyCredentialsRepository.findByCredentialId(credentialId)).isEmpty();
    }
}
