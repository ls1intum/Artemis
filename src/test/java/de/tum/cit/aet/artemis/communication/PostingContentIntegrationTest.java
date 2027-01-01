package de.tum.cit.aet.artemis.communication;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.domain.DisplayPriority;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.domain.SavedPost;
import de.tum.cit.aet.artemis.communication.domain.SavedPostStatus;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation;
import de.tum.cit.aet.artemis.communication.dto.AnswerPostResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.PostResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.PostingDetailsDTO;
import de.tum.cit.aet.artemis.communication.repository.AnswerPostRepository;
import de.tum.cit.aet.artemis.communication.service.conversation.ConversationService;
import de.tum.cit.aet.artemis.communication.test_repository.SavedPostTestRepository;
import de.tum.cit.aet.artemis.communication.util.ConversationUtilService;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

/**
 * Checks the complete content of the messages that are read by their ids, and who may read them.
 */
class PostingContentIntegrationTest extends AbstractConversationTest {

    private static final String TEST_PREFIX = "postingcontent";

    private static final String STUDENT = TEST_PREFIX + "student1";

    private static final PostingDetailsDTO WITHOUT_DETAILS = PostingDetailsDTO.withoutBookmarks(Map.of());

    @Autowired
    private ConversationUtilService conversationUtilService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private ConversationService conversationService;

    @Autowired
    private AnswerPostRepository answerPostRepository;

    @Autowired
    private SavedPostTestRepository savedPostRepository;

