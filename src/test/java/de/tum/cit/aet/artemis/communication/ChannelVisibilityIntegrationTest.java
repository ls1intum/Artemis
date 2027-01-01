package de.tum.cit.aet.artemis.communication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import com.jayway.jsonpath.JsonPath;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.domain.SavedPost;
import de.tum.cit.aet.artemis.communication.domain.SavedPostStatus;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.domain.conversation.ChannelSubType;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation;
import de.tum.cit.aet.artemis.communication.dto.AnswerPostResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.ChannelDTO;
import de.tum.cit.aet.artemis.communication.dto.CommunicationCrudAction;
import de.tum.cit.aet.artemis.communication.dto.ConversationUserDTO;
import de.tum.cit.aet.artemis.communication.dto.ConversationWebsocketDTO;
import de.tum.cit.aet.artemis.communication.dto.CreatePostConversationDTO;
import de.tum.cit.aet.artemis.communication.dto.CreatePostDTO;
import de.tum.cit.aet.artemis.communication.dto.PostResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.PostingDTO;
import de.tum.cit.aet.artemis.communication.dto.UpdatePostingDTO;
import de.tum.cit.aet.artemis.communication.repository.AnswerPostRepository;
import de.tum.cit.aet.artemis.communication.service.conversation.ConversationService;
import de.tum.cit.aet.artemis.communication.test_repository.SavedPostTestRepository;
import de.tum.cit.aet.artemis.communication.util.ConversationUtilService;
import de.tum.cit.aet.artemis.communication.web.CommunicationWebsocketTopics;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class ChannelVisibilityIntegrationTest extends AbstractConversationTest {

    private static final String TEST_PREFIX = "channelvisibility";

    private static final long UNKNOWN_CONVERSATION_ID = Long.MAX_VALUE;

    // The refusals of mark-as-read: status, message, detail and skipAlert. The client chooses the alert it shows by these values.

    private static final String COMMUNICATION_DISABLED = "403|error.http.403|Messaging is not enabled for this course|null";

    private static final String UNKNOWN_CONVERSATION = "404|Requested resource does not exist.|Not Found|null";

    private static final String HIDDEN = "403|error.http.403|This channel is not visible to students yet|null";

    private static final String NO_MEMBER = "403|error.noAccess|You don't have access to this conversation.|true";

    private static final String OTHER_COURSE = "400|error.courseIdMismatch|The courseId in the path does not match the courseId in the conversation|null";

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

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentCannotGetUnreleasedExerciseChannelByExerciseId() throws Exception {
        Channel channel = createChannel(ChannelSubType.EXERCISE, ZonedDateTime.now().plusDays(1));

        request.get(channelUrl(channel), HttpStatus.FORBIDDEN, ChannelDTO.class);
    }

    @ParameterizedTest
    @CsvSource({ "EXERCISE, false", "EXERCISE, true", "EXAM, false", "EXAM, true" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentCannotReadHiddenChannelMessagesEvenWithMembership(ChannelSubType type, boolean existingMember) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().plusDays(1));
        if (existingMember) {
            conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        }
        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", channel.getId().toString());

        request.getList(messagesUrl(), HttpStatus.FORBIDDEN, PostResponseDTO.class, params);

        assertThat(conversationParticipantRepository.existsByConversationIdAndUserId(channel.getId(), userRepository.getUser().getId())).isEqualTo(existingMember);
    }

    @ParameterizedTest
    @CsvSource({ "EXERCISE, false", "EXERCISE, true", "EXAM, false", "EXAM, true" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentCannotPostToHiddenChannelEvenWithMembership(ChannelSubType type, boolean existingMember) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().plusDays(1));
        if (existingMember) {
            conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        }
        var post = new CreatePostDTO("Hidden channel", "", false, new CreatePostConversationDTO(channel.getId()));

        request.postWithResponseBody(messagesUrl(), post, PostResponseDTO.class, HttpStatus.FORBIDDEN);

        assertThat(conversationParticipantRepository.existsByConversationIdAndUserId(channel.getId(), userRepository.getUser().getId())).isEqualTo(existingMember);
    }

    @ParameterizedTest
    @EnumSource(value = ChannelSubType.class, names = { "EXERCISE", "EXAM" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentCannotJoinHiddenPublicChannel(ChannelSubType type) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().plusDays(1));

        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + "/register", List.of(TEST_PREFIX + "student1"),
                HttpStatus.FORBIDDEN, null);

        assertThat(conversationParticipantRepository.existsByConversationIdAndUserId(channel.getId(), userRepository.getUser().getId())).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = ChannelSubType.class, names = { "EXERCISE", "EXAM" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentCannotSearchMembersOfHiddenChannel(ChannelSubType type) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().plusDays(1));

        request.getList("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/members/search?loginOrName=&size=20", HttpStatus.FORBIDDEN,
                ConversationUserDTO.class);
    }

    @ParameterizedTest
    @EnumSource(value = ChannelSubType.class, names = { "EXERCISE", "EXAM" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void hiddenChannelUpdatesOnlyReachStaff(ChannelSubType type) {
        Channel channel = createChannel(type, ZonedDateTime.now().plusDays(1));
        var student = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1").getUser();
        var tutor = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "tutor1").getUser();

        conversationService.notifyAllConversationMembersAboutUpdate(channel);

        verify(websocketMessagingService, never()).sendMessageToUser(eq(student.getLogin()),
                eq(CommunicationWebsocketTopics.CONVERSATION_MEMBERSHIP.at(exampleCourseId, student.getId())),
                argThat(payload -> payload instanceof ConversationWebsocketDTO update && update.action() != CommunicationCrudAction.DELETE));
        verify(websocketMessagingService).sendMessageToUser(eq(tutor.getLogin()), eq(CommunicationWebsocketTopics.CONVERSATION_MEMBERSHIP.at(exampleCourseId, tutor.getId())),
                any(ConversationWebsocketDTO.class));
    }

    @ParameterizedTest
    @EnumSource(value = ChannelSubType.class, names = { "EXERCISE", "EXAM" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentCannotReadHiddenThreadByUpdatingOwnPost(ChannelSubType type) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().plusDays(1));
        Post post = createExistingPost(channel, "student1");
        createExistingReply(post, "instructor1");

        request.putWithResponseBody(messagesUrl() + "/" + post.getId(), new UpdatePostingDTO(post.getId(), "Edited question", "Question", false), PostResponseDTO.class,
                HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest
    @EnumSource(value = ChannelSubType.class, names = { "EXERCISE", "EXAM" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentCannotReadHiddenReplyMetadataByUpdatingOwnReply(ChannelSubType type) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().plusDays(1));
        AnswerPost reply = createExistingReply(createExistingPost(channel, "instructor1"), "student1");

        request.putWithResponseBody("/api/communication/courses/" + exampleCourseId + "/answer-messages/" + reply.getId(),
                new UpdatePostingDTO(reply.getId(), "Edited reply", null, false), AnswerPostResponseDTO.class, HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest
    @CsvSource({ "EXERCISE, POST, false", "EXERCISE, POST, true", "EXERCISE, ANSWER, false", "EXERCISE, ANSWER, true", "EXAM, POST, false", "EXAM, POST, true",
            "EXAM, ANSWER, false", "EXAM, ANSWER, true" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentCannotDeleteHiddenChannelMessages(ChannelSubType type, PostingType postingType, boolean moderator) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().plusDays(1));
        var participant = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        participant.setIsModerator(moderator);
        conversationParticipantRepository.save(participant);
        Post post = createExistingPost(channel, moderator ? "instructor1" : "student1");
        AnswerPost reply = createExistingReply(post, moderator ? "instructor1" : "student1");

        String url = postingType == PostingType.POST ? messagesUrl() + "/" + post.getId() : "/api/communication/courses/" + exampleCourseId + "/answer-messages/" + reply.getId();
        request.delete(url, HttpStatus.FORBIDDEN);

        assertThat(conversationMessageRepository.existsById(post.getId())).isTrue();
        assertThat(answerPostRepository.existsById(reply.getId())).isTrue();
    }

    @ParameterizedTest
    @CsvSource({ "EXERCISE, favorite, isFavorite", "EXERCISE, hidden, isHidden", "EXERCISE, muted, isMuted", "EXAM, favorite, isFavorite", "EXAM, hidden, isHidden",
            "EXAM, muted, isMuted" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentPreferencesCannotCreateHiddenChannelMembership(ChannelSubType type, String preference, String parameter) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().plusDays(1));

        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/" + preference + "?" + parameter + "=true",
                HttpStatus.FORBIDDEN, new LinkedMultiValueMap<>());

        assertThat(conversationParticipantRepository.existsByConversationIdAndUserId(channel.getId(), userRepository.getUser().getId())).isFalse();
    }

    @ParameterizedTest
    @CsvSource({ "EXERCISE, false", "EXERCISE, true", "EXAM, false", "EXAM, true" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void unreadMessagesIgnoreMutedVisibleChannels(ChannelSubType type, boolean topLevelPostUnread) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().minusHours(1));
        var post = createExistingPost(channel, "instructor1");
        var participant = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        participant.setLastRead(topLevelPostUnread ? post.getCreationDate().minusSeconds(1) : post.getCreationDate().plusSeconds(1));
        participant.setUnreadMessagesCount(1L);
        participant.setIsMuted(true);
        conversationParticipantRepository.saveAndFlush(participant);

        assertThat(request.get("/api/communication/courses/" + exampleCourseId + "/unread-messages", HttpStatus.OK, Boolean.class)).isFalse();

        participant.setIsMuted(false);
        conversationParticipantRepository.saveAndFlush(participant);
        assertThat(request.get("/api/communication/courses/" + exampleCourseId + "/unread-messages", HttpStatus.OK, Boolean.class)).isTrue();
    }

    @ParameterizedTest
    @CsvSource({ "EXERCISE, false", "EXERCISE, true", "EXAM, false", "EXAM, true" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void unreadMessagesIgnoreHiddenChannels(ChannelSubType type, boolean existingMember) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().plusDays(1));
        if (existingMember) {
            var participant = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
            participant.setLastRead(ZonedDateTime.now());
            participant.setUnreadMessagesCount(1L);
            conversationParticipantRepository.save(participant);
        }
        createExistingPost(channel, "instructor1");

        assertThat(request.get("/api/communication/courses/" + exampleCourseId + "/unread-messages", HttpStatus.OK, Boolean.class)).isFalse();

        userUtilService.changeUser(TEST_PREFIX + "tutor1");
        assertThat(request.get("/api/communication/courses/" + exampleCourseId + "/unread-messages", HttpStatus.OK, Boolean.class)).isTrue();

        userUtilService.changeUser(TEST_PREFIX + "student1");
        createExistingPost(createChannel(type, ZonedDateTime.now().minusHours(1)), "instructor1");
        assertThat(request.get("/api/communication/courses/" + exampleCourseId + "/unread-messages", HttpStatus.OK, Boolean.class)).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = ChannelSubType.class, names = { "EXERCISE", "EXAM" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void markingAllChannelsReadDoesNotJoinHiddenChannels(ChannelSubType type) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().plusDays(1));

        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/mark-as-read", HttpStatus.OK, new LinkedMultiValueMap<>());

        assertThat(conversationParticipantRepository.existsByConversationIdAndUserId(channel.getId(), userRepository.getUser().getId())).isFalse();
    }

    @ParameterizedTest
    @CsvSource({ "EXERCISE, delete", "EXERCISE, archive", "EXERCISE, unarchive", "EXERCISE, register", "EXERCISE, deregister", "EXERCISE, grant-channel-moderator",
            "EXERCISE, revoke-channel-moderator", "EXAM, delete", "EXAM, archive", "EXAM, unarchive", "EXAM, register", "EXAM, deregister", "EXAM, grant-channel-moderator",
            "EXAM, revoke-channel-moderator" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentModeratorsCannotManageHiddenChannels(ChannelSubType type, String action) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().plusDays(1));
        var moderator = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        moderator.setIsModerator(true);
        conversationParticipantRepository.save(moderator);
        if (!action.equals("register")) {
            var target = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student2");
            target.setIsModerator(action.equals("revoke-channel-moderator"));
            conversationParticipantRepository.save(target);
        }
        if (action.equals("unarchive")) {
            channel.setIsArchived(true);
            channelRepository.save(channel);
        }
        if (action.equals("delete")) {
            // A former staff member can retain creator/moderator status after becoming a course student.
            channel.setCreator(moderator.getUser());
            channelRepository.save(channel);
        }

        String channelUrl = "/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId();
        if (action.equals("delete")) {
            request.delete(channelUrl, HttpStatus.FORBIDDEN);
        }
        else {
            request.postWithoutResponseBody(channelUrl + "/" + action, List.of(TEST_PREFIX + "student2"), HttpStatus.FORBIDDEN);
        }

        assertThat(channelRepository.findByIdElseThrow(channel.getId()).getIsArchived()).isEqualTo(action.equals("unarchive"));
        var target = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(channel.getId(),
                userUtilService.getUserByLogin(TEST_PREFIX + "student2").getId());
        if (action.equals("register")) {
            assertThat(target).isEmpty();
        }
        else {
            assertThat(target).get().extracting(participant -> participant.getIsModerator()).isEqualTo(action.equals("revoke-channel-moderator"));
        }
    }

    @ParameterizedTest
    @CsvSource({ "EXERCISE, POST", "EXERCISE, ANSWER", "EXAM, POST", "EXAM, ANSWER" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void savedPostsDoNotRevealHiddenChannelContent(ChannelSubType type, PostingType postingType) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().plusDays(1));
        Post post = createExistingPost(channel, "instructor1");
        long postingId = postingType == PostingType.POST ? post.getId() : createExistingReply(post, "instructor1").getId();
        savedPostRepository.save(new SavedPost(userRepository.getUser(), postingId, postingType, SavedPostStatus.IN_PROGRESS, null));

        var savedPosts = request.getList("/api/communication/saved-posts?courseId=" + exampleCourseId + "&status=in_progress", HttpStatus.OK, PostingDTO.class);

        assertThat(savedPosts).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = ChannelSubType.class, names = { "EXERCISE", "EXAM" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentModeratorCannotReadHiddenChannelByUpdatingIt(ChannelSubType type) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().plusDays(1));
        var participant = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        participant.setIsModerator(true);
        conversationParticipantRepository.save(participant);
        var update = new ChannelDTO();
        update.setTopic("Updated topic");

        request.putWithResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId(), update, ChannelDTO.class, HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest
    @CsvSource({ "EXERCISE, student1, -1", "EXAM, student1, -1", "EXERCISE, tutor1, 1", "EXAM, tutor1, 1", "EXERCISE, instructor1, 1", "EXAM, instructor1, 1" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void visibleChannelsAndStaffAccessRemainAvailable(ChannelSubType type, String login, int visibleInDays) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().plusDays(visibleInDays));
        userUtilService.changeUser(TEST_PREFIX + login);
        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", channel.getId().toString());

        request.getList(messagesUrl(), HttpStatus.OK, PostResponseDTO.class, params);
        var post = new CreatePostDTO("Accessible channel", "", false, new CreatePostConversationDTO(channel.getId()));
        var response = request.postWithResponseBody(messagesUrl(), post, PostResponseDTO.class, HttpStatus.CREATED);
        assertThat(response.conversation().id()).isEqualTo(channel.getId());
    }

    @ParameterizedTest
    @EnumSource(value = ChannelSubType.class, names = { "EXERCISE", "EXAM" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void overviewStudentProjectionHidesUnreleasedChannelsEvenForInstructor(ChannelSubType type) throws Exception {
        Channel hidden = createChannel(type, ZonedDateTime.now().plusDays(1));
        Channel visible = createChannel(type, ZonedDateTime.now().minusHours(1));
        String base = "/api/communication/courses/" + exampleCourseId + "/channels/overview";
        assertThat(request.getList(base, HttpStatus.OK, ChannelDTO.class)).extracting(ChannelDTO::getId).contains(visible.getId()).doesNotContain(hidden.getId());
        assertThat(request.getList(base + "/for-staff", HttpStatus.OK, ChannelDTO.class)).extracting(ChannelDTO::getId).contains(hidden.getId(), visible.getId());
        assertThat(request.getList(base + "/for-instructor", HttpStatus.OK, ChannelDTO.class)).extracting(ChannelDTO::getId).contains(hidden.getId(), visible.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void overviewStudentCannotSelectStaffAudiences() throws Exception {
        String base = "/api/communication/courses/" + exampleCourseId + "/channels/overview";
        request.getList(base + "/for-staff", HttpStatus.FORBIDDEN, ChannelDTO.class);
        request.getList(base + "/for-instructor", HttpStatus.FORBIDDEN, ChannelDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void overviewTutorCannotSelectInstructorAudience() throws Exception {
        request.getList("/api/communication/courses/" + exampleCourseId + "/channels/overview/for-instructor", HttpStatus.FORBIDDEN, ChannelDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void markAsReadIsRefusedWithoutCommunicationInTheCourse() throws Exception {
        Channel channel = conversationUtilService.createCourseWideChannel(exampleCourse, "disabled");
        exampleCourse.setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.DISABLED);
        courseRepository.save(exampleCourse);

        assertMarkAsReadRefused(exampleCourseId, channel.getId(), COMMUNICATION_DISABLED);
        assertMarkAsReadRefused(exampleCourseId, UNKNOWN_CONVERSATION_ID, COMMUNICATION_DISABLED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void markAsReadOfUnknownConversationIsNotFound() throws Exception {
        Course otherCourse = courseUtilService.createCourseWithMessagingEnabled();

        assertMarkAsReadRefused(exampleCourseId, UNKNOWN_CONVERSATION_ID, UNKNOWN_CONVERSATION);
        // The conversation is looked up before the course membership is checked.
        assertMarkAsReadRefused(otherCourse.getId(), UNKNOWN_CONVERSATION_ID, UNKNOWN_CONVERSATION);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void markAsReadIsRefusedOutsideOfTheCourse() throws Exception {
        Course otherCourse = courseUtilService.createCourseWithMessagingEnabled();
        Channel channel = conversationUtilService.createCourseWideChannel(otherCourse, "not-enrolled");
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        Channel hidden = createChannel(ChannelSubType.EXERCISE, ZonedDateTime.now().plusDays(1));

        String notInCourse = "403|error.http.403|You are not allowed to access the Course with id " + otherCourse.getId() + "|null";
        assertMarkAsReadRefused(otherCourse.getId(), channel.getId(), notInCourse);
        assertMarkAsReadRefused(otherCourse.getId(), hidden.getId(), notInCourse);
    }

    @ParameterizedTest
    @ValueSource(strings = { "student1", "tutor1", "instructor1" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void markAsReadOfConversationWithMembersNeedsMembership(String login) throws Exception {
        User student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        User caller = userUtilService.getUserByLogin(TEST_PREFIX + login);
        User otherMember = userUtilService.getUserByLogin(TEST_PREFIX + ("tutor1".equals(login) ? "instructor1" : "tutor1"));
        Channel privateChannel = conversationUtilService.createPublicChannel(exampleCourse, "private");
        privateChannel.setIsPublic(false);
        channelRepository.save(privateChannel);
        List<Conversation> conversations = List.of(privateChannel, conversationUtilService.createPublicChannel(exampleCourse, "public"),
                conversationUtilService.createGroupChat(exampleCourse, student2), conversationUtilService.createOneToOneChat(exampleCourse, student2, otherMember));
        userUtilService.changeUser(TEST_PREFIX + login);

        for (Conversation conversation : conversations) {
            assertMarkAsReadRefused(exampleCourseId, conversation.getId(), NO_MEMBER);
            assertThat(conversationParticipantRepository.existsByConversationIdAndUserId(conversation.getId(), caller.getId())).isFalse();

            conversationUtilService.addParticipantToConversation(conversation, TEST_PREFIX + login);
            request.patch(markAsReadUrl(exampleCourseId, conversation.getId()), null, HttpStatus.OK);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void markAsReadOfConversationOfAnotherCourseIsRefused() throws Exception {
        Course otherCourse = courseUtilService.createCourseWithMessagingEnabled();
        Channel courseWide = conversationUtilService.createCourseWideChannel(otherCourse, "course-wide");
        Channel withMembers = conversationUtilService.createPublicChannel(otherCourse, "members");

        assertMarkAsReadRefused(exampleCourseId, courseWide.getId(), OTHER_COURSE);
        assertMarkAsReadRefused(exampleCourseId, withMembers.getId(), NO_MEMBER);
        conversationUtilService.addParticipantToConversation(withMembers, TEST_PREFIX + "student1");
        assertMarkAsReadRefused(exampleCourseId, withMembers.getId(), OTHER_COURSE);
    }

    @ParameterizedTest
    @CsvSource({ "EXERCISE, false", "EXERCISE, true", "EXAM, false", "EXAM, true" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void markAsReadOfHiddenChannelIsOnlyForStaff(ChannelSubType type, boolean courseWide) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().plusDays(1));
        channel.setIsCourseWide(courseWide);
        channelRepository.save(channel);

        assertMarkAsReadRefused(exampleCourseId, channel.getId(), HIDDEN);
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        assertMarkAsReadRefused(exampleCourseId, channel.getId(), HIDDEN);

        userUtilService.changeUser(TEST_PREFIX + "tutor1");
        if (!courseWide) {
            assertMarkAsReadRefused(exampleCourseId, channel.getId(), NO_MEMBER);
            conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "tutor1");
        }
        request.patch(markAsReadUrl(exampleCourseId, channel.getId()), null, HttpStatus.OK);
    }

    @ParameterizedTest
    @EnumSource(value = ChannelSubType.class, names = { "EXERCISE", "EXAM" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void markAsReadOfVisibleChannelIsPossibleForStudents(ChannelSubType type) throws Exception {
        Channel channel = createChannel(type, ZonedDateTime.now().minusDays(1));
        channel.setIsCourseWide(true);
        channelRepository.save(channel);

        request.patch(markAsReadUrl(exampleCourseId, channel.getId()), null, HttpStatus.OK);
    }

    /** The visibility depends on the role in the course of the channel, not on the role in the course of the path. */
    @ParameterizedTest
    @CsvSource({ "student1, INSTRUCTOR, true", "tutor1, STUDENT, false" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void markAsReadOfHiddenChannelOfAnotherCourse(String login, CourseRole roleInPathCourse, boolean hidden) throws Exception {
        Channel channel = createChannel(ChannelSubType.EXERCISE, ZonedDateTime.now().plusDays(1));
        channel.setIsCourseWide(true);
        channelRepository.save(channel);
        Course pathCourse = courseUtilService.createCourseWithMessagingEnabled();
        User caller = userUtilService.getUserByLogin(TEST_PREFIX + login);
        userUtilService.enrollUserInCourse(caller, pathCourse, roleInPathCourse);
        userUtilService.changeUser(TEST_PREFIX + login);

        assertMarkAsReadRefused(pathCourse.getId(), channel.getId(), hidden ? HIDDEN : OTHER_COURSE);
    }

    @ParameterizedTest
    @CsvSource({ "true, false, 7", "true, true, 4", "false, true, 4" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void markAsReadNeedsFewStatements(boolean courseWide, boolean member, long statements) throws Exception {
        Channel channel = courseWide ? conversationUtilService.createCourseWideChannel(exampleCourse, "statements")
                : conversationUtilService.createPublicChannel(exampleCourse, "statements");
        if (member) {
            conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        }

        assertThatDb(() -> request.patchWithoutResponseBody(markAsReadUrl(exampleCourseId, channel.getId()), null, HttpStatus.OK)).hasBeenCalledTimes(statements);
    }

    private void assertMarkAsReadRefused(long courseId, long conversationId, String expected) throws Exception {
        var response = request.patchWithoutResponseBody(markAsReadUrl(courseId, conversationId), null, HttpStatus.valueOf(Integer.parseInt(expected.substring(0, 3))));
        Map<String, Object> body = JsonPath.read(response.getContentAsString(), "$");
        assertThat(response.getStatus() + "|" + body.get("message") + "|" + (body.get("detail") != null ? body.get("detail") : body.get("title")) + "|" + body.get("skipAlert"))
                .isEqualTo(expected);
    }

    private static String markAsReadUrl(long courseId, long conversationId) {
        return "/api/communication/courses/" + courseId + "/conversations/" + conversationId + "/mark-as-read";
    }

    private Channel createChannel(ChannelSubType type, ZonedDateTime visibleDate) {
        return switch (type) {
            case EXERCISE -> conversationUtilService
                    .addChannelToExercise(textExerciseUtilService.createIndividualTextExercise(exampleCourse, visibleDate, visibleDate.plusDays(2), visibleDate.plusDays(3)));
            case EXAM -> examUtilService.addExamChannel(examUtilService.addExam(exampleCourse, visibleDate, visibleDate.plusDays(2), visibleDate.plusDays(3)), "exam-channel");
            default -> throw new IllegalArgumentException("Unsupported channel type: " + type);
        };
    }

    private Post createExistingPost(Channel channel, String author) {
        var post = new Post();
        post.setConversation(channel);
        post.setAuthor(userUtilService.getUserByLogin(TEST_PREFIX + author));
        post.setContent("Existing question in a channel whose visibility was postponed");
        post.setVisibleForStudents(true);
        post.setCreationDate(ZonedDateTime.now().minusDays(1));
        return conversationMessageRepository.save(post);
    }

    private AnswerPost createExistingReply(Post post, String author) {
        var reply = new AnswerPost();
        reply.setPost(post);
        reply.setAuthor(userUtilService.getUserByLogin(TEST_PREFIX + author));
        reply.setContent("Reply written while the channel is hidden");
        reply.setCreationDate(ZonedDateTime.now());
        return answerPostRepository.save(reply);
    }

    private String messagesUrl() {
        return "/api/communication/courses/" + exampleCourseId + "/messages";
    }

    private String channelUrl(Channel channel) {
        return "/api/communication/courses/" + exampleCourseId + "/exercises/" + channel.getExercise().getId() + "/channel";
    }
}
