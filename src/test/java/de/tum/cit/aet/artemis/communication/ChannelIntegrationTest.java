package de.tum.cit.aet.artemis.communication;

import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.userTopic;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.awaitility.Awaitility.await;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.AdditionalMatchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.util.UserFactory;
import de.tum.cit.aet.artemis.communication.domain.ConversationParticipant;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.domain.conversation.ChannelSubType;
import de.tum.cit.aet.artemis.communication.dto.ChannelDTO;
import de.tum.cit.aet.artemis.communication.dto.ChannelIdAndNameDTO;
import de.tum.cit.aet.artemis.communication.dto.CommunicationCrudAction;
import de.tum.cit.aet.artemis.communication.dto.ConversationDTO;
import de.tum.cit.aet.artemis.communication.dto.ConversationReadDTO;
import de.tum.cit.aet.artemis.communication.dto.ConversationUserDTO;
import de.tum.cit.aet.artemis.communication.dto.ConversationWebsocketDTO;
import de.tum.cit.aet.artemis.communication.dto.FeedbackChannelRequestDTO;
import de.tum.cit.aet.artemis.communication.dto.PostResponseDTO;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.communication.service.conversation.ChannelService;
import de.tum.cit.aet.artemis.communication.service.conversation.ConversationService;
import de.tum.cit.aet.artemis.communication.util.ConversationUtilService;
import de.tum.cit.aet.artemis.communication.web.CommunicationWebsocketTopics;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.websocket.WebsocketUserDestination;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.globalsearch.config.schema.entityschemas.SearchableEntitySchema;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.ChannelSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityWeaviateService;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.test_repository.LectureTestRepository;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.lecture.web.LectureResource;
import de.tum.cit.aet.artemis.lecture.web.LectureResource.SimpleLectureDTO.CourseDTO;
import de.tum.cit.aet.artemis.notification.domain.CourseNotification;
import de.tum.cit.aet.artemis.notification.test_repository.CourseNotificationTestRepository;
import de.tum.cit.aet.artemis.notification.test_repository.UserCourseNotificationStatusTestRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;
import de.tum.cit.aet.artemis.tutorialgroup.service.TutorialGroupChannelManagementService;
import de.tum.cit.aet.artemis.tutorialgroup.test_repository.TutorialGroupTestRepository;
import de.tum.cit.aet.artemis.tutorialgroup.util.TutorialGroupUtilService;

class ChannelIntegrationTest extends AbstractConversationTest {

    private static final String TEST_PREFIX = "chtest";

    @Autowired
    private UserCourseRoleTestRepository userCourseRoleTestRepository;

    @Autowired
    private ConversationService conversationService;

    @Autowired
    private TutorialGroupTestRepository tutorialGroupRepository;

    @Autowired
    private TutorialGroupChannelManagementService tutorialGroupChannelManagementService;

    @Autowired
    private TutorialGroupUtilService tutorialGroupUtilService;

    @Autowired
    private LectureTestRepository lectureRepository;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private ConversationUtilService conversationUtilService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private CourseNotificationTestRepository courseNotificationRepository;

    @Autowired
    private UserCourseNotificationStatusTestRepository userCourseNotificationStatusRepository;

    @BeforeEach
    @Override
    void setupTestScenario() throws Exception {
        super.setupTestScenario();
        userUtilService.addUsers(TEST_PREFIX, 2, 2, 1, 2);
        if (userRepository.findOneByLogin(testPrefix + "student42").isEmpty()) {
            userRepository.save(UserFactory.generateActivatedUser(testPrefix + "student42"));
        }
        if (userRepository.findOneByLogin(testPrefix + "tutor42").isEmpty()) {
            userRepository.save(UserFactory.generateActivatedUser(testPrefix + "tutor42"));
        }
        if (userRepository.findOneByLogin(testPrefix + "editor42").isEmpty()) {
            userRepository.save(UserFactory.generateActivatedUser(testPrefix + "editor42"));
        }
        if (userRepository.findOneByLogin(testPrefix + "instructor42").isEmpty()) {
            userRepository.save(UserFactory.generateActivatedUser(testPrefix + "instructor42"));
        }
        userUtilService.enrollPrefixedUsersInCourse(exampleCourse, TEST_PREFIX);
    }

    @AfterEach
    void tearDown() {
        var conversations = conversationRepository.findAllByCourseId(exampleCourseId);
        conversations.forEach(conversation -> conversationService.deleteConversation(conversation.getId()));
    }

