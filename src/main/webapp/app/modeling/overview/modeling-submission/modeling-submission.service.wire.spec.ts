import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import dayjs from 'dayjs/esm';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ModelingSubmission } from 'app/modeling/shared/entities/modeling-submission.model';
import { ModelingSubmissionService } from 'app/modeling/overview/modeling-submission/modeling-submission.service';
import type { ModelingSubmissionResponse } from 'app/openapi/model/modeling-submission-response';

/**
 * Wire contract of the modeling submission client: the same call must send the same request, and the server JSON of
 * ModelingSubmissionResponseDTO must give the object that the hand-written client gave. The server omits empty fields
 * (NON_EMPTY) and reads only id, model, explanationText and submitted from a saved submission.
 */
describe('ModelingSubmissionService wire contract', () => {
    let service: ModelingSubmissionService;
    let httpMock: HttpTestingController;

    const fullSubmission = {
        id: 41,
        submissionExerciseType: 'modeling',
        model: '{"nodes":[]}',
        explanationText: 'Because',
        submitted: true,
        submissionDate: '2026-12-01T10:00:00Z',
        type: 'MANUAL',
        participation: {
            id: 7,
            type: 'student',
            testRun: false,
            initializationState: 'FINISHED',
            initializationDate: '2026-11-30T09:00:00Z',
            individualDueDate: '2026-12-05T23:59:00Z',
            student: { id: 3, login: 'student1', name: 'Student One' },
            exercise: {
                id: 5,
                title: 'Class diagram',
                type: 'modeling',
                exerciseType: 'modeling',
                diagramType: 'ClassDiagram',
                releaseDate: '2026-11-29T08:00:00Z',
                dueDate: '2026-12-04T23:59:00Z',
                assessmentDueDate: '2026-12-10T23:59:00Z',
                maxPoints: 10,
                secondCorrectionEnabled: false,
                allowComplaintsForAutomaticAssessments: false,
                gradingInstructionFeedbackUsed: false,
                courseId: 2,
                course: { id: 2, title: 'Software Engineering' },
            },
        },
        results: [
            {
                id: 9,
                completionDate: '2026-12-02T08:00:00Z',
                successful: true,
                score: 80,
                rated: true,
                feedbacks: [
                    {
                        id: 1,
                        text: 'Good',
                        detailText: 'Nice class',
                        hasLongFeedbackText: false,
                        reference: 'Class:abc',
                        credits: 2,
                        positive: true,
                        type: 'MANUAL',
                        visibility: 'ALWAYS',
                    },
                ],
                assessmentType: 'MANUAL',
                correctionRound: 0,
                hasComplaint: false,
                assessor: { id: 4, login: 'tutor1', name: 'Tutor One' },
            },
        ],
    } satisfies ModelingSubmissionResponse;

    /** The anonymized student branch: no participation, no submission date and no results. */
    const sparseSubmission = { id: 42, submissionExerciseType: 'modeling', model: '{}', type: 'MANUAL' } satisfies ModelingSubmissionResponse;

    const shownResult = {
        id: 9,
        completionDate: '2026-12-02T08:00:00Z',
        successful: true,
        score: 80,
        rated: true,
        feedbacks: [
            {
                id: 1,
                text: 'Good',
                detailText: 'Nice class',
                hasLongFeedbackText: false,
                reference: 'Class:abc',
                credits: 2,
                positive: true,
                type: 'MANUAL',
                visibility: 'ALWAYS',
            },
        ],
        assessmentType: 'MANUAL',
        correctionRound: 0,
        hasComplaint: false,
        assessor: { id: 4, login: 'tutor1', name: 'Tutor One' },
        submission: '[Circular]',
    };

    /** The client converts the participation and exercise dates, not the submission or result dates, and links the latest result. */
    const EXPECTED_FULL = {
        id: 41,
        submissionExerciseType: 'modeling',
        model: '{"nodes":[]}',
        explanationText: 'Because',
        submitted: true,
        submissionDate: '2026-12-01T10:00:00Z',
        type: 'MANUAL',
        participation: {
            id: 7,
            type: 'student',
            testRun: false,
            initializationState: 'FINISHED',
            initializationDate: 'dayjs(2026-11-30T09:00:00.000Z)',
            individualDueDate: 'dayjs(2026-12-05T23:59:00.000Z)',
            student: { id: 3, login: 'student1', name: 'Student One' },
            exercise: {
                id: 5,
                title: 'Class diagram',
                type: 'modeling',
                exerciseType: 'modeling',
                diagramType: 'ClassDiagram',
                releaseDate: 'dayjs(2026-11-29T08:00:00.000Z)',
                dueDate: 'dayjs(2026-12-04T23:59:00.000Z)',
                assessmentDueDate: 'dayjs(2026-12-10T23:59:00.000Z)',
                maxPoints: 10,
                secondCorrectionEnabled: false,
                allowComplaintsForAutomaticAssessments: false,
                gradingInstructionFeedbackUsed: false,
                courseId: 2,
                course: { id: 2, title: 'Software Engineering' },
                studentParticipations: [],
            },
        },
        results: [shownResult],
        latestResult: shownResult,
    };

    const EXPECTED_SPARSE = { id: 42, submissionExerciseType: 'modeling', model: '{}', type: 'MANUAL' };

    const parse = (req: TestRequest) => {
        const url = new URL(req.request.urlWithParams, 'http://localhost/');
        return { method: req.request.method, path: url.pathname, query: Object.fromEntries(url.searchParams) };
    };

    /** The fields of the request body the server reads into ModelingSubmissionRequestDTO. */
    const serverReadBody = (req: TestRequest) => {
        const body = typeof req.request.body === 'string' ? JSON.parse(req.request.body) : req.request.body;
        return { id: body.id, model: body.model, explanationText: body.explanationText, submitted: body.submitted };
    };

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

    const submissionToSave = (): ModelingSubmission => {
        const submission = new ModelingSubmission();
        submission.id = 41;
        submission.model = '{"nodes":[]}';
        submission.explanationText = 'Because';
        submission.submitted = true;
        submission.submissionDate = dayjs('2026-12-01T10:00:00Z');
        submission.isSynced = false;
        return submission;
    };

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), { provide: AccountService, useClass: MockAccountService }],
        });
        service = TestBed.inject(ModelingSubmissionService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
    });

    it('should send a new submission without an id when it calls create', () => {
        const submission = submissionToSave();
        submission.id = undefined;
        let saved: unknown;
        service.create(submission, 5).subscribe((response) => (saved = response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'POST', path: '/api/modeling/exercises/5/modeling-submissions', query: {} });
        // The server rejects a create that carries an id.
        expect(JSON.parse(JSON.stringify(req.request.body))).not.toHaveProperty('id');
        expect(serverReadBody(req)).toEqual({ id: undefined, model: '{"nodes":[]}', explanationText: 'Because', submitted: true });
        req.flush(fullSubmission);

        expect(show(saved)).toEqual(EXPECTED_FULL);
    });

    it('should send the fields the server reads when it calls update', () => {
        let saved: unknown;
        service.update(submissionToSave(), 5).subscribe((response) => (saved = response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'PUT', path: '/api/modeling/exercises/5/modeling-submissions', query: {} });
        expect(serverReadBody(req)).toEqual({ id: 41, model: '{"nodes":[]}', explanationText: 'Because', submitted: true });
        req.flush(fullSubmission);

        expect(show(saved)).toEqual(EXPECTED_FULL);
    });

    it('should give the anonymized submission as the server sent it', () => {
        let loaded: unknown;
        service.getLatestSubmissionForModelingEditor(7).subscribe((response) => (loaded = response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path: '/api/modeling/participations/7/latest-modeling-submission', query: {} });
        req.flush(sparseSubmission);

        expect(show(loaded)).toEqual(EXPECTED_SPARSE);
    });

    it.each([
        ['owner', '/api/modeling/participations/7/latest-modeling-submission'],
        ['staff-preview', '/api/modeling/participations/7/latest-modeling-submission/for-staff'],
    ] as const)('should load the latest submission for the %s', (purpose, path) => {
        let loaded: unknown;
        service.getLatestSubmissionForModelingEditor(7, purpose).subscribe((response) => (loaded = response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path, query: {} });
        req.flush(fullSubmission);

        expect(show(loaded)).toEqual(EXPECTED_FULL);
    });

    it.each([
        ['owner', '/api/modeling/participations/7/submissions-with-results'],
        ['staff-preview', '/api/modeling/participations/7/submissions-with-results/for-staff'],
    ] as const)('should load the submission history for the %s', (purpose, path) => {
        let loaded: unknown;
        service.getSubmissionsWithResultsForParticipation(7, purpose).subscribe((response) => (loaded = response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path, query: {} });
        req.flush([fullSubmission, sparseSubmission]);

        expect(show(loaded)).toEqual([EXPECTED_FULL, EXPECTED_SPARSE]);
    });

    it.each([
        [{ submittedOnly: true, assessedByMe: true }, 2, { submittedOnly: 'true', assessedByMe: 'true', 'correction-round': '2' }],
        [{ assessedByMe: true }, 0, { assessedByMe: 'true' }],
        [undefined, 0, {}],
    ])('should list the submissions of an exercise with the filter %o in round %s', (filter, correctionRound, query) => {
        let loaded: unknown;
        service.getSubmissions(5, filter, correctionRound).subscribe((response) => (loaded = response.body));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path: '/api/modeling/exercises/5/modeling-submissions', query });
        req.flush([fullSubmission]);

        expect(show(loaded)).toEqual([EXPECTED_FULL]);
    });

    it.each([
        [0, {}],
        [1, { 'correction-round': '1' }],
    ])('should list the submissions the tutor assessed in round %s', (correctionRound, query) => {
        let loaded: unknown;
        service.getMyAssessedSubmissions(5, correctionRound).subscribe((response) => (loaded = response.body));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path: '/api/modeling/exercises/5/modeling-submissions/assessed-by-me', query });
        req.flush([sparseSubmission]);

        expect(show(loaded)).toEqual([EXPECTED_SPARSE]);
    });

    it.each([
        [true, 1, 'POST', '/api/modeling/exercises/5/modeling-submission-without-assessment/lock', { 'correction-round': '1' }],
        [false, 0, 'GET', '/api/modeling/exercises/5/modeling-submission-without-assessment', {}],
        [undefined, 0, 'GET', '/api/modeling/exercises/5/modeling-submission-without-assessment', {}],
    ])('should ask for a submission without assessment with lock %s in round %s', (lock, correctionRound, method, path, query) => {
        let loaded: unknown = 'not loaded';
        service.getSubmissionWithoutAssessment(5, lock, correctionRound).subscribe((response) => (loaded = response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method, path, query });
        req.flush(fullSubmission);

        expect(show(loaded)).toEqual(EXPECTED_FULL);
    });

    it('should give undefined when no submission is left to assess', () => {
        let loaded: unknown = 'not loaded';
        service.getSubmissionWithoutAssessment(5, true).subscribe((response) => (loaded = response));

        httpMock.expectOne(() => true).flush(null);

        expect(loaded).toBeUndefined();
    });

    it.each([
        [0, undefined, 'POST', '/api/modeling/modeling-submissions/41/lock', {}],
        [1, undefined, 'POST', '/api/modeling/modeling-submissions/41/lock', { 'correction-round': '1' }],
        [1, 456, 'GET', '/api/modeling/modeling-submissions/41/for-assessment', { resultId: '456' }],
        [0, 0, 'POST', '/api/modeling/modeling-submissions/41/lock', {}],
    ])('should open a submission for assessment in round %s with result %s', (correctionRound, resultId, method, path, query) => {
        let loaded: unknown;
        service.getSubmission(41, correctionRound, resultId).subscribe((response) => (loaded = response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method, path, query });
        req.flush(fullSubmission);

        expect(show(loaded)).toEqual(EXPECTED_FULL);
    });

    it('should propagate the error of a failed save', () => {
        let status: number | undefined;
        service.update(submissionToSave(), 5).subscribe({ error: (error) => (status = error.status) });

        httpMock.expectOne(() => true).flush(null, { status: 400, statusText: 'Bad Request' });

        expect(status).toBe(400);
    });
});
