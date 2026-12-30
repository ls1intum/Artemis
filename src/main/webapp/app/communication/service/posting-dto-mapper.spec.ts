import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { CommunicationCrudAction } from 'app/communication/communication.util';
import { toPost, toPostUpdate, toReactionRequest, toSavedPosting } from 'app/communication/service/posting-dto-mapper';
import { AnswerPost } from 'app/communication/shared/entities/answer-post.model';
import { ConversationType } from 'app/communication/shared/entities/conversation/conversation.model';
import { Post } from 'app/communication/shared/entities/post.model';
import { AnswerPostResponse } from 'app/openapi/model/answer-post-response';
import { DisplayPriority } from 'app/openapi/model/display-priority';
import { PostResponse } from 'app/openapi/model/post-response';
import { Posting as SavedPosting } from 'app/openapi/model/posting';
import { PostingType } from 'app/openapi/model/posting-type';
import { SavedPostStatus } from 'app/openapi/model/saved-post-status';
import { UserRole } from 'app/openapi/model/user-role';

describe('posting DTO mapper', () => {
    const now = new Date('2026-12-29T12:00:00Z');
    const answer: AnswerPostResponse = {
        id: 21,
        author: { id: 2, name: 'Tina Tutor', imageUrl: 'tina.png', bot: false },
        authorRole: UserRole.Tutor,
        creationDate: '2026-12-29T10:01:00Z',
        updatedDate: '2026-12-29T10:02:00Z',
        content: 'an answer',
        resolvesPost: true,
        isSaved: true,
        hasForwardedMessages: false,
        verified: false,
        post: { id: 11, conversation: { id: 31, type: 'channel', name: 'general', isCourseWide: true } },
        reactions: [{ id: 41, emojiId: 'smile', creationDate: '2026-12-29T10:03:00Z', user: { id: 3, name: 'Stu Dent' } }],
    };
    const message: PostResponse = {
        id: 11,
        author: { id: 1, name: 'Iris', bot: true },
        authorRole: UserRole.Instructor,
        creationDate: '2026-12-29T10:00:00Z',
        updatedDate: '2026-12-29T10:04:00Z',
        content: 'a message',
        title: 'a title',
        visibleForStudents: true,
        displayPriority: DisplayPriority.Pinned,
        conversation: {
            id: 31,
            type: 'channel',
            name: 'general',
            isPublic: true,
            isAnnouncementChannel: true,
            isArchived: true,
            isCourseWide: true,
            lastMessageDate: '2026-12-29T10:05:00Z',
        },
        plagiarismCase: { id: 51 },
        resolved: true,
        isSaved: true,
        hasForwardedMessages: true,
        reactions: [{ id: 42, emojiId: 'heart', creationDate: '2026-12-29T10:06:00Z', user: { id: 3, name: 'Stu Dent' } }],
        answers: [answer],
    };

    beforeEach(() => {
        vi.useFakeTimers({ now });
    });

    afterEach(() => {
        vi.useRealTimers();
    });

    it('loses no value the server sent', () => {
        const sent = JSON.parse(JSON.stringify(message), (_key, value) => (typeof value === 'string' && /^\d{4}-\d\d-\d\dT/.test(value) ? new Date(value).toISOString() : value));
        expect(JSON.parse(JSON.stringify(toPost(message)))).toMatchObject(sent);
    });

    it.each([
        ['channel', ConversationType.CHANNEL],
        ['groupChat', ConversationType.GROUP_CHAT],
        ['oneToOneChat', ConversationType.ONE_TO_ONE],
    ] as const)('keeps the conversation type %s', (type, expected) => {
        expect(toPost({ ...message, conversation: { id: 31, type } }).conversation?.type).toBe(expected);
    });

    it('gives a message from the websocket the same form as one from the list', () => {
        expect(toPostUpdate({ post: message, action: CommunicationCrudAction.UPDATE })).toEqual({ post: toPost(message), action: CommunicationCrudAction.UPDATE });
    });

    it('counts a message or an answer from the websocket without a creation date as created now', () => {
        const { post } = toPostUpdate({
            post: { ...message, creationDate: undefined, answers: [{ ...answer, creationDate: undefined }] },
            action: CommunicationCrudAction.CREATE,
        });
        expect(post.creationDate?.toDate()).toEqual(now);
        expect(post.answers?.[0].creationDate?.toDate()).toEqual(now);
    });

    it('says whether a reaction belongs to a message or to an answer, because their ids overlap', () => {
        expect(toReactionRequest({ emojiId: 'smile', post: { id: 42 } })).toEqual({ emojiId: 'smile', relatedPostId: 42, postingType: PostingType.Post });
        expect(toReactionRequest({ emojiId: 'smile', answerPost: { id: 42 } })).toEqual({ emojiId: 'smile', relatedPostId: 42, postingType: PostingType.Answer });
    });

    describe('saved messages and answers', () => {
        const saved: SavedPosting = {
            id: 21,
            author: { id: 2, name: 'Tina Tutor', imageUrl: 'tina.png', bot: false },
            creationDate: '2026-12-29T10:01:00Z',
            updatedDate: '2026-12-29T10:02:00Z',
            content: 'an answer',
            isSaved: true,
            savedPostStatus: SavedPostStatus.Archived,
            reactions: [{ id: 41, emojiId: 'smile', creationDate: '2026-12-29T10:03:00Z', user: { id: 3, name: 'Stu Dent', bot: false }, relatedPostId: 21 }],
            conversation: { id: 31, title: 'general', type: 'CHANNEL' },
            postingType: PostingType.Answer,
            referencePostId: 11,
        };

        it('keeps what the list shows and what it needs to open the message', () => {
            const posting = toSavedPosting(saved);
            expect(posting).toMatchObject({
                id: 21,
                author: { id: 2, name: 'Tina Tutor', imageUrl: 'tina.png', bot: false },
                content: 'an answer',
                isSaved: true,
                savedPostStatus: 'ARCHIVED',
                reactions: [{ id: 41, emojiId: 'smile' }],
                conversation: { id: 31, title: 'general', type: ConversationType.CHANNEL },
                postingType: 'ANSWER',
                referencePostId: 11,
            });
            expect(posting.creationDate?.toISOString()).toBe('2026-12-29T10:01:00.000Z');
            expect(posting.updatedDate?.toISOString()).toBe('2026-12-29T10:02:00.000Z');
        });

        it('creates an instance of the class that the later requests are chosen by', () => {
            expect(toSavedPosting(saved)).toBeInstanceOf(AnswerPost);
            expect(toSavedPosting({ ...saved, postingType: PostingType.Post })).toBeInstanceOf(Post);
        });

        it('does not take a group chat without a name for a channel or for a missing conversation', () => {
            const { conversation } = toSavedPosting({ ...saved, conversation: { id: 31, title: null, type: 'DIRECT' } });
            expect(conversation?.title).toBe('');
            expect(conversation?.type).toBe(ConversationType.ONE_TO_ONE);
        });
    });
});
