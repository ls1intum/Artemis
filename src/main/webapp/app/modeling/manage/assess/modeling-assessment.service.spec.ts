import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { take } from 'rxjs/operators';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER, Feedback, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { ModelingAssessmentService } from 'app/modeling/manage/assess/modeling-assessment.service';
import { ComplaintResponse } from 'app/assessment/shared/entities/complaint-response.model';
import { UMLDiagramType, UMLModel } from '@tumaet/apollon/model';
import { AssessmentNamesForModelId, getNamesForAssessments } from 'app/modeling/manage/assess/modeling-assessment.util';

const assessmentNames: AssessmentNamesForModelId = {
    '6': {
        name: 'Dominik',
        type: 'class',
    },
    '7': {
        name: 'Dominik',
        type: 'package',
    },
    '8': {
        name: 'Dominik',
        type: 'interface',
    },
    '9': {
        name: 'Dominik',
        type: 'abstractClass',
    },
    '10': {
        name: 'Dominik',
        type: 'enumeration',
    },
    '11': {
        name: 'Dominik::Dominik',
        type: 'attribute',
    },
    '12': {
        name: 'Dominik::Dominik()',
        type: 'method',
    },
    '13': {
        name: 'Dominik',
        type: 'activityInitialNode',
    },
    '14': {
        name: 'Dominik',
        type: 'activityFinalNode',
    },
    '15': {
        name: 'Dominik',
        type: 'activityObjectNode',
    },
    '16': {
        name: 'Dominik',
        type: 'activityActionNode',
    },
    '17': {
        name: 'Dominik',
        type: 'activityForkNode',
    },
    '18': {
        name: 'Dominik',
        type: 'activityMergeNode',
    },
    '19': {
        name: 'Dominik <-> Dominik',
        type: 'ClassBidirectional',
    },
    '20': {
        name: 'Dominik --> Dominik',
        type: 'ClassUnidirectional',
    },
    '21': {
        name: 'Dominik --◇ Dominik',
        type: 'ClassAggregation',
    },
    '22': {
        name: 'Dominik --▶ Dominik',
        type: 'ClassInheritance',
    },
    '23': {
        name: 'Dominik ⋯⋯> Dominik',
        type: 'ClassDependency',
    },
    '24': {
        name: 'Dominik --◆ Dominik',
        type: 'ClassComposition',
    },
    '25': {
        name: 'Dominik --> Dominik',
        type: 'ActivityControlFlow',
    },
};

