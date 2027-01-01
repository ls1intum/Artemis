import { Comment } from 'app/openapi/model/comment';
import { CommentThread } from 'app/openapi/model/comment-thread';

export enum ReviewThreadSyncAction {
    THREAD_CREATED = 'THREAD_CREATED',
    THREAD_UPDATED = 'THREAD_UPDATED',
    COMMENT_CREATED = 'COMMENT_CREATED',
    COMMENT_UPDATED = 'COMMENT_UPDATED',
    COMMENT_DELETED = 'COMMENT_DELETED',
    GROUP_UPDATED = 'GROUP_UPDATED',
}

export interface ReviewThreadSyncUpdate {
    action: ReviewThreadSyncAction;
    exerciseId: number;
    thread?: CommentThread;
    comment?: Comment;
    commentId?: number;
    threadIds?: number[];
    groupId?: number;
}
