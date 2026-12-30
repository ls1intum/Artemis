import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import dayjs from 'dayjs/esm';
import { AnswerPostService } from 'app/communication/service/answer-post.service';
import { AnswerPost } from 'app/communication/shared/entities/answer-post.model';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { AnswerPostResponse } from 'app/openapi/model/answer-post-response';

describe('AnswerPost Service', () => {
    const answersUrl = '/api/communication/courses/11/answer-messages';
    const response: AnswerPostResponse = {
        id: 21,
        content: 'from the server',
        creationDate: '2026-12-29T10:00:00Z',
        resolvesPost: true,
        isSaved: false,
        hasForwardedMessages: false,
        verified: true,
    };
    const answer: AnswerPost = { id: 21, content: 'an answer', resolvesPost: true, creationDate: dayjs('2026-12-29T09:00:00Z'), post: { id: 31, conversation: { id: 41 } } };

    let service: AnswerPostService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        service = TestBed.inject(AnswerPostService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => httpMock.verify());

    it('creates an answer to a message', () => {
        let created: AnswerPost | undefined;
        service.create(11, answer).subscribe((answerPost) => (created = answerPost));

        const req = httpMock.expectOne({ method: 'POST', url: answersUrl });
        expect(req.request.body).toEqual({ content: 'an answer', post: { id: 31 } });
        req.flush(response);
        expect(created?.creationDate?.toISOString()).toBe('2026-12-29T10:00:00.000Z');
    });

    it.each([undefined, {}])('reports an answer to the post %j as an error without a request', (post) => {
        const onError = vi.fn();
        service.create(11, { content: 'an answer', post }).subscribe({ error: onError });
        httpMock.expectNone(() => true);
        expect(onError).toHaveBeenCalledOnce();
    });

    it('updates the text of an answer and whether it resolves the message', () => {
        let updated: AnswerPost | undefined;
        service.update(11, answer).subscribe((answerPost) => (updated = answerPost));

        const req = httpMock.expectOne({ method: 'PUT', url: `${answersUrl}/21` });
        expect(req.request.body).toEqual({ id: 21, content: 'an answer', resolvesPost: true });
        req.flush(response);
        expect(updated).toMatchObject({ content: 'from the server', resolvesPost: true });
    });

    it('deletes an answer to a message', () => {
        service.delete(11, answer).subscribe();
        httpMock.expectOne({ method: 'DELETE', url: `${answersUrl}/21` }).flush(null);
    });

    it('creates, updates and deletes an answer without a conversation in the plagiarism module', () => {
        const plagiarismUrl = '/api/plagiarism/courses/11/answer-posts';
        const plagiarismAnswer: AnswerPost = { ...answer, post: { id: 31 } };

        service.create(11, plagiarismAnswer).subscribe();
        const create = httpMock.expectOne({ method: 'POST', url: plagiarismUrl });
        expect(create.request.body).toEqual({ content: 'an answer', post: { id: 31 } });
        create.flush(response);

        service.update(11, plagiarismAnswer).subscribe();
        const update = httpMock.expectOne({ method: 'PUT', url: `${plagiarismUrl}/21` });
        expect(update.request.body).toEqual({ content: 'an answer', resolvesPost: true });
        update.flush(response);

        service.delete(11, plagiarismAnswer).subscribe();
        httpMock.expectOne({ method: 'DELETE', url: `${plagiarismUrl}/21` }).flush(null);
    });

    it.each([
        { content: ' edited ', body: { content: ' edited ' } },
        { content: '  ', body: {} },
        { content: undefined, body: {} },
    ])('approves an answer with content "$content"', ({ content, body }) => {
        let approved: AnswerPost | undefined;
        service.verify(11, 21, content).subscribe((answerPost) => (approved = answerPost));

        const req = httpMock.expectOne({ method: 'PATCH', url: `${answersUrl}/21/verify` });
        expect(req.request.body).toEqual(body);
        req.flush({ id: 21, isSaved: false, verified: true, verifiedBy: { id: 61, firstName: 'Tina' }, verifiedAt: '2026-12-29T11:00:00Z', post: { id: 31 } });
        expect(approved).toMatchObject({ id: 21, verified: true, verifiedBy: { id: 61, firstName: 'Tina' }, post: { id: 31 } });
        expect(approved?.verifiedAt?.toISOString()).toBe('2026-12-29T11:00:00.000Z');
    });

    it('allows global alerts for a denied verification action', () => {
        const onError = vi.fn();
        service.verify(11, 21).subscribe({ error: onError });
        const req = httpMock.expectOne(`${answersUrl}/21/verify`);
        expect(req.request.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(false);

        req.flush({ title: 'Forbidden' }, { status: 403, statusText: 'Forbidden' });

        expect(onError).toHaveBeenCalledOnce();
        expect(onError.mock.calls[0][0].status).toBe(403);
    });

    it('requests the originals of forwarded answers', () => {
        let sources: AnswerPost[] | undefined;
        service.getSourceAnswerPostsByIds(11, [22, 21]).subscribe((answerPosts) => (sources = answerPosts));
        httpMock.expectOne({ method: 'GET', url: '/api/communication/courses/11/answer-messages-source-posts?answerPostIds=22%2C21' }).flush([response]);
        expect(sources?.map((answerPost) => answerPost.id)).toEqual([21]);
    });

    it('keeps a denied source request available to its inline error handler', () => {
        const onError = vi.fn();
        service.getSourceAnswerPostsByIds(11, [21]).subscribe({ error: onError });
        const req = httpMock.expectOne('/api/communication/courses/11/answer-messages-source-posts?answerPostIds=21');
        expect(req.request.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);

        req.flush({ title: 'Forbidden' }, { status: 403, statusText: 'Forbidden' });

        expect(onError).toHaveBeenCalledOnce();
        expect(onError.mock.calls[0][0].status).toBe(403);
    });
});
