package de.tum.cit.aet.artemis.communication.service.conversation;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.persistence.Persistence;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.domain.User_;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.communication.domain.ConversationParticipant;
import de.tum.cit.aet.artemis.communication.domain.ConversationParticipantSettingsView;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation_;
import de.tum.cit.aet.artemis.communication.domain.conversation.GroupChat;
import de.tum.cit.aet.artemis.communication.domain.conversation.OneToOneChat;
import de.tum.cit.aet.artemis.communication.domain.conversation.OneToOneChatListEntry;
import de.tum.cit.aet.artemis.communication.dto.ChannelDTO;
import de.tum.cit.aet.artemis.communication.dto.ConversationDTO;
import de.tum.cit.aet.artemis.communication.dto.ConversationSummary;
import de.tum.cit.aet.artemis.communication.dto.ConversationUserDTO;
import de.tum.cit.aet.artemis.communication.dto.GeneralConversationInfo;
import de.tum.cit.aet.artemis.communication.dto.GroupChatDTO;
import de.tum.cit.aet.artemis.communication.dto.OneToOneChatDTO;
import de.tum.cit.aet.artemis.communication.dto.UserConversationInfo;
import de.tum.cit.aet.artemis.communication.repository.ConversationParticipantRepository;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.communication.service.conversation.auth.ChannelAuthorizationService;
import de.tum.cit.aet.artemis.core.dto.UserPublicInfoDTO;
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
     *
     * @param summary        the conversation summary to create the DTO from
     * @param requestingUser the user requesting the DTO
     * @return the created ConversationDTO
     */
    public ConversationDTO convertToDTO(ConversationSummary summary, User requestingUser) {
        if (summary.conversation() instanceof Channel channel) {
            return convertChannelToDTO(requestingUser, channel, summary);
        }
        if (summary.conversation() instanceof GroupChat groupChat) {
            return convertGroupChatToDto(requestingUser, groupChat, summary);
        }
        throw new IllegalArgumentException("Conversation type not supported");
    }

    /**
     * Fills in the dates of the exercise, lecture or exam each channel references.
     *
     * The conversation sidebar marks a channel as current from these dates. They are set separately, and for a whole
     * collection at once, because taking them off {@code channel.getExercise()} would resolve one lazy proxy per
     * channel — and every caller here produces channels in bulk.
     *
     * @param conversations the conversations to fill the reference dates in on; non-channels are ignored
     */
    public void fillSubTypeReferenceDates(Collection<? extends ConversationDTO> conversations) {
        Map<Long, ChannelDTO> channelsById = conversations.stream().filter(ChannelDTO.class::isInstance).map(ChannelDTO.class::cast)
                .collect(Collectors.toMap(ChannelDTO::getId, Function.identity(), (first, ignored) -> first));
        if (channelsById.isEmpty()) {
            return;
        }
        for (var referenceDates : channelRepository.findSubTypeReferenceDates(channelsById.keySet())) {
            ChannelDTO channel = channelsById.get(referenceDates.channelId());
            if (channel != null) {
                channel.setSubTypeReferenceDates(referenceDates);
            }
        }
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
        return convertChannelsToDTOs(requestingUser, List.of(channel)).getFirst();
    }

    /**
     * Build the overview for channels of one course, including public channels the viewer has not joined.
     *
     * @param requestingUser the viewer with course roles
     * @param channels       the channels in the course
     * @return the channels in input order
     */
    public List<ChannelDTO> convertChannelsToDTOs(User requestingUser, List<Channel> channels) {
        if (channels.isEmpty()) {
            return List.of();
        }
        var ids = channels.stream().map(Channel::getId).collect(Collectors.toSet());
        var settings = channelRepository.findOverview(ids, requestingUser.getId()).stream().collect(Collectors.toMap(ChannelRepository.Overview::channelId, Function.identity()));
        var groups = tutorialGroupCommunicationApi.map(api -> api.getTutorialGroupCommunicationDetails(ids)).orElseGet(Map::of);
        int courseMembers = channels.stream().anyMatch(Channel::getIsCourseWide) ? courseRepository.countCourseMembers(channels.getFirst().getCourse().getId()) : 0;
        return channels.stream().map(channel -> {
            var dto = new ChannelDTO(channel);
            var row = settings.get(channel.getId());
            var participant = Optional.ofNullable(row.participantId())
                    .map(id -> new ConversationParticipantSettingsView(id, row.moderator(), row.favorite(), row.hidden(), row.muted(), row.lastRead()));
            dto.setIsChannelModerator(Boolean.TRUE.equals(row.moderator()));
            dto.setHasChannelModerationRights(channelAuthorizationService.hasChannelModerationRights(channel, requestingUser, participant));
            dto.setIsMember(channelAuthorizationService.isMember(channel, participant));
            dto.setIsFavorite(Boolean.TRUE.equals(row.favorite()));
            dto.setIsHidden(Boolean.TRUE.equals(row.hidden()));
            dto.setIsMuted(Boolean.TRUE.equals(row.muted()));
            dto.setLastReadDate(row.lastRead());
            dto.setUnreadMessagesCount(row.unread());
            setDTOCreatorProperty(requestingUser, channel, dto);
            dto.setNumberOfMembers(channel.getIsCourseWide() ? courseMembers : Math.toIntExact(row.members()));
            var group = groups.get(channel.getId());
            if (group != null) {
                dto.setTutorialGroupId(group.getFirst());
                dto.setTutorialGroupTitle(group.getSecond());
            }
            return dto;
        }).toList();
    }

    /**
     * Creates a ChannelDTO from a Channel
     *
     * @param requestingUser the user requesting the DTO
     * @param channel        the channel to create the DTO from
     * @param channelSummary additional data about the channel
     * @return the created ChannelDTO
     */
    @NonNull
    private ChannelDTO convertChannelToDTO(User requestingUser, Channel channel, ConversationSummary channelSummary) {
        var channelDTO = new ChannelDTO(channel);
        fillGeneralConversationDtoFields(channelDTO, requestingUser.getId(), channelSummary.userConversationInfo(), channelSummary.generalConversationInfo());

        // channel-DTO specific fields
        var participantOptional = Optional.ofNullable(channelSummary.userConversationInfo().getConversationParticipantSettingsView());
        channelDTO.setIsChannelModerator(participantOptional.map(ConversationParticipantSettingsView::isModerator).orElse(false));

        channelDTO.setIsMember(channelAuthorizationService.isMember(channel, participantOptional));
        channelDTO.setHasChannelModerationRights(channelAuthorizationService.hasChannelModerationRights(channel, requestingUser, participantOptional));

        if (tutorialGroupCommunicationApi.isPresent()) {
            var tutorialGroupCommunicationDetails = tutorialGroupCommunicationApi.get().getTutorialGroupCommunicationDetails(channel.getId());
            if (tutorialGroupCommunicationDetails != null) {
                channelDTO.setTutorialGroupId(tutorialGroupCommunicationDetails.getFirst());
                channelDTO.setTutorialGroupTitle(tutorialGroupCommunicationDetails.getSecond());
            }
        }

        return channelDTO;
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
        var course = oneToOneChat.getCourse();
        Set<ConversationParticipant> conversationParticipants = getConversationParticipants(oneToOneChat);
        var participantOfRequestingUser = conversationParticipants.stream()
                .filter(conversationParticipant -> conversationParticipant.getUser().getId().equals(requestingUser.getId())).findFirst();
        Set<ConversationUserDTO> chatParticipants = getChatParticipantDTOs(requestingUser, course, conversationParticipants);
        var oneToOneChatDTO = new OneToOneChatDTO(oneToOneChat);
        setDTOPropertiesBasedOnParticipant(oneToOneChatDTO, participantOfRequestingUser);
        setDTOCreatorProperty(requestingUser, oneToOneChat, oneToOneChatDTO);
        oneToOneChatDTO.setMembers(chatParticipants);
        oneToOneChatDTO.setNumberOfMembers(conversationParticipants.size());
        return oneToOneChatDTO;
    }

    /**
     * Creates a OneToOneChatDTO for the course list from the projected chat and participant rows.
     *
     * @param chatEntries      the rows for this chat
     * @param requestingUserId the user requesting the DTO
     * @param userInfo         the current participant's settings and unread count
     * @param generalInfo      the chat's participant count
     * @return the created OneToOneChatDTO
     */
    @NonNull
    public OneToOneChatDTO convertOneToOneChatToDto(List<OneToOneChatListEntry> chatEntries, long requestingUserId, UserConversationInfo userInfo,
            GeneralConversationInfo generalInfo) {
        var chat = chatEntries.getFirst();
        var dto = new OneToOneChatDTO();
        dto.setId(chat.chatId());
        dto.setCreationDate(chat.creationDate());
        dto.setLastMessageDate(chat.lastMessageDate());
        if (chat.creatorId() != null) {
            dto.setCreator(new ConversationUserDTO(chat.creatorId(), chat.creatorLogin(), chat.creatorFirstName(), chat.creatorLastName(), chat.creatorImageUrl()));
        }
        fillGeneralConversationDtoFields(dto, requestingUserId, userInfo, generalInfo);

        var entriesByMember = chatEntries.stream().collect(Collectors.groupingBy(OneToOneChatListEntry::memberId));
        dto.setMembers(entriesByMember.values().stream().map(entries -> {
            var member = entries.getFirst();
            var memberDTO = new ConversationUserDTO(member.memberId(), member.memberLogin(), member.memberFirstName(), member.memberLastName(), member.memberImageUrl());
            memberDTO.setIsRequestingUser(member.memberId() == requestingUserId);
            var roles = entries.stream().map(OneToOneChatListEntry::memberRole).filter(Objects::nonNull).collect(Collectors.toSet());
            UserPublicInfoDTO.assignRoleProperties(roles, memberDTO);
            return memberDTO;
        }).collect(Collectors.toSet()));
        return dto;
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
        var course = groupChat.getCourse();
        Set<ConversationParticipant> conversationParticipants = getConversationParticipants(groupChat);
        var participantOfRequestingUser = conversationParticipants.stream()
                .filter(conversationParticipant -> conversationParticipant.getUser().getId().equals(requestingUser.getId())).findFirst();
        Set<ConversationUserDTO> chatParticipants = getChatParticipantDTOs(requestingUser, course, conversationParticipants);
        var groupChatDTO = new GroupChatDTO(groupChat);
        setDTOPropertiesBasedOnParticipant(groupChatDTO, participantOfRequestingUser);
        setDTOCreatorProperty(requestingUser, groupChat, groupChatDTO);
        groupChatDTO.setMembers(chatParticipants);
        groupChatDTO.setNumberOfMembers(conversationParticipants.size());
        return groupChatDTO;
    }

    /**
     * Creates a GroupChatDTO from a GroupChat
     *
     * @param requestingUser   the user requesting the DTO
     * @param groupChat        the group chat to create the DTO from
     * @param groupChatSummary additional data about the groupChat
     * @return the created GroupChatDTO
     */
    @NonNull
    private GroupChatDTO convertGroupChatToDto(User requestingUser, GroupChat groupChat, ConversationSummary groupChatSummary) {
        var groupChatDTO = new GroupChatDTO(groupChat);
        fillGeneralConversationDtoFields(groupChatDTO, requestingUser.getId(), groupChatSummary.userConversationInfo(), groupChatSummary.generalConversationInfo());

        // groupChat-DTO specific fields
        Set<ConversationUserDTO> chatParticipants = getChatParticipantDTOs(requestingUser, groupChat.getCourse(), getConversationParticipants(groupChat));
        groupChatDTO.setMembers(chatParticipants);
        return groupChatDTO;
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
            conversationParticipants = conversationParticipantRepository.findConversationParticipantsByConversationId(conversation.getId());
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
