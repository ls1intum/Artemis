import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { TextAssessmentService } from 'app/text/manage/assess/service/text-assessment.service';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { Complaint } from 'app/assessment/shared/entities/complaint.model';
import { ComplaintResponse } from 'app/assessment/shared/entities/complaint-response.model';
import type { Result as ResultResponse } from 'app/openapi/model/result';
import { TextBlockRef } from 'app/text/shared/entities/text-block-ref.model';
import { TextSubmissionService } from 'app/text/overview/service/text-submission.service';
import { firstValueFrom, of, throwError } from 'rxjs';
import { HttpErrorResponse } from '@angular/common/http';
import { ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING } from 'app/assessment/shared/util/assessment-availability.util';
import { ActivatedRouteSnapshot, convertToParamMap } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { NewStudentParticipationResolver, StudentParticipationResolver } from 'app/text/manage/assess/service/text-submission-assessment-resolve.service';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

/**
 * Test suite for TextAssessment Service.
 * Tests the matching of blocks and feedback, the student participation resolvers and the access rights of a saved result.
 * The wire contract of the service has its own spec.
 */
describe('TextAssessment Service', () => {
    let service: TextAssessmentService;
    let httpMock: HttpTestingController;
    const textSubmission = new TextSubmission();

    const mockResponse: any = {
        id: 1,
        submissions: [
            {
                id: 1,
                type: 'MANUAL',
                results: [
                    {
                        id: 6,
                        feedbacks: [
                            {
                                id: 6,
                                reference: '8c8d2463ec548efca05e66423bee537b6357e880',
                                type: 'MANUAL',
                            },
                        ],
                        assessmentType: 'MANUAL',
                    },
                ],
                blocks: [
                    {
                        id: '8c8d2463ec548efca05e66423bee537b6357e880',
                        text: 'Test',
                    },
                ],
            },
        ],
    };

    const result = mockResponse.submissions[0].results[0] as Result;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: AccountService, useClass: MockAccountService },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });
        service = TestBed.inject(TextAssessmentService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    it('should match blocks with feedbacks', () => {
        const blocks = mockResponse.submissions[0].blocks;
        const feedbacks = result.feedbacks!;

        const expected = [new TextBlockRef(blocks[0], feedbacks[0])];
        const actual = TextAssessmentService.matchBlocksWithFeedbacks(blocks, feedbacks);
        expect(actual).toStrictEqual(expected);
    });

    it('should resolve new StudentParticipations for TextSubmissionAssessmentComponent', () => {
        const resolver = TestBed.inject(NewStudentParticipationResolver);
        const textSubmissionService = TestBed.inject(TextSubmissionService);
        const newStudentParticipationStub = vi.spyOn(textSubmissionService, 'getSubmissionWithoutAssessment').mockReturnValue(of(textSubmission));

        const snapshot = {
            paramMap: convertToParamMap({ exerciseId: 1 }),
            // A round the fallback would not produce, so that the assertion below really pins the parameter being read.
            // The key has to be the one the url uses, and the value a string: `correctionRound: 0` reads the same but is
            // neither, so it silently exercised the absent-parameter path instead.
            queryParamMap: convertToParamMap({ 'correction-round': '1' }),
        } as unknown as ActivatedRouteSnapshot;

        resolver.resolve(snapshot);

        expect(newStudentParticipationStub).toHaveBeenCalledOnce();
        expect(newStudentParticipationStub).toHaveBeenCalledWith(1, 'lock', 1);
    });

    it('should resolve the needed StudentParticipations for TextSubmissionAssessmentComponent', () => {
        const resolver = TestBed.inject(StudentParticipationResolver);
        const studentParticipationSpy = vi.spyOn(service, 'getFeedbackDataForExerciseSubmission');

        const snapshot = {
            paramMap: convertToParamMap({ participationId: 1, submissionId: 2, resultId: 1 }),
            queryParamMap: convertToParamMap({ 'correction-round': '1' }),
        } as unknown as ActivatedRouteSnapshot;

        resolver.resolve(snapshot);

        expect(studentParticipationSpy).toHaveBeenCalledOnce();
        // A named result identifies its own round, so this branch deliberately passes no round even though the url has one.
        expect(studentParticipationSpy).toHaveBeenCalledWith(2, undefined, 1);
    });

    it.each([
        [
            'NewStudentParticipationResolver',
            () => TestBed.inject(NewStudentParticipationResolver),
            () => vi.spyOn(TestBed.inject(TextSubmissionService), 'getSubmissionWithoutAssessment'),
        ],
        ['StudentParticipationResolver', () => TestBed.inject(StudentParticipationResolver), () => vi.spyOn(service, 'getFeedbackDataForExerciseSubmission')],
    ])('should hand the "assessment is not possible yet" reason to the assessment page instead of swallowing it (%s)', async (_name, injectResolver, spyOnLoad) => {
        // Without the reason the page cannot tell an empty exercise apart from a still-running exam and would claim
        // that the submission was not found, contradicting the explanation the server sent.
        const error = new HttpErrorResponse({
            status: 403,
            error: { errorKey: ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING, params: { date: '2026-08-01T10:00:00Z' } },
        });
        spyOnLoad().mockReturnValue(throwError(() => error));
        const snapshot = {
            paramMap: convertToParamMap({ exerciseId: 1, submissionId: 2 }),
            queryParamMap: convertToParamMap({ 'correction-round': '0' }),
        } as unknown as ActivatedRouteSnapshot;

        const routeData = await firstValueFrom(injectResolver().resolve(snapshot));

        expect(routeData.participation).toBeUndefined();
        expect(routeData.assessmentNotPossibleYet).toEqual({ translationKey: `error.${ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING}`, date: '2026-08-01T10:00:00Z' });
    });

    it('should not report any reason for an ordinary load failure', async () => {
        vi.spyOn(service, 'getFeedbackDataForExerciseSubmission').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
        const snapshot = {
            paramMap: convertToParamMap({ submissionId: 2 }),
            queryParamMap: convertToParamMap({ 'correction-round': '0' }),
        } as unknown as ActivatedRouteSnapshot;

        const routeData = await firstValueFrom(TestBed.inject(StudentParticipationResolver).resolve(snapshot));

        // The round is reported even for a failed load, so the page can say which round it could not open.
        expect(routeData).toEqual({ assessmentNotPossibleYet: undefined, correctionRound: 0 });
    });

    afterEach(() => {
        httpMock.verify();
    });

    it.each([true, false])('should convert the dates and set the access rights after a complaint with the decision %s', (accepted) => {
        const access = vi.spyOn(TestBed.inject(AccountService), 'setAccessRightsForExercise');
        const complaint = new Complaint();
        complaint.id = 12;
        complaint.accepted = accepted;
        const complaintResponse = new ComplaintResponse();
        complaintResponse.id = 13;
        complaintResponse.responseText = 'Checked again';
        complaintResponse.complaint = complaint;
        let updated: Result | undefined;
        service.updateAssessmentAfterComplaint([], [], complaintResponse, 8, 9).subscribe((response) => (updated = response));

        const req = httpMock.expectOne({ method: 'PUT', url: '/api/text/participations/9/submissions/8/text-assessment-after-complaint' });
        expect(req.request.body.complaintResponse).toEqual({ id: 13, responseText: 'Checked again', complaint: { id: 12, accepted } });
        req.flush({
            id: 7,
            completionDate: '2026-10-25T08:00:00Z',
            submission: {
                id: 8,
                submissionDate: '2026-10-25T08:00:00Z',
                participation: { id: 9, testRun: false, type: 'student', exercise: { id: 20, type: 'text', exerciseType: 'text' } },
            },
        } satisfies ResultResponse);

        expect(updated?.completionDate?.toISOString()).toBe('2026-10-25T08:00:00.000Z');
        expect(updated?.submission?.submissionDate?.toISOString()).toBe('2026-10-25T08:00:00.000Z');
        expect(access).toHaveBeenCalledExactlyOnceWith(updated?.submission?.participation?.exercise);
        expect(updated?.submission?.participation?.exercise?.id).toBe(20);
    });
});
