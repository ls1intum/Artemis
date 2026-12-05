import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { FeedbackService } from 'app/exercise/feedback/services/feedback.service';
import { Feedback } from 'app/assessment/shared/entities/feedback.model';

describe('FeedbackService', () => {
    let service: FeedbackService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [FeedbackService, provideHttpClient(), provideHttpClientTesting()],
        });

        service = TestBed.inject(FeedbackService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
    });

    it('should filter feedbacks by test ids', () => {
        const includedFeedbacks: Feedback[] = [
            { testCase: { testName: 'task1test1', id: 25 }, detailText: 'first test' },
            { testCase: { testName: 'task1test2', id: 26 }, detailText: 'second test' },
        ];
        const excludedFeedbacks: Feedback[] = [{ testCase: { testName: 'task2', id: 42 }, detailText: 'filtered out' }];
        const feedbacks: Feedback[] = [...includedFeedbacks, ...excludedFeedbacks];

        expect(service.filterFeedback(feedbacks, [25, 26])).toEqual(includedFeedbacks);
    });

    it('should get long feedback text from server', async () => {
        const feedbackId = 42;
        const expectedResponse = 'This is a long feedback text.';
        const promise = service.getLongFeedbackText(feedbackId);

        const req = httpMock.expectOne(`api/assessment/feedbacks/${feedbackId}/long-feedback`);
        expect(req.request.method).toBe('GET');

        req.flush(expectedResponse);
        const feedbackText = await promise;
        expect(feedbackText).toBe(expectedResponse);
    });

    it('should return the given feedback unchanged when none of it is long', async () => {
        const feedbacks: Feedback[] = [
            { id: 1, detailText: 'short' },
            { detailText: 'unsaved', hasLongFeedbackText: true },
        ];

        await expect(service.loadLongFeedbackTexts(feedbacks)).resolves.toBe(feedbacks);
    });

    it('should replace the preview of long feedback with its full text', async () => {
        const shortFeedback: Feedback = { id: 1, detailText: 'short' };
        const longFeedback: Feedback = { id: 2, detailText: 'preview [...]', hasLongFeedbackText: true, text: 'Title' };
        const promise = service.loadLongFeedbackTexts([shortFeedback, longFeedback]);

        httpMock.expectOne('api/assessment/feedbacks/2/long-feedback').flush('the full text');
        const [first, second] = await promise;

        expect(first).toBe(shortFeedback);
        expect(second).toEqual({ id: 2, detailText: 'the full text', hasLongFeedbackText: false, text: 'Title' });
        // The feedback as the server sent it stays as it was
        expect(longFeedback.detailText).toBe('preview [...]');
    });
});
