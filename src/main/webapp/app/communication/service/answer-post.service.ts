import { Service, inject } from '@angular/core';
import { HttpClient, HttpContext } from '@angular/common/http';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { toAnswerPost, toApprovedAnswerPost } from 'app/communication/service/posting-dto-mapper';
import { AnswerPost } from 'app/communication/shared/entities/answer-post.model';
import { convertDateFromClient } from 'app/foundation/util/date.utils';
import { AnswerMessageApi } from 'app/openapi/api/answer-message-api';
import { AnswerPostResponse } from 'app/openapi/model/answer-post-response';

/**
 * Sends an answer to the communication module if its post belongs to a conversation, and to the plagiarism module otherwise. Both answer in the same form.
 */
@Service()
export class AnswerPostService {
    private readonly http = inject(HttpClient);
    private readonly answerMessageApi = inject(AnswerMessageApi);

    /**
     * creates an answerPost
     * @param {number} courseId
     * @param {AnswerPost} answerPost
     * @return {Observable<AnswerPost>}
     */
    create(courseId: number, answerPost: AnswerPost): Observable<AnswerPost> {
        const { content, post } = answerPost;
        const created = post?.conversation
            ? this.answerMessageApi.createAnswerMessage(courseId, { content, post: { id: post.id! } })
            : this.http.post<AnswerPostResponse>(this.plagiarismAnswerPostsUrl(courseId), {
                  content,
                  post: post ? { id: post.id } : undefined,
                  creationDate: convertDateFromClient(answerPost.creationDate),
                  updatedDate: convertDateFromClient(answerPost.updatedDate),
              });
        return created.pipe(map(toAnswerPost));
    }

    /**
     * updates an answerPost
     * @param {number} courseId
     * @param {AnswerPost} answerPost
     * @return {Observable<AnswerPost>}
     */
    update(courseId: number, answerPost: AnswerPost): Observable<AnswerPost> {
        const { content, resolvesPost } = answerPost;
        const updated = answerPost.post?.conversation
            ? this.answerMessageApi.updateAnswerMessage(courseId, answerPost.id!, { id: answerPost.id!, content, resolvesPost })
            : this.http.put<AnswerPostResponse>(`${this.plagiarismAnswerPostsUrl(courseId)}/${answerPost.id}`, {
                  id: answerPost.id,
                  content,
                  resolvesPost,
                  creationDate: convertDateFromClient(answerPost.creationDate),
                  updatedDate: convertDateFromClient(answerPost.updatedDate),
              });
        return updated.pipe(map(toAnswerPost));
    }

    /**
     * deletes an answerPost
     * @param {number} courseId
     * @param {AnswerPost} answerPost
     */
    delete(courseId: number, answerPost: AnswerPost): Observable<void> {
        return answerPost.post?.conversation
            ? this.answerMessageApi.deleteAnswerMessage(courseId, answerPost.id!)
            : this.http.delete<void>(`${this.plagiarismAnswerPostsUrl(courseId)}/${answerPost.id}`);
    }

    /**
     * gets source answer posts(original (forwarded) answer posts in posts) of posts
     * @param {number} courseId
     * @param {number[]} answerPostIds
     * @return {Observable<AnswerPost[]>}
     */
    getSourceAnswerPostsByIds(courseId: number, answerPostIds: number[]): Observable<AnswerPost[]> {
        // The chat renders an unavailable-source placeholder if a source is deleted or cannot be loaded.
        return this.answerMessageApi
            .getSourceAnswerPostsByIds(courseId, answerPostIds, { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) })
            .pipe(map((answerPosts) => answerPosts.map(toAnswerPost)));
    }

    /**
     * Approves an Iris-generated answer post (optionally with edited content). Tutor role required server-side.
     */
    verify(courseId: number, answerPostId: number, content?: string): Observable<AnswerPost> {
        return this.answerMessageApi.verifyAnswerMessage(courseId, answerPostId, content?.trim() ? { content } : {}).pipe(map(toApprovedAnswerPost));
    }

    private plagiarismAnswerPostsUrl(courseId: number): string {
        return `api/plagiarism/courses/${courseId}/answer-posts`;
    }
}
