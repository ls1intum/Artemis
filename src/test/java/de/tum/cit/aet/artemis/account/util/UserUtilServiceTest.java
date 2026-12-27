package de.tum.cit.aet.artemis.account.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.service.UserAiPreferenceService;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.core.domain.AiSelectionDecision;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class UserUtilServiceTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "userutilservice";

    @Autowired
    private UserTestRepository userTestRepository;

    @Autowired
    private UserAiPreferenceService userAiPreferenceService;

    private User student;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);
        student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
    }

    @Test
    void addUsersResetsAChangedUser() {
        student.setFirstName("Changed");
        student.setDeleted(true);
        userTestRepository.save(student);

        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);

        User reset = userUtilService.getUserByLogin(student.getLogin());
        assertThat(reset.getId()).isEqualTo(student.getId());
        assertThat(reset.getFirstName()).isEqualTo(student.getLogin() + "First");
        assertThat(reset.isDeleted()).isFalse();
    }

    @Test
    void addUsersDoesNotWriteAnUnchangedUser() {
        queryInterceptor.startQueryCount();
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);

        // Nearly every integration test resets its users before each method, so this must stay cheap: read the users and their AI decisions, delete their course roles.
        assertThat(queryInterceptor.getStatements()).hasSize(3).noneMatch(sql -> sql.startsWith("insert") || sql.startsWith("update"));
        assertThat(userUtilService.getUserByLogin(student.getLogin()).getLastModifiedDate()).isEqualTo(student.getLastModifiedDate());
    }

    @Test
    void addUsersKeepsARecordedAiDecision() {
        userUtilService.setAiSelectionDecision(student, AiSelectionDecision.LOCAL_AI);

        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);

        assertThat(userAiPreferenceService.findDecision(student.getId())).isEqualTo(AiSelectionDecision.LOCAL_AI);
    }
}
