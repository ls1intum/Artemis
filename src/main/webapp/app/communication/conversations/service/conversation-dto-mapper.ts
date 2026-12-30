import { ChannelDTO } from 'app/communication/shared/entities/conversation/channel.model';
import { ConversationDTO, ConversationType } from 'app/communication/shared/entities/conversation/conversation.model';
import { ConversationUserDTO } from 'app/communication/shared/entities/conversation/conversation-user-dto.model';
import { GroupChatDTO } from 'app/communication/shared/entities/conversation/group-chat.model';
import { convertDateStringFromServer } from 'app/foundation/util/date.utils';
import { Channel } from 'app/openapi/model/channel';
import { ConversationUser } from 'app/openapi/model/conversation-user';
import { GroupChat } from 'app/openapi/model/group-chat';

function toConversationUserDTO(user: ConversationUser): ConversationUserDTO {
    const dto = new ConversationUserDTO();
    dto.id = user.id;
    dto.login = user.login;
    dto.name = user.name;
    dto.firstName = user.firstName;
    dto.lastName = user.lastName;
    dto.imageUrl = user.imageUrl;
    dto.isInstructor = user.isInstructor;
    dto.isEditor = user.isEditor;
    dto.isTeachingAssistant = user.isTeachingAssistant;
    dto.isStudent = user.isStudent;
    dto.isChannelModerator = user.isChannelModerator;
    dto.isRequestingUser = user.isRequestingUser;
    return dto;
}

function mapConversationFields(source: Channel | GroupChat, dto: ConversationDTO): void {
    dto.id = source.id;
    dto.creationDate = convertDateStringFromServer(source.creationDate);
    dto.lastMessageDate = convertDateStringFromServer(source.lastMessageDate);
    dto.creator = source.creator && toConversationUserDTO(source.creator);
    dto.lastReadDate = convertDateStringFromServer(source.lastReadDate);
    dto.unreadMessagesCount = source.unreadMessagesCount;
    dto.isFavorite = source.isFavorite;
    dto.isHidden = source.isHidden;
    dto.isMuted = source.isMuted;
    dto.isCreator = source.isCreator;
    dto.isMember = source.isMember;
    dto.numberOfMembers = source.numberOfMembers;
}

/**
 * Converts a channel of the generated client to the class that the conversation screens and the websocket messages share.
 * @param channel the channel the server sent
 */
export function toChannelDTO(channel: Channel): ChannelDTO {
    const dto = new ChannelDTO();
    mapConversationFields(channel, dto);
    dto.name = channel.name;
    dto.description = channel.description;
    dto.topic = channel.topic;
    dto.isPublic = !!channel.isPublic;
    dto.isAnnouncementChannel = !!channel.isAnnouncementChannel;
    dto.isArchived = !!channel.isArchived;
    dto.isCourseWide = !!channel.isCourseWide;
    dto.hasChannelModerationRights = !!channel.hasChannelModerationRights;
    dto.isChannelModerator = !!channel.isChannelModerator;
    dto.tutorialGroupId = channel.tutorialGroupId;
    dto.tutorialGroupTitle = channel.tutorialGroupTitle;
    dto.subType = channel.subType;
    dto.subTypeReferenceId = channel.subTypeReferenceId;
    dto.subTypeReferenceStartDate = convertDateStringFromServer(channel.subTypeReferenceStartDate);
    dto.subTypeReferenceEndDate = convertDateStringFromServer(channel.subTypeReferenceEndDate);
    return dto;
}

/**
 * Converts a group chat of the generated client, including its members.
 * @param groupChat the group chat the server sent
 */
export function toGroupChatDTO(groupChat: GroupChat): GroupChatDTO {
    const dto = new GroupChatDTO();
    mapConversationFields(groupChat, dto);
    dto.name = groupChat.name;
    dto.members = groupChat.members?.map(toConversationUserDTO);
    return dto;
}

/**
 * Creates the request to create or update a channel. The server ignores every other field of a channel.
 * @param channel the new content of the channel
 */
export function toChannelRequest(channel: ChannelDTO): Channel {
    return {
        type: ConversationType.CHANNEL,
        name: channel.name,
        description: channel.description,
        topic: channel.topic,
        isPublic: channel.isPublic,
        isAnnouncementChannel: channel.isAnnouncementChannel,
        isArchived: channel.isArchived,
        isCourseWide: channel.isCourseWide,
    };
}
