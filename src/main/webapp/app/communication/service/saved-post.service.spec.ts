import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { SavedPostService } from 'app/communication/service/saved-post.service';
import { AnswerPost } from 'app/communication/shared/entities/answer-post.model';
import { Post } from 'app/communication/shared/entities/post.model';
import { Posting } from 'app/communication/shared/entities/posting.model';
import { Posting as SavedPosting } from 'app/openapi/model/posting';
import { SavedPostStatus } from 'app/openapi/model/saved-post-status';

describe('SavedPostService', () => {
    const resourceUrl = '/api/communication/saved-posts';

    let service: SavedPostService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        service = TestBed.inject(SavedPostService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => httpMock.verify());

    const withId = (posting: Posting, id: number) => {
        posting.id = id;
        return posting;
    };

    describe.each([
        { type: 'post', create: () => withId(new Post(), 21) },
        { type: 'answer', create: () => withId(new AnswerPost(), 21) },
    ])('for an instance sent as type=$type', ({ type, create }) => {
        it('saves it', () => {
            service.savePost(create()).subscribe();
            httpMock.expectOne({ method: 'POST', url: `${resourceUrl}/21?type=${type}` }).flush(null);
        });

        it('removes it', () => {
            service.removeSavedPost(create()).subscribe();
            httpMock.expectOne({ method: 'DELETE', url: `${resourceUrl}/21?type=${type}` }).flush(null);
        });

        it.each([
            [SavedPostStatus.InProgress, 'in_progress'],
            [SavedPostStatus.Completed, 'completed'],
            [SavedPostStatus.Archived, 'archived'],
        ])('changes its status to %s', (status, parameter) => {
            service.changeSavedPostStatus(create(), status).subscribe();
            httpMock.expectOne({ method: 'PUT', url: `${resourceUrl}/21?type=${type}&status=${parameter}` }).flush(null);
        });
    });

    it('lists the messages and answers of a course with a status', () => {
        const response: SavedPosting = {
            id: 21,
            author: { id: 2, bot: false },
            creationDate: '2026-12-29T10:00:00Z',
            isSaved: true,
            savedPostStatus: SavedPostStatus.InProgress,
            conversation: { id: 31, title: 'general', type: 'CHANNEL' },
            postingType: 'ANSWER',
            referencePostId: 11,
        };
        let postings: Posting[] | undefined;
        service.fetchSavedPosts(11, SavedPostStatus.InProgress).subscribe((result) => (postings = result));
        httpMock.expectOne({ method: 'GET', url: `${resourceUrl}?courseId=11&status=in_progress` }).flush([response]);

        expect(postings?.map((posting) => posting.id)).toEqual([21]);
        expect(postings?.[0]).toBeInstanceOf(AnswerPost);
    });
});
