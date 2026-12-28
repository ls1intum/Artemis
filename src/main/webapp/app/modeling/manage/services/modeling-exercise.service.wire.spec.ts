import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TranslateService } from '@ngx-translate/core';
import dayjs from 'dayjs/esm';
import { UMLDiagramType } from '@tumaet/apollon/model';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { Course } from 'app/course/shared/entities/course.model';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';
import { DifficultyLevel, ExerciseMode, IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { ModelingExerciseService } from 'app/modeling/manage/services/modeling-exercise.service';
import type { ModelingExerciseResponse } from 'app/openapi/model/modeling-exercise-response';

/**
 * Wire contract of the modeling exercise editor client (the ExerciseServicable of Modeling): the same call must send the
 * same request, and the server JSON of ModelingExerciseResponseDTO must give the exercise that the hand-written client
 * gave, with dates and categories converted. The server omits empty fields (NON_EMPTY).
 */
describe('ModelingExerciseService wire contract', () => {
    let service: ModelingExerciseService;
    let httpMock: HttpTestingController;

    const serverExercise = {
        id: 5,
        title: 'Class diagram',
        shortName: 'cd',
        type: 'modeling',
        exerciseType: 'modeling',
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
        problemStatement: 'Model a library',
        diagramType: 'ClassDiagram',
        exampleSolutionModel: '{"nodes":[]}',
        exampleSolutionExplanation: 'One class',
        gradingInstructions: 'Be fair',
        categories: ['{"category":"uml","color":"#6ae8ac"}'],
        channelName: 'exercise-cd',
        allowComplaintsForAutomaticAssessments: false,
        courseId: 2,
        course: { id: 2, title: 'Software Engineering' },
        teamAssignmentConfig: { minTeamSize: 1, maxTeamSize: 3 },
        gradingCriteria: [
            {
                id: 8,
                title: 'Classes',
                structuredGradingInstructions: [{ id: 6, credits: 2, gradingScale: 'good', instructionDescription: 'Class', feedback: 'Good', usageCount: 0 }],
            },
        ],
        competencyLinks: [{ competency: { id: 11, title: 'UML' }, weight: 1 }],
        plagiarismDetectionConfig: { continuousPlagiarismControlEnabled: false, similarityThreshold: 90, minimumScore: 0, minimumSize: 50 },
        gradingInstructionFeedbackUsed: false,
        exampleSubmissions: [{ id: 30, usedForTutorial: false, submission: { id: 31, model: '{}', submitted: true } }],
        teamMode: false,
    } satisfies ModelingExerciseResponse;

    /** An exam exercise without the optional flags and points: the client must not fill in values the server left out. */
    const sparseServerExercise = {
        id: 6,
        title: 'Exam diagram',
        type: 'modeling',
        exerciseType: 'modeling',
        maxPoints: 5,
        diagramType: 'ActivityDiagram',
        secondCorrectionEnabled: false,
        allowComplaintsForAutomaticAssessments: false,
        gradingInstructionFeedbackUsed: false,
        exerciseGroupId: 40,
        examId: 41,
        exerciseGroup: { id: 40, title: 'Group', isMandatory: true, exam: { id: 41, title: 'Final', examMode: 'REAL', course: { id: 2, title: 'Software Engineering' } } },
    } satisfies ModelingExerciseResponse;

    /** The body the editor sends: dates as ISO strings, categories as JSON strings, the course as its id. */
    const EXPECTED_SENT_EXERCISE = {
        id: 5,
        title: 'Class diagram',
        channelName: 'exercise-cd',
        shortName: 'cd',
        problemStatement: 'Model a library',
        categories: ['{"color":"#6ae8ac","category":"uml"}'],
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
        diagramType: 'ClassDiagram',
        exampleSolutionModel: '{"nodes":[]}',
        exampleSolutionExplanation: 'One class',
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
     * The generated client hands the answer to a ModelingExercise instance. Its two client-only fields whose types declare
     * them always present keep their defaults; the hand-written client left them out.
     */
    const CLIENT_ONLY_DEFAULTS = { numberOfAssessmentsOfCorrectionRounds: [{ inTime: 0, late: 0 }], studentAssignedTeamIdComputed: false };

    /** Dates become dayjs, categories become objects, and the client adds an empty participation list. */
    const EXPECTED_EXERCISE = {
        id: 5,
        title: 'Class diagram',
        shortName: 'cd',
        type: 'modeling',
        exerciseType: 'modeling',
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
        problemStatement: 'Model a library',
        diagramType: 'ClassDiagram',
        exampleSolutionModel: '{"nodes":[]}',
        exampleSolutionExplanation: 'One class',
        gradingInstructions: 'Be fair',
        categories: [
            {
                color: '#6ae8ac',
                category: 'uml',
            },
        ],
        channelName: 'exercise-cd',
        allowComplaintsForAutomaticAssessments: false,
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
                title: 'Classes',
                structuredGradingInstructions: [
                    {
                        id: 6,
                        credits: 2,
                        gradingScale: 'good',
                        instructionDescription: 'Class',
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
                    title: 'UML',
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
                    model: '{}',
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
        title: 'Exam diagram',
        type: 'modeling',
        exerciseType: 'modeling',
        maxPoints: 5,
        diagramType: 'ActivityDiagram',
        secondCorrectionEnabled: false,
        allowComplaintsForAutomaticAssessments: false,
        gradingInstructionFeedbackUsed: false,
        exerciseGroupId: 40,
        examId: 41,
        exerciseGroup: {
            id: 40,
            title: 'Group',
            isMandatory: true,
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

    const exerciseToSave = (): ModelingExercise => {
        const course = new Course();
        course.id = 2;
        const exercise = new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined);
        exercise.id = 5;
        exercise.title = 'Class diagram';
        exercise.shortName = 'cd';
        exercise.channelName = 'exercise-cd';
        exercise.problemStatement = 'Model a library';
        exercise.categories = [new ExerciseCategory('uml', '#6ae8ac')];
        exercise.difficulty = DifficultyLevel.MEDIUM;
        exercise.maxPoints = 10;
        exercise.bonusPoints = 2;
        exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
        exercise.releaseDate = dayjs('2026-11-29T08:00:00Z');
        exercise.dueDate = dayjs('2026-12-04T23:59:00Z');
        exercise.assessmentDueDate = dayjs('2026-12-10T23:59:00Z');
        exercise.exampleSolutionModel = '{"nodes":[]}';
        exercise.exampleSolutionExplanation = 'One class';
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
        service = TestBed.inject(ModelingExerciseService);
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
        expect(parse(req)).toEqual({ method: 'POST', path: '/api/modeling/modeling-exercises', query: {} });
        // The server rejects a create that carries an id.
        const { id: _id, ...sentWithoutId } = EXPECTED_SENT_EXERCISE;
        expect(wireBody(req)).not.toHaveProperty('id');
        expect(wireBody(req)).toEqual(sentWithoutId);
        req.flush(serverExercise);

        expect(show(saved)).toEqual(EXPECTED_EXERCISE);
    });

    it.each([
        ['update', 'PUT', '/api/modeling/modeling-exercises', {}],
        ['reevaluateAndUpdate', 'PUT', '/api/modeling/modeling-exercises/5/re-evaluate', {}],
        ['import', 'POST', '/api/modeling/modeling-exercises/import', { sourceExerciseId: '5' }],
    ] as const)('should send the exercise when it calls %s', (method, httpMethod, path, query) => {
        let saved: unknown;
        service[method](exerciseToSave()).subscribe((response) => (saved = response.body));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: httpMethod, path, query });
        expect(wireBody(req)).toEqual(EXPECTED_SENT_EXERCISE);
        req.flush(serverExercise);

        expect(show(saved)).toEqual(EXPECTED_EXERCISE);
    });

    it('should send the notification text of an update', () => {
        service.update(exerciseToSave(), { notificationText: 'Fixed a typo' }).subscribe();

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'PUT', path: '/api/modeling/modeling-exercises', query: { notificationText: 'Fixed a typo' } });
        req.flush(serverExercise);
    });

    it.each([
        [{ deleteFeedback: true }, { deleteFeedback: 'true' }],
        [{ deleteFeedback: false }, { deleteFeedback: 'false' }],
        [{}, {}],
    ])('should send the feedback choice %o of a re-evaluation', (options, query) => {
        service.reevaluateAndUpdate(exerciseToSave(), options).subscribe();

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'PUT', path: '/api/modeling/modeling-exercises/5/re-evaluate', query });
        req.flush(serverExercise);
    });

    it.each([
        [5, () => serverExercise, () => EXPECTED_EXERCISE],
        [6, () => sparseServerExercise, () => EXPECTED_SPARSE_EXERCISE],
    ])('should load exercise %s as the server sent it', (exerciseId, response, expected) => {
        let loaded: unknown;
        service.find(exerciseId).subscribe((response) => (loaded = response.body));

        const req = httpMock.expectOne(() => true);
        expect(parse(req)).toEqual({ method: 'GET', path: `/api/modeling/modeling-exercises/${exerciseId}`, query: {} });
        req.flush(response());

        expect(show(loaded)).toEqual(expected());
    });

    it('should propagate the error of a failed save', () => {
        let status: number | undefined;
        service.update(exerciseToSave()).subscribe({ error: (error) => (status = error.status) });

        httpMock.expectOne(() => true).flush(null, { status: 400, statusText: 'Bad Request' });

        expect(status).toBe(400);
    });
});
