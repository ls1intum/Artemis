import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Observable } from 'rxjs';
import { QuizQuestionPoolService } from './quiz-question-pool.service';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { PoolBuildStart, PoolLectureUnit, PoolProgress, PoolQuestionPage, PoolSelection, PoolSelectionCandidate, PoolSettings } from './quiz-question-pool.types';

describe('QuizQuestionPoolService', () => {
    const base = '/api/hyperion/courses/7/quiz-question-pool';
    let service: QuizQuestionPoolService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
        service = TestBed.inject(QuizQuestionPoolService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
    });

    const item = {
        id: 11,
        competencies: [{ id: 9, title: 'Arrays' }, { id: 12 }],
        lectureUnitId: 4,
        lectureUnitName: 'Arrays in Java',
        language: 'en',
        questionType: 'single-choice',
        difficulty: 'MEDIUM',
        reviewState: 'PENDING',
        question: { type: 'single-choice', title: 'Q', questionText: 'Q?', options: [{ text: 'A', correct: true }, { text: 'B' }] },
        updatedAt: '2026-10-13T10:00:00Z',
        version: 2,
    };

    /** Subscribes to the call, answers the one request it sends to the given method and path of the pool, and returns what the call emitted and the request. */
    function call<T>(
        response: Observable<T>,
        method: string,
        path: string,
        body: Parameters<TestRequest['flush']>[0] = null,
        init?: { status: number; statusText: string },
    ): { value?: T; emitted: boolean; request: HttpRequest<unknown> } {
        const answer: { value?: T; emitted: boolean } = { emitted: false };
        response.subscribe((value) => {
            answer.value = value;
            answer.emitted = true;
        });
        const testRequest = httpMock.expectOne({ method, url: base + path });
        testRequest.flush(body, init);
        return { ...answer, request: testRequest.request };
    }

    it('should load and map one page of the pool questions', () => {
        let result: PoolQuestionPage | undefined;
        service.getQuestions(7, { page: 0, size: 100 }).subscribe((page) => (result = page));

        const req = httpMock.expectOne((r) => r.method === 'GET' && r.url === '/api/hyperion/courses/7/quiz-question-pool/questions?page=0&size=100');
        req.flush({
            items: [
                { ...item, reviewState: 'EXCLUDED' },
                { ...item, id: 12, onFigureDescription: true },
            ],
            totalCount: 250,
            competencies: [{ id: 9, title: 'Arrays' }, { id: 10 }],
        });

        expect(result!.totalCount).toBe(250);
        expect(result!.competencies).toEqual([
            { id: 9, title: 'Arrays' },
            { id: 10, title: '' },
        ]);
        expect(result!.items).toHaveLength(2);
        expect(result!.items.map((question) => question.reviewState)).toEqual(['EXCLUDED', 'PENDING']);
        expect(result!.items.map((question) => question.onFigureDescription)).toEqual([false, true]);
        expect(result!.items[0].question!.id).toBe('pool-11');
        expect(result!.items[0].question!.options[1].correct).toBe(false);
        expect(result!.items[0].competencies).toEqual([
            { id: 9, title: 'Arrays' },
            { id: 12, title: '' },
        ]);
        expect(result!.items[0].lectureUnitId).toBe(4);
        expect(result!.items[0].lectureUnitName).toBe('Arrays in Java');
        expect(result!.items[0].version).toBe(2);
    });

    it('should pass the competency and lecture unit filters and the page as query parameters, each selected id once and no empty filter', () => {
        const empty = { items: [], totalCount: 0, competencies: [] };
        call(service.getQuestions(7, { competencyIds: [9], lectureUnitIds: [], page: 2, size: 50 }), 'GET', '/questions?competencyIds=9&page=2&size=50', empty);
        call(
            service.getQuestions(7, { competencyIds: [9, 10], lectureUnitIds: [4, 6], page: 0, size: 20 }),
            'GET',
            '/questions?competencyIds=9&competencyIds=10&lectureUnitIds=4&lectureUnitIds=6&page=0&size=20',
            empty,
        );
    });

    it('should delete the questions of the pool, of competencies or of competencies within lecture units', () => {
        expect(call(service.deleteQuestions(7), 'DELETE', '/questions', { deleted: 10 }).value).toBe(10);
        expect(call(service.deleteQuestions(7, [9, 10]), 'DELETE', '/questions?competencyIds=9&competencyIds=10', { deleted: 4 }).value).toBe(4);
        expect(call(service.deleteQuestions(7, [9], [4, 6]), 'DELETE', '/questions?competencyIds=9&lectureUnitIds=4&lectureUnitIds=6', { deleted: 1 }).value).toBe(1);
    });

    it('should ask the server to cancel the running build', () => {
        let completed = false;
        service.cancelBuild(7).subscribe(() => (completed = true));

        httpMock.expectOne((r) => r.method === 'POST' && r.url === '/api/hyperion/courses/7/quiz-question-pool/build/cancel').flush(null, { status: 202, statusText: 'Accepted' });

        expect(completed).toBe(true);
    });

    it('should load what the setup finds in the course, with defaults for omitted fields', () => {
        const material = call(service.getSetupMaterial(7), 'GET', '/setup-material', {
            competencyCount: 0,
            unitsWithMaterial: 2,
            unlinkedUnits: [{ lectureUnitId: 41, name: 'Loops', lectureTitle: 'Lecture 1', atlasReadable: true }, { lectureUnitId: 42 }],
        });

        expect(material.value).toEqual({
            competencyCount: 0,
            unitsWithMaterial: 2,
            unlinkedUnits: [
                { lectureUnitId: 41, name: 'Loops', lectureTitle: 'Lecture 1', atlasReadable: true },
                { lectureUnitId: 42, name: '', lectureTitle: undefined, atlasReadable: false },
            ],
        });

        // the server leaves out an empty list and zero counts
        expect(call(service.getSetupMaterial(7), 'GET', '/setup-material', {}).value).toEqual({ competencyCount: 0, unitsWithMaterial: 0, unlinkedUnits: [] });
    });

    it('should run the Atlas orchestrator on one lecture unit without the error alert', () => {
        let result: unknown;
        service.linkWithAtlas(41).subscribe((value) => (result = value));
        const run = httpMock.expectOne({ method: 'POST', url: '/api/atlas/orchestrator/lecture-units/41/run' });
        expect(run.request.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
        run.flush({ status: 'SUCCESS' });

        expect(result).toEqual({ status: 'SUCCESS' });
    });

    it('should emit a run Atlas finished only partly as a value, not as an error, so the page checks its status', () => {
        let result: unknown;
        let error: unknown;
        service.linkWithAtlas(41).subscribe({ next: (value) => (result = value), error: (failure) => (error = failure) });
        const partial = { status: 'PARTIAL', appliedActions: [{ type: 'CREATE', competencyId: 9, competencyTitle: 'Loops' }], failureReason: 'LLM_ERROR' };
        httpMock.expectOne({ method: 'POST', url: '/api/atlas/orchestrator/lecture-units/41/run' }).flush(partial, { status: 207, statusText: 'Multi-Status' });

        expect(error).toBeUndefined();
        expect(result).toEqual(partial);
    });

    it('should load the plan of the stored settings', () => {
        let result: { planned: number; missing: number } | undefined;
        service.getPlan(7).subscribe((plan) => (result = plan));

        httpMock.expectOne((r) => r.url === '/api/hyperion/courses/7/quiz-question-pool/plan').flush({ planned: 36, missing: 12 });

        expect(result).toEqual({ planned: 36, missing: 12 });
    });

    it('should load the lecture units and change the relevance of one', () => {
        let units: PoolLectureUnit[] | undefined;
        service.getLectureUnits(7).subscribe((result) => (units = result));
        httpMock
            .expectOne((r) => r.method === 'GET' && r.url === '/api/hyperion/courses/7/quiz-question-pool/lecture-units')
            .flush([{ competencyId: 9, competencyTitle: 'Arrays', lectureUnitId: 4, lectureUnitName: 'Arrays in Java', excluded: false, questionCount: 12 }]);

        expect(units).toEqual([
            {
                competencyId: 9,
                competencyTitle: 'Arrays',
                lectureUnitId: 4,
                lectureUnitName: 'Arrays in Java',
                lectureTitle: undefined,
                excluded: false,
                questionCount: 12,
            },
        ]);

        let excluded: boolean | undefined;
        service.updateLectureUnitRelevance(7, 4, true).subscribe((result) => (excluded = result));
        const req = httpMock.expectOne((r) => r.method === 'PUT' && r.url === '/api/hyperion/courses/7/quiz-question-pool/lecture-units/4/relevance');
        expect(req.request.body).toEqual({ excluded: true });
        req.flush({ excluded: true });

        expect(excluded).toBe(true);
    });

    it('should map how many testable slides of a slide unit the questions cover and nothing for other units', () => {
        const { value: units } = call(service.getLectureUnits(7), 'GET', '/lecture-units', [
            { competencyId: 9, lectureUnitId: 4, slidesWithQuestions: 14, testableSlides: 18 },
            { competencyId: 9, lectureUnitId: 5, testableSlides: 12 },
            { competencyId: 9, lectureUnitId: 6 },
            { competencyId: 9, lectureUnitId: 8, slidesWithQuestions: 0, testableSlides: 0 },
        ]);

        expect(units?.map((unit) => unit.slideCoverage)).toEqual([{ covered: 14, testable: 18, percent: 78 }, { covered: 0, testable: 12, percent: 0 }, undefined, undefined]);
    });

    it('should map progress with defaults for omitted counts', () => {
        let result: PoolProgress | undefined;
        service.getProgress(7).subscribe((progress) => (result = progress));

        httpMock.expectOne((r) => r.url === '/api/hyperion/courses/7/quiz-question-pool/progress').flush({ running: true, total: 4, judged: 1, modelConfigured: true });

        expect(result).toEqual({
            running: true,
            total: 4,
            toGenerate: 0,
            toJudge: 0,
            judged: 1,
            accepted: 0,
            rejected: 0,
            failed: 0,
            toRetry: 0,
            givenUp: 0,
            modelConfigured: true,
            built: false,
        });

        service.getProgress(7).subscribe((progress) => (result = progress));
        httpMock
            .expectOne((r) => r.url === '/api/hyperion/courses/7/quiz-question-pool/progress')
            .flush({ running: false, total: 0, modelConfigured: true, lastBuild: { id: 3, trigger: 'MANUAL', startedAt: '2026-12-01T22:00:00Z' } });

        expect(result?.built).toBe(true);
        expect(result?.overnightCoursesAhead).toBeUndefined();
        expect(result?.nextOvernightBuild).toBeUndefined();
    });

    it('should map how many courses wait before the course overnight, also none, and when the next overnight run starts', () => {
        const { value: progress } = call(service.getProgress(7), 'GET', '/progress', {
            running: false,
            total: 4,
            overnightCoursesAhead: 0,
            nextOvernightBuild: '2026-12-06T21:00:00Z',
        });

        expect(progress?.overnightCoursesAhead).toBe(0);
        expect(progress?.nextOvernightBuild).toBe('2026-12-06T21:00:00Z');
    });

    it('should start a build and report a running build as not started', () => {
        const results: PoolBuildStart[] = [];
        service.startBuild(7).subscribe((result) => results.push(result));
        httpMock.expectOne((r) => r.method === 'POST' && r.url === '/api/hyperion/courses/7/quiz-question-pool/build').flush({ started: true, enqueued: 12 });

        service.startBuild(7).subscribe((result) => results.push(result));
        httpMock
            .expectOne((r) => r.method === 'POST' && r.url === '/api/hyperion/courses/7/quiz-question-pool/build')
            .flush({ started: false, enqueued: 0 }, { status: 409, statusText: 'Conflict' });

        expect(results).toEqual([
            { started: true, enqueued: 12 },
            { started: false, enqueued: 0 },
        ]);
    });

    it('should propagate other build errors', () => {
        let failed = false;
        service.startBuild(7).subscribe({ error: () => (failed = true) });
        httpMock.expectOne((r) => r.method === 'POST').flush({}, { status: 500, statusText: 'Server Error' });

        expect(failed).toBe(true);
    });

    it('should read and update the settings', () => {
        const stored: PoolSettings = {
            studentPracticeEnabled: false,
            openStudentPracticeWhenComplete: true,
            poolGenerationEnabled: false,
            singleChoiceQuestionsPerTenSlides: 10,
            multipleChoiceEnabled: false,
            multipleChoiceQuestionsPerTenSlides: 10,
            multipleChoiceMinCorrectOptions: 1,
            multipleChoiceMaxCorrectOptions: 4,
            easyPercent: 20,
            mediumPercent: 50,
            hardPercent: 30,
            explanationsEnabled: false,
            transcriptsEnabled: false,
            visualAnalysisEnabled: false,
            onlyReviewedQuestions: false,
        };
        let loaded: PoolSettings | undefined;
        service.getSettings(7).subscribe((settings) => (loaded = settings));
        httpMock.expectOne((r) => r.method === 'GET' && r.url === '/api/hyperion/courses/7/quiz-question-pool/settings').flush(stored);
        expect(loaded).toEqual(stored);

        const changed: PoolSettings = {
            ...stored,
            studentPracticeEnabled: true,
            poolGenerationEnabled: true,
            singleChoiceQuestionsPerTenSlides: 25,
            multipleChoiceEnabled: true,
            hardPercent: 30,
            explanationsEnabled: true,
            transcriptsEnabled: true,
            visualAnalysisEnabled: true,
            onlyReviewedQuestions: true,
        };
        let updated: PoolSettings | undefined;
        service.updateSettings(7, changed).subscribe((settings) => (updated = settings));
        const req = httpMock.expectOne((r) => r.method === 'PUT' && r.url === '/api/hyperion/courses/7/quiz-question-pool/settings');
        const { studentPracticeEnabled, openStudentPracticeWhenComplete, poolGenerationEnabled, ...generation } = changed;
        expect(req.request.body).toEqual(generation);
        req.flush(changed);
        expect(updated).toEqual(changed);
    });

    it('should read whether only reviewed questions are used as off when the server omits it', () => {
        let loaded: PoolSettings | undefined;
        service.getSettings(7).subscribe((settings) => (loaded = settings));
        httpMock.expectOne((r) => r.method === 'GET' && r.url === base + '/settings').flush({ singleChoiceQuestionsPerTenSlides: 10 });

        expect(loaded!.onlyReviewedQuestions).toBe(false);
    });

    it('should leave out whether students see explanations when the update does not set it', () => {
        const { explanationsEnabled, ...withoutExplanations } = {
            studentPracticeEnabled: true,
            openStudentPracticeWhenComplete: false,
            poolGenerationEnabled: true,
            singleChoiceQuestionsPerTenSlides: 20,
            multipleChoiceEnabled: false,
            multipleChoiceQuestionsPerTenSlides: 10,
            multipleChoiceMinCorrectOptions: 1,
            multipleChoiceMaxCorrectOptions: 4,
            easyPercent: 20,
            mediumPercent: 50,
            hardPercent: 30,
            explanationsEnabled: true,
            transcriptsEnabled: false,
            visualAnalysisEnabled: false,
        };

        service.updateSettings(7, withoutExplanations).subscribe();

        const req = httpMock.expectOne((r) => r.method === 'PUT' && r.url === '/api/hyperion/courses/7/quiz-question-pool/settings');
        expect(req.request.body).not.toHaveProperty('explanationsEnabled');
        expect(req.request.body).not.toHaveProperty('studentPracticeEnabled');
        expect(req.request.body).toEqual(expect.objectContaining({ singleChoiceQuestionsPerTenSlides: 20, transcriptsEnabled: false }));
        req.flush({ ...withoutExplanations, explanationsEnabled });
    });

    it('should update each course switch independently of the other settings', () => {
        let stored: PoolSettings | undefined;
        service.updateStudentPracticeAccess(7, true).subscribe((settings) => (stored = settings));
        const access = httpMock.expectOne({ method: 'PUT', url: '/api/hyperion/courses/7/quiz-question-pool/student-practice' });
        expect(access.request.body).toEqual({ enabled: true, whenPoolComplete: false });
        // Without a question in use, the server lets practice wait for the first complete pool.
        access.flush({ studentPracticeEnabled: false, openStudentPracticeWhenComplete: true, singleChoiceQuestionsPerTenSlides: 10, multipleChoiceQuestionsPerTenSlides: 10 });
        expect(stored?.studentPracticeEnabled).toBe(false);
        expect(stored?.openStudentPracticeWhenComplete).toBe(true);

        // setup asks to open practice once the first pool is complete rather than by hand
        service.updateStudentPracticeAccess(7, true, true).subscribe();
        const setupRequest = httpMock.expectOne({ method: 'PUT', url: '/api/hyperion/courses/7/quiz-question-pool/student-practice' });
        expect(setupRequest.request.body).toEqual({ enabled: true, whenPoolComplete: true });
        setupRequest.flush({
            studentPracticeEnabled: false,
            openStudentPracticeWhenComplete: true,
            singleChoiceQuestionsPerTenSlides: 10,
            multipleChoiceQuestionsPerTenSlides: 10,
        });

        service.updateOvernightGeneration(7, false).subscribe();
        const overnight = httpMock.expectOne({ method: 'PUT', url: '/api/hyperion/courses/7/quiz-question-pool/overnight-generation' });
        expect(overnight.request.body).toEqual({ enabled: false });
        overnight.flush(null, { status: 204, statusText: 'No Content' });
    });

    it('should load the questions a draw may take with defaults for omitted ids', () => {
        let result: PoolSelectionCandidate[] | undefined;
        service.getSelectionCandidates(7).subscribe((candidates) => (result = candidates));

        httpMock
            .expectOne((r) => r.method === 'GET' && r.url === '/api/hyperion/courses/7/quiz-question-pool/selection-candidates')
            .flush([
                { questionId: 3, competencyId: 9, lectureUnitId: 90, questionType: 'single-choice', difficulty: 'MEDIUM' },
                { questionType: 'true-false', difficulty: 'EASY' },
            ]);

        expect(result).toEqual([
            { questionId: 3, competencyId: 9, lectureUnitId: 90, questionType: 'single-choice', difficulty: 'MEDIUM' },
            { questionId: 0, competencyId: 0, lectureUnitId: 0, questionType: 'true-false', difficulty: 'EASY' },
        ]);
    });

    it('should draw questions for a quiz and map the selection with defaults for omitted fields', () => {
        let result: PoolSelection | undefined;
        service.selectQuestions(7, { competencyIds: [9], count: 2, questionTypes: ['single-choice'] }).subscribe((selection) => (result = selection));

        const req = httpMock.expectOne((r) => r.method === 'POST' && r.url === '/api/hyperion/courses/7/quiz-question-pool/select');
        expect(req.request.body).toEqual({ competencyIds: [9], count: 2, questionTypes: ['single-choice'] });
        req.flush({ questions: [item], requested: 2 });

        expect(result!.requested).toBe(2);
        expect(result!.competencyIdsWithoutQuestions).toEqual([]);
        expect(result!.questions).toHaveLength(1);
        expect(result!.questions[0].question!.id).toBe('pool-11');

        service.selectQuestions(7, { competencyIds: [9, 10], count: 3 }).subscribe((selection) => (result = selection));
        httpMock.expectOne((r) => r.method === 'POST' && r.url === '/api/hyperion/courses/7/quiz-question-pool/select').flush({ competencyIdsWithoutQuestions: [10] });

        expect(result).toEqual({ questions: [], requested: 3, competencyIdsWithoutQuestions: [10] });
    });

    it('should send the exclusion and map the updated item', () => {
        const review = call(service.review(7, 11, 'EXCLUDED'), 'PUT', '/questions/11/review', { ...item, reviewState: 'EXCLUDED' });

        expect(review.request.body).toEqual({ reviewState: 'EXCLUDED' });
        expect(review.value!.reviewState).toBe('EXCLUDED');
        expect(review.value!.id).toBe(11);
    });

    it('should map who reviewed a question and when, and nothing for a question nobody reviewed', () => {
        const page = call(service.getQuestions(7, { page: 0, size: 20 }), 'GET', '/questions?page=0&size=20', {
            items: [
                { ...item, reviewedAt: '2026-12-08T10:30:00Z', reviewerName: 'Ada Lovelace' },
                { ...item, id: 12, reviewedAt: '2026-12-07T09:00:00Z' },
                { ...item, id: 13 },
            ],
            totalCount: 3,
        });

        expect(page.value!.items.map((question) => [question.reviewedAt, question.reviewerName])).toEqual([
            ['2026-12-08T10:30:00Z', 'Ada Lovelace'],
            ['2026-12-07T09:00:00Z', undefined],
            [undefined, undefined],
        ]);
    });

    it('should mark a question as reviewed on the version shown without the error alert and map the updated item', () => {
        const response = call(service.markReviewed(7, 11, true, 2), 'PUT', '/questions/11/reviewed', { ...item, reviewedAt: '2026-12-08T10:30:00Z', reviewerName: 'Ada Lovelace' });

        expect(response.request.body).toEqual({ reviewed: true, version: 2 });
        expect(response.request.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
        expect(response.value!.reviewedAt).toBe('2026-12-08T10:30:00Z');
        expect(response.value!.reviewerName).toBe('Ada Lovelace');

        const removed = call(service.markReviewed(7, 11, false, 2), 'PUT', '/questions/11/reviewed', item);
        expect(removed.request.body).toEqual({ reviewed: false, version: 2 });
        expect(removed.value!.reviewedAt).toBeUndefined();
    });

    it('should send an edit with the version it was made on without the error alert and map the edited item', () => {
        const edit = { title: 'Q', questionText: 'Q?', options: [{ text: 'A', correct: true }], explanation: 'Because.', version: 2 };
        const response = call(service.editQuestion(7, 11, edit), 'PUT', '/questions/11', { ...item, editedAt: '2026-12-06T12:00:00Z', version: 3 });

        expect(response.request.body).toEqual(edit);
        expect(response.request.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
        expect(response.value!.editedAt).toBe('2026-12-06T12:00:00Z');
        expect(response.value!.materialChanged).toBe(false);
        expect(response.value!.version).toBe(3);
    });

    it('should revert an edit without the error alert and map the restored item', () => {
        const response = call(service.revertQuestion(7, 11, 4), 'POST', '/questions/11/revert', { ...item, materialChanged: false });

        expect(response.request.body).toEqual({ version: 4 });

        expect(response.request.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
        expect(response.value!.editedAt).toBeUndefined();
        expect(response.value!.id).toBe(11);
    });
});
