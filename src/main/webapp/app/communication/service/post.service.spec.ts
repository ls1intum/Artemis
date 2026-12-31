import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import dayjs from 'dayjs/esm';
import { PostContextFilter } from 'app/communication/communication.util';
import { PostService } from 'app/communication/service/post.service';
import { Post } from 'app/communication/shared/entities/post.model';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { DisplayPriority } from 'app/openapi/model/display-priority';
import { PostResponse } from 'app/openapi/model/post-response';
import { PostSortCriterion } from 'app/openapi/model/post-sort-criterion';
import { SortingOrder } from 'app/openapi/model/sorting-order';

describe('Post Service', () => {
    const response: PostResponse = {
        id: 21,
        content: 'from the server',
        creationDate: '2026-12-29T10:00:00Z',
        resolved: false,
        isSaved: false,
        hasForwardedMessages: false,
    };

    let service: PostService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        service = TestBed.inject(PostService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => httpMock.verify());

    describe('messages', () => {
        const message: Post = { id: 21, content: 'hello', title: 'greeting', creationDate: dayjs(), displayPriority: DisplayPriority.Pinned, conversation: { id: 31 } };

        it('creates a message in its conversation', () => {
            let created: Post | undefined;
            service.create(11, { content: 'hello', hasForwardedMessages: true, conversation: { id: 31 } }).subscribe((post) => (created = post));

            const req = httpMock.expectOne({ method: 'POST', url: '/api/communication/courses/11/messages' });
            expect(req.request.body).toEqual({ content: 'hello', hasForwardedMessages: true, conversation: { id: 31 } });
            req.flush(response);
            expect(created?.creationDate?.toISOString()).toBe('2026-12-29T10:00:00.000Z');
        });

        it('reports a message without a conversation as an error, so that the editor stops loading', () => {
            const onError = vi.fn();
            service.create(11, { content: 'hello' }).subscribe({ error: onError });
            expect(onError).toHaveBeenCalledOnce();
        });

        it('completes without a request or a list when the filter names neither a conversation nor a plagiarism case', () => {
            const onNext = vi.fn();
            const onComplete = vi.fn();
            service.getPosts(11, { searchText: 'hello' }).subscribe({ next: onNext, complete: onComplete });
            httpMock.expectNone(() => true);
            expect(onNext).not.toHaveBeenCalled();
            expect(onComplete).toHaveBeenCalledOnce();
        });

        it('updates only the text and the title of a message', () => {
            let updated: Post | undefined;
            service.update(11, message).subscribe((post) => (updated = post));

            const req = httpMock.expectOne({ method: 'PUT', url: '/api/communication/courses/11/messages/21' });
            expect(req.request.body).toEqual({ id: 21, content: 'hello', title: 'greeting' });
            req.flush(response);
            expect(updated?.content).toBe('from the server');
        });

        it('changes the display priority of a message', () => {
            let updated: Post | undefined;
            service.updatePostDisplayPriority(11, 21, DisplayPriority.Archived).subscribe((post) => (updated = post));

            httpMock
                .expectOne({ method: 'PUT', url: '/api/communication/courses/11/messages/21/display-priority?displayPriority=ARCHIVED' })
                .flush({ ...response, displayPriority: DisplayPriority.Archived });
            expect(updated?.displayPriority).toBe(DisplayPriority.Archived);
        });

        it('deletes a message', () => {
            service.delete(11, message).subscribe();
            httpMock.expectOne({ method: 'DELETE', url: '/api/communication/courses/11/messages/21' }).flush(null);
        });

        it('requests the originals of forwarded messages and leaves a failure to the chat', () => {
            let sources: Post[] | undefined;
            service.getSourcePostsByIds(11, [22, 21]).subscribe((posts) => (sources = posts));

            const req = httpMock.expectOne({ method: 'GET', url: '/api/communication/courses/11/messages-source-posts?postIds=22%2C21' });
            expect(req.request.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
            req.flush([response]);
            expect(sources?.map((post) => post.id)).toEqual([21]);
        });
    });

    describe('message list', () => {
        const messagesUrl = '/api/communication/courses/11/messages';

        const requestedUrl = (filter: PostContextFilter) => {
            service.getPosts(11, filter).subscribe();
            const req = httpMock.expectOne((request) => request.method === 'GET');
            req.flush([]);
            return req.request.urlWithParams;
        };

        it('sends every value of the filter under its own name', () => {
            const url = requestedUrl({
                courseId: 11,
                conversationIds: [32, 31],
                authorIds: [42, 41],
                searchText: 'a b&c',
                postSortCriterion: PostSortCriterion.CreationDate,
                sortingOrder: SortingOrder.Descending,
                pagingEnabled: true,
                page: 3,
                pageSize: 50,
            });
            expect(url).toBe(
                `${messagesUrl}?conversationIds=32%2C31&authorIds=42%2C41&searchText=a+b%26c&postSortCriterion=CREATION_DATE&sortingOrder=DESCENDING&markAsRead=false&page=3&size=50`,
            );
        });

        it.each(['filterToCourseWide', 'filterToUnresolved', 'filterToAnsweredOrReacted', 'pinnedOnly', 'filterToUnverifiedIris'] as const)(
            'sends %s only when it is on',
            (name) => {
                expect(requestedUrl({ conversationIds: [31], [name]: true })).toBe(`${messagesUrl}?conversationIds=31&${name}=true&markAsRead=false`);
                expect(requestedUrl({ conversationIds: [31], [name]: false })).toBe(`${messagesUrl}?conversationIds=31&markAsRead=false`);
            },
        );

        it('leaves out an empty search and the page when paging is off', () => {
            expect(requestedUrl({ conversationIds: [31], searchText: '', pagingEnabled: false, page: 0, pageSize: 50 })).toBe(`${messagesUrl}?conversationIds=31&markAsRead=false`);
        });

        it('leaves out an empty list of authors, which a search without chosen authors has', () => {
            expect(requestedUrl({ conversationIds: [31], authorIds: [] })).toBe(`${messagesUrl}?conversationIds=31&markAsRead=false`);
        });

        it('keeps a missing body missing, so that it does not count as an empty list', () => {
            let body: Post[] | null | undefined;
            service.getPosts(11, { conversationIds: [31] }).subscribe((posts) => (body = posts.body));
            httpMock.expectOne(`${messagesUrl}?conversationIds=31&markAsRead=false`).flush(null);
            expect(body).toBeNull();
        });

        it('leaves out an empty list of conversations, which the server refuses either way', () => {
            expect(requestedUrl({ conversationIds: [] })).toBe(`${messagesUrl}?markAsRead=false`);
        });

        it('asks for the first page', () => {
            expect(requestedUrl({ conversationIds: [31], pagingEnabled: true, page: 0, pageSize: 50 })).toBe(`${messagesUrl}?conversationIds=31&markAsRead=false&page=0&size=50`);
        });

        it('keeps the total number of messages next to the converted page', () => {
            let page: HttpResponse<Post[]> | undefined;
            service.getPosts(11, { conversationIds: [31] }).subscribe((res) => (page = res));
            httpMock.expectOne(`${messagesUrl}?conversationIds=31&markAsRead=false`).flush([response], { headers: { 'X-Total-Count': '120' } });

            expect(page?.headers.get('X-Total-Count')).toBe('120');
            expect(page?.body?.[0].creationDate?.toISOString()).toBe('2026-12-29T10:00:00.000Z');
        });
    });

    describe('posts of a plagiarism case', () => {
        const postsUrl = '/api/plagiarism/courses/11/posts';
        const post: Post = { id: 21, content: 'please explain', title: 'case', creationDate: dayjs('2026-12-29T09:00:00Z'), plagiarismCase: { id: 51 } };

        it('lists the posts of the case with their total number', () => {
            let page: HttpResponse<Post[]> | undefined;
            service.getPosts(11, { plagiarismCaseId: 51 }).subscribe((res) => (page = res));
            httpMock
                .expectOne({ method: 'GET', url: `${postsUrl}?plagiarismCaseId=51` })
                .flush([{ ...response, plagiarismCase: { id: 51 } }], { headers: { 'X-Total-Count': '1' } });

            expect(page?.headers.get('X-Total-Count')).toBe('1');
            expect(page?.body?.[0].plagiarismCase?.id).toBe(51);
            expect(page?.body?.[0].creationDate?.toISOString()).toBe('2026-12-29T10:00:00.000Z');
        });

        it('updates and deletes a post without a conversation in the plagiarism module', () => {
            service.update(11, post).subscribe();
            const update = httpMock.expectOne({ method: 'PUT', url: `${postsUrl}/21` });
            expect(update.request.body).toEqual({ content: 'please explain', title: 'case' });
            update.flush(response);

            service.delete(11, post).subscribe();
            httpMock.expectOne({ method: 'DELETE', url: `${postsUrl}/21` }).flush(null);
        });
    });
});
