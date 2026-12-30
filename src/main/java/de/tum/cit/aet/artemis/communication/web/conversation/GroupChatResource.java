package de.tum.cit.aet.artemis.communication.web.conversation;

import static de.tum.cit.aet.artemis.communication.ConversationSettings.MAX_GROUP_CHAT_PARTICIPANTS;
import static de.tum.cit.aet.artemis.communication.service.conversation.GroupChatService.GROUP_CHAT_ENTITY_NAME;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.communication.domain.conversation.GroupChat;
import de.tum.cit.aet.artemis.communication.dto.CommunicationCrudAction;
import de.tum.cit.aet.artemis.communication.dto.GroupChatCreationDTO;
import de.tum.cit.aet.artemis.communication.dto.GroupChatDTO;
import de.tum.cit.aet.artemis.communication.repository.conversation.GroupChatRepository;
import de.tum.cit.aet.artemis.communication.service.conversation.ConversationDTOService;
import de.tum.cit.aet.artemis.communication.service.conversation.ConversationService;
import de.tum.cit.aet.artemis.communication.service.conversation.GroupChatService;
import de.tum.cit.aet.artemis.communication.service.conversation.auth.GroupChatAuthorizationService;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.AddedToChannelNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.RemovedFromChannelNotification;
import de.tum.cit.aet.artemis.notification.service.CourseNotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.DIRECT_MESSAGES)
@RestController
@RequestMapping("api/communication/courses/")
public class GroupChatResource extends ConversationManagementResource {

    private static final Logger log = LoggerFactory.getLogger(GroupChatResource.class);

    private static final String NO_ACCESS = "The caller is not a member of the course, or messaging is disabled in the course.";

    private static final String NOT_A_MEMBER = "The caller is not a member of the group chat, or messaging is disabled in the course.";

    private static final String COURSE_NOT_FOUND = "The course does not exist.";

    private static final String GROUP_CHAT_NOT_FOUND = "The group chat does not exist.";

    private static final String NOT_FOUND = "The course or the group chat does not exist.";

    private final UserRepository userRepository;

    private final GroupChatAuthorizationService groupChatAuthorizationService;

    private final ConversationService conversationService;

    private final GroupChatService groupChatService;

    private final GroupChatRepository groupChatRepository;

    private final ConversationDTOService conversationDTOService;

    private final CourseNotificationService courseNotificationService;

    public GroupChatResource(UserRepository userRepository, CourseRepository courseRepository, GroupChatAuthorizationService groupChatAuthorizationService,
            ConversationService conversationService, GroupChatService groupChatService, GroupChatRepository groupChatRepository, ConversationDTOService conversationDTOService,
            CourseNotificationService courseNotificationService) {
        super(courseRepository);
        this.userRepository = userRepository;
        this.groupChatAuthorizationService = groupChatAuthorizationService;
        this.conversationService = conversationService;
        this.groupChatService = groupChatService;
        this.groupChatRepository = groupChatRepository;
        this.conversationDTOService = conversationDTOService;
        this.courseNotificationService = courseNotificationService;
    }

    /**
     * POST courses/:courseId/group-chats/: Starts a group chat in a course, or returns the existing one with the same members
     *
     * @param courseId             the id of the course
     * @param groupChatCreationDTO the request body identifying the group chat members by login
     * @return ResponseEntity with status 201 (Created) and with body containing the new or existing group chat
     */
    @Operation(summary = "Start a group chat", description = "Adds the caller to the given members. The server ignores logins of users outside the course. If the course already has a group chat with exactly these members, the server returns that one.")
    @ApiResponse(responseCode = "201", description = "The new group chat, or the existing one with the same members")
    @ApiResponse(responseCode = "400", description = "The chat would have fewer than 2 or more than 10 members, or the request is not valid JSON.", content = @Content)
    @ApiResponse(responseCode = "403", description = NO_ACCESS, content = @Content)
    @ApiResponse(responseCode = "404", description = COURSE_NOT_FOUND, content = @Content)
    @PostMapping("{courseId}/group-chats")
    @EnforceAtLeastStudent
    public ResponseEntity<GroupChatDTO> startGroupChat(@PathVariable Long courseId, @RequestBody GroupChatCreationDTO groupChatCreationDTO) throws URISyntaxException {
        var otherChatParticipantsLogins = groupChatCreationDTO.memberLogins();
        var requestingUser = userRepository.getUserWithAuthorities();
        log.debug("REST request to create group chat in course {} between: {} and : {}", courseId, requestingUser.getLogin(), otherChatParticipantsLogins);
        var course = courseRepository.findByIdElseThrow(courseId);
        checkMessagingEnabledElseThrow(course);
        groupChatAuthorizationService.isAllowedToCreateGroupChat(course, requestingUser);

        var loginsToSearchFor = new HashSet<>(otherChatParticipantsLogins);
        loginsToSearchFor.add(requestingUser.getLogin());
        var chatMembers = conversationService.findCourseUsersInDatabase(course, loginsToSearchFor.stream().toList());

        if (chatMembers.size() < 2 || chatMembers.size() > MAX_GROUP_CHAT_PARTICIPANTS) {
            throw new BadRequestAlertException("The number of participants in a group chat must be between 2 and " + MAX_GROUP_CHAT_PARTICIPANTS, GROUP_CHAT_ENTITY_NAME,
                    "invalidNumberOfParticipants");
        }

        var groupChat = groupChatService.startGroupChat(course, requestingUser, chatMembers);

        var addedToChannelNotification = new AddedToChannelNotification(courseId, course.getTitle(), course.getCourseIcon(), requestingUser.getName(), groupChat.getName(),
                groupChat.getId());

        courseNotificationService.sendCourseNotification(addedToChannelNotification,
                chatMembers.stream().filter(user -> !Objects.equals(user.getId(), requestingUser.getId())).toList());

        conversationService.broadcastOnConversationMembershipChannel(course, CommunicationCrudAction.CREATE, groupChat, chatMembers);

        return ResponseEntity.created(new URI("/api/group-chats/" + groupChat.getId())).body(conversationDTOService.convertGroupChatToDto(requestingUser, groupChat));
    }

