import { CommentThreadLocationType } from 'app/openapi/model/comment-thread-location-type';

/** Where a review thread is shown in the editor. */
export interface ReviewThreadLocation {
    threadId: number;
    targetType: CommentThreadLocationType;
    auxiliaryRepositoryId?: number;
    filePath?: string;
    lineNumber?: number;
}
