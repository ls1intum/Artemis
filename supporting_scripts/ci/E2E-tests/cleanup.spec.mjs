import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { runInNewContext } from 'node:vm';
import ts from 'typescript';
import { describe, expect, it, vi } from 'vitest';

const root = new URL('../../../src/test/playwright/', import.meta.url);

// The helpers poll and retry with pauses and deadlines. The tests do not wait for them: a pause only moves the clock that the helpers read.
let now = 0;
class HelperDate extends Date {
    static now() {
        return now;
    }
}

function loadTypeScript(path, imports = {}) {
    const file = new URL(path, root);
    const require = createRequire(file);
    const module = { exports: {} };
    const compiled = ts.transpileModule(readFileSync(file, 'utf8'), {
        compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022, esModuleInterop: true },
    }).outputText;
    runInNewContext(compiled, {
        module,
        exports: module.exports,
        AggregateError,
        console,
        process: { env: {} },
        Date: HelperDate,
        setTimeout: (callback, pause = 0) => {
            now += pause;
            return setImmediate(callback);
        },
        require: (name) => {
            if (Object.hasOwn(imports, name)) return imports[name];
            if (name.endsWith('.json') || name === 'dayjs') return require(name);
            throw new Error(`Unexpected import in ${path}: ${name}`);
        },
    });
    return module.exports;
}

const constants = loadTypeScript('support/constants.ts');
const { ExerciseType } = constants;
// The real helpers that delete and follow the deletion in the background are used, only the requests are faked.
const deletion = loadTypeScript('support/deletion.ts', { './constants': constants, './timeouts': loadTypeScript('support/timeouts.ts') });
const { Cleanup } = loadTypeScript('support/cleanup.ts', { './constants': constants, './deletion': deletion });

const answer = (status, body) => ({ ok: () => status >= 200 && status < 300, status: () => status, text: async () => 'reason', json: async () => body });

/** A cleanup whose server accepts every deletion, unless a status or an error is given for the URL, and has finished it when it is asked. */
function createCleanup({ deletions = {}, progress = {} } = {}) {
    const attempted = [];
    const request = {
        // The status endpoint answers 404 once the entity is gone, which ends the wait for the background deletion.
        get: async (url) => progress[url] ?? answer(404),
        delete: async (url) => {
            attempted.push(url);
            const outcome = deletions[url] ?? 202;
            if (outcome instanceof Error) throw outcome;
            return answer(outcome);
        },
        dispose: vi.fn(),
    };
    const login = vi.fn(async () => request);
    return { cleanup: new Cleanup(login, () => 'e2e/Some.spec.ts'), attempted, login, request };
}

function loadCourseExerciseHooks() {
    const hooks = {};
    const test = () => {};
    test.describe = (...args) => args.at(-1)();
    test.beforeEach = (...args) => (hooks.setup = args.at(-1));
    test.afterEach = (...args) => (hooks.cleanup = args.at(-1));
    loadTypeScript('e2e/course/CourseExercise.spec.ts', {
        '../../support/fixtures': { test },
        '../../support/users': { admin: { username: 'fixture-admin' } },
        '../../support/seedData': { SEED_COURSES: { general: { id: 42 } } },
        '../../support/constants': constants,
        '@playwright/test': { expect },
    });
    return hooks;
}

/** Creates the exercises with the ids 1 (text) and 2 to 4 (quiz), and optionally fails at one of them. */
function createSetup(failCreate) {
    let count = 0;
    const create = async () => {
        if (++count === failCreate) throw new Error('creation failed');
        return { id: count };
    };
    return { login: async () => {}, exerciseAPIRequests: { createTextExercise: create, createQuizExercise: create } };
}

const failingLogin = { ...createSetup(), login: async () => Promise.reject(new Error('login failed')) };
const text = (id) => `api/text/text-exercises/${id}`;
const quiz = (id) => `api/quiz/quiz-exercises/${id}`;

describe('cleanup of the course exercise spec', () => {
    it.each([
        [1, []],
        [2, [text(1)]],
        [3, [quiz(2), text(1)]],
        [4, [quiz(2), quiz(3), text(1)]],
        [undefined, [quiz(2), quiz(3), quiz(4), text(1)]],
    ])('deletes only the exercises that exist when creation %s fails', async (failCreate, expected) => {
        const hooks = loadCourseExerciseHooks();
        const { cleanup, attempted } = createCleanup();
        const setup = hooks.setup(createSetup(failCreate));
        if (failCreate) await expect(setup).rejects.toThrow('creation failed');
        else await setup;
        hooks.cleanup({ cleanup });
        await cleanup.finish();
        expect(attempted).toEqual(expected);
    });

    it('does not delete the exercises of the previous attempt again after the next login fails', async () => {
        const hooks = loadCourseExerciseHooks();
        await hooks.setup(createSetup());
        await expect(hooks.setup(failingLogin)).rejects.toThrow('login failed');
        const { cleanup, attempted, login } = createCleanup();
        hooks.cleanup({ cleanup });
        await cleanup.finish();
        expect(attempted).toEqual([]);
        expect(login).not.toHaveBeenCalled();
    });
});