    @BeforeEach
    @Override
    void setupTestScenario() throws Exception {
        super.setupTestScenario();
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 0, 1);
        userUtilService.enrollPrefixedUsersInCourse(exampleCourse, TEST_PREFIX);
    }

    @AfterEach
    void tearDown() {
        conversationRepository.findAllByCourseId(exampleCourseId).forEach(conversation -> conversationService.deleteConversation(conversation.getId()));
    }

    @Override
    String getTestPrefix() {
        return TEST_PREFIX;
    }

    @ParameterizedTest
    @ValueSource(strings = { "channel", "groupChat", "oneToOneChat" })
    @WithMockUser(username = STUDENT, roles = "USER")
    void sourceMessages_haveTheCompleteContent(String conversationType) throws Exception {
        Post post = createMessageWithReplies(createConversation(conversationType));
        Post plainPost = conversationUtilService.addMessageToConversation(STUDENT, post.getConversation());
        AnswerPost firstReply = findReply(post, "First reply");
        AnswerPost secondReply = findReply(post, "Second reply");

        String posts = request.get(sourceUrl(PostingType.POST, post.getId(), plainPost.getId()), HttpStatus.OK, String.class);
        String answers = request.get(sourceUrl(PostingType.ANSWER, firstReply.getId(), secondReply.getId()), HttpStatus.OK, String.class);

        // the replies are ordered, the two requested messages are not
        assertSameJson(posts, List.of(PostResponseDTO.from(load(post), WITHOUT_DETAILS), PostResponseDTO.from(load(plainPost), WITHOUT_DETAILS)));
        assertSameJson(answers, List.of(AnswerPostResponseDTO.from(firstReply, WITHOUT_DETAILS), AnswerPostResponseDTO.from(secondReply, WITHOUT_DETAILS)));
        var response = request.getList(sourceUrl(PostingType.POST, post.getId()), HttpStatus.OK, PostResponseDTO.class).getFirst();
        assertThat(response.answers()).extracting(AnswerPostResponseDTO::content).containsExactly("First reply", "Second reply");
        assertThat(response.conversation().type()).isEqualTo(conversationType);
    }

    @ParameterizedTest
    @CsvSource({ "channel, CHANNEL, content-channel", "groupChat, DIRECT, ", "oneToOneChat, DIRECT, Chat" })
    @WithMockUser(username = STUDENT, roles = "USER")
    void savedMessages_haveTheCompleteContent(String conversationType, String expectedType, String expectedTitle) throws Exception {
        Post post = load(createMessageWithReplies(createConversation(conversationType)));
        AnswerPost reply = findReply(post, "First reply");
        User student = userRepository.getUser();
        savedPostRepository.save(new SavedPost(student, post.getId(), PostingType.POST, SavedPostStatus.IN_PROGRESS, null));
        savedPostRepository.save(new SavedPost(student, reply.getId(), PostingType.ANSWER, SavedPostStatus.IN_PROGRESS, null));

        String savedMessages = request.get(savedPostsUrl(), HttpStatus.OK, String.class);

        String title = expectedTitle == null ? "null" : "\"" + expectedTitle + "\"";
        String conversation = """
                "conversation": { "id": %d, "title": %s, "type": "%s" }""".formatted(post.getConversation().getId(), title, expectedType);
        assertSameJson(savedMessages,
                """
                        [
                            { "id": %d, "author": %s, "creationDate": %s, "updatedDate": %s, "content": "Question", "isSaved": true, "savedPostStatus": "IN_PROGRESS",
                              "reactions": [ %s ], %s, "postingType": "POST", "referencePostId": %d },
                            { "id": %d, "author": %s, "creationDate": %s, "content": "First reply", "isSaved": true, "savedPostStatus": "IN_PROGRESS",
                              "reactions": [ %s ], %s, "postingType": "ANSWER", "referencePostId": %d }
                        ]""".formatted(post.getId(), author(post.getAuthor()), json(post.getCreationDate()), json(post.getUpdatedDate()),
                        reaction(post.getReactions().iterator().next().getId(), post.getId(), "POST", post.getReactions().iterator().next().getCreationDate()), conversation,
                        post.getId(), reply.getId(), author(reply.getAuthor()), json(reply.getCreationDate()),
                        reaction(reply.getReactions().iterator().next().getId(), reply.getId(), "ANSWER", reply.getReactions().iterator().next().getCreationDate()), conversation,
                        post.getId()));
    }

    @Test
    @WithMockUser(username = STUDENT, roles = "USER")
    void savedMessages_ofAnotherCourseAreLeftOut() throws Exception {
        var otherCourse = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        Post post = conversationUtilService.addMessageToConversation(STUDENT, conversationUtilService.createCourseWideChannel(otherCourse, "other-course"));
        savedPostRepository.save(new SavedPost(userRepository.getUser(), post.getId(), PostingType.POST, SavedPostStatus.IN_PROGRESS, null));

        JSONAssert.assertEquals("[]", request.get(savedPostsUrl(), HttpStatus.OK, String.class), JSONCompareMode.STRICT);
    }

    @ParameterizedTest
    @CsvSource({ "student1, false", "tutor1, true" })
    @WithMockUser(username = STUDENT, roles = "USER")
    void pendingIrisReply_isOnlyShownToTutors(String login, boolean visible) throws Exception {
        Post post = createMessageWithReplies(createConversation("channel"));
        var reply = new AnswerPost();
        reply.setPost(post);
        reply.setAuthor(userUtilService.getOrCreateIrisBotUser());
        reply.setContent("Pending reply");
        reply.setVerified(false);
        reply = answerPostRepository.save(reply);
        userUtilService.changeUser(TEST_PREFIX + login);
        savedPostRepository.save(new SavedPost(userRepository.getUser(), reply.getId(), PostingType.ANSWER, SavedPostStatus.IN_PROGRESS, null));

        var response = request.getList(sourceUrl(PostingType.POST, post.getId()), HttpStatus.OK, PostResponseDTO.class).getFirst();

        assertThat(response.answers()).hasSize(visible ? 3 : 2);
        assertThat(response.answers().stream().filter(answer -> answer.author().bot() && !answer.verified())).hasSize(visible ? 1 : 0);
        request.get(sourceUrl(PostingType.ANSWER, reply.getId()), visible ? HttpStatus.OK : HttpStatus.NOT_FOUND, String.class);
        assertThat(request.getList(savedPostsUrl(), HttpStatus.OK, Object.class)).hasSize(visible ? 1 : 0);
    }

    @ParameterizedTest
    @CsvSource({ "EXERCISE, 1, student1, false", "EXAM, 1, student1, false", "EXERCISE, -1, student1, true", "EXAM, -1, student1, true", "EXERCISE, 1, tutor1, true",
            "EXAM, 1, tutor1, true" })
    @WithMockUser(username = STUDENT, roles = "USER")
    void messagesOfAChannel_areOnlyReadableOnceItsExerciseOrExamIsVisible(String subType, int visibleInDays, String login, boolean readable) throws Exception {
        ZonedDateTime visibleDate = ZonedDateTime.now().plusDays(visibleInDays);
        Conversation channel = subType.equals("EXERCISE")
                ? conversationUtilService
                        .addChannelToExercise(textExerciseUtilService.createIndividualTextExercise(exampleCourse, visibleDate, visibleDate.plusDays(2), visibleDate.plusDays(3)))
                : examUtilService.addExamChannel(examUtilService.addExam(exampleCourse, visibleDate, visibleDate.plusDays(2), visibleDate.plusDays(3)), "exam-channel");
        Post post = createMessageWithReplies(channel);
        AnswerPost reply = findReply(post, "First reply");
        userUtilService.changeUser(TEST_PREFIX + login);
        savedPostRepository.save(new SavedPost(userRepository.getUser(), post.getId(), PostingType.POST, SavedPostStatus.IN_PROGRESS, null));
        savedPostRepository.save(new SavedPost(userRepository.getUser(), reply.getId(), PostingType.ANSWER, SavedPostStatus.IN_PROGRESS, null));

        HttpStatus expectedStatus = readable ? HttpStatus.OK : HttpStatus.FORBIDDEN;
        request.get(sourceUrl(PostingType.POST, post.getId()), expectedStatus, String.class);
        request.get(sourceUrl(PostingType.ANSWER, reply.getId()), expectedStatus, String.class);
        assertThat(request.getList(savedPostsUrl(), HttpStatus.OK, Object.class)).hasSize(readable ? 2 : 0);
    }

    private Conversation createConversation(String type) {
        User student1 = userUtilService.getUserByLogin(STUDENT);
        User student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        return switch (type) {
            case "channel" -> conversationUtilService.createCourseWideChannel(exampleCourse, "content-channel");
            case "groupChat" -> conversationUtilService.createGroupChat(exampleCourse, student1, student2);
            default -> conversationUtilService.createOneToOneChat(exampleCourse, student1, student2);
        };
    }

    private Post createMessageWithReplies(Conversation conversation) {
        var post = new Post();
        post.setConversation(conversation);
        post.setAuthor(userUtilService.getUserByLogin(TEST_PREFIX + "student2"));
        post.setTitle("Title");
        post.setContent("Question");
        post.setVisibleForStudents(true);
        post.setResolved(true);
        post.setDisplayPriority(DisplayPriority.PINNED);
        post.setHasForwardedMessages(true);
        post.setCreationDate(ZonedDateTime.now().minusDays(1));
        post.setUpdatedDate(ZonedDateTime.now().minusHours(5));
        post = conversationMessageRepository.save(post);
        // the second reply is stored first, so its id does not follow the creation date
        saveReply(post, "Second reply", ZonedDateTime.now().minusHours(1), false);
        var reply = saveReply(post, "First reply", ZonedDateTime.now().minusHours(2), true);
        conversationUtilService.addReactionForUserToPost(STUDENT, post);
        conversationUtilService.addReactionForUserToAnswerPost(STUDENT, reply);
        return post;
    }

    private AnswerPost saveReply(Post post, String content, ZonedDateTime creationDate, boolean resolvesPost) {
        var reply = new AnswerPost();
        reply.setPost(post);
        reply.setAuthor(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        reply.setContent(content);
        reply.setResolvesPost(resolvesPost);
        reply.setCreationDate(creationDate);
        return answerPostRepository.save(reply);
    }

    private Post load(Post post) {
        return conversationMessageRepository.findById(post.getId()).orElseThrow();
    }

    private AnswerPost findReply(Post post, String content) {
        long id = load(post).getAnswers().stream().filter(reply -> reply.getContent().equals(content)).findFirst().orElseThrow().getId();
        return answerPostRepository.findById(id).orElseThrow();
    }

    private String sourceUrl(PostingType type, long... ids) {
        String url = "/api/communication/courses/" + exampleCourseId
                + (type == PostingType.POST ? "/messages-source-posts?postIds=" : "/answer-messages-source-posts?answerPostIds=");
        return url + String.join(",", Arrays.stream(ids).mapToObj(Long::toString).toList());
    }

    private String savedPostsUrl() {
        return "/api/communication/saved-posts?courseId=" + exampleCourseId + "&status=in_progress";
    }

    private String author(User user) {
        return """
                { "id": %d, "name": "%s", "bot": false }""".formatted(user.getId(), user.getName());
    }

    private String reaction(long id, long postingId, String postingType, ZonedDateTime creationDate) {
        return """
                { "id": %d, "user": %s, "creationDate": %s, "emojiId": "heart", "relatedPostId": %d, "postingType": "%s" }""".formatted(id,
                author(userUtilService.getUserByLogin(STUDENT)), json(creationDate), postingId, postingType);
    }

    private String json(Object value) {
        return request.getObjectMapper().writeValueAsString(value);
    }

    private void assertSameJson(String actual, List<?> expected) throws Exception {
        assertSameJson(actual, json(expected));
    }

    private void assertSameJson(String actual, String expected) throws Exception {
        JSONAssert.assertEquals(expected, actual, JSONCompareMode.NON_EXTENSIBLE);
    }
}
