import { Service, inject } from '@angular/core';
import { CompetencyOrchestrationApi } from 'app/openapi/api/competency-orchestration-api';
import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { Observable, of, throwError } from 'rxjs';
import { catchError, map } from 'rxjs/operators';
import { HyperionQuizQuestionPoolApi } from 'app/openapi/api/hyperion-quiz-question-pool-api';
import { GeneratedQuizQuestion } from 'app/openapi/model/generated-quiz-question';
import { QuizQuestionPoolItem } from 'app/openapi/model/quiz-question-pool-item';
import { QuizQuestionPoolProgress } from 'app/openapi/model/quiz-question-pool-progress';
import { QuizQuestionPoolLectureUnit } from 'app/openapi/model/quiz-question-pool-lecture-unit';
import { QuizQuestionPoolSelection } from 'app/openapi/model/quiz-question-pool-selection';
import { HyperionCourseSettings } from 'app/openapi/model/hyperion-course-settings';
import { QuizQuestionPoolSetupMaterial } from 'app/openapi/model/quiz-question-pool-setup-material';
import { CompetencyOrchestrationResult } from 'app/openapi/model/competency-orchestration-result';
import { GeneratedQuestion } from 'app/hyperion/quiz/quiz-ai-generation-modal/quiz-ai-generation.types';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import {
    PoolBuildStart,
    PoolLectureUnit,
    PoolPlan,
    PoolProgress,
    PoolQuestion,
    PoolQuestionEdit,
    PoolQuestionPage,
    PoolQuestionQuery,
    PoolReviewState,
    PoolSelection,
    PoolSelectionCandidate,
    PoolSelectionRequest,
    PoolSettings,
    PoolSettingsUpdate,
    PoolSetupMaterial,
    PoolSlideCoverage,
} from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';

@Service()
export class QuizQuestionPoolService {
    private readonly api = inject(HyperionQuizQuestionPoolApi);
    private readonly orchestrationApi = inject(CompetencyOrchestrationApi);

    /**
     * Loads how far the course's pool has come.
     *
     * @param courseId the course
     */
    getProgress(courseId: number): Observable<PoolProgress> {
        return this.api.getQuizQuestionPoolProgress(courseId).pipe(map((progress) => this.toProgress(progress)));
    }

    /**
     * Loads the lecture units the pool generates from, per competency, with their counts and exclusion.
     *
     * @param courseId the course
     */
    getLectureUnits(courseId: number): Observable<PoolLectureUnit[]> {
        return this.api.getQuizQuestionPoolLectureUnits(courseId).pipe(map((units) => (units ?? []).map((unit) => this.toLectureUnit(unit))));
    }

    /**
     * Excludes a lecture unit from generation or includes it again. Excluding drops the unit's questions and is refused with 409 while a
     * build runs.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @param excluded      whether the unit is excluded
     * @returns whether the unit is excluded now
     */
    updateLectureUnitRelevance(courseId: number, lectureUnitId: number, excluded: boolean): Observable<boolean> {
        return this.api.updateQuizQuestionPoolLectureUnitRelevance(courseId, lectureUnitId, { excluded }).pipe(map((relevance) => !!relevance.excluded));
    }

    /**
     * Computes the pool a build would plan with the stored settings, without changing the pool.
     *
     * @param courseId the course
     * @returns the planned size and how many questions the next build would add
     */
    getPlan(courseId: number): Observable<PoolPlan> {
        return this.api.getQuizQuestionPoolPlan(courseId).pipe(map((plan) => ({ planned: plan.planned, missing: plan.missing })));
    }

    /**
     * Loads one page of the pool's questions in pool order, those the filter accepted, in use or not, optionally only those that assess
     * any of some competencies, only those of some lecture units, or both.
     *
     * @param courseId the course
     * @param query    the competency and lecture unit filters and the page to load
     * @returns the page with its items, the matching total and the competencies that have questions
     */
    getQuestions(courseId: number, query: PoolQuestionQuery): Observable<PoolQuestionPage> {
        return this.api.getQuizQuestionPoolQuestions(courseId, query.competencyIds, query.lectureUnitIds, query.page, query.size).pipe(
            map((page) => ({
                items: (page.items ?? []).map((item) => this.toPoolQuestion(item)),
                totalCount: page.totalCount,
                competencies: (page.competencies ?? []).map((competency) => ({ id: competency.id, title: competency.title ?? '' })),
            })),
        );
    }

