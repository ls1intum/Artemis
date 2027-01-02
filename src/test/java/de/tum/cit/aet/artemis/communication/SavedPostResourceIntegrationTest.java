package de.tum.cit.aet.artemis.communication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasEntry;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.domain.SavedPost;
import de.tum.cit.aet.artemis.communication.domain.SavedPostStatus;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation;
import de.tum.cit.aet.artemis.communication.repository.AnswerPostRepository;
import de.tum.cit.aet.artemis.communication.test_repository.SavedPostTestRepository;
import de.tum.cit.aet.artemis.communication.util.ConversationFactory;
import de.tum.cit.aet.artemis.communication.util.ConversationUtilService;

class SavedPostResourceIntegrationTest extends AbstractConversationTest {

    private static final String TEST_PREFIX = "sptest";

    @Autowired
    private SavedPostTestRepository savedPostRepository;

    @Autowired
    private AnswerPostRepository answerPostRepository;

    @Autowired
    private ConversationUtilService conversationUtilService;

    private User testUser;

    private Post testPost;

    private Conversation conversation;

    @BeforeEach
    void setUp() {
        testUser = userUtilService.createAndSaveUser(TEST_PREFIX + "student1");
        userUtilService.enrollPrefixedUsersInCourse(exampleCourse, TEST_PREFIX);
        testPost = ConversationFactory.createBasicPost(1, testUser);
        conversation = ConversationFactory.generatePublicChannel(exampleCourse, "Test Channel", true);
        conversationRepository.save(conversation);
        testPost.setConversation(conversation);
        testPost = conversationMessageRepository.save(testPost);

        SavedPost savedPost = ConversationFactory.generateSavedPost(testUser, testPost, PostingType.POST, SavedPostStatus.IN_PROGRESS);
        savedPostRepository.save(savedPost);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldReturnPostsWhenGetSavedPostIsCalled() throws Exception {
        request.performMvcRequest(MockMvcRequestBuilders
                .get("/api/communication/saved-posts?courseId=" + exampleCourseId + "&status=" + SavedPostStatus.IN_PROGRESS.toString().toLowerCase(Locale.ROOT)))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].id").value(testPost.getId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNameTheMessageOfASavedAnswerAndSendAMissingTitleAsNull() throws Exception {
        Conversation groupChatWithoutName = conversationUtilService.createGroupChat(exampleCourse, testUser);
        Post message = ConversationFactory.createBasicPost(2, testUser);
        message.setConversation(groupChatWithoutName);
        message = conversationMessageRepository.save(message);
        AnswerPost answer = new AnswerPost();
        answer.setPost(message);
        answer.setAuthor(testUser);
        answer.setContent("answer");
        answer = answerPostRepository.save(answer);
        savedPostRepository.save(ConversationFactory.generateSavedPost(testUser, answer, PostingType.ANSWER, SavedPostStatus.ARCHIVED));

        request.performMvcRequest(MockMvcRequestBuilders.get("/api/communication/saved-posts?courseId=" + exampleCourseId + "&status=archived"))
                .andExpect(MockMvcResultMatchers.status().isOk()).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].id").value(answer.getId()))
                .andExpect(jsonPath("$[0].postingType").value("ANSWER")).andExpect(jsonPath("$[0].referencePostId").value(message.getId()))
                .andExpect(jsonPath("$[0].isSaved").value(true)).andExpect(jsonPath("$[0].conversation", hasEntry("title", null)))
                .andExpect(jsonPath("$[0].conversation.type").value("DIRECT"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "noncourseuser1", roles = "USER")
    void shouldRejectBookmarkingWhenUserIsNotMemberOfPostCourse() throws Exception {
        userUtilService.createAndSaveUser(TEST_PREFIX + "noncourseuser1");

        request.performMvcRequest(
                MockMvcRequestBuilders.post("/api/communication/saved-posts/{postId}?type={type}", testPost.getId(), PostingType.POST.toString().toLowerCase(Locale.ROOT)))
                .andExpect(MockMvcResultMatchers.status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "noncourseuser1", roles = "USER")
    void shouldRejectGetSavedPostsWhenUserIsNotMemberOfCourse() throws Exception {
        userUtilService.createAndSaveUser(TEST_PREFIX + "noncourseuser1");

        request.performMvcRequest(MockMvcRequestBuilders
                .get("/api/communication/saved-posts?courseId=" + exampleCourseId + "&status=" + SavedPostStatus.IN_PROGRESS.toString().toLowerCase(Locale.ROOT)))
                .andExpect(MockMvcResultMatchers.status().isForbidden());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldReturnCreatedWhenPostIsBookmarkedAndIsNotBookmarkedYet() throws Exception {
        var newTestPost = ConversationFactory.createBasicPost(2, testUser);
        newTestPost.setConversation(conversation);
        conversationMessageRepository.save(newTestPost);

        request.performMvcRequest(
                MockMvcRequestBuilders.post("/api/communication/saved-posts/{postId}?type={type}", newTestPost.getId(), PostingType.POST.toString().toLowerCase(Locale.ROOT)))
                .andExpect(MockMvcResultMatchers.status().isCreated());

        conversationMessageRepository.delete(newTestPost);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldReturnMaxPostReachedWhenSavingAndLimitIsReached() throws Exception {
        int createEntries = 100;
        List<SavedPost> savedPosts = new ArrayList<>();

        for (int i = 0; i < createEntries; i++) {
            var testPostIteration = ConversationFactory.createBasicPost(i + 2, testUser);
            testPostIteration.setConversation(conversation);
            testPostIteration = conversationMessageRepository.save(testPostIteration);
            SavedPost savedPost = ConversationFactory.generateSavedPost(testUser, testPostIteration, PostingType.POST, SavedPostStatus.IN_PROGRESS);
            savedPostRepository.save(savedPost);
            savedPosts.add(savedPost);
        }

        request.performMvcRequest(
                MockMvcRequestBuilders.post("/api/communication/saved-posts/{postId}?type={type}", testPost.getId(), PostingType.POST.toString().toLowerCase(Locale.ROOT)))
                .andExpect(MockMvcResultMatchers.status().isBadRequest()).andExpect(jsonPath("$.message").value("error.savedPostMaxReached"));

        // Cleanup
        savedPostRepository.deleteAll(savedPosts);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldReturnOkWhenUpdatingProperStatus() throws Exception {
        request.performMvcRequest(MockMvcRequestBuilders.put("/api/communication/saved-posts/{postId}?status={status}&type={type}", testPost.getId(),
                SavedPostStatus.COMPLETED.toString().toLowerCase(Locale.ROOT), PostingType.POST.toString().toLowerCase(Locale.ROOT)))
                .andExpect(MockMvcResultMatchers.status().isOk());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldDeleteOnlyOwnSavedPost() throws Exception {
        User otherUser = userUtilService.createAndSaveUser(TEST_PREFIX + "student2");
        SavedPost savedPostOfOtherUser = savedPostRepository.save(ConversationFactory.generateSavedPost(otherUser, testPost, PostingType.POST, SavedPostStatus.IN_PROGRESS));

        request.performMvcRequest(
                MockMvcRequestBuilders.delete("/api/communication/saved-posts/{postId}?type={type}", testPost.getId(), PostingType.POST.toString().toLowerCase(Locale.ROOT)))
                .andExpect(MockMvcResultMatchers.status().isNoContent());

        assertThat(savedPostRepository.findSavedPostsByUserIdAndPostIdAndPostType(testUser.getId(), testPost.getId(), PostingType.POST)).isEmpty();
        assertThat(savedPostRepository.existsById(savedPostOfOtherUser.getId())).isTrue();

        request.performMvcRequest(
                MockMvcRequestBuilders.delete("/api/communication/saved-posts/{postId}?type={type}", testPost.getId(), PostingType.POST.toString().toLowerCase(Locale.ROOT)))
                .andExpect(MockMvcResultMatchers.status().isForbidden());
    }

    @Override
    String getTestPrefix() {
        return TEST_PREFIX;
    }
}