describe('background cleanup', () => {
    it('deletes everything with one login and ends the session', async () => {
        const { cleanup, attempted, login, request } = createCleanup();
        cleanup.deleteExam({ id: 2, course: { id: 1 } });
        cleanup.deleteExercise(ExerciseType.TEXT, 3);
        await cleanup.finish();
        expect(attempted).toEqual(['api/exam/courses/1/exams/2', text(3)]);
        expect(login).toHaveBeenCalledOnce();
        expect(request.dispose).toHaveBeenCalledOnce();
    });

    it('does nothing when the setup failed before the data existed', async () => {
        const { cleanup, attempted, login } = createCleanup();
        cleanup.deleteCourse(undefined);
        cleanup.deleteExam(undefined);
        cleanup.deleteExercise(ExerciseType.PROGRAMMING, undefined);
        await cleanup.finish();
        expect(attempted).toEqual([]);
        expect(login).not.toHaveBeenCalled();
    });

    it('attempts every deletion and reports all failures together', async () => {
        const transportError = new Error('connection closed');
        const { cleanup, attempted } = createCleanup({ deletions: { [quiz(2)]: 403, [quiz(3)]: transportError, [text(1)]: 500 } });
        [2, 3, 4].forEach((id) => cleanup.deleteExercise(ExerciseType.QUIZ, id));
        cleanup.deleteExercise(ExerciseType.TEXT, 1);
        const error = await cleanup.finish().catch((reason) => reason);
        expect(attempted).toEqual([quiz(2), quiz(3), quiz(4), text(1)]);
        expect(error).toBeInstanceOf(AggregateError);
        expect(error.errors).toHaveLength(3);
        expect(error.errors[1].cause).toBe(transportError);
        for (const reason of ['exercise 2: 403', 'connection closed', 'exercise 1: 500']) expect(error.message).toContain(reason);
    });

    it('names the spec that asked for the deletion, not the one that is running when it fails', async () => {
        const { request } = createCleanup({ deletions: { [quiz(2)]: 403 } });
        let spec = 'e2e/First.spec.ts';
        const cleanup = new Cleanup(
            async () => request,
            () => spec,
        );
        cleanup.deleteExercise(ExerciseType.QUIZ, 2);
        spec = 'e2e/Second.spec.ts';
        await expect(cleanup.finish()).rejects.toThrow('e2e/First.spec.ts: Failed to delete exercise 2: 403');
    });

    it('starts the deletion of an exam only after the end of the previous one when the order matters', async () => {
        const running = answer(200, { status: 'IN_PROGRESS', entityType: 'EXAM', entityId: 2 });
        const { cleanup, attempted, request } = createCleanup();
        const attemptedWhileRunning = [];
        const answers = [running, answer(404)];
        request.get = async (url) => {
            attemptedWhileRunning.push([...attempted]);
            return url.includes('/exams/2/') ? answers.shift() : answer(404);
        };
        cleanup.deleteExamsInOrder({ id: 2, course: { id: 1 } }, undefined, { id: 3, course: { id: 1 } });
        await cleanup.finish();
        const [first, second] = ['api/exam/courses/1/exams/2', 'api/exam/courses/1/exams/3'];
        expect(attemptedWhileRunning).toEqual([[first], [first], [first, second]]);
    });

    it('reports a failed login of the administrator', async () => {
        const cleanup = new Cleanup(
            async () => Promise.reject(new Error('login failed')),
            () => 'e2e/Some.spec.ts',
        );
        cleanup.deleteExercise(ExerciseType.TEXT, 1);
        await expect(cleanup.finish()).rejects.toThrow('login failed');
    });

    // An exercise that is gone (404) is what a cleanup wants. A conflict (409) is another deletion of the same exercise, which is awaited.
    it.each([200, 202, 204, 404, 409])('accepts HTTP %i as the answer to a deletion', async (status) => {
        const { cleanup } = createCleanup({ deletions: { [quiz(17)]: status } });
        cleanup.deleteExercise(ExerciseType.QUIZ, 17);
        await expect(cleanup.finish()).resolves.toBeUndefined();
    });

    it.each([302, 400, 403, 500])('reports HTTP %i as a failure', async (status) => {
        const { cleanup } = createCleanup({ deletions: { [quiz(17)]: status } });
        cleanup.deleteExercise(ExerciseType.QUIZ, 17);
        await expect(cleanup.finish()).rejects.toThrow(`Failed to delete exercise 17: ${status}`);
    });

    it('reports accepted deletions that fail in the background with the reason of the server', async () => {
        const failed = (body) => answer(200, { status: 'FAILED', errorMessage: 'repository is locked', ...body });
        const { cleanup } = createCleanup({
            progress: {
                'api/exercise/exercises/17/deletion-progress': failed({ entityType: 'EXERCISE', entityId: 17 }),
                'api/admin/courses/5/operation-progress': failed({ operationType: 'DELETE' }),
            },
        });
        cleanup.deleteExercise(ExerciseType.TEXT, 17);
        cleanup.deleteCourse({ id: 5 });
        const error = await cleanup.finish().catch((reason) => reason);
        expect(error.message).toContain('Failed to delete exercise 17: repository is locked');
        expect(error.message).toContain('Failed to delete course 5: repository is locked');
    });

    it('repeats the deletion of a course that collides with what the server still stores for the last test', async () => {
        const { cleanup, attempted, request } = createCleanup();
        const results = ['FAILED', 'COMPLETED'];
        request.get = async () => answer(200, { operationType: 'DELETE', status: results.shift() });
        cleanup.deleteCourse({ id: 5 });
        await expect(cleanup.finish()).resolves.toBeUndefined();
        expect(attempted).toEqual(['api/admin/courses/5', 'api/admin/courses/5']);
    });
});
