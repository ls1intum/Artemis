package de.tum.cit.aet.artemis.communication.service.conversation;

import static de.tum.cit.aet.artemis.communication.web.CommunicationWebsocketTopics.CONVERSATION_MEMBERSHIP;
import static de.tum.cit.aet.artemis.communication.web.CommunicationWebsocketTopics.CONVERSATION_READ;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.RequestBody;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.communication.domain.ConversationParticipant;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation;
import de.tum.cit.aet.artemis.communication.domain.conversation.GroupChat;
import de.tum.cit.aet.artemis.communication.domain.conversation.OneToOneChatListEntry;
import de.tum.cit.aet.artemis.communication.dto.ChannelDTO;
import de.tum.cit.aet.artemis.communication.dto.CommunicationCrudAction;
import de.tum.cit.aet.artemis.communication.dto.ConversationDTO;
import de.tum.cit.aet.artemis.communication.dto.ConversationReadDTO;
import de.tum.cit.aet.artemis.communication.dto.ConversationSummary;
import de.tum.cit.aet.artemis.communication.dto.ConversationWebsocketDTO;
import de.tum.cit.aet.artemis.communication.dto.GeneralConversationInfo;
import de.tum.cit.aet.artemis.communication.dto.UserConversationInfo;
import de.tum.cit.aet.artemis.communication.repository.ConversationParticipantRepository;
import de.tum.cit.aet.artemis.communication.repository.PostRepository;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.communication.repository.conversation.ConversationRepository;
import de.tum.cit.aet.artemis.communication.repository.conversation.GroupChatRepository;
import de.tum.cit.aet.artemis.communication.repository.conversation.OneToOneChatRepository;
import de.tum.cit.aet.artemis.communication.service.WebsocketMessagingService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.util.TimeLogUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class ConversationService {

    private static final Logger log = LoggerFactory.getLogger(ConversationService.class);

    private final ConversationDTOService conversationDTOService;

    private final UserRepository userRepository;

    private final ConversationRepository conversationRepository;

    private final ChannelRepository channelRepository;

    private final ConversationParticipantRepository conversationParticipantRepository;

    private final WebsocketMessagingService websocketMessagingService;

    private final OneToOneChatRepository oneToOneChatRepository;

    private final PostRepository postRepository;

    private final GroupChatRepository groupChatRepository;

    private final AuthorizationCheckService authorizationCheckService;

    private final CourseRepository courseRepository;

    public ConversationService(ConversationDTOService conversationDTOService, UserRepository userRepository, ChannelRepository channelRepository,
            ConversationParticipantRepository conversationParticipantRepository, ConversationRepository conversationRepository, WebsocketMessagingService websocketMessagingService,
            OneToOneChatRepository oneToOneChatRepository, PostRepository postRepository, GroupChatRepository groupChatRepository,
            AuthorizationCheckService authorizationCheckService, CourseRepository courseRepository) {
        this.conversationDTOService = conversationDTOService;
        this.userRepository = userRepository;
        this.channelRepository = channelRepository;
        this.conversationParticipantRepository = conversationParticipantRepository;
        this.conversationRepository = conversationRepository;
        this.websocketMessagingService = websocketMessagingService;
        this.oneToOneChatRepository = oneToOneChatRepository;
        this.postRepository = postRepository;
        this.groupChatRepository = groupChatRepository;
        this.authorizationCheckService = authorizationCheckService;
        this.courseRepository = courseRepository;
    }

    /**
     * Gets the conversation with the given id
     *
     * @param conversationId the id of the conversation
     * @return the conversation with the given id
     */
    public Conversation getConversationById(Long conversationId) {
        return conversationRepository.findByIdElseThrow(conversationId);
    }

    /**
     * Checks whether the user is a member of the conversation
     *
     * @param conversationId the id of the conversation
     * @param userId         the id of the user
     * @return true if the user is a member of the conversation, false otherwise
     */
    public boolean isMember(Long conversationId, Long userId) {
        return conversationParticipantRepository.existsByConversationIdAndUserId(conversationId, userId);
    }

    /**
     * Checks whether the user is a member of the conversation.
     * <p>
     * If the user is not a member, but the conversation is course-wide, a participant entry will be created.
     * If the user is an instructor, they are granted the moderator role.
     *
     * @param conversationId the id of the conversation
     * @param user           the user
     * @param lastReadDate   Optional date being used for a newly created participant to set the last-read date
     * @return an optional conversation
     */
    public Optional<Conversation> isMemberOrCreateForCourseWideElseThrow(Long conversationId, User user, Optional<ZonedDateTime> lastReadDate) {
        Conversation conversation = getConversationById(conversationId);
        checkConversationVisibilityElseThrow(conversation, user);
        if (isMember(conversationId, user.getId())) {
            return Optional.empty();
        }

        if (conversation instanceof Channel channel && channel.getIsCourseWide()) {
            boolean canBecomeModerator = (channel.getIsAnnouncementChannel() ? authorizationCheckService.isAtLeastInstructorInCourse(channel.getCourse(), user)
                    : authorizationCheckService.isAtLeastTeachingAssistantInCourse(channel.getCourse(), user));
            // Like a new participant: nothing read yet, which is why the last read date lies in the past
            ZonedDateTime lastRead = lastReadDate.orElseGet(() -> ZonedDateTime.now().minusYears(2));
            if (!conversationParticipantRepository.createIfAbsent(channel.getId(), user.getId(), canBecomeModerator, lastRead, 0L)) {
                log.info("User {} is already a participant in conversation {}", user.getId(), conversationId);
            }
        }
        else {
            throw new AccessForbiddenException("User not allowed to access this conversation!");
        }

        return Optional.of(conversation);
    }

    /**
     * In certain use cases, we need the conversation participants to generate the human-readable name for a group chat.
     *
     * @param conversationId the id of the conversation
     * @return the conversation that has been loaded
     */
    public Conversation loadConversationWithParticipantsIfGroupChat(Long conversationId) {
        var conversation = conversationRepository.findByIdElseThrow(conversationId);
        if (conversation instanceof GroupChat) {
            return conversationRepository.findWithParticipantsById(conversationId).orElseThrow();
        }
        return conversation;
    }

    /**
     * Gets the conversations in a course for which the user is a member
     *
     * @param course         the course
     * @param requestingUser the user for which the conversations are requested
     * @return list of conversations in the course for which the user is a member
     */
    public List<ConversationDTO> getConversationsOfUser(Course course, User requestingUser) {
        Map<Long, List<OneToOneChatListEntry>> directChatsById = Map.of();
        var conversationsOfUser = new ArrayList<Conversation>();
        List<Channel> channelsOfUser;
        if (course.getCourseInformationSharingConfiguration().isMessagingEnabled()) {
            directChatsById = oneToOneChatRepository.findVisibleChatListEntries(course.getId(), requestingUser.getId()).stream()
                    .collect(Collectors.groupingBy(OneToOneChatListEntry::chatId, LinkedHashMap::new, Collectors.toCollection(ArrayList::new)));

            var groupChatsOfUser = groupChatRepository.findGroupChatsOfUserWithParticipantsAndUserCourseRoles(course.getId(), requestingUser.getId());
            conversationsOfUser.addAll(groupChatsOfUser);
        }

        channelsOfUser = channelRepository.findChannelsOfUser(course.getId(), requestingUser.getId());

        // if the user is only a student in the course, we filter out all channels that are not yet open
        var isOnlyStudent = authorizationCheckService.isOnlyStudentInCourse(course, requestingUser);
        var filteredChannels = isOnlyStudent ? filterVisibleChannelsForStudents(channelsOfUser.stream()).toList() : channelsOfUser;
        conversationsOfUser.addAll(filteredChannels);

        var conversationIds = Stream.concat(directChatsById.keySet().stream(), conversationsOfUser.stream().map(Conversation::getId)).toList();
        var userConversationInfos = conversationRepository.getUserInformationForConversations(conversationIds, requestingUser.getId()).stream()
                .collect(Collectors.toMap(UserConversationInfo::getConversationId, Function.identity()));
        // Every course member takes part in a course-wide channel, so its participants are not counted row by row but taken from the course member count below
        var conversationsWithParticipantCount = conversationsOfUser.stream().filter(conversation -> !(conversation instanceof Channel channel && channel.getIsCourseWide()))
                .map(Conversation::getId);
        var conversationIdsWithParticipantCount = Stream.concat(directChatsById.keySet().stream(), conversationsWithParticipantCount).toList();
        Map<Long, GeneralConversationInfo> generalConversationInfos = new HashMap<>();
        if (!conversationIdsWithParticipantCount.isEmpty()) {
            conversationRepository.getGeneralInformationForConversations(conversationIdsWithParticipantCount)
                    .forEach(generalInfo -> generalConversationInfos.put(generalInfo.getConversationId(), generalInfo));
        }

        Integer numberOfCourseMembers = null;
        for (Channel channel : filteredChannels) {
            if (channel.getIsCourseWide()) {
                if (numberOfCourseMembers == null) {
                    numberOfCourseMembers = courseRepository.countCourseMembers(course.getId());
                }
                generalConversationInfos.put(channel.getId(), new GeneralConversationInfo(channel.getId(), numberOfCourseMembers));
            }
        }

        var directChatDTOs = directChatsById.entrySet().stream().map(entry -> conversationDTOService.convertOneToOneChatToDto(entry.getValue(), requestingUser.getId(),
                userConversationInfos.get(entry.getKey()), generalConversationInfos.get(entry.getKey())));
        var otherConversationDTOs = conversationsOfUser.stream()
                .map(conversation -> new ConversationSummary(conversation, userConversationInfos.get(conversation.getId()), generalConversationInfos.get(conversation.getId())))
                .map(summary -> conversationDTOService.convertToDTO(summary, requestingUser));

        List<ConversationDTO> conversationDTOs = Stream.concat(directChatDTOs, otherConversationDTOs).toList();
        conversationDTOService.fillSubTypeReferenceDates(conversationDTOs);
        return conversationDTOs;
    }

    /**
     * Determines if the user has unread messages in that course: new messages of other users since they last read a conversation, or
     * replies that raised the unread count of a conversation, which are no new messages
     *
     * @param courseId       the id of the course
     * @param requestingUser the user for which the conversations should be checked
     * @return true if the user has unread messages in that course, false otherwise
     */
    public boolean userHasUnreadMessages(Long courseId, User requestingUser) {
        boolean isTutor = authorizationCheckService.isAtLeastTeachingAssistantInCourse(courseId, requestingUser);
        ZonedDateTime now = ZonedDateTime.now();
        return conversationRepository.userHasUnreadMessageInCourse(courseId, requestingUser.getId(), isTutor, now)
                || conversationParticipantRepository.userHasConversationWithUnreadCountInCourse(courseId, requestingUser.getId(), isTutor, now);
    }

    /**
     * Marks a conversation as read for the user and tells the user's other sessions about it.
     *
     * @param courseId       the id of the course of the conversation
     * @param conversationId the id of the conversation
     * @param requestingUser the user that read the conversation
     */
    public void markAsRead(long courseId, Long conversationId, User requestingUser) {
        conversationParticipantRepository.updateLastRead(requestingUser.getId(), conversationId, ZonedDateTime.now(ZoneId.systemDefault()));
        sendConversationsRead(courseId, requestingUser, List.of(conversationId));
    }

    /**
     * Sends the ids of conversations the user has just read to all sessions of the user, so that other devices can clear their unread state without reloading.
     *
     * @param courseId        the id of the course of the conversations
     * @param user            the user who read the conversations
     * @param conversationIds the ids of the conversations that were marked as read; nothing is sent if empty
     */
    public void sendConversationsRead(long courseId, User user, List<Long> conversationIds) {
        if (conversationIds.isEmpty()) {
            return;
        }
        websocketMessagingService.sendMessageToUser(user.getLogin(), CONVERSATION_READ.at(courseId, user.getId()), new ConversationReadDTO(conversationIds));
    }

    /**
     * Marks a conversation as unread for the user starting from the given message.
     *
     * @param conversationId the conversation ID
     * @param userId         the user ID
     * @param messageId      the message from which unread status begins
     */
    public void markAsUnread(Long conversationId, Long userId, Long messageId) {
        Post post = postRepository.findByIdElseThrow(messageId);
        if (!post.getConversation().getId().equals(conversationId)) {
            throw new EntityNotFoundException("Message with id \"" + messageId + "\" does not exist in the conversation");
        }
        if (post.getAuthor().getId().equals(userId)) {
            throw new BadRequestAlertException("You cannot mark your own message as unread", "post", "cannotMarkOwnAsUnread");
        }
        ZonedDateTime messageDate = post.getCreationDate();
        // Subtract 1ms so that lastRead falls just before the target message, ensuring the target message itself appears as unread.
        ZonedDateTime lastRead = messageDate.minusNanos(1_000_000);
        // Recalculate unread count from this message onwards
        conversationParticipantRepository.markFromMessageAsUnread(conversationId, userId, messageDate, lastRead);
    }

    /**
     * Updates a conversation last message date in the given object and asynchronously in the database
     *
     * @param conversation the conversation to be updated
     */
    public void updateLastMessageDate(Conversation conversation) {
        var now = ZonedDateTime.now();
        conversation.setLastMessageDate(now);
        conversationRepository.updateLastMessageDateAsync(conversation.getId(), now);
    }

    /**
     * Registers users as a participant of a conversation
     *
     * @param course       the course in which the conversation is located
     * @param users        the users to be registered
     * @param conversation the conversation in which the users are registered
     * @param memberLimit  the maximum number of members in the conversation
     */
    public void registerUsersToConversation(Course course, Set<User> users, Conversation conversation, Optional<Integer> memberLimit) {
        var existingUsers = conversationParticipantRepository.findConversationParticipantsByConversationId(conversation.getId()).stream().map(ConversationParticipant::getUser)
                .collect(Collectors.toSet());
        var usersToBeRegistered = users.stream().filter(user -> !existingUsers.contains(user)).collect(Collectors.toSet());

        if (memberLimit.isPresent()) {
            var currentMemberCount = conversationParticipantRepository.countByConversationId(conversation.getId());
            if (currentMemberCount + usersToBeRegistered.size() > memberLimit.get()) {
                throw new BadRequestAlertException("The maximum number of members has been reached", "conversation", "memberLimitReached");
            }
        }
        Set<ConversationParticipant> newConversationParticipants = new HashSet<>();
        for (User user : usersToBeRegistered) {
            ConversationParticipant conversationParticipant = ConversationParticipant.createWithDefaultValues(user, conversation);
            newConversationParticipants.add(conversationParticipant);
        }
        if (!newConversationParticipants.isEmpty()) {
            conversationParticipantRepository.saveAll(newConversationParticipants);
            broadcastOnConversationMembershipChannel(course, CommunicationCrudAction.CREATE, conversation, usersToBeRegistered);
            broadcastOnConversationMembershipChannel(course, CommunicationCrudAction.UPDATE, conversation, existingUsers);
        }
    }

    /**
     * Notify all members of a conversation about an update to the conversation
     *
     * @param conversation conversation which members to notify
     */
    public void notifyAllConversationMembersAboutUpdate(Conversation conversation) {
        var usersToContact = conversationParticipantRepository.findConversationParticipantsByConversationId(conversation.getId()).stream().map(ConversationParticipant::getUser)
                .collect(Collectors.toSet());
        broadcastOnConversationMembershipChannel(conversation.getCourse(), CommunicationCrudAction.UPDATE, conversation, usersToContact);
    }

    /**
     * Refreshes a channel after its linked item's visibility date changes. Hiding a course-wide channel also evicts
     * caches of course members who never opened it and therefore have no participant row yet. Visible updates stay
     * scoped to participants, whose personalized metadata is recalculated.
     *
     * @param channel the channel with its newly persisted exercise or exam
     */
    public void notifyChannelMembersAboutVisibilityChange(Channel channel) {
        Set<User> usersToContact;
        if (channel.getIsCourseWide() && !channel.isVisibleToStudents()) {
            var logins = userRepository.findAllNotificationRecipientsInCourseForConversation(channel.getId(), channel.getCourse().getId()).stream()
                    .map(recipient -> recipient.userLogin()).collect(Collectors.toSet());
            // Preload roles and administrator authorities once: hidden channels otherwise cause one role query per recipient.
            usersToContact = userRepository.findAllWithCourseRolesAndAuthoritiesByDeletedIsFalseAndLoginIn(logins);
        }
        else {
            usersToContact = conversationParticipantRepository.findConversationParticipantsWithUserCourseRolesByConversationId(channel.getId()).stream()
                    .map(ConversationParticipant::getUser).collect(Collectors.toSet());
        }
        broadcastOnConversationMembershipChannel(channel.getCourse(), CommunicationCrudAction.UPDATE, channel, usersToContact);
    }

    /**
     * Removes users from a conversation
     *
     * @param course       the course in which the conversation is located
     * @param users        the users to be removed
     * @param conversation the conversation from which the users are removed
     * @return the users that were participants of the conversation and have been removed; the other given users are ignored
     */
    public Set<User> deregisterUsersFromAConversation(Course course, Set<User> users, Conversation conversation) {
        var existingUsers = conversationParticipantRepository.findConversationParticipantsByConversationId(conversation.getId()).stream().map(ConversationParticipant::getUser)
                .collect(Collectors.toSet());
        var usersToBeDeregistered = users.stream().filter(existingUsers::contains).collect(Collectors.toSet());
        var remainingUsers = existingUsers.stream().filter(user -> !usersToBeDeregistered.contains(user)).collect(Collectors.toSet());
        var participantsToRemove = conversationParticipantRepository.findConversationParticipantsByConversationIdAndUserIds(conversation.getId(),
                usersToBeDeregistered.stream().map(User::getId).collect(Collectors.toSet()));
        if (!participantsToRemove.isEmpty()) {
            conversationParticipantRepository.deleteAll(participantsToRemove);
            broadcastOnConversationMembershipChannel(course, CommunicationCrudAction.DELETE, conversation, usersToBeDeregistered);
            broadcastOnConversationMembershipChannel(course, CommunicationCrudAction.UPDATE, conversation, remainingUsers);
        }
        return usersToBeDeregistered;
    }

    /**
     * Delete a conversation including all posts and participants
     *
     * @param conversationId the id of the conversation to be deleted
     */
    public void deleteConversation(long conversationId) {
        postRepository.deleteAllByConversationId(conversationId);
        conversationParticipantRepository.deleteAllByConversationId(conversationId);
        conversationRepository.deleteById(conversationId);
    }

    /**
     * Broadcasts a message on the conversation membership channel of users
     *
     * @param course       the course in which the conversation is located
     * @param crudAction   the action that was performed
     * @param conversation the conversation that was affected
     * @param recipients   the users to be messaged
     */
    // TODO: this should be Async
    public void broadcastOnConversationMembershipChannel(Course course, CommunicationCrudAction crudAction, Conversation conversation, Set<User> recipients) {
        recipients.forEach(user -> sendToConversationMembershipChannel(crudAction, conversation, user, course.getId()));
    }

    private void sendToConversationMembershipChannel(CommunicationCrudAction crudAction, Conversation conversation, User user, long courseId) {
        if (!isConversationVisibleToUser(conversation, user)) {
            // Remove a previously visible channel from the student's cache after its date is postponed, without
            // disclosing its current name, description or linked item through the membership update.
            var hiddenChannel = new ChannelDTO();
            hiddenChannel.setId(conversation.getId());
            websocketMessagingService.sendMessageToUser(user.getLogin(), CONVERSATION_MEMBERSHIP.at(courseId, user.getId()),
                    new ConversationWebsocketDTO(hiddenChannel, CommunicationCrudAction.DELETE));
            return;
        }
        ConversationDTO dto;
        if (crudAction.equals(CommunicationCrudAction.NEW_MESSAGE)) {
            // we do not want to recalculate the whole dto for a new message, just the information needed for updating the unread messages
            dto = conversationDTOService.convertToDTOWithNoExtraDBCalls(conversation);
        }
        else {
            dto = conversationDTOService.convertToDTO(conversation, user);
            // Without these the updated channel would replace the sidebar's copy and silently lose its current marker
            conversationDTOService.fillSubTypeReferenceDates(List.of(dto));
        }

        var websocketDTO = new ConversationWebsocketDTO(dto, crudAction);
        websocketMessagingService.sendMessageToUser(user.getLogin(), CONVERSATION_MEMBERSHIP.at(courseId, user.getId()), websocketDTO);
    }

    /**
     * Search for members of a conversation
     *
     * @param course       the course in which the conversation is located
     * @param conversation the conversation
     * @param pageable     the pagination information
     * @param searchTerm   the search term to search name or login for
     * @param filter       additional filter to filter by role
     * @return the list of found users that match the criteria
     */
    public Page<User> searchMembersOfConversation(Course course, Conversation conversation, Pageable pageable, String searchTerm,
            Optional<ConversationMemberSearchFilters> filter) {
        if (filter.isEmpty()) {
            if (conversation instanceof Channel channel && channel.getIsCourseWide()) {
                return userRepository.searchAllWithCourseRolesByLoginOrNameInCourseAndReturnPage(pageable, searchTerm, course.getId());
            }
            return userRepository.searchAllWithCourseRolesByLoginOrNameInConversation(pageable, searchTerm, conversation.getId());
        }
        else {
            var roles = new HashSet<CourseRole>();
            switch (filter.get()) {
                case INSTRUCTOR -> roles.add(CourseRole.INSTRUCTOR);
                case TUTOR -> {
                    roles.add(CourseRole.TEACHING_ASSISTANT);
                    // searching for tutors also searches for editors
                    roles.add(CourseRole.EDITOR);
                }
                case STUDENT -> roles.add(CourseRole.STUDENT);
                case CHANNEL_MODERATOR -> {
                    if (!(conversation instanceof Channel)) {
                        throw new IllegalArgumentException("The filter CHANNEL_MODERATOR is only allowed for channels!");
                    }
                    return userRepository.searchChannelModeratorsWithCourseRolesByLoginOrNameInConversation(pageable, searchTerm, conversation.getId());
                }
                default -> throw new IllegalArgumentException("The filter is not supported.");
            }

            if (conversation instanceof Channel channel && channel.getIsCourseWide()) {
                return userRepository.searchAllWithCourseRolesByLoginOrNameInCourseNotUserId(pageable, searchTerm, course.getId(), roles, -1L);
            }

            return userRepository.searchAllWithCourseRolesByLoginOrNameInConversation(pageable, searchTerm, conversation.getId(), course.getId(), roles);
        }

    }

    /**
     * Switch the favorite status of a conversation for a user
     *
     * @param conversationId the id of the conversation
     * @param requestingUser the user that wants to switch the favorite status
     * @param favoriteStatus the new favorite status
     */
    public void setIsFavorite(Long conversationId, User requestingUser, Boolean favoriteStatus) {
        ConversationParticipant conversationParticipant = getOrCreateConversationParticipant(conversationId, requestingUser);
        conversationParticipant.setIsFavorite(favoriteStatus);
        conversationParticipantRepository.save(conversationParticipant);
    }

    /**
     * Switch the hidden status of a conversation for a user
     *
     * @param conversationId the id of the conversation
     * @param requestingUser the user that wants to switch the hidden status
     * @param hiddenStatus   the new hidden status
     */
    public void setIsHidden(Long conversationId, User requestingUser, Boolean hiddenStatus) {
        ConversationParticipant conversationParticipant = getOrCreateConversationParticipant(conversationId, requestingUser);
        conversationParticipant.setIsHidden(hiddenStatus);
        conversationParticipantRepository.save(conversationParticipant);
    }

    /**
     * Set the muted status of a conversation for a user
     *
     * @param conversationId the id of the conversation
     * @param requestingUser the user that wants to switch the muted status
     * @param isMuted        the new muted status
     */
    public void setIsMuted(Long conversationId, User requestingUser, boolean isMuted) {
        var conversationParticipant = getOrCreateConversationParticipant(conversationId, requestingUser);
        conversationParticipant.setIsMuted(isMuted);
        conversationParticipantRepository.save(conversationParticipant);
    }

    /**
     * Mark all conversation of a user as read in the given course
     *
     * @param courseId       the id of the course
     * @param requestingUser the user that wants to mark the conversation as read
     */
    public void markAllConversationOfAUserAsRead(Long courseId, User requestingUser) {
        long start = System.nanoTime();
        // First, update all existing conversation participants with only two database queries
        ZonedDateTime now = ZonedDateTime.now();
        var userId = requestingUser.getId();
        List<Long> conversationIds = conversationParticipantRepository.findConversationIdsByUserIdAndCourseId(userId, courseId);
        if (!conversationIds.isEmpty()) {
            conversationParticipantRepository.updateMultipleLastRead(userId, conversationIds, now);
        }

        log.debug("Marking all conversations with existing participants as read took {} ms", TimeLogUtil.formatDurationFrom(start));
        start = System.nanoTime();

        // Then, find all course-wide channels that the user has not yet accessed and create conversation participants for them
        boolean isTutor = authorizationCheckService.isAtLeastTeachingAssistantInCourse(courseId, requestingUser);
        List<Channel> courseWideChannelsWithoutParticipants = conversationRepository.findAllCourseWideChannelsByUserIdAndCourseIdWithoutConversationParticipant(courseId, userId)
                .stream().filter(channel -> isTutor || channel.isVisibleToStudents()).toList();
        // The participants of the channels the user has not yet accessed are created as read. A concurrent request, e.g. opening one of these channels, may have created one in
        // the meantime. Such a participant is marked as read as well.
        List<Long> concurrentlyCreatedConversationIds = new ArrayList<>();
        for (Channel channel : courseWideChannelsWithoutParticipants) {
            if (!conversationParticipantRepository.createIfAbsent(channel.getId(), userId, false, now, 0L)) {
                concurrentlyCreatedConversationIds.add(channel.getId());
            }
        }
        if (!concurrentlyCreatedConversationIds.isEmpty()) {
            conversationParticipantRepository.updateMultipleLastRead(userId, concurrentlyCreatedConversationIds, now);
        }
        log.debug("Marking all conversations without participants (i.e. creating new ones) as read took {} ms", TimeLogUtil.formatDurationFrom(start));

        List<Long> readConversationIds = new ArrayList<>(conversationIds);
        courseWideChannelsWithoutParticipants.forEach(channel -> readConversationIds.add(channel.getId()));
        sendConversationsRead(courseId, requestingUser, readConversationIds);
    }

    /**
     * The user can select one of these roles to filter the conversation members by role
     */
    public enum ConversationMemberSearchFilters {
        INSTRUCTOR, EDITOR, TUTOR, STUDENT, CHANNEL_MODERATOR // this is a special role that is only used for channels
    }

    /**
     * Find users with a certain role in a course
     *
     * @param course             the course
     * @param findAllStudents    if true, result includes all users with the student role in the course
     * @param findAllTutors      if true, result includes all users with the tutor role in the course
     * @param findAllInstructors if true, result includes all users with the instructor role in the course
     * @return the set of users found in the database
     */
    public Set<User> findUsersInDatabase(Course course, boolean findAllStudents, boolean findAllTutors, boolean findAllInstructors) {
        Set<CourseRole> roles = new HashSet<>();
        if (findAllStudents) {
            roles.add(CourseRole.STUDENT);
        }
        if (findAllTutors) {
            roles.add(CourseRole.TEACHING_ASSISTANT);
            roles.add(CourseRole.EDITOR);
        }
        if (findAllInstructors) {
            roles.add(CourseRole.INSTRUCTOR);
        }
        if (roles.isEmpty()) {
            return new HashSet<>();
        }
        return userRepository.findAllByCourseIdAndCourseRolesIn(course.getId(), roles);
    }

    /**
     * Finds the users with the given logins that are members of the given course. Logins of users outside the course, of unknown users and of deleted users are ignored.
     * The users are loaded together with their course roles and authorities, so that checking the membership needs no further query per user.
     *
     * @param course     the course the users have to belong to
     * @param userLogins the logins to resolve
     * @return the matching users that are at least students in the course
     */
    public Set<User> findCourseUsersInDatabase(Course course, List<String> userLogins) {
        Set<String> logins = userLogins.stream().filter(login -> login != null && !login.isEmpty()).collect(Collectors.toSet());
        if (logins.isEmpty()) {
            return new HashSet<>();
        }
        Set<User> users = new HashSet<>(userRepository.findAllWithCourseRolesAndAuthoritiesByDeletedIsFalseAndLoginIn(logins));
        users.removeIf(user -> !authorizationCheckService.isAtLeastStudentInCourse(course, user));
        return users;
    }

    /**
     * Finds a user by id, provided the user is a member of the given course.
     *
     * @param course the course the user has to belong to
     * @param userId the id of the user
     * @return the user
     * @throws EntityNotFoundException if no user with this id exists or the user is not a member of the course
     */
    public User findCourseUserByIdElseThrow(Course course, long userId) {
        return userRepository.findById(userId).filter(user -> authorizationCheckService.isAtLeastStudentInCourse(course, user))
                .orElseThrow(() -> new EntityNotFoundException("User", userId));
    }

    /**
     * Find users in database by their login
     *
     * @param userLogins the logins to search users by
     * @return set of users with the given logins
     */
    public Set<User> findUsersInDatabase(@RequestBody List<String> userLogins) {
        Set<User> users = new HashSet<>();
        for (String userLogin : userLogins) {
            if (userLogin == null || userLogin.isEmpty()) {
                continue;
            }
            var userToRegister = userRepository.findOneWithAuthoritiesByLogin(userLogin);
            userToRegister.ifPresent(users::add);
        }
        return users;
    }

    /**
     * Filter all channels where the attached lecture/exercise has been released
     *
     * @param channels a stream of channels
     * @return a stream of channels without channels belonging to unreleased lectures/exercises/exams
     */
    public Stream<Channel> filterVisibleChannelsForStudents(Stream<Channel> channels) {
        return channels.filter(this::isChannelVisibleToStudents);
    }

    /**
     * Determines whether the provided channel is visible to students.
     * <p>
     * If the channel is not associated with an exam/exercise, then this method returns true (including lecture channels, which are always visible).
     * If it is connected to an exam/exercise, then the channel visibility depends on the visible date of the exam/exercise.
     *
     * @param channel the channel under consideration
     * @return true if the channel is visible to students
     */
    public boolean isChannelVisibleToStudents(@NonNull Channel channel) {
        return channel.isVisibleToStudents();
    }

    /**
     * Enforces the release gate even when a student already belongs to the channel or knows its id.
     * Staff can prepare a channel before its exercise or exam becomes visible to students.
     *
     * @param conversation the conversation being accessed
     * @param user         the requesting user
     * @throws AccessForbiddenException if the conversation is not visible to the user yet
     */
    public void checkConversationVisibilityElseThrow(Conversation conversation, User user) {
        if (!isConversationVisibleToUser(conversation, user)) {
            throw new AccessForbiddenException("This channel is not visible to students yet");
        }
    }

    /**
     * Whether a conversation's metadata and notifications may be delivered to the given user.
     *
     * @param conversation the conversation whose visibility is checked
     * @param user         the recipient
     * @return whether the recipient may see the conversation
     */
    public boolean isConversationVisibleToUser(Conversation conversation, User user) {
        return !(conversation instanceof Channel channel) || channel.isVisibleToStudents()
                || authorizationCheckService.isAtLeastTeachingAssistantInCourse(channel.getCourse(), user);
    }

    private ConversationParticipant getOrCreateConversationParticipant(Long conversationId, User requestingUser) {
        var participation = conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(conversationId, requestingUser.getId());
        var conversation = participation.map(ConversationParticipant::getConversation).orElseGet(() -> getConversationById(conversationId));
        checkConversationVisibilityElseThrow(conversation, requestingUser);

        if (participation.isEmpty()) {
            if (conversation instanceof Channel channel && channel.getIsCourseWide()) {
                // Like a new participant: nothing read yet, which is why the last read date lies in the past
                conversationParticipantRepository.createIfAbsent(channel.getId(), requestingUser.getId(), false, ZonedDateTime.now().minusYears(2), 0L);
                return conversationParticipantRepository.findConversationParticipantByConversationIdAndUserId(conversationId, requestingUser.getId()).orElseThrow();
            }
            else {
                throw new AccessForbiddenException("User not allowed to access this conversation!");
            }
        }
        else {
            return participation.get();
        }
    }
}