    /**
     * PUT courses/:courseId/group-chats/:groupChatId: Updates a group chat in a course
     *
     * @param courseId     the id of the course
     * @param groupChatId  the id of the group chat to be updated
     * @param groupChatDTO dto containing the properties of the group chat to be updated
     * @return ResponseEntity with status 200 (Ok) and with body containing the updated group chat
     */
    @Operation(summary = "Rename a group chat", description = "The server reads only the type and the name.")
    @ApiResponse(responseCode = "200", description = "The updated group chat")
    @ApiResponse(responseCode = "400", description = "The request has no type, the name is invalid, or the group chat belongs to another course.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not a member of the group chat, messaging is disabled in the course, or the course does not exist.", content = @Content)
    @ApiResponse(responseCode = "404", description = GROUP_CHAT_NOT_FOUND, content = @Content)
    @PutMapping("{courseId}/group-chats/{groupChatId}")
    @EnforceAtLeastStudent
    public ResponseEntity<GroupChatDTO> updateGroupChat(@PathVariable Long courseId, @PathVariable Long groupChatId, @RequestBody GroupChatDTO groupChatDTO) {
        log.debug("REST request to update groupChat {} with properties : {}", groupChatId, groupChatDTO);
        checkMessagingEnabledElseThrow(courseId);

        var originalGroupChat = groupChatRepository.findByIdElseThrow(groupChatId);
        var requestingUser = userRepository.getUserWithAuthorities();
        if (!originalGroupChat.getCourse().getId().equals(courseId)) {
            throw new BadRequestAlertException("The group chat does not belong to the course", GROUP_CHAT_ENTITY_NAME, "groupChat.course.mismatch");
        }
        groupChatAuthorizationService.isAllowedToUpdateGroupChat(originalGroupChat, requestingUser);
        var updatedGroupChat = groupChatService.updateGroupChat(originalGroupChat.getId(), groupChatDTO);
        return ResponseEntity.ok().body(conversationDTOService.convertGroupChatToDto(requestingUser, updatedGroupChat));
    }

    /**
     * POST courses/:courseId/group-chats/:groupChatId/register : Registers users to a group chat of a course
     *
     * @param courseId    the id of the course
     * @param groupChatId the id of the group chat
     * @param userLogins  the logins of the course users to be registered to a group chat
     * @return ResponseEntity with status 200 (Ok)
     */
    @Operation(summary = "Add users to a group chat", description = "The body lists the logins. The server ignores logins of users outside the course.")
    @ApiResponse(responseCode = "200", description = "The users are members. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The logins are empty, the chat would have more than 10 members, or it belongs to another course.", content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_A_MEMBER, content = @Content)
    @ApiResponse(responseCode = "404", description = NOT_FOUND, content = @Content)
    @PostMapping("{courseId}/group-chats/{groupChatId}/register")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> registerUsersToGroupChat(@PathVariable Long courseId, @PathVariable Long groupChatId, @RequestBody List<String> userLogins) {
        log.debug("REST request to register {} users to group chat: {}", userLogins.size(), groupChatId);
        var course = courseRepository.findByIdElseThrow(courseId);
        checkMessagingEnabledElseThrow(course);
        if (userLogins.isEmpty()) {
            throw new BadRequestAlertException("No user logins provided", GROUP_CHAT_ENTITY_NAME, "userLoginsEmpty");
        }
        var groupChatFromDatabase = groupChatRepository.findByIdElseThrow(groupChatId);
        checkEntityIdMatchesPathIds(groupChatFromDatabase, Optional.of(courseId), Optional.of(groupChatId));
        var requestingUser = userRepository.getUserWithAuthorities();
        groupChatAuthorizationService.isAllowedToAddUsersToGroupChat(groupChatFromDatabase, requestingUser);
        var usersToRegister = conversationService.findCourseUsersInDatabase(course, userLogins);
        conversationService.registerUsersToConversation(course, usersToRegister, groupChatFromDatabase, Optional.of(MAX_GROUP_CHAT_PARTICIPANTS));

        var addedToChannelNotification = new AddedToChannelNotification(courseId, course.getTitle(), course.getCourseIcon(), requestingUser.getName(),
                groupChatFromDatabase.getName(), groupChatFromDatabase.getId());

        courseNotificationService.sendCourseNotification(addedToChannelNotification, usersToRegister.stream().toList());

        return ResponseEntity.ok().build();
    }

