import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import dayjs from 'dayjs/esm';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { Feedback, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { ComplaintResponse } from 'app/assessment/shared/entities/complaint-response.model';
import { Complaint, ComplaintType } from 'app/assessment/shared/entities/complaint.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { TextBlock, TextBlockType } from 'app/text/shared/entities/text-block.model';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { TextAssessmentService } from 'app/text/manage/assess/service/text-assessment.service';
import type { Feedback as FeedbackResponse } from 'app/openapi/model/feedback';
import type { Result as ResultResponse } from 'app/openapi/model/result';
import type { TextBlock as TextBlockResponse } from 'app/openapi/model/text-block';
import type { TextExampleResult } from 'app/openapi/model/text-example-result';
import type { TextParticipation } from 'app/openapi/model/text-participation';

/**
 * Wire contract of the text assessment client: the same call must send the same request, and the server JSON must give the
 * object that the hand-written client gave. The server omits empty fields (NON_EMPTY). It matches a text block with its
 * feedback by the block id and the feedback reference, so both have to survive load, edit and save unchanged.
 */
describe('TextAssessmentService wire contract', () => {
    let service: TextAssessmentService;
    let httpMock: HttpTestingController;

    const FIRST_BLOCK_ID = 'a'.repeat(40);
    const SECOND_BLOCK_ID = 'b'.repeat(40);

    const serverFeedbacks = [
        {
            id: 1,
            text: 'Title',
            detailText: 'Good start',
            hasLongFeedbackText: false,
            reference: FIRST_BLOCK_ID,
            credits: 2,
            positive: true,
            type: 'MANUAL',
            visibility: 'ALWAYS',
            severity: 'low',
        },
        { id: 2, detailText: 'General', hasLongFeedbackText: false, credits: -1, type: 'MANUAL_UNREFERENCED' },
    ] satisfies FeedbackResponse[];

    const serverResult = {
        id: 9,
        completionDate: '2026-12-02T08:00:00Z',
        successful: true,
        score: 80,
        rated: true,
        submission: {
            id: 41,
            submitted: true,
            type: 'MANUAL',
            submissionDate: '2026-12-01T10:00:00Z',
            participation: { id: 7, testRun: false, type: 'student', initializationState: 'FINISHED' },
        },
        participation: { id: 7, testRun: false, type: 'student', initializationState: 'FINISHED' },
        feedbacks: serverFeedbacks,
        assessmentType: 'MANUAL',
        correctionRound: 0,
        hasComplaint: false,
        assessor: { id: 4, login: 'tutor1', name: 'Tutor One' },
        assessmentNote: { id: 3, note: 'Check again' },
        exerciseId: 5,
    } satisfies ResultResponse;

    /** Every save answers with the dates of the result and its submission converted. */
    const EXPECTED_RESULT = {
        id: 9,
        completionDate: 'dayjs(2026-12-02T08:00:00.000Z)',
        successful: true,
        score: 80,
        rated: true,
        submission: {
            id: 41,
            submitted: true,
            type: 'MANUAL',
            submissionDate: 'dayjs(2026-12-01T10:00:00.000Z)',
            participation: { id: 7, testRun: false, type: 'student', initializationState: 'FINISHED' },
        },
        participation: { id: 7, testRun: false, type: 'student', initializationState: 'FINISHED' },
        feedbacks: serverFeedbacks,
        assessmentType: 'MANUAL',
        correctionRound: 0,
        hasComplaint: false,
        assessor: { id: 4, login: 'tutor1', name: 'Tutor One' },
        assessmentNote: { id: 3, note: 'Check again' },
        exerciseId: 5,
    };

    /** A draft result: no completion date, no successful flag, no feedback. */
    const sparseResult = { id: 10, score: 0, hasComplaint: false } satisfies ResultResponse;

    const serverBlocks = [
        { id: FIRST_BLOCK_ID, text: 'First part.', startIndex: 0, endIndex: 11, type: 'AUTOMATIC' },
        { id: SECOND_BLOCK_ID, text: 'Second part.', startIndex: 12, endIndex: 24, type: 'MANUAL' },
    ] satisfies TextBlockResponse[];

    const serverParticipation = {
        id: 7,
        type: 'student',
        testRun: false,
        initializationState: 'FINISHED',
        initializationDate: '2026-11-30T09:00:00Z',
        exercise: {
            id: 5,
            title: 'Essay',
            type: 'text',
            exerciseType: 'text',
            dueDate: '2026-12-04T23:59:00Z',
            maxPoints: 10,
            secondCorrectionEnabled: true,
            allowComplaintsForAutomaticAssessments: false,
            allowFeedbackRequests: false,
            gradingInstructionFeedbackUsed: false,
            course: { id: 2, title: 'Writing' },
        },
        submissions: [
            {
                id: 41,
                submitted: true,
                submissionDate: '2026-12-01T10:00:00Z',
                text: 'First part. Second part.',
                language: 'ENGLISH',
                blocks: serverBlocks,
                results: [{ id: 9, correctionRound: 0, assessmentType: 'MANUAL', hasComplaint: false, feedbacks: serverFeedbacks }],
            },
        ],
    } satisfies TextParticipation;

    const [firstRoundResult] = serverParticipation.submissions[0].results;

    /** The draft of the second correction round. It is the latest result, and the server leaves out its empty feedback list. */
    const secondRoundDraft = { id: 10, correctionRound: 1, assessmentType: 'MANUAL', hasComplaint: false } satisfies ResultResponse;

    /** The server answers like this for round 1. For round 0 or a result id it drops the other result, but the client must not rely on that. */
    const participationWithResults = (...results: ResultResponse[]) =>
        ({ ...serverParticipation, submissions: [{ ...serverParticipation.submissions[0], results }] }) satisfies TextParticipation;

    const parse = (req: TestRequest) => {
        const url = new URL(req.request.urlWithParams, 'http://localhost/');
        return { method: req.request.method, path: url.pathname, query: Object.fromEntries(url.searchParams) };
    };

    /** Every response parses its own JSON, so a change the client makes in place does not reach the next test. */
    const copy = <T>(json: T): T => JSON.parse(JSON.stringify(json));

    /** The body as it goes over the wire. */
    const wireBody = (req: TestRequest) => JSON.parse(typeof req.request.body === 'string' ? req.request.body : JSON.stringify(req.request.body));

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

    /** Feedback as the editor holds it: with a back link to its result, a grading instruction and client-only marks. */
    const editorFeedbacks = (): Feedback[] => {
        const result = new Result();
        result.id = 9;
        const referenced = new Feedback();
        referenced.id = 1;
        referenced.text = 'Title';
        referenced.detailText = 'Good start';
        referenced.hasLongFeedbackText = false;
        referenced.reference = FIRST_BLOCK_ID;
        referenced.credits = 2;
        referenced.positive = true;
        referenced.severity = 'low';
        referenced.type = FeedbackType.MANUAL;
        referenced.correctionStatus = 'CORRECT';
        // The client model does not declare the visibility, but feedback loaded from the server carries it.
        hydrate(referenced, { visibility: 'ALWAYS' });
        referenced.gradingInstruction = { id: 6, credits: 2, gradingScale: 'good', instructionDescription: 'Title present', feedback: 'Good', usageCount: 0 };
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
            text: 'Title',
            detailText: 'Good start',
            hasLongFeedbackText: false,
            reference: FIRST_BLOCK_ID,
            credits: 2,
            positive: true,
            type: 'MANUAL',
            visibility: 'ALWAYS',
            gradingInstruction: { id: 6, credits: 2, gradingScale: 'good', instructionDescription: 'Title present', feedback: 'Good', usageCount: 0 },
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

    /** A block the tutor selects in the editor. Its id is the hash of the submission id, the indices and the text. */
    const selectedBlock = (): TextBlock => {
        const block = new TextBlock();
        block.submissionId = 41;
        block.startIndex = 0;
        block.endIndex = 5;
        block.text = 'First';
        block.type = TextBlockType.MANUAL;
        return block;
    };

    const EXPECTED_SELECTED_BLOCK = { id: '86d412e6c91fa5b1a9a38de2f0fcfd74777f207a', text: 'First', startIndex: 0, endIndex: 5, type: 'MANUAL' };

    const complaintResponseToSend = (): ComplaintResponse => {
        const complaint = new Complaint();
        complaint.id = 12;
        complaint.accepted = true;
        complaint.complaintText = 'Too strict';
        complaint.complaintType = ComplaintType.COMPLAINT;
        const complaintResponse = new ComplaintResponse();
        complaintResponse.id = 13;
        complaintResponse.responseText = 'Agreed';
        complaintResponse.complaint = complaint;
        return complaintResponse;
    };

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), { provide: AccountService, useClass: MockAccountService }],
        });
        service = TestBed.inject(TextAssessmentService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
    });

    it.each([
        ['save', 'PUT', '/api/text/participations/7/results/9/text-assessment'],
        ['submit', 'POST', '/api/text/participations/7/results/9/submit-text-assessment'],
    ] as const)('should send feedback and text blocks when it calls %s', (method, httpMethod, path) => {
        let saved: unknown;
        service[method](7, 9, editorFeedbacks(), [selectedBlock()], 'Check again').subscribe((result) => (saved = result));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: httpMethod, path, query: {} });
        expect(wireBody(req).feedbacks.map(serverReadFeedback)).toEqual(EXPECTED_SENT_FEEDBACKS);
        expect(wireBody(req).textBlocks).toEqual([EXPECTED_SELECTED_BLOCK]);
        expect(wireBody(req).assessmentNote).toBe('Check again');
        req.flush(copy(serverResult));

        expect(show(saved)).toEqual(EXPECTED_RESULT);
    });

    it('should send empty lists as empty lists and leave out a missing note', () => {
        let saved: unknown;
        service.save(7, 9, [], []).subscribe((result) => (saved = result));

        const req = httpMock.expectOne(() => true);
        expect(wireBody(req)).toEqual({ feedbacks: [], textBlocks: [] });
        req.flush(copy(sparseResult));

        expect(show(saved)).toEqual(sparseResult);
    });

    it('should send the blocks and the feedback of a loaded assessment back as the server sent them', () => {
        let loaded: StudentParticipation | undefined;
        service.getFeedbackDataForExerciseSubmission(41).subscribe((participation) => (loaded = participation));
        httpMock.expectOne(() => true).flush(copy(serverParticipation));

        const submission: TextSubmission = loaded!.submissions![0];
        const refs = TextAssessmentService.matchBlocksWithFeedbacks(submission.blocks!, submission.results![0].feedbacks!);
        expect(refs.map((ref) => [ref.block?.id, ref.feedback?.id])).toEqual([
            [FIRST_BLOCK_ID, 1],
            [SECOND_BLOCK_ID, undefined],
        ]);
        refs[0].feedback!.detailText = 'Better start';
        const [, general] = submission.results![0].feedbacks!;
        service
            .save(
                7,
                9,
                [refs[0].feedback!, general],
                refs.map((ref) => ref.block!),
            )
            .subscribe();

        const req = httpMock.expectOne(() => true);
        expect(wireBody(req).feedbacks.map((feedback: Record<string, unknown>) => show(serverReadFeedback(feedback)))).toEqual([
            { ...serverFeedbacks[0], detailText: 'Better start' },
            serverFeedbacks[1],
        ]);
        expect(wireBody(req).textBlocks).toEqual(serverBlocks);
        req.flush(copy(serverResult));
    });

    it('should save an example assessment', () => {
        let saved: unknown;
        service.saveExampleAssessment(5, 77, editorFeedbacks(), [selectedBlock()]).subscribe((result) => (saved = result));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'PUT', path: '/api/text/exercises/5/example-submissions/77/example-text-assessment', query: {} });
        expect(wireBody(req).feedbacks.map(serverReadFeedback)).toEqual(EXPECTED_SENT_FEEDBACKS);
        expect(wireBody(req).textBlocks).toEqual([EXPECTED_SELECTED_BLOCK]);
        req.flush(copy(serverResult));

        expect(show(saved)).toEqual(EXPECTED_RESULT);
    });

    it('should send the loaded blocks and the complaint decision after a complaint', () => {
        let updated: unknown;
        const loadedBlocks: TextBlock[] = JSON.parse(JSON.stringify(serverBlocks));
        // The complaint service drops the back link to the result before it calls this method.
        const feedbacks = editorFeedbacks().map((feedback) => hydrate(new Feedback(), feedback, { result: undefined }));
        service.updateAssessmentAfterComplaint(feedbacks, loadedBlocks, complaintResponseToSend(), 41, 7, 'Check again').subscribe((result) => (updated = result));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'PUT', path: '/api/text/participations/7/submissions/41/text-assessment-after-complaint', query: {} });
        expect(wireBody(req).feedbacks.map(serverReadFeedback)).toEqual(EXPECTED_SENT_FEEDBACKS);
        expect(wireBody(req).textBlocks).toEqual(serverBlocks);
        expect(wireBody(req).assessmentNote).toBe('Check again');
        const sentResponse = wireBody(req).complaintResponse;
        expect({ id: sentResponse.id, responseText: sentResponse.responseText, complaint: { id: sentResponse.complaint.id, accepted: sentResponse.complaint.accepted } }).toEqual({
            id: 13,
            responseText: 'Agreed',
            complaint: { id: 12, accepted: true },
        });
        req.flush(copy(serverResult));

        expect(show(updated)).toEqual(EXPECTED_RESULT);
    });

    it('should send a block selected while answering a complaint', () => {
        service.updateAssessmentAfterComplaint([], [selectedBlock()], complaintResponseToSend(), 41, 7).subscribe();

        const req = httpMock.expectOne(() => true);
        // The hand-written client sent the private fields of the block here, so the server read neither its text nor its indices.
        expect(wireBody(req).textBlocks).toEqual([EXPECTED_SELECTED_BLOCK]);
        req.flush(copy(sparseResult));
    });

    it.each([
        {
            correctionRound: 0,
            resultId: undefined,
            query: { 'correction-round': '0' },
            askedId: 9,
            askedFeedbacks: serverFeedbacks,
            results: [
                { ...firstRoundResult, submission: '[Circular]' },
                { ...secondRoundDraft, submission: '[Circular]' },
            ],
        },
        {
            correctionRound: 1,
            resultId: undefined,
            query: { 'correction-round': '1' },
            askedId: 10,
            askedFeedbacks: [],
            results: [firstRoundResult, { ...secondRoundDraft, feedbacks: [], submission: '[Circular]' }],
        },
        {
            correctionRound: 0,
            resultId: 0,
            query: { 'correction-round': '0' },
            askedId: 9,
            askedFeedbacks: serverFeedbacks,
            results: [
                { ...firstRoundResult, submission: '[Circular]' },
                { ...secondRoundDraft, submission: '[Circular]' },
            ],
        },
    ])('should load the assessment of round $correctionRound with result $resultId', ({ correctionRound, resultId, query, askedId, askedFeedbacks, results }) => {
        let loaded: StudentParticipation | undefined;
        service.getFeedbackDataForExerciseSubmission(41, correctionRound, resultId).subscribe((participation) => (loaded = participation));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path: '/api/text/text-submissions/41/for-assessment', query });
        req.flush(copy(participationWithResults(firstRoundResult, secondRoundDraft)));

        const submission: TextSubmission = loaded!.submissions![0];
        expect(submission.participation).toBe(loaded);
        const asked = submission.results!.find((result) => result.id === askedId)!;
        expect(asked.feedbacks).toEqual(askedFeedbacks);
        expect(asked.submission).toBe(submission);
        // The latest result is always linked to the submission; another one only when the caller asked for it.
        expect(submission.latestResult).toBe(submission.results![1]);
        expect(show(loaded)).toEqual({
            ...serverParticipation,
            submissions: [{ ...serverParticipation.submissions[0], participation: '[Circular]', results, latestResult: results[1] }],
        });
    });

    it('should load the assessment with the asked result id when another result is the latest', () => {
        const { feedbacks: _feedbacks, ...firstRoundWithoutFeedback } = firstRoundResult;
        let loaded: StudentParticipation | undefined;
        // The round belongs to the other result, so a lookup by round finds the wrong one.
        service.getFeedbackDataForExerciseSubmission(41, 1, 9).subscribe((participation) => (loaded = participation));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path: '/api/text/text-submissions/41/for-assessment', query: { resultId: '9' } });
        req.flush(copy(participationWithResults(firstRoundWithoutFeedback, secondRoundDraft)));

        const submission: TextSubmission = loaded!.submissions![0];
        const [asked, latest] = submission.results!;
        expect(asked.feedbacks).toEqual([]);
        expect(asked.submission).toBe(submission);
        expect(latest.feedbacks).toBeUndefined();
        expect(submission.latestResult).toBe(latest);
    });

    it.each([
        ['training', '/api/text/exercises/5/submissions/41/example-result'],
        ['instructor', '/api/text/exercises/5/submissions/41/example-result/for-instructor'],
    ] as const)('should load the example result for %s', (purpose, path) => {
        const serverExample = {
            id: 9,
            feedbacks: serverFeedbacks,
            submission: { id: 41, text: 'First part. Second part.', language: 'ENGLISH', blocks: serverBlocks },
        } satisfies TextExampleResult;
        let loaded: unknown;
        service.getExampleResult(5, 41, purpose).subscribe((response) => (loaded = response));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path, query: {} });
        req.flush(copy(serverExample));

        expect(show(loaded)).toEqual(serverExample);
    });

    it('should give undefined while an example has no assessment', () => {
        let loaded: unknown = 'not loaded';
        service.getExampleResult(5, 41).subscribe((result) => (loaded = result));

        httpMock.expectOne(() => true).flush(null);

        expect(loaded).toBeUndefined();
    });

    it.each([
        [undefined, {}],
        [9, { resultId: '9' }],
    ])('should cancel an assessment with result %s', (resultId, query) => {
        let done = false;
        service.cancelAssessment(7, 41, resultId).subscribe(() => (done = true));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'POST', path: '/api/text/participations/7/submissions/41/cancel-assessment', query });
        expect(req.request.body ?? null).toBeNull();
        req.flush(null);

        expect(done).toBe(true);
    });

    it.each([
        ['an assessment', () => service.deleteAssessment(7, 41, 9), '/api/text/participations/7/text-submissions/41/results/9'],
        ['an example assessment', () => service.deleteExampleAssessment(5, 77), '/api/text/exercises/5/example-submissions/77/example-text-assessment/feedback'],
    ])('should delete %s', (_name, call, path) => {
        let done = false;
        call().subscribe(() => (done = true));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'DELETE', path, query: {} });
        req.flush(null);

        expect(done).toBe(true);
    });

    it('should propagate the error of a failed submit', () => {
        let status: number | undefined;
        service.submit(7, 9, [], []).subscribe({ error: (error) => (status = error.status) });

        httpMock.expectOne(() => true).flush(null, { status: 400, statusText: 'Bad Request' });

        expect(status).toBe(400);
    });
});
