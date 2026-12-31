import { Service, inject } from '@angular/core';
import { HttpContext, HttpResponse } from '@angular/common/http';
import { EMPTY, Observable, throwError } from 'rxjs';
import { map } from 'rxjs/operators';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { PostContextFilter } from 'app/communication/communication.util';
import { toPost } from 'app/communication/service/posting-dto-mapper';
import { Post } from 'app/communication/shared/entities/post.model';
import { ConversationMessageApi } from 'app/openapi/api/conversation-message-api';
import { PlagiarismPostApi } from 'app/openapi/api/plagiarism-post-api';
import { DisplayPriority } from 'app/openapi/model/display-priority';
import { PostResponse } from 'app/openapi/model/post-response';

/**
 * Sends a post to the communication module if it belongs to a conversation, and to the plagiarism module otherwise. Both answer in the same form.
 */
@Service()
export class PostService {
    private readonly conversationMessageApi = inject(ConversationMessageApi);
    private readonly plagiarismPostApi = inject(PlagiarismPostApi);

    /**
     * creates a message in its conversation. The post of a plagiarism case comes from PlagiarismPostService.
     * @param courseId
     * @param post the message, with its conversation
     * @return the created message
     */
    create(courseId: number, post: Post): Observable<Post> {
        const { content, title, hasForwardedMessages, conversation } = post;
        if (conversation?.id === undefined) {
            return throwError(() => new Error('A message needs a conversation.'));
        }
        return this.conversationMessageApi.createMessage(courseId, { content, title, hasForwardedMessages, conversation: { id: conversation.id } }).pipe(map(toPost));
    }

    /**
     * gets the messages of the conversations in the filter, or the posts of the plagiarism case in the filter.
     * A filter with neither has nothing to load, so it completes without a request.
     * @param courseId
     * @param postContextFilter
     * @return the posts, with their total number in the X-Total-Count header
     */
    getPosts(courseId: number, postContextFilter: PostContextFilter): Observable<HttpResponse<Post[]>> {
        const { conversationIds, plagiarismCaseId } = postContextFilter;
        let response: Observable<HttpResponse<PostResponse[]>> = EMPTY;
        if (conversationIds) {
            response = this.getMessages(courseId, conversationIds, postContextFilter);
        } else if (plagiarismCaseId !== undefined) {
            response = this.plagiarismPostApi.getPostsInCourse(courseId, plagiarismCaseId);
        }
        return response.pipe(map((res) => res.clone({ body: res.body?.map(toPost) ?? null })));
    }

    /**
     * updates a post
     * @param courseId
     * @param post
     * @return the updated post
     */
    update(courseId: number, post: Post): Observable<Post> {
        const { content, title } = post;
        const updated = post.conversation
            ? this.conversationMessageApi.updateMessage(courseId, post.id!, { id: post.id!, content, title })
            : this.plagiarismPostApi.updatePost(courseId, post.id!, { content, title });
        return updated.pipe(map(toPost));
    }

    /**
     * updates the display priority of a post
     * @param courseId
     * @param postId
     * @param displayPriority
     * @return the updated post
     */
    updatePostDisplayPriority(courseId: number, postId: number, displayPriority: DisplayPriority): Observable<Post> {
        return this.conversationMessageApi.updateDisplayPriority(courseId, postId, displayPriority).pipe(map(toPost));
    }

    /**
     * deletes a post
     * @param courseId
     * @param post
     */
    delete(courseId: number, post: Post): Observable<void> {
        return post.conversation ? this.conversationMessageApi.deleteMessage(courseId, post.id!) : this.plagiarismPostApi.deletePost(courseId, post.id!);
    }

    /**
     * gets source posts(original (forwarded) posts in posts) of posts
     * @param {number} courseId
     * @param {number[]} postIds
     * @return {Observable<Post[]>}
     */
    getSourcePostsByIds(courseId: number, postIds: number[]): Observable<Post[]> {
        // The chat renders an unavailable-source placeholder if a source is deleted or cannot be loaded.
        return this.conversationMessageApi
            .getSourcePostsByIds(courseId, postIds, { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) })
            .pipe(map((posts) => posts.map(toPost)));
    }

    /**
     * A filter that is off is left out of the request, and so are page and size without paging. The request does not mark the conversation as read, see
     * CommunicationService.getFilteredPosts.
     */
    private getMessages(courseId: number, conversationIds: number[], filter: PostContextFilter): Observable<HttpResponse<PostResponse[]>> {
        return this.conversationMessageApi.getMessages(
            courseId,
            conversationIds,
            filter.authorIds,
            filter.searchText || undefined,
            filter.filterToCourseWide || undefined,
            filter.filterToUnresolved || undefined,
            filter.filterToAnsweredOrReacted || undefined,
            filter.postSortCriterion,
            filter.sortingOrder,
            filter.pinnedOnly || undefined,
            filter.filterToUnverifiedIris || undefined,
            false,
            filter.pagingEnabled ? filter.page : undefined,
            filter.pagingEnabled ? filter.pageSize : undefined,
        );
    }
}
