import dayjs from 'dayjs/esm';
import { User } from 'app/account/user/user.model';
import { AnswerPost } from 'app/communication/shared/entities/answer-post.model';
import { Channel } from 'app/communication/shared/entities/conversation/channel.model';
import { Conversation, ConversationType } from 'app/communication/shared/entities/conversation/conversation.model';
import { PostBroadcastDTO, PostUpdate } from 'app/communication/shared/entities/post-broadcast-dto.model';
import { Post } from 'app/communication/shared/entities/post.model';
import { Posting } from 'app/communication/shared/entities/posting.model';
import { Reaction } from 'app/communication/shared/entities/reaction.model';
import { convertDateStringFromServer } from 'app/foundation/util/date.utils';
import { AnswerMessage } from 'app/openapi/model/answer-message';
import { AnswerPostResponse } from 'app/openapi/model/answer-post-response';
import { ConversationRef, ConversationRefTypeEnum } from 'app/openapi/model/conversation-ref';
import { DisplayPriority } from 'app/openapi/model/display-priority';
import { PlagiarismPostCreationResponse } from 'app/openapi/model/plagiarism-post-creation-response';
import { PostResponse } from 'app/openapi/model/post-response';
import { Posting as SavedPosting } from 'app/openapi/model/posting';
import { PostingType } from 'app/openapi/model/posting-type';
import { Reaction as ReactionDTO } from 'app/openapi/model/reaction';
import { ReactionResponse } from 'app/openapi/model/reaction-response';
import { ConversationType as SavedConversationType } from 'app/openapi/model/conversation-type';
import { UserSummary } from 'app/openapi/model/user-summary';
import { VerifiedBy } from 'app/openapi/model/verified-by';

const CONVERSATION_TYPES: Record<ConversationRefTypeEnum, ConversationType> = {
    channel: ConversationType.CHANNEL,
    groupChat: ConversationType.GROUP_CHAT,
    oneToOneChat: ConversationType.ONE_TO_ONE,
};

/** For a saved message the server only tells channels from other chats, so a group chat counts as a one-to-one chat here. */
const SAVED_CONVERSATION_TYPES: Record<SavedConversationType, ConversationType> = {
    CHANNEL: ConversationType.CHANNEL,
    DIRECT: ConversationType.ONE_TO_ONE,
};

function toUser(source: Partial<UserSummary> & Partial<VerifiedBy>): User {
    const user = new User(source.id, source.login, source.firstName, source.lastName);
    user.name = source.name;
    user.imageUrl = source.imageUrl;
    user.bot = source.bot;
    return user;
}

/** A conversation as a message carries it. The server sets the fields of a channel only if the conversation is one. */
type MessageConversation = Conversation & Partial<Pick<Channel, 'name' | 'isPublic' | 'isAnnouncementChannel' | 'isArchived' | 'isCourseWide'>>;

function toConversation(source: ConversationRef): MessageConversation {
    return {
        id: source.id,
        type: CONVERSATION_TYPES[source.type],
        name: source.name,
        isPublic: source.isPublic,
        isAnnouncementChannel: source.isAnnouncementChannel,
        isArchived: source.isArchived,
        isCourseWide: source.isCourseWide,
        lastMessageDate: convertDateStringFromServer(source.lastMessageDate),
    };
}

/**
 * Converts a reaction, both one inside a message or an answer and the one the server sends after creating it.
 * @param source the reaction the server sent
 */
export function toReaction(source: ReactionResponse | ReactionDTO): Reaction {
    return {
        id: source.id,
        user: source.user && toUser(source.user),
        emojiId: source.emojiId,
        creationDate: convertDateStringFromServer(source.creationDate),
    };
}

/**
 * Converts an answer. Answers inside a message, single answers and answers in websocket messages all pass through here, so cached answers have one shape.
 * Only an answer the user knows from a forwarded message comes without its message.
 * @param source the answer the server sent
 */
export function toAnswerPost(source: AnswerPostResponse): AnswerPost {
    return {
        id: source.id,
        author: source.author && toUser(source.author),
        authorRole: source.authorRole,
        creationDate: convertDateStringFromServer(source.creationDate),
        updatedDate: convertDateStringFromServer(source.updatedDate),
        content: source.content,
        resolvesPost: source.resolvesPost,
        isSaved: source.isSaved,
        hasForwardedMessages: source.hasForwardedMessages,
        verified: source.verified,
        reactions: source.reactions?.map(toReaction),
        post: source.post && { id: source.post.id, conversation: source.post.conversation && toConversation(source.post.conversation) },
    };
}

/**
 * Converts the answer the server sends after a tutor approved it. Its message has only an id.
 * @param source the approved answer
 */
