package de.tum.cit.aet.artemis.communication;

import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.userTopic;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.AdditionalMatchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.util.UserFactory;
import de.tum.cit.aet.artemis.communication.domain.ConversationParticipant;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.domain.conversation.ChatListEntry;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation;
import de.tum.cit.aet.artemis.communication.dto.AnswerPostResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.ChannelDTO;
import de.tum.cit.aet.artemis.communication.dto.ChannelIdAndNameDTO;
import de.tum.cit.aet.artemis.communication.dto.ConversationDTO;
import de.tum.cit.aet.artemis.communication.dto.ConversationReadDTO;
import de.tum.cit.aet.artemis.communication.dto.ConversationUserDTO;
import de.tum.cit.aet.artemis.communication.dto.CreateAnswerPostDTO;
import de.tum.cit.aet.artemis.communication.dto.GroupChatDTO;
import de.tum.cit.aet.artemis.communication.dto.OneToOneChatCreationDTO;
import de.tum.cit.aet.artemis.communication.dto.OneToOneChatDTO;
import de.tum.cit.aet.artemis.communication.dto.ParentPostDTO;
import de.tum.cit.aet.artemis.communication.dto.PostResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.ResponsibleUserDTO;
import de.tum.cit.aet.artemis.communication.repository.AnswerPostRepository;
import de.tum.cit.aet.artemis.communication.repository.conversation.GroupChatRepository;
import de.tum.cit.aet.artemis.communication.service.conversation.ConversationService;
import de.tum.cit.aet.artemis.communication.test_repository.ReactionTestRepository;
import de.tum.cit.aet.artemis.communication.util.ConversationUtilService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.security.websocket.WebsocketUserDestination;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;
import de.tum.cit.aet.artemis.tutorialgroup.test_repository.TutorialGroupTestRepository;
import de.tum.cit.aet.artemis.tutorialgroup.util.TutorialGroupUtilService;

class ConversationIntegrationTest extends AbstractConversationTest {

    private static final String TEST_PREFIX = "cvtest";

    @Autowired
    private ReactionTestRepository reactionRepository;

    @Autowired
    private AnswerPostRepository answerPostRepository;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private ConversationUtilService conversationUtilService;

    @Autowired
    private ConversationService conversationService;

    @Autowired
    private GroupChatRepository groupChatRepository;

    @Autowired
    private TutorialGroupUtilService tutorialGroupUtilService;

    @Autowired
    private TutorialGroupTestRepository tutorialGroupRepository;

    private List<User> users = List.of();

    @BeforeEach
    @Override
    void setupTestScenario() throws Exception {
        super.setupTestScenario();
        users = userUtilService.addUsers(TEST_PREFIX, 1, 1, 1, 1);
        if (userRepository.findOneByLogin(testPrefix + "student42").isEmpty()) {
            User student42 = UserFactory.generateActivatedUser(testPrefix + "student42");
            userRepository.save(student42);

            users.add(student42);
        }
        userUtilService.enrollPrefixedUsersInCourse(exampleCourse, TEST_PREFIX);
    }

    @Override
    String getTestPrefix() {
        return TEST_PREFIX;
    }