    /**
     * Tops the pool up and starts a build in the background. A build already running on the server is reported as not started
     * rather than as an error.
     *
     * @param courseId the course
     */
    startBuild(courseId: number): Observable<PoolBuildStart> {
        return this.api.startQuizQuestionPoolBuild(courseId).pipe(
            map((result) => ({ started: !!result.started, enqueued: result.enqueued ?? 0 })),
            catchError((error: HttpErrorResponse) => (error.status === 409 ? of({ started: false, enqueued: 0 }) : throwError(() => error))),
        );
    }

    /**
     * Asks the running build to stop after its current step; the build drops the questions it has not generated yet. A 409 means
     * that no build is running.
     *
     * @param courseId the course
     */
    cancelBuild(courseId: number): Observable<void> {
        return this.api.cancelQuizQuestionPoolBuild(courseId).pipe(map(() => undefined));
    }

    /**
     * Loads what the setup finds in the course: its competencies and its lecture units with material, those no competency links among them.
     *
     * @param courseId the course
     */
    getSetupMaterial(courseId: number): Observable<PoolSetupMaterial> {
        return this.api.getQuizQuestionPoolSetupMaterial(courseId).pipe(map((material) => this.toSetupMaterial(material)));
    }

    /**
     * Runs the Atlas competency orchestrator on one lecture unit, which links it to fitting competencies and creates competencies where none fits.
     * Atlas refuses a second run while one runs in the course, so the caller runs one unit after another. A refusal is not shown as an alert, since
     * the page counts the runs of a series that did not finish.
     *
     * @param lectureUnitId the lecture unit
     * @returns the outcome Atlas reports, also for a run it finished only in part (`207 Multi-Status` with the status `PARTIAL`), which is no error
     */
    linkWithAtlas(lectureUnitId: number): Observable<CompetencyOrchestrationResult> {
        return this.orchestrationApi.runForLectureUnit(lectureUnitId, { context: this.withoutErrorAlert() });
    }

    /**
     * Loads the course's Hyperion settings.
     *
     * @param courseId the course
     */
    getSettings(courseId: number): Observable<PoolSettings> {
        return this.api.getQuizQuestionPoolSettings(courseId).pipe(map((settings) => this.toSettings(settings)));
    }

    /**
     * Saves the generation parameters. Student access and the overnight schedule have their own controls, and a setting the update leaves out
     * keeps its stored value.
     *
     * @param courseId the course
     * @param settings the settings to store
     */
    updateSettings(courseId: number, settings: PoolSettingsUpdate): Observable<PoolSettings> {
        const { studentPracticeEnabled, openStudentPracticeWhenComplete, poolGenerationEnabled, ...generation } = settings;
        return this.api.updateQuizQuestionPoolSettings(courseId, generation).pipe(map((stored) => this.toSettings(stored)));
    }

    /**
     * Turns student practice on or off. Turned on while the pool holds no question in use, practice opens once the first pool is complete
     * instead, which the stored settings say. While the course gives students only reviewed questions, turning practice on opens it at once,
     * and setup's request only waits, without effect until the course uses every question again.
     *
     * @param courseId         the course
     * @param enabled          whether students may practice
     * @param whenPoolComplete whether setup asks, which opens practice once the first pool is complete rather than by hand
     * @returns the stored settings
     */
    updateStudentPracticeAccess(courseId: number, enabled: boolean, whenPoolComplete = false): Observable<PoolSettings> {
        return this.api.updateStudentPracticeAccess(courseId, { enabled, whenPoolComplete }).pipe(map((stored) => this.toSettings(stored)));
    }

    /** Changes scheduling independently of the generation parameters and student access. */
    updateOvernightGeneration(courseId: number, enabled: boolean): Observable<void> {
        return this.api.updateOvernightGeneration(courseId, { enabled });
    }

    /**
     * Excludes one pool question from practice and quizzes, or uses it again.
     *
     * @param courseId    the course
     * @param questionId  the pool question
     * @param reviewState 'EXCLUDED' to exclude the question, 'PENDING' to use it again
     */
    review(courseId: number, questionId: number, reviewState: PoolReviewState): Observable<PoolQuestion> {
        return this.api.updateQuizQuestionPoolReview(courseId, questionId, { reviewState }).pipe(map((item) => this.toPoolQuestion(item)));
    }

    /**
     * Marks one pool question as reviewed by the current user, or removes the mark. A refusal is not shown as an alert, since the page reports it.
     *
     * @param courseId   the course
     * @param questionId the pool question
     * @param reviewed   whether the question is marked as reviewed
     * @param version    the version of the question the user reviewed; the server refuses the mark when the question changed since
     * @returns the updated question
     */
    markReviewed(courseId: number, questionId: number, reviewed: boolean, version: number): Observable<PoolQuestion> {
        return this.api
            .updateQuizQuestionPoolReviewed(courseId, questionId, { reviewed, version }, { context: this.withoutErrorAlert() })
            .pipe(map((item) => this.toPoolQuestion(item)));
    }

