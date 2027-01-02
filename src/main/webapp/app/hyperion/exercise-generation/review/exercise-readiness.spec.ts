import { TestBed } from '@angular/core/testing';
import { firstValueFrom, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AccountService } from 'app/core/auth/account.service';
import { ExerciseReviewApi } from 'app/openapi/api/exercise-review-api';
import { Visibility } from 'app/programming/shared/entities/programming-exercise-test-case.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ExerciseReviewCountsService } from './exercise-review-counts.service';
import { SavedExercise, compareExercises, readiness, reviewGoals, studentView } from './exercise-readiness';

describe('Saved exercise readiness', () => {
    let source: SavedExercise;
    beforeEach(() => {
        source = {
            exercise: Object.assign(new ProgrammingExercise(undefined, undefined), {
                problemStatement: '[task][Calculate postage](<testid>1</testid>,ungraded,secret)\nUse the parcel weight in grams.',
                maxPoints: 10,
            }),
            tests: [
                { id: 1, active: true, testName: 'parcel', weight: 2, visibility: Visibility.Always },
                { id: 2, active: true, testName: 'ungraded', weight: 0, visibility: Visibility.Always },
                { id: 3, active: true, testName: 'secret', weight: 1, visibility: Visibility.Never },
            ],
            template: new Map([['Task.java', '// TODO implement postage']]),
            solution: new Map([['Task.java', 'return grams * 2;']]),
            solutionResult: { testCaseCount: 3, passedTestCaseCount: 3 },
            templateResult: { testCaseCount: 3, passedTestCaseCount: 0 },
            threads: [],
        };
    });

    it('distinguishes weighted tests from currently visible teaching evidence without changing the saved statement', () => {
        source.tests[2].visibility = Visibility.AfterDueDate;
        const saved = readiness(source);
        expect(saved.attention).toBe(0);
        expect(saved.metrics).toMatchObject({ weighted: 2, visible: 1, weight: 3, tasks: 1, todos: 1 });
        expect(source.exercise.problemStatement).toContain('<testid>');
        const result = reviewGoals('Calculate postage\nCalculate postage\nSort elements', saved.material);
        expect(result.goals).toHaveLength(2);
        expect(result.goals[0].tasks).toMatchObject([{ tests: ['parcel'], work: { action: 'complete', path: 'Task.java' } }]);
        expect(result.goals[1].tasks).toEqual([]);
        expect(result.evidence?.findings).toContainEqual({ check: 'noTask', evidence: 'Sort elements' });
    });

    it('does not count invisible tests toward points or readiness even when both builds look correct', () => {
        source.tests[0].visibility = Visibility.Never;
        source.tests[2].bonusPoints = 2;
        const saved = readiness(source);
        expect(saved.metrics).toMatchObject({ weighted: 0, visible: 0, weight: 0, testBonuses: 0 });
        expect(saved.tasks[0]).toMatchObject({ tests: 0, weight: 0 });
        expect(saved.checks).toMatchObject({ solution: true, starter: true, tests: false, bindings: false });
    });

    it('recomputes evidence when an instructor disables tests or edits the saved tasks and starter', () => {
        source.tests[0].active = false;
        source.exercise.problemStatement += '\n~~~\n[task][Sample only](secret)\n~~~\n[task][Design parcel pricing](missing)';
        source.template?.set('Task.java', '// TODO return grams * 2;');
        const saved = readiness(source);
        expect(saved.tasks).toHaveLength(2);
        expect(saved.tasks[1].unknown).toEqual(['missing']);
        expect(saved.checks.bindings).toBe(false);
        const evidence = reviewGoals('Explain parcel pricing', saved.material).evidence;
        expect(evidence?.assessedCount).toBe(0);
        expect(evidence?.findings).toContainEqual({ check: 'solutionHint', evidence: 'Task.java:1' });
        expect(evidence?.findings.some((finding) => finding.check === 'reasoning')).toBe(true);
    });

    it('keeps absent builds, invisible repository content, missing weights and open threads actionable', () => {
        source.solutionResult = undefined;
        source.templateResult = { testCaseCount: 0, passedTestCaseCount: 0 };
        source.solution = undefined;
        source.tests = [];
        source.threads = [false, true].map((resolved, id) => ({ id, exerciseId: 1, targetType: 'PROBLEM_STATEMENT', initialLineNumber: 1, outdated: false, resolved }));
        const saved = readiness(source);
        expect(saved.attention).toBe(6);
        expect(saved.threads).toHaveLength(1);
        expect(saved.initial.known).toBe(false);
        expect(saved.reference.known).toBe(false);
        expect(saved.checks.files).toBe(false);
        expect(saved.checks.tests).toBe(false);
        source.threads[0].resolved = true;
        source.templateResult = { testCaseCount: 3, passedTestCaseCount: 1 };
        source.solutionResult = { testCaseCount: 3, passedTestCaseCount: 2 };
        expect(readiness(source).checks).toMatchObject({ comments: true, starter: false, solution: false });
    });

    it('compares dimensions independently, including per-task weight and unavailable files', () => {
        const before = readiness(source);
        source.tests[0].weight = 1;
        source.exercise.maxPoints = 20;
        source.template = undefined;
        const changes = compareExercises(before.metrics, readiness(source).metrics).filter((row) => row.different);
        expect(changes.map((row) => row.name)).toEqual(['points', 'weight', 'distribution', 'starterFiles', 'todos']);
    });

    it('limits the walkthrough to a bounded learner view without grading references, build scripts or instructor comments', () => {
        const files = new Map([
            ['build.gradle', 'private'],
            ['src/Task.java', '// TODO'],
        ]);
        expect(studentView('[task][Compute](hidden(a,b),secret)\n<!-- private -->', files)).toBe('Compute\n\n\nsrc/Task.java\n// TODO');
        expect(studentView('x'.repeat(8001), files)).toHaveLength(8000);
    });
});

describe('Saved review counts', () => {
    it('shares one request per course, retains resolved zeros and drops stale data on a failed course change', async () => {
        const account = { isAtLeastEditorInCourseWithId: vi.fn().mockReturnValue(true) };
        const api = {
            getProgrammingReviewSummaries: vi
                .fn()
                .mockReturnValueOnce(
                    of([
                        { exerciseId: 1, openThreads: 2 },
                        { exerciseId: 2, openThreads: 0 },
                    ]),
                )
                .mockReturnValueOnce(throwError(() => new Error())),
        };
        TestBed.configureTestingModule({ providers: [ExerciseReviewCountsService, { provide: AccountService, useValue: account }, { provide: ExerciseReviewApi, useValue: api }] });
        const service = TestBed.inject(ExerciseReviewCountsService);
        const [one, two] = await Promise.all([firstValueFrom(service.forCourse(7)), firstValueFrom(service.forCourse(7))]);
        expect(one.get(1)).toBe(2);
        expect(two.get(2)).toBe(0);
        expect(api.getProgrammingReviewSummaries).toHaveBeenCalledOnce();
        expect((await firstValueFrom(service.forCourse(9))).size).toBe(0);
        account.isAtLeastEditorInCourseWithId.mockReturnValue(false);
        expect((await firstValueFrom(service.forCourse(7))).size).toBe(0);
        expect(api.getProgrammingReviewSummaries).toHaveBeenCalledTimes(2);
    });
});