    /**
     * POST courses/:courseId/group-chats/:groupChatId/deregister : Deregisters users from a group chat of a course
     *
     * @param courseId    the id of the course
     * @param groupChatId the id of the group chat
     * @param userLogins  the logins of the course users to be deregistered from a group chat
     * @return ResponseEntity with status 200 (Ok)
     */
    @Operation(summary = "Remove users from a group chat", description = "The body lists the logins. Every member may remove members.")
    @ApiResponse(responseCode = "200", description = "The users are no longer members. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The logins are empty or more than 10, or the group chat belongs to another course.", content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_A_MEMBER, content = @Content)
    @ApiResponse(responseCode = "404", description = NOT_FOUND, content = @Content)
    @PostMapping("{courseId}/group-chats/{groupChatId}/deregister")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> deregisterUsersFromGroupChat(@PathVariable Long courseId, @PathVariable Long groupChatId, @RequestBody List<String> userLogins) {
        log.debug("REST request to deregister {} users from the group chat : {}", userLogins.size(), groupChatId);
        var course = courseRepository.findByIdElseThrow(courseId);
        checkMessagingEnabledElseThrow(course);
        if (userLogins.isEmpty()) {
            throw new BadRequestAlertException("No user logins provided", GROUP_CHAT_ENTITY_NAME, "userLoginsEmpty");
        }
        // a group chat has a limited number of participants, so a longer list can only contain logins that are no participants
        if (userLogins.size() > MAX_GROUP_CHAT_PARTICIPANTS) {
            throw new BadRequestAlertException("At most " + MAX_GROUP_CHAT_PARTICIPANTS + " user logins can be provided", GROUP_CHAT_ENTITY_NAME, "userLoginsTooMany");
        }

        var groupChatFromDatabase = groupChatRepository.findByIdElseThrow(groupChatId);
        checkEntityIdMatchesPathIds(groupChatFromDatabase, Optional.of(courseId), Optional.of(groupChatId));
        var requestingUser = userRepository.getUserWithAuthorities();

        groupChatAuthorizationService.isAllowedToRemoveUsersFromGroupChat(groupChatFromDatabase, requestingUser);
        var usersToDeRegister = conversationService.findUsersInDatabase(userLogins);
        // only the users that were participants and have been removed are notified, the other logins are ignored
        var removedUsers = conversationService.deregisterUsersFromAConversation(course, usersToDeRegister, groupChatFromDatabase);
        // ToDo: Discuss if we should delete the group chat if it has no participants left, but maybe we want to keep it for data analysis purposes

        var removedFromChannelNotification = new RemovedFromChannelNotification(courseId, course.getTitle(), course.getCourseIcon(), requestingUser.getName(),
                groupChatFromDatabase.getName(), groupChatFromDatabase.getId());

        courseNotificationService.sendCourseNotification(removedFromChannelNotification, removedUsers.stream().toList());

        return ResponseEntity.ok().build();
    }

    private void checkEntityIdMatchesPathIds(GroupChat groupChat, Optional<Long> courseId, Optional<Long> conversationId) {
        courseId.ifPresent(courseIdValue -> {
            if (!groupChat.getCourse().getId().equals(courseIdValue)) {
                throw new BadRequestAlertException("The courseId in the path does not match the courseId in the groupChat", GROUP_CHAT_ENTITY_NAME, "courseIdMismatch");
            }
        });
        conversationId.ifPresent(conversationIdValue -> {
            if (!groupChat.getId().equals(conversationIdValue)) {
                throw new BadRequestAlertException("The conversationId in the path does not match the groupChatId in the groupChat", GROUP_CHAT_ENTITY_NAME, "groupIdMismatch");
            }
        });
    }

}