describe('ModelingAssessmentService', () => {
    let httpMock: HttpTestingController;
    let service: ModelingAssessmentService;
    let expectedResult: any;
    let httpExpectedResult: any;
    let elemDefault: Result;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), LocalStorageService, SessionStorageService, { provide: TranslateService, useClass: MockTranslateService }],
        });
        service = TestBed.inject(ModelingAssessmentService);
        httpMock = TestBed.inject(HttpTestingController);

        expectedResult = {} as Result;
        httpExpectedResult = {} as HttpResponse<Result>;
    });

    afterEach(() => {
        httpMock.verify();
    });

    describe('Service methods', () => {
        describe('methods returning a result', () => {
            elemDefault = new Result();
            elemDefault.id = 1;
            elemDefault.score = 5;
            elemDefault.hasComplaint = false;
            it('should save an assessment', async () => {
                const submissionId = 187;
                const feedbacks = [
                    {
                        id: 0,
                        credits: 3,
                        reference: 'reference',
                    } as Feedback,
                    {
                        id: 1,
                        credits: 1,
                    } as Feedback,
                ];
                const returnedFromService = Object.assign({}, elemDefault);
                service
                    .saveAssessment(1, feedbacks, submissionId)
                    .pipe(take(1))
                    .subscribe((resp) => (expectedResult = resp));
                const req = httpMock.expectOne({
                    url: `api/modeling/modeling-submissions/${submissionId}/results/${1}/assessment`,
                    method: 'PUT',
                });
                req.flush(returnedFromService);
                expect(expectedResult).toEqual(elemDefault);
            });

            it('should save an example assessment', async () => {
                const exampleSubmissionId = 187;
                const feedbacks = [
                    {
                        id: 0,
                        credits: 3,
                        reference: 'reference',
                    } as Feedback,
                    {
                        id: 1,
                        credits: 1,
                    } as Feedback,
                ];
                const returnedFromService = Object.assign({}, elemDefault);
                service
                    .saveExampleAssessment(feedbacks, exampleSubmissionId)
                    .pipe(take(1))
                    .subscribe((resp) => (expectedResult = resp));
                const req = httpMock.expectOne({
                    url: `api/modeling/modeling-submissions/${exampleSubmissionId}/example-assessment`,
                    method: 'PUT',
                });
                req.flush(returnedFromService);
                expect(expectedResult).toEqual(elemDefault);
            });

            it('should get an assessment', async () => {
                const submissionId = 187;
                const returnedFromService = Object.assign({}, elemDefault);
                service
                    .getAssessment(submissionId)
                    .pipe(take(1))
                    .subscribe((resp) => (expectedResult = resp));
                const req = httpMock.expectOne({
                    url: `api/modeling/modeling-submissions/${submissionId}/result`,
                    method: 'GET',
                });
                req.flush(returnedFromService);
                expect(expectedResult).toEqual(elemDefault);
            });

            it('should get an assessment with specific resultId', async () => {
                const submissionId = 187;
                const resultId = 99;
                const returnedFromService = Object.assign(new Result(), elemDefault, { id: resultId });

                service
                    .getAssessment(submissionId, resultId)
                    .pipe(take(1))
                    .subscribe((resp) => (expectedResult = resp));

                const req = httpMock.expectOne({
                    url: `api/modeling/modeling-submissions/${submissionId}/result?resultId=${resultId}`,
                    method: 'GET',
                });
                req.flush(returnedFromService);

                expect(expectedResult.id).toBe(resultId);
                expect(expectedResult).toEqual(returnedFromService);
            });

            it('should get an example assessment', async () => {
                const submissionId = 187;
                const exerciseId = 188;
                const returnedFromService = Object.assign({}, elemDefault);
                service
                    .getExampleAssessment(exerciseId, submissionId)
                    .pipe(take(1))
                    .subscribe((resp) => (expectedResult = resp));
                const req = httpMock.expectOne({
                    url: `api/modeling/exercises/${exerciseId}/modeling-submissions/${submissionId}/example-assessment`,
                    method: 'GET',
                });
                req.flush(returnedFromService);
                expect(expectedResult).toEqual(elemDefault);
            });

            it('should update assessment after complaint', async () => {
                const feedbacks = [
                    {
                        id: 0,
                        credits: 3,
                        reference: 'reference',
                    } as Feedback,
                    {
                        id: 1,
                        credits: 1,
                    } as Feedback,
                ];
                const complaintResponse = new ComplaintResponse();
                complaintResponse.id = 1;
                complaintResponse.responseText = 'That is true';
                const submissionId = 1;
                const returnedFromService = { ...elemDefault };
                const expected = { ...returnedFromService };
                service
                    .updateAssessmentAfterComplaint(feedbacks, complaintResponse, submissionId)
                    .pipe(take(1))
                    .subscribe((resp) => (httpExpectedResult = resp));
                const req = httpMock.expectOne({ url: `api/modeling/modeling-submissions/${submissionId}/assessment-after-complaint`, method: 'PUT' });
                req.flush(returnedFromService);
                expect(httpExpectedResult.body).toEqual(expected);
            });

            it('should get names for assessment', async () => {
                elemDefault.feedbacks = [
                    { id: 0, credits: 3, referenceId: '6', referenceType: 'ActivityActionNode' } as Feedback,
                    { id: 0, credits: 3, referenceId: '7', referenceType: 'ActivityActionNode' } as Feedback,
                    { id: 0, credits: 3, referenceId: '8', referenceType: 'ActivityActionNode' } as Feedback,
                    { id: 0, credits: 3, referenceId: '9', referenceType: 'ActivityActionNode' } as Feedback,
                    { id: 0, credits: 3, referenceId: '10', referenceType: 'ActivityActionNode' } as Feedback,
                    { id: 0, credits: 3, referenceId: '11', referenceType: 'ActivityActionNode' } as Feedback,
                    { id: 0, credits: 3, referenceId: '12', referenceType: 'ActivityActionNode' } as Feedback,
                    { id: 0, credits: 3, referenceId: '13', referenceType: 'ActivityActionNode' } as Feedback,
                    { id: 0, credits: 3, referenceId: '14', referenceType: 'ActivityActionNode' } as Feedback,
                    { id: 0, credits: 3, referenceId: '15', referenceType: 'ActivityActionNode' } as Feedback,
                    { id: 0, credits: 3, referenceId: '16', referenceType: 'ActivityActionNode' } as Feedback,
                    { id: 0, credits: 3, referenceId: '17', referenceType: 'ActivityActionNode' } as Feedback,
                    { id: 0, credits: 3, referenceId: '18', referenceType: 'ActivityActionNode' } as Feedback,
                    { id: 0, credits: 3, referenceId: '19', referenceType: 'ClassBidirectional' } as Feedback,
                    { id: 0, credits: 3, referenceId: '20', referenceType: 'ClassBidirectional' } as Feedback,
                    { id: 0, credits: 3, referenceId: '21', referenceType: 'ClassBidirectional' } as Feedback,
                    { id: 0, credits: 3, referenceId: '22', referenceType: 'ClassBidirectional' } as Feedback,
                    { id: 0, credits: 3, referenceId: '23', referenceType: 'ClassBidirectional' } as Feedback,
                    { id: 0, credits: 3, referenceId: '24', referenceType: 'ClassBidirectional' } as Feedback,
                    { id: 0, credits: 3, referenceId: '25', referenceType: 'ClassBidirectional' } as Feedback,
                ];
                const uml = {
                    version: '4.0.0',
                    id: 'model-id',
                    title: 'Class Diagram',
                    type: UMLDiagramType.ClassDiagram,
                    nodes: [
                        {
                            id: '6',
                            width: 100,
                            height: 100,
                            type: 'class',
                            position: { x: 0, y: 0 },
                            data: {
                                name: 'Dominik',
                                attributes: [{ id: '11', name: 'Dominik' }],
                                methods: [{ id: '12', name: 'Dominik' }],
                            },
                            measured: { width: 100, height: 100 },
                        },
                        {
                            id: '7',
                            width: 80,
                            height: 80,
                            type: 'package',
                            position: { x: 0, y: 0 },
                            data: { name: 'Dominik' },
                            measured: { width: 80, height: 80 },
                        },
                        {
                            id: '8',
                            width: 80,
                            height: 80,
                            type: 'interface',
                            position: { x: 0, y: 0 },
                            data: { name: 'Dominik' },
                            measured: { width: 80, height: 80 },
                        },
                        {
                            id: '9',
                            width: 80,
                            height: 80,
                            type: 'abstractClass',
                            position: { x: 0, y: 0 },
                            data: { name: 'Dominik' },
                            measured: { width: 80, height: 80 },
                        },
                        {
                            id: '10',
                            width: 80,
                            height: 80,
                            type: 'enumeration',
                            position: { x: 0, y: 0 },
                            data: { name: 'Dominik' },
                            measured: { width: 80, height: 80 },
                        },
                        {
                            id: '13',
                            width: 40,
                            height: 40,
                            type: 'activityInitialNode',
                            position: { x: 0, y: 0 },
                            data: { name: 'Dominik' },
                            measured: { width: 40, height: 40 },
                        },
                        {
                            id: '14',
                            width: 40,
                            height: 40,
                            type: 'activityFinalNode',
                            position: { x: 0, y: 0 },
                            data: { name: 'Dominik' },
                            measured: { width: 40, height: 40 },
                        },
                        {
                            id: '15',
                            width: 60,
                            height: 60,
                            type: 'activityObjectNode',
                            position: { x: 0, y: 0 },
                            data: { name: 'Dominik' },
                            measured: { width: 60, height: 60 },
                        },
                        {
                            id: '16',
                            width: 60,
                            height: 60,
                            type: 'activityActionNode',
                            position: { x: 0, y: 0 },
                            data: { name: 'Dominik' },
                            measured: { width: 60, height: 60 },
                        },
                        {
                            id: '17',
                            width: 60,
                            height: 60,
                            type: 'activityForkNode',
                            position: { x: 0, y: 0 },
                            data: { name: 'Dominik' },
                            measured: { width: 60, height: 60 },
                        },
                        {
                            id: '18',
                            width: 60,
                            height: 60,
                            type: 'activityMergeNode',
                            position: { x: 0, y: 0 },
                            data: { name: 'Dominik' },
                            measured: { width: 60, height: 60 },
                        },
                    ],
                    edges: [
                        {
                            id: '19',
                            source: '6',
                            target: '6',
                            type: 'ClassBidirectional',
                            sourceHandle: 'source',
                            targetHandle: 'target',
                            data: { points: [] },
                        },
                        {
                            id: '20',
                            source: '6',
                            target: '6',
                            type: 'ClassUnidirectional',
                            sourceHandle: 'source',
                            targetHandle: 'target',
                            data: { points: [] },
                        },
                        {
                            id: '21',
                            source: '6',
                            target: '6',
                            type: 'ClassAggregation',
                            sourceHandle: 'source',
                            targetHandle: 'target',
                            data: { points: [] },
                        },
                        {
                            id: '22',
                            source: '6',
                            target: '6',
                            type: 'ClassInheritance',
                            sourceHandle: 'source',
                            targetHandle: 'target',
                            data: { points: [] },
                        },
                        {
                            id: '23',
                            source: '6',
                            target: '6',
                            type: 'ClassDependency',
                            sourceHandle: 'source',
                            targetHandle: 'target',
                            data: { points: [] },
                        },
                        {
                            id: '24',
                            source: '6',
                            target: '6',
                            type: 'ClassComposition',
                            sourceHandle: 'source',
                            targetHandle: 'target',
                            data: { points: [] },
                        },
                        {
                            id: '25',
                            source: '6',
                            target: '6',
                            type: 'ActivityControlFlow',
                            sourceHandle: 'source',
                            targetHandle: 'target',
                            data: { points: [] },
                        },
                    ],
                    assessments: {},
                } as unknown as UMLModel;

                expectedResult = getNamesForAssessments(elemDefault, uml);
                expect(expectedResult).toEqual(assessmentNames);
            });
        });

        it('tests validFeedback check', async () => {
            const emptyfeedback: Feedback[] = [];
            const feedbacks = [
                {
                    id: 0,
                    credits: 3,
                    reference: 'reference',
                    text: 'text',
                    detailText: 'detailtext',
                } as Feedback,
                {
                    id: 1,
                    credits: 1,
                    text: 'text',
                    detailText: 'detailtext',
                } as Feedback,
            ];
            let result = service.isFeedbackTextValid(emptyfeedback);
            expect(result).toBe(true);
            result = service.isFeedbackTextValid(feedbacks);
            expect(result).toBe(true);
        });

        it('limits a comment on a diagram element to what the server keeps inline, but not general feedback or an AI description', () => {
            const comment = (detailText: string) => ({ credits: 1, reference: 'Class:node-1', text: 'Missing abstraction', detailText }) as Feedback;
            const suggestion = { ...comment('x'.repeat(1001)), text: FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER + 'Missing abstraction' } as Feedback;
            const general = { credits: 1, type: FeedbackType.MANUAL_UNREFERENCED, text: 'Overall', detailText: 'x'.repeat(2000) } as Feedback;

            expect(service.isFeedbackTextValid([comment('x'.repeat(1000))])).toBe(true);
            expect(service.isFeedbackTextValid([comment('x'.repeat(1001))])).toBe(false);
            expect(service.isFeedbackTextValid([suggestion])).toBe(true);
            expect(service.isFeedbackTextValid([general])).toBe(true);
        });
    });
    it.each(['owner', 'staff-preview'] as const)('selects result URL from explicit %s purpose', (purpose) => {
        service.getAssessment(123, 456, purpose).subscribe((data) => expect(data.id).toBe(456));
        const req = httpMock.expectOne({ method: 'GET' });
        expect(req.request.url).toBe(`api/modeling/modeling-submissions/123/result${purpose === 'staff-preview' ? '/for-instructor' : ''}`);
        expect(req.request.params.get('resultId')).toBe('456');
        req.flush({ id: 456 });
    });
    it('submits the selected assessment with its note and feedback references', () => {
        const feedbacks = [{ credits: 2, reference: 'class:node-1' }];
        service.saveAssessment(7, feedbacks, 8, 'Reviewed', true).subscribe((result) => {
            expect(result.feedbacks?.[0]).toMatchObject({ referenceType: 'class', referenceId: 'node-1', credits: 2 });
        });
        const req = httpMock.expectOne({ method: 'PUT', url: 'api/modeling/modeling-submissions/8/results/7/assessment?submit=true' });
        expect(req.request.body).toEqual({ feedbacks, assessmentNote: 'Reviewed' });
        req.flush({ id: 7, feedbacks });
    });

    it('cancels the selected correction result without a request body', () => {
        let completed = false;
        service.cancelAssessment(8, 7).subscribe(() => (completed = true));
        const req = httpMock.expectOne({ method: 'PUT', url: 'api/modeling/modeling-submissions/8/cancel-assessment?resultId=7' });
        expect(req.request.body).toBeNull();
        req.flush(null);
        expect(completed).toBe(true);
    });

    it('converts nested assessment dates after a complaint update', () => {
        service.updateAssessmentAfterComplaint([], new ComplaintResponse(), 8).subscribe((response) => {
            expect(response.body?.completionDate?.toISOString()).toBe('2026-10-25T08:00:00.000Z');
            expect(response.body?.submission?.submissionDate?.toISOString()).toBe('2026-10-25T08:00:00.000Z');
            expect(response.body?.submission?.participation?.initializationDate?.toISOString()).toBe('2026-10-25T08:00:00.000Z');
        });
        httpMock.expectOne({ method: 'PUT', url: 'api/modeling/modeling-submissions/8/assessment-after-complaint' }).flush({
            id: 7,
            completionDate: '2026-10-25T08:00:00Z',
            submission: { submissionDate: '2026-10-25T08:00:00Z', participation: { initializationDate: '2026-10-25T08:00:00Z' } },
        });
    });
});
