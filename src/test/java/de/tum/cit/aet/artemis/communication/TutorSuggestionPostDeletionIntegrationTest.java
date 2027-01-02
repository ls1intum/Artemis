package de.tum.cit.aet.artemis.communication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlMergeMode;

import de.tum.cit.aet.artemis.account.repository.cleanup.CommunicationDataCleanupRepository;
import de.tum.cit.aet.artemis.communication.test_repository.ConversationTestRepository;
import de.tum.cit.aet.artemis.communication.test_repository.PostTestRepository;
import de.tum.cit.aet.artemis.plagiarism.test_repository.PlagiarismCaseTestRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

/** Check committed rows, including content whose message no longer exists and cannot be reached through JPA. */
@SqlMergeMode(SqlMergeMode.MergeMode.MERGE)
@Sql("/test-data/tutor-posts/tutor-posts.sql")
@Sql(scripts = "/test-data/tutor-posts/cleanup.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class TutorSuggestionPostDeletionIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PostTestRepository posts;

    @Autowired
    private ConversationTestRepository conversations;

    @Autowired
    private CommunicationDataCleanupRepository cleanup;

    @Autowired
    private PlagiarismCaseTestRepository cases;

    @Test
    @Sql("/test-data/tutor-posts/second-session.sql")
    void deletePostRemovesMessagesFromEveryTutorSession() {
        posts.deletePost(-801);
        assertOnlyOtherThreadRemains();
    }

    @Test
    void deletePostRemovesContentOfEveryMessageInOneSession() {
        posts.deletePost(-801);
        assertOnlyOtherThreadRemains();
    }

    @Test
    @Sql("/test-data/tutor-posts/second-session.sql")
    void deleteConversationRemovesSuggestionsFromAllSessions() {
        conversations.deleteConversation(-801);
        assertOnlyOtherThreadRemains();
    }

    @Test
    void resetCourseKeepsChannelButRemovesSuggestions() {
        conversations.deletePostsByCourseId(-801);
        assertOnlyOtherThreadRemains();
        assertIds("conversation", -802, -801);
    }

    @Test
    void deleteCourseConversationsRemovesSuggestions() {
        conversations.deleteAllByCourseId(-801);
        assertOnlyOtherThreadRemains();
        assertIds("conversation", -802);
    }

    @Test
    @Sql(statements = "INSERT INTO tutorial_group (id, title, course_id, tutorial_group_channel_id) VALUES (-801, 'Review', -801, -801)")
    void blockedChannelDeletionRollsBackMessageDeletion() {
        assertThatThrownBy(() -> conversations.deleteConversation(-801)).isInstanceOf(DataIntegrityViolationException.class);
        assertBothThreadsRemain();
    }

    @Test
    void deleteAuthoredPostsRemovesSuggestionsOfOtherUsers() {
        assertThat(cleanup.deletePosts(-801)).isOne();
        assertOnlyOtherThreadRemains();
    }

    @Test
    @Sql("/test-data/tutor-posts/case-post.sql")
    void deleteCaseDiscussionForAccountRemovesSuggestions() {
        assertThat(cleanup.deletePlagiarismCasePosts(List.of(-801L))).isOne();
        assertOnlyOtherThreadRemains();
    }

    @Test
    @Sql("/test-data/tutor-posts/case-post.sql")
    void deleteCaseRemovesSuggestions() {
        cases.deleteCase(-801);
        assertOnlyOtherThreadRemains();
    }

    @Test
    @Sql("/test-data/tutor-posts/case-post.sql")
    void deleteUnresolvedCaseRemovesSuggestions() {
        assertThat(cases.deleteIfWithoutSubmissionsAndVerdict(-801)).isOne();
        assertOnlyOtherThreadRemains();
    }

    @Test
    @Sql("/test-data/tutor-posts/case-post.sql")
    void deleteCaseNotificationOnlyRemovesSuggestionsForMatchingPost() {
        assertThat(cases.deletePostIfNoVerdict(-801, -802)).isEqualTo(PlagiarismCaseTestRepository.PostDeletionResult.POST_NOT_FOUND);
        assertBothThreadsRemain();
        assertThat(cases.deletePostIfNoVerdict(-801, -801)).isEqualTo(PlagiarismCaseTestRepository.PostDeletionResult.DELETED);
        assertOnlyOtherThreadRemains();
    }

    @Test
    @Sql("/test-data/tutor-posts/case-post.sql")
    @Sql(statements = "UPDATE plagiarism_case SET verdict = 'WARNING' WHERE id = -801")
    void keepSuggestionsOnCaseWithVerdict() {
        assertThat(cases.deleteIfWithoutSubmissionsAndVerdict(-801)).isZero();
        assertThat(cases.deletePostIfNoVerdict(-801, -801)).isEqualTo(PlagiarismCaseTestRepository.PostDeletionResult.VERDICT_DETERMINED);
        assertBothThreadsRemain();
    }

    @Test
    @Sql("/test-data/tutor-posts/case-post.sql")
    @Sql(statements = { "INSERT INTO plagiarism_result (id, exercise_id, created_by, duration) VALUES (-801, -801, 'instructor', 1)",
            "INSERT INTO plagiarism_comparison (id, plagiarism_result_id, similarity, status) VALUES (-801, -801, 85, 0)",
            "INSERT INTO plagiarism_submission (id, plagiarism_comparison_id, comparison_side, submission_id, plagiarism_case_id, size) VALUES (-801, -801, 'FIRST', -801, -801, 1)" })
    void keepSuggestionsOnCaseWithSubmissions() {
        assertThat(cases.deleteIfWithoutSubmissionsAndVerdict(-801)).isZero();
        assertBothThreadsRemain();
    }

    private void assertOnlyOtherThreadRemains() {
        assertIds("post", -802);
        assertIds("iris_session", -802);
        assertIds("iris_message", -802);
        assertIds("iris_message_content", -805, -802);
        assertIds("iris_text_message_content", -802);
        assertIds("iris_json_message_content", -805);
        assertIds("llm_token_usage_trace", -803, -802, -801);
        assertThat(jdbc.queryForList("SELECT iris_message_id FROM llm_token_usage_trace WHERE id BETWEEN -803 AND -801 ORDER BY id", Long.class)).containsExactly(null, -802L,
                null);
    }

    private void assertBothThreadsRemain() {
        assertIds("post", -802, -801);
        assertIds("iris_session", -802, -801);
        assertIds("iris_message", -803, -802, -801);
        assertIds("iris_message_content", -806, -805, -804, -803, -802, -801);
        assertIds("iris_text_message_content", -803, -802, -801);
        assertIds("iris_json_message_content", -806, -805, -804);
        assertThat(jdbc.queryForList("SELECT iris_message_id FROM llm_token_usage_trace WHERE id BETWEEN -803 AND -801 ORDER BY id", Long.class)).containsExactly(-803L, -802L,
                -801L);
    }

    private void assertIds(String table, Integer... expected) {
        assertThat(jdbc.queryForList("SELECT id FROM " + table + " WHERE id BETWEEN -806 AND -801 ORDER BY id", Integer.class)).as(table).containsExactly(expected);
    }
}
