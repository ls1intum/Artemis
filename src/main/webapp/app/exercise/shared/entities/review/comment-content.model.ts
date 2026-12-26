import { ConsistencyIssueCategory } from 'app/openapi/model/consistency-issue-category';
import { Severity } from 'app/openapi/model/severity';

/**
 * The maximum length of a review comment's text, matching the server's @Size limit in UserCommentContentDTO and
 * ConsistencyIssueCommentContentDTO. The comment inputs stop at this length, because the server rejects longer texts.
 */
export const REVIEW_COMMENT_TEXT_MAX_LENGTH = 10000;

export enum CommentContentType {
    USER = 'USER',
    CONSISTENCY_CHECK = 'CONSISTENCY_CHECK',
}

export interface UserCommentContent {
    contentType: CommentContentType.USER;
    text: string;
}

export interface InlineCodeChange {
    startLine: number;
    endLine: number;
    // expectedCode/replacementCode may be absent in the response: the server serializes this DTO with
    // @JsonInclude(NON_EMPTY), which omits empty strings (e.g. an empty replacementCode for a pure deletion).
    // Consumers must treat an absent value as an empty string.
    expectedCode?: string;
    replacementCode?: string;
    applied: boolean;
}

export interface ConsistencyIssueCommentContent {
    contentType: CommentContentType.CONSISTENCY_CHECK;
    severity: Severity;
    category: ConsistencyIssueCategory;
    text: string;
    suggestedFix?: InlineCodeChange | null;
}

export type CommentContent = UserCommentContent | ConsistencyIssueCommentContent;
