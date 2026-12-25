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
import { Params, Router } from '@angular/router';
import { ActivatedRoute } from '@angular/router';
import { TextAssessmentEventApi } from 'app/openapi/api/text-assessment-event-api';
import { AccountService } from 'app/core/auth/account.service';
import { User } from 'app/account/user/user.model';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { throwError } from 'rxjs';
import { Location } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';

/**
 * Test suite for TextAssessmentAnalytics Service.
 * Tests analytics event tracking, route parameter handling,
 * example submission filtering, and error handling.
 */
describe('TextAssessmentAnalytics Service', () => {
    const EVENTS_URL = '/api/text/event-insights/text-assessment/events';
    let service: TextAssessmentAnalytics;
    let location: Location;
    let httpMock: HttpTestingController;

    const route = (): ActivatedRoute =>
        ({
            params: {
                subscribe: (fn: (value: Params) => void) =>
                    fn({
                        courseId: 1,
                        exerciseId: 2,
                        participationId: 3,
                        submissionId: 4,
                    }),
            },
        }) as any as ActivatedRoute;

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
                { provide: ActivatedRoute, useValue: route() },
                { provide: AccountService, useClass: MockAccountService },
            ],
        });
        service = TestBed.inject(TextAssessmentAnalytics);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        vi.restoreAllMocks();
        httpMock.verify();
    });

    // All five ids are numbers, so a swap compiles.
    it('should send assessment event if artemis analytics is enabled', () => {
        service.analyticsEnabled = true;
        TestBed.inject(AccountService).userIdentity.set({ id: 99 } as User);
        service.setComponentRoute(route());
        service.sendAssessmentEvent(TextAssessmentEventType.EDIT_AUTOMATIC_FEEDBACK, FeedbackType.AUTOMATIC, TextBlockType.MANUAL);
        const request = httpMock.expectOne({ url: EVENTS_URL, method: 'POST' });
        expect(request.request.body).toEqual({
            userId: 99,
            courseId: 1,
            textExerciseId: 2,
            participationId: 3,
            submissionId: 4,
            eventType: 'EDIT_AUTOMATIC_FEEDBACK',
            feedbackType: 'AUTOMATIC',
            segmentType: 'MANUAL',
        });
        request.flush(null);
    });

    it('should not send assessment event if artemis analytics is enabled', () => {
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

    it('should subscribe to route parameters if artemis analytics is enabled', () => {
        const subscribeToRouteParameters = vi.spyOn<any, any>(service, 'subscribeToRouteParameters');
        service.analyticsEnabled = true;
        service.setComponentRoute(route());
        expect(subscribeToRouteParameters).toHaveBeenCalledOnce();
        expect(service['courseId']).toBe(1);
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

    it('should not subscribe to route parameters if artemis analytics is disabled', () => {
        const subscribeToRouteParameters = vi.spyOn<any, any>(service, 'subscribeToRouteParameters');
        service.analyticsEnabled = false;
        service.setComponentRoute(new ActivatedRoute());
        expect(subscribeToRouteParameters).not.toHaveBeenCalled();
    });
});
