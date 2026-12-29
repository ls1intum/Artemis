import { Service, inject } from '@angular/core';
import { HttpClient, HttpContext, HttpParams, HttpResponse } from '@angular/common/http';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { PostContextFilter } from 'app/communication/communication.util';
import { toPost } from 'app/communication/service/posting-dto-mapper';
import { Post } from 'app/communication/shared/entities/post.model';
import { convertDateFromClient } from 'app/foundation/util/date.utils';
import { ConversationMessageApi } from 'app/openapi/api/conversation-message-api';
import { DisplayPriority } from 'app/openapi/model/display-priority';
import { PostResponse } from 'app/openapi/model/post-response';

/**
 * Sends a post to the communication module if it belongs to a conversation, and to the plagiarism module otherwise. Both answer in the same form.
 */
@Service()
export class PostService {
    private http = inject(HttpClient);
    private conversationMessageApi = inject(ConversationMessageApi);

    /**
     * creates a post
     * @param courseId
     * @param post
     * @return the created post
     */
    create(courseId: number, post: Post): Observable<Post> {
        const { content, title, hasForwardedMessages } = post;
        const created = post.conversation
            ? this.conversationMessageApi.createMessage(courseId, { content, title, hasForwardedMessages, conversation: { id: post.conversation.id! } })
            : this.http.post<PostResponse>(this.plagiarismPostsUrl(courseId), {
                  content,
                  title,
                  hasForwardedMessages,
                  plagiarismCase: post.plagiarismCase ? { id: post.plagiarismCase.id } : undefined,
                  creationDate: convertDateFromClient(post.creationDate),
                  updatedDate: convertDateFromClient(post.updatedDate),
              });
        return created.pipe(map(toPost));
    }

    /**
     * gets the messages of the conversations in the filter, or the posts of the plagiarism case in the filter
     * @param courseId
     * @param postContextFilter
     * @return the posts, with their total number in the X-Total-Count header
     */
    getPosts(courseId: number, postContextFilter: PostContextFilter): Observable<HttpResponse<Post[]>> {
        const response = postContextFilter.conversationIds
            ? this.getMessages(courseId, postContextFilter.conversationIds, postContextFilter)
            : this.getPlagiarismPosts(courseId, postContextFilter);
        return response.pipe(map((res) => res.clone({ body: (res.body ?? []).map(toPost) })));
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
            : this.http.put<PostResponse>(`${this.plagiarismPostsUrl(courseId)}/${post.id}`, {
                  id: post.id,
                  content,
                  title,
                  creationDate: convertDateFromClient(post.creationDate),
                  updatedDate: convertDateFromClient(post.updatedDate),
              });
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
        return post.conversation ? this.conversationMessageApi.deleteMessage(courseId, post.id!) : this.http.delete<void>(`${this.plagiarismPostsUrl(courseId)}/${post.id}`);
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

    /** A filter that is off is left out of the request, and so are page and size without paging. */
    private getMessages(courseId: number, conversationIds: number[], filter: PostContextFilter): Observable<HttpResponse<PostResponse[]>> {
        return this.conversationMessageApi.getMessages(
            courseId,
            conversationIds,
            filter.pagingEnabled ? filter.page : undefined,
            filter.pagingEnabled ? filter.pageSize : undefined,
            undefined,
            filter.authorIds,
            filter.searchText || undefined,
            filter.filterToCourseWide || undefined,
            filter.filterToUnresolved || undefined,
            filter.filterToAnsweredOrReacted || undefined,
            filter.postSortCriterion,
            filter.sortingOrder,
            filter.pinnedOnly || undefined,
            filter.filterToUnverifiedIris || undefined,
        );
    }

    private getPlagiarismPosts(courseId: number, filter: PostContextFilter): Observable<HttpResponse<PostResponse[]>> {
        let params = new HttpParams();
        if (filter.plagiarismCaseId) {
            params = params.set('plagiarismCaseId', filter.plagiarismCaseId);
        }
        return this.http.get<PostResponse[]>(this.plagiarismPostsUrl(courseId), { params, observe: 'response' });
    }

    private plagiarismPostsUrl(courseId: number): string {
        return `api/plagiarism/courses/${courseId}/posts`;
    }
}