    /**
     * Replaces a pool question with an instructor's edit, which practice and quizzes use from then on. A refusal is not shown as an alert, since
     * the editor shows it at the form.
     *
     * @param courseId   the course
     * @param questionId the pool question
     * @param edit       the edited title, text, options and explanations; the question keeps its type
     * @returns the updated question
     */
    editQuestion(courseId: number, questionId: number, edit: PoolQuestionEdit): Observable<PoolQuestion> {
        return this.api.editQuizQuestionPoolQuestion(courseId, questionId, edit, { context: this.withoutErrorAlert() }).pipe(map((item) => this.toPoolQuestion(item)));
    }

    /**
     * Restores the question as generated in place of an instructor's edit. A refusal is not shown as an alert, since the page reports it.
     *
     * @param courseId   the course
     * @param questionId the pool question
     * @param version    the version of the question the instructor confirmed to revert; the server refuses the revert when it changed since
     * @returns the updated question
     */
    revertQuestion(courseId: number, questionId: number, version: number): Observable<PoolQuestion> {
        return this.api.revertQuizQuestionPoolQuestion(courseId, questionId, { version }, { context: this.withoutErrorAlert() }).pipe(map((item) => this.toPoolQuestion(item)));
    }

    /**
     * Removes one question from the pool; the next build generates a new one for its slot.
     *
     * @param courseId   the course
     * @param questionId the pool item
     */
    deleteQuestion(courseId: number, questionId: number): Observable<void> {
        return this.api.deleteQuizQuestionPoolQuestion(courseId, questionId).pipe(map(() => undefined));
    }

    /**
     * Removes every question of the pool, the questions that assess any of some competencies, or those questions within some lecture units; the
     * next build generates them anew.
     *
     * @param courseId       the course
     * @param competencyIds  the competencies to clear, or none for the whole pool
     * @param lectureUnitIds the lecture units within which to clear the competencies, or none for every lecture unit
     * @returns how many questions were removed
     */
    deleteQuestions(courseId: number, competencyIds: number[] = [], lectureUnitIds: number[] = []): Observable<number> {
        return this.api.deleteQuizQuestionPoolQuestions(courseId, competencyIds, lectureUnitIds).pipe(map((result) => result.deleted));
    }

    /**
     * Draws questions in use from the pool for a new quiz and records the draw on the server.
     *
     * @param courseId the course
     * @param request  the competencies, lecture units, count, question types and difficulties to draw
     */
    selectQuestions(courseId: number, request: PoolSelectionRequest): Observable<PoolSelection> {
        return this.api.selectQuizQuestionPoolQuestions(courseId, request).pipe(map((selection) => this.toSelection(selection, request.count)));
    }

    /**
     * Lists the questions a draw may take, once per competency they count for.
     *
     * @param courseId the course
     */
    getSelectionCandidates(courseId: number): Observable<PoolSelectionCandidate[]> {
        return this.api.getQuizQuestionPoolSelectionCandidates(courseId).pipe(
            map((candidates) =>
                candidates.map((candidate) => ({
                    questionId: candidate.questionId ?? 0,
                    competencyId: candidate.competencyId ?? 0,
                    lectureUnitId: candidate.lectureUnitId ?? 0,
                    questionType: candidate.questionType,
                    difficulty: candidate.difficulty,
                })),
            ),
        );
    }

