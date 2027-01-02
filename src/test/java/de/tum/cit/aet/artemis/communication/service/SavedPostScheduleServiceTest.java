package de.tum.cit.aet.artemis.communication.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.domain.SavedPost;
import de.tum.cit.aet.artemis.communication.domain.SavedPostStatus;
import de.tum.cit.aet.artemis.communication.test_repository.SavedPostTestRepository;
import de.tum.cit.aet.artemis.communication.util.ConversationUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

/**
 * Uses the database, because the queries decide which bookmarks are deleted.
 */
class SavedPostScheduleServiceTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "savedpostschedule";

    private static final long MISSING_ID = Long.MAX_VALUE;

    @Autowired
    private SavedPostScheduleService savedPostScheduleService;

    @Autowired
    private SavedPostTestRepository savedPostRepository;

    @Autowired
    private ConversationUtilService conversationUtilService;

    private User user;

    private Post post;

    private AnswerPost answerPost;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);
        user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        Course course = courseUtilService.createCourse();
        answerPost = conversationUtilService.addMessageWithReplyAndReactionInOneToOneChatOfCourseForUser(user.getLogin(), course, "message");
        post = answerPost.getPost();
    }

    @AfterEach
    void tearDown() {
        savedPostRepository.deleteAllByUserId(user.getId());
    }

    @Test
    void shouldDeleteOnlySavedPostsCompletedBeforeTheCutoff() {
        SavedPost expired = savePost(post.getId(), PostingType.POST, ZonedDateTime.now().minusDays(101));
        SavedPost recent = savePost(answerPost.getId(), PostingType.ANSWER, ZonedDateTime.now().minusDays(99));
        SavedPost inProgress = savePost(MISSING_ID, PostingType.POST, null);

        savedPostScheduleService.cleanupArchivedSavedPosts();

        assertThat(savedPostRepository.existsById(expired.getId())).isFalse();
        assertThat(savedPostRepository.existsById(recent.getId())).isTrue();
        assertThat(savedPostRepository.existsById(inProgress.getId())).isTrue();
    }

    @Test
    void shouldDeleteOnlySavedPostsWithoutPost() {
        SavedPost orphaned = savePost(MISSING_ID, PostingType.POST, null);
        SavedPost existing = savePost(post.getId(), PostingType.POST, null);
        SavedPost orphanedAnswer = savePost(MISSING_ID, PostingType.ANSWER, null);

        savedPostScheduleService.cleanupOrphanedSavedPosts();

        assertThat(savedPostRepository.existsById(orphaned.getId())).isFalse();
        assertThat(savedPostRepository.existsById(existing.getId())).isTrue();
        assertThat(savedPostRepository.existsById(orphanedAnswer.getId())).isTrue();
    }

    @Test
    void shouldDeleteOnlySavedAnswerPostsWithoutAnswerPost() {
        SavedPost orphaned = savePost(MISSING_ID, PostingType.ANSWER, null);
        SavedPost existing = savePost(answerPost.getId(), PostingType.ANSWER, null);
        SavedPost orphanedPost = savePost(MISSING_ID, PostingType.POST, null);

        savedPostScheduleService.cleanupOrphanedSavedAnswerPosts();

        assertThat(savedPostRepository.existsById(orphaned.getId())).isFalse();
        assertThat(savedPostRepository.existsById(existing.getId())).isTrue();
        assertThat(savedPostRepository.existsById(orphanedPost.getId())).isTrue();
    }

    private SavedPost savePost(long postId, PostingType postType, ZonedDateTime completedAt) {
        SavedPostStatus status = completedAt == null ? SavedPostStatus.IN_PROGRESS : SavedPostStatus.ARCHIVED;
        return savedPostRepository.save(new SavedPost(user, postId, postType, status, completedAt));
    }
}
