package de.tum.cit.aet.artemis.communication.service.conversation;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.persistence.Persistence;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.util.Pair;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.domain.User_;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.communication.domain.ConversationParticipant;
import de.tum.cit.aet.artemis.communication.domain.ConversationParticipantSettingsView;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.domain.conversation.ChatListEntry;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation_;
import de.tum.cit.aet.artemis.communication.domain.conversation.GroupChat;
import de.tum.cit.aet.artemis.communication.domain.conversation.OneToOneChat;
import de.tum.cit.aet.artemis.communication.dto.ChannelDTO;
import de.tum.cit.aet.artemis.communication.dto.ConversationDTO;
import de.tum.cit.aet.artemis.communication.dto.ConversationUserDTO;
import de.tum.cit.aet.artemis.communication.dto.GeneralConversationInfo;
import de.tum.cit.aet.artemis.communication.dto.GroupChatDTO;
import de.tum.cit.aet.artemis.communication.dto.OneToOneChatDTO;
import de.tum.cit.aet.artemis.communication.dto.UserConversationInfo;
import de.tum.cit.aet.artemis.communication.repository.ConversationParticipantRepository;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.communication.service.conversation.auth.ChannelAuthorizationService;
import de.tum.cit.aet.artemis.core.dto.UserPublicInfoDTO;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.tutorialgroup.api.TutorialGroupCommunicationApi;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class ConversationDTOService {

    private final UserRepository userRepository;

    private final ConversationParticipantRepository conversationParticipantRepository;

    private final ChannelAuthorizationService channelAuthorizationService;

    private final Optional<TutorialGroupCommunicationApi> tutorialGroupCommunicationApi;

    private final CourseRepository courseRepository;

    private final ChannelRepository channelRepository;

    public ConversationDTOService(UserRepository userRepository, ConversationParticipantRepository conversationParticipantRepository,
            ChannelAuthorizationService channelAuthorizationService, Optional<TutorialGroupCommunicationApi> tutorialGroupCommunicationApi, CourseRepository courseRepository,
            ChannelRepository channelRepository) {
        this.userRepository = userRepository;
        this.conversationParticipantRepository = conversationParticipantRepository;
        this.channelAuthorizationService = channelAuthorizationService;
        this.tutorialGroupCommunicationApi = tutorialGroupCommunicationApi;
        this.courseRepository = courseRepository;
        this.channelRepository = channelRepository;
    }

    /**
     * Creates a ConversationDTO from a Conversation
     *
     * @param conversation   the conversation to create the DTO from
     * @param requestingUser the user requesting the DTO
     * @return the created ConversationDTO
     */
    public ConversationDTO convertToDTO(Conversation conversation, User requestingUser) {
        if (conversation instanceof Channel channel) {
            return convertChannelToDTO(requestingUser, channel);
        }
        if (conversation instanceof OneToOneChat oneToOneChat) {
            return convertOneToOneChatToDto(requestingUser, oneToOneChat);
        }
        if (conversation instanceof GroupChat groupChat) {
            return convertGroupChatToDto(requestingUser, groupChat);
        }
        throw new IllegalArgumentException("Conversation type not supported");
    }

    /**
     * Creates a ConversationDTO from a Conversation
     * <p>
     * Does not set transient properties that require extra database queries
     *
     * @param conversation the conversation to create the DTO from
     * @return the created ConversationDTO
     */
    public ConversationDTO convertToDTOWithNoExtraDBCalls(Conversation conversation) {
        if (conversation instanceof Channel channel) {
            return new ChannelDTO(channel);
        }
        if (conversation instanceof OneToOneChat oneToOneChat) {
            return new OneToOneChatDTO(oneToOneChat);
        }
        if (conversation instanceof GroupChat groupChat) {
            return new GroupChatDTO(groupChat);
        }
        throw new IllegalArgumentException("Conversation type not supported");
    }

    /**
     * Creates a ChannelDTO from a Channel
     *
     * @param requestingUser the user requesting the DTO
     * @param channel        the channel to create the DTO from
     * @return the created ChannelDTO
     */
    @NonNull
    public ChannelDTO convertChannelToDTO(User requestingUser, Channel channel) {
        return findChannelDTO(requestingUser, channel).orElseThrow(() -> new EntityNotFoundException("Channel", channel.getId()));
    }

    /**
     * @param requestingUser the viewer
     * @param channel        the previously loaded channel
     * @return the personalized channel, or empty if the channel disappeared after the initial lookup
     */
    public Optional<ChannelDTO> findChannelDTO(User requestingUser, Channel channel) {
        return convertChannelsToDTOs(requestingUser, channel.getCourse().getId(), List.of(new ChannelDTO(channel))).stream().findFirst();
    }

    /**
     * Build the overview for channels of one course, including public channels the viewer has not joined.
     *
     * @param requestingUser the viewer with course roles
     * @param courseId       the course
     * @param channels       the channels in the course
     * @return the remaining channels in input order
     */
    public List<ChannelDTO> convertChannelsToDTOs(User requestingUser, long courseId, List<ChannelDTO> channels) {
        return convertChannelsToDTOs(requestingUser.getId(), channelAuthorizationService.isCourseInstructor(courseId, requestingUser), courseId, channels);
    }

    /**
     * Assemble linked channels using the same viewer permissions as the visibility check.
     *
     * @param viewerId   authorized viewer
     * @param instructor whether the viewer has instructor access
     * @param courseId   course containing the channels
     * @param channels   visible channels
     * @return channels with viewer settings in input order
     */
    public List<ChannelDTO> convertChannelsToDTOs(long viewerId, boolean instructor, long courseId, List<ChannelDTO> channels) {
        if (channels.isEmpty()) {
            return List.of();
        }
        var ids = channels.stream().map(ChannelDTO::getId).collect(Collectors.toSet());
        var settings = channelRepository.findOverview(ids, viewerId).stream().collect(Collectors.toMap(ChannelRepository.Overview::channelId, Function.identity()));
        // The left join returns a row even for non-members. Only a deleted channel has no row at all.
        if (settings.isEmpty()) {
            return List.of();
        }
        var groups = tutorialGroups(settings.keySet());
        int courseMembers = channels.stream().anyMatch(ChannelDTO::getIsCourseWide) ? courseRepository.countCourseMembers(courseId) : 0;
        return channels.stream().filter(channel -> settings.containsKey(channel.getId()))
                .map(channel -> channelOverview(viewerId, instructor, channel, settings.get(channel.getId()), groups, courseMembers)).toList();
    }

    private ChannelDTO channelOverview(long viewerId, boolean instructor, ChannelDTO dto, ChannelRepository.Overview row, Map<Long, Pair<Long, String>> groups, int courseMembers) {
        var participant = Optional.ofNullable(row.participantId())
                .map(id -> new ConversationParticipantSettingsView(id, row.moderator(), row.favorite(), row.hidden(), row.muted(), row.lastRead()));
        dto.setIsChannelModerator(Boolean.TRUE.equals(row.moderator()));
        dto.setHasChannelModerationRights(instructor || dto.getIsChannelModerator());
        dto.setIsMember(channelAuthorizationService.isMember(dto.getIsCourseWide(), participant));
        dto.setIsFavorite(Boolean.TRUE.equals(row.favorite()));
        dto.setIsHidden(Boolean.TRUE.equals(row.hidden()));
        dto.setIsMuted(Boolean.TRUE.equals(row.muted()));
        dto.setLastReadDate(row.lastRead());
        dto.setUnreadMessagesCount(row.unread());
        dto.setIsCreator(dto.getCreator() != null && dto.getCreator().getId().equals(viewerId));
        dto.setNumberOfMembers(dto.getIsCourseWide() ? courseMembers : Math.toIntExact(row.members()));
        setTutorialGroup(dto, groups);
        return dto;
    }

    /**
     * Loads shared data once for a membership broadcast. Skip a recipient if the channel or user disappeared.
     * A user who left the channel still has an overview row and receives the update.
     */
    Function<User, Optional<ConversationDTO>> membershipUpdates(Conversation conversation, Set<User> recipients) {
        if (conversation instanceof Channel channel) {
            var ids = Set.of(channel.getId());
            var userIds = recipients.stream().map(User::getId).collect(Collectors.toSet());
            var settings = channelRepository.findMembershipOverviews(channel.getId(), userIds).stream()
                    .collect(Collectors.toMap(ChannelRepository.Overview::userId, Function.identity()));
            var groups = tutorialGroups(ids);
            int courseMembers = channel.getIsCourseWide() ? courseRepository.countCourseMembers(channel.getCourse().getId()) : 0;
            var dates = channelRepository.findSubTypeReferenceDates(ids).stream().findFirst();
            return user -> Optional.ofNullable(settings.get(user.getId())).map(row -> {
                var dto = channelOverview(user.getId(), channelAuthorizationService.isCourseInstructor(channel.getCourse().getId(), user), new ChannelDTO(channel), row, groups,
                        courseMembers);
                dates.ifPresent(dto::setSubTypeReferenceDates);
                return dto;
            });
        }
        // Membership has just changed, so the participant collection on the caller's chat may be stale.
        var members = conversationParticipantRepository.findConversationParticipantsWithUserCourseRolesByConversationId(conversation.getId());
        return user -> Optional.of(chatOverview(user, conversation, members));
    }

    private Map<Long, Pair<Long, String>> tutorialGroups(Set<Long> channelIds) {
        return tutorialGroupCommunicationApi.map(api -> api.getTutorialGroupCommunicationDetails(channelIds)).orElseGet(Map::of);
    }

    private static void setTutorialGroup(ChannelDTO channel, Map<Long, Pair<Long, String>> groups) {
        var group = groups.get(channel.getId());
        if (group != null) {
            channel.setTutorialGroupId(group.getFirst());
            channel.setTutorialGroupTitle(group.getSecond());
        }
    }

    /**
     * Builds the visible channels with the participant settings and member counts already loaded for the conversation list.
     * Only the tutorial group details require a separate batch lookup.
     */
    Stream<ChannelDTO> convertChannelsForConversationList(User requestingUser, long courseId, List<ChannelDTO> channels, Map<Long, UserConversationInfo> userInfos,
            Map<Long, GeneralConversationInfo> generalInfos) {
        if (channels.isEmpty()) {
            return Stream.empty();
        }
        var groups = tutorialGroups(channels.stream().map(ChannelDTO::getId).collect(Collectors.toSet()));
        return channels.stream().map(dto -> {
            var info = userInfos.get(dto.getId());
            fillGeneralConversationDtoFields(dto, requestingUser.getId(), info, generalInfos.get(dto.getId()));
            var participant = Optional.ofNullable(info.getConversationParticipantSettingsView());
            dto.setIsChannelModerator(participant.map(ConversationParticipantSettingsView::isModerator).orElse(false));
            dto.setIsMember(channelAuthorizationService.isMember(dto.getIsCourseWide(), participant));
            dto.setHasChannelModerationRights(channelAuthorizationService.hasChannelModerationRights(courseId, requestingUser, participant));
            setTutorialGroup(dto, groups);
            return dto;
        });
    }

    /**
     * Creates a OneToOneChatDTO from a OneToOneChat
     *
     * @param requestingUser the user requesting the DTO
     * @param oneToOneChat   the one to one chat to create the DTO from
     * @return the created OneToOneChatDTO
     */
    @NonNull
    public OneToOneChatDTO convertOneToOneChatToDto(User requestingUser, OneToOneChat oneToOneChat) {
        return (OneToOneChatDTO) chatOverview(requestingUser, oneToOneChat, getConversationParticipants(oneToOneChat));
    }

    /**
     * Builds a direct or group chat for the course conversation list.
     *
     * @param chatEntries      the rows for this chat
     * @param requestingUserId the user requesting the DTO
     * @param userInfo         the current participant's settings and unread count
     * @param generalInfo      the chat's participant count
     * @return the chat and its members with their roles in this course
     */
    @NonNull
    public ConversationDTO convertChatToDto(List<ChatListEntry> chatEntries, long requestingUserId, UserConversationInfo userInfo, GeneralConversationInfo generalInfo) {
        var chat = chatEntries.getFirst();
        var members = getChatParticipantDTOs(chatEntries, requestingUserId);
        ConversationDTO dto;
        if (chat.groupChat()) {
            var group = new GroupChatDTO();
            group.setName(chat.groupName());
            group.setMembers(members);
            dto = group;
        }
        else {
            var direct = new OneToOneChatDTO();
            direct.setMembers(members);
            dto = direct;
        }
        dto.setId(chat.chatId());
        dto.setCreationDate(chat.creationDate());
        dto.setLastMessageDate(chat.lastMessageDate());
        if (chat.creatorId() != null) {
            dto.setCreator(new ConversationUserDTO(chat.creatorId(), chat.creatorLogin(), chat.creatorFirstName(), chat.creatorLastName(), chat.creatorImageUrl()));
        }
        fillGeneralConversationDtoFields(dto, requestingUserId, userInfo, generalInfo);

        return dto;
    }

    private Set<ConversationUserDTO> getChatParticipantDTOs(List<ChatListEntry> chatEntries, long requestingUserId) {
        var entriesByMember = chatEntries.stream().collect(Collectors.groupingBy(ChatListEntry::memberId));
        return entriesByMember.values().stream().map(entries -> {
            var member = entries.getFirst();
            var memberDTO = new ConversationUserDTO(member.memberId(), member.memberLogin(), member.memberFirstName(), member.memberLastName(), member.memberImageUrl());
            memberDTO.setIsRequestingUser(member.memberId() == requestingUserId);
            var roles = entries.stream().map(ChatListEntry::memberRole).filter(Objects::nonNull).collect(Collectors.toSet());
            UserPublicInfoDTO.assignRoleProperties(roles, memberDTO);
            return memberDTO;
        }).collect(Collectors.toSet());
    }

    /**
     * Creates a GroupChatDTO from a GroupChat
     *
     * @param requestingUser the user requesting the DTO
     * @param groupChat      the group chat to create the DTO from
     * @return the created GroupChatDTO
     */
    @NonNull
    public GroupChatDTO convertGroupChatToDto(User requestingUser, GroupChat groupChat) {
        return (GroupChatDTO) chatOverview(requestingUser, groupChat, getConversationParticipants(groupChat));
    }

    private ConversationDTO chatOverview(User requestingUser, Conversation chat, Set<ConversationParticipant> participants) {
        var viewer = participants.stream().filter(participant -> participant.getUser().getId().equals(requestingUser.getId())).findFirst();
        var members = getChatParticipantDTOs(requestingUser, chat.getCourse(), participants);
        ConversationDTO dto;
        if (chat instanceof GroupChat groupChat) {
            var group = new GroupChatDTO(groupChat);
            group.setMembers(members);
            dto = group;
        }
        else {
            var direct = new OneToOneChatDTO((OneToOneChat) chat);
            direct.setMembers(members);
            dto = direct;
        }
        setDTOPropertiesBasedOnParticipant(dto, viewer);
        setDTOCreatorProperty(requestingUser, chat, dto);
        dto.setNumberOfMembers(participants.size());
        return dto;
    }

    @NonNull
    private Set<ConversationParticipant> getConversationParticipants(Conversation conversation) {
        Set<ConversationParticipant> conversationParticipants;
        var participantsInitialized = Persistence.getPersistenceUtil().isLoaded(conversation, Conversation_.CONVERSATION_PARTICIPANTS)
                && conversation.getConversationParticipants() != null && !conversation.getConversationParticipants().isEmpty();
        if (participantsInitialized) {
            conversationParticipants = conversation.getConversationParticipants();
        }
        else {
            conversationParticipants = conversationParticipantRepository.findConversationParticipantsWithUserCourseRolesByConversationId(conversation.getId());
        }
        return conversationParticipants;
    }

    @NonNull
    private Set<ConversationUserDTO> getChatParticipantDTOs(User requestingUser, Course course, Set<ConversationParticipant> conversationParticipants) {
        return conversationParticipants.stream().map(ConversationParticipant::getUser).map(user -> {
            var userDTO = new ConversationUserDTO(user);
            userDTO.setIsRequestingUser(user.getId().equals(requestingUser.getId()));
            userDTO.setIsChannelModerator(null); // not needed for one to one chats
            var userWithGroups = user;
            var courseRolesInitialized = Persistence.getPersistenceUtil().isLoaded(user, User_.COURSE_ROLES) && user.getCourseRoles() != null;
            if (!courseRolesInitialized) {
                userWithGroups = userRepository.findByIdWithCourseRolesAndAuthoritiesElseThrow(user.getId());
            }
            UserPublicInfoDTO.assignRoleProperties(course, userWithGroups, userDTO);
            return userDTO;
        }).collect(Collectors.toSet());
    }

    private void setDTOPropertiesBasedOnParticipant(ConversationDTO conversationDTO, Optional<ConversationParticipant> participantOptional) {
        conversationDTO.setIsMember(participantOptional.isPresent());
        participantOptional.ifPresent(participant -> {
            conversationDTO.setLastReadDate(participant.getLastRead());
            conversationDTO.setUnreadMessagesCount(participant.getUnreadMessagesCount());
        });
        conversationDTO.setIsFavorite(participantOptional.map(ConversationParticipant::getIsFavorite).orElse(false));
        conversationDTO.setIsHidden(participantOptional.map(ConversationParticipant::getIsHidden).orElse(false));
        conversationDTO.setIsMuted(participantOptional.map(ConversationParticipant::getIsMuted).orElse(false));
    }

    private void setDTOCreatorProperty(User requestingUser, Conversation conversation, ConversationDTO conversationDTO) {
        if (conversation.getCreator() != null) {
            conversationDTO.setIsCreator(conversation.getCreator().getId().equals(requestingUser.getId()));
        }
        else {
            // Is the case for conversations created by the system such as tutorial group channels
            conversationDTO.setIsCreator(false);
        }
    }

    private void fillGeneralConversationDtoFields(ConversationDTO conversationDTO, long requestingUserId, UserConversationInfo userInfo, GeneralConversationInfo generalInfo) {
        var participantOptional = Optional.ofNullable(userInfo.getConversationParticipantSettingsView());

        conversationDTO.setIsMember(participantOptional.isPresent());
        conversationDTO.setIsFavorite(participantOptional.map(ConversationParticipantSettingsView::isFavorite).orElse(false));
        conversationDTO.setIsHidden(participantOptional.map(ConversationParticipantSettingsView::isHidden).orElse(false));
        conversationDTO.setIsMuted(participantOptional.map(ConversationParticipantSettingsView::isMuted).orElse(false));

        participantOptional.ifPresent(participant -> conversationDTO.setLastReadDate(participant.lastRead()));

        conversationDTO.setUnreadMessagesCount(userInfo.getUnreadMessagesCount());
        conversationDTO.setNumberOfMembers(generalInfo.getNumberOfParticipants());

        var creator = conversationDTO.getCreator();
        conversationDTO.setIsCreator(creator != null && creator.getId() == requestingUserId);
    }
}
