import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TranslateService } from '@ngx-translate/core';
import dayjs from 'dayjs/esm';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { Course } from 'app/course/shared/entities/course.model';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';
import { DifficultyLevel, ExerciseMode, IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TeamAssignmentConfig } from 'app/exercise/shared/entities/team/team-assignment-config.model';
import { CompetencyExerciseLink } from 'app/atlas/shared/entities/competency.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { PlagiarismOptions } from 'app/plagiarism/shared/entities/PlagiarismOptions';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { TextExerciseService } from 'app/text/manage/text-exercise/service/text-exercise.service';
import type { PlagiarismResult as PlagiarismResultResponse } from 'app/openapi/model/plagiarism-result';
import type { TextExerciseResponse } from 'app/openapi/model/text-exercise-response';

/**
 * Wire contract of the text exercise editor client (the ExerciseServicable of Text): the same call must send the
 * same request, and the server JSON of TextExerciseResponseDTO must give the exercise that the hand-written client
 * gave, with dates and categories converted. The server omits empty fields (NON_EMPTY).
 */
describe('TextExerciseService wire contract', () => {
    let service: TextExerciseService;
    let httpMock: HttpTestingController;

    const serverExercise = {
        id: 5,
        title: 'Essay',
        shortName: 'es',
        type: 'text',
        exerciseType: 'text',
        difficulty: 'MEDIUM',
        mode: 'INDIVIDUAL',
        maxPoints: 10,
        bonusPoints: 2,
        includedInOverallScore: 'INCLUDED_COMPLETELY',
        releaseDate: '2026-11-29T08:00:00Z',
        startDate: '2026-11-29T09:00:00Z',
        dueDate: '2026-12-04T23:59:00Z',
        assessmentDueDate: '2026-12-10T23:59:00Z',
        exampleSolutionPublicationDate: '2026-12-11T08:00:00Z',
        assessmentType: 'SEMI_AUTOMATIC',
        secondCorrectionEnabled: false,
        presentationScoreEnabled: true,
        problemStatement: 'Describe a library',
        exampleSolution: 'Once upon a time',
        gradingInstructions: 'Be fair',
        categories: ['{"category":"writing","color":"#6ae8ac"}'],
        channelName: 'exercise-es',
        allowComplaintsForAutomaticAssessments: false,
        allowFeedbackRequests: false,
        courseId: 2,
        course: { id: 2, title: 'Software Engineering' },
        teamAssignmentConfig: { minTeamSize: 1, maxTeamSize: 3 },
        gradingCriteria: [
            {
                id: 8,
                title: 'Structure',
                structuredGradingInstructions: [{ id: 6, credits: 2, gradingScale: 'good', instructionDescription: 'Paragraphs', feedback: 'Good', usageCount: 0 }],
            },
        ],
        competencyLinks: [{ competency: { id: 11, title: 'Writing' }, weight: 1 }],
        plagiarismDetectionConfig: { continuousPlagiarismControlEnabled: false, similarityThreshold: 90, minimumScore: 0, minimumSize: 50 },
        gradingInstructionFeedbackUsed: false,
        exampleSubmissions: [{ id: 30, usedForTutorial: false, submission: { id: 31, submissionExerciseType: 'text', text: 'Example', submitted: true } }],
        teamMode: false,
    } satisfies TextExerciseResponse;

    /** An exam exercise without the optional flags and points: the client must not fill in values the server left out. */
    const sparseServerExercise = {
        id: 6,
        title: 'Exam essay',
        type: 'text',
        exerciseType: 'text',
        maxPoints: 5,
        secondCorrectionEnabled: false,
        allowComplaintsForAutomaticAssessments: false,
        allowFeedbackRequests: false,
        gradingInstructionFeedbackUsed: false,
        exerciseGroupId: 40,
        examId: 41,
        exerciseGroup: { id: 40, exam: { id: 41, title: 'Final', examMode: 'REAL', course: { id: 2, title: 'Software Engineering' } } },
    } satisfies TextExerciseResponse;

    /** The body the editor sends: dates as ISO strings, categories as JSON strings, the course as its id. */
    const EXPECTED_SENT_EXERCISE = {
        id: 5,
        title: 'Essay',
        channelName: 'exercise-es',
        shortName: 'es',
        problemStatement: 'Describe a library',
        categories: ['{"color":"#6ae8ac","category":"writing"}'],
        difficulty: 'MEDIUM',
        maxPoints: 10,
        bonusPoints: 2,
        includedInOverallScore: 'INCLUDED_COMPLETELY',
        allowComplaintsForAutomaticAssessments: false,
        presentationScoreEnabled: false,
        secondCorrectionEnabled: false,
        releaseDate: '2026-11-29T08:00:00.000Z',
        dueDate: '2026-12-04T23:59:00.000Z',
        assessmentDueDate: '2026-12-10T23:59:00.000Z',
        exampleSolution: 'Once upon a time',
        courseId: 2,
        mode: 'INDIVIDUAL',
        plagiarismDetectionConfig: {
            continuousPlagiarismControlEnabled: false,
            continuousPlagiarismControlPostDueDateChecksEnabled: false,
            continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: 7,
            similarityThreshold: 90,
            minimumSize: 50,
            minimumScore: 0,
        },
        gradingCriteria: [],
        gradingInstructions: 'Be fair',
        competencyLinks: [],
    };

    /**
     * The generated client hands the answer to a TextExercise instance. Its two client-only fields whose types declare
     * them always present keep their defaults; the hand-written client left them out.
     */
    const CLIENT_ONLY_DEFAULTS = { numberOfAssessmentsOfCorrectionRounds: [{ inTime: 0, late: 0 }], studentAssignedTeamIdComputed: false };

    /** Dates become dayjs, categories become objects, and the client adds an empty participation list. */
    const EXPECTED_EXERCISE = {
        id: 5,
        title: 'Essay',
        shortName: 'es',
        type: 'text',
        exerciseType: 'text',
        difficulty: 'MEDIUM',
        mode: 'INDIVIDUAL',
        maxPoints: 10,
        bonusPoints: 2,
        includedInOverallScore: 'INCLUDED_COMPLETELY',
        releaseDate: 'dayjs(2026-11-29T08:00:00.000Z)',
        startDate: 'dayjs(2026-11-29T09:00:00.000Z)',
        dueDate: 'dayjs(2026-12-04T23:59:00.000Z)',
        assessmentDueDate: 'dayjs(2026-12-10T23:59:00.000Z)',
        exampleSolutionPublicationDate: 'dayjs(2026-12-11T08:00:00.000Z)',
        assessmentType: 'SEMI_AUTOMATIC',
        secondCorrectionEnabled: false,
        presentationScoreEnabled: true,
        problemStatement: 'Describe a library',
        exampleSolution: 'Once upon a time',
        gradingInstructions: 'Be fair',
        categories: [
            {
                color: '#6ae8ac',
                category: 'writing',
            },
        ],
        channelName: 'exercise-es',
        allowComplaintsForAutomaticAssessments: false,
        allowFeedbackRequests: false,
        courseId: 2,
        course: {
            id: 2,
            title: 'Software Engineering',
        },
        teamAssignmentConfig: {
            minTeamSize: 1,
            maxTeamSize: 3,
        },
        gradingCriteria: [
            {
                id: 8,
                title: 'Structure',
                structuredGradingInstructions: [
                    {
                        id: 6,
                        credits: 2,
                        gradingScale: 'good',
                        instructionDescription: 'Paragraphs',
                        feedback: 'Good',
                        usageCount: 0,
                    },
                ],
            },
        ],
        competencyLinks: [
            {
                competency: {
                    id: 11,
                    title: 'Writing',
                },
                weight: 1,
            },
        ],
        plagiarismDetectionConfig: {
            continuousPlagiarismControlEnabled: false,
            similarityThreshold: 90,
            minimumScore: 0,
            minimumSize: 50,
        },
        gradingInstructionFeedbackUsed: false,
        exampleSubmissions: [
            {
                id: 30,
                usedForTutorial: false,
                submission: {
                    id: 31,
                    submissionExerciseType: 'text',
                    text: 'Example',
                    submitted: true,
                },
            },
        ],
        teamMode: false,
        studentParticipations: [],
        ...CLIENT_ONLY_DEFAULTS,
    };

    const EXPECTED_SPARSE_EXERCISE = {
        id: 6,
        title: 'Exam essay',
        type: 'text',
        exerciseType: 'text',
        maxPoints: 5,
        secondCorrectionEnabled: false,
        allowComplaintsForAutomaticAssessments: false,
        allowFeedbackRequests: false,
        gradingInstructionFeedbackUsed: false,
        exerciseGroupId: 40,
        examId: 41,
        exerciseGroup: {
            id: 40,
            exam: {
                id: 41,
                title: 'Final',
                examMode: 'REAL',
                course: {
                    id: 2,
                    title: 'Software Engineering',
                },
            },
        },
        studentParticipations: [],
        ...CLIENT_ONLY_DEFAULTS,
    };

    const parse = (req: TestRequest) => {
        const url = new URL(req.request.urlWithParams, 'http://localhost/');
        return { method: req.request.method, path: url.pathname, query: Object.fromEntries(url.searchParams) };
    };

    /** Every response parses its own JSON, so a change the client makes in place does not reach the next test. */
    const copy = <T>(json: T): T => JSON.parse(JSON.stringify(json));

    /** The body as it goes over the wire. */
    const wireBody = (req: TestRequest) => JSON.parse(JSON.stringify(req.request.body));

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

    const exerciseToSave = (): TextExercise => {
        const course = new Course();
        course.id = 2;
        const exercise = new TextExercise(course, undefined);
        exercise.id = 5;
        exercise.title = 'Essay';
        exercise.shortName = 'es';
        exercise.channelName = 'exercise-es';
        exercise.problemStatement = 'Describe a library';
        exercise.categories = [new ExerciseCategory('writing', '#6ae8ac')];
        exercise.difficulty = DifficultyLevel.MEDIUM;
        exercise.maxPoints = 10;
        exercise.bonusPoints = 2;
        exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
        exercise.releaseDate = dayjs('2026-11-29T08:00:00Z');
        exercise.dueDate = dayjs('2026-12-04T23:59:00Z');
        exercise.assessmentDueDate = dayjs('2026-12-10T23:59:00Z');
        exercise.exampleSolution = 'Once upon a time';
        exercise.mode = ExerciseMode.INDIVIDUAL;
        exercise.gradingInstructions = 'Be fair';
        exercise.gradingCriteria = [];
        return exercise;
    };

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: AccountService, useClass: MockAccountService },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });
        service = TestBed.inject(TextExerciseService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
    });

    it('should send a new exercise without an id when it calls create', () => {
        const exercise = exerciseToSave();
        exercise.id = undefined;
        let saved: unknown;
        service.create(exercise).subscribe((response) => (saved = response.body));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'POST', path: '/api/text/text-exercises', query: {} });
        // The server rejects a create that carries an id.
        const { id: _id, ...sentWithoutId } = EXPECTED_SENT_EXERCISE;
        expect(wireBody(req)).not.toHaveProperty('id');
        expect(wireBody(req)).toEqual(sentWithoutId);
        req.flush(copy(serverExercise));

        expect(show(saved)).toEqual(EXPECTED_EXERCISE);
    });

    it.each([
        ['update', 'PUT', '/api/text/text-exercises', {}],
        ['reevaluateAndUpdate', 'PUT', '/api/text/text-exercises/5/re-evaluate', {}],
        ['import', 'POST', '/api/text/text-exercises/import', { sourceExerciseId: '5' }],
    ] as const)('should send the exercise when it calls %s', (method, httpMethod, path, query) => {
        let saved: unknown;
        service[method](exerciseToSave()).subscribe((response) => (saved = response.body));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: httpMethod, path, query });
        expect(wireBody(req)).toEqual(EXPECTED_SENT_EXERCISE);
        req.flush(copy(serverExercise));

        expect(show(saved)).toEqual(EXPECTED_EXERCISE);
    });

    it('should send the rubric, the competencies, the team sizes and the plagiarism settings of an exam exercise with ids instead of entities', () => {
        // The server rejects a new exercise with an id and an exam exercise with dates.
        const exercise = exerciseToSave();
        exercise.id = undefined;
        exercise.releaseDate = undefined;
        exercise.dueDate = undefined;
        exercise.assessmentDueDate = undefined;
        const exerciseGroup = new ExerciseGroup();
        exerciseGroup.id = 40;
        exercise.course = undefined;
        exercise.exerciseGroup = exerciseGroup;
        exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_AS_BONUS;
        exercise.mode = ExerciseMode.TEAM;
        exercise.teamAssignmentConfig = hydrate(new TeamAssignmentConfig(), { id: 50, minTeamSize: 1, maxTeamSize: 3 });
        exercise.plagiarismDetectionConfig = {
            continuousPlagiarismControlEnabled: true,
            continuousPlagiarismControlPostDueDateChecksEnabled: false,
            continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: 14,
            similarityThreshold: 42,
            minimumScore: 7,
            minimumSize: 13,
        };
        exercise.gradingCriteria = [
            {
                id: 8,
                title: 'Structure',
                structuredGradingInstructions: [{ id: 6, credits: 2, gradingScale: 'good', instructionDescription: 'Paragraphs', feedback: 'Good', usageCount: 0 }],
            },
            { title: 'Language', structuredGradingInstructions: [] },
        ];
        exercise.competencyLinks = [hydrate(new CompetencyExerciseLink(undefined, undefined, 0.5), { competency: { id: 11, title: 'Writing' } })];
        service.create(exercise).subscribe();

        const req = httpMock.expectOne(() => true);
        const { id: _id, courseId: _courseId, releaseDate: _releaseDate, dueDate: _dueDate, assessmentDueDate: _assessmentDueDate, ...sentInCourse } = EXPECTED_SENT_EXERCISE;
        expect(wireBody(req)).toEqual({
            ...sentInCourse,
            exerciseGroupId: 40,
            includedInOverallScore: 'INCLUDED_AS_BONUS',
            bonusPoints: 0,
            mode: 'TEAM',
            teamAssignmentConfig: { minTeamSize: 1, maxTeamSize: 3 },
            plagiarismDetectionConfig: exercise.plagiarismDetectionConfig,
            gradingCriteria: exercise.gradingCriteria,
            competencyLinks: [{ competency: { id: 11 }, weight: 0.5 }],
        });
        req.flush(copy(sparseServerExercise));
    });

    it('should send the notification text of an update', () => {
        service.update(exerciseToSave(), { notificationText: 'Fixed a typo' }).subscribe();

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'PUT', path: '/api/text/text-exercises', query: { notificationText: 'Fixed a typo' } });
        req.flush(copy(serverExercise));
    });

    it.each([
        [{ deleteFeedback: true }, { deleteFeedback: 'true' }],
        [{ deleteFeedback: false }, { deleteFeedback: 'false' }],
        [{}, {}],
    ])('should send the feedback choice %o of a re-evaluation', (options, query) => {
        service.reevaluateAndUpdate(exerciseToSave(), options).subscribe();

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'PUT', path: '/api/text/text-exercises/5/re-evaluate', query });
        req.flush(copy(serverExercise));
    });

    it.each([
        ['find', '/api/text/text-exercises/5', serverExercise, EXPECTED_EXERCISE],
        ['find', '/api/text/text-exercises/5', sparseServerExercise, EXPECTED_SPARSE_EXERCISE],
        ['findForExam', '/api/text/text-exercises/5/for-exam', sparseServerExercise, EXPECTED_SPARSE_EXERCISE],
    ] as const)('should load an exercise as the server sent it when it calls %s', (method, path, response, expected) => {
        let loaded: unknown;
        service[method](5).subscribe((answer) => (loaded = answer.body));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path, query: { withPlagiarismDetectionConfig: 'false' } });
        req.flush(copy(response));
        expect(show(loaded)).toEqual(expected);

        service[method](5, true).subscribe();
        const withConfig = httpMock.expectOne(() => true);
        expect(parse(withConfig)).toEqual({ method: 'GET', path, query: { withPlagiarismDetectionConfig: 'true' } });
        withConfig.flush(copy(response));
    });

    // All three settings are numbers, so a swap compiles.
    it('should send every plagiarism setting under its own query parameter', () => {
        service.checkPlagiarism(5, new PlagiarismOptions(90, 10, 50)).subscribe();

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({
            method: 'POST',
            path: '/api/text/text-exercises/5/check-plagiarism',
            query: { similarityThreshold: '90', minimumScore: '10', minimumSize: '50' },
        });
        req.flush(null);
    });

    it('should load the latest plagiarism result as the server sent it', () => {
        const serverResult = {
            plagiarismResult: {
                id: 70,
                comparisons: [
                    {
                        id: 71,
                        similarity: 95.5,
                        status: 'CONFIRMED',
                        submissionA: {
                            id: 72,
                            submissionId: 41,
                            studentLogin: 'student1',
                            size: 120,
                            score: 80,
                            elements: [{ id: 74, file: 'a.txt', line: 1, column: 2, length: 3 }],
                        },
                        submissionB: { id: 73, submissionId: 42, studentLogin: 'student2', size: 110 },
                        matches: [{ startA: 0, startB: 2, length: 12 }],
                    },
                ],
                duration: 40,
                similarityDistribution: [0, 0, 0, 0, 0, 0, 0, 0, 0, 1],
                createdDate: '2026-12-02T08:00:00Z',
            },
            plagiarismResultStats: { numberOfDetectedSubmissions: 2, averageSimilarity: 95.5, maximalSimilarity: 95.5, createdBy: 'instructor1' },
        } satisfies PlagiarismResultResponse;
        let loaded: unknown;
        service.getLatestPlagiarismResult(5).subscribe((result) => (loaded = result));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path: '/api/text/text-exercises/5/plagiarism-result', query: {} });
        req.flush(copy(serverResult));

        expect(show(loaded)).toEqual(serverResult);
    });

    it('should answer when there is no plagiarism result yet', () => {
        const loaded: unknown[] = [];
        service.getLatestPlagiarismResult(5).subscribe((result) => loaded.push(result));

        httpMock.expectOne(() => true).flush(null);

        expect(loaded).toEqual([undefined]);
    });

    it('should propagate the error of a failed save', () => {
        let status: number | undefined;
        service.update(exerciseToSave()).subscribe({ error: (error) => (status = error.status) });

        httpMock.expectOne(() => true).flush(null, { status: 400, statusText: 'Bad Request' });

        expect(status).toBe(400);
    });
});
