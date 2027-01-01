import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import dayjs from 'dayjs/esm';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { Language } from 'app/course/shared/entities/course.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { TextEditorService } from 'app/text/overview/service/text-editor.service';
import { TextSubmissionService } from 'app/text/overview/service/text-submission.service';
import type { Result as ResultResponse } from 'app/openapi/model/result';
import type { TextBlock as TextBlockResponse } from 'app/openapi/model/text-block';
import type { TextExerciseResponse } from 'app/openapi/model/text-exercise-response';
import type { TextParticipation } from 'app/openapi/model/text-participation';
import type { TextSubmissionResponse } from 'app/openapi/model/text-submission-response';
import type { TextSubmissionWithoutAssessment } from 'app/openapi/model/text-submission-without-assessment';

/**
 * Wire contract of the text submission and text editor clients: the same call must send the same request, and the server
 * JSON must give the object that the hand-written client gave. The server omits empty fields (NON_EMPTY) and reads only
 * id, text, language and submitted from a saved submission.
 */
describe('TextSubmissionService and TextEditorService wire contract', () => {
    let service: TextSubmissionService;
    let editorService: TextEditorService;
    let httpMock: HttpTestingController;

    const serverBlocks = [
        { id: 'a'.repeat(40), text: 'First part.', startIndex: 0, endIndex: 11, type: 'AUTOMATIC' },
        { id: 'b'.repeat(40), text: 'Second part.', startIndex: 12, endIndex: 24, type: 'MANUAL' },
    ] satisfies TextBlockResponse[];

    const serverExercise = {
        id: 5,
        title: 'Essay',
        type: 'text',
        exerciseType: 'text',
        releaseDate: '2026-11-29T08:00:00Z',
        dueDate: '2026-12-04T23:59:00Z',
        assessmentDueDate: '2026-12-10T23:59:00Z',
        maxPoints: 10,
        secondCorrectionEnabled: false,
        allowComplaintsForAutomaticAssessments: false,
        allowFeedbackRequests: false,
        gradingInstructionFeedbackUsed: false,
        courseId: 2,
        course: { id: 2, title: 'Writing' },
    } satisfies TextExerciseResponse;

    const serverResult = {
        id: 9,
        completionDate: '2026-12-02T08:00:00Z',
        successful: true,
        score: 80,
        rated: true,
        feedbacks: [{ id: 1, detailText: 'Good start', hasLongFeedbackText: false, reference: 'a'.repeat(40), credits: 2, type: 'MANUAL', visibility: 'ALWAYS' }],
        assessmentType: 'MANUAL',
        correctionRound: 0,
        hasComplaint: false,
        assessor: { id: 4, login: 'tutor1', name: 'Tutor One' },
    } satisfies ResultResponse;

    /** TextSubmissionResponseDTO: the participation comes without the exercise. */
    const fullSubmission = {
        id: 41,
        submissionExerciseType: 'text',
        text: 'First part. Second part.',
        language: 'ENGLISH',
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
        },
        results: [serverResult],
        blocks: serverBlocks,
    } satisfies TextSubmissionResponse;

    /** The anonymized plagiarism view: no participation, no submission date, no results and no submitted flag. */
    const sparseSubmission = { id: 42, submissionExerciseType: 'text', text: 'Short', type: 'MANUAL' } satisfies TextSubmissionResponse;

    const linkedResult = { ...serverResult, submission: '[Circular]' };

    /** A save converts the participation dates, not the submission or result dates, and links the latest result. */
    const EXPECTED_FULL = {
        ...fullSubmission,
        participation: { ...fullSubmission.participation, initializationDate: 'dayjs(2026-11-30T09:00:00.000Z)', individualDueDate: 'dayjs(2026-12-05T23:59:00.000Z)' },
        results: [linkedResult],
        latestResult: linkedResult,
    };

    const serverParticipation = {
        id: 7,
        type: 'student',
        testRun: false,
        initializationState: 'FINISHED',
        initializationDate: '2026-11-30T09:00:00Z',
        individualDueDate: '2026-12-05T23:59:00Z',
        exercise: serverExercise,
        submissions: [
            {
                id: 41,
                submitted: true,
                submissionDate: '2026-12-01T10:00:00Z',
                text: 'First part. Second part.',
                language: 'ENGLISH',
                blocks: serverBlocks,
                results: [serverResult],
            },
        ],
    } satisfies TextParticipation;

    const parse = (req: TestRequest) => {
        const url = new URL(req.request.urlWithParams, 'http://localhost/');
        return { method: req.request.method, path: url.pathname, query: Object.fromEntries(url.searchParams) };
    };

    /** Every response parses its own JSON, so a change the client makes in place does not reach the next test. */
    const copy = <T>(json: T): T => JSON.parse(JSON.stringify(json));

    /** The body as it goes over the wire. */
    const wireBody = (req: TestRequest) => JSON.parse(typeof req.request.body === 'string' ? req.request.body : JSON.stringify(req.request.body));

    /** The fields of the request body the server reads into TextSubmissionRequestDTO. */
    const serverReadBody = (req: TestRequest) => {
        const body = wireBody(req);
        return { id: body.id, text: body.text, language: body.language, submitted: body.submitted };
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

    const submissionToSave = (): TextSubmission => {
        const submission = new TextSubmission();
        submission.id = 41;
        submission.text = 'First part. Second part.';
        submission.language = Language.ENGLISH;
        submission.submitted = true;
        submission.submissionDate = dayjs('2026-12-01T10:00:00Z');
        submission.isSynced = false;
        const result = new Result();
        result.id = 9;
        result.submission = submission;
        submission.results = [result];
        submission.latestResult = result;
        return submission;
    };

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), { provide: AccountService, useClass: MockAccountService }],
        });
        service = TestBed.inject(TextSubmissionService);
        editorService = TestBed.inject(TextEditorService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
    });

    it('should send the fields the server reads when it calls update', () => {
        let saved: unknown;
        service.update(submissionToSave(), 5).subscribe((response) => (saved = response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'PUT', path: '/api/text/exercises/5/text-submissions', query: {} });
        expect(serverReadBody(req)).toEqual({ id: 41, text: 'First part. Second part.', language: 'ENGLISH', submitted: true });
        req.flush(copy(fullSubmission));

        expect(show(saved)).toEqual(EXPECTED_FULL);
    });

    it('should keep an empty text apart from a missing id and language', () => {
        const submission = new TextSubmission();
        submission.text = '';
        service.update(submission, 5).subscribe();

        const req = httpMock.expectOne(() => true);
        expect(wireBody(req)).not.toHaveProperty('id');
        expect(wireBody(req)).not.toHaveProperty('language');
        expect(serverReadBody(req)).toEqual({ id: undefined, text: '', language: undefined, submitted: false });
        req.flush(copy(sparseSubmission));
    });

    it.each([
        ['owner', '/api/text/text-submissions/41'],
        ['staff-preview', '/api/text/text-submissions/41/for-staff'],
    ] as const)('should load a submission for the %s as the server sent it', (purpose, path) => {
        const loaded: unknown[] = [];
        service.getTextSubmission(41, purpose).subscribe((response) => loaded.push(response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path, query: {} });
        req.flush(copy(fullSubmission));
        service.getTextSubmission(42, purpose).subscribe((response) => loaded.push(response));
        httpMock.expectOne(() => true).flush(copy(sparseSubmission));

        expect(loaded.map((submission) => show(submission))).toEqual([fullSubmission, sparseSubmission]);
    });

    it.each([
        [{ submittedOnly: true, assessedByMe: true }, 2, { submittedOnly: 'true', assessedByMe: 'true', 'correction-round': '2' }],
        [{ assessedByMe: true }, 0, { assessedByMe: 'true' }],
        [{}, 0, {}],
    ])('should list the submissions of an exercise with the filter %o in round %s', (filter, correctionRound, query) => {
        let loaded: unknown;
        service.getSubmissions(5, filter, correctionRound).subscribe((response) => (loaded = response.body));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path: '/api/text/exercises/5/text-submissions', query });
        req.flush([copy(fullSubmission), copy(sparseSubmission)]);

        expect(show(loaded)).toEqual([EXPECTED_FULL, sparseSubmission]);
    });

    it.each([
        [0, {}],
        [1, { 'correction-round': '1' }],
    ])('should list the submissions the tutor assessed in round %s', (correctionRound, query) => {
        let loaded: unknown;
        service.getMyAssessedSubmissions(5, correctionRound).subscribe((response) => (loaded = response.body));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path: '/api/text/exercises/5/text-submissions/assessed-by-me', query });
        req.flush([copy(sparseSubmission)]);

        expect(show(loaded)).toEqual([sparseSubmission]);
    });

    it.each([
        [true, 1, 'POST', '/api/text/exercises/5/text-submission-without-assessment/lock', { 'correction-round': '1' }],
        [false, 0, 'GET', '/api/text/exercises/5/text-submission-without-assessment', {}],
        [undefined, 0, 'GET', '/api/text/exercises/5/text-submission-without-assessment', {}],
    ] as const)('should ask for a submission without assessment with lock %s in round %s', (lock, correctionRound, method, path, query) => {
        const { blocks: _blocks, results: _results, ...locked } = serverParticipation.submissions[0];
        let loaded: unknown = 'not loaded';
        service.getSubmissionWithoutAssessment(5, lock, correctionRound).subscribe((response) => (loaded = response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method, path, query });
        req.flush(copy({ ...locked, participation: serverParticipation } satisfies TextSubmissionWithoutAssessment));

        // The results and blocks come inside the participation and move to the submission; the dates stay as sent.
        // The answer carries no type; the TextSubmission instance brings its own, which the hand-written client left out.
        expect(show(loaded)).toEqual({
            ...locked,
            submissionExerciseType: 'text',
            participation: { ...serverParticipation, submissions: ['[Circular]'] },
            results: [linkedResult],
            blocks: serverBlocks,
            latestResult: linkedResult,
        });
    });

    it('should give undefined when no submission is left to assess', () => {
        let loaded: unknown = 'not loaded';
        service.getSubmissionWithoutAssessment(5, true).subscribe((response) => (loaded = response));

        httpMock.expectOne(() => true).flush(null);

        expect(loaded).toBeUndefined();
    });

    it.each([
        ['owner', undefined, '/api/text/participations/7/text-editor', {}],
        ['owner', 9, '/api/text/participations/7/text-editor', { resultId: '9' }],
        ['staff-preview', undefined, '/api/text/participations/7/text-editor/for-staff', {}],
        ['staff-preview', 9, '/api/text/participations/7/text-editor/for-staff', { resultId: '9' }],
    ] as const)('should load the text editor for the %s with result %s', (purpose, resultId, path, query) => {
        let loaded: unknown;
        editorService.get(7, resultId, purpose).subscribe((response) => (loaded = response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path, query });
        req.flush(copy(serverParticipation));

        // Only the exercise dates become dayjs; the participation, submission and result dates stay as sent.
        expect(show(loaded)).toEqual({
            ...serverParticipation,
            exercise: {
                ...serverExercise,
                releaseDate: 'dayjs(2026-11-29T08:00:00.000Z)',
                dueDate: 'dayjs(2026-12-04T23:59:00.000Z)',
                assessmentDueDate: 'dayjs(2026-12-10T23:59:00.000Z)',
                studentParticipations: [],
            },
        });
    });

    it('should propagate the error of a failed save', () => {
        let status: number | undefined;
        service.update(submissionToSave(), 5).subscribe({ error: (error) => (status = error.status) });

        httpMock.expectOne(() => true).flush(null, { status: 400, statusText: 'Bad Request' });

        expect(status).toBe(400);
    });
});
