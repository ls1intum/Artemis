import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { TextAssessmentEventType } from 'app/text/shared/entities/text-assesment-event.model';
import { TextAssessmentAnalytics } from 'app/text/manage/assess/analytics/text-assessment-analytics.service';
import { FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { TextBlockType } from 'app/text/shared/entities/text-block.model';
import { TranslateService } from '@ngx-translate/core';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { AccountService } from 'app/core/auth/account.service';
import { ActivatedRoute, Router } from '@angular/router';
import { TextAssessmentEventApi } from 'app/openapi/api/text-assessment-event-api';
import { throwError } from 'rxjs';
import { Location } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';

/**
 * Test suite for TextAssessmentAnalytics Service.
 * Tests analytics event tracking, resolved assessment data,
 * example submission filtering, and error handling.
 */
describe('TextAssessmentAnalytics Service', () => {
    const EVENTS_URL = '/api/text/event-insights/text-assessment/events';
    let service: TextAssessmentAnalytics;
    let location: Location;
    let httpMock: HttpTestingController;

    const snapshot = (id: number) => ({
        params: { courseId: '1', exerciseId: '2' },
        data: { textAssessmentData: { participation: { id, submissions: [{ id: id + 10 }] } } },
    });
    let route: { snapshot: ReturnType<typeof snapshot> };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: Router, useClass: MockRouter },
                {
                    provide: Location,
                    useValue: {
                        path(): string {
                            return '/course/1/exercise/1/participation/1/submission/1';
                        },
                    },
                },
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                LocalStorageService,
                { provide: ProfileService, useClass: MockProfileService },
                { provide: AccountService, useValue: { userIdentity: () => ({ id: 5 }) } },
            ],
        });
        service = TestBed.inject(TextAssessmentAnalytics);
        route = { snapshot: snapshot(3) };
        service.setComponentRoute(route as unknown as ActivatedRoute);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        vi.restoreAllMocks();
        httpMock.verify();
    });

    // All five ids are numbers, so a swap compiles.
    it('should send assessment event if artemis analytics is enabled', () => {
        service.analyticsEnabled = true;
        service.sendAssessmentEvent(TextAssessmentEventType.EDIT_AUTOMATIC_FEEDBACK, FeedbackType.AUTOMATIC, TextBlockType.MANUAL);
        const request = httpMock.expectOne({ url: EVENTS_URL, method: 'POST' });
        expect(request.request.body).toEqual({
            userId: 5,
            courseId: 1,
            textExerciseId: 2,
            participationId: 3,
            submissionId: 13,
            eventType: 'EDIT_AUTOMATIC_FEEDBACK',
            feedbackType: 'AUTOMATIC',
            segmentType: 'MANUAL',
        });
        request.flush(null);
    });

    it('should not send assessment event if artemis analytics is disabled', () => {
        service.analyticsEnabled = false;
        service.sendAssessmentEvent(TextAssessmentEventType.EDIT_AUTOMATIC_FEEDBACK, FeedbackType.AUTOMATIC, TextBlockType.AUTOMATIC);
        httpMock.expectNone({ url: EVENTS_URL, method: 'POST' });
    });

    it('should not send assessment event if on example submission path', () => {
        service.analyticsEnabled = true;
        location = TestBed.inject(Location);
        const pathSpy = vi.spyOn(location, 'path').mockReturnValue('/course/1/exercise/1/participation/1/example-submissions/1');
        service.sendAssessmentEvent(TextAssessmentEventType.EDIT_AUTOMATIC_FEEDBACK, FeedbackType.AUTOMATIC, TextBlockType.AUTOMATIC);
        httpMock.expectNone({ url: EVENTS_URL, method: 'POST' });
        expect(pathSpy).toHaveBeenCalledOnce();
    });

    it('uses the latest resolved participation and submission when the new assessment route is reused', () => {
        service.analyticsEnabled = true;
        for (const id of [3, 4]) {
            route.snapshot = snapshot(id);
            service.sendAssessmentEvent(TextAssessmentEventType.SUBMIT_ASSESSMENT);
            const request = httpMock.expectOne(EVENTS_URL);
            expect(request.request.body).toMatchObject({ userId: 5, courseId: 1, textExerciseId: 2, participationId: id, submissionId: id + 10 });
            request.flush(null);
        }
    });

    it('should display error when submitting event to the server', () => {
        const error = new Error();
        error.message = 'error occurred';
        service.analyticsEnabled = true;
        const textAssessmentEventApi = TestBed.inject(TextAssessmentEventApi);
        const errorStub = vi.spyOn(textAssessmentEventApi, 'addAssessmentEvent').mockReturnValue(throwError(() => error));

        service.sendAssessmentEvent(TextAssessmentEventType.EDIT_AUTOMATIC_FEEDBACK, FeedbackType.AUTOMATIC, TextBlockType.AUTOMATIC);

        expect(errorStub).toHaveBeenCalledOnce();
    });
});