    @Override
    String getTestPrefix() {
        return TEST_PREFIX;
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createChannel_asInstructor_shouldCreateChannel(boolean isPublicChannel) throws Exception {
        isAllowedToCreateChannelTest(isPublicChannel, "instructor1");
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createChannel_asTutor_shouldCreateChannel(boolean isPublicChannel) throws Exception {
        // given
        isAllowedToCreateChannelTest(isPublicChannel, "tutor1");
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void createChannel_asEditor_shouldCreateChannel(boolean isPublicChannel) throws Exception {
        // given
        isAllowedToCreateChannelTest(isPublicChannel, "editor1");
    }

    private void isAllowedToCreateChannelTest(boolean isPublicChannel, String loginNameWithoutPrefix) throws Exception {
        // given
        var channelDTO = new ChannelDTO();
        channelDTO.setName(TEST_PREFIX);
        channelDTO.setIsPublic(isPublicChannel);
        channelDTO.setIsAnnouncementChannel(false);
        channelDTO.setDescription("general channel");
        channelDTO.setIsCourseWide(false);

        // when
        var response = request.performMvcRequest(post("/api/communication/courses/{courseId}/channels", exampleCourseId).contentType(MediaType.APPLICATION_JSON)
                .content(request.getObjectMapper().writeValueAsString(channelDTO))).andExpect(status().isCreated()).andReturn().getResponse();
        request.restoreSecurityContext();
        var chat = request.getObjectMapper().readValue(response.getContentAsString(), ChannelDTO.class);
        assertThat(response.getHeader(HttpHeaders.LOCATION)).isEqualTo("/api/channels/" + chat.getId());
        // then
        this.assertChannelProperties(chat.getId(), channelDTO.getName(), null, channelDTO.getDescription(), channelDTO.getIsPublic(), false);
        assertChannelCreatorAccess(chat);
        var participants = assertParticipants(chat.getId(), 1, loginNameWithoutPrefix);
        // creator is automatically added as channel moderator
        assertThat(participants.stream().findFirst().orElseThrow().getIsModerator()).isTrue();
        var creator = userUtilService.getUserByLogin(TEST_PREFIX + loginNameWithoutPrefix);
        var message = ArgumentCaptor.forClass(ConversationWebsocketDTO.class);
        verify(websocketMessagingService).sendMessageToUser(eq(creator.getLogin()), eq(CommunicationWebsocketTopics.CONVERSATION_MEMBERSHIP.at(exampleCourseId, creator.getId())),
                message.capture());
        assertThat(message.getValue().action()).isEqualTo(CommunicationCrudAction.CREATE);
        assertThat(message.getValue().conversation().getId()).isEqualTo(chat.getId());
        assertThat(message.getValue().conversation()).isInstanceOfSatisfying(ChannelDTO.class, ChannelIntegrationTest::assertChannelCreatorAccess);
        verifyNoParticipantTopicWebsocketSentExceptAction(CommunicationCrudAction.CREATE);

        // cannot create channels with duplicate names
        expectCreateBadRequest(channelDTO);

        // cleanup
        conversationRepository.deleteById(chat.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createChannel_withoutTypeReturnsBadRequest() throws Exception {
        request.postStringWithoutLocation("/api/communication/courses/" + exampleCourseId + "/channels", "{\"name\":\"missing-type\"}", HttpStatus.BAD_REQUEST, null);
    }

    private static void assertChannelCreatorAccess(ChannelDTO channel) {
        assertThat(channel.getIsMember()).isTrue();
        assertThat(channel.getIsCreator()).isTrue();
        assertThat(channel.getIsChannelModerator()).isTrue();
        assertThat(channel.getHasChannelModerationRights()).isTrue();
        assertThat(channel.getNumberOfMembers()).isEqualTo(1);
    }

    @ParameterizedTest
    @EnumSource(value = CourseInformationSharingConfiguration.class, names = { "DISABLED" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createChannel_messagingFeatureDeactivated_shouldReturnForbidden(CourseInformationSharingConfiguration courseInformationSharingConfiguration) throws Exception {
        createTest_messagingDeactivated(courseInformationSharingConfiguration);
    }

    void createTest_messagingDeactivated(CourseInformationSharingConfiguration courseInformationSharingConfiguration) throws Exception {
        setCourseInformationSharingConfiguration(courseInformationSharingConfiguration);

        // given
        var channelDTO = new ChannelDTO();
        channelDTO.setIsPublic(true);
        channelDTO.setIsAnnouncementChannel(false);
        channelDTO.setName(TEST_PREFIX);
        channelDTO.setDescription("general channel");
        channelDTO.setIsCourseWide(false);

        expectCreateForbidden(channelDTO);

        // active messaging again
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void membershipBroadcastKeepsSettingsAndModerationRightsSeparate() throws Exception {
        var channel = channelRepository.findByIdElseThrow(createChannel(false, TEST_PREFIX).getId());
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var participant = ConversationParticipant.createWithDefaultValues(student, channel);
        participant.setIsFavorite(true);
        participant.setIsMuted(true);
        participant.setUnreadMessagesCount(7L);
        conversationParticipantRepository.save(participant);

        conversationService.broadcastOnConversationMembershipChannel(exampleCourse, CommunicationCrudAction.UPDATE, channel, Set.of(student, instructor));

        var studentUpdate = captureMembershipUpdate(student);
        assertThat(studentUpdate.getIsFavorite()).isTrue();
        assertThat(studentUpdate.getIsMuted()).isTrue();
        assertThat(studentUpdate.getUnreadMessagesCount()).isEqualTo(7L);
        assertThat(studentUpdate.getHasChannelModerationRights()).isFalse();
        assertThat(studentUpdate.getIsCreator()).isFalse();
        var instructorUpdate = captureMembershipUpdate(instructor);
        assertThat(instructorUpdate.getIsFavorite()).isFalse();
        assertThat(instructorUpdate.getIsMuted()).isFalse();
        assertThat(instructorUpdate.getUnreadMessagesCount()).isZero();
        assertThat(instructorUpdate.getHasChannelModerationRights()).isTrue();
        assertThat(instructorUpdate.getIsCreator()).isTrue();
        assertThat(instructorUpdate.getNumberOfMembers()).isEqualTo(2);
    }

    private ChannelDTO captureMembershipUpdate(User recipient) {
        var message = ArgumentCaptor.forClass(ConversationWebsocketDTO.class);
        verify(websocketMessagingService).sendMessageToUser(eq(recipient.getLogin()),
                eq(CommunicationWebsocketTopics.CONVERSATION_MEMBERSHIP.at(exampleCourseId, recipient.getId())), message.capture());
        assertThat(message.getValue().action()).isEqualTo(CommunicationCrudAction.UPDATE);
        return (ChannelDTO) message.getValue().conversation();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void searchMembersOfConversation_readsOnePageWithLocalRolesAndModeratorFlags() throws Exception {
        var channel = createChannel(false, TEST_PREFIX);
        addUsersToConversation(channel.getId(), "tutor1", "student1", "editor1");
        grantChannelModeratorRole(channel.getId(), "tutor1");
        var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        tutor.setImageUrl("member.png");
        userRepository.save(tutor);
        userUtilService.enrollUserInCourse(tutor, exampleCourse, CourseRole.EDITOR);
        userUtilService.enrollUserInCourse(tutor, courseUtilService.createCourse(), CourseRole.INSTRUCTOR);
        var conversation = conversationRepository.findByIdElseThrow(channel.getId());

        // A full page needs the ID query, the total and one lookup for all members, including moderators.
        var page = assertThatDb(
                () -> conversationService.searchMembersOfConversation(exampleCourse, conversation, PageRequest.of(0, 4, Sort.by("firstName")), "", Optional.empty()))
                .hasBeenCalledTimes(3).map(member -> new ConversationUserDTO(member, true));
        assertThat(page.getTotalElements()).isEqualTo(4);
        assertThat(page.getContent()).hasSize(4).filteredOn(user -> user.getId().equals(tutor.getId())).singleElement().satisfies(user -> {
            assertThat(user.getIsChannelModerator()).isTrue();
            assertThat(user.getIsTeachingAssistant()).isTrue();
            assertThat(user.getIsEditor()).isTrue();
            assertThat(user.getIsInstructor()).isFalse();
            assertThat(user.getImageUrl()).isEqualTo(tutor.getImageUrl());
        });
        assertThat(page.getContent()).filteredOn(user -> user.getLogin().endsWith("student1")).singleElement()
                .satisfies(user -> assertThat(user.getIsChannelModerator()).isFalse());
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void update_messagingFeatureDeactivated_shouldReturnForbidden() throws Exception {
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.DISABLED);

        // given
        var channelDTO = new ChannelDTO();
        channelDTO.setIsPublic(true);
        channelDTO.setIsAnnouncementChannel(false);
        channelDTO.setName(TEST_PREFIX);
        channelDTO.setDescription("general channel");
        channelDTO.setIsCourseWide(false);

        expectUpdateForbidden(1L, channelDTO);

        // active messaging again
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void delete_messagingFeatureDeactivated_shouldReturnForbidden() throws Exception {
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.DISABLED);

        expectDeleteForbidden(1L);

        // active messaging again
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createChannel_descriptionInvalid_shouldReturnBadRequest(boolean isPublicChannel) throws Exception {
        // given
        var channel = createChannel(isPublicChannel, TEST_PREFIX);
        channel.setDescription("a".repeat(251));

        // when
        expectCreateBadRequest(channel);
        // then
        verifyNoParticipantTopicWebsocketSent();

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void createChannel_asNonCourseInstructorOrTutorOrEditor_shouldReturnForbidden(boolean isPublicChannel) throws Exception {
        // given
        var channelDTO = new ChannelDTO();
        channelDTO.setName(TEST_PREFIX);
        channelDTO.setIsPublic(isPublicChannel);
        channelDTO.setIsAnnouncementChannel(false);
        channelDTO.setDescription("general channel");
        channelDTO.setIsCourseWide(false);

        // then
        expectCreateForbidden(channelDTO);
        userUtilService.changeUser(testPrefix + "instructor42");
        expectCreateForbidden(channelDTO);
        userUtilService.changeUser(testPrefix + "tutor42");
        expectCreateForbidden(channelDTO);
        userUtilService.changeUser(testPrefix + "editor42");
        expectCreateForbidden(channelDTO);

        verifyNoParticipantTopicWebsocketSent();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteChannel_asInstructor_shouldDeleteChannel(boolean isPublicChannel) throws Exception {
        // given
        var channel = createChannel(isPublicChannel, TEST_PREFIX);
        // when
        userUtilService.changeUser(testPrefix + "instructor2");
        request.delete("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId(), HttpStatus.OK);
        // then
        assertThat(channelRepository.findById(channel.getId())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteTutorialGroupChannel_asInstructor_shouldReturnBadRequest(boolean isPublicChannel) throws Exception {
        // given
        var channel = createChannel(isPublicChannel, TEST_PREFIX);
        var tutorialGroup = tutorialGroupUtilService.createTutorialGroup(exampleCourseId, "tg-channel-test", "LoremIpsum", 10, false, "Garching", Language.ENGLISH.name(),
                userRepository.findOneByLogin(testPrefix + "tutor1").orElseThrow(), Set.of());
        var channelFromDatabase = channelRepository.findById(channel.getId()).orElseThrow();

        tutorialGroup.setTutorialGroupChannel(channelFromDatabase);
        tutorialGroup = tutorialGroupRepository.save(tutorialGroup);

        // when
        userUtilService.changeUser(testPrefix + "instructor2");
        request.delete("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId(), HttpStatus.BAD_REQUEST);
        // then
        assertThat(channelRepository.findById(channel.getId())).isNotEmpty();
        verifyNoParticipantTopicWebsocketSent();

        // cleanup
        tutorialGroupChannelManagementService.deleteTutorialGroupChannel(tutorialGroup.getId());
        tutorialGroupRepository.deleteById(tutorialGroup.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void deleteChannel_asCreator_shouldDeleteChannel(boolean isPublicChannel) throws Exception {
        // given
        var channel = createChannel(isPublicChannel, TEST_PREFIX);
        // when
        request.delete("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId(), HttpStatus.OK);
        // then
        assertThat(channelRepository.findById(channel.getId())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteChannel_asNonCourseInstructor_shouldReturnForbidden(boolean isPublicChannel) throws Exception {
        // given
        var channel = createChannel(isPublicChannel, TEST_PREFIX);
        addUserAsChannelModerators(channel, "tutor2");

        // then
        userUtilService.changeUser(testPrefix + "student1");
        expectDeleteForbidden(channel.getId());
        userUtilService.changeUser(testPrefix + "tutor1");
        expectDeleteForbidden(channel.getId());
        userUtilService.changeUser(testPrefix + "tutor2");
        expectDeleteForbidden(channel.getId());
        userUtilService.changeUser(testPrefix + "editor1");
        expectDeleteForbidden(channel.getId());
        userUtilService.changeUser(testPrefix + "instructor42");
        expectDeleteForbidden(channel.getId());

        verifyNoParticipantTopicWebsocketSent();

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateChannel_asUserWithChannelModerationRights_shouldUpdateChannel(boolean isPublicChannel) throws Exception {
        // given
        var channel = createChannel(isPublicChannel, TEST_PREFIX + "1");
        var channelForDuplicateCheck = createChannel(isPublicChannel, TEST_PREFIX + "duplicate");
        var updateDTO = new ChannelDTO();
        updateDTO.setName(TEST_PREFIX + "2");
        updateDTO.setDescription("new description");
        updateDTO.setTopic("new topic");
        addUserAsChannelModerators(channel, "tutor1");

        // then
        // every instructor automatically has moderation rights for every channel
        userUtilService.changeUser(testPrefix + "instructor2");
        request.putWithResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId(), updateDTO, ChannelDTO.class, HttpStatus.OK);
        this.assertChannelProperties(channel.getId(), updateDTO.getName(), updateDTO.getTopic(), updateDTO.getDescription(), isPublicChannel, false);
        verifyMultipleParticipantTopicWebsocketSent(CommunicationCrudAction.UPDATE, channel.getId(), "instructor1", "tutor1");
        verifyNoParticipantTopicWebsocketSentExceptAction(CommunicationCrudAction.UPDATE);
        resetWebsocketMock();
        // The channel name can not be modified if it matches another existing channel
        updateDTO.setName(channelForDuplicateCheck.getName());
        request.putWithResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId(), updateDTO, ChannelDTO.class, HttpStatus.BAD_REQUEST);

        // channel moderators can also update the channel
        updateDTO.setName(TEST_PREFIX + "3");
        updateDTO.setDescription("new description2");
        updateDTO.setTopic("new topic2");
        userUtilService.changeUser(testPrefix + "tutor1");
        request.putWithResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId(), updateDTO, ChannelDTO.class, HttpStatus.OK);
        this.assertChannelProperties(channel.getId(), updateDTO.getName(), updateDTO.getTopic(), updateDTO.getDescription(), isPublicChannel, false);
        verifyMultipleParticipantTopicWebsocketSent(CommunicationCrudAction.UPDATE, channel.getId(), "instructor1", "tutor1");
        verifyNoParticipantTopicWebsocketSentExceptAction(CommunicationCrudAction.UPDATE);
        // The channel name can not be modified if it matches another existing channel
        updateDTO.setName(channelForDuplicateCheck.getName());
        request.putWithResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId(), updateDTO, ChannelDTO.class, HttpStatus.BAD_REQUEST);

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateChannel_onArchivedChannel_shouldReturnOk(boolean isPublicChannel) throws Exception {
        // given
        var channel = createChannel(isPublicChannel, TEST_PREFIX + "1");
        archiveChannel(channel.getId());

        var updateDTO = new ChannelDTO();
        updateDTO.setName(TEST_PREFIX + "2");
        updateDTO.setDescription("new description");
        updateDTO.setTopic("new topic");
        addUserAsChannelModerators(channel, "tutor1");

        // then
        userUtilService.changeUser(testPrefix + "instructor2");
        request.putWithResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId(), updateDTO, ChannelDTO.class, HttpStatus.OK);
        this.assertChannelProperties(channel.getId(), updateDTO.getName(), updateDTO.getTopic(), updateDTO.getDescription(), isPublicChannel, true);
        verifyMultipleParticipantTopicWebsocketSent(CommunicationCrudAction.UPDATE, channel.getId(), "instructor1", "tutor1");
        verifyNoParticipantTopicWebsocketSentExceptAction(CommunicationCrudAction.UPDATE);

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateChannel_asUserWithoutChannelModerationRights_shouldReturnForbidden(boolean isPublicChannel) throws Exception {
        // given
        var channel = createChannel(isPublicChannel, TEST_PREFIX + "1");
        var updateDTO = new ChannelDTO();
        updateDTO.setName(TEST_PREFIX + "2");
        updateDTO.setDescription("new description");
        updateDTO.setTopic("new topic");

        // then
        userUtilService.changeUser(testPrefix + "student1");
        expectUpdateForbidden(channel.getId(), updateDTO);
        userUtilService.changeUser(testPrefix + "tutor1");
        expectUpdateForbidden(channel.getId(), updateDTO);
        userUtilService.changeUser(testPrefix + "editor1");
        expectUpdateForbidden(channel.getId(), updateDTO);
        userUtilService.changeUser(testPrefix + "instructor42");
        expectUpdateForbidden(channel.getId(), updateDTO);

        verifyNoParticipantTopicWebsocketSent();

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void archiveAndUnarchiveChannel_asUserWithoutChannelModerationRights_shouldReturnForbidden(boolean isPublicChannel) throws Exception {
        // given
        var channel = createChannel(isPublicChannel, TEST_PREFIX);

        // then
        userUtilService.changeUser(testPrefix + "student1");
        expectArchivalChangeForbidden(channel, isPublicChannel, true);
        expectArchivalChangeForbidden(channel, isPublicChannel, false);
        userUtilService.changeUser(testPrefix + "tutor1");
        expectArchivalChangeForbidden(channel, isPublicChannel, true);
        expectArchivalChangeForbidden(channel, isPublicChannel, false);
        userUtilService.changeUser(testPrefix + "editor1");
        expectArchivalChangeForbidden(channel, isPublicChannel, true);
        expectArchivalChangeForbidden(channel, isPublicChannel, false);
        userUtilService.changeUser(testPrefix + "instructor42");
        expectArchivalChangeForbidden(channel, isPublicChannel, true);
        expectArchivalChangeForbidden(channel, isPublicChannel, false);

        verifyNoParticipantTopicWebsocketSent();

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void archiveAndUnarchiveChannel_messagingFeatureDeactivated_shouldReturnForbidden() throws Exception {
        var channel = createChannel(true, TEST_PREFIX);
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.DISABLED);

        // given
        expectArchivalChangeForbidden(channel, true, true);
        expectArchivalChangeForbidden(channel, true, false);

        // active messaging again
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void archiveAndUnarchiveChannel_asUserWithChannelModerationRights_shouldArchiveChannel(boolean isPublicChannel) throws Exception {
        // given
        var channel = createChannel(isPublicChannel, TEST_PREFIX);
        addUserAsChannelModerators(channel, "tutor1");

        // then
        // every instructor automatically has moderation rights for every channel
        userUtilService.changeUser(testPrefix + "instructor2");
        testArchivalChangeWorks(channel, isPublicChannel, true);
        testArchivalChangeWorks(channel, isPublicChannel, false);

        // channel moderators can also update the channel
        userUtilService.changeUser(testPrefix + "tutor1");
        testArchivalChangeWorks(channel, isPublicChannel, true);
        testArchivalChangeWorks(channel, isPublicChannel, false);

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void grantRevokeChannelModeratorRole_messagingFeatureDeactivated_shouldReturnForbidden() throws Exception {
        var channel = createChannel(true, TEST_PREFIX);

        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.DISABLED);

        // given
        expectGrantRevokeChannelModeratorRoleForbidden(channel, true);
        expectGrantRevokeChannelModeratorRoleForbidden(channel, false);

        // active messaging again
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void grantRevokeChannelModeratorRole_asUserWithChannelModerationRights_shouldGrantRevokeChannelModeratorRole(boolean isPublicChannel) throws Exception {
        // given
        var channel = createChannel(isPublicChannel, TEST_PREFIX);
        addUserAsChannelModerators(channel, "tutor1");
        addUsersToConversation(channel.getId(), "student1");
        addUsersToConversation(channel.getId(), "student2");

        // then
        // every instructor automatically has moderation rights for every channel
        userUtilService.changeUser(testPrefix + "instructor2");
        testGrantRevokeChannelModeratorRoleWorks(channel, true);
        testGrantRevokeChannelModeratorRoleWorks(channel, false);

        // channel moderators can also grand and revoke channel moderation rights
        userUtilService.changeUser(testPrefix + "tutor1");
        testGrantRevokeChannelModeratorRoleWorks(channel, true);
        testGrantRevokeChannelModeratorRoleWorks(channel, false);

        // note: you can NOT revoke the channel moderator role of the creator to guarantee that there is always at least one channel moderator
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + "/revoke-channel-moderator",
                List.of(testPrefix + "instructor1"), HttpStatus.BAD_REQUEST);
        assertUsersAreChannelModerators(channel.getId(), "instructor1");

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void grantChannelModeratorRoleToUserWhoIsNotAParticipantInCourseWideChannel() throws Exception {
        Course course = courseUtilService.createEnrolledCourseWithMessagingEnabled(TEST_PREFIX);
        Channel channel = conversationUtilService.createCourseWideChannel(course, "test");

        addUsersToConversation(channel.getId(), "student1");
        queryInterceptor.startQueryCount();
        request.postWithoutResponseBody("/api/communication/courses/" + course.getId() + "/channels/" + channel.getId() + "/grant-channel-moderator",
                List.of(testPrefix + "student1", testPrefix + "student2"), HttpStatus.OK);

        assertBatchedMembershipChange("update conversation_participant ", 13);
        assertUsersAreChannelModerators(channel.getId(), "student1", "student2");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void grantChannelModeratorRole_loginsOfUsersWithoutCourseRole_areIgnored() throws Exception {
        Course course = courseUtilService.createEnrolledCourseWithMessagingEnabled(TEST_PREFIX);
        Channel channel = conversationUtilService.createCourseWideChannel(course, "test");
        userUtilService.createAndSaveUser(testPrefix + "noncourseuser1");

        request.postWithoutResponseBody("/api/communication/courses/" + course.getId() + "/channels/" + channel.getId() + "/grant-channel-moderator",
                List.of(testPrefix + "noncourseuser1", testPrefix + "student1"), HttpStatus.OK);

        assertUsersAreChannelModerators(channel.getId(), "student1");
        assertUserAreNotConversationMembers(channel.getId(), "noncourseuser1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateChannel_asModeratorWithoutCourseRole_isRejected() throws Exception {
        var channel = createChannel(true, TEST_PREFIX + "1");
        userUtilService.createAndSaveUser(testPrefix + "noncourseuser1");
        addUserAsChannelModerators(channel, "noncourseuser1");
        var updateDTO = new ChannelDTO();
        updateDTO.setName(TEST_PREFIX + "2");
        updateDTO.setDescription("new description");
        updateDTO.setTopic("new topic");

        userUtilService.changeUser(testPrefix + "noncourseuser1");
        request.putWithResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId(), updateDTO, ChannelDTO.class, HttpStatus.FORBIDDEN);

        // the channel is unchanged
        assertThat(channelRepository.findByIdElseThrow(channel.getId()).getName()).isEqualTo(channel.getName());
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void revokeChannelModeratorRoleToUserWhoIsNotAParticipantInCourseWideChannel() throws Exception {
        Course course = courseUtilService.createEnrolledCourseWithMessagingEnabled(TEST_PREFIX);
        Channel channel = conversationUtilService.createCourseWideChannel(course, "test");

        request.postWithoutResponseBody("/api/communication/courses/" + course.getId() + "/channels/" + channel.getId() + "/revoke-channel-moderator",
                List.of(testPrefix + "student1", testPrefix + "student2"), HttpStatus.OK);

        assertUserAreNotChannelModerators(channel.getId(), "student1", "student2");
        assertUserAreNotConversationMembers(channel.getId(), "student1", "student2");
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void grantRevokeChannelModeratorRole_asUserWithoutChannelModerationRights_shouldReturnForbidden(boolean isPublicChannel) throws Exception {
        // given
        var channel = createChannel(isPublicChannel, TEST_PREFIX);

        // then
        userUtilService.changeUser(testPrefix + "student1");
        expectGrantRevokeChannelModeratorRoleForbidden(channel, true);
        expectGrantRevokeChannelModeratorRoleForbidden(channel, false);
        userUtilService.changeUser(testPrefix + "tutor1");
        expectGrantRevokeChannelModeratorRoleForbidden(channel, true);
        expectGrantRevokeChannelModeratorRoleForbidden(channel, false);
        userUtilService.changeUser(testPrefix + "editor1");
        expectGrantRevokeChannelModeratorRoleForbidden(channel, true);
        expectGrantRevokeChannelModeratorRoleForbidden(channel, false);
        userUtilService.changeUser(testPrefix + "instructor42");
        expectGrantRevokeChannelModeratorRoleForbidden(channel, true);
        expectGrantRevokeChannelModeratorRoleForbidden(channel, false);
        verifyNoParticipantTopicWebsocketSent();

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @ParameterizedTest
    @EnumSource(value = CourseInformationSharingConfiguration.class, names = { "DISABLED" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void registerDeregisterUsersToChannel_communicationFeatureDeactivated_shouldReturnForbidden(CourseInformationSharingConfiguration courseInformationSharingConfiguration)
            throws Exception {
        registerUsersToChannel_communicationDeactivated(courseInformationSharingConfiguration);

    }

    void registerUsersToChannel_communicationDeactivated(CourseInformationSharingConfiguration courseInformationSharingConfiguration) throws Exception {
        var channel = createChannel(true, TEST_PREFIX);
        setCourseInformationSharingConfiguration(courseInformationSharingConfiguration);
        // given
        expectRegisterDeregisterForbidden(channel, true);
        expectRegisterDeregisterForbidden(channel, false);

        // active messaging again
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void registerUsersToChannel_asUserWithChannelModerationRights_shouldRegisterUsersToChannel(boolean isPublicChannel) throws Exception {
        // given
        var channel = createChannel(isPublicChannel, TEST_PREFIX);
        addUserAsChannelModerators(channel, "tutor1");

        // then
        // every instructor automatically has moderation rights for every channel
        userUtilService.changeUser(testPrefix + "instructor2");
        testRegisterAndDeregisterUserWorks(channel, true);
        testRegisterAndDeregisterUserWorks(channel, false);

        // channel moderators can also grant and revoke channel moderator role
        userUtilService.changeUser(testPrefix + "tutor1");
        testRegisterAndDeregisterUserWorks(channel, true);
        testRegisterAndDeregisterUserWorks(channel, false);

        removeUsersFromConversation(channel.getId(), "student1", "student2", "tutor1");
        userUtilService.changeUser(testPrefix + "instructor1");
        var params = new LinkedMultiValueMap<String, String>();
        params.add("addAllStudents", String.valueOf(true));
        params.add("addAllTutors", String.valueOf(true));
        params.add("addAllInstructors", String.valueOf(true));

        queryInterceptor.startQueryCount();
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + "/register", HttpStatus.OK, params);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.startsWith("select ")).hasSizeLessThanOrEqualTo(14);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from tutorial_group ")).hasSize(1);
        var course = courseRepository.findByIdElseThrow(exampleCourseId);
        var allStudentLogins = userCourseRoleTestRepository.findByCourse_IdAndRole(course.getId(), CourseRole.STUDENT).stream().map(ucr -> ucr.getUser().getLogin())
                .collect(Collectors.toSet());
        var allTutorLogins = userCourseRoleTestRepository.findByCourse_IdAndRole(course.getId(), CourseRole.TEACHING_ASSISTANT).stream().map(ucr -> ucr.getUser().getLogin())
                .collect(Collectors.toSet());
        var allEditorLogins = userCourseRoleTestRepository.findByCourse_IdAndRole(course.getId(), CourseRole.EDITOR).stream().map(ucr -> ucr.getUser().getLogin())
                .collect(Collectors.toSet());
        var allInstructorLogins = userCourseRoleTestRepository.findByCourse_IdAndRole(course.getId(), CourseRole.INSTRUCTOR).stream().map(ucr -> ucr.getUser().getLogin())
                .collect(Collectors.toSet());
        var allUserLogins = new HashSet<>(allStudentLogins);
        allUserLogins.addAll(allTutorLogins);
        allUserLogins.addAll(allEditorLogins);
        allUserLogins.addAll(allInstructorLogins);
        String[] allUserLoginsArray = allUserLogins.toArray(String[]::new);

        allUserLoginsArray = Arrays.stream(allUserLoginsArray).filter(login -> login.startsWith(testPrefix)).map(login -> login.substring(testPrefix.length()))
                .toArray(String[]::new);

        assertUsersAreConversationMembers(channel.getId(), allUserLoginsArray);

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void registerUsersToChannel_addsOnlyExplicitLoginsWithFalseOrOmittedFlags(boolean sendFalseFlags) throws Exception {
        var channel = createChannel(true, "explicit-logins");
        var params = new LinkedMultiValueMap<String, String>();
        if (sendFalseFlags) {
            for (String flag : List.of("addAllStudents", "addAllTutors", "addAllInstructors")) {
                params.add(flag, "false");
            }
        }

        request.performMvcRequest(post("/api/communication/courses/{courseId}/channels/{channelId}/register", exampleCourseId, channel.getId()).params(params)
                .contentType(MediaType.APPLICATION_JSON).content(request.getObjectMapper().writeValueAsString(List.of(testPrefix + "student1")))).andExpect(status().isOk())
                .andExpect(content().string(""));
        request.restoreSecurityContext();
        assertParticipants(channel.getId(), 2, "instructor1", "student1");
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void registerUsersToChannel_asUserWithoutChannelModerationRights_shouldReturnForbidden(boolean isPublicChannel) throws Exception {
        // given
        var channel = createChannel(isPublicChannel, TEST_PREFIX);

        // then
        userUtilService.changeUser(testPrefix + "student1");
        expectRegisterDeregisterForbidden(channel, true);
        expectRegisterDeregisterForbidden(channel, false);
        userUtilService.changeUser(testPrefix + "tutor1");
        expectRegisterDeregisterForbidden(channel, true);
        expectRegisterDeregisterForbidden(channel, false);
        userUtilService.changeUser(testPrefix + "editor1");
        expectRegisterDeregisterForbidden(channel, true);
        expectRegisterDeregisterForbidden(channel, false);
        userUtilService.changeUser(testPrefix + "instructor42");
        expectRegisterDeregisterForbidden(channel, true);
        expectRegisterDeregisterForbidden(channel, false);
        verifyNoParticipantTopicWebsocketSent();

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void leaveChannel_asNormalUser_canLeaveChannel(boolean isPublicChannel) throws Exception {
        // given
        var channel = createChannel(isPublicChannel, TEST_PREFIX);
        addUsersToConversation(channel.getId(), "student1");

        // then
        userUtilService.changeUser(testPrefix + "student1");
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + "/deregister", List.of(testPrefix + "student1"),
                HttpStatus.OK);
        assertUserAreNotConversationMembers(channel.getId(), "student1");
        verifyMultipleParticipantTopicWebsocketSent(CommunicationCrudAction.UPDATE, channel.getId(), "instructor1");
        verifyMultipleParticipantTopicWebsocketSent(CommunicationCrudAction.DELETE, channel.getId(), "student1");
        verifyNoParticipantTopicWebsocketSentExceptAction(CommunicationCrudAction.UPDATE, CommunicationCrudAction.DELETE);

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void leaveChannel_asCreator_shouldReturnBadRequest(boolean isPublicChannel) throws Exception {
        // given
        var channel = createChannel(isPublicChannel, TEST_PREFIX);
        // then
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + "/deregister", List.of(testPrefix + "instructor1"),
                HttpStatus.BAD_REQUEST);
        assertUsersAreConversationMembers(channel.getId(), "instructor1");
        verifyNoParticipantTopicWebsocketSent();

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void joinPublicChannel_asNormalUser_canJoinPublicChannel() throws Exception {
        // given
        var channel = createChannel(true, TEST_PREFIX);

        // then
        userUtilService.changeUser(testPrefix + "student1");
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + "/register", List.of(testPrefix + "student1"),
                HttpStatus.OK);
        assertUsersAreConversationMembers(channel.getId(), "student1");
        verifyMultipleParticipantTopicWebsocketSent(CommunicationCrudAction.UPDATE, channel.getId(), "instructor1");
        verifyMultipleParticipantTopicWebsocketSent(CommunicationCrudAction.CREATE, channel.getId(), "student1");
        verifyNoParticipantTopicWebsocketSentExceptAction(CommunicationCrudAction.UPDATE, CommunicationCrudAction.CREATE);

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void joinPublicChannel_asUserWithoutCourseRole_isRejected() throws Exception {
        var channel = createChannel(true, TEST_PREFIX);
        userUtilService.createAndSaveUser(testPrefix + "noncourseuser1");

        userUtilService.changeUser(testPrefix + "noncourseuser1");
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + "/register", List.of(testPrefix + "noncourseuser1"),
                HttpStatus.FORBIDDEN);
        assertUserAreNotConversationMembers(channel.getId(), "noncourseuser1");

        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void registerUsersToChannel_loginsOfUsersWithoutCourseRole_areIgnored() throws Exception {
        var channel = createChannel(true, TEST_PREFIX);
        userUtilService.createAndSaveUser(testPrefix + "noncourseuser1");

        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + "/register",
                List.of(testPrefix + "noncourseuser1", testPrefix + "student1"), HttpStatus.OK);
        assertUsersAreConversationMembers(channel.getId(), "student1");
        assertUserAreNotConversationMembers(channel.getId(), "noncourseuser1");

        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void joinPrivateChannel_asNormalUser_canNotJoinPrivateChannel() throws Exception {
        // given
        var channel = createChannel(false, TEST_PREFIX);

        // then
        userUtilService.changeUser(testPrefix + "student1");
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + "/register", List.of(testPrefix + "student1"),
                HttpStatus.FORBIDDEN);
        assertUserAreNotConversationMembers(channel.getId(), "student1");

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void joinPrivateChannel_asInstructor_canJoinPrivateChannel() throws Exception {
        // given
        var channel = createChannel(false, TEST_PREFIX);

        // then
        userUtilService.changeUser(testPrefix + "instructor2");
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + "/register", List.of(testPrefix + "instructor2"),
                HttpStatus.OK);
        assertUsersAreConversationMembers(channel.getId(), "instructor2");

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getCourseChannelsOverview_asNormalUser_canSeeAllPublicChannelsAndPrivateChannelsWhereMember() throws Exception {
        // given
        var publicChannelWhereMember = createChannel(true, TEST_PREFIX + "1");
        addUsersToConversation(publicChannelWhereMember.getId(), "student1");
        var publicChannelWhereNotMember = createChannel(true, TEST_PREFIX + "2");
        var privateChannelWhereMember = createChannel(false, TEST_PREFIX + "3");
        addUsersToConversation(privateChannelWhereMember.getId(), "student1");
        var privateChannelWhereNotMember = createChannel(false, TEST_PREFIX + "4");

        // then
        userUtilService.changeUser(testPrefix + "student1");
        var channels = request.getList("/api/communication/courses/" + exampleCourseId + "/channels/overview", HttpStatus.OK, ChannelDTO.class);
        assertThat(channels.stream().map(ChannelDTO::getId).toList()).contains(publicChannelWhereMember.getId(), publicChannelWhereNotMember.getId(),
                privateChannelWhereMember.getId());

        // cleanup
        conversationRepository.deleteById(privateChannelWhereMember.getId());
        conversationRepository.deleteById(publicChannelWhereNotMember.getId());
        conversationRepository.deleteById(publicChannelWhereMember.getId());
        conversationRepository.deleteById(privateChannelWhereNotMember.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getCourseChannelsOverview_asCourseInstructor_canSeeAllPublicChannelsAndAllPrivateChannels() throws Exception {
        // given
        var publicChannelWhereMember = createChannel(true, TEST_PREFIX + "1");
        addUsersToConversation(publicChannelWhereMember.getId(), "student1");
        var publicChannelWhereNotMember = createChannel(true, TEST_PREFIX + "2");
        var privateChannelWhereMember = createChannel(false, TEST_PREFIX + "3");
        addUsersToConversation(privateChannelWhereMember.getId(), "student1");
        var privateChannelWhereNotMember = createChannel(false, TEST_PREFIX + "4");

        // then
        userUtilService.changeUser(testPrefix + "instructor2");
        var channels = assertThatDb(() -> request.getList("/api/communication/courses/" + exampleCourseId + "/channels/overview/for-instructor", HttpStatus.OK, ChannelDTO.class))
                .hasBeenCalledAtMostTimes(7);
        assertThat(channels).allMatch(ChannelDTO::getHasChannelModerationRights).noneMatch(ChannelDTO::getIsChannelModerator);
        assertThat(channels).filteredOn(channel -> channel.getId().equals(privateChannelWhereMember.getId())).singleElement()
                .satisfies(channel -> assertThat(channel.getNumberOfMembers()).isEqualTo(2));
        assertThat(channels.stream().map(ChannelDTO::getId).toList()).contains(publicChannelWhereMember.getId(), publicChannelWhereNotMember.getId(),
                privateChannelWhereMember.getId(), privateChannelWhereNotMember.getId());

        // cleanup
        conversationRepository.deleteById(privateChannelWhereMember.getId());
        conversationRepository.deleteById(publicChannelWhereNotMember.getId());
        conversationRepository.deleteById(publicChannelWhereMember.getId());
        conversationRepository.deleteById(privateChannelWhereNotMember.getId());
    }

    @ParameterizedTest
    @ValueSource(strings = { "student1", "tutor1", "instructor2" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getCoursePublicChannelsOverview_asNormalUser_canSeeAllPublicChannels(String userLogin) throws Exception {
        // given
        var publicChannelWhereMember = createChannel(true, TEST_PREFIX + "1");
        addUsersToConversation(publicChannelWhereMember.getId(), userLogin);
        var publicChannelWhereNotMember = createChannel(true, TEST_PREFIX + "2");
        var privateChannelWhereMember = createChannel(false, TEST_PREFIX + "3");
        addUsersToConversation(privateChannelWhereMember.getId(), userLogin);
        var privateChannelWhereNotMember = createChannel(false, TEST_PREFIX + "4");
        var courseWideChannelWhereMember = createCourseWideChannel(TEST_PREFIX + "5");
        addUsersToConversation(courseWideChannelWhereMember.getId(), userLogin);
        var courseWideChannelWhereNotMember = createCourseWideChannel(TEST_PREFIX + "6");
        var visibleLecture = lectureUtilService.createLecture(exampleCourse);
        var visibleLectureChannel = lectureUtilService.addLectureChannel(visibleLecture);

        // then
        userUtilService.changeUser(testPrefix + userLogin);
        var channels = request.getList("/api/communication/courses/" + exampleCourseId + "/channels/public-overview", HttpStatus.OK, ChannelIdAndNameDTO.class);
        assertThat(channels).hasSize(5);
        assertThat(channels.stream().map(ChannelIdAndNameDTO::id).toList()).contains(publicChannelWhereMember.getId(), publicChannelWhereNotMember.getId(),
                courseWideChannelWhereMember.getId(), courseWideChannelWhereNotMember.getId(), visibleLectureChannel.getId());

        // cleanup
        conversationRepository.deleteById(privateChannelWhereMember.getId());
        conversationRepository.deleteById(publicChannelWhereNotMember.getId());
        conversationRepository.deleteById(publicChannelWhereMember.getId());
        conversationRepository.deleteById(privateChannelWhereNotMember.getId());
        conversationRepository.deleteById(courseWideChannelWhereMember.getId());
        conversationRepository.deleteById(courseWideChannelWhereNotMember.getId());
        conversationRepository.deleteById(visibleLectureChannel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void overviewAudiencesPreservePrivateMembershipFacts() throws Exception {
        var publicChannel = createChannel(true, TEST_PREFIX + "audience-public");
        var privateMember = createChannel(false, TEST_PREFIX + "audience-member");
        var privateOther = createChannel(false, TEST_PREFIX + "audience-other");
        addUsersToConversation(privateMember.getId(), "tutor1", "instructor2");
        String base = "/api/communication/courses/" + exampleCourseId + "/channels/overview";
        for (String login : List.of("tutor1", "instructor2")) {
            userUtilService.changeUser(TEST_PREFIX + login);
            for (String suffix : List.of("", "/for-staff")) {
                var channels = request.getList(base + suffix, HttpStatus.OK, ChannelDTO.class);
                assertThat(channels).extracting(ChannelDTO::getId).contains(publicChannel.getId(), privateMember.getId()).doesNotContain(privateOther.getId());
                assertThat(channels).filteredOn(dto -> dto.getId().equals(privateMember.getId())).singleElement().satisfies(dto -> assertThat(dto.getIsMember()).isTrue());
                assertThat(channels).filteredOn(dto -> dto.getId().equals(publicChannel.getId())).singleElement().satisfies(dto -> assertThat(dto.getIsMember()).isFalse());
            }
        }
        var instructorChannels = request.getList(base + "/for-instructor", HttpStatus.OK, ChannelDTO.class);
        assertThat(instructorChannels).extracting(ChannelDTO::getId).contains(privateOther.getId());
        assertThat(instructorChannels).filteredOn(dto -> dto.getId().equals(privateOther.getId())).singleElement().satisfies(dto -> assertThat(dto.getIsMember()).isFalse());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void instructorOverviewShowsTheTutorialGroupAndItsMembers() throws Exception {
        String path = "/api/communication/courses/" + exampleCourseId + "/channels/overview/for-instructor";
        assertThat(request.getList(path, HttpStatus.OK, ChannelDTO.class)).isEmpty();

        var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        var group = tutorialGroupUtilService.createTutorialGroup(exampleCourseId, "Tutorial A", "Overview", 10, false, "Garching", Language.ENGLISH.name(), tutor, Set.of());
        var channel = tutorialGroupChannelManagementService.createChannelForTutorialGroup(tutorialGroupRepository.findByIdWithTeachingAssistantAndCourseElseThrow(group.getId()),
                true);
        var channels = assertThatDb(() -> request.getList(path, HttpStatus.OK, ChannelDTO.class)).hasBeenCalledAtMostTimes(7);
        assertThat(channels).singleElement().satisfies(dto -> {
            assertThat(dto.getId()).isEqualTo(channel.getId());
            assertThat(dto.getTutorialGroupId()).isEqualTo(group.getId());
            assertThat(dto.getTutorialGroupTitle()).isEqualTo(group.getTitle());
            assertThat(dto.getNumberOfMembers()).isOne();
        });
        tutorialGroupChannelManagementService.deleteTutorialGroupChannel(group.getId());
        tutorialGroupRepository.deleteById(group.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void overviewAudiencesPreserveVisibilityOfFutureLectures() throws Exception {
        var start = ZonedDateTime.now().plusDays(1);
        var exercise = textExerciseUtilService.createIndividualTextExercise(exampleCourse, start, start.plusHours(1), start.plusHours(2));
        var exerciseChannel = channelRepository.findById(createChannel(true, TEST_PREFIX + "exercise").getId()).orElseThrow();
        exerciseChannel.setExercise(exercise);
        channelRepository.save(exerciseChannel);
        var hidden = lectureUtilService.addLectureChannel(lectureUtilService.createLecture(exampleCourse, ZonedDateTime.now().plusDays(1), ZonedDateTime.now().plusDays(2)));
        var visible = lectureUtilService.addLectureChannel(lectureUtilService.createLecture(exampleCourse, ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(2)));
        String base = "/api/communication/courses/" + exampleCourseId + "/channels/overview";
        assertThat(request.getList(base, HttpStatus.OK, ChannelDTO.class)).extracting(ChannelDTO::getId).contains(hidden.getId(), visible.getId());
        assertThat(request.getList(base + "/for-staff", HttpStatus.OK, ChannelDTO.class)).extracting(ChannelDTO::getId).contains(hidden.getId(), visible.getId());
        var instructorChannels = assertThatDb(() -> request.getList(base + "/for-instructor", HttpStatus.OK, ChannelDTO.class)).hasBeenCalledAtMostTimes(8);
        assertThat(instructorChannels).extracting(ChannelDTO::getId).contains(hidden.getId(), visible.getId(), exerciseChannel.getId());
        assertThat(instructorChannels).filteredOn(channel -> channel.getSubType() == ChannelSubType.EXERCISE).singleElement().satisfies(channel -> {
            assertThat(channel.getSubTypeReferenceId()).isEqualTo(exercise.getId());
            assertThat(channel.getSubTypeReferenceStartDate().toEpochSecond()).isEqualTo(start.toEpochSecond());
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void allOverviewAudiencesRequireCourseMembershipAndCommunication() throws Exception {
        String base = "/api/communication/courses/" + exampleCourseId + "/channels/overview";
        var foreignCourse = courseUtilService.createCourse();
        for (String suffix : List.of("", "/for-staff", "/for-instructor")) {
            request.getList("/api/communication/courses/" + foreignCourse.getId() + "/channels/overview" + suffix, HttpStatus.FORBIDDEN, ChannelDTO.class);
        }
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.DISABLED);
        for (String suffix : List.of("", "/for-staff", "/for-instructor")) {
            request.getList(base + suffix, HttpStatus.FORBIDDEN, ChannelDTO.class);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void linkedChannelsDistinguishMissingCourseFromDisabledCommunication() throws Exception {
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.DISABLED);
        for (String resource : List.of("exercises", "lectures")) {
            String suffix = "/" + resource + "/1/channel";
            request.get("/api/communication/courses/" + Long.MAX_VALUE + suffix, HttpStatus.NOT_FOUND, ChannelDTO.class);
            request.get("/api/communication/courses/" + exampleCourseId + suffix, HttpStatus.FORBIDDEN, ChannelDTO.class);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getExerciseChannel_asCourseStudent_shouldGetExerciseChannel() throws Exception {
        Course course = courseRepository.findById(exampleCourseId).orElseThrow();
        var exercise = textExerciseUtilService.createIndividualTextExercise(course, ZonedDateTime.now(), ZonedDateTime.now().plusMinutes(7), ZonedDateTime.now().plusMinutes(14));
        var publicExerciseChannel = createChannel(true, TEST_PREFIX + "1");
        Channel channel = channelRepository.findById(publicExerciseChannel.getId()).orElseThrow();
        channel.setExercise(exercise);
        channelRepository.save(channel);
        addUsersToConversation(publicExerciseChannel.getId(), "student1");
        addUsersToConversation(publicExerciseChannel.getId(), "student2");

        assertParticipants(publicExerciseChannel.getId(), 3, "student1", "student2", "instructor1");

        // switch to student1
        userUtilService.changeUser(testPrefix + "student1");

        ChannelDTO exerciseChannel = assertThatDb(
                () -> request.get("/api/communication/courses/" + exampleCourseId + "/exercises/" + exercise.getId() + "/channel", HttpStatus.OK, ChannelDTO.class))
                .hasBeenCalledAtMostTimes(8);
        assertThat(exerciseChannel.getId()).isEqualTo(publicExerciseChannel.getId());
        assertThat(exerciseChannel.getSubTypeReferenceId()).isEqualTo(exercise.getId());
        assertThat(exerciseChannel.getSubType()).isEqualTo(ChannelSubType.EXERCISE);

        conversationRepository.deleteById(publicExerciseChannel.getId());
    }

    @ParameterizedTest
    @ValueSource(strings = { "instructor1", "student1" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void tutorialLectureChannelIsIncludedInMemberConversationsAndCanBeOpened(String login) throws Exception {
        var lectureToCreate = new LectureResource.SimpleLectureDTO(null, "Tutorial without groups", null, null, null, true, "tutorial-without-groups",
                CourseDTO.from(exampleCourse));
        var lecture = request.postWithResponseBody("/api/lecture/lectures", lectureToCreate, LectureResource.SimpleLectureDTO.class, HttpStatus.CREATED);
        Channel channel = channelRepository.findChannelByLectureId(lecture.id());
        userUtilService.changeUser(TEST_PREFIX + login);

        var overview = request.getList("/api/communication/courses/" + exampleCourseId + "/channels/overview", HttpStatus.OK, ChannelDTO.class);
        assertThat(overview).filteredOn(dto -> dto.getId().equals(channel.getId())).singleElement().satisfies(dto -> assertThat(dto.getIsMember()).isTrue());

        var conversations = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations", HttpStatus.OK, ConversationDTO.class);
        assertThat(conversations).filteredOn(dto -> dto.getId().equals(channel.getId())).singleElement().satisfies(dto -> assertThat(dto.getIsMember()).isTrue());
        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", channel.getId().toString());
        assertThat(request.getList("/api/communication/courses/" + exampleCourseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params)).isEmpty();
        request.patch("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/mark-as-read", null, HttpStatus.OK);
        var openedChannel = assertThatDb(
                () -> request.get("/api/communication/courses/" + exampleCourseId + "/lectures/" + lecture.id() + "/channel", HttpStatus.OK, ChannelDTO.class))
                .hasBeenCalledAtMostTimes(8);
        assertThat(openedChannel.getId()).isEqualTo(channel.getId());
        assertThat(openedChannel.getIsMember()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getExerciseAndLectureChannels_withoutChannelsReturnEmptyOkResponses() throws Exception {
        var now = ZonedDateTime.now();
        var exercise = textExerciseUtilService.createIndividualTextExercise(exampleCourse, now.minusDays(1), now.plusDays(1), now.plusDays(2));
        var lecture = lectureUtilService.createLecture(exampleCourse);

        request.performMvcRequest(get("/api/communication/courses/{courseId}/exercises/{exerciseId}/channel", exampleCourseId, exercise.getId())).andExpect(status().isOk())
                .andExpect(content().string(""));
        request.restoreSecurityContext();
        request.performMvcRequest(get("/api/communication/courses/{courseId}/lectures/{lectureId}/channel", exampleCourseId, lecture.getId())).andExpect(status().isOk())
                .andExpect(content().string(""));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getLectureChannel_asCourseStudent_IfNotParticipantYet() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        courseUtilService.enableMessagingForCourse(course);
        Lecture lecture = lectureUtilService.createLecture(course);
        Channel lectureChannel = lectureUtilService.addLectureChannel(lecture);

        queryInterceptor.startQueryCount();
        ChannelDTO returnedLectureChannel = request.get("/api/communication/courses/" + course.getId() + "/lectures/" + lecture.getId() + "/channel", HttpStatus.OK,
                ChannelDTO.class);

        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains("user_course_role") && !sql.contains("count(distinct")).singleElement()
                .satisfies(sql -> assertThat(sql).doesNotContain("password_hash"));
        assertThat(returnedLectureChannel).isNotNull();
        assertThat(returnedLectureChannel.getId()).isEqualTo(lectureChannel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getExerciseChannel_asCourseStudent_IfNotParticipantYet() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        courseUtilService.enableMessagingForCourse(course);
        TextExercise exercise = textExerciseUtilService.createIndividualTextExercise(course, ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(1),
                ZonedDateTime.now().plusDays(1));
        Channel exerciseChannel = conversationUtilService.addChannelToExercise(exercise);

        queryInterceptor.startQueryCount();
        ChannelDTO returnedExerciseChannel = request.get("/api/communication/courses/" + course.getId() + "/exercises/" + exercise.getId() + "/channel", HttpStatus.OK,
                ChannelDTO.class);

        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains("user_course_role") && !sql.contains("count(distinct")).singleElement()
                .satisfies(sql -> assertThat(sql).doesNotContain("password_hash"));
        assertThat(returnedExerciseChannel).isNotNull();
        assertThat(returnedExerciseChannel.getId()).isEqualTo(exerciseChannel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getExerciseChannel_exerciseOfAnotherCourse_shouldBeRejected() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        courseUtilService.enableMessagingForCourse(course);
        TextExercise exercise = textExerciseUtilService.createIndividualTextExercise(course, ZonedDateTime.now().minusDays(1), ZonedDateTime.now().plusDays(1),
                ZonedDateTime.now().plusDays(1));
        conversationUtilService.addChannelToExercise(exercise);

        // the path names the course of the user, but the exercise belongs to another course
        request.get("/api/communication/courses/" + exampleCourseId + "/exercises/" + exercise.getId() + "/channel", HttpStatus.BAD_REQUEST, ChannelDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createChannel_announcementChannelAsTutor_shouldBeForbidden() throws Exception {
        var channelDTO = new ChannelDTO();
        channelDTO.setName(TEST_PREFIX + "announce");
        channelDTO.setIsPublic(true);
        channelDTO.setIsAnnouncementChannel(true);
        channelDTO.setDescription("announcements");
        channelDTO.setIsCourseWide(true);

        request.postWithResponseBody("/api/communication/courses/" + exampleCourseId + "/channels", channelDTO, ChannelDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createChannel_courseWideNotifiesMembersButSkipsCreator() throws Exception {
        var channel = new ChannelDTO();
        channel.setName(TEST_PREFIX + "wide");
        channel.setIsPublic(true);
        channel.setIsAnnouncementChannel(false);
        channel.setIsCourseWide(true);
        var creator = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var existing = courseNotificationRepository.findAll().stream().map(CourseNotification::getId).collect(Collectors.toSet());

        var created = request.postWithResponseBody("/api/communication/courses/" + exampleCourseId + "/channels", channel, ChannelDTO.class, HttpStatus.CREATED);

        assertThat(created.getIsCourseWide()).isTrue();
        var notifications = courseNotificationRepository.findAll().stream()
                .filter(notification -> !existing.contains(notification.getId()) && notification.getCourse().getId().equals(exampleCourseId) && notification.getType() == 19)
                .toList();
        assertThat(notifications).singleElement().satisfies(notification -> {
            var statuses = userCourseNotificationStatusRepository.findAllByCourseNotificationId(notification.getId());
            assertThat(statuses).extracting(status -> status.getUser().getId()).contains(student.getId()).doesNotContain(creator.getId()).doesNotHaveDuplicates();
        });
        conversationRepository.deleteById(created.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createChannel_announcementChannelAsInstructor_shouldCreateChannel() throws Exception {
        var channelDTO = new ChannelDTO();
        channelDTO.setName(TEST_PREFIX + "announce");
        channelDTO.setIsPublic(true);
        channelDTO.setIsAnnouncementChannel(true);
        channelDTO.setDescription("announcements");
        channelDTO.setIsCourseWide(false);

        var created = request.postWithResponseBody("/api/communication/courses/" + exampleCourseId + "/channels", channelDTO, ChannelDTO.class, HttpStatus.CREATED);
        assertThat(created.getIsAnnouncementChannel()).isTrue();
        conversationRepository.deleteById(created.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getLectureChannel_asCourseStudent_shouldGetLectureChannel() throws Exception {
        Course course = courseRepository.findById(exampleCourseId).orElseThrow();
        Lecture lecture = new Lecture();
        lecture.setDescription("Test Lecture");
        lecture.setCourse(course);
        lecture = lectureRepository.save(lecture);
        var publicLectureChannel = createChannel(true, TEST_PREFIX + "1");
        Channel channel = channelRepository.findById(publicLectureChannel.getId()).orElseThrow();
        channel.setLecture(lecture);
        channelRepository.save(channel);
        addUsersToConversation(publicLectureChannel.getId(), "student1");
        addUsersToConversation(publicLectureChannel.getId(), "student2");

        assertParticipants(publicLectureChannel.getId(), 3, "student1", "student2", "instructor1");

        userUtilService.changeUser(testPrefix + "student1");

        ChannelDTO lectureChannel = request.get("/api/communication/courses/" + exampleCourseId + "/lectures/" + lecture.getId() + "/channel", HttpStatus.OK, ChannelDTO.class);
        assertThat(lectureChannel.getId()).isEqualTo(publicLectureChannel.getId());
        assertThat(lectureChannel.getSubTypeReferenceId()).isEqualTo(lecture.getId());
        assertThat(lectureChannel.getSubType()).isEqualTo(ChannelSubType.LECTURE);

        conversationRepository.deleteById(publicLectureChannel.getId());
        lectureRepository.deleteById(lecture.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void createFeedbackChannel_asStudent_shouldReturnForbidden() throws Exception {
        Course course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        ProgrammingExercise programmingExercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(course);

        ChannelDTO channelDTO = new ChannelDTO();
        channelDTO.setName("feedback-channel");
        channelDTO.setDescription("Discussion channel for feedback");
        channelDTO.setIsPublic(true);
        channelDTO.setIsAnnouncementChannel(false);
        channelDTO.setIsCourseWide(false);

        FeedbackChannelRequestDTO feedbackChannelRequest = new FeedbackChannelRequestDTO(channelDTO, List.of("Sample feedback text"), "Sample testName");

        String BASE_ENDPOINT = "api/communication/courses/{courseId}/exercises/{exerciseId}/feedback-channel";

        request.postWithoutResponseBody(BASE_ENDPOINT.replace("{courseId}", course.getId().toString()).replace("{exerciseId}", programmingExercise.getId().toString()),
                feedbackChannelRequest, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createFeedbackChannel_asInstructor_shouldCreateChannel() throws Exception {
        long courseId = exampleCourseId;
        long exerciseId = 1L;
        ChannelDTO channelDTO = new ChannelDTO();
        channelDTO.setName("feedback-channel");
        channelDTO.setDescription("Discussion channel for feedback");
        channelDTO.setIsPublic(true);
        channelDTO.setIsAnnouncementChannel(false);
        channelDTO.setIsCourseWide(false);

        FeedbackChannelRequestDTO feedbackChannelRequest = new FeedbackChannelRequestDTO(channelDTO, List.of("Sample feedback text"), "Sample testName");

        String BASE_ENDPOINT = "/api/communication/courses/{courseId}/exercises/{exerciseId}/feedback-channel";

        var httpResponse = request.performMvcRequest(
                post(BASE_ENDPOINT, courseId, exerciseId).contentType(MediaType.APPLICATION_JSON).content(request.getObjectMapper().writeValueAsString(feedbackChannelRequest)))
                .andExpect(status().isCreated()).andReturn().getResponse();
        request.restoreSecurityContext();
        var response = request.getObjectMapper().readValue(httpResponse.getContentAsString(), ChannelDTO.class);

        assertThat(response).isNotNull();
        assertThat(httpResponse.getHeader(HttpHeaders.LOCATION)).isEqualTo("/api/channels/" + response.getId());
        assertThat(response.getName()).isEqualTo("feedback-channel");
        assertThat(response.getDescription()).isEqualTo("Discussion channel for feedback");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void createFeedbackChannel_asEditor_announcementChannelShouldReturnForbidden() throws Exception {
        ChannelDTO channelDTO = new ChannelDTO();
        channelDTO.setName("feedback-announcements");
        channelDTO.setDescription("Announcements about feedback");
        channelDTO.setIsPublic(true);
        channelDTO.setIsAnnouncementChannel(true);
        channelDTO.setIsCourseWide(false);

        FeedbackChannelRequestDTO feedbackChannelRequest = new FeedbackChannelRequestDTO(channelDTO, List.of("Sample feedback text"), "Sample testName");

        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/exercises/1/feedback-channel", feedbackChannelRequest, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldMarkAllChannelsAsReadWhenCallingResource() throws Exception {
        // ensure there exist at least two channel with unread messages in the course
        createChannel(true, "channel1");
        createChannel(true, "channel2");
        List<Channel> channels = channelRepository.findChannelsByCourseId(exampleCourseId);
        channels.forEach(channel -> {
            addUsersToConversation(channel.getId(), "instructor1");
            conversationParticipantRepository.findConversationParticipantsByConversationId(channel.getId()).forEach(conversationParticipant -> {
                conversationParticipant.setUnreadMessagesCount(1L);
                conversationParticipantRepository.save(conversationParticipant);
            });
        });

        User instructor1 = userTestRepository.getUser();
        request.performMvcRequest(post("/api/communication/courses/{courseId}/channels/mark-as-read", exampleCourseId)).andExpect(status().isOk()).andExpect(content().string(""));
        request.restoreSecurityContext();
        List<Channel> updatedChannels = channelRepository.findChannelsByCourseId(exampleCourseId);
        updatedChannels.forEach(channel -> await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> {
            var participant = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(channel.getId(), instructor1.getId());
            assertThat(participant).isPresent().get().extracting(ConversationParticipant::getUnreadMessagesCount).isEqualTo(0L);
        }));

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void markAllChannelsAsRead_sendsTheReadConversationsOnlyToTheRequestingUser() throws Exception {
        Channel joined = conversationUtilService.createCourseWideChannel(exampleCourse, "joined");
        conversationUtilService.addParticipantToConversation(joined, TEST_PREFIX + "student1");
        conversationUtilService.addParticipantToConversation(joined, TEST_PREFIX + "student2");
        Channel notYetAccessed = conversationUtilService.createCourseWideChannel(exampleCourse, "not-yet-accessed");
        User student = userTestRepository.getUser();

        request.postWithoutLocation("/api/communication/courses/" + exampleCourseId + "/channels/mark-as-read", null, HttpStatus.OK, null);

        ArgumentCaptor<ConversationReadDTO> sent = ArgumentCaptor.forClass(ConversationReadDTO.class);
        verify(websocketMessagingService).sendMessageToUser(eq(student.getLogin()),
                userTopic("/topic/communication/courses/" + exampleCourseId + "/conversations/user/" + student.getId() + "/read"), sent.capture());
        // every conversation of the student in the course is read now, including the channel whose participant the request created
        assertThat(sent.getValue().conversationIds()).contains(joined.getId(), notYetAccessed.getId())
                .containsExactlyInAnyOrderElementsOf(conversationParticipantRepository.findConversationIdsByUserIdAndCourseId(student.getId(), exampleCourseId));
        verify(websocketMessagingService, never()).sendMessageToUser(not(eq(student.getLogin())), any(WebsocketUserDestination.class), any(ConversationReadDTO.class));
    }

    /**
     * Creates a channel service in which another request changes the channel right after the service has read it for the first time.
     */
    private ChannelService channelServiceWithChangeAfterRead(Long channelId, SearchableEntityWeaviateService searchIndex, Runnable otherRequest) {
        ChannelRepository repository = mock(ChannelRepository.class, delegatesTo(channelRepository));
        doAnswer(_ -> {
            var channel = channelRepository.findByIdElseThrow(channelId);
            otherRequest.run();
            return channel;
        }).doAnswer(_ -> channelRepository.findByIdElseThrow(channelId)).when(repository).findByIdElseThrow(channelId);
        return new ChannelService(conversationParticipantRepository, repository, conversationService, userRepository, mock(StudentParticipationRepository.class),
                Optional.of(searchIndex));
    }

    private static void verifyRemovedFromSearchIndex(SearchableEntityWeaviateService searchIndex, Long channelId) {
        verify(searchIndex).deleteEntityAsync(SearchableEntitySchema.TypeValues.CHANNEL, channelId);
        verify(searchIndex, never()).upsertChannelAsync(any());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void archivingAndUnarchivingKeepsTheOtherColumns() throws Exception {
        var channel = createChannel(true, TEST_PREFIX + "1");
        var searchIndex = mock(SearchableEntityWeaviateService.class);

        channelRepository.updateNameDescriptionAndTopic(channel.getId(), TEST_PREFIX + "2", "new description", "new topic");
        channelRepository.updateIsPublic(channel.getId(), false);
        channelServiceWithChangeAfterRead(channel.getId(), searchIndex, () -> {
        }).archiveChannel(channel.getId());
        assertChannelProperties(channel.getId(), TEST_PREFIX + "2", "new topic", "new description", false, true);
        verifyRemovedFromSearchIndex(searchIndex, channel.getId());

        channelRepository.updateIsPublic(channel.getId(), true);
        channelServiceWithChangeAfterRead(channel.getId(), searchIndex, () -> {
        }).unarchiveChannel(channel.getId());
        assertChannelProperties(channel.getId(), TEST_PREFIX + "2", "new topic", "new description", true, false);
        verify(searchIndex).upsertChannelAsync(ChannelSearchableEntityDTO.fromChannel(channelRepository.findByIdElseThrow(channel.getId())));

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void archivingAnArchivedChannelDoesNotNotifyAgain() throws Exception {
        var channel = createChannel(true, TEST_PREFIX);
        var searchIndex = mock(SearchableEntityWeaviateService.class);

        var channelService = channelServiceWithChangeAfterRead(channel.getId(), searchIndex, () -> {
        });
        channelRepository.updateIsArchived(channel.getId(), true);

        channelService.archiveChannel(channel.getId());

        verifyNoParticipantTopicWebsocketSent();
        verifyNoInteractions(searchIndex);

        // a deleted channel is not reported as archived
        conversationRepository.deleteById(channel.getId());
        assertThatExceptionOfType(EntityNotFoundException.class).isThrownBy(() -> channelService.archiveChannel(channel.getId()));
        assertThatExceptionOfType(EntityNotFoundException.class).isThrownBy(() -> channelService.unarchiveChannel(channel.getId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updatingAChannelKeepsChangesMadeMeanwhile() throws Exception {
        var channel = createChannel(true, TEST_PREFIX + "1");
        var searchIndex = mock(SearchableEntityWeaviateService.class);
        var updateDTO = new ChannelDTO();
        updateDTO.setTopic("new topic");

        channelServiceWithChangeAfterRead(channel.getId(), searchIndex, () -> {
            channelRepository.updateIsPublic(channel.getId(), false);
            channelRepository.updateNameDescriptionAndTopic(channel.getId(), TEST_PREFIX + "2", "new description", null);
        }).updateChannel(channel.getId(), exampleCourseId, updateDTO);

        assertChannelProperties(channel.getId(), TEST_PREFIX + "2", "new topic", "new description", false, false);
        // a channel that became private must not be found by users who are not in it
        verifyRemovedFromSearchIndex(searchIndex, channel.getId());

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void changingThePrivacyKeepsTheOtherColumns() throws Exception {
        var channel = createChannel(false, TEST_PREFIX + "1");
        var searchIndex = mock(SearchableEntityWeaviateService.class);

        channelServiceWithChangeAfterRead(channel.getId(), searchIndex, () -> {
            channelRepository.updateIsArchived(channel.getId(), true);
            channelRepository.updateNameDescriptionAndTopic(channel.getId(), TEST_PREFIX + "2", "new description", "new topic");
        }).toggleChannelPrivacy(channel.getId());

        assertChannelProperties(channel.getId(), TEST_PREFIX + "2", "new topic", "new description", true, true);
        verifyRemovedFromSearchIndex(searchIndex, channel.getId());

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldToggleChannelPrivacy() throws Exception {
        var initialChannel = createChannel(true, TEST_PREFIX + "togglePrivacy");
        assertThat(initialChannel.getIsPublic()).isTrue();

        // Toggle privacy
        MultiValueMap<String, String> emptyParams = new LinkedMultiValueMap<>();
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + initialChannel.getId() + "/toggle-privacy", HttpStatus.OK, emptyParams);
        var updatedChannelStep1 = channelRepository.findByIdElseThrow(initialChannel.getId());
        assertThat(updatedChannelStep1.getIsPublic()).isFalse();

        // Toggle privacy again
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + initialChannel.getId() + "/toggle-privacy", HttpStatus.OK, emptyParams);
        var updatedChannelStep2 = channelRepository.findByIdElseThrow(initialChannel.getId());
        assertThat(updatedChannelStep2.getIsPublic()).isTrue();

        // cleanup
        conversationRepository.deleteById(initialChannel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldSendNotificationWhenUserIsRegisteredAndFeatureEnabled() throws Exception {
        var channel = createChannel(true, TEST_PREFIX + "notification");

        userUtilService.changeUser(testPrefix + "instructor1");
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + "/register",
                List.of(testPrefix + "student1", testPrefix + "student2"), HttpStatus.OK);

        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> {
            List<CourseNotification> notifications = courseNotificationRepository.findAll();

            boolean hasAddedToChannelNotification = notifications.stream().filter(notification -> notification.getCourse().getId().equals(exampleCourseId))
                    .anyMatch(notification -> notification.getType() == 19);

            assertThat(hasAddedToChannelNotification).isTrue();
        });

        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldSendNotificationWhenUserIsRemovedAndFeatureEnabled() throws Exception {
        var channel = createChannel(true, TEST_PREFIX + "notification");
        addUsersToConversation(channel.getId(), "student1", "student2");

        userUtilService.changeUser(testPrefix + "instructor1");
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + "/deregister",
                List.of(testPrefix + "student1", testPrefix + "student2"), HttpStatus.OK);

        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> {
            List<CourseNotification> notifications = courseNotificationRepository.findAll();

            boolean hasRemovedFromChannelNotification = notifications.stream().filter(notification -> notification.getCourse().getId().equals(exampleCourseId))
                    .anyMatch(notification -> notification.getType() == 20);

            assertThat(hasRemovedFromChannelNotification).isTrue();
        });

        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldOnlyNotifyTheRemovedParticipantsWhenLoginsOfNoParticipantsAreDeregistered() throws Exception {
        var channel = createChannel(true, TEST_PREFIX + "notification");
        addUsersToConversation(channel.getId(), "student1");
        Set<Long> notificationsBefore = removedFromChannelNotificationIds();

        userUtilService.changeUser(testPrefix + "instructor1");
        // student2 belongs to the course without being a participant of the channel
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + "/deregister",
                List.of(testPrefix + "student1", testPrefix + "student2"), HttpStatus.OK);

        assertUserAreNotConversationMembers(channel.getId(), "student1", "student2");
        long removedUserId = userRepository.findOneByLogin(testPrefix + "student1").orElseThrow().getId();
        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> {
            Set<Long> newNotifications = removedFromChannelNotificationIds();
            newNotifications.removeAll(notificationsBefore);
            assertThat(newNotifications).hasSize(1);
            Set<Long> recipientIds = userCourseNotificationStatusRepository.findAllByCourseNotificationId(newNotifications.iterator().next()).stream()
                    .map(status -> status.getUser().getId()).collect(Collectors.toSet());
            assertThat(recipientIds).containsExactly(removedUserId);
        });

        conversationRepository.deleteById(channel.getId());
    }

    private Set<Long> removedFromChannelNotificationIds() {
        return courseNotificationRepository.findAll().stream().filter(notification -> notification.getCourse().getId().equals(exampleCourseId) && notification.getType() == 20)
                .map(CourseNotification::getId).collect(Collectors.toCollection(HashSet::new));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void shouldSentNotificationWhenChannelIsAndFeatureEnabled() throws Exception {
        var channel = createChannel(true, TEST_PREFIX + "notification");
        addUsersToConversation(channel.getId(), "student1", "student2");

        request.delete("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId(), HttpStatus.OK);

        await().atMost(5, TimeUnit.SECONDS).untilAsserted(() -> {
            List<CourseNotification> notifications = courseNotificationRepository.findAll();

            boolean hasChannelDeletedNotification = notifications.stream().filter(notification -> notification.getCourse().getId().equals(exampleCourseId))
                    .anyMatch(notification -> notification.getType() == 18);

            assertThat(hasChannelDeletedNotification).isTrue();
        });
    }

    private void testArchivalChangeWorks(ChannelDTO channel, boolean isPublicChannel, boolean shouldArchive) throws Exception {
        // prepare channel in db
        if (shouldArchive) {
            this.unArchiveChannel(channel.getId());
        }
        else {
            this.archiveChannel(channel.getId());
        }
        var postfix = shouldArchive ? "/archive" : "/unarchive";
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + postfix, HttpStatus.OK, new LinkedMultiValueMap<>());
        this.assertChannelProperties(channel.getId(), channel.getName(), channel.getTopic(), channel.getDescription(), isPublicChannel, shouldArchive);
        verifyMultipleParticipantTopicWebsocketSent(CommunicationCrudAction.UPDATE, channel.getId(), "instructor1", "tutor1");
        verifyNoParticipantTopicWebsocketSentExceptAction(CommunicationCrudAction.UPDATE);
        resetWebsocketMock();
    }

    private void testRegisterAndDeregisterUserWorks(ChannelDTO channel, boolean shouldRegister) throws Exception {
        // prepare channel in db
        if (shouldRegister) {
            this.removeUsersFromConversation(channel.getId(), "student1", "student2");
        }
        else {
            this.addUsersToConversation(channel.getId(), "student1", "student2");
        }
        var postfix = shouldRegister ? "/register" : "/deregister";

        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + postfix,
                List.of(testPrefix + "student1", testPrefix + "student2"), HttpStatus.OK);
        if (shouldRegister) {
            assertUsersAreConversationMembers(channel.getId(), "student1", "student2");
        }
        else {
            assertUserAreNotConversationMembers(channel.getId(), "student1", "student2");
        }
        verifyMultipleParticipantTopicWebsocketSent(CommunicationCrudAction.UPDATE, channel.getId(), "instructor1", "tutor1");
        if (shouldRegister) {
            verifyMultipleParticipantTopicWebsocketSent(CommunicationCrudAction.CREATE, channel.getId(), "student1", "student2");
            verifyNoParticipantTopicWebsocketSentExceptAction(CommunicationCrudAction.UPDATE, CommunicationCrudAction.CREATE);
        }
        else {
            verifyMultipleParticipantTopicWebsocketSent(CommunicationCrudAction.DELETE, channel.getId(), "student1", "student2");
            verifyNoParticipantTopicWebsocketSentExceptAction(CommunicationCrudAction.UPDATE, CommunicationCrudAction.DELETE);
        }
        resetWebsocketMock();
    }

    private void testGrantRevokeChannelModeratorRoleWorks(ChannelDTO channel, boolean shouldGrant) throws Exception {
        // prepare channel in db
        if (shouldGrant) {
            this.revokeChannelModeratorRole(channel.getId(), "student1");
            this.revokeChannelModeratorRole(channel.getId(), "student2");
        }
        else {
            this.grantChannelModeratorRole(channel.getId(), "student1");
            this.grantChannelModeratorRole(channel.getId(), "student2");
        }
        var postfix = shouldGrant ? "/grant-channel-moderator" : "/revoke-channel-moderator";

        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + postfix,
                List.of(testPrefix + "student1", testPrefix + "student2"), HttpStatus.OK);
        if (shouldGrant) {
            assertUsersAreChannelModerators(channel.getId(), "student1", "student2");
        }
        else {
            assertUserAreNotChannelModerators(channel.getId(), "student1", "student2");
        }
        verifyMultipleParticipantTopicWebsocketSent(CommunicationCrudAction.UPDATE, channel.getId(), "instructor1", "tutor1");
        verifyNoParticipantTopicWebsocketSentExceptAction(CommunicationCrudAction.UPDATE);
        resetWebsocketMock();
    }

    private void expectArchivalChangeForbidden(ChannelDTO channel, boolean isPublicChannel, boolean shouldArchive) throws Exception {
        // prepare channel in db
        if (shouldArchive) {
            this.unArchiveChannel(channel.getId());
        }
        else {
            this.archiveChannel(channel.getId());
        }
        var postfix = shouldArchive ? "/archive" : "/unarchive";
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + postfix, HttpStatus.FORBIDDEN,
                new LinkedMultiValueMap<>());
        this.assertChannelProperties(channel.getId(), channel.getName(), channel.getTopic(), channel.getDescription(), isPublicChannel, !shouldArchive);
        verifyNoParticipantTopicWebsocketSent();
        resetWebsocketMock();
    }

    private void expectGrantRevokeChannelModeratorRoleForbidden(ChannelDTO channel, boolean shouldGrant) throws Exception {
        // prepare channel in db
        var postfix = shouldGrant ? "/grant-channel-moderator" : "/revoke-channel-moderator";
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + postfix,
                List.of(testPrefix + "student1", testPrefix + "student2"), HttpStatus.FORBIDDEN);
    }

    private void expectRegisterDeregisterForbidden(ChannelDTO channel, boolean shouldRegister) throws Exception {
        // prepare channel in db
        var postfix = shouldRegister ? "/register" : "/deregister";
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId() + postfix,
                List.of(testPrefix + "student1", testPrefix + "student2"), HttpStatus.FORBIDDEN);
    }

    private void expectCreateBadRequest(ChannelDTO channelDTO) throws Exception {
        request.postWithResponseBody("/api/communication/courses/" + exampleCourseId + "/channels", channelDTO, ChannelDTO.class, HttpStatus.BAD_REQUEST);
    }

    private void expectCreateForbidden(ChannelDTO channelDTO) throws Exception {
        request.postWithResponseBody("/api/communication/courses/" + exampleCourseId + "/channels", channelDTO, ChannelDTO.class, HttpStatus.FORBIDDEN);
    }

    private void expectDeleteForbidden(Long channelId) throws Exception {
        request.delete("/api/communication/courses/" + exampleCourseId + "/channels/" + channelId, HttpStatus.FORBIDDEN);
    }

    private void expectUpdateForbidden(Long channelId, ChannelDTO updateDTO) throws Exception {
        request.putWithResponseBody("/api/communication/courses/" + exampleCourseId + "/channels/" + channelId, updateDTO, ChannelDTO.class, HttpStatus.FORBIDDEN);
    }

    private void assertChannelProperties(Long channelId, String name, String topic, String description, Boolean isPublic, Boolean isArchived) {
        var channel = channelRepository.findById(channelId).orElseThrow();
        assertThat(channel.getName()).isEqualTo(name);
        assertThat(channel.getTopic()).isEqualTo(topic);
        assertThat(channel.getDescription()).isEqualTo(description);
        assertThat(channel.getIsPublic()).isEqualTo(isPublic);
        assertThat(channel.getIsArchived()).isEqualTo(isArchived);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void changingMultipleChannelMembersKeepsTheCreatorAndOtherMembershipsIntact() throws Exception {
        var channel = createChannel(false, TEST_PREFIX);
        var other = createChannel(true, TEST_PREFIX + "other");
        String[] members = { "student1", "student2", "tutor1", "tutor2", "editor1", "instructor2" };
        var logins = Arrays.stream(members).map(login -> TEST_PREFIX + login).toList();
        addUsersToConversation(channel.getId(), members);
        addUsersToConversation(other.getId(), members);
        String url = "/api/communication/courses/" + exampleCourseId + "/channels/" + channel.getId();

        var studentId = userUtilService.getUserByLogin(TEST_PREFIX + "student1").getId();
        var preferences = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(channel.getId(), studentId).orElseThrow();
        preferences.setIsMuted(true);
        preferences.setIsFavorite(true);
        preferences.setUnreadMessagesCount(7L);
        conversationParticipantRepository.saveAndFlush(preferences);

        queryInterceptor.startQueryCount();
        request.postWithoutResponseBody(url + "/grant-channel-moderator", logins, HttpStatus.OK);
        assertBatchedMembershipChange("update conversation_participant ", 10);
        assertUsersAreChannelModerators(channel.getId(), members);
        assertUserAreNotChannelModerators(other.getId(), members);

        queryInterceptor.startQueryCount();
        request.postWithoutResponseBody(url + "/revoke-channel-moderator", logins, HttpStatus.OK);
        assertBatchedMembershipChange("update conversation_participant ", 10);
        assertUserAreNotChannelModerators(channel.getId(), members);
        assertUsersAreChannelModerators(channel.getId(), "instructor1");
        var reloaded = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(channel.getId(), studentId).orElseThrow();
        assertThat(reloaded.getIsMuted()).isTrue();
        assertThat(reloaded.getIsFavorite()).isTrue();
        assertThat(reloaded.getUnreadMessagesCount()).isEqualTo(7L);

        queryInterceptor.startQueryCount();
        request.postWithoutResponseBody(url + "/deregister", logins, HttpStatus.OK);
        assertBatchedMembershipChange("delete from conversation_participant ", 13);
        assertUserAreNotConversationMembers(channel.getId(), members);
        assertUsersAreConversationMembers(channel.getId(), "instructor1");
        assertUsersAreConversationMembers(other.getId(), members);
    }

    private void assertBatchedMembershipChange(String operation, int maxReads) {
        var statements = queryInterceptor.getStatements();
        assertThat(statements).filteredOn(sql -> sql.startsWith(operation)).singleElement().asString().contains("user_id in (", "conversation_id=");
        assertThat(statements).filteredOn(sql -> sql.contains(" from jhi_user ") && sql.contains(".login=?")).hasSizeLessThanOrEqualTo(1);
        assertThat(statements).filteredOn(sql -> sql.startsWith("select ") && !sql.contains(" from lti_platform_configuration ")).hasSizeLessThanOrEqualTo(maxReads);
    }
}