export function toApprovedAnswerPost(source: AnswerMessage): AnswerPost {
    return {
        id: source.id,
        author: source.author && toUser(source.author),
        creationDate: convertDateStringFromServer(source.creationDate),
        updatedDate: convertDateStringFromServer(source.updatedDate),
        content: source.content,
        resolvesPost: !!source.resolvesPost,
        isSaved: source.isSaved,
        verified: source.verified,
        verifiedBy: source.verifiedBy && toUser(source.verifiedBy),
        verifiedAt: convertDateStringFromServer(source.verifiedAt),
        confidenceScore: source.confidenceScore,
        reactions: source.reactions?.map(toReaction),
        post: source.post && { id: source.post.id },
    };
}

/**
 * Converts a message with its answers and reactions. The message list, single messages and websocket messages all pass through here, so cached messages have one
 * shape. The posts of a plagiarism case have the same form.
 * @param source the message the server sent
 */
export function toPost(source: PostResponse): Post {
    const post: Post = {
        id: source.id,
        author: source.author && toUser(source.author),
        authorRole: source.authorRole,
        creationDate: convertDateStringFromServer(source.creationDate),
        updatedDate: convertDateStringFromServer(source.updatedDate),
        content: source.content,
        title: source.title,
        visibleForStudents: source.visibleForStudents,
        displayPriority: source.displayPriority ?? DisplayPriority.None,
        conversation: source.conversation && toConversation(source.conversation),
        plagiarismCase: source.plagiarismCase && { id: source.plagiarismCase.id },
        resolved: source.resolved,
        isSaved: source.isSaved,
        hasForwardedMessages: source.hasForwardedMessages,
        reactions: source.reactions?.map(toReaction),
        answers: source.answers?.map(toAnswerPost),
    };
    // The author of the message may mark an answer as resolving, but the reference an answer has to its message comes without the author.
    post.answers?.forEach((answer) => {
        if (answer.post) {
            answer.post.author = post.author;
        }
    });
    return post;
}

/**
 * Converts the post the server sends after an instructor notified the student of a plagiarism case. It has no answers or reactions yet.
 * @param source the created post
 */
export function toCreatedPlagiarismPost(source: PlagiarismPostCreationResponse): Post {
    return {
        id: source.id,
        author: toUser(source.author),
        authorRole: source.authorRole,
        creationDate: convertDateStringFromServer(source.creationDate),
        content: source.content,
        title: source.title,
        visibleForStudents: source.visibleForStudents,
        displayPriority: source.displayPriority,
        plagiarismCase: { id: source.plagiarismCase.id },
        resolved: source.resolved,
        reactions: [],
        answers: [],
        forwardedPosts: [],
        forwardedAnswerPosts: [],
    };
}

/**
 * Converts a saved message or answer. The result is an instance of its class, because removing it or changing its status depends on the class.
 * @param source the saved message or answer
 */
export function toSavedPosting(source: SavedPosting): Posting {
    const posting = source.postingType === PostingType.Post ? new Post() : new AnswerPost();
    posting.id = source.id;
    posting.referencePostId = source.referencePostId;
    posting.author = toUser(source.author);
    posting.creationDate = convertDateStringFromServer(source.creationDate);
    posting.updatedDate = convertDateStringFromServer(source.updatedDate);
    posting.content = source.content;
    posting.isSaved = source.isSaved;
    posting.savedPostStatus = source.savedPostStatus;
    posting.postingType = source.postingType;
    posting.reactions = source.reactions?.map(toReaction);
    posting.conversation = {
        id: source.conversation.id,
        type: SAVED_CONVERSATION_TYPES[source.conversation.type],
        // A group chat without a name has no title. The list then shows only the icon of the conversation.
        title: source.conversation.title ?? '',
    };
    return posting;
}

/**
 * Converts a websocket message about a new, changed or deleted message. A message or an answer without a creation date counts as created now.
 * @param broadcast the websocket message
 */
export function toPostUpdate(broadcast: PostBroadcastDTO): PostUpdate {
    const post = toPost(broadcast.post);
    post.creationDate ??= dayjs();
    post.answers?.forEach((answer) => (answer.creationDate ??= dayjs()));
    return { post, action: broadcast.action };
}

/**
 * Creates the request to react to a message or an answer. The id alone does not identify the posting, because messages and answers are numbered independently and
 * the same value regularly denotes one of each. The posting type says which.
 * @param reaction the new reaction, with the message or the answer it belongs to
 */
export function toReactionRequest(reaction: Reaction): ReactionDTO {
    return reaction.post
        ? { emojiId: reaction.emojiId!, relatedPostId: reaction.post.id!, postingType: PostingType.Post }
        : { emojiId: reaction.emojiId!, relatedPostId: reaction.answerPost!.id!, postingType: PostingType.Answer };
}
