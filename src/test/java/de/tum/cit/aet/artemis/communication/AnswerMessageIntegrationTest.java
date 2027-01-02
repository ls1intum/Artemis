package de.tum.cit.aet.artemis.communication;

import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.topic;
import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.topicMatching;
import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.userTopic;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.domain.ConversationParticipant;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.domain.SavedPost;
import de.tum.cit.aet.artemis.communication.domain.SavedPostStatus;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation;
import de.tum.cit.aet.artemis.communication.domain.conversation.GroupChat;
import de.tum.cit.aet.artemis.communication.dto.AnswerMessageDTO;
import de.tum.cit.aet.artemis.communication.dto.AnswerPostResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.CommunicationCrudAction;
import de.tum.cit.aet.artemis.communication.dto.ConversationWebsocketDTO;
import de.tum.cit.aet.artemis.communication.dto.CreateAnswerPostDTO;
import de.tum.cit.aet.artemis.communication.dto.ParentPostDTO;
import de.tum.cit.aet.artemis.communication.dto.PostBroadcastDTO;
import de.tum.cit.aet.artemis.communication.dto.PostResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.PostingDTO;
import de.tum.cit.aet.artemis.communication.dto.UpdatePostingDTO;
import de.tum.cit.aet.artemis.communication.dto.VerifyAnswerMessageDTO;
import de.tum.cit.aet.artemis.communication.repository.AnswerPostRepository;
import de.tum.cit.aet.artemis.communication.repository.ConversationMessageRepository;
import de.tum.cit.aet.artemis.communication.service.AnswerMessageService;
import de.tum.cit.aet.artemis.communication.test_repository.ConversationParticipantTestRepository;
import de.tum.cit.aet.artemis.communication.test_repository.ConversationTestRepository;
import de.tum.cit.aet.artemis.communication.test_repository.SavedPostTestRepository;
import de.tum.cit.aet.artemis.communication.util.ConversationUtilService;
import de.tum.cit.aet.artemis.core.security.websocket.WebsocketDestination;
import de.tum.cit.aet.artemis.core.security.websocket.WebsocketUserDestination;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.notification.domain.CourseNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.NewAnswerNotification;
import de.tum.cit.aet.artemis.notification.service.CourseNotificationService;
import de.tum.cit.aet.artemis.notification.test_repository.CourseNotificationParameterTestRepository;
import de.tum.cit.aet.artemis.notification.test_repository.CourseNotificationTestRepository;
import de.tum.cit.aet.artemis.notification.test_repository.UserCourseNotificationStatusTestRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class AnswerMessageIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "answermessageint";

    @Autowired
    private AnswerPostRepository answerPostRepository;

    @Autowired
    private ConversationUtilService conversationUtilService;

    @Autowired
    private ConversationMessageRepository conversationMessageRepository;

    @Autowired
    private SavedPostTestRepository savedPostRepository;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private CourseNotificationTestRepository courseNotificationRepository;

    @Autowired
    private CourseNotificationParameterTestRepository courseNotificationParameterRepository;

    @Autowired
    private UserCourseNotificationStatusTestRepository userCourseNotificationStatusRepository;

    @Autowired
    private ConversationParticipantTestRepository conversationParticipantRepository;

    @Autowired
    private ConversationTestRepository conversationRepository;

    @Autowired
    private ApplicationContext applicationContext;

    private List<Post> existingConversationPostsWithAnswers;

    private List<Post> existingPostsWithAnswersCourseWide;

    private List<Post> existingCourseWideMessages;

    private List<Long> existingCourseWideChannelIds;

    private Long courseId;

    private User student1;

    @BeforeEach
    void initTestCase() {

        userUtilService.addUsers(TEST_PREFIX, 4, 4, 4, 1);
        student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");

        // initialize test setup and get all existing posts with answers (four posts, one in each context, are initialized with one answer each): 4 answers in total (with author
        // student1)
        List<Post> existingPostsAndConversationPosts = conversationUtilService.createPostsWithAnswerPostsWithinCourse(courseUtilService.createEnrolledCourse(TEST_PREFIX),
                TEST_PREFIX);

        List<Post> existingPostsAndConversationPostsWithAnswers = existingPostsAndConversationPosts.stream()
                .filter(coursePost -> coursePost.getAnswers() != null && !coursePost.getAnswers().isEmpty()).toList();

        existingConversationPostsWithAnswers = existingPostsAndConversationPostsWithAnswers.stream().filter(post -> post.getConversation() != null).toList();

        existingCourseWideMessages = existingPostsAndConversationPosts.stream().filter(post -> post.getConversation() instanceof Channel channel && channel.getIsCourseWide())
                .toList();

        // filters course wide channels
        existingCourseWideChannelIds = existingPostsAndConversationPosts.stream().filter(post -> post.getConversation() instanceof Channel channel && channel.getIsCourseWide())
                .map(post -> post.getConversation().getId()).distinct().toList();

        // get all existing posts with answers in exercise context
        List<Post> existingPostsWithAnswersInExercise = existingConversationPostsWithAnswers.stream()
                .filter(coursePost -> coursePost.getConversation() instanceof Channel channel && channel.getExercise() != null).toList();

        // get all existing posts with answers in lecture context
        existingPostsWithAnswersCourseWide = existingConversationPostsWithAnswers.stream()
                .filter(coursePost -> coursePost.getConversation() instanceof Channel channel && channel.getIsCourseWide()).toList();

        Course course = ((Channel) existingPostsWithAnswersInExercise.getFirst().getConversation()).getExercise().getCourseViaExerciseGroupOrCourseMember();
        courseUtilService.enableMessagingForCourse(course);
        courseId = course.getId();
    }

    // CREATE

    @ParameterizedTest
    @MethodSource("courseInformationSharingConfigurationProvider")
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testCreateConversationAnswerPost(CourseInformationSharingConfiguration courseInformationSharingConfiguration) throws Exception {
        var persistedCourse = courseRepository.findByIdElseThrow(courseId);
        persistedCourse.setCourseInformationSharingConfiguration(courseInformationSharingConfiguration);
        persistedCourse = courseRepository.saveAndFlush(persistedCourse);
        assertThat(persistedCourse.getCourseInformationSharingConfiguration()).isEqualTo(courseInformationSharingConfiguration);

        AnswerPost answerPostToSave = createAnswerPost(existingConversationPostsWithAnswers.get(2));
        CreateAnswerPostDTO answerPostDTOToSave = new CreateAnswerPostDTO(answerPostToSave.getContent(), new ParentPostDTO(answerPostToSave.getPost().getId()));

        var countBefore = answerPostRepository.count();

        queryInterceptor.startQueryCount();
        AnswerPostResponseDTO createdAnswerPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages", answerPostDTOToSave,
                AnswerPostResponseDTO.class, HttpStatus.CREATED);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from conversation ") && sql.contains(".id=?")).hasSizeLessThanOrEqualTo(1);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from saved_post ")).hasSize(1);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from post ") && sql.contains(" join answer_post "));
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.matches("select [^. ]+\\.id from jhi_user .*"));
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from answer_post ")).hasSize(1);
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from user_course_role ") && sql.startsWith("select exists("));
        conversationUtilService.assertSensitiveInformationHidden(createdAnswerPost);
        // should not be automatically post resolving
        assertThat(createdAnswerPost.resolvesPost()).isFalse();
        checkCreatedAnswerPost(answerPostToSave, createdAnswerPost);
        assertThat(answerPostRepository.count()).isEqualTo(countBefore + 1);

        // both conversation participants should be notified
        verify(websocketMessagingService, timeout(2000).times(2)).sendMessage(aCanonicalPostBroadcastTopic(), (Object) argThat(
                argument -> argument instanceof PostBroadcastDTO postBroadcastDTO && idOf(postBroadcastDTO.post()).equals(idOf(existingConversationPostsWithAnswers.get(2)))));
    }

    /**
     * A group chat of student1, student2, student3 and tutor1 with a message of student1 that student2 already replied to.
     */
    private Post createThreadInGroupChat() {
        Course course = courseRepository.findByIdElseThrow(courseId);
        var groupChat = conversationUtilService.createGroupChat(course, userUtilService.getUserByLogin(TEST_PREFIX + "student1"),
                userUtilService.getUserByLogin(TEST_PREFIX + "student2"), userUtilService.getUserByLogin(TEST_PREFIX + "student3"),
                userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        Post post = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student1", groupChat);
        conversationUtilService.addThreadReplyWithReactionForUserToPost(TEST_PREFIX + "student2", post);
        return post;
    }

    private long unreadMessagesCountOf(Post post, String loginWithoutPrefix) {
        var user = userUtilService.getUserByLogin(TEST_PREFIX + loginWithoutPrefix);
        return conversationParticipantRepository.findConversationParticipantByConversationIdAndUserIdElseThrow(post.getConversation().getId(), user.getId())
                .getUnreadMessagesCount();
    }

    private void replyAs(Post post) throws Exception {
        var replyDTO = new CreateAnswerPostDTO("A new reply", new ParentPostDTO(post.getId()));
        request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages", replyDTO, AnswerPostResponseDTO.class, HttpStatus.CREATED);
    }

    private void verifyNewMessageEventSentTo(Post post, String loginWithoutPrefix) {
        var receiver = userUtilService.getUserByLogin(TEST_PREFIX + loginWithoutPrefix);
        var topic = "/topic/communication/courses/" + courseId + "/conversations/user/" + receiver.getId();
        verify(websocketMessagingService, timeout(5000)).sendMessageToUser(eq(TEST_PREFIX + loginWithoutPrefix), userTopic(topic),
                argThat(argument -> argument instanceof ConversationWebsocketDTO dto && dto.action() == CommunicationCrudAction.NEW_MESSAGE
                        && dto.conversation().getId().equals(post.getConversation().getId())));
    }

    private void verifyNoNewMessageEventSentTo(String loginWithoutPrefix) {
        verify(websocketMessagingService, never()).sendMessageToUser(eq(TEST_PREFIX + loginWithoutPrefix), any(WebsocketUserDestination.class),
                argThat(argument -> argument instanceof ConversationWebsocketDTO dto && dto.action() == CommunicationCrudAction.NEW_MESSAGE));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testCreateAnswerRaisesUnreadCountOfThreadParticipantsOnly() throws Exception {
        Post post = createThreadInGroupChat();

        replyAs(post);

        // the author of the message and the user who replied before are told about the reply
        assertThat(unreadMessagesCountOf(post, "student1")).isEqualTo(1);
        assertThat(unreadMessagesCountOf(post, "student2")).isEqualTo(1);
        // a member who is not part of the thread and the user who wrote the reply are not
        assertThat(unreadMessagesCountOf(post, "student3")).isZero();
        assertThat(unreadMessagesCountOf(post, "tutor1")).isZero();

        verifyNewMessageEventSentTo(post, "student1");
        verifyNewMessageEventSentTo(post, "student2");
        verifyNoNewMessageEventSentTo("student3");
        verifyNoNewMessageEventSentTo("tutor1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void readingReplyDuringNotificationDeliveryDoesNotRestoreUnreadCount() throws Exception {
        Post post = createThreadInGroupChat();
        long answersBefore = answerPostRepository.count();
        var readDuringDelivery = new AtomicBoolean();
        // Create a local service with real dependencies, replacing only its notification delivery collaborator.
        // No stubbing is installed on the shared Spring context.
        var service = applicationContext.getAutowireCapableBeanFactory().createBean(AnswerMessageService.class);
        var notificationDelivery = mock(CourseNotificationService.class);
        ReflectionTestUtils.setField(service, "courseNotificationService", notificationDelivery);
        doAnswer(invocation -> {
            if (invocation.getArgument(0) instanceof NewAnswerNotification) {
                // The notification can open the thread while the creating request is still running.
                // The reply is already committed and visible to that reader.
                assertThat(answerPostRepository.count()).isEqualTo(answersBefore + 1);
                conversationParticipantRepository.updateLastRead(student1.getId(), post.getConversation().getId(), ZonedDateTime.now());
                readDuringDelivery.set(true);
            }
            return null;
        }).when(notificationDelivery).sendCourseNotification(any(), any());

        service.createAnswerMessage(courseId, new CreateAnswerPostDTO("A new reply", new ParentPostDTO(post.getId())));

        assertThat(readDuringDelivery).isTrue();
        assertThat(unreadMessagesCountOf(post, "student1")).as("a reply already read during delivery must stay read").isZero();
        assertThat(unreadMessagesCountOf(post, "student2")).as("another thread participant has not read the reply").isEqualTo(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testCreateAnswerDoesNotRaiseUnreadCountOfMutedParticipant() throws Exception {
        Post post = createThreadInGroupChat();
        var student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var mutedParticipant = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserIdElseThrow(post.getConversation().getId(), student1.getId());
        mutedParticipant.setIsMuted(true);
        conversationParticipantRepository.save(mutedParticipant);

        replyAs(post);

        assertThat(unreadMessagesCountOf(post, "student1")).isZero();
        assertThat(unreadMessagesCountOf(post, "student2")).isEqualTo(1);
        verifyNewMessageEventSentTo(post, "student2");
        verifyNoNewMessageEventSentTo("student1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateAnswerInGeneralCourseWideChannel() throws Exception {
        testCreateChannelAnswer((Channel) existingConversationPostsWithAnswers.get(3).getConversation(), 1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateAnswerInLectureChannel() throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        Lecture lecture = lectureUtilService.createLecture(course);
        Channel channel = lectureUtilService.addLectureChannel(lecture);
        testCreateChannelAnswer(channel, 1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateAnswerInExerciseChannel() throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        ZonedDateTime now = ZonedDateTime.now();
        Exercise exercise = textExerciseUtilService.createIndividualTextExercise(course, now.minusDays(1), now.plusDays(1), now.plusDays(2));
        Channel channel = conversationUtilService.addChannelToExercise(exercise);
        testCreateChannelAnswer(channel, 1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateAnswerInExamChannel() throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        Exam exam = examUtilService.addExam(course);
        Channel channel = examUtilService.addExamChannel(exam, "exam channel");
        testCreateChannelAnswer(channel, 1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateAnswerInPublicChannel() throws Exception {
        var channel = createChannelWithTwoStudents();
        testCreateChannelAnswer(channel, 2);
    }

    private Channel createChannelWithTwoStudents() {
        Course course = courseRepository.findByIdElseThrow(courseId);
        Channel channel = conversationUtilService.createPublicChannel(course, "test");
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student2");
        return channel;
    }

    private void testCreateChannelAnswer(Channel channel, int wantedNumberOfWSMessages) throws Exception {
        Post message = existingConversationPostsWithAnswers.getFirst();
        message.setConversation(channel);
        Post savedMessage = conversationMessageRepository.save(message);

        AnswerPost answerPostToSave = createAnswerPost(savedMessage);
        CreateAnswerPostDTO answerPostDTOToSave = new CreateAnswerPostDTO(answerPostToSave.getContent(), new ParentPostDTO(answerPostToSave.getPost().getId()));

        var countBefore = answerPostRepository.count();

        // avoid sending too much information to the server (otherwise deserialization might not work for a nested object due to a strange test error)
        var conversation = savedMessage.getConversation();
        if (conversation instanceof Channel theChannel) {
            theChannel.setExam(null);
        }
        AnswerPostResponseDTO createdAnswerPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages", answerPostDTOToSave,
                AnswerPostResponseDTO.class, HttpStatus.CREATED);
        conversationUtilService.assertSensitiveInformationHidden(createdAnswerPost);
        // should not be automatically post resolving
        assertThat(createdAnswerPost.resolvesPost()).isFalse();
        checkCreatedAnswerPost(answerPostToSave, createdAnswerPost);
        assertThat(answerPostRepository.count()).isEqualTo(countBefore + 1);

        // conversation participants should be notified
        verify(websocketMessagingService, timeout(2000).times(wantedNumberOfWSMessages)).sendMessage(aCanonicalPostBroadcastTopic(),
                (Object) argThat(argument -> argument instanceof PostBroadcastDTO postBroadcastDTO && idOf(postBroadcastDTO.post()).equals(idOf(savedMessage))));

    }

    @ParameterizedTest
    @MethodSource("userMentionProvider")
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testCreateConversationAnswerPostWithUserMention(String userMention, boolean isUserMentionValid) throws Exception {
        AnswerPost answerPostToSave = createAnswerPost(existingConversationPostsWithAnswers.get(2));
        answerPostToSave.setContent(userMention);

        var countBefore = answerPostRepository.count();

        if (!isUserMentionValid) {
            request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages", toCreateAnswerPostDTO(answerPostToSave), AnswerPostResponseDTO.class,
                    HttpStatus.BAD_REQUEST);
            verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
            return;
        }

        AnswerPostResponseDTO createdAnswerPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages",
                toCreateAnswerPostDTO(answerPostToSave), AnswerPostResponseDTO.class, HttpStatus.CREATED);
        conversationUtilService.assertSensitiveInformationHidden(createdAnswerPost);
        // should not be automatically post resolving
        assertThat(createdAnswerPost.resolvesPost()).isFalse();
        checkCreatedAnswerPost(answerPostToSave, createdAnswerPost);
        assertThat(answerPostRepository.count()).isEqualTo(countBefore + 1);

        // both conversation participants should be notified
        verify(websocketMessagingService, timeout(2000).times(2)).sendMessage(aCanonicalPostBroadcastTopic(), (Object) argThat(
                argument -> argument instanceof PostBroadcastDTO postBroadcastDTO && idOf(postBroadcastDTO.post()).equals(idOf(existingConversationPostsWithAnswers.get(2)))));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testCreateConversationAnswerPostWithUserMentionOfUserNotInConversation() throws Exception {
        AnswerPost answerPostToSave = createAnswerPost(existingConversationPostsWithAnswers.getFirst());
        User mentionedUser = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        answerPostToSave.setContent("[user]" + mentionedUser.getName() + "(" + mentionedUser.getLogin() + ")[/user]");

        CreateAnswerPostDTO answerPostDTOToSave = new CreateAnswerPostDTO(answerPostToSave.getContent(), new ParentPostDTO(answerPostToSave.getPost().getId()));

        var countBefore = answerPostRepository.count();

        AnswerPostResponseDTO createdAnswerPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages", answerPostDTOToSave,
                AnswerPostResponseDTO.class, HttpStatus.CREATED);
        conversationUtilService.assertSensitiveInformationHidden(createdAnswerPost);
        // should not be automatically post resolving
        assertThat(createdAnswerPost.resolvesPost()).isFalse();
        checkCreatedAnswerPost(answerPostToSave, createdAnswerPost);
        assertThat(answerPostRepository.count()).isEqualTo(countBefore + 1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testMessagingNotAllowedIfDisabledSetting() throws Exception {
        var persistedCourse = courseRepository.findByIdElseThrow(courseId);
        persistedCourse.setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.DISABLED);
        persistedCourse = courseRepository.saveAndFlush(persistedCourse);
        assertThat(persistedCourse.getCourseInformationSharingConfiguration()).isEqualTo(CourseInformationSharingConfiguration.DISABLED);

        var countBefore = answerPostRepository.count();
        AnswerPost postToSave = createAnswerPost(existingConversationPostsWithAnswers.getFirst());
        CreateAnswerPostDTO answerPostDTOToSave = new CreateAnswerPostDTO(postToSave.getContent(), new ParentPostDTO(postToSave.getPost().getId()));

        AnswerPostResponseDTO notCreatedAnswerPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages", answerPostDTOToSave,
                AnswerPostResponseDTO.class, HttpStatus.BAD_REQUEST);

        assertThat(notCreatedAnswerPost).isNull();
        assertThat(answerPostRepository.count()).isEqualTo(countBefore);

        // conversation participants should not be notified
        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));

        // active messaging again
        persistedCourse.setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
        courseRepository.saveAndFlush(persistedCourse);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void testCreateConversationAnswerPost_forbidden() throws Exception {
        // only participants of a conversation can create posts for it
        // attempt to save new answerPost under someone elses conversation
        AnswerPost answerPostToSave = createAnswerPost(existingConversationPostsWithAnswers.get(2));
        CreateAnswerPostDTO answerPostDTOToSave = new CreateAnswerPostDTO(answerPostToSave.getContent(), new ParentPostDTO(answerPostToSave.getPost().getId()));

        var countBefore = answerPostRepository.count();

        AnswerPostResponseDTO notCreatedAnswerPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages", answerPostDTOToSave,
                AnswerPostResponseDTO.class, HttpStatus.FORBIDDEN);

        assertThat(notCreatedAnswerPost).isNull();
        assertThat(answerPostRepository.count()).isEqualTo(countBefore);

        // conversation participants should not be notified
        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testCreateConversationAnswerPost_contentTooLong_badRequest() throws Exception {
        // content exceeding the 5000 character limit must be rejected by the DTO validation before persisting
        AnswerPost answerPostToSave = createAnswerPost(existingConversationPostsWithAnswers.get(2));
        answerPostToSave.setContent("a".repeat(5001));

        var countBefore = answerPostRepository.count();

        AnswerPostResponseDTO notCreatedAnswerPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages",
                toCreateAnswerPostDTO(answerPostToSave), AnswerPostResponseDTO.class, HttpStatus.BAD_REQUEST);

        assertThat(notCreatedAnswerPost).isNull();
        assertThat(answerPostRepository.count()).isEqualTo(countBefore);
        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testCreateConversationAnswerPost_contentAtMaxLength_created() throws Exception {
        // content of exactly 5000 characters is the boundary and must still be accepted
        AnswerPost answerPostToSave = createAnswerPost(existingConversationPostsWithAnswers.get(2));
        answerPostToSave.setContent("a".repeat(5000));

        var countBefore = answerPostRepository.count();

        AnswerPostResponseDTO createdAnswerPost = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages",
                toCreateAnswerPostDTO(answerPostToSave), AnswerPostResponseDTO.class, HttpStatus.CREATED);

        checkCreatedAnswerPost(answerPostToSave, createdAnswerPost);
        assertThat(answerPostRepository.count()).isEqualTo(countBefore + 1);
    }

    // UPDATE

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testEditConversationAnswerPost() throws Exception {
        // conversation answerPost of student1 must be editable by them
        AnswerPost conversationAnswerPostToUpdate = existingConversationPostsWithAnswers.get(2).getAnswers().iterator().next();
        conversationAnswerPostToUpdate.setContent("User changes one of their conversation answerPosts");

        AnswerPostResponseDTO updatedAnswerPost = request.putWithResponseBody(
                "/api/communication/courses/" + courseId + "/answer-messages/" + conversationAnswerPostToUpdate.getId(), toUpdatePostingDTO(conversationAnswerPostToUpdate),
                AnswerPostResponseDTO.class, HttpStatus.OK);

        assertThat(updatedAnswerPost.id()).isEqualTo(conversationAnswerPostToUpdate.getId());

        // both conversation participants should be notified
        verify(websocketMessagingService, timeout(2000).times(2)).sendMessage(aCanonicalPostBroadcastTopic(), (Object) argThat(
                argument -> argument instanceof PostBroadcastDTO postBroadcastDTO && idOf(postBroadcastDTO.post()).equals(idOf(conversationAnswerPostToUpdate.getPost()))));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testEditConversationAnswerPost_contentTooLong_badRequest() throws Exception {
        // editing an existing answer to exceed the 5000 character limit must be rejected and must not modify the stored content
        AnswerPost conversationAnswerPostToUpdate = existingConversationPostsWithAnswers.get(2).getAnswers().iterator().next();
        Long answerPostId = conversationAnswerPostToUpdate.getId();
        String tooLongContent = "a".repeat(5001);
        conversationAnswerPostToUpdate.setContent(tooLongContent);

        request.putWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages/" + answerPostId, toUpdatePostingDTO(conversationAnswerPostToUpdate),
                AnswerPostResponseDTO.class, HttpStatus.BAD_REQUEST);

        assertThat(answerPostRepository.findById(answerPostId).orElseThrow().getContent()).isNotEqualTo(tooLongContent);
        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testEditConversationAnswerPost_contentAtMaxLength_ok() throws Exception {
        // content of exactly 5000 characters is the boundary and must still be accepted and persisted
        AnswerPost conversationAnswerPostToUpdate = existingConversationPostsWithAnswers.get(2).getAnswers().iterator().next();
        Long answerPostId = conversationAnswerPostToUpdate.getId();
        String maxContent = "a".repeat(5000);
        conversationAnswerPostToUpdate.setContent(maxContent);

        AnswerPostResponseDTO updatedAnswerPost = request.putWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages/" + answerPostId,
                toUpdatePostingDTO(conversationAnswerPostToUpdate), AnswerPostResponseDTO.class, HttpStatus.OK);

        assertThat(updatedAnswerPost.id()).isEqualTo(answerPostId);
        assertThat(updatedAnswerPost.content()).isEqualTo(maxContent);
        assertThat(answerPostRepository.findById(answerPostId).orElseThrow().getContent()).isEqualTo(maxContent);
    }

    @ParameterizedTest
    @MethodSource("userMentionProvider")
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testEditConversationAnswerPostWithUserMention(String userMention, boolean isUserMentionValid) throws Exception {
        // conversation answerPost of student1 must be editable by them
        AnswerPost conversationAnswerPostToUpdate = existingConversationPostsWithAnswers.getFirst().getAnswers().iterator().next();
        conversationAnswerPostToUpdate.setContent("User changes one of their conversation answerPosts" + userMention);

        if (!isUserMentionValid) {
            request.putWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages/" + conversationAnswerPostToUpdate.getId(),
                    toUpdatePostingDTO(conversationAnswerPostToUpdate), AnswerPostResponseDTO.class, HttpStatus.BAD_REQUEST);
            verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
            return;
        }

        AnswerPostResponseDTO updatedAnswerPost = request.putWithResponseBody(
                "/api/communication/courses/" + courseId + "/answer-messages/" + conversationAnswerPostToUpdate.getId(), toUpdatePostingDTO(conversationAnswerPostToUpdate),
                AnswerPostResponseDTO.class, HttpStatus.OK);

        assertThat(updatedAnswerPost.id()).isEqualTo(conversationAnswerPostToUpdate.getId());

        // both conversation participants should be notified
        verify(websocketMessagingService, timeout(2000)).sendMessage(aCanonicalPostBroadcastTopic(), (Object) argThat(
                argument -> argument instanceof PostBroadcastDTO postBroadcastDTO && idOf(postBroadcastDTO.post()).equals(idOf(existingConversationPostsWithAnswers.getFirst()))));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor4", roles = "USER")
    void testMarkMessageAsResolved_asTutorOutsideTheConversation_forbidden() throws Exception {
        Post post = existingConversationPostsWithAnswers.stream()
                .filter(conversationPost -> !(conversationPost.getConversation() instanceof Channel channel && channel.getIsCourseWide())).findFirst().orElseThrow();
        AnswerPost answer = post.getAnswers().iterator().next();
        Conversation conversation = post.getConversation();
        assertThat(conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(conversation.getId(),
                userUtilService.getUserByLogin(TEST_PREFIX + "tutor4").getId())).as("the tutor takes no part in the conversation").isEmpty();

        request.putWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages/" + answer.getId(),
                new UpdatePostingDTO(answer.getId(), answer.getContent(), null, true), AnswerPostResponseDTO.class, HttpStatus.FORBIDDEN);

        assertThat(answerPostRepository.findByIdElseThrow(answer.getId()).doesResolvePost()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testMarkMessageAsResolved_asAuthor() throws Exception {
        // conversation post of student1 must be resolvable by them
        AnswerPost resolvingAnswerPost = existingConversationPostsWithAnswers.get(3).getAnswers().iterator().next();
        resolvingAnswerPost.setResolvesPost(true);

        AnswerPostResponseDTO updatedAnswerPost = request.putWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages/" + resolvingAnswerPost.getId(),
                toUpdatePostingDTO(resolvingAnswerPost), AnswerPostResponseDTO.class, HttpStatus.OK);

        assertThat(updatedAnswerPost.id()).isEqualTo(resolvingAnswerPost.getId());

        // confirm that the post is marked as resolved when it has a resolving answer
        // resolvingAnswerPost is the original entity (kept above), updatedAnswerPost is the response DTO. The parent post id
        // is the same on both sides; use the entity-side reference since the DTO drops the post back-reference.
        assertThat(conversationMessageRepository.findMessagePostByIdElseThrow(resolvingAnswerPost.getPost().getId()).isResolved()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testMarkMessageAsResolved_asAuthorOfOriginalMessage_keepsContentOfOtherUsersAnswer() throws Exception {
        AnswerPost otherUsersAnswer = answerOfStudent1sMessageWrittenByTutor1();

        request.putWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages/" + otherUsersAnswer.getId(),
                new UpdatePostingDTO(otherUsersAnswer.getId(), otherUsersAnswer.getContent(), null, true), AnswerPostResponseDTO.class, HttpStatus.OK);

        AnswerPost stored = answerPostRepository.findByIdElseThrow(otherUsersAnswer.getId());
        assertThat(stored.doesResolvePost()).isTrue();
        assertThat(stored.getContent()).isEqualTo(otherUsersAnswer.getContent());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testMarkMessageAsResolved_asAuthorOfOriginalMessage_cannotChangeContentOfOtherUsersAnswer() throws Exception {
        AnswerPost otherUsersAnswer = answerOfStudent1sMessageWrittenByTutor1();

        request.putWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages/" + otherUsersAnswer.getId(),
                new UpdatePostingDTO(otherUsersAnswer.getId(), "Content the author of the question wants the answer to say", null, true), AnswerPostResponseDTO.class,
                HttpStatus.FORBIDDEN);

        AnswerPost stored = answerPostRepository.findByIdElseThrow(otherUsersAnswer.getId());
        assertThat(stored.getContent()).isEqualTo(otherUsersAnswer.getContent());
        assertThat(stored.doesResolvePost()).isFalse();
        assertThat(stored.getUpdatedDate()).isNull();
    }

    /**
     * An answer by tutor1 to a message of student1, so that student1 may mark it as resolving but may not edit it.
     */
    private AnswerPost answerOfStudent1sMessageWrittenByTutor1() {
        AnswerPost answer = existingConversationPostsWithAnswers.get(3).getAnswers().iterator().next();
        assertThat(answer.getPost().getAuthor().getLogin()).isEqualTo(TEST_PREFIX + "student1");
        answer.setAuthor(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        answer.setResolvesPost(false);
        return answerPostRepository.save(answer);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseWideMessages_WithUnresolvedPosts() throws Exception {
        // filterToUnresolved set true; will fetch all unresolved posts of current course
        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", existingCourseWideChannelIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
        params.add("filterToUnresolved", "true");
        params.add("filterToCourseWide", "true");
        params.add("size", "50");

        Set<PostResponseDTO> returnedPosts = request.getSet("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        conversationUtilService.assertSensitiveInformationHidden(returnedPosts);
        // get posts of current user and compare
        Set<Post> unresolvedPosts = existingCourseWideMessages.stream()
                .filter(post -> post.getAnswers().stream().noneMatch(answerPost -> Boolean.TRUE.equals(answerPost.doesResolvePost()))).collect(Collectors.toSet());

        assertThat(returnedPosts).extracting(PostResponseDTO::id).containsExactlyInAnyOrderElementsOf(unresolvedPosts.stream().map(Post::getId).toList());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseWideMessages_WithOwnAndUnresolvedPosts() throws Exception {
        // authorIds containing the current user id & filterToUnresolved set true; will fetch all unresolved posts of current user
        var userId = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow().getId();
        var params = new LinkedMultiValueMap<String, String>();
        params.add("filterToUnresolved", "true");
        params.add("authorIds", String.valueOf(userId));
        params.add("filterToCourseWide", "true");
        params.add("conversationIds", existingCourseWideChannelIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
        params.add("size", "50");

        Set<PostResponseDTO> returnedPosts = request.getSet("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        conversationUtilService.assertSensitiveInformationHidden(returnedPosts);
        // get unresolved posts of current user and compare
        Set<Post> resolvedPosts = existingCourseWideMessages.stream().filter(post -> student1.getId().equals(post.getAuthor().getId())
                && (post.getAnswers().stream().noneMatch(answerPost -> Boolean.TRUE.equals(answerPost.doesResolvePost())))).collect(Collectors.toSet());

        assertThat(returnedPosts).extracting(PostResponseDTO::id).containsExactlyInAnyOrderElementsOf(resolvedPosts.stream().map(Post::getId).toList());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetCourseWideMessages_WithOwnAndUnresolvedPostsWithCourseWideContent() throws Exception {
        // authorIds containing the current user id & filterToUnresolved set true; will fetch all unresolved posts of current user
        var userId = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow().getId();
        var params = new LinkedMultiValueMap<String, String>();
        params.add("filterToUnresolved", "true");
        params.add("authorIds", String.valueOf(userId));
        params.add("filterToCourseWide", "true");
        params.add("conversationIds", existingCourseWideChannelIds.stream().map(String::valueOf).collect(Collectors.joining(",")));

        Set<PostResponseDTO> returnedPosts = request.getSet("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        conversationUtilService.assertSensitiveInformationHidden(returnedPosts);
        // get unresolved posts of current user and compare
        Set<Post> resolvedPosts = existingCourseWideMessages.stream().filter(
                post -> student1.getId().equals(post.getAuthor().getId()) && post.getAnswers().stream().noneMatch(answerPost -> Boolean.TRUE.equals(answerPost.doesResolvePost())))
                .collect(Collectors.toSet());

        assertThat(returnedPosts).extracting(PostResponseDTO::id).containsExactlyInAnyOrderElementsOf(resolvedPosts.stream().map(Post::getId).toList());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetAnsweredOrReactedPostsByUserForCourse() throws Exception {

        var params = new LinkedMultiValueMap<String, String>();
        params.add("filterToAnsweredOrReacted", "true");
        params.add("filterToCourseWide", "true");
        params.add("conversationIds", existingCourseWideChannelIds.stream().map(String::valueOf).collect(Collectors.joining(",")));

        Set<PostResponseDTO> returnedPosts = request.getSet("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        conversationUtilService.assertSensitiveInformationHidden(returnedPosts);
        Set<Post> filteredExistingCourseWideMessages = existingCourseWideMessages.stream()
                .filter(post -> post.getAnswers().stream().anyMatch(answerPost -> student1.getId().equals(answerPost.getAuthor().getId()))
                        || post.getReactions().stream().anyMatch(reaction -> student1.getId().equals(post.getAuthor().getId())))
                .collect(Collectors.toSet());

        assertThat(returnedPosts).extracting(PostResponseDTO::id).containsExactlyInAnyOrderElementsOf(filteredExistingCourseWideMessages.stream().map(Post::getId).toList());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetOwnAndAnsweredOrReactedPostsByUserForCourse() throws Exception {

        var userId = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow().getId();
        var params = new LinkedMultiValueMap<String, String>();
        params.add("filterToAnsweredOrReacted", "true");
        params.add("authorIds", String.valueOf(userId));
        params.add("filterToCourseWide", "true");
        params.add("conversationIds", existingCourseWideChannelIds.stream().map(String::valueOf).collect(Collectors.joining(",")));

        Set<PostResponseDTO> returnedPosts = request.getSet("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        conversationUtilService.assertSensitiveInformationHidden(returnedPosts);
        Set<Post> filteredExistingCourseWideMessages = existingCourseWideMessages.stream().filter(
                post -> student1.getId().equals(post.getAuthor().getId()) && (post.getAnswers().stream().anyMatch(answerPost -> student1.getId().equals(post.getAuthor().getId()))
                        || post.getReactions().stream().anyMatch(reaction -> student1.getId().equals(post.getAuthor().getId()))))
                .collect(Collectors.toSet());

        assertThat(returnedPosts).extracting(PostResponseDTO::id).containsExactlyInAnyOrderElementsOf(filteredExistingCourseWideMessages.stream().map(Post::getId).toList());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetUnresolvedAnsweredOrReactedPostsByUserForCourse() throws Exception {

        var params = new LinkedMultiValueMap<String, String>();
        params.add("filterToAnsweredOrReacted", "true");
        params.add("filterToUnresolved", "true");
        params.add("filterToCourseWide", "true");
        params.add("conversationIds", existingCourseWideChannelIds.stream().map(String::valueOf).collect(Collectors.joining(",")));

        Set<PostResponseDTO> returnedPosts = request.getSet("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        conversationUtilService.assertSensitiveInformationHidden(returnedPosts);
        Set<Post> filteredExistingCourseWideMessages = existingCourseWideMessages.stream()
                .filter(post -> post.getAnswers().stream().noneMatch(answerPost -> Boolean.TRUE.equals(answerPost.doesResolvePost()))
                        && (post.getAnswers().stream().anyMatch(answerPost -> student1.getId().equals(answerPost.getAuthor().getId()))
                                || post.getReactions().stream().anyMatch(reaction -> student1.getId().equals(reaction.getUser().getId()))))
                .collect(Collectors.toSet());

        assertThat(returnedPosts).extracting(PostResponseDTO::id).containsExactlyInAnyOrderElementsOf(filteredExistingCourseWideMessages.stream().map(Post::getId).toList());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetUnresolvedOwnAnsweredOrReactedPostsByUserForCourse() throws Exception {

        var userId = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow().getId();
        var params = new LinkedMultiValueMap<String, String>();
        params.add("authorIds", String.valueOf(userId));
        params.add("filterToUnresolved", "true");
        params.add("filterToAnsweredOrReacted", "true");
        params.add("filterToCourseWide", "true");
        params.add("conversationIds", existingCourseWideChannelIds.stream().map(String::valueOf).collect(Collectors.joining(",")));

        Set<PostResponseDTO> returnedPosts = request.getSet("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        conversationUtilService.assertSensitiveInformationHidden(returnedPosts);
        Set<Post> filteredExistingCourseWideMessages = existingCourseWideMessages.stream().filter(
                post -> student1.getId().equals(post.getAuthor().getId()) && (post.getAnswers().stream().noneMatch(answerPost -> Boolean.TRUE.equals(answerPost.doesResolvePost()))
                        && (post.getAnswers().stream().anyMatch(answerPost -> student1.getId().equals(post.getAuthor().getId()))
                                || post.getReactions().stream().anyMatch(reaction -> student1.getId().equals(reaction.getUser().getId())))))
                .collect(Collectors.toSet());

        assertThat(returnedPosts).extracting(PostResponseDTO::id).containsExactlyInAnyOrderElementsOf(filteredExistingCourseWideMessages.stream().map(Post::getId).toList());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetOwnAndAnsweredOrReactedPostsByUserForCourseWithCourseWideContent() throws Exception {

        var userId = userTestRepository.findOneByLogin(TEST_PREFIX + "student1").orElseThrow().getId();
        var params = new LinkedMultiValueMap<String, String>();
        params.add("filterToAnsweredOrReacted", "true");
        params.add("authorIds", String.valueOf(userId));
        params.add("filterToCourseWide", "true");
        params.add("conversationIds", existingCourseWideChannelIds.stream().map(String::valueOf).collect(Collectors.joining(",")));

        Set<PostResponseDTO> returnedPosts = request.getSet("/api/communication/courses/" + courseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        conversationUtilService.assertSensitiveInformationHidden(returnedPosts);
        Set<Post> filteredExistingCourseWideMessages = existingCourseWideMessages.stream().filter(
                post -> student1.getId().equals(post.getAuthor().getId()) && (post.getAnswers().stream().anyMatch(answerPost -> student1.getId().equals(post.getAuthor().getId()))
                        || post.getReactions().stream().anyMatch(reaction -> student1.getId().equals(reaction.getUser().getId()))))
                .collect(Collectors.toSet());

        assertThat(returnedPosts).extracting(PostResponseDTO::id).containsExactlyInAnyOrderElementsOf(filteredExistingCourseWideMessages.stream().map(Post::getId).toList());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testEditConversationAnswerPost_forbidden() throws Exception {
        // conversation answerPost of student1 must not be editable by tutors
        AnswerPost conversationAnswerPostToUpdate = existingConversationPostsWithAnswers.getFirst().getAnswers().iterator().next();
        conversationAnswerPostToUpdate.setContent("Tutor attempts to change some other user's conversation answerPost");

        AnswerPostResponseDTO notUpdatedAnswerPost = request.putWithResponseBody(
                "/api/communication/courses/" + courseId + "/answer-messages/" + conversationAnswerPostToUpdate.getId(), toUpdatePostingDTO(conversationAnswerPostToUpdate),
                AnswerPostResponseDTO.class, HttpStatus.FORBIDDEN);

        assertThat(notUpdatedAnswerPost).isNull();

        // conversation participants should not be notified
        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testEditAnswerPostWithIdIsNull_badRequest() throws Exception {
        // updated answerMessage and provided answerMessageId should match
        AnswerPost conversationAnswerPostToUpdate = existingConversationPostsWithAnswers.getFirst().getAnswers().iterator().next();
        conversationAnswerPostToUpdate.setContent("User changes one of their conversation answerPosts");

        var countBefore = answerPostRepository.count();

        AnswerPostResponseDTO notUpdatedAnswerPost = request.putWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages/" + 999L,
                toUpdatePostingDTO(conversationAnswerPostToUpdate), AnswerPostResponseDTO.class, HttpStatus.BAD_REQUEST);

        assertThat(notUpdatedAnswerPost).isNull();
        assertThat(answerPostRepository.count()).isEqualTo(countBefore);

        // conversation participants should not be notified
        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testEditAnswerPostWithInvalidId_badRequest() throws Exception {
        AnswerPost answerPostToUpdate = createAnswerPost(existingPostsWithAnswersCourseWide.getFirst());

        AnswerPostResponseDTO updatedAnswerPostServer = request.putWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages/" + answerPostToUpdate.getId(),
                // answerPostToUpdate is unsaved (id == null), so the 400 is driven by the path variable; the body id is irrelevant here.
                new UpdatePostingDTO(0L, answerPostToUpdate.getContent(), null, false), AnswerPostResponseDTO.class, HttpStatus.BAD_REQUEST);
        assertThat(updatedAnswerPostServer).isNull();

        // conversation participants should not be notified
        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testEditAnswerPostWithWrongCourseId_badRequest() throws Exception {
        // persist the answer post and pass a matching body/path id so the 400 genuinely originates from the course-mismatch validation, not from id parsing
        AnswerPost answerPostToUpdate = saveAnswerPost(TEST_PREFIX + "student1", existingPostsWithAnswersCourseWide.getFirst());
        Course dummyCourse = courseUtilService.createEnrolledCourseWithMessagingEnabled(TEST_PREFIX);

        AnswerPostResponseDTO updatedAnswerPostServer = request.putWithResponseBody(
                "/api/communication/courses/" + dummyCourse.getId() + "/answer-messages/" + answerPostToUpdate.getId(),
                new UpdatePostingDTO(answerPostToUpdate.getId(), answerPostToUpdate.getContent(), null, false), AnswerPostResponseDTO.class, HttpStatus.BAD_REQUEST);
        assertThat(updatedAnswerPostServer).isNull();

        // conversation participants should not be notified
        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
    }

    // DELETE

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDeleteAnswerPost_asTutor_notFound() throws Exception {
        var countBefore = answerPostRepository.count();
        request.delete("/api/communication/courses/" + courseId + "/answer-messages/" + 999999999L, HttpStatus.NOT_FOUND);
        assertThat(answerPostRepository.count()).isEqualTo(countBefore);

        // conversation participants should not be notified
        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void testDeleteConversationPost() throws Exception {
        // conversation post of student1 must be deletable by them
        AnswerPost conversationAnswerPostToDelete = existingConversationPostsWithAnswers.get(2).getAnswers().iterator().next();
        SavedPost savedPost = savedPostRepository
                .save(new SavedPost(userTestRepository.getUser(), conversationAnswerPostToDelete.getId(), PostingType.ANSWER, SavedPostStatus.IN_PROGRESS, null));

        request.delete("/api/communication/courses/" + courseId + "/answer-messages/" + conversationAnswerPostToDelete.getId(), HttpStatus.OK);

        assertThat(answerPostRepository.findById(conversationAnswerPostToDelete.getId())).isEmpty();
        assertThat(savedPostRepository.existsById(savedPost.getId())).isFalse();

        // both conversation participants should be notified
        verify(websocketMessagingService, timeout(2000).times(2)).sendMessage(aCanonicalPostBroadcastTopic(), (Object) argThat(
                argument -> argument instanceof PostBroadcastDTO postBroadcastDTO && idOf(postBroadcastDTO.post()).equals(idOf(existingConversationPostsWithAnswers.get(2)))));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testDeleteConversationPost_forbidden() throws Exception {
        // conversation post of student1 must not be deletable by tutors
        AnswerPost conversationAnswerPostToDelete = existingConversationPostsWithAnswers.getFirst().getAnswers().iterator().next();
        request.delete("/api/communication/courses/" + courseId + "/answer-messages/" + conversationAnswerPostToDelete.getId(), HttpStatus.FORBIDDEN);

        assertThat(answerPostRepository.findById(conversationAnswerPostToDelete.getId())).isPresent();

        // conversation participants should not be notified
        verify(websocketMessagingService, never()).sendMessageToUser(anyString(), any(WebsocketUserDestination.class), any(PostBroadcastDTO.class));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldSendCourseNotificationWhenFeatureIsEnabled() throws Exception {

        var channel = createChannelWithTwoStudents();
        var post = existingConversationPostsWithAnswers.getFirst();
        post.setConversation(channel);
        Post savedMessage = conversationMessageRepository.save(post);

        AnswerPost answerPostToSave = createAnswerPost(savedMessage);
        CreateAnswerPostDTO answerPostDTOToSave = new CreateAnswerPostDTO(answerPostToSave.getContent(), new ParentPostDTO(answerPostToSave.getPost().getId()));

        request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages", answerPostDTOToSave, AnswerPostResponseDTO.class, HttpStatus.CREATED);

        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> {
            List<CourseNotification> notifications = courseNotificationRepository.findAll();

            boolean hasAnswerNotification = notifications.stream().filter(notification -> notification.getCourse().getId().equals(courseId))
                    .anyMatch(notification -> notification.getType() == 2);

            assertThat(hasAnswerNotification).isTrue();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldSendMentionNotificationWhenUserMentioned() throws Exception {

        User mentionedUser = userUtilService.getUserByLogin(TEST_PREFIX + "student2");

        var channel = createChannelWithTwoStudents();
        var post = existingConversationPostsWithAnswers.getFirst();
        post.setConversation(channel);
        Post savedMessage = conversationMessageRepository.save(post);

        AnswerPost answerPostToSave = createAnswerPost(savedMessage);
        answerPostToSave.setContent("[user]" + mentionedUser.getName() + "(" + mentionedUser.getLogin() + ")[/user] Check this out!");
        CreateAnswerPostDTO answerPostDTOToSave = new CreateAnswerPostDTO(answerPostToSave.getContent(), new ParentPostDTO(answerPostToSave.getPost().getId()));

        request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages", answerPostDTOToSave, AnswerPostResponseDTO.class, HttpStatus.CREATED);

        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> {
            List<CourseNotification> notifications = courseNotificationRepository.findAll();

            boolean hasMentionNotification = notifications.stream().filter(notification -> notification.getCourse().getId().equals(courseId))
                    .anyMatch(notification -> notification.getType() == 3);

            assertThat(hasMentionNotification).isTrue();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotifyEveryUnmutedGroupChatMemberExceptTheAuthorForAtAllInThreadReply() throws Exception {
        User member = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        User mutedMember = userUtilService.getUserByLogin(TEST_PREFIX + "student3");
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        var groupChat = conversationUtilService.createGroupChat(courseRepository.findByIdElseThrow(courseId), student1, member, mutedMember, tutor);
        ConversationParticipant mutedParticipant = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(groupChat.getId(), mutedMember.getId())
                .orElseThrow();
        mutedParticipant.setIsMuted(true);
        conversationParticipantRepository.save(mutedParticipant);
        Post parentPost = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", groupChat);

        var createdAnswer = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages",
                new CreateAnswerPostDTO("@all Check this out!", new ParentPostDTO(parentPost.getId())), AnswerPostResponseDTO.class, HttpStatus.CREATED);

        assertThat(createdAnswer.content()).isEqualTo("@all Check this out!");
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> {
            assertThat(notificationRecipientIds(3, createdAnswer.id())).containsExactlyInAnyOrder(member.getId(), tutor.getId());
            // the author of the parent message takes part in the thread, but gets the mention instead of the answer notification
            assertThat(notificationRecipientIds(2, createdAnswer.id())).isEmpty();
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotTreatAtAllAsAMentionInThreadReplyOutsideOfGroupChats(boolean oneToOneChat) throws Exception {
        User member = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        Course course = courseRepository.findByIdElseThrow(courseId);
        Conversation conversation = oneToOneChat ? conversationUtilService.createOneToOneChat(course, student1, member) : createChannelWithTwoStudents();
        Post parentPost = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", conversation);

        var createdAnswer = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages",
                new CreateAnswerPostDTO("@all Check this out!", new ParentPostDTO(parentPost.getId())), AnswerPostResponseDTO.class, HttpStatus.CREATED);

        // the reply is accepted and the author of the message gets the regular answer notification, but the token is plain text, so nobody is mentioned
        assertThat(createdAnswer.content()).isEqualTo("@all Check this out!");
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> assertThat(notificationRecipientIds(2, createdAnswer.id())).containsExactly(member.getId()));
        awaitAsyncWork();
        assertThat(notificationRecipientIds(3, createdAnswer.id())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotNotifyAHiddenParentAuthorNorMutedMembersButTheOtherMembersForAtAllInThreadReply() throws Exception {
        User hiddenParentAuthor = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        User mutedMember = userUtilService.getUserByLogin(TEST_PREFIX + "student3");
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        var groupChat = conversationUtilService.createGroupChat(courseRepository.findByIdElseThrow(courseId), student1, hiddenParentAuthor, mutedMember, tutor);
        updateParticipant(groupChat, hiddenParentAuthor, participant -> participant.setIsHidden(true));
        updateParticipant(groupChat, mutedMember, participant -> participant.setIsMuted(true));
        Post parentPost = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", groupChat);

        var createdAnswer = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages",
                new CreateAnswerPostDTO("@all Check this out!", new ParentPostDTO(parentPost.getId())), AnswerPostResponseDTO.class, HttpStatus.CREATED);

        // the member who hid the group chat does not get the answer notification either, although they wrote the message
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> {
            assertThat(notificationRecipientIds(3, createdAnswer.id())).containsExactly(tutor.getId());
            assertThat(notificationRecipientIds(2, createdAnswer.id())).isEmpty();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotifyAMutedMemberWhoIsMentionedByNameOnceWhenTheThreadReplyAlsoPingsAtAll() throws Exception {
        User mutedMentionedMember = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        User member = userUtilService.getUserByLogin(TEST_PREFIX + "student3");
        User outsider = userUtilService.getUserByLogin(TEST_PREFIX + "student4");
        var groupChat = conversationUtilService.createGroupChat(courseRepository.findByIdElseThrow(courseId), student1, mutedMentionedMember, member);
        updateParticipant(groupChat, mutedMentionedMember, participant -> participant.setIsMuted(true));
        Post parentPost = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student3", groupChat);

        var createdAnswer = request.postWithResponseBody(
                "/api/communication/courses/" + courseId + "/answer-messages", new CreateAnswerPostDTO("@all [user]" + mutedMentionedMember.getName() + "("
                        + mutedMentionedMember.getLogin() + ")[/user] [user]" + outsider.getName() + "(" + outsider.getLogin() + ")[/user]", new ParentPostDTO(parentPost.getId())),
                AnswerPostResponseDTO.class, HttpStatus.CREATED);

        // the mention by name reaches the member who muted the group chat, the course member outside of the group chat is not reached, and the author of the message is
        // pinged instead of getting the answer notification
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> {
            assertThat(notificationRecipientIds(3, createdAnswer.id())).containsExactlyInAnyOrder(mutedMentionedMember.getId(), member.getId());
            assertThat(notificationRecipientIds(2, createdAnswer.id())).isEmpty();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotNotifyAnyoneForAtAllInThreadReplyIfNobodyElseWantsToBeNotified() throws Exception {
        User hiddenMember = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        User mutedMember = userUtilService.getUserByLogin(TEST_PREFIX + "student3");
        var groupChat = conversationUtilService.createGroupChat(courseRepository.findByIdElseThrow(courseId), student1, hiddenMember, mutedMember);
        updateParticipant(groupChat, hiddenMember, participant -> participant.setIsHidden(true));
        updateParticipant(groupChat, mutedMember, participant -> participant.setIsMuted(true));
        Post parentPost = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", groupChat);

        var replyWithoutRecipients = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages",
                new CreateAnswerPostDTO("@all is anybody there?", new ParentPostDTO(parentPost.getId())), AnswerPostResponseDTO.class, HttpStatus.CREATED);

        // the reply is created, nobody is left to ping. The member who unmutes the group chat is pinged by the next reply, which shows that the notifications work
        assertThat(replyWithoutRecipients.content()).isEqualTo("@all is anybody there?");
        updateParticipant(groupChat, mutedMember, participant -> participant.setIsMuted(false));
        var replyWithRecipient = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages",
                new CreateAnswerPostDTO("@all is anybody there now?", new ParentPostDTO(parentPost.getId())), AnswerPostResponseDTO.class, HttpStatus.CREATED);
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> assertThat(notificationRecipientIds(3, replyWithRecipient.id())).containsExactly(mutedMember.getId()));
        assertThat(notificationRecipientIds(3, replyWithoutRecipients.id())).isEmpty();
        assertThat(notificationRecipientIds(2, replyWithoutRecipients.id())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldDescribeTheThreadReplyInTheMentionNotificationOfAtAll() throws Exception {
        User parentAuthor = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        var groupChat = nameGroupChat(conversationUtilService.createGroupChat(courseRepository.findByIdElseThrow(courseId), student1, parentAuthor, tutor), "Exercise sheet team");
        Post parentPost = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", groupChat);

        var createdAnswer = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages",
                new CreateAnswerPostDTO("@all Check this out!", new ParentPostDTO(parentPost.getId())), AnswerPostResponseDTO.class, HttpStatus.CREATED);

        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> assertThat(notificationRecipientIds(3, createdAnswer.id())).hasSize(2));
        // one notification is shared by all recipients, it points to the reply in its thread
        Set<Long> notificationIds = courseNotificationParameterRepository.findAll().stream()
                .filter(parameter -> "replyId".equals(parameter.getKey()) && String.valueOf(createdAnswer.id()).equals(parameter.getValue()))
                .map(parameter -> parameter.getCourseNotification().getId()).collect(Collectors.toSet());
        Set<Long> mentionNotificationIds = courseNotificationRepository.findAllById(notificationIds).stream().filter(notification -> notification.getType() == 3)
                .map(CourseNotification::getId).collect(Collectors.toSet());
        assertThat(mentionNotificationIds).hasSize(1);
        Map<String, String> parameters = courseNotificationParameterRepository.findAll().stream()
                .filter(parameter -> mentionNotificationIds.contains(parameter.getCourseNotification().getId()))
                .collect(Collectors.toMap(parameter -> parameter.getKey(), parameter -> parameter.getValue()));
        assertThat(parameters).containsEntry("replyMarkdownContent", "@all Check this out!").containsEntry("replyId", String.valueOf(createdAnswer.id()))
                .containsEntry("replyAuthorName", student1.getName()).containsEntry("replyAuthorId", String.valueOf(student1.getId()))
                .containsEntry("postId", String.valueOf(parentPost.getId())).containsEntry("postAuthorName", parentAuthor.getName())
                .containsEntry("channelId", String.valueOf(groupChat.getId())).containsEntry("channelName", "Exercise sheet team");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotNotifyAnyoneWhenEditingAThreadReplyToIncludeAtAll() throws Exception {
        User parentAuthor = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var groupChat = conversationUtilService.createGroupChat(courseRepository.findByIdElseThrow(courseId), student1, parentAuthor);
        Post parentPost = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", groupChat);
        var createdAnswer = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages",
                new CreateAnswerPostDTO("Hello everybody", new ParentPostDTO(parentPost.getId())), AnswerPostResponseDTO.class, HttpStatus.CREATED);
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> assertThat(notificationRecipientIds(2, createdAnswer.id())).containsExactly(parentAuthor.getId()));

        var updatedAnswer = request.putWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages/" + createdAnswer.id(),
                new UpdatePostingDTO(createdAnswer.id(), "@all Hello everybody", null, false), AnswerPostResponseDTO.class, HttpStatus.OK);

        // the edit is applied, but unlike the creation of a reply it notifies nobody
        assertThat(updatedAnswer.content()).isEqualTo("@all Hello everybody");
        awaitAsyncWork();
        assertThat(notificationRecipientIds(3, createdAnswer.id())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldOnlyNotifyTheUsersMentionedByNameWhenVerifyingAnIrisAnswerThatContainsAtAll() throws Exception {
        User mentionedMember = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        User otherMember = userUtilService.getUserByLogin(TEST_PREFIX + "student3");
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        User irisBot = userUtilService.createAndSaveUser(User.IRIS_BOT_LOGIN);
        // the group chat is named, as the notification of the verified reply reads the name and a generated one would need the members of the chat
        var groupChat = nameGroupChat(conversationUtilService.createGroupChat(courseRepository.findByIdElseThrow(courseId), mentionedMember, otherMember, tutor), "Iris group");
        Post parentPost = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", groupChat);
        AnswerPost answerPostToVerify = createAnswerPost(parentPost);
        answerPostToVerify.setAuthor(irisBot);
        answerPostToVerify.setVerified(false);
        AnswerPost savedAnswerPost = answerPostRepository.save(answerPostToVerify);

        String editedContent = "@all [user]" + mentionedMember.getName() + "(" + mentionedMember.getLogin() + ")[/user] Check this Iris reply!";
        request.patchWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages/" + savedAnswerPost.getId() + "/verify",
                new VerifyAnswerMessageDTO(editedContent), AnswerMessageDTO.class, HttpStatus.OK);

        // Verifying a reply is not the creation of a reply: the token is not expanded to the members of the group chat, only the explicit mention is notified.
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> assertThat(notificationRecipientIds(3, savedAnswerPost.getId())).containsExactly(mentionedMember.getId()));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "Corrected Iris answer")
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldPreserveAnswerAndErrorWhenVerificationUsesAnotherCourse(String editedContent) throws Exception {
        Course otherCourse = courseUtilService.createEnrolledCourseWithMessagingEnabled(TEST_PREFIX);
        Channel channel = conversationUtilService.createCourseWideChannel(otherCourse, "verify-course-guard");
        Post parent = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student1", channel);
        User irisBot = userUtilService.createAndSaveUser(User.IRIS_BOT_LOGIN);
        AnswerPost answer = createAnswerPost(parent);
        answer.setAuthor(irisBot);
        answer.setVerified(false);
        AnswerPost savedAnswer = answerPostRepository.save(answer);
        String originalContent = savedAnswer.getContent();
        ZonedDateTime originalUpdatedDate = savedAnswer.getUpdatedDate();

        String wrongCoursePath = "/api/communication/courses/" + courseId + "/answer-messages/" + savedAnswer.getId() + "/verify";
        var response = request.patchWithoutResponseBody(wrongCoursePath, new VerifyAnswerMessageDTO(editedContent), HttpStatus.BAD_REQUEST);
        var error = request.getObjectMapper().readTree(response.getContentAsString());
        assertThat(error.path("errorKey").asString()).isEqualTo("invalidCourse");
        assertThat(error.path("title").asString()).isEqualTo("Answer message does not belong to the specified course");
        assertThat(error.path("entityName").asString()).isEqualTo("messages.answerPost");

        AnswerPost unchanged = answerPostRepository.findById(savedAnswer.getId()).orElseThrow();
        assertThat(unchanged.isVerified()).isFalse();
        assertThat(unchanged.getVerifiedBy()).isNull();
        assertThat(unchanged.getVerifiedAt()).isNull();
        assertThat(unchanged.getContent()).isEqualTo(originalContent);
        assertThat(unchanged.getUpdatedDate()).isEqualTo(originalUpdatedDate);

        String correctCoursePath = "/api/communication/courses/" + otherCourse.getId() + "/answer-messages/" + savedAnswer.getId() + "/verify";
        request.patchWithResponseBody(correctCoursePath, new VerifyAnswerMessageDTO(editedContent), AnswerMessageDTO.class, HttpStatus.OK);
        AnswerPost verified = answerPostRepository.findById(savedAnswer.getId()).orElseThrow();
        assertThat(verified.isVerified()).isTrue();
        assertThat(verified.getVerifiedBy()).isNotNull();
        assertThat(verified.getVerifiedAt()).isNotNull();
        assertThat(verified.getContent()).isEqualTo(editedContent == null ? originalContent : editedContent);
        if (editedContent == null) {
            // reine Freigabe aendert den Inhalt nicht, der Bulk-Update laesst updatedDate unangetastet
            assertThat(verified.getUpdatedDate()).isEqualTo(originalUpdatedDate);
        }
        else {
            // edit-and-approve setzt content UND updatedDate im selben Statement auf den verifiedAt-Zeitpunkt
            assertThat(verified.getUpdatedDate()).isEqualTo(verified.getVerifiedAt());
        }
    }

    private Conversation nameGroupChat(Conversation groupChat, String name) {
        ((GroupChat) groupChat).setName(name);
        return conversationRepository.save(groupChat);
    }

    private void updateParticipant(Conversation conversation, User user, Consumer<ConversationParticipant> update) {
        ConversationParticipant participant = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(conversation.getId(), user.getId())
                .orElseThrow();
        update.accept(participant);
        conversationParticipantRepository.save(participant);
    }

    @ParameterizedTest
    @ValueSource(strings = { "> @all meeting at 5\n\nI will be there", "Use `@all` to ping everybody", "```\n@all\n```\nThe syntax", "https://example.org/@all",
            "<code>@all</code>", "<blockquote>@all</blockquote>", "<pre>@all</pre>", "> quoted text\n@all please read", "- ~~~\n  @all\n  ~~~", "www.example.org/?q=(@all)",
            "[details](https://host/?q=(@all))" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotTreatAtAllInQuotesCodeOrUrlsAsAMentionInThreadReply(String content) throws Exception {
        User member = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var groupChat = conversationUtilService.createGroupChat(courseRepository.findByIdElseThrow(courseId), student1, member);
        Post parentPost = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", groupChat);

        var createdAnswer = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages",
                new CreateAnswerPostDTO(content, new ParentPostDTO(parentPost.getId())), AnswerPostResponseDTO.class, HttpStatus.CREATED);

        // the author of the parent message gets the regular answer notification, the quoted token does not ping the group
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> assertThat(notificationRecipientIds(2, createdAnswer.id())).containsExactly(member.getId()));
        awaitAsyncWork();
        assertThat(notificationRecipientIds(3, createdAnswer.id())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "<p>@all please read</p>", "<div>\n<p>@all please read</p>\n</div>", "see www.example.org @all" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldTreatAtAllAsAMentionInThreadReplyWhenItIsDisplayedAsNormalTextInHtmlOrNextToAnUrl(String content) throws Exception {
        User member = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var groupChat = conversationUtilService.createGroupChat(courseRepository.findByIdElseThrow(courseId), student1, member);
        Post parentPost = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", groupChat);

        var createdAnswer = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages",
                new CreateAnswerPostDTO(content, new ParentPostDTO(parentPost.getId())), AnswerPostResponseDTO.class, HttpStatus.CREATED);

        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> {
            assertThat(notificationRecipientIds(3, createdAnswer.id())).containsExactly(member.getId());
            assertThat(notificationRecipientIds(2, createdAnswer.id())).isEmpty();
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldSendOnlyOneMentionNotificationWhenAtAllAndAUserMentionOverlapInThreadReply() throws Exception {
        User member = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        User otherMember = userUtilService.getUserByLogin(TEST_PREFIX + "student3");
        var groupChat = conversationUtilService.createGroupChat(courseRepository.findByIdElseThrow(courseId), student1, member, otherMember);
        Post parentPost = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", groupChat);

        var createdAnswer = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages",
                new CreateAnswerPostDTO("@all [user]" + member.getName() + "(" + member.getLogin() + ")[/user]", new ParentPostDTO(parentPost.getId())),
                AnswerPostResponseDTO.class, HttpStatus.CREATED);

        await().atMost(5, TimeUnit.SECONDS)
                .untilAsserted(() -> assertThat(notificationRecipientIds(3, createdAnswer.id())).containsExactlyInAnyOrder(member.getId(), otherMember.getId()));
    }

    /**
     * Collects the ids of the users that received a course notification of the given type for the given reply.
     * An id appears once per received notification, so a duplicate notification for one user shows up as a repeated id.
     */
    private List<Long> notificationRecipientIds(int type, Long replyId) {
        Set<Long> notificationIds = courseNotificationParameterRepository.findAll().stream()
                .filter(parameter -> "replyId".equals(parameter.getKey()) && String.valueOf(replyId).equals(parameter.getValue()))
                .map(parameter -> parameter.getCourseNotification().getId()).collect(Collectors.toSet());
        return courseNotificationRepository.findAllById(notificationIds).stream().filter(notification -> notification.getType() == type)
                .flatMap(notification -> userCourseNotificationStatusRepository.findAllByCourseNotificationId(notification.getId()).stream())
                .map(status -> status.getUser().getId()).toList();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldSendMentionNotificationWhenVerifyingEditedIrisAnswerWithMention() throws Exception {

        User mentionedUser = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        User irisBot = userUtilService.createAndSaveUser(User.IRIS_BOT_LOGIN);

        var channel = createChannelWithTwoStudents();
        // The reviewing tutor must be a member of the (restricted) channel to verify an Iris reply in it.
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "tutor1");
        var post = existingConversationPostsWithAnswers.getFirst();
        post.setConversation(channel);
        Post savedMessage = conversationMessageRepository.save(post);

        AnswerPost answerPostToVerify = createAnswerPost(savedMessage);
        answerPostToVerify.setAuthor(irisBot);
        answerPostToVerify.setVerified(false);
        AnswerPost savedAnswerPost = answerPostRepository.save(answerPostToVerify);

        long mentionNotificationsBefore = courseNotificationRepository.findAll().stream()
                .filter(notification -> notification.getCourse().getId().equals(courseId) && notification.getType() == 3).count();

        String editedContent = "[user]" + mentionedUser.getName() + "(" + mentionedUser.getLogin() + ")[/user] Check this Iris reply!";
        request.patchWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages/" + savedAnswerPost.getId() + "/verify",
                new VerifyAnswerMessageDTO(editedContent), AnswerMessageDTO.class, HttpStatus.OK);

        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> {
            long mentionNotificationsAfter = courseNotificationRepository.findAll().stream()
                    .filter(notification -> notification.getCourse().getId().equals(courseId) && notification.getType() == 3).count();

            assertThat(mentionNotificationsAfter).isEqualTo(mentionNotificationsBefore + 1);
        });

        // The answer is now persisted as verified, with the reviewing tutor and a verification timestamp recorded.
        User tutor1 = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        AnswerPost verifiedAnswer = answerPostRepository.findById(savedAnswerPost.getId()).orElseThrow();
        assertThat(verifiedAnswer.isVerified()).isTrue();
        assertThat(verifiedAnswer.getVerifiedBy()).isNotNull();
        // verifiedBy is a lazy association; the test session is closed here, so compare by id (a proxy id access does not trigger loading).
        assertThat(verifiedAnswer.getVerifiedBy().getId()).isEqualTo(tutor1.getId());
        assertThat(verifiedAnswer.getVerifiedAt()).isNotNull();

        // The verified (now student-visible) post is broadcast to participants.
        verify(websocketMessagingService, timeout(2000).atLeastOnce()).sendMessage(aCanonicalPostBroadcastTopic(),
                (Object) argThat(payload -> payload instanceof PostBroadcastDTO dto
                        && dto.post().answers().stream().anyMatch(answer -> answer.id().equals(savedAnswerPost.getId()) && Boolean.TRUE.equals(answer.verified()))));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testVerifyAnswerMessage_contentTooLong_badRequest() throws Exception {
        // approving an Iris answer with edited content beyond the 5000 character limit must be rejected and must not verify or change the answer
        User irisBot = userUtilService.createAndSaveUser(User.IRIS_BOT_LOGIN);

        var channel = createChannelWithTwoStudents();
        // The reviewing tutor must be a member of the (restricted) channel to verify an Iris reply in it.
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "tutor1");
        var post = existingConversationPostsWithAnswers.getFirst();
        post.setConversation(channel);
        Post savedMessage = conversationMessageRepository.save(post);

        AnswerPost answerPostToVerify = createAnswerPost(savedMessage);
        answerPostToVerify.setAuthor(irisBot);
        answerPostToVerify.setVerified(false);
        AnswerPost savedAnswerPost = answerPostRepository.save(answerPostToVerify);

        String tooLongContent = "a".repeat(5001);
        request.patchWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages/" + savedAnswerPost.getId() + "/verify",
                new VerifyAnswerMessageDTO(tooLongContent), AnswerMessageDTO.class, HttpStatus.BAD_REQUEST);

        AnswerPost unchanged = answerPostRepository.findById(savedAnswerPost.getId()).orElseThrow();
        assertThat(unchanged.isVerified()).isFalse();
        assertThat(unchanged.getContent()).isNotEqualTo(tooLongContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testVerifyAnswerMessage_contentAtMaxLength_ok() throws Exception {
        // approving an Iris answer with edited content at exactly the 5000 character limit is accepted and verifies the answer with that content
        User irisBot = userUtilService.createAndSaveUser(User.IRIS_BOT_LOGIN);

        var channel = createChannelWithTwoStudents();
        // The reviewing tutor must be a member of the (restricted) channel to verify an Iris reply in it.
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "tutor1");
        var post = existingConversationPostsWithAnswers.getFirst();
        post.setConversation(channel);
        Post savedMessage = conversationMessageRepository.save(post);

        AnswerPost answerPostToVerify = createAnswerPost(savedMessage);
        answerPostToVerify.setAuthor(irisBot);
        answerPostToVerify.setVerified(false);
        AnswerPost savedAnswerPost = answerPostRepository.save(answerPostToVerify);

        String maxContent = "a".repeat(5000);
        AnswerMessageDTO response = request.patchWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages/" + savedAnswerPost.getId() + "/verify",
                new VerifyAnswerMessageDTO(maxContent), AnswerMessageDTO.class, HttpStatus.OK);

        // the response reflects the verified answer carrying exactly the 5000 character content
        assertThat(response.verified()).isTrue();
        assertThat(response.content()).isEqualTo(maxContent);

        // the persisted answer is verified and stores exactly the submitted 5000 characters
        AnswerPost verifiedAnswer = answerPostRepository.findById(savedAnswerPost.getId()).orElseThrow();
        assertThat(verifiedAnswer.isVerified()).isTrue();
        assertThat(verifiedAnswer.getContent()).isEqualTo(maxContent);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotBroadcastUnverifiedIrisReplyToStudents() throws Exception {
        User irisBot = userUtilService.createAndSaveUser(User.IRIS_BOT_LOGIN);
        User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");

        Course course = courseRepository.findByIdElseThrow(courseId);
        Channel channel = conversationUtilService.createCourseWideChannel(course, "iris-leak");

        Post parent = new Post();
        parent.setAuthor(student1);
        parent.setContent("What is a bridge pattern?");
        parent.setConversation(channel);
        parent.setVisibleForStudents(true);
        Post savedParent = conversationMessageRepository.save(parent);

        AnswerPost pendingIris = createAnswerPost(savedParent);
        pendingIris.setContent("A pending Iris answer that students must not see.");
        pendingIris.setAuthor(irisBot);
        pendingIris.setVerified(false);
        AnswerPost savedPendingIris = answerPostRepository.save(pendingIris);

        // A student adds a normal reply, which re-broadcasts the parent post — and the parent still carries the pending Iris reply.
        CreateAnswerPostDTO newReply = new CreateAnswerPostDTO("A normal student reply", new ParentPostDTO(savedParent.getId()));
        request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages", newReply, AnswerPostResponseDTO.class, HttpStatus.CREATED);

        // The student receives the update without the pending Iris reply ...
        verify(websocketMessagingService, timeout(2000).atLeastOnce()).sendMessage(topic("/topic/user/" + student1.getId() + "/notifications/conversations"), (Object) argThat(
                payload -> payload instanceof PostBroadcastDTO dto && dto.post().answers().stream().noneMatch(answer -> answer.id().equals(savedPendingIris.getId()))));

        // ... while a tutor still receives it so the review controls stay live.
        verify(websocketMessagingService, timeout(2000).atLeastOnce()).sendMessage(topic("/topic/user/" + tutor.getId() + "/notifications/conversations"), (Object) argThat(
                payload -> payload instanceof PostBroadcastDTO dto && dto.post().answers().stream().anyMatch(answer -> answer.id().equals(savedPendingIris.getId()))));

        // Because a pending Iris reply is attached, the post is delivered per-user, never on the shared course-wide topic that students subscribe to.
        // Asserted after the per-user deliveries above so the broadcast has actually been dispatched by the time we check the course-wide topic was never used.
        verify(websocketMessagingService, never()).sendMessage(topicMatching(".*/courses/.*"), any(Object.class));
    }

    // Regression: a pending (unverified) Iris reply must not leak to students through any alternate lookup path.

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotExposeUnverifiedIrisReplyThroughSourcePostsToStudent() throws Exception {
        User irisBot = userUtilService.createAndSaveUser(User.IRIS_BOT_LOGIN);
        Course course = courseRepository.findByIdElseThrow(courseId);
        Channel channel = conversationUtilService.createCourseWideChannel(course, "iris-source-student");
        Post parent = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student1", channel);

        AnswerPost normalAnswer = saveAnswerPost(TEST_PREFIX + "student2", parent);
        AnswerPost pendingIris = createUnverifiedIrisReply(parent, irisBot);

        var params = new LinkedMultiValueMap<String, String>();
        params.add("postIds", parent.getId().toString());

        List<PostResponseDTO> posts = request.getList("/api/communication/courses/" + courseId + "/messages-source-posts", HttpStatus.OK, PostResponseDTO.class, params);

        assertThat(posts).hasSize(1);
        var answerIds = posts.getFirst().answers().stream().map(AnswerPostResponseDTO::id).toList();
        // the student sees the normal answer but never the pending Iris reply
        assertThat(answerIds).contains(normalAnswer.getId()).doesNotContain(pendingIris.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldExposeUnverifiedIrisReplyThroughSourcePostsToTutor() throws Exception {
        User irisBot = userUtilService.createAndSaveUser(User.IRIS_BOT_LOGIN);
        Course course = courseRepository.findByIdElseThrow(courseId);
        Channel channel = conversationUtilService.createCourseWideChannel(course, "iris-source-tutor");
        Post parent = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student1", channel);
        AnswerPost pendingIris = createUnverifiedIrisReply(parent, irisBot);

        var params = new LinkedMultiValueMap<String, String>();
        params.add("postIds", parent.getId().toString());

        List<PostResponseDTO> posts = request.getList("/api/communication/courses/" + courseId + "/messages-source-posts", HttpStatus.OK, PostResponseDTO.class, params);

        assertThat(posts).hasSize(1);
        // the reviewing tutor must still receive the pending reply so the review controls stay live
        assertThat(posts.getFirst().answers().stream().map(AnswerPostResponseDTO::id)).contains(pendingIris.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotExposeUnverifiedIrisReplyThroughSavedPostsToStudent() throws Exception {
        User irisBot = userUtilService.createAndSaveUser(User.IRIS_BOT_LOGIN);
        Course course = courseRepository.findByIdElseThrow(courseId);
        Channel channel = conversationUtilService.createCourseWideChannel(course, "iris-saved-student");
        Post parent = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student1", channel);
        AnswerPost pendingIris = createUnverifiedIrisReply(parent, irisBot);

        // the student bookmarks the pending Iris reply by its (guessed) id and re-reads it via saved-posts
        savedPostRepository.save(new SavedPost(student1, pendingIris.getId(), PostingType.ANSWER, SavedPostStatus.IN_PROGRESS, null));

        var params = new LinkedMultiValueMap<String, String>();
        params.add("courseId", courseId.toString());
        params.add("status", SavedPostStatus.IN_PROGRESS.toString().toLowerCase(Locale.ROOT));

        List<PostingDTO> saved = request.getList("/api/communication/saved-posts", HttpStatus.OK, PostingDTO.class, params);

        assertThat(saved.stream().map(PostingDTO::id)).doesNotContain(pendingIris.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldExposeUnverifiedIrisReplyThroughSavedPostsToTutor() throws Exception {
        User irisBot = userUtilService.createAndSaveUser(User.IRIS_BOT_LOGIN);
        User tutor1 = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        Course course = courseRepository.findByIdElseThrow(courseId);
        Channel channel = conversationUtilService.createCourseWideChannel(course, "iris-saved-tutor");
        Post parent = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student1", channel);
        AnswerPost pendingIris = createUnverifiedIrisReply(parent, irisBot);

        savedPostRepository.save(new SavedPost(tutor1, pendingIris.getId(), PostingType.ANSWER, SavedPostStatus.IN_PROGRESS, null));

        var params = new LinkedMultiValueMap<String, String>();
        params.add("courseId", courseId.toString());
        params.add("status", SavedPostStatus.IN_PROGRESS.toString().toLowerCase(Locale.ROOT));

        List<PostingDTO> saved = request.getList("/api/communication/saved-posts", HttpStatus.OK, PostingDTO.class, params);

        assertThat(saved.stream().map(PostingDTO::id)).contains(pendingIris.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentOwningParentCannotMutateUnverifiedIrisReply() throws Exception {
        User irisBot = userUtilService.createAndSaveUser(User.IRIS_BOT_LOGIN);
        Course course = courseRepository.findByIdElseThrow(courseId);
        Channel channel = conversationUtilService.createCourseWideChannel(course, "iris-update-guard");
        // student1 authors the parent post, which would otherwise let them pass mayMarkAnswerMessageAsResolvingElseThrow
        Post parent = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student1", channel);
        AnswerPost pendingIris = createUnverifiedIrisReply(parent, irisBot);

        UpdatePostingDTO tamper = new UpdatePostingDTO(pendingIris.getId(), "student tampered content", null, true);
        request.putWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages/" + pendingIris.getId(), tamper, AnswerPostResponseDTO.class,
                HttpStatus.FORBIDDEN);

        // the pending reply is left untouched: neither its content nor its verification state changed
        AnswerPost reloaded = answerPostRepository.findById(pendingIris.getId()).orElseThrow();
        assertThat(reloaded.getContent()).isEqualTo(pendingIris.getContent());
        assertThat(reloaded.isVerified()).isFalse();
        assertThat(reloaded.doesResolvePost()).isFalse();
    }

    // GET answer-messages-source-posts (forwarded-message source previews must not leak answer posts the caller cannot access)

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetSourceAnswerPostsByIds_courseWideChannel_returnsAnswerPost() throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        Channel courseWideChannel = conversationUtilService.createCourseWideChannel(course, "answer-source-cw");
        Post parent = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", courseWideChannel);
        AnswerPost accessibleAnswer = saveAnswerPost(TEST_PREFIX + "student2", parent);

        var params = new LinkedMultiValueMap<String, String>();
        params.add("answerPostIds", accessibleAnswer.getId().toString());

        List<AnswerPostResponseDTO> answers = request.getList("/api/communication/courses/" + courseId + "/answer-messages-source-posts", HttpStatus.OK,
                AnswerPostResponseDTO.class, params);
        assertThat(answers).hasSize(1);
        assertThat(answers.getFirst().id()).isEqualTo(accessibleAnswer.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetSourceAnswerPostsByIds_notParticipantOfNonCourseWideChannel_isForbidden() throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        Channel nonCourseWideChannel = conversationUtilService.createPublicChannel(course, "answer-source-non-cw");
        conversationUtilService.addParticipantToConversation(nonCourseWideChannel, TEST_PREFIX + "student2");
        Post parent = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", nonCourseWideChannel);
        AnswerPost hiddenAnswer = saveAnswerPost(TEST_PREFIX + "student2", parent);

        var params = new LinkedMultiValueMap<String, String>();
        params.add("answerPostIds", hiddenAnswer.getId().toString());

        // student1 is not a participant of the non-course-wide channel, so they must not be able to read the answer post by its id
        request.getList("/api/communication/courses/" + courseId + "/answer-messages-source-posts", HttpStatus.FORBIDDEN, AnswerPostResponseDTO.class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetSourceAnswerPostsByIds_mixedAccessibleAndInaccessible_isForbidden() throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        Channel courseWideChannel = conversationUtilService.createCourseWideChannel(course, "answer-source-cw-mixed");
        Post accessibleParent = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", courseWideChannel);
        AnswerPost accessibleAnswer = saveAnswerPost(TEST_PREFIX + "student2", accessibleParent);
        Channel nonCourseWideChannel = conversationUtilService.createPublicChannel(course, "answer-source-non-cw-mixed");
        conversationUtilService.addParticipantToConversation(nonCourseWideChannel, TEST_PREFIX + "student2");
        Post hiddenParent = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", nonCourseWideChannel);
        AnswerPost hiddenAnswer = saveAnswerPost(TEST_PREFIX + "student2", hiddenParent);

        var params = new LinkedMultiValueMap<String, String>();
        params.add("answerPostIds", accessibleAnswer.getId() + "," + hiddenAnswer.getId());

        // one inaccessible id must reject the whole request
        request.getList("/api/communication/courses/" + courseId + "/answer-messages-source-posts", HttpStatus.FORBIDDEN, AnswerPostResponseDTO.class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetSourceAnswerPostsByIds_duplicateAccessibleIds_returnsAnswerPost() throws Exception {
        Course course = courseRepository.findByIdElseThrow(courseId);
        Channel courseWideChannel = conversationUtilService.createCourseWideChannel(course, "answer-source-cw-dup");
        Post parent = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student2", courseWideChannel);
        AnswerPost accessibleAnswer = saveAnswerPost(TEST_PREFIX + "student2", parent);

        var params = new LinkedMultiValueMap<String, String>();
        // duplicate ids must not trigger a false forbidden via the COUNT(DISTINCT) access check
        params.add("answerPostIds", accessibleAnswer.getId() + "," + accessibleAnswer.getId());

        List<AnswerPostResponseDTO> answers = request.getList("/api/communication/courses/" + courseId + "/answer-messages-source-posts", HttpStatus.OK,
                AnswerPostResponseDTO.class, params);
        assertThat(answers).hasSize(1);
    }

    // F-003: the path courseId is authoritative; an answer targeting a conversation of another course must be rejected

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCreateAnswerMessage_conversationInDifferentCourse_isBadRequest() throws Exception {
        Course otherCourse = courseUtilService.createEnrolledCourseWithMessagingEnabled(TEST_PREFIX);
        Channel channelInOtherCourse = conversationUtilService.createCourseWideChannel(otherCourse, "f003-answer-create");
        Post parent = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student1", channelInOtherCourse);

        CreateAnswerPostDTO answerDTO = new CreateAnswerPostDTO("cross-course answer", new ParentPostDTO(parent.getId()));

        AnswerPostResponseDTO notCreated = request.postWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages", answerDTO, AnswerPostResponseDTO.class,
                HttpStatus.BAD_REQUEST);
        assertThat(notCreated).isNull();

        // sanity check: the same answer via the conversation's actual course path succeeds
        AnswerPostResponseDTO created = request.postWithResponseBody("/api/communication/courses/" + otherCourse.getId() + "/answer-messages", answerDTO,
                AnswerPostResponseDTO.class, HttpStatus.CREATED);
        assertThat(created).isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateAnswerMessage_conversationInDifferentCourse_isBadRequest() throws Exception {
        Course otherCourse = courseUtilService.createEnrolledCourseWithMessagingEnabled(TEST_PREFIX);
        Channel channelInOtherCourse = conversationUtilService.createCourseWideChannel(otherCourse, "f003-answer-update");
        Post parent = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student1", channelInOtherCourse);
        AnswerPost answer = saveAnswerPost(TEST_PREFIX + "student1", parent);

        UpdatePostingDTO updateDTO = new UpdatePostingDTO(answer.getId(), "updated answer", null, false);
        AnswerPostResponseDTO notUpdated = request.putWithResponseBody("/api/communication/courses/" + courseId + "/answer-messages/" + answer.getId(), updateDTO,
                AnswerPostResponseDTO.class, HttpStatus.BAD_REQUEST);
        assertThat(notUpdated).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testDeleteAnswerMessage_conversationInDifferentCourse_isBadRequest() throws Exception {
        Course otherCourse = courseUtilService.createEnrolledCourseWithMessagingEnabled(TEST_PREFIX);
        Channel channelInOtherCourse = conversationUtilService.createCourseWideChannel(otherCourse, "f003-answer-delete");
        Post parent = conversationUtilService.addMessageToConversation(TEST_PREFIX + "student1", channelInOtherCourse);
        AnswerPost answer = saveAnswerPost(TEST_PREFIX + "student1", parent);

        request.delete("/api/communication/courses/" + courseId + "/answer-messages/" + answer.getId(), HttpStatus.BAD_REQUEST);
        assertThat(answerPostRepository.findById(answer.getId())).isPresent();
    }

    // HELPER METHODS

    private AnswerPost saveAnswerPost(String login, Post parent) {
        AnswerPost answerPost = new AnswerPost();
        answerPost.setAuthor(userUtilService.getUserByLogin(login));
        answerPost.setContent("answer post");
        answerPost.setCreationDate(ZonedDateTime.now());
        answerPost.setPost(parent);
        return answerPostRepository.save(answerPost);
    }

    private AnswerPost createAnswerPost(Post post) {
        AnswerPost answerPost = new AnswerPost();
        answerPost.setContent("Content Answer Post");
        answerPost.setPost(post);
        post.addAnswerPost(answerPost);
        return answerPost;
    }

    /**
     * Persists an unverified Iris-generated reply (author is the Iris bot, verified = false) on the given parent post.
     * Such a reply must stay invisible to and immutable for students until a tutor verifies it.
     */
    private AnswerPost createUnverifiedIrisReply(Post parent, User irisBot) {
        AnswerPost pendingIris = new AnswerPost();
        pendingIris.setContent("A pending Iris answer that students must not see.");
        pendingIris.setAuthor(irisBot);
        pendingIris.setVerified(false);
        pendingIris.setCreationDate(ZonedDateTime.now());
        pendingIris.setPost(parent);
        return answerPostRepository.save(pendingIris);
    }

    private void checkCreatedAnswerPost(AnswerPost expectedAnswerPost, AnswerPostResponseDTO createdAnswerPost) {
        // check if answerPost was created with id
        assertThat(createdAnswerPost).isNotNull();
        assertThat(createdAnswerPost.id()).isNotNull();

        // check answer-post content and creation date — the DTO drops the parent-post back-reference,
        // so equality on the parent is checked indirectly via the controller test rather than here.
        assertThat(createdAnswerPost.content()).isEqualTo(expectedAnswerPost.getContent());
        assertThat(createdAnswerPost.creationDate()).isNotNull();

        // @JsonInclude(NON_EMPTY) on AnswerPostResponseDTO strips empty Sets from the wire payload,
        // so the reactions field comes back as null when there are no reactions yet.
        assertThat(createdAnswerPost.reactions()).isNullOrEmpty();
    }

    protected static List<Arguments> userMentionProvider() {
        return userMentionProvider(TEST_PREFIX + "student1", TEST_PREFIX + "student2");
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

    private CreateAnswerPostDTO toCreateAnswerPostDTO(AnswerPost answerPost) {
        return new CreateAnswerPostDTO(answerPost.getContent(), new ParentPostDTO(answerPost.getPost().getId()));
    }

    private UpdatePostingDTO toUpdatePostingDTO(AnswerPost answerPost) {
        return new UpdatePostingDTO(answerPost.getId(), answerPost.getContent(), null, Boolean.TRUE.equals(answerPost.doesResolvePost()));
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
    private static WebsocketDestination aCanonicalPostBroadcastTopic() {
        return topicMatching("/topic/user/\\d+/notifications/conversations|/topic/communication/courses/\\d+");
    }

}
