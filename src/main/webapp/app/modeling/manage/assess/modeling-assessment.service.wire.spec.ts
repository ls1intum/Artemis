import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import dayjs from 'dayjs/esm';
import { Feedback, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { ComplaintResponse } from 'app/assessment/shared/entities/complaint-response.model';
import { Complaint, ComplaintType } from 'app/assessment/shared/entities/complaint.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { ModelingAssessmentService } from 'app/modeling/manage/assess/modeling-assessment.service';

/**
 * Wire contract of the modeling assessment client: the same call must send the same request, and the server JSON of
 * ResultDTO must give the object that the hand-written client gave. The server omits empty fields (NON_EMPTY) and reads
 * the feedback through FeedbackDTO and the complaint response through ComplaintResponseRequestDTO.
 */
describe('ModelingAssessmentService wire contract', () => {
    let service: ModelingAssessmentService;
    let httpMock: HttpTestingController;

    const serverResult = {
        id: 9,
        completionDate: '2026-12-02T08:00:00Z',
        successful: true,
        score: 80,
        rated: true,
        submission: { id: 41, submitted: true, type: 'MANUAL', submissionDate: '2026-12-01T10:00:00Z', participation: { id: 7, testRun: false, type: 'student' } },
        participation: { id: 7, testRun: false, type: 'student', initializationState: 'FINISHED' },
        feedbacks: [
            { id: 1, text: 'Good', detailText: 'Nice class', hasLongFeedbackText: false, reference: 'Class:abc', credits: 2, positive: true, type: 'MANUAL', visibility: 'ALWAYS' },
            { id: 2, detailText: 'General', hasLongFeedbackText: false, credits: -1, type: 'MANUAL_UNREFERENCED' },
        ],
        assessmentType: 'MANUAL',
        correctionRound: 0,
        hasComplaint: false,
        assessor: { id: 4, login: 'tutor1', name: 'Tutor One' },
        assessmentNote: { id: 3, note: 'Check again' },
        exerciseId: 5,
    };

    /** A draft result before the first save: no completion date, no successful flag, no feedback. */
    const sparseResult = { id: 10, score: 0, hasComplaint: false };

    const shownFeedbacks = [
        {
            id: 1,
            text: 'Good',
            detailText: 'Nice class',
            hasLongFeedbackText: false,
            reference: 'Class:abc',
            referenceType: 'Class',
            referenceId: 'abc',
            credits: 2,
            positive: true,
            type: 'MANUAL',
            visibility: 'ALWAYS',
        },
        { id: 2, detailText: 'General', hasLongFeedbackText: false, credits: -1, type: 'MANUAL_UNREFERENCED' },
    ];

    /** Most reads hand the result through with its dates as sent; only the reference of each feedback is split. */
    const EXPECTED_RESULT = {
        id: 9,
        completionDate: '2026-12-02T08:00:00Z',
        successful: true,
        score: 80,
        rated: true,
        submission: { id: 41, submitted: true, type: 'MANUAL', submissionDate: '2026-12-01T10:00:00Z', participation: { id: 7, testRun: false, type: 'student' } },
        participation: { id: 7, testRun: false, type: 'student', initializationState: 'FINISHED' },
        feedbacks: shownFeedbacks,
        assessmentType: 'MANUAL',
        correctionRound: 0,
        hasComplaint: false,
        assessor: { id: 4, login: 'tutor1', name: 'Tutor One' },
        assessmentNote: { id: 3, note: 'Check again' },
        exerciseId: 5,
    };

    const EXPECTED_SPARSE = { id: 10, score: 0, hasComplaint: false };

    const parse = (req: TestRequest) => {
        const url = new URL(req.request.urlWithParams, 'http://localhost/');
        return { method: req.request.method, path: url.pathname, query: Object.fromEntries(url.searchParams) };
    };

    /** The fields of a feedback the server reads into FeedbackDTO. */
    const serverReadFeedback = (feedback: Record<string, unknown>) => ({
        id: feedback.id,
        text: feedback.text,
        detailText: feedback.detailText,
        hasLongFeedbackText: feedback.hasLongFeedbackText,
        reference: feedback.reference,
        credits: feedback.credits,
        positive: feedback.positive,
        type: feedback.type,
        visibility: feedback.visibility,
        gradingInstruction: feedback.gradingInstruction,
        testCase: feedback.testCase,
        severity: feedback.severity,
    });

    /** Writes dates as dayjs(...) and back references as [Circular], so the expectation shows what the client converted. */
    const show = (value: unknown, seen: object[] = []): unknown => {
        if (dayjs.isDayjs(value)) {
            return `dayjs(${value.toISOString()})`;
        }
        if (value === null || typeof value !== 'object') {
            return value;
        }
        if (seen.includes(value)) {
            return '[Circular]';
        }
        const inner = [...seen, value];
        if (Array.isArray(value)) {
            return value.map((item) => show(item, inner));
        }
        return Object.fromEntries(
            Object.entries(value)
                .filter(([, entry]) => entry !== undefined)
                .map(([key, entry]) => [key, show(entry, inner)]),
        );
    };

    /** Feedback as the editor holds it: with the split reference, a back link to its result and a grading instruction. */
    const editorFeedbacks = (): Feedback[] => {
        const result = new Result();
        result.id = 9;
        const referenced = new Feedback();
        referenced.id = 1;
        referenced.text = 'Good';
        referenced.detailText = 'Nice class';
        referenced.reference = 'Class:abc';
        referenced.referenceType = 'Class';
        referenced.referenceId = 'abc';
        referenced.credits = 2;
        referenced.severity = 'low';
        referenced.positive = true;
        referenced.type = FeedbackType.MANUAL;
        // The client model does not declare the visibility, but feedback loaded from the server carries it.
        hydrate(referenced, { visibility: 'ALWAYS' });
        referenced.gradingInstruction = { id: 6, credits: 2, gradingScale: 'good', instructionDescription: 'Class present', feedback: 'Good', usageCount: 0 };
        referenced.result = result;
        const general = new Feedback();
        general.detailText = 'General';
        general.credits = -1;
        general.type = FeedbackType.MANUAL_UNREFERENCED;
        result.feedbacks = [referenced, general];
        return [referenced, general];
    };

    const EXPECTED_SENT_FEEDBACKS = [
        {
            id: 1,
            text: 'Good',
            detailText: 'Nice class',
            hasLongFeedbackText: undefined,
            reference: 'Class:abc',
            credits: 2,
            positive: true,
            type: 'MANUAL',
            visibility: 'ALWAYS',
            gradingInstruction: { id: 6, credits: 2, gradingScale: 'good', instructionDescription: 'Class present', feedback: 'Good', usageCount: 0 },
            testCase: undefined,
            severity: 'low',
        },
        {
            id: undefined,
            text: undefined,
            detailText: 'General',
            hasLongFeedbackText: undefined,
            reference: undefined,
            credits: -1,
            positive: undefined,
            type: 'MANUAL_UNREFERENCED',
            visibility: undefined,
            gradingInstruction: undefined,
            testCase: undefined,
            severity: undefined,
        },
    ];

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
        service = TestBed.inject(ModelingAssessmentService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
    });

    it.each([
        [false, {}],
        [true, { submit: 'true' }],
    ])('should save an assessment with submit %s', (submit, query) => {
        let saved: unknown;
        service.saveAssessment(9, editorFeedbacks(), 41, 'Check again', submit).subscribe((response) => (saved = response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'PUT', path: '/api/modeling/modeling-submissions/41/results/9/assessment', query });
        expect(req.request.body.feedbacks.map(serverReadFeedback)).toEqual(EXPECTED_SENT_FEEDBACKS);
        expect(req.request.body.assessmentNote).toBe('Check again');
        req.flush(serverResult);

        expect(show(saved)).toEqual(EXPECTED_RESULT);
    });

    it('should save an assessment without a note and without feedback', () => {
        service.saveAssessment(9, [], 41).subscribe();

        const req = httpMock.expectOne(() => true);
        expect(req.request.body.feedbacks).toEqual([]);
        expect(req.request.body.assessmentNote).toBeUndefined();
        req.flush(sparseResult);
    });

    it('should save an example assessment', () => {
        let saved: unknown;
        service.saveExampleAssessment(editorFeedbacks(), 77).subscribe((response) => (saved = response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'PUT', path: '/api/modeling/modeling-submissions/77/example-assessment', query: {} });
        expect(req.request.body.map(serverReadFeedback)).toEqual(EXPECTED_SENT_FEEDBACKS);
        req.flush(serverResult);

        expect(show(saved)).toEqual(EXPECTED_RESULT);
    });

    it('should update an assessment after a complaint and convert the dates of the answer', () => {
        const complaint = new Complaint();
        complaint.id = 12;
        complaint.accepted = true;
        complaint.complaintText = 'Too strict';
        complaint.complaintType = ComplaintType.COMPLAINT;
        const complaintResponse = new ComplaintResponse();
        complaintResponse.id = 13;
        complaintResponse.responseText = 'Agreed';
        complaintResponse.complaint = complaint;

        let updated: unknown;
        service.updateAssessmentAfterComplaint(editorFeedbacks(), complaintResponse, 41, 'Check again').subscribe((response) => (updated = response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'PUT', path: '/api/modeling/modeling-submissions/41/assessment-after-complaint', query: {} });
        expect(req.request.body.feedbacks.map(serverReadFeedback)).toEqual(EXPECTED_SENT_FEEDBACKS);
        expect(req.request.body.assessmentNote).toBe('Check again');
        const sentResponse = req.request.body.complaintResponse;
        expect({ id: sentResponse.id, responseText: sentResponse.responseText, complaint: { id: sentResponse.complaint.id, accepted: sentResponse.complaint.accepted } }).toEqual({
            id: 13,
            responseText: 'Agreed',
            complaint: { id: 12, accepted: true },
        });
        req.flush(serverResult);

        expect(show(updated)).toEqual({
            ...EXPECTED_RESULT,
            completionDate: 'dayjs(2026-12-02T08:00:00.000Z)',
            submission: { ...EXPECTED_RESULT.submission, submissionDate: 'dayjs(2026-12-01T10:00:00.000Z)' },
        });
    });

    it.each([
        ['owner', undefined, '/api/modeling/modeling-submissions/41/result', {}],
        ['owner', 9, '/api/modeling/modeling-submissions/41/result', { resultId: '9' }],
        ['staff-preview', undefined, '/api/modeling/modeling-submissions/41/result/for-instructor', {}],
        ['staff-preview', 9, '/api/modeling/modeling-submissions/41/result/for-instructor', { resultId: '9' }],
    ] as const)('should load the assessment for the %s with result %s', (purpose, resultId, path, query) => {
        let loaded: unknown;
        service.getAssessment(41, resultId, purpose).subscribe((response) => (loaded = response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path, query });
        req.flush(serverResult);

        expect(show(loaded)).toEqual(EXPECTED_RESULT);
    });

    it('should give a draft result as the server sent it', () => {
        let loaded: unknown;
        service.getAssessment(41).subscribe((response) => (loaded = response));

        httpMock.expectOne(() => true).flush(sparseResult);

        expect(show(loaded)).toEqual(EXPECTED_SPARSE);
    });

    it('should load an example assessment', () => {
        let loaded: unknown;
        service.getExampleAssessment(5, 77).subscribe((response) => (loaded = response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path: '/api/modeling/exercises/5/modeling-submissions/77/example-assessment', query: {} });
        req.flush(serverResult);

        expect(show(loaded)).toEqual(EXPECTED_RESULT);
    });

    it.each([
        [undefined, {}],
        [9, { resultId: '9' }],
    ])('should cancel an assessment with result %s', (resultId, query) => {
        let done = false;
        service.cancelAssessment(41, resultId).subscribe(() => (done = true));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'PUT', path: '/api/modeling/modeling-submissions/41/cancel-assessment', query });
        expect(req.request.body).toBeNull();
        req.flush(null);

        expect(done).toBe(true);
    });

    it('should delete an assessment', () => {
        let done = false;
        service.deleteAssessment(7, 41, 9).subscribe(() => (done = true));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'DELETE', path: '/api/modeling/participations/7/modeling-submissions/41/results/9', query: {} });
        req.flush(null);

        expect(done).toBe(true);
    });

    it('should propagate the error of a failed save', () => {
        let status: number | undefined;
        service.saveAssessment(9, [], 41, undefined, true).subscribe({ error: (error) => (status = error.status) });

        httpMock.expectOne(() => true).flush(null, { status: 400, statusText: 'Bad Request' });

        expect(status).toBe(400);
    });
});