    @ParameterizedTest
    @MethodSource("courseConfigurationProvider")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getConversationsOfUser_messagingFeatureDeactivated_shouldReturnForbidden(CourseInformationSharingConfiguration courseInformationSharingConfiguration,
            HttpStatus expectedStatus) throws Exception {
        setCourseInformationSharingConfiguration(courseInformationSharingConfiguration);

        request.getList("/api/communication/courses/" + exampleCourseId + "/conversations", expectedStatus, ConversationDTO.class);

        // active messaging again
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getConversationsOfUser_shouldReturnConversationsWhereMember() throws Exception {
        // given
        var channel = createChannel(false, TEST_PREFIX + "1");
        addUsersToConversation(channel.getId(), "tutor1");
        var groupChat = createGroupChat("tutor1", "student1");
        hideConversation(groupChat.getId(), "tutor1");
        var oneToOneChat = request.postWithResponseBody("/api/communication/courses/" + exampleCourseId + "/one-to-one-chats",
                new OneToOneChatCreationDTO(null, testPrefix + "tutor1"), OneToOneChatDTO.class, HttpStatus.CREATED);
        var post = this.postInConversation(oneToOneChat.getId(), "instructor1");
        // updateLastMessageDateAsync runs in a separate thread; wait for it to commit before
        // querying conversations so the oneToOneChat.lastMessageDate IS NOT NULL condition is met
        await().atMost(30, TimeUnit.SECONDS).until(() -> conversationRepository.findByIdElseThrow(oneToOneChat.getId()).getLastMessageDate() != null);
        this.resetWebsocketMock();
        favoriteConversation(oneToOneChat.getId(), "tutor1");
        var channel2 = createChannel(false, TEST_PREFIX + "2");

        // then
        userUtilService.changeUser(testPrefix + "tutor1");
        queryInterceptor.startQueryCount();
        var convOfUsers = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations", HttpStatus.OK, ConversationDTO.class);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from conversation ") && sql.contains(" join user_course_role ")).hasSize(1);
        assertThat(convOfUsers).hasSize(3); // the channel2 is not returned because the user is not a member
        assertThat(convOfUsers).extracting(ConversationDTO::getId).containsExactlyInAnyOrder(channel.getId(), groupChat.getId(), oneToOneChat.getId());
        for (var conv : convOfUsers) {
            if (conv.getId().equals(channel.getId())) {
                assertThat(conv.getIsFavorite()).isFalse();
                assertThat(conv.getIsHidden()).isFalse();
            }
            else if (conv.getId().equals(groupChat.getId())) {
                var convAsGroupChat = (GroupChatDTO) conv;
                assertThat(convAsGroupChat.getMembers()).isEqualTo(groupChat.getMembers());
                assertThat(conv.getNumberOfMembers()).isEqualTo(3);
                assertThat(conv.getIsFavorite()).isFalse();
                assertThat(conv.getIsHidden()).isTrue();
            }
            else if (conv.getId().equals(oneToOneChat.getId())) {
                var convAsOneToOneChat = (OneToOneChatDTO) conv;
                assertThat(convAsOneToOneChat.getMembers()).isEqualTo(oneToOneChat.getMembers());
                assertThat(conv.getNumberOfMembers()).isEqualTo(2);
                assertThat(conv.getIsFavorite()).isTrue();
                assertThat(conv.getIsHidden()).isFalse();
            }
            assertConversationDTOTransientProperties(conv, false, true, false, false);
        }
        grantChannelModeratorRole(channel.getId(), "tutor1");
        convOfUsers = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations", HttpStatus.OK, ConversationDTO.class);
        // check that the channel moderator role is correctly set
        convOfUsers.stream().filter(conv -> conv.getId().equals(channel.getId())).findFirst().ifPresent(conv -> assertThat(((ChannelDTO) conv).getIsChannelModerator()).isTrue());
        // check that creator is correctly set
        userUtilService.changeUser(testPrefix + "instructor1");
        var convOfInstructor = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations", HttpStatus.OK, ConversationDTO.class);
        // should be creator of all conversations
        assertThat(convOfInstructor).hasSize(4);
        assertThat(convOfInstructor).extracting(ConversationDTO::getId).containsExactlyInAnyOrder(channel.getId(), groupChat.getId(), oneToOneChat.getId(), channel2.getId());
        for (var conv : convOfInstructor) {
            assertThat(conv.getIsFavorite()).isFalse();
            assertThat(conv.getIsHidden()).isFalse();
            assertConversationDTOTransientProperties(conv, true, true, true, true);
        }
        // cleanup
        conversationMessageRepository.deleteById(post.id());
        conversationRepository.deleteById(groupChat.getId());
        conversationRepository.deleteById(oneToOneChat.getId());
        conversationRepository.deleteById(channel.getId());
        conversationRepository.deleteById(channel2.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getConversationsOfUser_projectsDirectMessageMembersAndTheirRolesForTheCourse() throws Exception {
        var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        tutor.setImageUrl("profile-picture.png");
        userRepository.save(tutor);
        userUtilService.enrollUserInCourse(tutor, exampleCourse, CourseRole.EDITOR);
        var otherCourse = courseUtilService.createCourseWithMessagingEnabled();
        userUtilService.enrollUserInCourse(tutor, otherCourse, CourseRole.INSTRUCTOR);
        var chat = request.postWithResponseBody("/api/communication/courses/" + exampleCourseId + "/one-to-one-chats", new OneToOneChatCreationDTO(null, tutor.getLogin()),
                OneToOneChatDTO.class, HttpStatus.CREATED);

        queryInterceptor.startQueryCount();
        var conversations = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations", HttpStatus.OK, ConversationDTO.class);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains("last_message_date is not null")).singleElement()
                .satisfies(sql -> assertThat(sql).doesNotContain("password_hash", " join course "));

        assertThat(conversations).filteredOn(conversation -> conversation.getId().equals(chat.getId())).singleElement().isInstanceOfSatisfying(OneToOneChatDTO.class,
                directChat -> {
                    assertThat(directChat.getCreator().getLogin()).isEqualTo(TEST_PREFIX + "instructor1");
                    assertThat(directChat.getCreator().getIsInstructor()).isNull();
                    assertThat(directChat.getIsCreator()).isTrue();
                    assertThat(directChat.getIsMember()).isTrue();
                    assertThat(directChat.getNumberOfMembers()).isEqualTo(2);
                    assertThat(directChat.getMembers()).filteredOn(member -> member.getLogin().equals(tutor.getLogin())).singleElement().satisfies(member -> {
                        assertThat(member.getName()).isEqualTo(tutor.getName());
                        assertThat(member.getFirstName()).isEqualTo(tutor.getFirstName());
                        assertThat(member.getLastName()).isEqualTo(tutor.getLastName());
                        assertThat(member.getImageUrl()).isEqualTo(tutor.getImageUrl());
                        assertThat(member.getIsRequestingUser()).isFalse();
                        assertThat(member.getIsChannelModerator()).isNull();
                        assertThat(member.getIsTeachingAssistant()).isTrue();
                        assertThat(member.getIsEditor()).isTrue();
                        assertThat(member.getIsInstructor()).isFalse();
                        assertThat(member.getIsStudent()).isFalse();
                    });
                });
        conversationRepository.deleteById(chat.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getConversationsOfUser_groupsOnlyLocalRolesAndKeepsGroupChatsWithNoCreator() throws Exception {
        var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        tutor.setImageUrl("profile-picture.png");
        userRepository.save(tutor);
        userUtilService.enrollUserInCourse(tutor, exampleCourse, CourseRole.EDITOR);
        userUtilService.enrollUserInCourse(tutor, courseUtilService.createCourseWithMessagingEnabled(), CourseRole.INSTRUCTOR);
        var chat = createGroupChat("tutor1", "student1");
        var group = groupChatRepository.findByIdElseThrow(chat.getId());
        group.setCreator(null);
        group.setName("Study group");
        groupChatRepository.save(group);
        var participant = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserIdElseThrow(chat.getId(), tutor.getId());
        participant.setUnreadMessagesCount(3L);
        conversationParticipantRepository.save(participant);

        userUtilService.changeUser(tutor.getLogin());
        var rows = assertThatDb(() -> conversationRepository.findVisibleChatListEntries(exampleCourseId, tutor.getId())).hasBeenCalledTimes(1);
        assertThat(rows).filteredOn(row -> row.memberId() == tutor.getId()).extracting(ChatListEntry::memberRole).containsExactlyInAnyOrder(CourseRole.EDITOR,
                CourseRole.TEACHING_ASSISTANT);
        var conversations = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations", HttpStatus.OK, ConversationDTO.class);
        assertThat(conversations).filteredOn(dto -> dto.getId().equals(chat.getId())).singleElement().isInstanceOfSatisfying(GroupChatDTO.class, dto -> {
            assertThat(dto.getName()).isEqualTo("Study group");
            assertThat(dto.getCreator()).isNull();
            assertThat(dto.getIsCreator()).isFalse();
            assertThat(dto.getLastMessageDate()).isNull();
            assertThat(dto.getUnreadMessagesCount()).isEqualTo(3L);
            assertThat(dto.getNumberOfMembers()).isEqualTo(3);
            assertThat(dto.getMembers()).hasSize(3).filteredOn(member -> member.getId().equals(tutor.getId())).singleElement().satisfies(member -> {
                assertThat(member.getIsRequestingUser()).isTrue();
                assertThat(member.getImageUrl()).isEqualTo(tutor.getImageUrl());
                assertThat(member.getIsTeachingAssistant()).isTrue();
                assertThat(member.getIsEditor()).isTrue();
                assertThat(member.getIsInstructor()).isFalse();
            });
        });
        conversationRepository.deleteById(chat.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void savingAConversationKeepsTheDateOfAMessagePostedMeanwhile() throws Exception {
        var channel = createChannel(true, TEST_PREFIX + "date");
        var readBeforeTheMessage = conversationRepository.findByIdElseThrow(channel.getId());
        conversationRepository.updateLastMessageDateAsync(channel.getId(), ZonedDateTime.now());
        await().atMost(30, TimeUnit.SECONDS).until(() -> conversationRepository.findByIdElseThrow(channel.getId()).getLastMessageDate() != null);

        conversationRepository.save(readBeforeTheMessage);

        assertThat(conversationRepository.findByIdElseThrow(channel.getId()).getLastMessageDate()).isNotNull();

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getConversationsOfUser_preservesDirectMessageVisibilityAndStateAfterCreatorRemoval() throws Exception {
        var instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
        var tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        String courseConversations = "/api/communication/courses/" + exampleCourseId + "/conversations";
        var chat = request.postWithResponseBody("/api/communication/courses/" + exampleCourseId + "/one-to-one-chats", new OneToOneChatCreationDTO(null, instructor.getLogin()),
                OneToOneChatDTO.class, HttpStatus.CREATED);

        assertThat(request.getList(courseConversations, HttpStatus.OK, ConversationDTO.class)).extracting(ConversationDTO::getId).contains(chat.getId());
        userUtilService.changeUser(instructor.getLogin());
        assertThat(request.getList(courseConversations, HttpStatus.OK, ConversationDTO.class)).extracting(ConversationDTO::getId).doesNotContain(chat.getId());

        var conversation = conversationRepository.findByIdElseThrow(chat.getId());
        var lastMessageDate = ZonedDateTime.now().truncatedTo(ChronoUnit.MILLIS);
        conversation.setCreator(null);
        conversationRepository.save(conversation);
        conversationRepository.updateLastMessageDateAsync(chat.getId(), lastMessageDate);
        await().atMost(30, TimeUnit.SECONDS).until(() -> conversationRepository.findByIdElseThrow(chat.getId()).getLastMessageDate() != null);
        var removedParticipant = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserIdElseThrow(chat.getId(), tutor.getId());
        conversationParticipantRepository.deleteById(removedParticipant.getId());

        var remainingParticipant = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserIdElseThrow(chat.getId(), instructor.getId());
        var lastRead = lastMessageDate.minusHours(1);
        remainingParticipant.setLastRead(lastRead);
        remainingParticipant.setUnreadMessagesCount(3L);
        remainingParticipant.setIsFavorite(true);
        remainingParticipant.setIsHidden(true);
        remainingParticipant.setIsMuted(true);
        conversationParticipantRepository.save(remainingParticipant);

        assertThat(request.getList(courseConversations, HttpStatus.OK, ConversationDTO.class)).filteredOn(dto -> dto.getId().equals(chat.getId())).singleElement()
                .isInstanceOfSatisfying(OneToOneChatDTO.class, directChat -> {
                    assertThat(directChat.getCreator()).isNull();
                    assertThat(directChat.getIsCreator()).isFalse();
                    assertThat(directChat.getIsMember()).isTrue();
                    assertThat(directChat.getNumberOfMembers()).isOne();
                    assertThat(directChat.getMembers()).singleElement().satisfies(member -> {
                        assertThat(member.getId()).isEqualTo(instructor.getId());
                        assertThat(member.getIsRequestingUser()).isTrue();
                    });
                    assertThat(directChat.getLastMessageDate().toInstant()).isEqualTo(lastMessageDate.toInstant());
                    assertThat(directChat.getLastReadDate().toInstant()).isEqualTo(lastRead.toInstant());
                    assertThat(directChat.getUnreadMessagesCount()).isEqualTo(3L);
                    assertThat(directChat.getIsFavorite()).isTrue();
                    assertThat(directChat.getIsHidden()).isTrue();
                    assertThat(directChat.getIsMuted()).isTrue();
                });

        userUtilService.changeUser("admin");
        assertThat(request.getList(courseConversations, HttpStatus.OK, ConversationDTO.class)).extracting(ConversationDTO::getId).doesNotContain(chat.getId());
        conversationRepository.deleteById(chat.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getConversationsOfUser_onlyFewDatabaseCalls() throws Exception {
        // given
        var channel = createChannel(false, TEST_PREFIX + "1");
        addUsersToConversation(channel.getId(), "tutor1");

        var groupChat = createGroupChat("tutor1");
        hideConversation(groupChat.getId(), "tutor1");

        var oneToOneChat = request.postWithResponseBody("/api/communication/courses/" + exampleCourseId + "/one-to-one-chats",
                new OneToOneChatCreationDTO(null, testPrefix + "tutor1"), OneToOneChatDTO.class, HttpStatus.CREATED);
        var post = this.postInConversation(oneToOneChat.getId(), "instructor1");
        this.resetWebsocketMock();
        favoriteConversation(oneToOneChat.getId(), "tutor1");

        var courseWideChannel = createChannel(false, TEST_PREFIX + "2");
        conversationUtilService.createCourseWideChannel(exampleCourse, "course-wide");
        // then
        // Channel dates are part of the list projection. Tutorial group titles take one batch query.
        assertThatDb(() -> request.getList("/api/communication/courses/" + exampleCourseId + "/conversations", HttpStatus.OK, ConversationDTO.class)).hasBeenCalledAtMostTimes(9);

        // cleanup
        conversationMessageRepository.deleteById(post.id());
        conversationRepository.deleteById(groupChat.getId());
        conversationRepository.deleteById(oneToOneChat.getId());
        conversationRepository.deleteById(channel.getId());
        conversationRepository.deleteById(courseWideChannel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void emptyConversationListSkipsSettingsAndTutorialGroupQueries() throws Exception {
        queryInterceptor.startQueryCount();
        var conversations = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations", HttpStatus.OK, ConversationDTO.class);
        assertThat(conversations).isEmpty();
        assertThat(queryInterceptor.getStatements()).noneMatch(sql -> sql.contains(" from tutorial_group ") || sql.contains("1=0"));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void conversationsLoadTutorialGroupsOnceForAllVisibleChannels() throws Exception {
        var tutorial = conversationUtilService.createCourseWideChannel(exampleCourse, "tutorial");
        var group = tutorialGroupUtilService.createTutorialGroup(exampleCourseId, "Study group", "Intro", 10, false, "Garching", Language.ENGLISH.name(),
                userRepository.findOneByLogin(TEST_PREFIX + "tutor1").orElseThrow(), Set.of());
        group.setTutorialGroupChannel(tutorial);
        var groupId = tutorialGroupRepository.save(group).getId();
        for (int i = 0; i < 30; i++) {
            conversationUtilService.createCourseWideChannel(exampleCourse, "announcements-" + i);
        }

        queryInterceptor.startQueryCount();
        var conversations = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations", HttpStatus.OK, ConversationDTO.class);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains(" from tutorial_group ")).hasSize(1);
        assertThat(conversations).hasSize(31).extracting(ConversationDTO::getId).containsOnlyOnce(tutorial.getId());
        assertThat(conversations).allSatisfy(conversation -> {
            var channel = (ChannelDTO) conversation;
            if (channel.getId().equals(tutorial.getId())) {
                assertThat(channel.getTutorialGroupId()).isEqualTo(groupId);
                assertThat(channel.getTutorialGroupTitle()).isEqualTo("Study group");
            }
            else {
                assertThat(channel.getTutorialGroupId()).isNull();
                assertThat(channel.getTutorialGroupTitle()).isNull();
            }
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getConversationsOfUser_shouldCarryTheDatesOfTheReferencedExercise() throws Exception {
        // The sidebar marks a channel as current from these dates. They used to be looked up in the course's exercises,
        // which only worked while the course carried all of its content.
        // Truncated to milliseconds: the database keeps that precision, so untruncated dates would differ on read-back
        var releaseDate = ZonedDateTime.now().truncatedTo(ChronoUnit.MILLIS).minusDays(3);
        var dueDate = ZonedDateTime.now().truncatedTo(ChronoUnit.MILLIS).plusDays(4);
        var exercise = textExerciseUtilService.createIndividualTextExercise(exampleCourse, releaseDate, dueDate, dueDate.plusDays(7));
        var exerciseChannel = conversationUtilService.addChannelToExercise(exercise);

        var conversations = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations", HttpStatus.OK, ConversationDTO.class);

        var channel = conversations.stream().filter(ChannelDTO.class::isInstance).map(ChannelDTO.class::cast).filter(dto -> dto.getId().equals(exerciseChannel.getId())).findFirst()
                .orElseThrow();
        // PostgreSQL stores timestamps as UTC, so compare instants rather than zoned values
        assertThat(channel.getSubTypeReferenceStartDate()).isNotNull();
        assertThat(channel.getSubTypeReferenceStartDate().toInstant()).isEqualTo(exercise.getReleaseDate().toInstant());
        assertThat(channel.getSubTypeReferenceEndDate()).isNotNull();
        assertThat(channel.getSubTypeReferenceEndDate().toInstant()).isEqualTo(exercise.getDueDate().toInstant());

        // cleanup
        conversationRepository.deleteById(exerciseChannel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getConversationsOfUser_onlyChannelsIfMessagingDisabled() throws Exception {
        // given
        var channel = createChannel(false, TEST_PREFIX + "1");
        addUsersToConversation(channel.getId(), "tutor1");

        var groupChat = createGroupChat("tutor1");
        hideConversation(groupChat.getId(), "tutor1");

        var oneToOneChat = request.postWithResponseBody("/api/communication/courses/" + exampleCourseId + "/one-to-one-chats",
                new OneToOneChatCreationDTO(null, testPrefix + "tutor1"), OneToOneChatDTO.class, HttpStatus.CREATED);
        var post = this.postInConversation(oneToOneChat.getId(), "instructor1");
        this.resetWebsocketMock();
        favoriteConversation(oneToOneChat.getId(), "tutor1");

        var courseWideChannel = createChannel(false, TEST_PREFIX + "2");
        conversationUtilService.createCourseWideChannel(exampleCourse, "course-wide");

        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_ONLY);
        List<ConversationDTO> channels = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations", HttpStatus.OK, ConversationDTO.class);

        assertThat(channels).allSatisfy(ch -> assertThat(ch).isInstanceOf(ChannelDTO.class));

        // cleanup
        conversationMessageRepository.deleteById(post.id());
        conversationRepository.deleteById(groupChat.getId());
        conversationRepository.deleteById(oneToOneChat.getId());
        conversationRepository.deleteById(channel.getId());
        conversationRepository.deleteById(courseWideChannel.getId());

        // active messaging again
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getConversationsOfUser_courseWideChannelWithManyParticipants_shouldBeReturnedOnceWithCourseMemberCount() throws Exception {
        // the users enrolled by the test setup: instructor1, tutor1, editor1, student1 and student42
        final int enrolledCourseMembers = 5;
        var courseWideChannel = createCourseWideChannel(TEST_PREFIX + "everyone");
        addUsersToConversation(courseWideChannel.getId(), "tutor1", "student1", "student42");
        createChannel(false, TEST_PREFIX + "private");
        var channelOfTutorOnly = createChannel(false, TEST_PREFIX + "tutors");
        addUsersToConversation(channelOfTutorOnly.getId(), "tutor1");

        userUtilService.changeUser(testPrefix + "student1");
        var conversationsOfStudent = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations", HttpStatus.OK, ConversationDTO.class);

        // the participants of the course-wide channel must not repeat it, and a channel the student is not a member of stays out
        assertThat(conversationsOfStudent).extracting(ConversationDTO::getId).containsExactly(courseWideChannel.getId());
        assertThat(conversationsOfStudent.getFirst().getNumberOfMembers()).isEqualTo(enrolledCourseMembers);

        userUtilService.changeUser(testPrefix + "tutor1");
        var conversationsOfTutor = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations", HttpStatus.OK, ConversationDTO.class);
        // the private channel without the tutor stays out
        assertThat(conversationsOfTutor).extracting(ConversationDTO::getId).containsExactlyInAnyOrder(courseWideChannel.getId(), channelOfTutorOnly.getId());
        assertThat(conversationsOfTutor).filteredOn(conversation -> conversation.getId().equals(courseWideChannel.getId())).singleElement()
                .satisfies(conversation -> assertThat(conversation.getNumberOfMembers()).isEqualTo(enrolledCourseMembers));
        assertThat(conversationsOfTutor).filteredOn(conversation -> conversation.getId().equals(channelOfTutorOnly.getId())).singleElement()
                .satisfies(conversation -> assertThat(conversation.getNumberOfMembers()).isEqualTo(2));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void shouldReturnChannelIfExerciseOrLectureOrExamHidden_asTutor() throws Exception {
        Course course = courseUtilService.createEnrolledCourseWithMessagingEnabled(TEST_PREFIX);
        createExerciseAndExamAndLectureChannels(course, ZonedDateTime.now().plusDays(1), "tutor1");
        createExerciseAndExamAndLectureChannels(course, ZonedDateTime.now().minusDays(1), "tutor1");

        List<ConversationDTO> channelsOfUser = request.getList("/api/communication/courses/" + course.getId() + "/conversations", HttpStatus.OK, ConversationDTO.class);

        assertThat(channelsOfUser).hasSize(6);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldNotReturnChannelIfExerciseOrExamHidden_asStudent() throws Exception {
        Course course = courseUtilService.createEnrolledCourseWithMessagingEnabled(TEST_PREFIX);
        List<Long> futureVisibleDateIds = createExerciseAndExamAndLectureChannels(course, ZonedDateTime.now().plusDays(1), "student1");
        List<Long> pastVisibleChannelIds = createExerciseAndExamAndLectureChannels(course, ZonedDateTime.now().minusDays(1), "student1");
        List<Long> visibleIds = List.of(futureVisibleDateIds.get(2), pastVisibleChannelIds.get(0), pastVisibleChannelIds.get(1), pastVisibleChannelIds.get(2));

        List<ConversationDTO> channelsOfUser = request.getList("/api/communication/courses/" + course.getId() + "/conversations", HttpStatus.OK, ConversationDTO.class);
        assertThat(channelsOfUser).hasSize(4);
        channelsOfUser.forEach(conv -> assertThat(conv.getId()).isIn(visibleIds));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIsFavorite_shouldToggleIsFavorite() throws Exception {
        // given
        var channel = createChannel(false, TEST_PREFIX);
        addUsersToConversation(channel.getId(), "tutor1");

        // then
        userUtilService.changeUser(testPrefix + "tutor1");
        var trueParams = new LinkedMultiValueMap<String, String>();
        trueParams.add("isFavorite", String.valueOf(true));
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/favorite", HttpStatus.OK, trueParams);
        this.assertIsFavorite(channel.getId(), "tutor1", true);
        var falseParams = new LinkedMultiValueMap<String, String>();
        falseParams.add("isFavorite", String.valueOf(false));
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/favorite", HttpStatus.OK, falseParams);
        this.assertIsFavorite(channel.getId(), "tutor1", false);

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void updateIsFavorite_conversationOfAnotherCourse_shouldBeRejected() throws Exception {
        var otherCourse = courseUtilService.createCourseWithMessagingEnabled();
        Channel channel = conversationUtilService.createCourseWideChannel(courseRepository.save(otherCourse), "course-wide-other");

        var trueParams = new LinkedMultiValueMap<String, String>();
        trueParams.add("isFavorite", String.valueOf(true));
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/favorite", HttpStatus.BAD_REQUEST, trueParams);
        assertThat(conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(channel.getId(),
                userUtilService.getUserByLogin(TEST_PREFIX + "student1").getId())).isEmpty();

        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void updateIsFavorite_shouldToggleIsFavorite_IfNoParticipant() throws Exception {
        // given
        Channel channel = conversationUtilService.createCourseWideChannel(exampleCourse, "course-wide");

        // then
        var trueParams = new LinkedMultiValueMap<String, String>();
        trueParams.add("isFavorite", String.valueOf(true));
        queryInterceptor.startQueryCount();
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/favorite", HttpStatus.OK, trueParams);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> !sql.contains(" from lti_platform_configuration ")).hasSizeLessThanOrEqualTo(8);
        this.assertIsFavorite(channel.getId(), "student1", true);
        var falseParams = new LinkedMultiValueMap<String, String>();
        falseParams.add("isFavorite", String.valueOf(false));
        queryInterceptor.startQueryCount();
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/favorite", HttpStatus.OK, falseParams);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> !sql.contains(" from lti_platform_configuration ")).hasSizeLessThanOrEqualTo(4);
        this.assertIsFavorite(channel.getId(), "student1", false);

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIsFavorite_messagingFeatureDeactivated_shouldReturnForbidden() throws Exception {
        // given
        var channel = createChannel(false, TEST_PREFIX);

        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.DISABLED);

        var trueParams = new LinkedMultiValueMap<String, String>();
        trueParams.add("isFavorite", String.valueOf(true));
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/favorite", HttpStatus.FORBIDDEN, trueParams);

        // active messaging again
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIsMuted_shouldToggleIsMuted() throws Exception {
        // given
        var channel = createChannel(false, TEST_PREFIX);
        addUsersToConversation(channel.getId(), "tutor1");

        // then
        userUtilService.changeUser(testPrefix + "tutor1");
        var trueParams = new LinkedMultiValueMap<String, String>();
        trueParams.add("isMuted", String.valueOf(true));
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/muted", HttpStatus.OK, trueParams);
        this.assertIsMuted(channel.getId(), "tutor1", true);
        var falseParams = new LinkedMultiValueMap<String, String>();
        falseParams.add("isMuted", String.valueOf(false));
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/muted", HttpStatus.OK, falseParams);
        this.assertIsMuted(channel.getId(), "tutor1", false);

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void updateIsMuted_shouldToggleIsMuted_IfNoParticipant() throws Exception {
        // given
        Channel channel = conversationUtilService.createCourseWideChannel(exampleCourse, "course-wide");

        // then
        var trueParams = new LinkedMultiValueMap<String, String>();
        trueParams.add("isMuted", String.valueOf(true));
        queryInterceptor.startQueryCount();
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/muted", HttpStatus.OK, trueParams);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> !sql.contains(" from lti_platform_configuration ")).hasSizeLessThanOrEqualTo(8);
        this.assertIsMuted(channel.getId(), "student1", true);
        var falseParams = new LinkedMultiValueMap<String, String>();
        falseParams.add("isMuted", String.valueOf(false));
        queryInterceptor.startQueryCount();
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/muted", HttpStatus.OK, falseParams);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> !sql.contains(" from lti_platform_configuration ")).hasSizeLessThanOrEqualTo(4);
        this.assertIsMuted(channel.getId(), "student1", false);

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIsMuted_messagingFeatureDeactivated_shouldReturnForbidden() throws Exception {
        // given
        var channel = createChannel(false, TEST_PREFIX);

        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.DISABLED);

        var trueParams = new LinkedMultiValueMap<String, String>();
        trueParams.add("isMuted", String.valueOf(true));
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/muted", HttpStatus.FORBIDDEN, trueParams);

        // active messaging again
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIsHidden_shouldToggleIsHidden() throws Exception {
        // given
        var channel = createChannel(false, TEST_PREFIX);
        addUsersToConversation(channel.getId(), "tutor1");

        // then
        userUtilService.changeUser(testPrefix + "tutor1");
        var trueParams = new LinkedMultiValueMap<String, String>();
        trueParams.add("isHidden", String.valueOf(true));
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/hidden", HttpStatus.OK, trueParams);
        this.assertIsHidden(channel.getId(), "tutor1", true);
        var falseParams = new LinkedMultiValueMap<String, String>();
        falseParams.add("isHidden", String.valueOf(false));
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/hidden", HttpStatus.OK, falseParams);
        this.assertIsHidden(channel.getId(), "tutor1", false);

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void updateIsHidden_shouldToggleIsHidden_IfNoParticipant() throws Exception {
        // given
        Channel channel = conversationUtilService.createCourseWideChannel(exampleCourse, "course-wide");

        // then
        var trueParams = new LinkedMultiValueMap<String, String>();
        trueParams.add("isHidden", String.valueOf(true));
        queryInterceptor.startQueryCount();
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/hidden", HttpStatus.OK, trueParams);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> !sql.contains(" from lti_platform_configuration ")).hasSizeLessThanOrEqualTo(8);
        this.assertIsHidden(channel.getId(), "student1", true);
        var falseParams = new LinkedMultiValueMap<String, String>();
        falseParams.add("isHidden", String.valueOf(false));
        queryInterceptor.startQueryCount();
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/hidden", HttpStatus.OK, falseParams);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> !sql.contains(" from lti_platform_configuration ")).hasSizeLessThanOrEqualTo(4);
        this.assertIsHidden(channel.getId(), "student1", false);

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateIsHidden_messagingFeatureDeactivated_shouldReturnForbidden() throws Exception {
        // given
        var channel = createChannel(false, TEST_PREFIX);

        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.DISABLED);

        var trueParams = new LinkedMultiValueMap<String, String>();
        trueParams.add("isHidden", String.valueOf(true));
        request.postWithoutResponseBody("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/hidden", HttpStatus.FORBIDDEN, trueParams);

        // active messaging again
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void searchConversationMembers_messagingFeatureDeactivated_shouldReturnForbidden() throws Exception {
        // given
        var channel = createChannel(false, TEST_PREFIX);

        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.DISABLED);

        var params = new LinkedMultiValueMap<String, String>();
        params.add("loginOrName", "");
        params.add("sort", "firstName,asc");
        params.add("sort", "lastName,asc");
        params.add("page", "0");
        params.add("size", "20");
        request.getList("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/members/search", HttpStatus.FORBIDDEN, ConversationUserDTO.class,
                params);

        // active messaging again
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void searchMembersOfConversation_shouldFindMembersWhereLoginOrNameMatches() throws Exception {
        var channel = createChannel(false, TEST_PREFIX);
        addUsersToConversation(channel.getId(), "student1");
        addUsersToConversation(channel.getId(), "editor1");
        addUsersToConversation(channel.getId(), "tutor1");
        grantChannelModeratorRole(channel.getId(), "tutor1");

        // search for students
        userUtilService.changeUser(testPrefix + "tutor1");
        // <server>/api/communication/courses/:courseId/conversations/:conversationId/members/search?loginOrName=:searchTerm&sort=firstName,asc&sort=lastName,asc&page=0&size=10
        // optional filter attribute to further : filter=INSTRUCTOR or EDITOR or TUTOR or STUDENT or CHANNEL_MODERATOR
        var params = new LinkedMultiValueMap<String, String>();
        params.add("loginOrName", "");
        params.add("sort", "firstName,asc");
        params.add("sort", "lastName,asc");
        params.add("page", "0");
        params.add("size", "20");
        var members = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/members/search", HttpStatus.OK,
                ConversationUserDTO.class, params);
        assertThat(members).hasSize(4);
        assertThat(members).extracting(ConversationUserDTO::getLogin).containsExactlyInAnyOrder(testPrefix + "student1", testPrefix + "tutor1", testPrefix + "instructor1",
                testPrefix + "editor1");
        // same request but now we only search for editor1
        params.set("loginOrName", testPrefix + "editor1");
        members = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/members/search", HttpStatus.OK,
                ConversationUserDTO.class, params);
        assertThat(members).hasSize(1);
        assertThat(members).extracting(ConversationUserDTO::getLogin).containsExactlyInAnyOrder(testPrefix + "editor1");
        params.set("loginOrName", "");
        // same request but now we only search for students
        params.set("filter", "STUDENT");
        members = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/members/search", HttpStatus.OK,
                ConversationUserDTO.class, params);
        assertThat(members).hasSize(1);
        assertThat(members).extracting(ConversationUserDTO::getLogin).containsExactlyInAnyOrder(testPrefix + "student1");
        // same request but now we only search for tutors (this will also include editors)
        params.set("filter", "TUTOR");
        members = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/members/search", HttpStatus.OK,
                ConversationUserDTO.class, params);
        assertThat(members).hasSize(2);
        assertThat(members).extracting(ConversationUserDTO::getLogin).containsExactlyInAnyOrder(testPrefix + "tutor1", testPrefix + "editor1");
        // same request but now we only search for instructors
        params.set("filter", "INSTRUCTOR");
        members = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/members/search", HttpStatus.OK,
                ConversationUserDTO.class, params);
        assertThat(members).hasSize(1);
        assertThat(members).extracting(ConversationUserDTO::getLogin).containsExactlyInAnyOrder(testPrefix + "instructor1");
        // same request but now we only search for channel moderators
        params.set("filter", "CHANNEL_MODERATOR");
        members = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/members/search", HttpStatus.OK,
                ConversationUserDTO.class, params);
        assertThat(members).hasSize(2);
        assertThat(members).extracting(ConversationUserDTO::getLogin).containsExactlyInAnyOrder(testPrefix + "tutor1", testPrefix + "instructor1");

        // cleanup
        conversationRepository.deleteById(channel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void searchMembersOfCourseWideChannel_sortedByName_shouldFindMembers() throws Exception {
        Channel courseWideChannel = conversationUtilService.createCourseWideChannel(exampleCourse, "course-wide-member-search");

        // A course-wide channel has no participants, so the members are looked up over the whole course by a query that selects only the user id. Such a query must not
        // eliminate duplicates with DISTINCT: PostgreSQL rejects a DISTINCT whose ORDER BY names a column outside the select list, which is what the sort the client sends does.
        var params = new LinkedMultiValueMap<String, String>();
        params.add("loginOrName", "");
        params.add("sort", "firstName,asc");
        params.add("sort", "lastName,asc");
        params.add("page", "0");
        params.add("size", "20");

        var members = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations/" + courseWideChannel.getId() + "/members/search", HttpStatus.OK,
                ConversationUserDTO.class, params);
        assertThat(members).extracting(ConversationUserDTO::getLogin).contains(testPrefix + "student1", testPrefix + "tutor1", testPrefix + "editor1", testPrefix + "instructor1");

        assertThat(members).allSatisfy(member -> assertThat(member.getIsChannelModerator()).isFalse());

        // filtering by a role routes the same search through a second id-only query
        params.set("filter", "STUDENT");
        members = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations/" + courseWideChannel.getId() + "/members/search", HttpStatus.OK,
                ConversationUserDTO.class, params);
        assertThat(members).extracting(ConversationUserDTO::getLogin).contains(testPrefix + "student1").doesNotContain(testPrefix + "tutor1");

        // The client asks for the members by name, so the page window has to be cut by that order. Paging by id instead would alphabetise each page on its own while the
        // pages themselves follow no order the reader can see, which is the same list in a useless sequence.
        params.remove("filter");
        params.set("size", "20");
        List<ConversationUserDTO> allMembers = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations/" + courseWideChannel.getId() + "/members/search",
                HttpStatus.OK, ConversationUserDTO.class, params);
        assertThat(allMembers).extracting(ConversationUserDTO::getLogin).contains(testPrefix + "student1", testPrefix + "tutor1", testPrefix + "editor1",
                testPrefix + "instructor1");
        assertThat(allMembers).as("the search has to answer in the order the client asked for").extracting(ConversationUserDTO::getFirstName).isSorted();
        List<String> orderedByName = allMembers.stream().map(ConversationUserDTO::getLogin).toList();

        int pageSize = 2;
        params.set("size", String.valueOf(pageSize));
        List<String> paged = new ArrayList<>();
        for (int page = 0; page * pageSize < orderedByName.size(); page++) {
            params.set("page", String.valueOf(page));
            paged.addAll(request.getList("/api/communication/courses/" + exampleCourseId + "/conversations/" + courseWideChannel.getId() + "/members/search", HttpStatus.OK,
                    ConversationUserDTO.class, params).stream().map(ConversationUserDTO::getLogin).toList());
        }
        assertThat(paged).as("the pages read one after another have to give the same order as the unpaged search").containsExactlyElementsOf(orderedByName);

        // cleanup
        conversationRepository.deleteById(courseWideChannel.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void unreadMessages_shouldReturnCorrectValue_NoMessage() throws Exception {
        queryInterceptor.startQueryCount();
        boolean unreadMessages = request.get("/api/communication/courses/" + exampleCourseId + "/unread-messages", HttpStatus.OK, Boolean.class);
        assertThat(unreadMessages).isFalse();
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.contains("user_course_role")).hasSize(1);
        assertThat(queryInterceptor.getStatements()).filteredOn(sql -> sql.startsWith("select ") && !sql.contains(" from lti_platform_configuration ")).hasSizeLessThanOrEqualTo(3);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void unreadMessages_shouldReturnCorrectValue_Message() throws Exception {
        var oneToOneChat = request.postWithResponseBody("/api/communication/courses/" + exampleCourseId + "/one-to-one-chats",
                new OneToOneChatCreationDTO(null, testPrefix + "tutor1"), OneToOneChatDTO.class, HttpStatus.CREATED);
        this.postInConversation(oneToOneChat.getId(), "instructor1");

        userUtilService.changeUser(testPrefix + "tutor1");

        boolean unreadMessages = request.get("/api/communication/courses/" + exampleCourseId + "/unread-messages", HttpStatus.OK, Boolean.class);
        assertThat(unreadMessages).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void unreadMessages_shouldReturnTrue_ForReplyToOwnMessage() throws Exception {
        var oneToOneChat = request.postWithResponseBody("/api/communication/courses/" + exampleCourseId + "/one-to-one-chats",
                new OneToOneChatCreationDTO(null, testPrefix + "tutor1"), OneToOneChatDTO.class, HttpStatus.CREATED);
        var ownMessage = this.postInConversation(oneToOneChat.getId(), "student1");
        assertThat(unreadMessagesInCourse()).as("nothing happened yet that the user has not seen").isFalse();

        // the only thing that happens afterwards is a reply in the thread of the message of the user
        userUtilService.changeUser(testPrefix + "tutor1");
        replyToMessage(ownMessage.id());

        userUtilService.changeUser(testPrefix + "student1");
        assertThat(unreadMessagesInCourse()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void unreadMessages_shouldReturnFalse_ForOwnReply() throws Exception {
        var oneToOneChat = request.postWithResponseBody("/api/communication/courses/" + exampleCourseId + "/one-to-one-chats",
                new OneToOneChatCreationDTO(null, testPrefix + "tutor1"), OneToOneChatDTO.class, HttpStatus.CREATED);
        var ownMessage = this.postInConversation(oneToOneChat.getId(), "student1");

        replyToMessage(ownMessage.id());

        assertThat(unreadMessagesInCourse()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({ "false,student1", "true,student1", "false,instructor1", "true,instructor1" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletingPost_preservesUnreadRepliesAndDecrementsOnlyUnreadRecipients(boolean postUnread, String deleter) throws Exception {
        var channel = createChannel(false, TEST_PREFIX + "delete-unread");
        addUsersToConversation(channel.getId(), "student1", "tutor1");
        userUtilService.changeUser(TEST_PREFIX + "student1");
        var thread = postInConversation(channel.getId(), "student1");
        userUtilService.changeUser(TEST_PREFIX + "tutor1");
        replyToMessage(thread.id());
        userUtilService.changeUser(TEST_PREFIX + "student1");
        var post = postInConversation(channel.getId(), "student1");
        var postDate = conversationMessageRepository.findByIdElseThrow(post.id()).getCreationDate();

        // Establish read positions immediately around this post. The author never counts their own post.
        for (String login : List.of("student1", "tutor1", "instructor1")) {
            var user = userUtilService.getUserByLogin(TEST_PREFIX + login);
            var participant = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserIdElseThrow(channel.getId(), user.getId());
            boolean hasReadPost = login.equals("tutor1") && !postUnread;
            participant.setLastRead(hasReadPost ? postDate : postDate.minusNanos(1_000_000));
            participant.setUnreadMessagesCount(login.equals("student1") || hasReadPost ? 0L : 1L);
            conversationParticipantRepository.saveAndFlush(participant);
        }
        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        replyToMessage(thread.id());
        assertThat(unreadCountOf(channel.getId(), "student1")).as("the post author has an unread reply, but not their own post").isEqualTo(1);
        assertThat(unreadCountOf(channel.getId(), "tutor1")).as("the earlier replier has the reply and possibly the unread post").isEqualTo(postUnread ? 2 : 1);
        assertThat(unreadCountOf(channel.getId(), "instructor1")).as("the moderator has only the unread post, not their own reply").isEqualTo(1);

        userUtilService.changeUser(TEST_PREFIX + deleter);
        request.delete("/api/communication/courses/" + exampleCourseId + "/messages/" + post.id(), HttpStatus.OK);

        assertThat(conversationMessageRepository.findById(post.id())).isEmpty();
        assertThat(conversationMessageRepository.findById(thread.id())).isPresent();
        assertThat(unreadCountOf(channel.getId(), "student1")).as("deleting one's own post cannot consume its author's unread reply").isEqualTo(1);
        assertThat(unreadCountOf(channel.getId(), "tutor1")).as("only an unread top-level post is subtracted; the unread reply remains").isEqualTo(1);
        assertThat(unreadCountOf(channel.getId(), "instructor1")).as("a moderator deleting another author's unread post also loses that post's count").isZero();
    }

    private Long unreadCountOf(Long conversationId, String login) {
        var user = userUtilService.getUserByLogin(TEST_PREFIX + login);
        return conversationParticipantRepository.findConversationParticipantByConversationIdAndUserIdElseThrow(conversationId, user.getId()).getUnreadMessagesCount();
    }

    private boolean unreadMessagesInCourse() throws Exception {
        return request.get("/api/communication/courses/" + exampleCourseId + "/unread-messages", HttpStatus.OK, Boolean.class);
    }

    private void replyToMessage(Long messageId) throws Exception {
        request.postWithResponseBody("/api/communication/courses/" + exampleCourseId + "/answer-messages", new CreateAnswerPostDTO("A reply", new ParentPostDTO(messageId)),
                AnswerPostResponseDTO.class, HttpStatus.CREATED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void markAsRead_sendsTheReadConversationOnlyToTheRequestingUser() throws Exception {
        Channel channel = conversationUtilService.createCourseWideChannel(exampleCourse, "read-sync");
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "tutor1");
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");

        request.patch("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/mark-as-read", null, HttpStatus.OK);

        verify(websocketMessagingService).sendMessageToUser(eq(student.getLogin()),
                userTopic("/topic/communication/courses/" + exampleCourseId + "/conversations/user/" + student.getId() + "/read"),
                eq(new ConversationReadDTO(List.of(channel.getId()))));
        verify(websocketMessagingService, never()).sendMessageToUser(not(eq(student.getLogin())), any(WebsocketUserDestination.class), any(ConversationReadDTO.class));
    }

    @ParameterizedTest
    @ValueSource(strings = { "messages", "patch" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void markAsRead_addsTheParticipantOnTheFirstVisitOfACourseWideChannel(String readPath) throws Exception {
        Channel channel = conversationUtilService.createCourseWideChannel(exampleCourse, "first-visit");
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", channel.getId().toString());
        params.add("markAsRead", "false");

        request.getList("/api/communication/courses/" + exampleCourseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        assertThat(conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(channel.getId(), student.getId())).isEmpty();

        if ("messages".equals(readPath)) {
            params.remove("markAsRead");
            request.getList("/api/communication/courses/" + exampleCourseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        }
        else {
            request.patch("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/mark-as-read", null, HttpStatus.OK);
        }
        assertThat(conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(channel.getId(), student.getId())).hasValueSatisfying(participant -> {
            assertThat(participant.getLastRead()).isNotNull();
            assertThat(participant.getUnreadMessagesCount()).isZero();
        });
    }

    /** The access check of a request can run just before the user is removed. The service is called directly, because the check would refuse a later request. */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void markAsRead_doesNotAddARemovedUserBack(boolean groupChat) {
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        Conversation conversation;
        if (groupChat) {
            conversation = conversationUtilService.createGroupChat(exampleCourse, student, userUtilService.getUserByLogin(TEST_PREFIX + "tutor1"));
        }
        else {
            Channel channel = conversationUtilService.createPublicChannel(exampleCourse, "removed-member");
            channel.setIsPublic(false);
            conversation = channelRepository.save(channel);
            var participant = new ConversationParticipant();
            participant.setConversation(conversation);
            participant.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
            var participantId = conversationParticipantRepository.save(participant).getId();
        }
        conversationParticipantRepository
                .delete(conversationParticipantRepository.findConversationParticipantByConversationIdAndUserIdElseThrow(conversation.getId(), student.getId()));

        conversationService.markAsRead(exampleCourseId, conversation.getId(), student.getId(), student.getLogin());

        assertThat(conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(conversation.getId(), student.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void markAsRead_doesNotAddAParticipantWithoutAccess() throws Exception {
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        Channel channelOfOtherCourse = conversationUtilService.createCourseWideChannel(courseUtilService.createCourseWithMessagingEnabled(), "other-course");
        Channel channelWithMembers = conversationUtilService.createPublicChannel(exampleCourse, "members-only");

        request.patch("/api/communication/courses/" + exampleCourseId + "/conversations/" + channelOfOtherCourse.getId() + "/mark-as-read", null, HttpStatus.BAD_REQUEST);
        request.patch("/api/communication/courses/" + exampleCourseId + "/conversations/" + channelWithMembers.getId() + "/mark-as-read", null, HttpStatus.FORBIDDEN);

        assertThat(conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(channelOfOtherCourse.getId(), student.getId())).isEmpty();
        assertThat(conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(channelWithMembers.getId(), student.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void loadingMessagesWithoutMarkAsReadKeepsTheUnreadCount() throws Exception {
        Channel channel = conversationUtilService.createCourseWideChannel(exampleCourse, "keep-unread");
        ConversationParticipant participant = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        participant.setUnreadMessagesCount(3L);
        conversationParticipantRepository.saveAndFlush(participant);
        var params = new LinkedMultiValueMap<String, String>();
        params.add("conversationIds", channel.getId().toString());
        params.add("markAsRead", "false");

        request.getList("/api/communication/courses/" + exampleCourseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);

        assertThat(conversationParticipantRepository.findConversationParticipantByConversationIdAndUserIdElseThrow(channel.getId(), participant.getUser().getId())
                .getUnreadMessagesCount()).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(strings = { "messages", "patch", "bulk" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void readIsCommittedBeforeResponse(String readPath) throws Exception {
        Channel channel = conversationUtilService.createCourseWideChannel(exampleCourse, "mark-as-read");
        ConversationParticipant participant = conversationUtilService.addParticipantToConversation(channel, TEST_PREFIX + "student1");
        ZonedDateTime previousRead = ZonedDateTime.now().minusDays(1);
        participant.setLastRead(previousRead);
        participant.setUnreadMessagesCount(3L);
        conversationParticipantRepository.saveAndFlush(participant);

        if ("messages".equals(readPath)) {
            var params = new LinkedMultiValueMap<String, String>();
            params.add("conversationIds", channel.getId().toString());
            request.getList("/api/communication/courses/" + exampleCourseId + "/messages", HttpStatus.OK, PostResponseDTO.class, params);
        }
        else if ("bulk".equals(readPath)) {
            request.postWithoutLocation("/api/communication/courses/" + exampleCourseId + "/channels/mark-as-read", null, HttpStatus.OK, null);
        }
        else {
            request.patch("/api/communication/courses/" + exampleCourseId + "/conversations/" + channel.getId() + "/mark-as-read", null, HttpStatus.OK);
        }

        // No await: HTTP success must mean the transaction committed, so an immediate list GET is authoritative.
        ConversationParticipant updated = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserIdElseThrow(channel.getId(),
                participant.getUser().getId());
        assertThat(updated.getUnreadMessagesCount()).isZero();
        assertThat(updated.getLastRead().toInstant()).isAfter(previousRead.toInstant());
        var conversations = request.getList("/api/communication/courses/" + exampleCourseId + "/conversations", HttpStatus.OK, ConversationDTO.class);
        assertThat(conversations).filteredOn(conversation -> conversation.getId().equals(channel.getId())).singleElement().satisfies(conversation -> {
            assertThat(conversation.getUnreadMessagesCount()).isZero();
            assertThat(conversation.getLastReadDate().toInstant()).isAfter(previousRead.toInstant());
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void codeOfConduct_isAccepted() throws Exception {
        var agreement = request.get("/api/communication/courses/" + exampleCourseId + "/code-of-conduct/agreement", HttpStatus.OK, Boolean.class);
        assertThat(agreement).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void codeOfConduct_accept() throws Exception {
        var initialAgreement = request.get("/api/communication/courses/" + exampleCourseId + "/code-of-conduct/agreement", HttpStatus.OK, Boolean.class);
        assertThat(initialAgreement).isFalse();

        // Accept
        request.patch("/api/communication/courses/" + exampleCourseId + "/code-of-conduct/agreement", null, HttpStatus.OK);

        var newAgreement = request.get("/api/communication/courses/" + exampleCourseId + "/code-of-conduct/agreement", HttpStatus.OK, Boolean.class);
        assertThat(newAgreement).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void responsibleUsers_shouldReturnCorrectValue() throws Exception {
        var instructors = users.stream().filter((u) -> u.getLogin().startsWith(testPrefix + "instructor")).map((u) -> new ResponsibleUserDTO(u.getName(), u.getEmail())).toList();

        var responsibleUsers = request.getList("/api/communication/courses/" + exampleCourseId + "/code-of-conduct/responsible-users", HttpStatus.OK, ResponsibleUserDTO.class);
        assertThat(responsibleUsers).hasSameElementsAs(instructors).hasSameSizeAs(instructors);
    }

    private void assertConversationDTOTransientProperties(ConversationDTO conversationDTO, Boolean isCreator, Boolean isMember, Boolean hasChannelModerationRights,
            Boolean isChannelModerator) {
        assertThat(conversationDTO.getIsCreator()).isEqualTo(isCreator);
        assertThat(conversationDTO.getIsMember()).isEqualTo(isMember);

        if (conversationDTO instanceof ChannelDTO) {
            assertThat(((ChannelDTO) conversationDTO).getHasChannelModerationRights()).isEqualTo(hasChannelModerationRights);
            assertThat(((ChannelDTO) conversationDTO).getIsChannelModerator()).isEqualTo(isChannelModerator);
        }
    }

    private void assertIsFavorite(Long channelId, String userLoginWithoutPrefix, Boolean expectedIsFavorite) {
        var user = userUtilService.getUserByLogin(testPrefix + userLoginWithoutPrefix);
        var participant = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(channelId, user.getId());
        assertThat(participant.orElseThrow().getIsFavorite()).isEqualTo(expectedIsFavorite);
    }

    private void assertIsMuted(Long channelId, String userLoginWithoutPrefix, Boolean expectedIsMuted) {
        var user = userUtilService.getUserByLogin(testPrefix + userLoginWithoutPrefix);
        var participant = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(channelId, user.getId());
        assertThat(participant.orElseThrow().getIsMuted()).isEqualTo(expectedIsMuted);
    }

    private void assertIsHidden(Long channelId, String userLoginWithoutPrefix, Boolean expectedIsHidden) {
        var user = userUtilService.getUserByLogin(testPrefix + userLoginWithoutPrefix);
        var participant = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(channelId, user.getId());
        assertThat(participant.orElseThrow().getIsHidden()).isEqualTo(expectedIsHidden);
    }

    private List<Long> createExerciseAndExamAndLectureChannels(Course course, ZonedDateTime visibleFrom, String userLoginWithoutPrefix) {
        TextExercise textExercise = textExerciseUtilService.createIndividualTextExercise(course, visibleFrom, visibleFrom, visibleFrom);
        Channel exerciseChannel = conversationUtilService.addChannelToExercise(textExercise);
        addUsersToConversation(exerciseChannel.getId(), userLoginWithoutPrefix);

        Exam exam = examUtilService.addExam(course, visibleFrom, visibleFrom, visibleFrom);
        Channel examChannel = examUtilService.addExamChannel(exam, "test");
        addUsersToConversation(examChannel.getId(), userLoginWithoutPrefix);

        Lecture lecture = lectureUtilService.createLecture(course);
        Channel lectureChannel = lectureUtilService.addLectureChannel(lecture);
        addUsersToConversation(lectureChannel.getId(), userLoginWithoutPrefix);

        return List.of(exerciseChannel.getId(), examChannel.getId(), lectureChannel.getId());
    }

    private static List<Arguments> courseConfigurationProvider() {
        return List.of(Arguments.of(CourseInformationSharingConfiguration.DISABLED, HttpStatus.FORBIDDEN),
                Arguments.of(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING, HttpStatus.OK),
                Arguments.of(CourseInformationSharingConfiguration.COMMUNICATION_ONLY, HttpStatus.OK));
    }

    @ParameterizedTest
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    @EnumSource(value = CourseInformationSharingConfiguration.class, names = { "COMMUNICATION_AND_MESSAGING", "COMMUNICATION_ONLY" })
    void testEnableCommunication(CourseInformationSharingConfiguration courseInformationSharingConfiguration) throws Exception {
        setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.DISABLED);
        enableCommunicationRESTCall(exampleCourseId, courseInformationSharingConfiguration);
        Course updatedCourse = courseRepository.findByIdElseThrow(exampleCourseId);
        assertThat(updatedCourse.getCourseInformationSharingConfiguration()).isEqualTo(courseInformationSharingConfiguration);
    }

    private void enableCommunicationRESTCall(long courseId, CourseInformationSharingConfiguration configuration) throws Exception {
        if (CourseInformationSharingConfiguration.COMMUNICATION_ONLY == configuration) {
            request.put("/api/communication/courses/" + courseId + "/enable", null, HttpStatus.OK);
        }
        else if (CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING == configuration) {
            request.put("/api/communication/courses/" + courseId + "/enable?withMessaging=true", null, HttpStatus.OK);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void listsDoNotLoadLinkedEntitiesEvenForHiddenChannels() throws Exception {
        var course = courseUtilService.createEnrolledCourseWithMessagingEnabled(TEST_PREFIX);
        var visible = new java.util.HashSet<Long>();
        for (int i = 0; i < 40; i++) {
            boolean released = i % 2 == 0;
            var ids = createExerciseAndExamAndLectureChannels(course, ZonedDateTime.now().plusDays(released ? -1 : 1), "student1");
            if (released) {
                visible.addAll(ids);
            }
            else {
                visible.add(ids.get(2)); // Lecture channels are always visible.
            }
        }
        var path = "/api/communication/courses/" + course.getId();
        var conversations = assertThatDb(() -> request.getList(path + "/conversations", HttpStatus.OK, ConversationDTO.class)).hasBeenCalledAtMostTimes(9);
        assertThat(conversations).extracting(ConversationDTO::getId).containsExactlyInAnyOrderElementsOf(visible);
        var overview = assertThatDb(() -> request.getList(path + "/channels/overview", HttpStatus.OK, ChannelDTO.class)).hasBeenCalledAtMostTimes(8);
        assertThat(overview).extracting(ChannelDTO::getId).containsExactlyInAnyOrderElementsOf(visible);
        var names = assertThatDb(() -> request.getList(path + "/channels/public-overview", HttpStatus.OK, ChannelIdAndNameDTO.class)).hasBeenCalledAtMostTimes(5);
        assertThat(names).extracting(ChannelIdAndNameDTO::id).containsExactlyInAnyOrderElementsOf(visible);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletingConversations_removesEveryThreadAndKeepsUnrelatedContent(boolean deleteWholeCourse) {
        String login = TEST_PREFIX + "student1";
        var firstReply = conversationUtilService.addMessageWithReplyAndReactionInOneToOneChatOfCourseForUser(login, exampleCourse, "first");
        var conversation = firstReply.getPost().getConversation();
        var secondPost = conversationUtilService.addMessageToConversation(login, conversation);
        var secondReply = conversationUtilService.addThreadReplyWithReactionForUserToPost(login, secondPost);
        var keptCourse = deleteWholeCourse ? courseUtilService.createCourseWithMessagingEnabled() : exampleCourse;
        var keptReply = conversationUtilService.addMessageWithReplyAndReactionInOneToOneChatOfCourseForUser(login, keptCourse, "kept");
        var participant = new ConversationParticipant();
        participant.setConversation(conversation);
        participant.setUser(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        var participantId = conversationParticipantRepository.save(participant).getId();

        // One tutor session lookup, then the post and conversation deletes. There are no tutor sessions in this fixture.
        assertThatDb(() -> {
            if (deleteWholeCourse) {
                conversationRepository.deleteAllByCourseId(exampleCourse.getId());
            }
            else {
                conversationService.deleteConversation(conversation.getId());
            }
            return null;
        }).hasBeenCalledAtMostTimes(3);

        assertThat(conversationRepository.existsById(conversation.getId())).isFalse();
        assertThat(conversationParticipantRepository.existsById(participantId)).isFalse();
        for (var reply : List.of(firstReply, secondReply)) {
            assertThat(conversationMessageRepository.existsById(reply.getPost().getId())).isFalse();
            assertThat(answerPostRepository.existsById(reply.getId())).isFalse();
            assertThat(reactionRepository.findReactionsByPostId(reply.getPost().getId())).isEmpty();
            assertThat(reactionRepository.findReactionsByAnswerPostId(reply.getId())).isEmpty();
        }
        assertThat(conversationMessageRepository.existsById(keptReply.getPost().getId())).isTrue();
        assertThat(answerPostRepository.existsById(keptReply.getId())).isTrue();
        assertThat(reactionRepository.findReactionsByPostId(keptReply.getPost().getId())).isNotEmpty();
        assertThat(reactionRepository.findReactionsByAnswerPostId(keptReply.getId())).isNotEmpty();
    }
}