    private withoutErrorAlert(): HttpContext {
        return new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true);
    }

    private toSelection(selection: QuizQuestionPoolSelection, requested: number): PoolSelection {
        return {
            questions: (selection.questions ?? []).map((item) => this.toPoolQuestion(item)),
            requested: selection.requested ?? requested,
            competencyIdsWithoutQuestions: selection.competencyIdsWithoutQuestions ?? [],
        };
    }

    private toProgress(progress: QuizQuestionPoolProgress): PoolProgress {
        return {
            running: !!progress.running,
            total: progress.total ?? 0,
            toGenerate: progress.toGenerate ?? 0,
            toJudge: progress.toJudge ?? 0,
            judged: progress.judged ?? 0,
            accepted: progress.accepted ?? 0,
            rejected: progress.rejected ?? 0,
            failed: progress.failed ?? 0,
            toRetry: progress.toRetry ?? 0,
            givenUp: progress.givenUp ?? 0,
            modelConfigured: !!progress.modelConfigured,
            built: !!progress.lastBuild,
            overnightCoursesAhead: progress.overnightCoursesAhead ?? undefined,
            nextOvernightBuild: progress.nextOvernightBuild ?? undefined,
        };
    }

    private toLectureUnit(unit: QuizQuestionPoolLectureUnit): PoolLectureUnit {
        return {
            competencyId: unit.competencyId,
            competencyTitle: unit.competencyTitle ?? '',
            lectureUnitId: unit.lectureUnitId,
            lectureUnitName: unit.lectureUnitName ?? '',
            lectureTitle: unit.lectureTitle ?? undefined,
            excluded: !!unit.excluded,
            questionCount: unit.questionCount ?? 0,
            slideCoverage: this.toSlideCoverage(unit),
        };
    }

    private toSlideCoverage(unit: QuizQuestionPoolLectureUnit): PoolSlideCoverage | undefined {
        if (!unit.testableSlides) {
            return undefined;
        }
        const covered = unit.slidesWithQuestions ?? 0;
        return { covered, testable: unit.testableSlides, percent: Math.round((100 * covered) / unit.testableSlides) };
    }

    private toSetupMaterial(material: QuizQuestionPoolSetupMaterial): PoolSetupMaterial {
        return {
            competencyCount: material.competencyCount ?? 0,
            unitsWithMaterial: material.unitsWithMaterial ?? 0,
            unlinkedUnits: (material.unlinkedUnits ?? []).map((unit) => ({
                lectureUnitId: unit.lectureUnitId,
                name: unit.name ?? '',
                lectureTitle: unit.lectureTitle ?? undefined,
                atlasReadable: !!unit.atlasReadable,
            })),
        };
    }

    private toSettings(settings: HyperionCourseSettings): PoolSettings {
        return {
            studentPracticeEnabled: !!settings.studentPracticeEnabled,
            openStudentPracticeWhenComplete: !!settings.openStudentPracticeWhenComplete,
            poolGenerationEnabled: !!settings.poolGenerationEnabled,
            singleChoiceQuestionsPerTenSlides: settings.singleChoiceQuestionsPerTenSlides,
            multipleChoiceEnabled: settings.multipleChoiceEnabled,
            multipleChoiceQuestionsPerTenSlides: settings.multipleChoiceQuestionsPerTenSlides,
            multipleChoiceMinCorrectOptions: settings.multipleChoiceMinCorrectOptions,
            multipleChoiceMaxCorrectOptions: settings.multipleChoiceMaxCorrectOptions,
            easyPercent: settings.easyPercent,
            mediumPercent: settings.mediumPercent,
            hardPercent: settings.hardPercent,
            explanationsEnabled: !!settings.explanationsEnabled,
            transcriptsEnabled: !!settings.transcriptsEnabled,
            visualAnalysisEnabled: !!settings.visualAnalysisEnabled,
            onlyReviewedQuestions: !!settings.onlyReviewedQuestions,
        };
    }

    private toPoolQuestion(item: QuizQuestionPoolItem): PoolQuestion {
        return {
            id: item.id,
            competencies: (item.competencies ?? []).map((competency) => ({ id: competency.id, title: competency.title ?? '' })),
            lectureUnitId: item.lectureUnitId,
            lectureUnitName: item.lectureUnitName ?? '',
            language: item.language,
            questionType: item.questionType,
            difficulty: item.difficulty,
            reviewState: item.reviewState,
            reviewedAt: item.reviewedAt ?? undefined,
            reviewerName: item.reviewerName ?? undefined,
            onFigureDescription: !!item.onFigureDescription,
            question: item.question ? this.toGeneratedQuestion(item.question, item.id) : undefined,
            generatorModel: item.generatorModel ?? undefined,
            judgeModel: item.judgeModel ?? undefined,
            updatedAt: item.updatedAt,
            version: item.version,
            editedAt: item.editedAt ?? undefined,
            editorName: item.editorName ?? undefined,
            materialChanged: !!item.materialChanged,
            lectureId: item.lectureId ?? undefined,
            lectureTitle: item.lectureTitle ?? undefined,
            testedPages: item.testedPages ?? [],
            slidesLink: item.slidesLink ?? undefined,
            slidesVersion: item.slidesVersion ?? undefined,
        };
    }

    private toGeneratedQuestion(question: GeneratedQuizQuestion, itemId: number): GeneratedQuestion {
        return {
            id: `pool-${itemId}`,
            type: question.type,
            title: question.title,
            questionText: question.questionText,
            hint: question.hint ?? undefined,
            explanation: question.explanation ?? undefined,
            options: (question.options ?? []).map((option) => ({
                text: option.text,
                correct: !!option.correct,
                hint: option.hint ?? undefined,
                explanation: option.explanation ?? undefined,
            })),
        };
    }
}
