package de.tum.cit.aet.artemis.communication;

import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.topic;
import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.topicMatching;
import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.userTopic;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.AdditionalMatchers.not;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.mail.internet.MimeMessage;

import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.domain.ConversationParticipant;
import de.tum.cit.aet.artemis.communication.domain.DisplayPriority;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.domain.PostSortCriterion;
import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.domain.SavedPost;
import de.tum.cit.aet.artemis.communication.domain.SavedPostStatus;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation;
import de.tum.cit.aet.artemis.communication.domain.conversation.GroupChat;
import de.tum.cit.aet.artemis.communication.domain.conversation.OneToOneChat;
import de.tum.cit.aet.artemis.communication.dto.AnswerPostResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.ConversationReadDTO;
import de.tum.cit.aet.artemis.communication.dto.CreateAnswerPostDTO;
import de.tum.cit.aet.artemis.communication.dto.CreatePostConversationDTO;
import de.tum.cit.aet.artemis.communication.dto.CreatePostDTO;
import de.tum.cit.aet.artemis.communication.dto.ParentPostDTO;
import de.tum.cit.aet.artemis.communication.dto.PostBroadcastDTO;
import de.tum.cit.aet.artemis.communication.dto.PostContextFilterDTO;
import de.tum.cit.aet.artemis.communication.dto.PostResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.PostingDetailsDTO;
import de.tum.cit.aet.artemis.communication.dto.ReactionDTO;
import de.tum.cit.aet.artemis.communication.dto.ReactionResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.UpdatePostingDTO;
import de.tum.cit.aet.artemis.communication.repository.AnswerPostRepository;
import de.tum.cit.aet.artemis.communication.repository.ConversationMessageRepository;
import de.tum.cit.aet.artemis.communication.test_repository.ConversationParticipantTestRepository;
import de.tum.cit.aet.artemis.communication.test_repository.ConversationTestRepository;
import de.tum.cit.aet.artemis.communication.test_repository.OneToOneChatTestRepository;
import de.tum.cit.aet.artemis.communication.test_repository.SavedPostTestRepository;
import de.tum.cit.aet.artemis.communication.util.ConversationUtilService;
import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.security.websocket.WebsocketDestination;
import de.tum.cit.aet.artemis.core.security.websocket.WebsocketUserDestination;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.notification.domain.CourseNotification;
import de.tum.cit.aet.artemis.notification.test_repository.CourseNotificationParameterTestRepository;
import de.tum.cit.aet.artemis.notification.test_repository.CourseNotificationTestRepository;
import de.tum.cit.aet.artemis.notification.test_repository.UserCourseNotificationStatusTestRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class MessageIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "messageintegration";

    static final int MAX_POSTS_PER_PAGE = 20;

    @Autowired
    private ConversationMessageRepository conversationMessageRepository;

    @Autowired
    private AnswerPostRepository answerPostRepository;

    @Autowired
    private OneToOneChatTestRepository oneToOneChatRepository;

    @Autowired
    private ConversationParticipantTestRepository conversationParticipantRepository;

    @Autowired
    private ConversationUtilService conversationUtilService;

    @Autowired
    private ConversationTestRepository conversationRepository;

    @Autowired
    private CourseNotificationTestRepository courseNotificationRepository;

    @Autowired
    private CourseNotificationParameterTestRepository courseNotificationParameterRepository;

    @Autowired
    private UserCourseNotificationStatusTestRepository userCourseNotificationStatusRepository;

    @Autowired
    private SavedPostTestRepository savedPostRepository;

    private List<Post> existingCourseWideMessages;

    private List<Post> existingConversationMessages;

    private List<Long> existingConversationIds;

    private List<Long> existingCourseWideChannelIds;

    private Course course;

    private Long courseId;

    private Channel exerciseChannel;

    private static final int NUMBER_OF_POSTS = 5;

    private static final int HIGHER_PAGE_SIZE = NUMBER_OF_POSTS + 10;

    private static final int LOWER_PAGE_SIZE = NUMBER_OF_POSTS - 2;

    private static final int EQUAL_PAGE_SIZE = NUMBER_OF_POSTS;

    @BeforeEach
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 4, 4, 4, 1);

        // initialize test setup and get all existing posts
        // (there are 4 posts with lecture context, 4 with exercise context, 3 with course-wide context and 3 with conversation initialized): 14 posts in total
        List<Post> existingPostsAndConversationPosts = conversationUtilService.createPostsWithinCourse(courseUtilService.createEnrolledCourse(TEST_PREFIX), TEST_PREFIX);

        existingCourseWideMessages = existingPostsAndConversationPosts.stream().filter(post -> post.getConversation() instanceof Channel channel && channel.getIsCourseWide())
                .toList();

        // filters existing posts with conversation
        existingConversationMessages = existingPostsAndConversationPosts.stream().filter(
                post -> post.getConversation() != null && !(post.getConversation() instanceof Channel channel && (channel.getExercise() != null || channel.getLecture() != null)))
                .toList();

        // filters course wide channels
        existingCourseWideChannelIds = existingPostsAndConversationPosts.stream().filter(post -> post.getConversation() instanceof Channel channel && channel.getIsCourseWide())
                .map(post -> post.getConversation().getId()).distinct().toList();

        // filters conversation ids
        existingConversationIds = existingPostsAndConversationPosts.stream().filter(post -> post.getConversation() != null).map(post -> post.getConversation().getId()).distinct()
                .toList();

        // filter existing posts with exercise context
        List<Post> existingExercisePosts = existingPostsAndConversationPosts.stream()
                .filter(coursePost -> (coursePost.getConversation() instanceof Channel channel && channel.getExercise() != null)).toList();

        // filter existing posts with first exercise context
        exerciseChannel = ((Channel) existingExercisePosts.getFirst().getConversation());
        Exercise exercise = exerciseChannel.getExercise();

        course = exercise.getCourseViaExerciseGroupOrCourseMember();
        courseUtilService.enableMessagingForCourse(course);

        courseId = course.getId();
    }

    @ParameterizedTest
    @MethodSource("courseInformationSharingConfigurationProvider")
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateConversationPost(CourseInformationSharingConfiguration courseInformationSharingConfiguration) throws Exception {
        var persistedCourse = courseRepository.findByIdElseThrow(courseId);
        persistedCourse.setCourseInformationSharingConfiguration(courseInformationSharingConfiguration);
        persistedCourse = courseRepository.saveAndFlush(persistedCourse);
        assertThat(persistedCourse.getCourseInformationSharingConfiguration()).isEqualTo(courseInformationSharingConfiguration);

        Post postToSave = createPostWithOneToOneChat(TEST_PREFIX);

        PostResponseDTO createdPost = createPostAndAwaitAsyncCode(postToSave);
        checkCreatedMessagePost(postToSave, createdPost);
        assertThat(createdPost.conversation().id()).isNotNull();
        var requestingUser = userTestRepository.getUser();

        long[] conversationIds = new long[] { createdPost.conversation().id() };
        PostContextFilterDTO postContextFilter = new PostContextFilterDTO(courseId, null, conversationIds, null, null, false, false, false, null, null);
        assertThat(conversationMessageRepository.findMessages(postContextFilter, Pageable.unpaged(), requestingUser.getId(), false)).hasSize(1);

        // both conversation participants should be notified
        verify(websocketMessagingService, timeout(2000).times(2)).sendMessage(aCanonicalPostBroadcastTopic(),
                (Object) argThat(argument -> argument instanceof PostBroadcastDTO postBroadcastDTO && idOf(postBroadcastDTO.post()).equals(idOf(createdPost))));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateConversationPostInCourseWideChannel(boolean isAnnouncement) throws Exception {
        Channel channel = conversationUtilService.createCourseWideChannel(course, "test", isAnnouncement);
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student2");
        ConversationParticipant author = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");

        Post postToSave = new Post();
        postToSave.setAuthor(author.getUser());
        postToSave.setConversation(channel);
        postToSave.setContent("message");

        PostResponseDTO createdPost = createPostAndAwaitAsyncCode(postToSave);
        checkCreatedMessagePost(postToSave, createdPost);

        // conversation participants should be notified via a single course-wide broadcast, not per user
        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
        verify(websocketMessagingService, timeout(2000).times(1)).sendMessage(topic("/topic/communication/courses/" + courseId), any(PostBroadcastDTO.class));
        // One broadcast in total: a restored legacy mirror topic would make it two. Checked only once nothing is running any more, so a later mirrored one is not missed.
        awaitAsyncWork();
        verify(websocketMessagingService, times(1)).sendMessage(any(WebsocketDestination.class), any(PostBroadcastDTO.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateConversationPost_sendsTheReadConversationOnlyToTheAuthor() throws Exception {
        Channel channel = conversationUtilService.createCourseWideChannel(course, "read-sync");
        ConversationParticipant author = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student2");
        Post postToSave = new Post();
        postToSave.setAuthor(author.getUser());
        postToSave.setConversation(channel);
        postToSave.setContent("message");

        createPostAndAwaitAsyncCode(postToSave);

        verifyReadConversationSentOnlyTo(author.getUser(), channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetMessagesOfOneConversation_sendsTheReadConversationOnlyToTheRequestingUser() throws Exception {
        Channel channel = conversationUtilService.createCourseWideChannel(course, "read-sync");
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student2");
        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", channel.getId().toString());

        request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);

        verifyReadConversationSentOnlyTo(userTestRepository.getUser(), channel.getId());
    }

    @ParameterizedTest
    @ValueSource(strings = { "search", "multipleConversations" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetMessagesThatDoNotReadAConversation_sendNoReadConversation(String kind) throws Exception {
        Channel channel = conversationUtilService.createCourseWideChannel(course, "read-sync");
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", channel.getId().toString());
        if ("search".equals(kind)) {
            params.add("searchText", "Content");
        }
        else {
            params.add("conversationIds", existingCourseWideChannelIds.getFirst().toString());
        }

        request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);

        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(ConversationReadDTO.class));
    }

    private void verifyReadConversationSentOnlyTo(User user, long conversationId) {
        verify(websocketMessagingService).sendMessageToUser(eq(user.getLogin()),
                userTopic("/topic/communication/courses/" + courseId + "/conversations/user/" + user.getId() + "/read"), eq(new ConversationReadDTO(List.of(conversationId))));
        verify(websocketMessagingService, never()).sendMessageToUser(not(eq(user.getLogin())), any(WebsocketUserDestination.class), any(ConversationReadDTO.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreatePostInChannelOfUnreleasedExerciseOnlyReachesStaff() throws Exception {
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseChannel.getExercise().getId());
        exercise.setReleaseDate(ZonedDateTime.now().plusDays(1));
        exerciseRepository.save(exercise);
        User instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");

        Post postToSave = new Post();
        postToSave.setAuthor(instructor);
        postToSave.setConversation(exerciseChannel);
        postToSave.setContent("message about the unreleased exercise");
        createPostAndAwaitAsyncCode(postToSave);

        // Students cannot see the channel yet, so the post must not go to the course-wide topic, but staff still receive it live.
        // Other tests of this class send to the same topics in parallel, so only posts of this channel count.
        long channelId = exerciseChannel.getId();
        verify(websocketMessagingService, timeout(2000)).sendMessage(topic("/topic/user/" + tutor.getId() + "/notifications/conversations"), postInChannel(channelId));
        awaitAsyncWork();
        verify(websocketMessagingService, never()).sendMessage(topic("/topic/communication/courses/" + courseId), postInChannel(channelId));
        verify(websocketMessagingService, never()).sendMessage(topic("/topic/user/" + student.getId() + "/notifications/conversations"), postInChannel(channelId));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateAnnouncementInPrivateChannel() throws Exception {
        Channel channel = conversationUtilService.createAnnouncementChannel(course, "test");
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        ConversationParticipant author = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "instructor1");

        Post postToSave = new Post();
        postToSave.setAuthor(author.getUser());
        postToSave.setConversation(channel);
        postToSave.setContent("message");

        PostResponseDTO createdPost = createPostAndAwaitAsyncCode(postToSave);
        checkCreatedMessagePost(postToSave, createdPost);

        // conversation participants should be notified individually
        verify(websocketMessagingService, timeout(2000).times(2)).sendMessage(aCanonicalPostBroadcastTopic(),
                (Object) argThat(argument -> argument instanceof PostBroadcastDTO postBroadcastDTO && idOf(postBroadcastDTO.post()).equals(idOf(createdPost))));
        verify(websocketMessagingService, never()).sendMessage(topic("/topic/communication/courses/" + courseId), any(PostBroadcastDTO.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateConversationPostInCourseWideChannel_onlyFewDatabaseCalls() throws Exception {
        Course course = courseUtilService.createEnrolledCourseWithMessagingEnabled(TEST_PREFIX);
        userUtilService.addStudents(TEST_PREFIX + "createMessageDbTest", 1, 5);

        // given
        Channel channel = conversationUtilService.createCourseWideChannel(course, "test");
        CreatePostDTO postDTOToSave = new CreatePostDTO("", "", false, new CreatePostConversationDTO(channel.getId()));

        // then
        // An ordinary message without mentions needs no user lookup for recipients tagged in the message.
        // + 1 bulk UPDATE incrementing the recipients' unread counters. This one is deliberately synchronous: the read
        // side resets the counter to zero and nothing orders the two, so incrementing from the async notification
        // path let a late increment overwrite a recipient's read. Most other write work here stays async.
        // + 1 durable outbox enqueue (a synchronous INSERT recording the SearchableEntities upsert intent, which replaced
        // the former fire-and-forget async Weaviate write). The actual Weaviate write still happens later off the request.
        // + 1 author read reset, now completed before the response rather than queued on the async executor.
        // This is the same UPDATE as before; it now counts toward the request's query budget.
        // + 1 lock on the conversation row, taken because the author's participant does not exist yet and is created. It makes requests
        // that create the same participant at the same time wait for each other, so none of them fails on the unique index. It is only
        // taken once per user and conversation.
        // further database calls are made in async code
        // Note: post via the channel's own course — the path courseId must match the conversation's course (see ensureConversationBelongsToCourseElseThrow)
        queryInterceptor.startQueryCount();
        request.postWithResponseBody("/api/communication/courses/" + course.getId() + "/messages", postDTOToSave, PostResponseDTO.class, HttpStatus.CREATED);
        List<String> statements = queryInterceptor.getStatements();
        // The response header may refresh the shared one-minute LTI-origin cache. Account for that bounded read
        // separately, keeping the message/authentication budget exact even when this request observes a cache miss.
        long platformOriginReads = statements.stream().filter(sql -> sql.contains(" from lti_platform_configuration ")).count();
        assertThat(platformOriginReads).as("LTI-origin cache reads").isBetween(0L, 1L);
        assertThat(statements.size() - platformOriginReads).as("message and authentication queries").isEqualTo(9);
    }

    @ParameterizedTest
    @MethodSource("userMentionProvider")
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateConversationPostWithUserMention(String userMention, boolean isUserMentionValid) throws Exception {
        Channel channel = conversationUtilService.createCourseWideChannel(course, "test");
        ConversationParticipant author = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");

        Post postToSave = new Post();
        postToSave.setAuthor(author.getUser());
        postToSave.setConversation(channel);
        postToSave.setContent(userMention);

        CreatePostDTO postDTOToSave = new CreatePostDTO(postToSave.getContent(), "", false, new CreatePostConversationDTO(postToSave.getConversation().getId()));

        if (!isUserMentionValid) {
            request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave, PostResponseDTO.class, HttpStatus.BAD_REQUEST);
            verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
            verify(websocketMessagingService, never()).sendMessage(any(WebsocketDestination.class), any(PostBroadcastDTO.class));
            return;
        }

        PostResponseDTO createdPost = createPostAndAwaitAsyncCode(postToSave);
        checkCreatedMessagePost(postToSave, createdPost);

        // conversation participants should be notified via a single course-wide broadcast, not per user
        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
        verify(websocketMessagingService, timeout(2000).times(1)).sendMessage(topic("/topic/communication/courses/" + courseId), any(PostBroadcastDTO.class));
        // One broadcast in total: a restored legacy mirror topic would make it two. Checked only once nothing is running any more, so a later mirrored one is not missed.
        awaitAsyncWork();
        verify(websocketMessagingService, times(1)).sendMessage(any(WebsocketDestination.class), any(PostBroadcastDTO.class));
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateConversationPostWithUserMention_MentionedUserHasChannelHidden(boolean isConversationHidden) throws Exception {
        Channel channel = conversationUtilService.createPublicChannel(course, "test");
        ConversationParticipant author = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        ConversationParticipant mentionedUserParticipant = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student2", isConversationHidden);

        Post postToSave = new Post();
        postToSave.setAuthor(author.getUser());
        postToSave.setConversation(channel);
        String userMention = "[user]" + mentionedUserParticipant.getUser().getName() + "(" + mentionedUserParticipant.getUser().getLogin() + ")[/user]";
        String authorMention = "[user]" + author.getUser().getName() + "(" + author.getUser().getLogin() + ")[/user]";
        postToSave.setContent(userMention + authorMention);

        PostResponseDTO createdPost = createPostAndAwaitAsyncCode(postToSave);
        checkCreatedMessagePost(postToSave, createdPost);

        // both users are updated
        verify(websocketMessagingService, timeout(2000)).sendMessage(topic("/topic/user/" + author.getUser().getId() + "/notifications/conversations"),
                (Object) argThat(argument -> argument instanceof PostBroadcastDTO postBroadcastDTO && idOf(postBroadcastDTO.post()).equals(idOf(createdPost))));
        verify(websocketMessagingService, timeout(2000)).sendMessage(topic("/topic/user/" + mentionedUserParticipant.getUser().getId() + "/notifications/conversations"),
                (Object) argThat(argument -> argument instanceof PostBroadcastDTO postBroadcastDTO && idOf(postBroadcastDTO.post()).equals(idOf(createdPost))));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testBroadCastWithNotification() throws Exception {
        Channel channel = conversationUtilService.createCourseWideChannel(course, "test");
        ConversationParticipant recipientWithHiddenTrue = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student2");
        recipientWithHiddenTrue.setIsHidden(true);
        conversationParticipantRepository.save(recipientWithHiddenTrue);
        ConversationParticipant author = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");

        Post postToSave = new Post();
        postToSave.setAuthor(author.getUser());
        postToSave.setConversation(channel);

        PostResponseDTO createdPost = createPostAndAwaitAsyncCode(postToSave);
        checkCreatedMessagePost(postToSave, createdPost);

        verify(websocketMessagingService, timeout(2000).times(1)).sendMessage(topic("/topic/communication/courses/" + course.getId()),
                (Object) argThat(argument -> argument instanceof PostBroadcastDTO postBroadcastDTO && idOf(postBroadcastDTO.post()).equals(idOf(createdPost))));
    }

    @ParameterizedTest
    @ValueSource(ints = { HIGHER_PAGE_SIZE, LOWER_PAGE_SIZE, EQUAL_PAGE_SIZE })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFindMessagesWithPageSizes(int pageSize) {
        var student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        var student2 = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        List<Post> posts = conversationUtilService.createPostsWithAnswersAndReactionsAndConversation(course, student1, student2, NUMBER_OF_POSTS, TEST_PREFIX);
        long conversationId = posts.getFirst().getConversation().getId();
        for (Post post : posts) {
            assertThat(post.getConversation().getId()).isNotNull();
            assertThat(post.getConversation().getId()).isEqualTo(conversationId);
        }
        var requestingUser = userTestRepository.getUser();

        long[] conversationIds = new long[] { posts.getFirst().getConversation().getId() };
        PostContextFilterDTO postContextFilter = new PostContextFilterDTO(course.getId(), null, conversationIds, null, null, false, false, false, null, null);
        queryInterceptor.startQueryCount();
        var page = conversationMessageRepository.findMessages(postContextFilter, Pageable.ofSize(pageSize), requestingUser.getId(), false);
        assertThat(page).hasSize(Math.min(pageSize, NUMBER_OF_POSTS));
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from reaction ")).singleElement()
                .satisfies(sql -> assertThat(sql).doesNotContain(" join post ", ".content", ".password"));
        assertThat(page.getContent()).allSatisfy(row -> {
            var post = row.post();
            var details = PostingDetailsDTO.withoutBookmarks(Map.of());
            var projected = PostResponseDTO.from(post, row.reactions(), details);
            post.setReactions(conversationMessageRepository.findReplyParentElseThrow(post.getId()).getReactions());
            assertThat(projected).isEqualTo(PostResponseDTO.from(post, details));
            assertThat(row.reactions()).singleElement().satisfies(reaction -> {
                assertThat(reaction.user().id()).isEqualTo(student1.getId());
                assertThat(reaction.user().name()).isEqualTo(student1.getName());
            });
            assertThat(post.getAnswers()).singleElement().satisfies(answer -> assertThat(answer.getAuthor().getLogin()).isEqualTo(student1.getLogin()));
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFindMessagesPagesDoNotOverlapForEqualCreationDates() {
        Channel channel = conversationUtilService.createCourseWideChannel(course, "stable-paging");
        var author = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        // Six messages sharing one creation date. Ordering them by date alone leaves their relative order undefined,
        // so a page boundary between them lets the database return the same message on two consecutive pages, and the
        // client renders it twice.
        // Fixed rather than relative to now, because only the messages sharing one date matters here and a wall-clock
        // value would make the fixture differ between runs.
        ZonedDateTime sameCreationDate = ZonedDateTime.of(2024, 1, 15, 12, 0, 0, 0, ZoneOffset.UTC);
        List<Long> savedMessageIds = new ArrayList<>();
        for (int index = 0; index < 6; index++) {
            Post message = new Post();
            message.setAuthor(author);
            message.setConversation(channel);
            message.setContent("stable paging " + index);
            message.setCreationDate(sameCreationDate);
            savedMessageIds.add(conversationMessageRepository.save(message).getId());
        }

        var requestingUser = userTestRepository.getUser();
        PostContextFilterDTO postContextFilter = new PostContextFilterDTO(course.getId(), null, new long[] { channel.getId() }, null, null, false, false, false,
                PostSortCriterion.CREATION_DATE, SortingOrder.DESCENDING);

        List<Long> pagedMessageIds = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            conversationMessageRepository.findMessages(postContextFilter, PageRequest.of(page, 2), requestingUser.getId(), false)
                    .forEach(message -> pagedMessageIds.add(message.post().getId()));
        }

        // Newest first, and among equal dates the higher id first. Paging through the conversation therefore visits
        // every message exactly once, which is what the client needs to chain-load earlier pages without rendering a
        // message twice or dropping one.
        assertThat(pagedMessageIds).containsExactlyElementsOf(savedMessageIds.reversed()).doesNotHaveDuplicates();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testMessagingNotAllowedIfDisabledSetting() throws Exception {
        var persistedCourse = courseRepository.findByIdElseThrow(courseId);
        persistedCourse.setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.DISABLED);
        persistedCourse = courseRepository.saveAndFlush(persistedCourse);
        assertThat(persistedCourse.getCourseInformationSharingConfiguration()).isEqualTo(CourseInformationSharingConfiguration.DISABLED);

        Post postToSave = createPostWithOneToOneChat(TEST_PREFIX);
        CreatePostDTO postDTOToSave = new CreatePostDTO(postToSave.getContent(), "", false, new CreatePostConversationDTO(postToSave.getConversation().getId()));

        var requestingUser = userTestRepository.getUser();

        long[] conversationIds = new long[] { postToSave.getConversation().getId() };
        PostContextFilterDTO postContextFilter = new PostContextFilterDTO(courseId, null, conversationIds, null, null, false, false, false, null, null);
        var numberOfPostsBefore = conversationMessageRepository.findMessages(postContextFilter, Pageable.unpaged(), requestingUser.getId(), false).getSize();

        PostResponseDTO notCreatedPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave, PostResponseDTO.class,
                HttpStatus.BAD_REQUEST);

        assertThat(notCreatedPost).isNull();
        assertThat(conversationMessageRepository.findMessages(postContextFilter, Pageable.unpaged(), requestingUser.getId(), false)).hasSize(numberOfPostsBefore);

        // conversation participants should not be notified
        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));

        // active messaging again
        persistedCourse.setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
        courseRepository.saveAndFlush(persistedCourse);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void testCreateConversationPost_forbidden() throws Exception {
        // only participants of a conversation can create posts for it

        Post postToSave = createPostWithOneToOneChat(TEST_PREFIX);
        // attempt to save new post under someone else's conversation
        postToSave.setConversation(existingConversationMessages.getFirst().getConversation());
        var requestingUser = userTestRepository.getUser();

        CreatePostDTO postDTOToSave = new CreatePostDTO(postToSave.getContent(), "", false, new CreatePostConversationDTO(postToSave.getConversation().getId()));

        long[] conversationIds = new long[] { postToSave.getConversation().getId() };
        PostContextFilterDTO postContextFilter = new PostContextFilterDTO(courseId, null, conversationIds, null, null, false, false, false, null, null);
        var numberOfPostsBefore = conversationMessageRepository.findMessages(postContextFilter, Pageable.unpaged(), requestingUser.getId(), false).getSize();

        PostResponseDTO notCreatedPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave, PostResponseDTO.class,
                HttpStatus.FORBIDDEN);
        assertThat(notCreatedPost).isNull();
        assertThat(conversationMessageRepository.findMessages(postContextFilter, Pageable.unpaged(), requestingUser.getId(), false)).hasSize(numberOfPostsBefore);

        // conversation participants should not be notified
        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetConversationPosts_IfNoParticipant() throws Exception {
        // conversation set will fetch all posts of conversation if the user is involved
        Channel channel = conversationUtilService.createCourseWideChannel(course, "course-wide");
        conversationUtilService.addMessageToConversation(TEST_PREFIX + "student1", channel);
        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", channel.getId().toString());

        // Deserialize into the cycle-free DTO so this test never enters Jackson's
        // DeserializerCache._createAndCache2 window — the previous Post.class deserialization
        // intermittently fired the "No _valueDeserializer assigned" race via reactions → user → User["id"].
        List<PostResponseDTO> returnedPosts = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        assertThat(returnedPosts).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetConversationPost() throws Exception {
        // conversation set will fetch all posts of conversation if the user is involved
        var params = new LinkedMultiValueMap<String, String>();
        Long conversationId = existingConversationMessages.getFirst().getConversation().getId();
        params.add("conversationIds", conversationId.toString());

        queryInterceptor.startQueryCount();
        List<PostResponseDTO> returnedPosts = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains("user_course_role") && sql.contains("login=?")).hasSize(1);
        assertThat(returnedPosts).hasSize(existingConversationMessages.stream().filter(post -> Objects.equals(post.getConversation().getId(), conversationId)).toList().size());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getMessages_sendsEachReactionWithItsOwnMessageOrAnswer() throws Exception {
        String url = "/api/communication/courses/" + courseId;
        long conversationId = existingCourseWideMessages.getFirst().getConversation().getId();
        long messageId = request.postWithResponseBody(url + "/messages", new CreatePostDTO("text", "title", false, new CreatePostConversationDTO(conversationId)),
                PostResponseDTO.class, HttpStatus.CREATED).id();
        long answerId = request
                .postWithResponseBody(url + "/answer-messages", new CreateAnswerPostDTO("answer", new ParentPostDTO(messageId)), AnswerPostResponseDTO.class, HttpStatus.CREATED)
                .id();
        long messageReactionId = request
                .postWithResponseBody(url + "/postings/reactions", new ReactionDTO(null, null, null, "smile", messageId, PostingType.POST), ReactionDTO.class, HttpStatus.CREATED)
                .id();
        long answerReactionId = request
                .postWithResponseBody(url + "/postings/reactions", new ReactionDTO(null, null, null, "smile", answerId, PostingType.ANSWER), ReactionDTO.class, HttpStatus.CREATED)
                .id();

        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", String.valueOf(conversationId));
        params.add("size", "50");
        List<PostResponseDTO> messages = request.getList(url + "/messages", HttpStatus.OK, PostResponseDTO.class, params);

        PostResponseDTO message = messages.stream().filter(candidate -> candidate.id() == messageId).findFirst().orElseThrow();
        AnswerPostResponseDTO answer = message.answers().stream().filter(candidate -> candidate.id() == answerId).findFirst().orElseThrow();
        assertThat(message.reactions()).extracting(ReactionResponseDTO::id).containsExactly(messageReactionId);
        assertThat(answer.reactions()).extracting(ReactionResponseDTO::id).containsExactly(answerReactionId);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetCourseWideMessages() throws Exception {
        var savedId = existingCourseWideMessages.getFirst().getId();
        var firstAnswer = conversationUtilService.addThreadReplyWithReactionForUserToPost(TEST_PREFIX + "student1", existingCourseWideMessages.getFirst());
        var secondAnswer = conversationUtilService.addThreadReplyWithReactionForUserToPost(TEST_PREFIX + "student2", existingCourseWideMessages.getFirst());
        var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        savedPostRepository.saveAll(List.of(new SavedPost(tutor, savedId, PostingType.POST, SavedPostStatus.IN_PROGRESS, null),
                new SavedPost(tutor, firstAnswer.getId(), PostingType.ANSWER, SavedPostStatus.IN_PROGRESS, null),
                new SavedPost(student, existingCourseWideMessages.getLast().getId(), PostingType.POST, SavedPostStatus.IN_PROGRESS, null),
                new SavedPost(student, secondAnswer.getId(), PostingType.ANSWER, SavedPostStatus.IN_PROGRESS, null)));
        // conversation set will fetch all posts of conversation if the user is involved
        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", existingConversationIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
        params.add("filterToCourseWide", "true");
        params.add("size", "50");

        List<PostResponseDTO> returnedPosts = assertThatDb(
                () -> request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params)).hasBeenCalledAtMostTimes(17);

        assertThat(returnedPosts).isNotEmpty();
        assertThat(returnedPosts).hasSize(existingCourseWideMessages.size());
        assertThat(returnedPosts).filteredOn(PostResponseDTO::isSaved).extracting(PostResponseDTO::id).containsExactly(savedId);
        var answers = returnedPosts.stream().filter(PostResponseDTO::isSaved).findFirst().orElseThrow().answers();
        assertThat(answers).extracting(AnswerPostResponseDTO::id).contains(firstAnswer.getId(), secondAnswer.getId());
        assertThat(answers).filteredOn(AnswerPostResponseDTO::isSaved).extracting(AnswerPostResponseDTO::id).containsExactly(firstAnswer.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseWideMessages_WithOwnWithCourseWideContent() throws Exception {
        // conversation set will fetch all posts of conversation if the user is involved
        var params = new LinkedMultiValueMap<String, String>();
        var courseWidePosts = existingConversationMessages.stream().filter(post -> post.getConversation() instanceof Channel channel && channel.getIsCourseWide()).toList();
        var courseWideChannelId = courseWidePosts.getFirst().getConversation().getId();
        var userId = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow().getId();
        params.add("conversationIds", courseWideChannelId.toString());
        params.add("filterToCourseWide", "true");
        params.add("authorIds", String.valueOf(userId));
        params.add("size", "50");

        List<PostResponseDTO> returnedPosts = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        // get amount of posts with that certain
        assertThat(returnedPosts).hasSize(existingCourseWideMessages.stream()
                .filter(post -> post.getConversation().getId().equals(courseWideChannelId) && post.getAuthor().getLogin().equals(TEST_PREFIX + "student1")).toList().size());
        assertThat(returnedPosts.size()).isLessThan(courseWidePosts.size());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseWideMessages_OrderByCreationDateDESC() throws Exception {
        var params = new LinkedMultiValueMap<String, String>();

        // ordering only available in course discussions page, where paging is enabled

        params.add("conversationIds", existingCourseWideChannelIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
        params.add("filterToCourseWide", "true");
        params.add("pagingEnabled", "true");
        params.add("page", "0");
        params.add("size", String.valueOf(MAX_POSTS_PER_PAGE));

        params.add("postSortCriterion", PostSortCriterion.CREATION_DATE.toString());
        params.add("sortingOrder", SortingOrder.DESCENDING.toString());

        List<PostResponseDTO> returnedPosts = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        conversationUtilService.assertSensitiveInformationHidden(returnedPosts);

        int numberOfMaxAnswersSeenOnAnyPost = Integer.MAX_VALUE;
        for (PostResponseDTO post : returnedPosts) {
            int answerCount = post.answers() == null ? 0 : post.answers().size();
            assertThat(answerCount).isLessThanOrEqualTo(numberOfMaxAnswersSeenOnAnyPost);
            numberOfMaxAnswersSeenOnAnyPost = answerCount;
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseWideMessages_OrderByCreationDateASC() throws Exception {
        var params = new LinkedMultiValueMap<String, String>();

        // ordering only available in course discussions page, where paging is enabled
        params.add("conversationIds", existingCourseWideChannelIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
        params.add("filterToCourseWide", "true");
        params.add("pagingEnabled", "true");
        params.add("page", "0");
        params.add("size", String.valueOf(MAX_POSTS_PER_PAGE));

        params.add("postSortCriterion", PostSortCriterion.CREATION_DATE.toString());
        params.add("sortingOrder", SortingOrder.ASCENDING.toString());

        List<PostResponseDTO> returnedPosts = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        conversationUtilService.assertSensitiveInformationHidden(returnedPosts);

        int numberOfMaxAnswersSeenOnAnyPost = 0;
        for (PostResponseDTO post : returnedPosts) {
            int answerCount = post.answers() == null ? 0 : post.answers().size();
            assertThat(answerCount).isGreaterThanOrEqualTo(numberOfMaxAnswersSeenOnAnyPost);
            numberOfMaxAnswersSeenOnAnyPost = answerCount;
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetCourseWideMessagesFromOneChannel() throws Exception {
        // conversation set will fetch all posts of conversation if the user is involved
        var params = new LinkedMultiValueMap<String, String>();
        var courseWidePosts = existingConversationMessages.stream().filter(post -> post.getConversation() instanceof Channel channel && channel.getIsCourseWide()).toList();
        Long courseWideChannelId = courseWidePosts.getFirst().getConversation().getId();
        params.add("conversationIds", courseWideChannelId.toString());
        params.add("filterToCourseWide", "true");

        List<PostResponseDTO> returnedPosts = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        // get amount of posts with that certain
        assertThat(returnedPosts)
                .hasSize(existingConversationMessages.stream().filter(post -> Objects.equals(post.getConversation().getId(), courseWideChannelId)).toList().size());
        assertThat(returnedPosts.size()).isLessThan(courseWidePosts.size());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseWideMessages_WithOwnWithCourseWideContentAndSearchText() throws Exception {
        // conversation set will fetch all posts of conversation if the user is involved
        var params = new LinkedMultiValueMap<String, String>();
        var courseWidePosts = existingConversationMessages.stream().filter(post -> post.getConversation() instanceof Channel channel && channel.getIsCourseWide()).toList();
        var courseWideChannelId = courseWidePosts.getFirst().getConversation().getId();
        var userId = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow().getId();
        params.add("conversationIds", courseWideChannelId.toString());
        params.add("filterToCourseWide", "true");
        params.add("authorIds", String.valueOf(userId));
        params.add("size", "50");
        params.add("searchText", "Content");

        List<PostResponseDTO> returnedPosts = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        // get amount of posts with that certain
        assertThat(returnedPosts).hasSize(existingCourseWideMessages.stream().filter(post -> post.getConversation().getId().equals(courseWideChannelId)
                && post.getAuthor().getLogin().equals(TEST_PREFIX + "student1") && (post.getContent().contains("Content") || answerHasContext(post.getAnswers(), "Content")))
                .toList().size());
        assertThat(returnedPosts.size()).isLessThan(courseWidePosts.size());
    }

    @ParameterizedTest
    @ValueSource(strings = { "zorbal", "QUUXING", "zorbalina quux", "a Qu" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseWideMessages_SearchTextMatchesTheNameOfTheAuthorOfAMessageOrAnAnswer(String searchText) throws Exception {
        var student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        student1.setFirstName("Zorbalina");
        student1.setLastName("Quuxington");
        userTestRepository.save(student1);

        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", existingCourseWideChannelIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
        params.add("filterToCourseWide", "true");
        params.add("size", "50");
        params.add("searchText", searchText);

        List<PostResponseDTO> returnedPosts = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);

        // None of the contents contains the name, so every hit comes from the author of the message or of one of its answers.
        var expectedIds = existingCourseWideMessages.stream().filter(
                post -> post.getAuthor().getId().equals(student1.getId()) || post.getAnswers().stream().anyMatch(answer -> answer.getAuthor().getId().equals(student1.getId())))
                .map(Post::getId).toList();
        assertThat(expectedIds).isNotEmpty();
        assertThat(returnedPosts).extracting(post -> post.id()).containsExactlyInAnyOrderElementsOf(expectedIds);
    }

    /**
     * A post that has several answers by the searched author must be listed once, and the total count must count posts, not answers.
     * The author of the post itself is somebody else, so the match can only come from the answers.
     */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFindMessages_SearchTextMatchesTheNameOfTheAuthorOfAnswersWithoutRepeatingThePost(boolean filterAuthor) {
        var student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        student1.setFirstName("Zorbalina");
        student1.setLastName("Quuxington");
        userTestRepository.save(student1);
        Post postOfSomeoneElse = existingCourseWideMessages.stream().filter(post -> !post.getAuthor().getId().equals(student1.getId())).findFirst().orElseThrow();
        conversationUtilService.addThreadReplyWithReactionForUserToPost(TEST_PREFIX + "student1", postOfSomeoneElse);
        conversationUtilService.addThreadReplyWithReactionForUserToPost(TEST_PREFIX + "student1", postOfSomeoneElse);
        conversationUtilService.addThreadReplyWithReactionForUserToPost(TEST_PREFIX + "student1", postOfSomeoneElse);

        long[] conversationIds = existingCourseWideChannelIds.stream().mapToLong(Long::longValue).toArray();
        var filter = new PostContextFilterDTO(courseId, null, conversationIds, filterAuthor ? new long[] { student1.getId() } : null, "zorbal", true, false, false,
                PostSortCriterion.CREATION_DATE, SortingOrder.DESCENDING);
        // the posts that match: those of the author, those with an answer of the author, and the one that got three answers above
        Set<Long> expectedIds = existingCourseWideMessages.stream().filter(
                post -> post.getAuthor().getId().equals(student1.getId()) || post.getAnswers().stream().anyMatch(answer -> answer.getAuthor().getId().equals(student1.getId())))
                .map(Post::getId).collect(Collectors.toSet());
        expectedIds.add(postOfSomeoneElse.getId());

        // A page of one post: a join over the answers would fill it with the rows of one post and count three rows for the post with three answers.
        Page<Post> firstPage = conversationMessageRepository.findMessages(filter, PageRequest.of(0, 1), student1.getId(), false).map(row -> row.post());
        Page<Post> allPosts = conversationMessageRepository.findMessages(filter, PageRequest.of(0, 50), student1.getId(), false).map(row -> row.post());

        var thread = allPosts.stream().filter(message -> message.getId().equals(postOfSomeoneElse.getId())).findFirst().orElseThrow();
        assertThat(thread.getAnswers().stream().flatMap(answer -> answer.getReactions().stream()).map(reaction -> reaction.getUser().getLogin())).contains(student1.getLogin());
        assertThat(firstPage.getTotalElements()).as("the total counts posts and not answers").isEqualTo(expectedIds.size());
        assertThat(allPosts.getContent()).extracting(Post::getId).containsExactlyInAnyOrderElementsOf(expectedIds);
        List<Long> pagedIds = new ArrayList<>();
        for (int page = 0; page < expectedIds.size(); page++) {
            conversationMessageRepository.findMessages(filter, PageRequest.of(page, 1), student1.getId(), false).forEach(message -> pagedIds.add(message.post().getId()));
        }
        assertThat(pagedIds).containsExactlyInAnyOrderElementsOf(expectedIds).doesNotHaveDuplicates();
    }

    @ParameterizedTest
    @CsvSource({ "false,false", "false,true", "true,false", "true,true" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testFindMessages_SearchTextMatchesOnlyVerifiedBotAuthorNames(boolean verified, boolean filterAuthor) {
        User irisBot = userUtilService.createAndSaveUser(User.IRIS_BOT_LOGIN);
        Post post = existingCourseWideMessages.getFirst();
        AnswerPost pendingReply = conversationUtilService.addThreadReplyWithReactionForUserToPost(User.IRIS_BOT_LOGIN, post);
        pendingReply.setVerified(verified);
        answerPostRepository.save(pendingReply);

        long[] conversationIds = existingCourseWideChannelIds.stream().mapToLong(Long::longValue).toArray();
        var filter = new PostContextFilterDTO(courseId, null, conversationIds, filterAuthor ? new long[] { irisBot.getId() } : null, irisBot.getFirstName(), true, false, false,
                PostSortCriterion.CREATION_DATE, SortingOrder.DESCENDING);

        Page<Post> page = conversationMessageRepository.findMessages(filter, PageRequest.of(0, 50), userTestRepository.getUser().getId(), false).map(row -> row.post());

        // Students do not see the reply until it is verified, so its author must not make the post findable
        if (verified) {
            assertThat(page.getContent()).extracting(Post::getId).contains(post.getId());
        }
        else {
            assertThat(page.getContent()).extracting(Post::getId).doesNotContain(post.getId());
        }
    }

    @ParameterizedTest
    @CsvSource({ "student1,false,false,false", "student1,false,false,true", "student1,false,true,false", "student1,false,true,true", "student1,true,false,false",
            "student1,true,false,true", "student1,true,true,false", "student1,true,true,true", "tutor1,false,false,false", "tutor1,false,false,true", "tutor1,false,true,false",
            "tutor1,false,true,true", "tutor1,true,false,false", "tutor1,true,false,true", "tutor1,true,true,false", "tutor1,true,true,true", "student1,false,true,",
            "student1,true,true,", "tutor1,false,true,", "tutor1,true,true," })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testSearchRespectsIrisReplyVisibility(String requester, boolean verified, boolean filterAuthor, Boolean searchName) throws Exception {
        User irisBot = userUtilService.createAndSaveUser(User.IRIS_BOT_LOGIN);
        irisBot.setFirstName("IrisSearchUnique");
        userTestRepository.save(irisBot);
        Post post = existingCourseWideMessages.getFirst();
        AnswerPost reply = conversationUtilService.addThreadReplyWithReactionForUserToPost(User.IRIS_BOT_LOGIN, post);
        reply.setContent("hiddenirisneedle");
        reply.setVerified(verified);
        answerPostRepository.save(reply);
        userUtilService.changeUser(TEST_PREFIX + requester);

        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", post.getConversation().getId().toString());
        if (searchName != null) {
            params.add("searchText", searchName ? "IrisSearchUnique" : "hiddenirisneedle");
        }
        if (filterAuthor) {
            params.add("authorIds", irisBot.getId().toString());
        }
        List<PostResponseDTO> matches = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        if (verified || requester.equals("tutor1")) {
            assertThat(matches).extracting(PostResponseDTO::id).contains(post.getId());
        }
        else {
            assertThat(matches).extracting(PostResponseDTO::id).doesNotContain(post.getId());
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseWideMessages_SearchTextDoesNotMatchTheLoginOfTheAuthor() throws Exception {
        // The generated names contain the login, so give the user a name that does not.
        var student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        student1.setFirstName("Zorbalina");
        student1.setLastName("Quuxington");
        userTestRepository.save(student1);

        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", existingCourseWideChannelIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
        params.add("filterToCourseWide", "true");
        params.add("size", "50");
        // The login is not displayed next to a message, so a search must not reveal it.
        params.add("searchText", TEST_PREFIX + "student1");

        List<PostResponseDTO> returnedPosts = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);

        assertThat(returnedPosts).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseWideMessages_SearchDisplayedLoginOfNamelessAuthor(boolean filterByAuthor) throws Exception {
        var student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        student1.setFirstName(null);
        student1.setLastName(" ");
        userTestRepository.save(student1);

        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", existingCourseWideChannelIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
        params.add("filterToCourseWide", "true");
        params.add("size", "50");
        params.add("searchText", student1.getLogin());
        if (filterByAuthor) {
            params.add("authorIds", student1.getId().toString());
        }

        List<PostResponseDTO> returnedPosts = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);

        var expectedIds = existingCourseWideMessages.stream().filter(
                post -> post.getAuthor().getId().equals(student1.getId()) || post.getAnswers().stream().anyMatch(answer -> answer.getAuthor().getId().equals(student1.getId())))
                .map(Post::getId).toList();
        assertThat(expectedIds).isNotEmpty();
        assertThat(returnedPosts).extracting(PostResponseDTO::id).containsExactlyInAnyOrderElementsOf(expectedIds);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseWideMessages_SearchNameWithAuthorFilter(boolean matchingAuthor) throws Exception {
        var student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        student1.setFirstName("Zorbalina");
        student1.setLastName("Quuxington");
        userTestRepository.save(student1);
        var selectedAuthor = matchingAuthor ? student1 : userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();

        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", existingCourseWideChannelIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
        params.add("filterToCourseWide", "true");
        params.add("size", "50");
        params.add("searchText", "ZORBALINA QUUX");
        params.add("authorIds", selectedAuthor.getId().toString());

        List<PostResponseDTO> returnedPosts = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);

        var expectedIds = existingCourseWideMessages.stream().filter(
                post -> post.getAuthor().getId().equals(student1.getId()) || post.getAnswers().stream().anyMatch(answer -> answer.getAuthor().getId().equals(student1.getId())))
                .map(Post::getId).toList();
        assertThat(expectedIds).isNotEmpty();
        if (matchingAuthor) {
            assertThat(returnedPosts).extracting(PostResponseDTO::id).containsExactlyInAnyOrderElementsOf(expectedIds);
        }
        else {
            // A name on one author must not satisfy a filter selecting a different author of the same thread.
            assertThat(returnedPosts).isEmpty();
        }
    }

    private boolean answerHasContext(Set<AnswerPost> answers, String searchText) {
        return answers.stream().anyMatch(answerPost -> answerPost.getContent().contains(searchText));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseWideMessages_WithOwnWithCourseWideContentAndSearchTextInAnswer() throws Exception {
        // conversation set will fetch all posts of conversation if the user is involved
        var params = new LinkedMultiValueMap<String, String>();
        var courseWidePosts = existingConversationMessages.stream().filter(post -> post.getConversation() instanceof Channel channel && channel.getIsCourseWide()).toList();
        var courseWideChannelId = courseWidePosts.getFirst().getConversation().getId();
        var userId = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow().getId();
        courseWidePosts.getFirst().getAnswers().forEach(answer -> answer.setContent("AnswerPost"));
        params.add("conversationIds", courseWideChannelId.toString());
        params.add("filterToCourseWide", "true");
        params.add("authorIds", String.valueOf(userId));
        params.add("size", "50");
        params.add("searchText", "Answer");

        List<PostResponseDTO> returnedPosts = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        // get amount of posts with that certain
        assertThat(returnedPosts).hasSize(existingCourseWideMessages.stream().filter(post -> post.getConversation().getId().equals(courseWideChannelId)
                && post.getAuthor().getLogin().equals(TEST_PREFIX + "student1") && (post.getContent().contains("answer") || answerHasContext(post.getAnswers(), "Content")))
                .toList().size());
        assertThat(returnedPosts.size()).isLessThan(courseWidePosts.size());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1")
    void testEditConversationPost() throws Exception {
        // conversation post of tutor1 must be only editable by them
        Post conversationPostToUpdate = existingConversationMessages.getFirst();
        conversationPostToUpdate.setContent("User changes one of their conversation posts");

        PostResponseDTO updatedPost = request.putWithResponseBody("/api/communication/courses/" + courseId + "/messages/" + conversationPostToUpdate.getId(),
                toUpdatePostingDTO(conversationPostToUpdate), PostResponseDTO.class, HttpStatus.OK);

        assertThat(updatedPost.id()).isEqualTo(conversationPostToUpdate.getId());
        assertThat(updatedPost.content()).isEqualTo(conversationPostToUpdate.getContent());

        // both conversation participants should be notified about the update
        verify(websocketMessagingService, timeout(2000).times(2)).sendMessage(aCanonicalPostBroadcastTopic(),
                (Object) argThat(argument -> argument instanceof PostBroadcastDTO postBroadcastDTO && idOf(postBroadcastDTO.post()).equals(idOf(updatedPost))));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testPinPost_asTutor() throws Exception {
        Post postToPin = existingConversationMessages.getFirst();
        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("displayPriority", DisplayPriority.PINNED.toString());

        // change display priority to PINNED
        PostResponseDTO updatedPost = request.putWithResponseBodyAndParams("/api/communication/courses/" + courseId + "/messages/" + postToPin.getId() + "/display-priority", null,
                PostResponseDTO.class, HttpStatus.OK, params);
        conversationUtilService.assertSensitiveInformationHidden(updatedPost);
        assertThat(updatedPost.id()).isEqualTo(postToPin.getId());
        assertThat(updatedPost.displayPriority()).isEqualTo(DisplayPriority.PINNED);
    }

    @ParameterizedTest
    @MethodSource("userMentionProvider")
    @WithMockUser(username = TEST_PREFIX + "tutor1")
    void testEditConversationPostWithUserMention(String userMention, boolean isUserMentionValid) throws Exception {
        // conversation post of tutor1 must be only editable by them
        Post postToUpdate = existingConversationMessages.getFirst();
        postToUpdate.setContent("User changes one of their conversation posts" + userMention);

        if (!isUserMentionValid) {
            request.putWithResponseBody("/api/communication/courses/" + courseId + "/messages/" + postToUpdate.getId(), toUpdatePostingDTO(postToUpdate), PostResponseDTO.class,
                    HttpStatus.BAD_REQUEST);
            verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
            return;
        }

        PostResponseDTO updatedPost = request.putWithResponseBody("/api/communication/courses/" + courseId + "/messages/" + postToUpdate.getId(), toUpdatePostingDTO(postToUpdate),
                PostResponseDTO.class, HttpStatus.OK);

        assertThat(updatedPost.id()).isEqualTo(postToUpdate.getId());
        assertThat(updatedPost.content()).isEqualTo(postToUpdate.getContent());

        // both conversation participants should be notified about the update
        verify(websocketMessagingService, timeout(2000).times(2)).sendMessage(aCanonicalPostBroadcastTopic(),
                (Object) argThat(argument -> argument instanceof PostBroadcastDTO postBroadcastDTO && idOf(postBroadcastDTO.post()).equals(idOf(updatedPost))));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void testEditConversationPost_forbidden() throws Exception {
        // conversation post of tutor1 must not be editable by tutor2
        Post conversationPostToUpdate = existingConversationMessages.getFirst();
        conversationPostToUpdate.setContent("Tutor attempts to change some other user's conversation post");

        PostResponseDTO notUpdatedPost = request.putWithResponseBody("/api/communication/courses/" + courseId + "/messages/" + conversationPostToUpdate.getId(),
                toUpdatePostingDTO(conversationPostToUpdate), PostResponseDTO.class, HttpStatus.FORBIDDEN);

        assertThat(notUpdatedPost).isNull();

        // conversation participants should not be notified
        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1")
    void testDeleteConversationPost() throws Exception {
        // conversation post of tutor1 must be deletable by them
        Post conversationPostToDelete = existingConversationMessages.getFirst();
        SavedPost savedPost = savedPostRepository
                .save(new SavedPost(userTestRepository.getUser(), conversationPostToDelete.getId(), PostingType.POST, SavedPostStatus.IN_PROGRESS, null));

        request.delete("/api/communication/courses/" + courseId + "/messages/" + conversationPostToDelete.getId(), HttpStatus.OK);

        assertThat(conversationMessageRepository.findById(conversationPostToDelete.getId())).isEmpty();
        assertThat(savedPostRepository.existsById(savedPost.getId())).isFalse();
        // both conversation participants should be notified
        verify(websocketMessagingService, timeout(2000).times(2)).sendMessage(aCanonicalPostBroadcastTopic(),
                (Object) argThat(argument -> argument instanceof PostBroadcastDTO postBroadcastDTO && idOf(postBroadcastDTO.post()).equals(idOf(conversationPostToDelete))));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor2", roles = "USER")
    void testDeleteConversationPost_forbidden() throws Exception {
        // conversation post of user must not be deletable by tutors
        Post conversationPostToDelete = existingConversationMessages.getFirst();
        request.delete("/api/communication/courses/" + courseId + "/messages/" + conversationPostToDelete.getId(), HttpStatus.FORBIDDEN);

        assertThat(conversationMessageRepository.findById(conversationPostToDelete.getId())).isPresent();
        // conversation participants should not be notified
        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testIncreaseUnreadMessageCountAfterMessageSend() throws Exception {
        var student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        var student2 = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();

        Post postToSave = createPostWithOneToOneChat(TEST_PREFIX);
        PostResponseDTO createdPost = createPostAndAwaitAsyncCode(postToSave);

        await().untilAsserted(() -> {
            SecurityUtils.setAuthorizationObject();
            // student1 (author) should have 0 unread messages, student2 (conversation participant) should have 1 unread message
            assertThat(getUnreadMessagesCount(createdPost.conversation().id(), student1)).isZero();
            assertThat(getUnreadMessagesCount(createdPost.conversation().id(), student2)).isEqualTo(1);
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDecreaseUnreadMessageCountAfterMessageRead() throws Exception {
        var student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        var student2 = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();

        Post postToSave1 = createPostWithOneToOneChat(TEST_PREFIX);
        CreatePostDTO postDTOToSave1 = new CreatePostDTO(postToSave1.getContent(), "", false, new CreatePostConversationDTO(postToSave1.getConversation().getId()));
        PostResponseDTO createdPost1 = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave1, PostResponseDTO.class,
                HttpStatus.CREATED);

        assertThat(getUnreadMessagesCount(createdPost1.conversation().id(), student2)).isEqualTo(1);

        userUtilService.changeUser(TEST_PREFIX + "student2");
        // we read the messages by "getting" them from the server as student
        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", createdPost1.conversation().id().toString());
        params.add("pagingEnabled", "true");
        params.add("size", String.valueOf(MAX_POSTS_PER_PAGE));
        queryInterceptor.startQueryCount();
        Set<PostResponseDTO> returnedPosts = request.getSet("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        assertThat(queryInterceptor.getStatements())
                .noneMatch(sql -> sql.matches("select [^(]* from conversation_participant .*") || sql.startsWith("select count(") && sql.contains(" from post "));
        // One viewer lookup by login. Rendering author roles uses a separate projection by author id.
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from jhi_user ") && sql.contains(".login=?")).hasSize(1);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from user_course_role ") && !sql.contains(" from jhi_user "));
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.startsWith("update conversation_participant ")).hasSize(1);
        assertThat(returnedPosts).hasSize(1);

        assertThat(getUnreadMessagesCount(createdPost1.conversation().id(), student2)).isZero();
        assertThat(getUnreadMessagesCount(createdPost1.conversation().id(), student1)).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void messageIsNotVisibleBeforeUnreadCounterIsPersisted() throws Exception {
        Post post = createPostWithOneToOneChat(TEST_PREFIX);
        var inspectedSave = new AtomicBoolean();
        var visibleBeforeIncrement = new AtomicBoolean();
        var repositoryProxy = (Advised) conversationMessageRepository;
        var observer = new DefaultPointcutAdvisor((MethodInterceptor) invocation -> {
            Object result = invocation.proceed();
            if (invocation.getMethod().getName().equals("save") && result instanceof Post saved && saved.getConversation().getId().equals(post.getConversation().getId())) {
                // A separate connection must not see the posting before its unread increment can commit.
                visibleBeforeIncrement.set(CompletableFuture.supplyAsync(() -> conversationMessageRepository.existsById(saved.getId())).get(10, TimeUnit.SECONDS));
                inspectedSave.set(true);
            }
            return result;
        });
        repositoryProxy.addAdvisor(0, observer);
        PostResponseDTO created;
        try {
            created = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages",
                    new CreatePostDTO(post.getContent(), "", false, new CreatePostConversationDTO(post.getConversation().getId())), PostResponseDTO.class, HttpStatus.CREATED);
        }
        finally {
            repositoryProxy.removeAdvisor(observer);
        }

        assertThat(inspectedSave).isTrue();
        assertThat(visibleBeforeIncrement).as("a message and its unread counter must become visible together").isFalse();
        var recipient = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        assertThat(getUnreadMessagesCount(created.conversation().id(), recipient)).isEqualTo(1);
        conversationParticipantRepository.updateLastRead(recipient.getId(), created.conversation().id(), ZonedDateTime.now());
        assertThat(getUnreadMessagesCount(created.conversation().id(), recipient)).isZero();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUnreadCountIsAlreadyIncrementedWhenMessageCreationReturns() throws Exception {
        var student2 = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();

        Post postToSave = createPostWithOneToOneChat(TEST_PREFIX);
        CreatePostDTO postDTOToSave = new CreatePostDTO(postToSave.getContent(), "", false, new CreatePostConversationDTO(postToSave.getConversation().getId()));
        PostResponseDTO createdPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave, PostResponseDTO.class,
                HttpStatus.CREATED);

        // No await: the increment has to be done by the time the request returns. While it ran on the @Async
        // notification path it could still be pending here, and a recipient reading the conversation in that window
        // had their reset overwritten by the late increment, leaving an unread message they had already seen.
        assertThat(getUnreadMessagesCount(createdPost.conversation().id(), student2)).isEqualTo(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDecreaseUnreadMessageCountWhenDeletingMessage() throws Exception {
        final var student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        final var student2 = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();

        Post postToSave1 = createPostWithOneToOneChat(TEST_PREFIX);
        CreatePostDTO postToSaveDTO1 = new CreatePostDTO(postToSave1.getContent(), "", false, new CreatePostConversationDTO(postToSave1.getConversation().getId()));

        PostResponseDTO createdPost1 = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postToSaveDTO1, PostResponseDTO.class,
                HttpStatus.CREATED);
        final long oneToOneChat1Id = createdPost1.conversation().id();
        // student 1 adds a message, so the unread count for student 2 should be 1
        await().untilAsserted(() -> {
            SecurityUtils.setAuthorizationObject();
            assertThat(getUnreadMessagesCount(oneToOneChat1Id, student1)).isZero();
            assertThat(getUnreadMessagesCount(oneToOneChat1Id, student2)).isEqualTo(1);
        });

        request.delete("/api/communication/courses/" + courseId + "/messages/" + createdPost1.id(), HttpStatus.OK);
        // After deleting the message in the chat, the unread count in the chat should become 0
        await().untilAsserted(() -> {
            SecurityUtils.setAuthorizationObject();
            assertThat(getUnreadMessagesCount(oneToOneChat1Id, student2)).isZero();
            assertThat(getUnreadMessagesCount(oneToOneChat1Id, student1)).isZero();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testMarkMessageAsUnread() throws Exception {
        var student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        var student2 = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();

        Post postToSave1 = createPostWithOneToOneChat(TEST_PREFIX);
        CreatePostDTO postDTOToSave1 = new CreatePostDTO(postToSave1.getContent(), "", false, new CreatePostConversationDTO(postToSave1.getConversation().getId()));
        PostResponseDTO createdPost1 = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave1, PostResponseDTO.class,
                HttpStatus.CREATED);

        // Create a second message in the same conversation to validate that marking one as unread increments the unread count
        Post postToSave2 = createPostWithOneToOneChat(TEST_PREFIX);
        CreatePostDTO postDTOToSave2 = new CreatePostDTO(postToSave2.getContent(), "", false, new CreatePostConversationDTO(postToSave1.getConversation().getId()));
        PostResponseDTO createdPost2 = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave2, PostResponseDTO.class,
                HttpStatus.CREATED);

        userUtilService.changeUser(TEST_PREFIX + "student2");
        // we read the messages by "getting" them from the server as student
        String conversationId = createdPost1.conversation().id().toString();
        String messageId = createdPost1.id().toString();

        // Wait for both post-creation @Async increments to settle: count must reach 2 before we proceed.
        // Establish a nonzero count before verifying the read reset. Both writes complete before their HTTP responses.
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            SecurityUtils.setAuthorizationObject();
            assertThat(getUnreadMessagesCount(createdPost1.conversation().id(), student2)).isEqualTo(2);
        });

        // establish baseline: mark conversation as read and verify unread count is 0
        request.patch("/api/communication/courses/" + courseId + "/conversations/" + conversationId + "/mark-as-read", null, HttpStatus.OK);
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            SecurityUtils.setAuthorizationObject();
            assertThat(getUnreadMessagesCount(createdPost1.conversation().id(), student2)).isZero();
        });

        request.patch("/api/communication/courses/" + courseId + "/conversations/" + conversationId + "/messages/" + messageId + "/mark-as-unread", null, HttpStatus.OK);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            SecurityUtils.setAuthorizationObject();
            assertThat(getUnreadMessagesCount(createdPost1.conversation().id(), student2)).isEqualTo(2);
            assertThat(getUnreadMessagesCount(createdPost1.conversation().id(), student1)).isZero();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testMarkMessageAsUnreadNonMemberForbidden() throws Exception {
        Post postToSave = createPostWithOneToOneChat(TEST_PREFIX);
        CreatePostDTO postDTOToSave = new CreatePostDTO(postToSave.getContent(), "", false, new CreatePostConversationDTO(postToSave.getConversation().getId()));
        PostResponseDTO createdPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave, PostResponseDTO.class,
                HttpStatus.CREATED);

        String conversationId = createdPost.conversation().id().toString();
        String messageId = createdPost.id().toString();

        userUtilService.changeUser(TEST_PREFIX + "student3");
        // student3 is not a participant in this conversation, should get 403 Forbidden
        request.patch("/api/communication/courses/" + courseId + "/conversations/" + conversationId + "/messages/" + messageId + "/mark-as-unread", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testMarkMessageAsUnreadInvalidMessageIdNotFound() throws Exception {
        Post postToSave = createPostWithOneToOneChat(TEST_PREFIX);
        CreatePostDTO postDTOToSave = new CreatePostDTO(postToSave.getContent(), "", false, new CreatePostConversationDTO(postToSave.getConversation().getId()));
        PostResponseDTO createdPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave, PostResponseDTO.class,
                HttpStatus.CREATED);

        String conversationId = createdPost.conversation().id().toString();
        long invalidMessageId = 99999L; // Non-existent message ID

        // Attempt to mark a non-existent message as unread, should get 404 Not Found
        request.patch("/api/communication/courses/" + courseId + "/conversations/" + conversationId + "/messages/" + invalidMessageId + "/mark-as-unread", null,
                HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testMarkMessageAsUnreadMessageNotBelongingToConversationNotFound() throws Exception {
        // Create message in first conversation
        Post postToSave1 = createPostWithOneToOneChat(TEST_PREFIX);
        CreatePostDTO postDTOToSave1 = new CreatePostDTO(postToSave1.getContent(), "", false, new CreatePostConversationDTO(postToSave1.getConversation().getId()));
        PostResponseDTO createdPost1 = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave1, PostResponseDTO.class,
                HttpStatus.CREATED);

        // Create message in a different conversation
        Post postToSave2 = createPostWithOneToOneChat(TEST_PREFIX);
        CreatePostDTO postDTOToSave2 = new CreatePostDTO(postToSave2.getContent(), "", false, new CreatePostConversationDTO(postToSave2.getConversation().getId()));
        PostResponseDTO createdPost2 = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave2, PostResponseDTO.class,
                HttpStatus.CREATED);

        String conversationId1 = createdPost1.conversation().id().toString();
        String messageId2 = createdPost2.id().toString();

        // Try to mark a message from a different conversation as unread, should get 404 Not Found
        request.patch("/api/communication/courses/" + courseId + "/conversations/" + conversationId1 + "/messages/" + messageId2 + "/mark-as-unread", null, HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testMarkOwnMessageAsUnreadBadRequest() throws Exception {
        Post postToSave = createPostWithOneToOneChat(TEST_PREFIX);
        postToSave.setAuthor(userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow());
        CreatePostDTO postDTOToSave = new CreatePostDTO(postToSave.getContent(), "", false, new CreatePostConversationDTO(postToSave.getConversation().getId()));
        PostResponseDTO createdPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave, PostResponseDTO.class,
                HttpStatus.CREATED);

        String conversationId = createdPost.conversation().id().toString();
        String messageId = createdPost.id().toString();

        // Author attempting to mark their own message as unread should get 400 Bad Request
        request.patch("/api/communication/courses/" + courseId + "/conversations/" + conversationId + "/messages/" + messageId + "/mark-as-unread", null, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetCourseWideMessagesWithPinnedOnly() throws Exception {
        Channel channel = conversationUtilService.createCourseWideChannel(course, "channel-for-pinned-test", false);
        ConversationParticipant instructorParticipant = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "instructor1");

        Post unpinnedPost = new Post();
        unpinnedPost.setAuthor(instructorParticipant.getUser());
        unpinnedPost.setConversation(channel);
        PostResponseDTO createdUnpinnedPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", toCreatePostDTO(unpinnedPost),
                PostResponseDTO.class, HttpStatus.CREATED);

        Post pinnedPost = new Post();
        pinnedPost.setAuthor(instructorParticipant.getUser());
        pinnedPost.setConversation(channel);
        PostResponseDTO createdPinnedPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", toCreatePostDTO(pinnedPost), PostResponseDTO.class,
                HttpStatus.CREATED);

        MultiValueMap<String, String> paramsPin = new LinkedMultiValueMap<>();
        paramsPin.add("displayPriority", DisplayPriority.PINNED.toString());
        PostResponseDTO updatedPinnedPost = request.putWithResponseBodyAndParams(
                "/api/communication/courses/" + courseId + "/messages/" + createdPinnedPost.id() + "/display-priority", null, PostResponseDTO.class, HttpStatus.OK, paramsPin);

        assertThat(updatedPinnedPost.displayPriority()).isEqualTo(DisplayPriority.PINNED);

        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("conversationIds", channel.getId().toString());
        params.add("filterToCourseWide", "true");
        params.add("pinnedOnly", "true");
        params.add("size", "10");

        List<PostResponseDTO> pinnedPosts = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);

        assertThat(pinnedPosts).hasSize(1);
        assertThat(pinnedPosts.getFirst().id()).isEqualTo(updatedPinnedPost.id());

        params.set("pinnedOnly", "false");
        List<PostResponseDTO> allPosts = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);

        assertThat(allPosts).hasSize(2);
        assertThat(allPosts).extracting(PostResponseDTO::id).containsExactlyInAnyOrder(createdPinnedPost.id(), createdUnpinnedPost.id());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student2", roles = "USER")
    void testGetCourseWideMessagesWithAuthorIds() throws Exception {
        var params = new LinkedMultiValueMap<String, String>();
        var courseWidePosts = existingConversationMessages.stream().filter(post -> post.getConversation() instanceof Channel channel && channel.getIsCourseWide()).toList();
        var courseWideChannelId = courseWidePosts.getFirst().getConversation().getId();
        var authorId = courseWidePosts.getFirst().getAuthor().getId();
        params.add("conversationIds", courseWideChannelId.toString());
        params.add("filterToCourseWide", "true");
        params.add("authorIds", authorId.toString());
        params.add("size", "50");

        List<PostResponseDTO> returnedPosts = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        // get amount of posts with that certain
        assertThat(returnedPosts).hasSize(existingCourseWideMessages.stream()
                .filter(post -> post.getConversation().getId().equals(courseWideChannelId) && post.getAuthor().getId().equals(authorId)).toList().size());
        assertThat(returnedPosts.size()).isLessThan(courseWidePosts.size());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetMessagesForPrivateConversationId_Forbidden() throws Exception {
        Post directPost = createPostWithOneToOneChat(TEST_PREFIX);
        var oneToOneChat = directPost.getConversation();

        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", oneToOneChat.getId().toString());
        params.add("size", "50");

        request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.FORBIDDEN, PostResponseDTO.class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldIncludeDirectMessagesWhenFindingMessages() throws Exception {
        Post directPost = createPostWithOneToOneChat(TEST_PREFIX);
        directPost.setContent("SearchTestDirect");
        request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", toCreatePostDTO(directPost), PostResponseDTO.class, HttpStatus.CREATED);

        // include the newly created conversation into all course-wide conversations
        long[] conversationIds = Stream.concat(existingCourseWideChannelIds.stream(), Stream.of(directPost.getConversation().getId())).mapToLong(Long::longValue).toArray();

        PostContextFilterDTO filter = new PostContextFilterDTO(course.getId(), null, conversationIds, null, "SearchTest", false, false, false, PostSortCriterion.CREATION_DATE,
                SortingOrder.DESCENDING);

        var student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        Page<Post> searchResults = conversationMessageRepository.findMessages(filter, Pageable.unpaged(), student1.getId(), false).map(row -> row.post());
        List<Post> resultPosts = searchResults.getContent();

        assertThat(resultPosts).extracting(Post::getContent).contains("SearchTestDirect");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldIncludeDirectMessagesWhenFindingMessagesUsingGetRequest() throws Exception {
        Post directPost = createPostWithOneToOneChat(TEST_PREFIX);
        directPost.setContent("SearchTestDirect");
        request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", toCreatePostDTO(directPost), PostResponseDTO.class, HttpStatus.CREATED);

        // include the newly created conversation into all conversations
        String conversationIds = Stream.concat(existingCourseWideChannelIds.stream(), Stream.of(directPost.getConversation().getId())).map(String::valueOf)
                .collect(Collectors.joining(","));

        var params = new LinkedMultiValueMap<String, String>();
        params.add("searchText", "SearchTest");
        params.add("conversationIds", conversationIds);

        List<PostResponseDTO> resultPosts = request.getList("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);

        assertThat(resultPosts).extracting(PostResponseDTO::content).contains("SearchTestDirect");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldIncludeNonCourseWideChannelsWhenFindingMessages() throws Exception {
        Channel nonCourseWideChannel = conversationUtilService.createPublicChannel(course, "group-chat-test");
        conversationUtilService.addParticipantToConversation(nonCourseWideChannel, TEST_PREFIX + "student1");
        conversationUtilService.addParticipantToConversation(nonCourseWideChannel, TEST_PREFIX + "student2");

        Post groupPost = new Post();
        groupPost.setAuthor(userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow());
        groupPost.setConversation(nonCourseWideChannel);
        groupPost.setContent("SearchTestGroup");
        request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", toCreatePostDTO(groupPost), PostResponseDTO.class, HttpStatus.CREATED);

        // include the newly created conversation into all course-wide conversations
        long[] conversationIds = Stream.concat(existingCourseWideChannelIds.stream(), Stream.of(nonCourseWideChannel.getId())).mapToLong(Long::longValue).toArray();

        PostContextFilterDTO filter = new PostContextFilterDTO(course.getId(), null, conversationIds, null, "SearchTest", false, false, false, PostSortCriterion.CREATION_DATE,
                SortingOrder.DESCENDING);

        var student1 = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        Page<Post> searchResults = conversationMessageRepository.findMessages(filter, Pageable.unpaged(), student1.getId(), false).map(row -> row.post());
        List<Post> resultPosts = searchResults.getContent();

        assertThat(resultPosts).extracting(Post::getContent).contains("SearchTestGroup");
    }

    @ParameterizedTest
    @MethodSource("searchQueryAndAuthorProvider")
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testWhetherShouldIncludeBasePostWhenSearchingMessagesByContentAndAuthor(String searchQuery, String authorLogin, boolean shouldBeIncluded) throws Exception {
        // Create base post by student1 with content "base"
        Post basePostEntity = createPostWithOneToOneChat(TEST_PREFIX);
        basePostEntity.setContent("base");
        PostResponseDTO basePost = createPostAndAwaitAsyncCode(basePostEntity);
        // propagate the persisted id back to the entity so subsequent answer-post creation can resolve the parent
        basePostEntity.setId(basePost.id());

        // Add an answer from student2 with content "answer" to the base post
        userUtilService.changeUser(TEST_PREFIX + "student2");
        AnswerPost answer = new AnswerPost();
        answer.setContent("answer");
        answer.setPost(basePostEntity);
        createAnswerPostAndAwaitAsyncCode(answer);

        // Use PostContextFilterDTO and conversationMessageRepository.findMessages
        long conversationId = basePost.conversation().id();
        long authorId = userTestRepository.findOneByLogin(authorLogin).orElseThrow().getId();
        PostContextFilterDTO filter = new PostContextFilterDTO(courseId, null, new long[] { conversationId }, new long[] { authorId }, searchQuery, false, false, false,
                PostSortCriterion.CREATION_DATE, SortingOrder.DESCENDING);
        Page<Post> returnedPage = conversationMessageRepository.findMessages(filter, Pageable.unpaged(), 0L /* Not used here */, false).map(row -> row.post());
        List<Post> returnedPosts = returnedPage.getContent();

        if (shouldBeIncluded) {
            assertThat(returnedPosts).isNotEmpty();
            assertThat(returnedPosts).extracting(Post::getContent).contains("base");
        }
        else {
            assertThat(returnedPosts).isEmpty();
        }
    }

    private static Stream<Arguments> searchQueryAndAuthorProvider() {
        String baseAuthor = TEST_PREFIX + "student1";
        String answerAuthor = TEST_PREFIX + "student2";

        return Stream.of(Arguments.of("base", baseAuthor, true), Arguments.of("answer", answerAuthor, true), Arguments.of("base", answerAuthor, false),
                Arguments.of("answer", baseAuthor, false));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldSendCourseNotificationForNewPostWhenFeatureIsEnabled() throws Exception {
        var channel = createChannelWithTwoStudents();
        Post postToSave = new Post();
        postToSave.setAuthor(userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow());
        postToSave.setConversation(channel);
        postToSave.setContent("Test content for notification");

        request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", toCreatePostDTO(postToSave), PostResponseDTO.class, HttpStatus.CREATED);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            List<CourseNotification> notifications = courseNotificationRepository.findAll();
            assertThat(notifications).filteredOn(notification -> notification.getCourse().getId().equals(courseId)).filteredOn(notification -> notification.getType() == 1)
                    .isNotEmpty();
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotifyTheStudentsOfADirectMessageOrGroupChat(boolean groupChat) throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        User member = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        Conversation conversation = groupChat ? conversationUtilService.createGroupChat(course, author, member)
                : conversationUtilService.createOneToOneChat(course, author, member);
        Post postToSave = new Post();
        postToSave.setAuthor(author);
        postToSave.setConversation(conversation);
        postToSave.setContent("Test content for the members of the conversation");

        var createdPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", toCreatePostDTO(postToSave), PostResponseDTO.class,
                HttpStatus.CREATED);

        // the other member receives the notification, neither the author nor anybody outside the conversation does
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            Set<Long> notificationIds = courseNotificationParameterRepository.findAll().stream()
                    .filter(parameter -> "postId".equals(parameter.getKey()) && String.valueOf(createdPost.id()).equals(parameter.getValue()))
                    .map(parameter -> parameter.getCourseNotification().getId()).collect(Collectors.toSet());
            List<CourseNotification> newPostNotifications = courseNotificationRepository.findAllById(notificationIds).stream().filter(notification -> notification.getType() == 1)
                    .toList();
            assertThat(newPostNotifications).hasSize(1);
            assertThat(userCourseNotificationStatusRepository.findAllByCourseNotificationId(newPostNotifications.getFirst().getId())).extracting(status -> status.getUser().getId())
                    .containsExactly(member.getId());
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldSendMentionNotificationForNewPostWhenFeatureIsEnabled() throws Exception {
        User mentionedUser = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();

        var channel = createChannelWithTwoStudents();
        Post postToSave = new Post();
        postToSave.setAuthor(userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow());
        postToSave.setConversation(channel);
        postToSave.setContent("[user]" + mentionedUser.getName() + "(" + mentionedUser.getLogin() + ")[/user] Check this out!");

        CreatePostDTO postDTOToSave = new CreatePostDTO(postToSave.getContent(), postToSave.getTitle(), postToSave.getHasForwardedMessages(),
                new CreatePostConversationDTO(postToSave.getConversation().getId()));

        request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave, PostResponseDTO.class, HttpStatus.CREATED);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            List<CourseNotification> notifications = courseNotificationRepository.findAll();
            assertThat(notifications).filteredOn(notification -> notification.getCourse().getId().equals(courseId)).filteredOn(notification -> notification.getType() == 3)
                    .isNotEmpty();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotifyEveryUnmutedGroupChatMemberExceptTheAuthorForAtAll() throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        User member = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        User mutedMember = userTestRepository.findOneByLogin(TEST_PREFIX + "student3").orElseThrow();
        User hiddenMember = userTestRepository.findOneByLogin(TEST_PREFIX + "student4").orElseThrow();
        User tutor = userTestRepository.findOneByLogin(TEST_PREFIX + "tutor1").orElseThrow();
        Conversation groupChat = conversationUtilService.createGroupChat(course, author, member, mutedMember, hiddenMember, tutor);
        updateParticipant(groupChat, mutedMember, participant -> participant.setIsMuted(true));
        updateParticipant(groupChat, hiddenMember, participant -> participant.setIsHidden(true));

        queryInterceptor.startQueryCount();
        var createdPost = postMessage(groupChat, "@all the exercise sheet is online");
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from jhi_user ") && sql.endsWith(".id=?"));
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from conversation ")).hasSizeLessThanOrEqualTo(2);

        // the content is stored as typed, the token is not expanded into [user] tags
        assertThat(createdPost.content()).isEqualTo("@all the exercise sheet is online");
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(notificationRecipientIds(3, "postId", createdPost.id())).containsExactlyInAnyOrder(member.getId(), tutor.getId());
            // the mention replaces the new post notification
            assertThat(notificationRecipientIds(1, "postId", createdPost.id())).isEmpty();
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotTreatAtAllAsAMentionOutsideOfGroupChats(boolean oneToOneChat) throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        User member = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        Conversation conversation = oneToOneChat ? conversationUtilService.createOneToOneChat(course, author, member) : createChannelWithTwoStudents();

        var createdPost = postMessage(conversation, "@all please have a look");

        // the member gets the regular notification, the token stays plain text
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(notificationRecipientIds(1, "postId", createdPost.id())).containsExactly(member.getId()));
        awaitAsyncWork();
        assertThat(notificationRecipientIds(3, "postId", createdPost.id())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldSendOnlyOneMentionNotificationWhenAtAllAndAUserMentionOverlap() throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        User mentionedMember = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        User otherMember = userTestRepository.findOneByLogin(TEST_PREFIX + "student3").orElseThrow();
        Conversation groupChat = conversationUtilService.createGroupChat(course, author, mentionedMember, otherMember);

        var createdPost = postMessage(groupChat, "[user]" + mentionedMember.getName() + "(" + mentionedMember.getLogin() + ")[/user] and @ALL, please read this");

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(notificationRecipientIds(3, "postId", createdPost.id())).containsExactlyInAnyOrder(mentionedMember.getId(), otherMember.getId());
            assertThat(notificationRecipientIds(1, "postId", createdPost.id())).isEmpty();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "> @all meeting at 5\n\nI will be there", "Use `@all` to ping everybody", "```\n@all\n```\nThe syntax", "https://example.org/@all",
            "<code>@all</code>", "<blockquote>@all</blockquote>", "<pre>@all</pre>", "> quoted text\n@all please read", "- ~~~\n  @all\n  ~~~", "www.example.org/?q=(@all)",
            "[details](https://host/?q=(@all))" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotTreatAtAllInQuotesCodeOrUrlsAsAMention(String content) throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        User member = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        Conversation groupChat = conversationUtilService.createGroupChat(course, author, member);

        var createdPost = postMessage(groupChat, content);

        // the member gets the regular notification, the quoted token does not ping the group again
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(notificationRecipientIds(1, "postId", createdPost.id())).containsExactly(member.getId()));
        awaitAsyncWork();
        assertThat(notificationRecipientIds(3, "postId", createdPost.id())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "<p>@all please read</p>", "<div>\n<p>@all please read</p>\n</div>", "see www.example.org @all" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldTreatAtAllAsAMentionWhenItIsDisplayedAsNormalTextInHtmlOrNextToAnUrl(String content) throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        User member = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        Conversation groupChat = conversationUtilService.createGroupChat(course, author, member);

        var createdPost = postMessage(groupChat, content);

        // the paragraph is displayed as normal text, so the group is pinged and the mention replaces the new post notification
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(notificationRecipientIds(3, "postId", createdPost.id())).containsExactly(member.getId());
            assertThat(notificationRecipientIds(1, "postId", createdPost.id())).isEmpty();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotNotifyAnyoneWhenEditingAMessageToIncludeAtAll() throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        User member = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        Conversation groupChat = conversationUtilService.createGroupChat(course, author, member);
        var createdPost = postMessage(groupChat, "Hello everybody");
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(notificationRecipientIds(1, "postId", createdPost.id())).containsExactly(member.getId()));

        var updatedPost = request.putWithResponseBody("/api/communication/courses/" + courseId + "/messages/" + createdPost.id(),
                new UpdatePostingDTO(createdPost.id(), "@all Hello everybody", null, false), PostResponseDTO.class, HttpStatus.OK);

        // the edit is applied, but unlike the creation of a message it notifies nobody
        assertThat(updatedPost.content()).isEqualTo("@all Hello everybody");
        awaitAsyncWork();
        assertThat(notificationRecipientIds(3, "postId", createdPost.id())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotifyAMutedMemberWhoIsMentionedByNameOnceWhenTheMessageAlsoPingsAtAll() throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        User mutedMentionedMember = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        User member = userTestRepository.findOneByLogin(TEST_PREFIX + "student3").orElseThrow();
        User hiddenMember = userTestRepository.findOneByLogin(TEST_PREFIX + "student4").orElseThrow();
        Conversation groupChat = conversationUtilService.createGroupChat(course, author, mutedMentionedMember, member, hiddenMember);
        updateParticipant(groupChat, mutedMentionedMember, participant -> participant.setIsMuted(true));
        updateParticipant(groupChat, hiddenMember, participant -> participant.setIsHidden(true));

        var createdPost = postMessage(groupChat, "[user]" + mutedMentionedMember.getName() + "(" + mutedMentionedMember.getLogin() + ")[/user] and @all, please read this");

        // a mention by name reaches the member although they muted the group chat, the token only adds the members who want to be notified, and nobody is notified twice
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(notificationRecipientIds(3, "postId", createdPost.id())).containsExactlyInAnyOrder(mutedMentionedMember.getId(), member.getId());
            assertThat(notificationRecipientIds(1, "postId", createdPost.id())).isEmpty();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotNotifyACourseMemberOutsideOfTheGroupChatWhoIsMentionedByNameTogetherWithAtAll() throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        User member = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        User tutor = userTestRepository.findOneByLogin(TEST_PREFIX + "tutor1").orElseThrow();
        User outsider = userTestRepository.findOneByLogin(TEST_PREFIX + "student4").orElseThrow();
        Conversation groupChat = conversationUtilService.createGroupChat(course, author, member, tutor);

        var createdPost = postMessage(groupChat, "@all [user]" + outsider.getName() + "(" + outsider.getLogin() + ")[/user] is no member of this chat");

        // the group chat is not shown to the mentioned course member, so the mention does not leak it, while the members are pinged
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            assertThat(notificationRecipientIds(3, "postId", createdPost.id())).containsExactlyInAnyOrder(member.getId(), tutor.getId());
            assertThat(notificationRecipientIds(1, "postId", createdPost.id())).isEmpty();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldDescribeTheMessageInTheMentionNotificationOfAtAll() throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        User member = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        User tutor = userTestRepository.findOneByLogin(TEST_PREFIX + "tutor1").orElseThrow();
        Conversation groupChat = nameGroupChat(conversationUtilService.createGroupChat(course, author, member, tutor), "Exercise sheet team");

        var createdPost = postMessage(groupChat, "@all the exercise sheet is online");

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(notificationRecipientIds(3, "postId", createdPost.id())).hasSize(2));
        // one notification is shared by all recipients, it tells them who pinged them, where and with which message
        var parameters = notificationParameters(3, "postId", createdPost.id());
        assertThat(parameters).containsEntry("postMarkdownContent", "@all the exercise sheet is online").containsEntry("postId", String.valueOf(createdPost.id()))
                .containsEntry("postAuthorName", author.getName()).containsEntry("replyAuthorName", author.getName()).containsEntry("replyAuthorId", String.valueOf(author.getId()))
                .containsEntry("channelId", String.valueOf(groupChat.getId())).containsEntry("channelName", "Exercise sheet team").doesNotContainKey("replyId");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotNotifyAnyoneForAtAllIfNobodyElseInTheGroupChatWantsToBeNotified() throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        User author = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        User mutedMember = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        User hiddenMember = userTestRepository.findOneByLogin(TEST_PREFIX + "student3").orElseThrow();
        Conversation groupChat = conversationUtilService.createGroupChat(course, author, mutedMember, hiddenMember);
        updateParticipant(groupChat, mutedMember, participant -> participant.setIsMuted(true));
        updateParticipant(groupChat, hiddenMember, participant -> participant.setIsHidden(true));

        var postWithoutRecipients = postMessage(groupChat, "@all is anybody there?");

        // the message is created, nobody is left to ping
        assertThat(postWithoutRecipients.content()).isEqualTo("@all is anybody there?");
        // The notifications are created asynchronously after the request returned and read the muted and hidden state of the members when they run, so the members keep their
        // state for the whole test. That notifications are sent to unmuted members is checked by shouldNotifyEveryUnmutedGroupChatMemberExceptTheAuthorForAtAll.
        // The mention notification is created even if nobody is left to ping and only after the new post notification is complete. Waiting for it proves that the task
        // is running, so the empty results below are not read before it started.
        await().atMost(Duration.ofSeconds(5)).until(() -> !notificationIds(3, "postId", postWithoutRecipients.id()).isEmpty());
        assertThat(notificationRecipientIds(1, "postId", postWithoutRecipients.id())).isEmpty();
        // Only the recipients of the mention notification are still written by the task, right after it created the notification.
        awaitAsyncWork();
        assertThat(notificationRecipientIds(3, "postId", postWithoutRecipients.id())).isEmpty();
    }

    private Conversation nameGroupChat(Conversation groupChat, String name) {
        ((GroupChat) groupChat).setName(name);
        return conversationRepository.save(groupChat);
    }

    private Map<String, String> notificationParameters(int type, String parameterKey, Long parameterValue) {
        Set<Long> notificationIds = courseNotificationParameterRepository.findAll().stream()
                .filter(parameter -> parameterKey.equals(parameter.getKey()) && String.valueOf(parameterValue).equals(parameter.getValue()))
                .map(parameter -> parameter.getCourseNotification().getId()).collect(Collectors.toSet());
        Set<Long> notificationIdsOfType = courseNotificationRepository.findAllById(notificationIds).stream().filter(notification -> notification.getType() == type)
                .map(CourseNotification::getId).collect(Collectors.toSet());
        assertThat(notificationIdsOfType).hasSize(1);
        return courseNotificationParameterRepository.findAll().stream().filter(parameter -> notificationIdsOfType.contains(parameter.getCourseNotification().getId()))
                .collect(Collectors.toMap(parameter -> parameter.getKey(), parameter -> parameter.getValue()));
    }

    private PostResponseDTO postMessage(Conversation conversation, String content) throws Exception {
        Post postToSave = new Post();
        postToSave.setConversation(conversation);
        postToSave.setContent(content);
        return request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", toCreatePostDTO(postToSave), PostResponseDTO.class, HttpStatus.CREATED);
    }

    private void updateParticipant(Conversation conversation, User user, Consumer<ConversationParticipant> update) {
        ConversationParticipant participant = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(conversation.getId(), user.getId())
                .orElseThrow();
        update.accept(participant);
        conversationParticipantRepository.save(participant);
    }

    /**
     * Collects the ids of the users that received a course notification of the given type which carries the given parameter.
     * An id appears once per received notification, so a duplicate notification for one user shows up as a repeated id.
     */
    private List<Long> notificationRecipientIds(int type, String parameterKey, Long parameterValue) {
        return notificationIds(type, parameterKey, parameterValue).stream()
                .flatMap(notificationId -> userCourseNotificationStatusRepository.findAllByCourseNotificationId(notificationId).stream()).map(status -> status.getUser().getId())
                .toList();
    }

    /**
     * Collects the ids of the course notifications of the given type which carry the given parameter, whether or not somebody received them.
     */
    private List<Long> notificationIds(int type, String parameterKey, Long parameterValue) {
        Set<Long> notificationIds = courseNotificationParameterRepository.findAll().stream()
                .filter(parameter -> parameterKey.equals(parameter.getKey()) && String.valueOf(parameterValue).equals(parameter.getValue()))
                .map(parameter -> parameter.getCourseNotification().getId()).collect(Collectors.toSet());
        return courseNotificationRepository.findAllById(notificationIds).stream().filter(notification -> notification.getType() == type).map(CourseNotification::getId).toList();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldSendAnnouncementNotificationWhenFeatureIsEnabled() throws Exception {
        Channel channel = conversationUtilService.createAnnouncementChannel(course, "test-announcement");
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        ConversationParticipant author = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "instructor1");

        Post postToSave = new Post();
        postToSave.setAuthor(author.getUser());
        postToSave.setConversation(channel);
        postToSave.setContent("Important announcement!");

        CreatePostDTO postDTOToSave = new CreatePostDTO(postToSave.getContent(), postToSave.getTitle(), postToSave.getHasForwardedMessages(),
                new CreatePostConversationDTO(postToSave.getConversation().getId()));

        request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave, PostResponseDTO.class, HttpStatus.CREATED);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            List<CourseNotification> notifications = courseNotificationRepository.findAll();
            assertThat(notifications).filteredOn(notification -> notification.getCourse().getId().equals(courseId)).filteredOn(notification -> notification.getType() == 4)
                    .isNotEmpty();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldNotSendAnAnnouncementEmailToATestUserThatNeverConfiguredIt() throws Exception {
        var regularMember = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow();
        var testUserMember = userTestRepository.findOneByLogin(TEST_PREFIX + "student2").orElseThrow();
        // The recipients of an announcement are rebuilt from a projection of the members, which has to keep the flag.
        testUserMember.setTestUser(true);
        userTestRepository.save(testUserMember);
        try {
            Channel channel = conversationUtilService.createAnnouncementChannel(course, "test-announcement-email");
            conversationUtilService.addParticipantToConversation(channel, regularMember.getLogin());
            conversationUtilService.addParticipantToConversation(channel, testUserMember.getLogin());
            ConversationParticipant author = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "instructor1");

            Post postToSave = new Post();
            postToSave.setAuthor(author.getUser());
            postToSave.setConversation(channel);
            postToSave.setContent("Important announcement for the e-mail test!");
            CreatePostDTO postDTOToSave = new CreatePostDTO(postToSave.getContent(), postToSave.getTitle(), postToSave.getHasForwardedMessages(),
                    new CreatePostConversationDTO(channel.getId()));

            request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave, PostResponseDTO.class, HttpStatus.CREATED);

            // The regular member is the control: the announcement e-mail is sent, so the absence of the other one means something.
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(recipientsOfSentMails()).contains(regularMember.getEmail()));
            awaitAsyncWork();
            assertThat(recipientsOfSentMails()).doesNotContain(testUserMember.getEmail());
        }
        finally {
            testUserMember.setTestUser(false);
            userTestRepository.save(testUserMember);
        }
    }

    /**
     * The addresses that every mail handed to the mail sender so far was sent to.
     */
    private List<String> recipientsOfSentMails() throws Exception {
        ArgumentCaptor<MimeMessage> messages = ArgumentCaptor.forClass(MimeMessage.class);
        verify(javaMailSender, atLeast(0)).send(messages.capture());
        List<String> recipients = new ArrayList<>();
        for (MimeMessage message : messages.getAllValues()) {
            for (var address : message.getAllRecipients()) {
                recipients.add(address.toString());
            }
        }
        return recipients;
    }

    private Channel createChannelWithTwoStudents() {
        Course course = courseRepository.findByIdElseThrow(courseId);
        Channel channel = conversationUtilService.createPublicChannel(course, "test");
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student2");
        return channel;
    }

    private long getUnreadMessagesCount(Conversation conversation, User user) {
        return getUnreadMessagesCount(conversation.getId(), user);
    }

    /**
     * Long-id overload of {@link #getUnreadMessagesCount(Conversation, User)} so test sites that have only the
     * {@link de.tum.cit.aet.artemis.communication.dto.ConversationRefDTO} from a {@code PostResponseDTO} can
     * still query unread-message counts without re-resolving the conversation entity.
     */
    private long getUnreadMessagesCount(Long conversationId, User user) {
        return oneToOneChatRepository.findByIdWithConversationParticipantsAndUsers(conversationId).orElseThrow().getConversationParticipants().stream()
                .filter(conversationParticipant -> Objects.equals(conversationParticipant.getUser().getId(), user.getId())).findFirst().orElseThrow().getUnreadMessagesCount();
    }

    private Post createPostWithOneToOneChat(String userPrefix) {
        var student1 = userTestRepository.findOneByLogin(userPrefix + "student1").orElseThrow();
        var student2 = userTestRepository.findOneByLogin(userPrefix + "student2").orElseThrow();
        var chat = new OneToOneChat();
        chat.setCourse(course);
        chat.setCreator(student1);
        chat.setCreationDate(ZonedDateTime.now());
        chat.setLastMessageDate(ZonedDateTime.now());
        chat = oneToOneChatRepository.save(chat);
        var participant1 = new ConversationParticipant();
        participant1.setConversation(chat);
        participant1.setUser(student1);
        participant1.setUnreadMessagesCount(0L);
        participant1.setLastRead(ZonedDateTime.now().minusYears(2));
        conversationParticipantRepository.save(participant1);
        var participant2 = new ConversationParticipant();
        participant2.setConversation(chat);
        participant2.setUser(student2);
        participant2.setUnreadMessagesCount(0L);
        participant2.setLastRead(ZonedDateTime.now().minusYears(2));
        conversationParticipantRepository.save(participant2);
        chat = oneToOneChatRepository.findByIdWithConversationParticipantsAndUsers(chat.getId()).orElseThrow();
        Post post = new Post();
        post.setAuthor(student1);
        post.setDisplayPriority(DisplayPriority.NONE);
        post.setConversation(chat);
        return post;
    }

    private void checkCreatedMessagePost(Post expectedMessagePost, PostResponseDTO createdMessagePost) {
        assertThat(createdMessagePost).isNotNull();
        assertThat(createdMessagePost.id()).isNotNull();
        assertThat(createdMessagePost.content()).isEqualTo(expectedMessagePost.getContent());
        assertThat(createdMessagePost.creationDate()).isNotNull();
        // @JsonInclude(NON_EMPTY) on PostResponseDTO strips empty collections from the wire payload,
        // so the reactions and answers fields come back as null when there are none.
        assertThat(createdMessagePost.reactions()).isNullOrEmpty();
        assertThat(createdMessagePost.answers()).isNullOrEmpty();
    }

    protected static List<Arguments> userMentionProvider() {
        return userMentionProvider(TEST_PREFIX + "student1", TEST_PREFIX + "student2");
    }

    /**
     * Calls the POST /messages endpoint to create a new message
     *
     * @param postToSave post to save in the database
     * @return saved post
     */
    private PostResponseDTO createPostAndAwaitAsyncCode(Post postToSave) throws Exception {
        var postDTOToSave = new CreatePostDTO(postToSave.getContent(), postToSave.getTitle(), postToSave.getHasForwardedMessages(),
                new CreatePostConversationDTO(postToSave.getConversation().getId()));
        return request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave, PostResponseDTO.class, HttpStatus.CREATED);
    }

    /**
     * Calls the POST /answer-messages endpoint to create a new answer post
     *
     * @param answerPostToSave answer post to save in the database
     * @return saved answer post
     */
    private AnswerPostResponseDTO createAnswerPostAndAwaitAsyncCode(AnswerPost answerPostToSave) throws Exception {
        return request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages", toCreateAnswerPostDTO(answerPostToSave), AnswerPostResponseDTO.class,
                HttpStatus.CREATED);
    }

    private static List<CourseInformationSharingConfiguration> courseInformationSharingConfigurationProvider() {
        return List.of(CourseInformationSharingConfiguration.COMMUNICATION_ONLY, CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
    }

    /**
     * Helper for mock-verification predicates that compare the cycle-free PostBroadcastDTO payload
     * sent over STOMP against either a {@link de.tum.cit.aet.artemis.communication.domain.Post}
     * entity, an {@link de.tum.cit.aet.artemis.communication.domain.AnswerPost} entity, or a
     * {@link de.tum.cit.aet.artemis.communication.dto.PostResponseDTO}. Both shapes carry the
     * post id; this helper extracts it regardless of which side the test is comparing.
     *
     * @param postLike either a Post entity, an AnswerPost entity, or a PostResponseDTO
     * @return the id, or {@code null} for unknown shapes
     */
    private static Long idOf(Object postLike) {
        return switch (postLike) {
            case Post post -> post.getId();
            // The broadcast carries the *parent* post, so for an AnswerPost input we compare against its parent's id.
            case AnswerPost answerPost -> answerPost.getPost() == null ? null : answerPost.getPost().getId();
            case PostResponseDTO dto -> dto.id();
            case null, default -> null;
        };
    }

    private CreatePostDTO toCreatePostDTO(Post post) {
        return new CreatePostDTO(post.getContent(), post.getTitle(), false, new CreatePostConversationDTO(post.getConversation().getId()));
    }

    // GET messages-source-posts (forwarded-message source previews must not leak posts the caller cannot access)

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetSourcePostsByIds_courseWideChannel_returnsPost() throws Exception {
        Channel courseWideChannel = conversationUtilService.createCourseWideChannel(course, "source-cw");
        Post accessiblePost = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", courseWideChannel);

        var params = new LinkedMultiValueMap<String, String>();
        params.add("postIds", accessiblePost.getId().toString());

        List<PostResponseDTO> posts = request.getList("/api/communication/courses/" + courseId + "/messages-source-posts", HttpStatus.OK, PostResponseDTO.class, params);
        assertThat(posts).hasSize(1);
        assertThat(posts.getFirst().id()).isEqualTo(accessiblePost.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetSourcePostsByIds_notParticipantOfNonCourseWideChannel_isForbidden() throws Exception {
        Channel nonCourseWideChannel = conversationUtilService.createPublicChannel(course, "source-non-cw");
        conversationUtilService.addParticipantToConversation(nonCourseWideChannel, TEST_PREFIX + "student2");
        Post hiddenPost = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", nonCourseWideChannel);

        var params = new LinkedMultiValueMap<String, String>();
        params.add("postIds", hiddenPost.getId().toString());

        // student1 is not a participant of the non-course-wide channel, so they must not be able to read the post by its id
        request.getList("/api/communication/courses/" + courseId + "/messages-source-posts", HttpStatus.FORBIDDEN, PostResponseDTO.class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetSourcePostsByIds_mixedAccessibleAndInaccessible_isForbidden() throws Exception {
        Channel courseWideChannel = conversationUtilService.createCourseWideChannel(course, "source-cw-mixed");
        Post accessiblePost = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", courseWideChannel);
        Channel nonCourseWideChannel = conversationUtilService.createPublicChannel(course, "source-non-cw-mixed");
        conversationUtilService.addParticipantToConversation(nonCourseWideChannel, TEST_PREFIX + "student2");
        Post hiddenPost = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", nonCourseWideChannel);

        var params = new LinkedMultiValueMap<String, String>();
        params.add("postIds", accessiblePost.getId() + "," + hiddenPost.getId());

        // one inaccessible id must reject the whole request
        request.getList("/api/communication/courses/" + courseId + "/messages-source-posts", HttpStatus.FORBIDDEN, PostResponseDTO.class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetSourcePostsByIds_duplicateAccessibleIds_returnsPost() throws Exception {
        Channel courseWideChannel = conversationUtilService.createCourseWideChannel(course, "source-cw-dup");
        Post accessiblePost = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", courseWideChannel);

        var params = new LinkedMultiValueMap<String, String>();
        // duplicate ids must not trigger a false forbidden via the COUNT(DISTINCT) access check
        params.add("postIds", accessiblePost.getId() + "," + accessiblePost.getId());

        List<PostResponseDTO> posts = request.getList("/api/communication/courses/" + courseId + "/messages-source-posts", HttpStatus.OK, PostResponseDTO.class, params);
        assertThat(posts).hasSize(1);
    }

    // F-003: the path courseId is authoritative; a conversation belonging to another course must be rejected

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateMessage_conversationInDifferentCourse_isBadRequest() throws Exception {
        Course otherCourse = courseUtilService.createEnrolledCourseWithMessagingEnabled(TEST_PREFIX);
        Channel channelInOtherCourse = conversationUtilService.createCourseWideChannel(otherCourse, "f003-create");

        CreatePostDTO postDTOToSave = new CreatePostDTO("cross-course injection", "", false, new CreatePostConversationDTO(channelInOtherCourse.getId()));

        // posting via this course's path while targeting a conversation of otherCourse must be rejected
        PostResponseDTO notCreated = request.postWithResponseBody("/api/communication/courses/" + courseId + "/messages", postDTOToSave, PostResponseDTO.class,
                HttpStatus.BAD_REQUEST);
        assertThat(notCreated).isNull();
        // the rejected request must not have left a side effect: no course-wide auto-join into the other course's channel
        User student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        assertThat(conversationParticipantRepository.existsByConversationIdAndUserId(channelInOtherCourse.getId(), student1.getId())).isFalse();

        // sanity check: the same message via the conversation's actual course path succeeds
        PostResponseDTO created = request.postWithResponseBody("/api/communication/courses/" + otherCourse.getId() + "/messages", postDTOToSave, PostResponseDTO.class,
                HttpStatus.CREATED);
        assertThat(created).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateMessage_conversationInDifferentCourse_isBadRequest() throws Exception {
        Course otherCourse = courseUtilService.createEnrolledCourseWithMessagingEnabled(TEST_PREFIX);
        Channel channelInOtherCourse = conversationUtilService.createCourseWideChannel(otherCourse, "f003-update");
        Post post = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student1", channelInOtherCourse);

        UpdatePostingDTO updateDTO = new UpdatePostingDTO(post.getId(), "updated content", post.getTitle(), false);
        PostResponseDTO notUpdated = request.putWithResponseBody("/api/communication/courses/" + courseId + "/messages/" + post.getId(), updateDTO, PostResponseDTO.class,
                HttpStatus.BAD_REQUEST);
        assertThat(notUpdated).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDeleteMessage_conversationInDifferentCourse_isBadRequest() throws Exception {
        Course otherCourse = courseUtilService.createEnrolledCourseWithMessagingEnabled(TEST_PREFIX);
        Channel channelInOtherCourse = conversationUtilService.createCourseWideChannel(otherCourse, "f003-delete");
        Post post = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student1", channelInOtherCourse);

        request.delete("/api/communication/courses/" + courseId + "/messages/" + post.getId(), HttpStatus.BAD_REQUEST);
        assertThat(conversationMessageRepository.findById(post.getId())).isPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testChangeDisplayPriority_conversationInDifferentCourse_isBadRequest() throws Exception {
        Course otherCourse = courseUtilService.createEnrolledCourseWithMessagingEnabled(TEST_PREFIX);
        Channel channelInOtherCourse = conversationUtilService.createCourseWideChannel(otherCourse, "f003-pin");
        Post post = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student1", channelInOtherCourse);

        MultiValueMap<String, String> params = new LinkedMultiValueMap<>();
        params.add("displayPriority", DisplayPriority.PINNED.toString());
        PostResponseDTO notUpdated = request.putWithResponseBodyAndParams("/api/communication/courses/" + courseId + "/messages/" + post.getId() + "/display-priority", null,
                PostResponseDTO.class, HttpStatus.BAD_REQUEST, params);
        assertThat(notUpdated).isNull();
    }

    private UpdatePostingDTO toUpdatePostingDTO(Post post) {
        return new UpdatePostingDTO(post.getId(), post.getContent(), post.getTitle(), false);
    }

    private CreateAnswerPostDTO toCreateAnswerPostDTO(AnswerPost answerPost) {
        return new CreateAnswerPostDTO(answerPost.getContent(), new ParentPostDTO(answerPost.getPost().getId()));
    }

    /**
     * Matches the two destinations a post broadcast legitimately uses: the per-user conversation topic for a private
     * conversation, and the course-wide communication topic for a course-wide channel. Which of the two applies depends
     * on the conversation under test, and some helpers here cover both, so this matcher accepts either shape but
     * nothing else - in particular neither the retired legacy mirror topic nor an unrelated destination, both
     * of which a bare {@code anyString()} would have accepted.
     *
     * @return a Mockito matcher for a canonical post broadcast destination
     */
    private static Object postInChannel(long channelId) {
        return argThat(payload -> payload instanceof PostBroadcastDTO dto && dto.post().conversation() != null && dto.post().conversation().id() == channelId);
    }

    private static WebsocketDestination aCanonicalPostBroadcastTopic() {
        return topicMatching("/topic/user/\\d+/notifications/conversations|/topic/communication/courses/\\d+");
    }

}
