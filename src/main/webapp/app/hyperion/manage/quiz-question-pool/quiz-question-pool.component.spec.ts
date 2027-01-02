import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApplicationRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, Router, provideRouter } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { Observable, Subject, of, throwError } from 'rxjs';
import { MockComponent, MockDirective, MockProvider } from 'ng-mocks';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { CourseTitleBarTitleComponent } from 'app/course/shared/course-title-bar-title/course-title-bar-title.component';
import { QuizQuestionPoolItemListComponent } from './quiz-question-pool-item-list/quiz-question-pool-item-list.component';
import { QuizQuestionPoolSettingsDialogComponent } from './quiz-question-pool-settings-dialog/quiz-question-pool-settings-dialog.component';
import { QuizQuestionPoolCreateQuizDialogComponent } from './quiz-question-pool-create-quiz-dialog/quiz-question-pool-create-quiz-dialog.component';
import { QuizQuestionHandoffService } from 'app/quiz/manage/update/quiz-question-handoff.service';
import { DeleteDialogData } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';
import { InfiniteScrollDirective } from 'app/shared-ui/infinite-scroll/infinite-scroll.directive';
import { AlertService } from 'app/foundation/service/alert.service';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { Course } from 'app/course/shared/entities/course.model';
import { QuizQuestionPoolComponent } from './quiz-question-pool.component';
import { QuizQuestionPoolService } from './quiz-question-pool.service';
import {
    PoolLectureUnit,
    PoolProgress,
    PoolQuestion,
    PoolQuestionPage,
    PoolQuestionQuery,
    PoolSelection,
    PoolSettings,
    PoolSetupMaterial,
    PoolUnlinkedUnit,
} from './quiz-question-pool.types';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { MODULE_FEATURE_ATLAS, MODULE_FEATURE_ATLASLLM } from 'app/app.constants';
import { AppliedActionType } from 'app/openapi/model/applied-action-type';
import { CompetencyOrchestrationFailureReason } from 'app/openapi/model/competency-orchestration-failure-reason';
import { CompetencyOrchestrationResult } from 'app/openapi/model/competency-orchestration-result';
import { CompetencyOrchestrationStatus } from 'app/openapi/model/competency-orchestration-status';

describe('QuizQuestionPoolComponent', () => {
    let fixture: ComponentFixture<QuizQuestionPoolComponent>;
    let component: QuizQuestionPoolComponent;
    let poolService: QuizQuestionPoolService;
    let courseManagementService: CourseManagementService;
    let alertService: AlertService;
    let router: Router;
    let handoffService: QuizQuestionHandoffService;

    const progress: PoolProgress = {
        running: false,
        total: 10,
        toGenerate: 0,
        toJudge: 0,
        judged: 9,
        accepted: 7,
        rejected: 2,
        failed: 1,
        toRetry: 3,
        givenUp: 0,
        modelConfigured: true,
        built: false,
    };
    const settings: PoolSettings = {
        studentPracticeEnabled: false,
        openStudentPracticeWhenComplete: false,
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

    function question(id: number, competencyId: number, title: string): PoolQuestion {
        return {
            id,
            competencies: [{ id: competencyId, title }],
            lectureUnitId: competencyId * 10,
            lectureUnitName: `Unit ${competencyId}`,
            language: 'en',
            questionType: 'single-choice',
            difficulty: 'MEDIUM',
            reviewState: 'PENDING',
            question: { id: `pool-${id}`, type: 'single-choice', title: `Q${id}`, questionText: 'Q?', options: [{ text: 'A', correct: true }] },
            onFigureDescription: false,
            testedPages: [],
            updatedAt: '2026-10-13T10:00:00Z',
            version: 2,
        };
    }

    const questions = (): PoolQuestion[] => [question(1, 9, 'Arrays'), question(2, 9, 'Arrays'), question(3, 10, 'Loops')];

    function page(items: PoolQuestion[], totalCount = items.length): PoolQuestionPage {
        const competencies = new Map<number, string>();
        for (const item of items) {
            for (const competency of item.competencies) {
                competencies.set(competency.id, competency.title);
            }
        }
        return { items, totalCount, competencies: [...competencies.entries()].map(([id, title]) => ({ id, title })) };
    }

    /** Answers list requests like the server: the list follows the competency and lecture unit filters, and every page names all competencies of the pool. */
    function pagesOf(all: PoolQuestion[]): (courseId: number, query: PoolQuestionQuery) => Observable<PoolQuestionPage> {
        return (_courseId, query) => {
            const items = all.filter(
                (item) =>
                    (!query.competencyIds?.length || item.competencies.some((competency) => query.competencyIds!.includes(competency.id))) &&
                    (!query.lectureUnitIds?.length || query.lectureUnitIds.includes(item.lectureUnitId)),
            );
            return of({ ...page(items), competencies: page(all).competencies });
        };
    }

    /** A lecture unit of the panel, with the given number of questions. */
    function lectureUnit(competencyId: number, lectureUnitId: number, name: string, questionCount = 1, lectureTitle?: string): PoolLectureUnit {
        return { competencyId, competencyTitle: `Competency ${competencyId}`, lectureUnitId, lectureUnitName: name, lectureTitle, excluded: false, questionCount };
    }

    /** Lets the translation of the names of the delete button's scope fill in its values, as the real translations do. */
    function interpolateNames(): void {
        vi.spyOn(TestBed.inject(TranslateService), 'instant').mockImplementation((key: string | string[], params?: object) => {
            const values = (params ?? {}) as Record<string, unknown>;
            switch (key) {
                case 'artemisApp.hyperion.quizQuestionPool.filter.quoted':
                    return `“${values['name']}”`;
                case 'artemisApp.hyperion.quizQuestionPool.filter.or':
                    return 'or';
                case 'artemisApp.hyperion.quizQuestionPool.filter.competencyCount':
                    return `any of ${values['count']} competencies`;
                default:
                    return key.toString();
            }
        });
    }

    /** Lets the status sentence fill in its numbers, as the real translations do. */
    function interpolateStatus(): void {
        vi.spyOn(TestBed.inject(TranslateService), 'instant').mockImplementation((key: string | string[], params?: object) => {
            const values = (params ?? {}) as Record<string, unknown>;
            switch (key) {
                case 'artemisApp.hyperion.quizQuestionPool.progress.generated':
                    return `${values['generated']} / ${values['planned']} questions generated.`;
                default:
                    return key.toString();
            }
        });
    }

    /** The text of the open tooltip bubble, if any. */
    function tooltipText(): string | undefined {
        return document.querySelector('.tumaet-ui-tooltip-bubble')?.textContent ?? undefined;
    }

    /** Lets the tooltip's show delay pass and renders the overlay, which lies outside the fixture's view. */
    function flushTooltip(): void {
        vi.advanceTimersByTime(200);
        TestBed.inject(ApplicationRef).tick();
    }

    /** The progress of the default pool with the given changes, as a new object. */
    const progressWith = (changes: Partial<PoolProgress>): PoolProgress => ({ ...progress, ...changes });

    /** The material of a course whose units with material a competency links, every one of them. */
    const linkedMaterial: PoolSetupMaterial = { competencyCount: 2, unitsWithMaterial: 3, unlinkedUnits: [] };

    /** The given number of questions of the competency Arrays, with the ids 1 to count. */
    const arrayQuestions = (count: number): PoolQuestion[] => Array.from({ length: count }, (_, index) => question(index + 1, 9, 'Arrays'));

    /** Lists the questions page by page, without filtering them. */
    function pagedOf(all: PoolQuestion[]): (courseId: number, query: PoolQuestionQuery) => Observable<PoolQuestionPage> {
        return (_courseId, query) => of(page(all.slice(query.page * query.size, (query.page + 1) * query.size), all.length));
    }

    /** Hovers the element and returns the text of the tooltip it shows, which it hides again. */
    function hoverTooltip(target: Element): string | undefined {
        vi.useFakeTimers();
        target.dispatchEvent(new MouseEvent('mouseenter'));
        flushTooltip();
        const text = tooltipText();
        target.dispatchEvent(new MouseEvent('mouseleave'));
        flushTooltip();
        vi.useRealTimers();
        return text;
    }

    /** Sets the page up for an instructor with fake timers and a server that starts every build. */
    function setupWithBuilds(enqueued = 3): void {
        vi.useFakeTimers();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'startBuild').mockReturnValue(of({ started: true, enqueued }));
    }

    /** The first element of the page that matches the selector. */
    function element<T extends HTMLElement = HTMLElement>(selector: string): T {
        return fixture.nativeElement.querySelector(selector);
    }

    function byTestId<T extends HTMLElement = HTMLElement>(testId: string): T {
        return element<T>(`[data-testid="${testId}"]`);
    }

    function confirmations(): TumAetUiConfirmationService {
        return fixture.debugElement.injector.get(TumAetUiConfirmationService);
    }

    function acceptConfirmation(): void {
        confirmations().request(undefined)!.accept();
    }

    /** Catches the options of the delete dialog instead of opening it; `confirm` deletes as the dialog would. */
    function catchDeleteDialog(): { options?: DeleteDialogData; confirm: () => void } {
        const dialog: { options?: DeleteDialogData; confirm: () => void } = { confirm: () => (dialog.options!.delete as () => void)() };
        vi.spyOn(TestBed.inject(DeleteDialogService), 'openDeleteDialog').mockImplementation((options) => {
            dialog.options = options;
        });
        return dialog;
    }

    /** Loads the given lecture units and unfolds their panel. */
    function showUnits(units: PoolLectureUnit[]): void {
        vi.spyOn(poolService, 'getLectureUnits').mockReturnValue(of(units));
        component.refresh();
        component.unitsCollapsed.set(false);
        fixture.detectChanges();
    }

    /** Shows a course whose pool is empty and plans 12 questions. */
    function showEmptyCourse(): void {
        component.progress.set(progressWith({ total: 0 }));
        component.plan.set({ planned: 12, missing: 12 });
    }

    const collapsedIds = (): number[] => [...component.collapsedQuestionIds()].sort();

    function setup(course: Partial<Course>, params: Observable<Record<string, string>> = of({ courseId: '1' })): void {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                provideRouter([]),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: { params } },
                MockProvider(DeleteDialogService),
            ],
        }).overrideComponent(QuizQuestionPoolComponent, {
            remove: {
                imports: [
                    CourseTitleBarTitleComponent,
                    QuizQuestionPoolItemListComponent,
                    QuizQuestionPoolSettingsDialogComponent,
                    QuizQuestionPoolCreateQuizDialogComponent,
                    InfiniteScrollDirective,
                ],
            },
            add: {
                imports: [
                    MockComponent(CourseTitleBarTitleComponent),
                    MockComponent(QuizQuestionPoolItemListComponent),
                    MockComponent(QuizQuestionPoolSettingsDialogComponent),
                    MockComponent(QuizQuestionPoolCreateQuizDialogComponent),
                    MockDirective(InfiniteScrollDirective),
                ],
            },
        });
        poolService = TestBed.inject(QuizQuestionPoolService);
        courseManagementService = TestBed.inject(CourseManagementService);
        alertService = TestBed.inject(AlertService);
        router = TestBed.inject(Router);
        handoffService = TestBed.inject(QuizQuestionHandoffService);
        vi.spyOn(router, 'navigate').mockResolvedValue(true);
        vi.spyOn(courseManagementService, 'find').mockReturnValue(of(new HttpResponse({ body: { id: 1, ...course } as Course })));
        vi.spyOn(poolService, 'getProgress').mockReturnValue(of(progress));
        vi.spyOn(poolService, 'getQuestions').mockImplementation(pagesOf(questions()));
        vi.spyOn(poolService, 'getSettings').mockReturnValue(of(settings));
        vi.spyOn(poolService, 'getPlan').mockReturnValue(of({ planned: 10, missing: 0 }));
        vi.spyOn(poolService, 'getLectureUnits').mockReturnValue(of([]));
        vi.spyOn(poolService, 'getSetupMaterial').mockReturnValue(of(linkedMaterial));
        fixture = TestBed.createComponent(QuizQuestionPoolComponent);
        component = fixture.componentInstance;
        fixture.detectChanges();
    }

    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('should load the questions a draw may take before opening the create-quiz dialog', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
        const candidates = [{ questionId: 1, competencyId: 9, lectureUnitId: 90, questionType: 'single-choice' as const, difficulty: 'MEDIUM' as const }];
        vi.spyOn(poolService, 'getSelectionCandidates').mockReturnValue(of(candidates));

        component.openCreateQuizDialog();

        expect(poolService.getSelectionCandidates).toHaveBeenCalledWith(1);
        expect(component.selectionCandidates()).toEqual(candidates);
        expect(component.createQuizDialogVisible()).toBe(true);
        expect(component.isLoadingCandidates()).toBe(false);
    });

    it('should not open the create-quiz dialog when the questions a draw may take cannot be loaded', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
        vi.spyOn(poolService, 'getSelectionCandidates').mockReturnValue(throwError(() => new Error('boom')));
        const errorSpy = vi.spyOn(alertService, 'error');

        component.openCreateQuizDialog();

        expect(component.createQuizDialogVisible()).toBe(false);
        expect(errorSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.createQuiz.failed');
    });

    it('should draw questions, hand them to the quiz editor and navigate there', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
        const drawn = questions().slice(0, 2);
        vi.spyOn(poolService, 'selectQuestions').mockReturnValue(of({ questions: drawn, requested: 2, competencyIdsWithoutQuestions: [] }));
        const offerSpy = vi.spyOn(handoffService, 'offer');
        const infoSpy = vi.spyOn(alertService, 'info');
        component.createQuizDialogVisible.set(true);

        component.createQuiz({ competencyIds: [9], count: 2 });

        expect(poolService.selectQuestions).toHaveBeenCalledWith(1, { competencyIds: [9], count: 2 });
        expect(offerSpy).toHaveBeenCalledWith(
            1,
            drawn.map((q) => q.question),
        );
        expect(router.navigate).toHaveBeenCalledWith(['/course-management', 1, 'quiz-exercises', 'new']);
        expect(infoSpy).not.toHaveBeenCalled();
        expect(component.createQuizDialogVisible()).toBe(false);
        expect(component.isCreatingQuiz()).toBe(false);
    });

    it('should cancel a pending draw when the create-quiz dialog is closed', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
        const response = new Subject<PoolSelection>();
        vi.spyOn(poolService, 'selectQuestions').mockReturnValue(response);
        const offerSpy = vi.spyOn(handoffService, 'offer');
        component.setCreateQuizDialogVisible(true);

        component.createQuiz({ competencyIds: [9], count: 2 });
        expect(component.isCreatingQuiz()).toBe(true);
        component.setCreateQuizDialogVisible(false);
        response.next({ questions: questions().slice(0, 2), requested: 2, competencyIdsWithoutQuestions: [] });

        expect(response.observed).toBe(false);
        expect(offerSpy).not.toHaveBeenCalled();
        expect(router.navigate).not.toHaveBeenCalled();
        expect(component.isCreatingQuiz()).toBe(false);
        expect(component.createQuizDialogVisible()).toBe(false);
    });

    it('should drop the handed-over questions when the quiz editor does not open', async () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
        vi.spyOn(poolService, 'selectQuestions').mockReturnValue(of({ questions: questions().slice(0, 2), requested: 2, competencyIdsWithoutQuestions: [] }));
        vi.mocked(router.navigate).mockResolvedValue(false);
        const clearSpy = vi.spyOn(handoffService, 'clear');

        component.createQuiz({ competencyIds: [9], count: 2 });
        await Promise.resolve();

        expect(clearSpy).toHaveBeenCalledOnce();
        expect(handoffService.take(1)).toEqual([]);
    });

    it('should keep the questions of a later draw when the navigation of an earlier one is superseded', async () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
        const drawn = questions();
        vi.spyOn(poolService, 'selectQuestions')
            .mockReturnValueOnce(of({ questions: drawn.slice(0, 1), requested: 1, competencyIdsWithoutQuestions: [] }))
            .mockReturnValueOnce(of({ questions: drawn.slice(1, 2), requested: 1, competencyIdsWithoutQuestions: [] }));
        let resolveFirst!: (opened: boolean) => void;
        vi.mocked(router.navigate)
            .mockReturnValueOnce(new Promise<boolean>((resolve) => (resolveFirst = resolve)))
            .mockResolvedValueOnce(true);

        component.createQuiz({ competencyIds: [9], count: 1 });
        component.createQuiz({ competencyIds: [9], count: 1 });
        resolveFirst(false);
        await Promise.resolve();

        expect(handoffService.take(1)).toEqual([drawn[1].question]);
    });

    it('should say so when the draw yields fewer questions than requested', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
        vi.spyOn(poolService, 'selectQuestions').mockReturnValue(of({ questions: questions().slice(0, 1), requested: 5, competencyIdsWithoutQuestions: [10] }));
        const infoSpy = vi.spyOn(alertService, 'info');

        component.createQuiz({ competencyIds: [9, 10], count: 5 });

        expect(infoSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.createQuiz.fewer', { selected: 1, requested: 5 });
        expect(router.navigate).toHaveBeenCalled();
    });

    it('should keep the dialog open and warn when the draw yields nothing', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
        vi.spyOn(poolService, 'selectQuestions').mockReturnValue(of({ questions: [], requested: 5, competencyIdsWithoutQuestions: [9] }));
        const warningSpy = vi.spyOn(alertService, 'warning');
        const offerSpy = vi.spyOn(handoffService, 'offer');
        component.createQuizDialogVisible.set(true);

        component.createQuiz({ competencyIds: [9], count: 5 });

        expect(warningSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.createQuiz.none');
        expect(offerSpy).not.toHaveBeenCalled();
        expect(router.navigate).not.toHaveBeenCalled();
        expect(component.createQuizDialogVisible()).toBe(true);
    });

    it('should report a failed draw', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
        vi.spyOn(poolService, 'selectQuestions').mockReturnValue(throwError(() => new Error('boom')));
        const errorSpy = vi.spyOn(alertService, 'error');

        component.createQuiz({ competencyIds: [9], count: 5 });

        expect(errorSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.createQuiz.failed');
        expect(component.isCreatingQuiz()).toBe(false);
    });

    it('should load course, progress, questions and settings for an instructor', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });

        expect(component.courseId()).toBe(1);
        expect(component.isInstructor()).toBe(true);
        expect(component.canReview()).toBe(true);
        expect(component.progress()).toEqual(progress);
        expect(component.questions()).toHaveLength(3);
        expect(component.settings()).toEqual(settings);
        expect(poolService.getSettings).toHaveBeenCalledWith(1);
    });

    it('should not load settings for an editor', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: false });

        expect(component.isInstructor()).toBe(false);
        expect(component.canReview()).toBe(true);
        component.refresh();
        expect(poolService.getSettings).not.toHaveBeenCalled();
        expect(component.settings()).toBeUndefined();
        expect(fixture.nativeElement.querySelector('[data-testid="pool-course-access"]')).toBeNull();
    });

    /** Clicks one button of a shared enabled toggle: its enable or its disable button. */
    function pressToggle(testId: string, state: 'enable' | 'disable'): void {
        (fixture.nativeElement.querySelector(`[data-testid="${testId}-${state}"]`) as HTMLButtonElement).click();
        fixture.detectChanges();
    }

    /** Whether the shared enabled toggle with the given test id shows the enabled state. */
    function toggleShowsEnabled(testId: string): boolean {
        return fixture.nativeElement.querySelector(`[data-testid="${testId}-enable"]`).getAttribute('aria-pressed') === 'true';
    }

    it('should turn student practice on with its shared toggle without starting a build, confirm before turning it off and stay on when kept on', async () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const access = vi.spyOn(poolService, 'updateStudentPracticeAccess').mockImplementation((_courseId, enabled) => of({ ...settings, studentPracticeEnabled: enabled }));
        const overnight = vi.spyOn(poolService, 'updateOvernightGeneration');
        const build = vi.spyOn(poolService, 'startBuild');
        const confirmation = confirmations();
        await fixture.whenStable();
        expect(element('jhi-enabled-toggle [data-testid="pool-student-practice-toggle-enable"]')).not.toBeNull();
        expect(toggleShowsEnabled('pool-student-practice-toggle')).toBe(false);

        pressToggle('pool-student-practice-toggle', 'disable');
        expect(confirmation.request(undefined)).toBeUndefined();
        expect(access).not.toHaveBeenCalled();

        pressToggle('pool-student-practice-toggle', 'enable');
        await fixture.whenStable();
        expect(access).toHaveBeenCalledWith(1, true);
        expect(component.settings()).toEqual({ ...settings, studentPracticeEnabled: true });
        expect(toggleShowsEnabled('pool-student-practice-toggle')).toBe(true);
        expect(confirmation.request(undefined)).toBeUndefined();

        pressToggle('pool-student-practice-toggle', 'disable');
        expect(access).toHaveBeenCalledOnce();
        const keep = confirmation.request(undefined)!;
        confirmation.close(undefined);
        keep.reject?.();
        fixture.detectChanges();
        await fixture.whenStable();
        expect(toggleShowsEnabled('pool-student-practice-toggle')).toBe(true);
        expect(component.settings()?.studentPracticeEnabled).toBe(true);

        pressToggle('pool-student-practice-toggle', 'disable');
        acceptConfirmation();
        fixture.detectChanges();
        await fixture.whenStable();

        expect(access).toHaveBeenLastCalledWith(1, false);
        expect(component.settings()).toEqual(settings);
        expect(toggleShowsEnabled('pool-student-practice-toggle')).toBe(false);
        expect(overnight).not.toHaveBeenCalled();
        expect(build).not.toHaveBeenCalled();
    });

    it('should keep showing student practice off when turning it on fails', async () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(alertService, 'error');
        vi.spyOn(poolService, 'updateStudentPracticeAccess').mockReturnValue(throwError(() => new Error('failed')));
        await fixture.whenStable();

        pressToggle('pool-student-practice-toggle', 'enable');
        await fixture.whenStable();

        expect(toggleShowsEnabled('pool-student-practice-toggle')).toBe(false);
        expect(component.settings()?.studentPracticeEnabled).toBe(false);
        expect(alertService.error).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.settings.saveFailed');
    });

    it.each([
        ['student-practice', 'artemisApp.hyperion.quizQuestionPool.access.disabledDescription'],
        ['overnight', 'artemisApp.hyperion.quizQuestionPool.access.overnightDescription'],
    ])('should describe the %s option through the shared help icon after its title, on hover and on keyboard focus', (option, descriptionKey) => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const icon = byTestId(`pool-${option}-info`);
        const info = icon.querySelector('span[tabindex="0"]') as HTMLElement;

        expect(icon.tagName).toBe('JHI-HELP-ICON');
        expect(icon.previousElementSibling?.id).toBe(`pool-${option}-title`);
        // The description no longer shows as a paragraph of the card.
        expect(element('[data-testid="pool-course-access"] p.text-muted-color')).toBeNull();

        vi.useFakeTimers();
        info.dispatchEvent(new MouseEvent('mouseenter'));
        flushTooltip();
        expect(tooltipText()).toContain(descriptionKey);
        // The tooltip describes the icon while it is shown.
        expect(info.getAttribute('aria-describedby')).toMatch(/^tumaet-ui-tooltip-/);
        info.dispatchEvent(new MouseEvent('mouseleave'));
        flushTooltip();
        expect(tooltipText()).toBeUndefined();

        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab' }));
        info.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
        flushTooltip();
        expect(tooltipText()).toContain(descriptionKey);
        info.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
        flushTooltip();
        expect(tooltipText()).toBeUndefined();
    });

    it('should describe student practice by its current state', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        component.settings.set({ ...settings, studentPracticeEnabled: true });
        fixture.detectChanges();

        expect(hoverTooltip(element('[data-testid="pool-student-practice-info"] span[tabindex="0"]'))).toContain('artemisApp.hyperion.quizQuestionPool.access.enabledDescription');
    });

    it('should schedule overnight generation with practice off and keep showing the stored state when a change fails', async () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(alertService, 'error');
        const schedule = vi
            .spyOn(poolService, 'updateOvernightGeneration')
            .mockReturnValueOnce(of(undefined))
            .mockReturnValueOnce(throwError(() => new Error('failed')));
        const access = vi.spyOn(poolService, 'updateStudentPracticeAccess');
        await fixture.whenStable();

        pressToggle('pool-overnight-toggle', 'enable');
        await fixture.whenStable();
        expect(schedule).toHaveBeenCalledWith(1, true);
        expect(component.settings()).toEqual({ ...settings, poolGenerationEnabled: true });
        expect(toggleShowsEnabled('pool-overnight-toggle')).toBe(true);
        expect(byTestId<HTMLButtonElement>('pool-overnight-toggle-disable').disabled).toBe(false);
        pressToggle('pool-overnight-toggle', 'disable');
        await fixture.whenStable();

        expect(schedule).toHaveBeenLastCalledWith(1, false);
        expect(toggleShowsEnabled('pool-overnight-toggle')).toBe(true);
        expect(component.settings()?.poolGenerationEnabled).toBe(true);
        expect(alertService.error).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.settings.saveFailed');
        expect(access).not.toHaveBeenCalled();
    });

    it('should take only whether practice is open or waits from the answer of a practice update', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const pending = new Subject<PoolSettings>();
        vi.spyOn(poolService, 'updateStudentPracticeAccess').mockReturnValue(pending);
        component.setStudentPractice(true);
        // a refresh reads the settings another instructor stored after the update was sent
        component.settings.set({ ...settings, explanationsEnabled: true, singleChoiceQuestionsPerTenSlides: 30 });

        pending.next({ ...settings, studentPracticeEnabled: false, openStudentPracticeWhenComplete: true });

        expect(component.settings()).toEqual({
            ...settings,
            explanationsEnabled: true,
            singleChoiceQuestionsPerTenSlides: 30,
            studentPracticeEnabled: false,
            openStudentPracticeWhenComplete: true,
        });
    });

    it('should keep course changes independent from a pending practice update', () => {
        const params = new Subject<Record<string, string>>();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true }, params);
        const pending = new Subject<PoolSettings>();
        const access = vi.spyOn(poolService, 'updateStudentPracticeAccess').mockReturnValue(pending);
        params.next({ courseId: '1' });
        component.setStudentPractice(true);
        component.setStudentPractice(true);
        expect(access).toHaveBeenCalledOnce();
        expect(component.isSavingSettings()).toBe(true);

        params.next({ courseId: '2' });
        pending.next({ ...settings, studentPracticeEnabled: true });
        expect(component.isSavingSettings()).toBe(false);
        expect(component.settings()?.studentPracticeEnabled).toBe(false);
    });

    it('should group questions by lecture unit and filter by the selected competency', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });

        expect(component.competencyOptions()).toEqual([
            { id: 9, title: 'Arrays' },
            { id: 10, title: 'Loops' },
        ]);
        expect(component.groups().map((unit) => [unit.id, unit.name, unit.questions.length])).toEqual([
            [90, 'Unit 9', 2],
            [100, 'Unit 10', 1],
        ]);

        component.selectCompetencies([10]);
        expect(poolService.getQuestions).toHaveBeenLastCalledWith(1, { competencyIds: [10], lectureUnitIds: [], page: 0, size: 20 });
        expect(component.groups().map((unit) => unit.id)).toEqual([100]);

        component.selectCompetencies([9, 10]);
        expect(poolService.getQuestions).toHaveBeenLastCalledWith(1, { competencyIds: [9, 10], lectureUnitIds: [], page: 0, size: 20 });
        expect(component.groups()).toHaveLength(2);

        component.selectCompetencies([]);
        expect(component.groups()).toHaveLength(2);
    });

    it('should show every question collapsed at first and expand and collapse them all with one button beside the competency filter', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        fixture.detectChanges();
        const toolbar = byTestId('pool-list-toolbar');
        const toggleAll = () => byTestId('pool-toggle-collapse-all');
        const collapsedOfLists = () =>
            fixture.debugElement
                .queryAll(By.directive(QuizQuestionPoolItemListComponent))
                .map((list) => [...(list.componentInstance as QuizQuestionPoolItemListComponent).collapsedIds()].sort());

        expect(toolbar.querySelector('tumaet-ui-multi-select')).not.toBeNull();
        expect(toolbar.contains(toggleAll())).toBe(true);
        expect(collapsedIds()).toEqual([1, 2, 3]);
        expect(component.allQuestionsCollapsed()).toBe(true);
        expect(toggleAll().textContent).toContain('artemisApp.hyperion.quizQuestionPool.list.expandAll');
        expect(collapsedOfLists()).toEqual([
            [1, 2, 3],
            [1, 2, 3],
        ]);

        toggleAll().click();
        fixture.detectChanges();

        expect(collapsedIds()).toEqual([]);
        expect(component.allQuestionsCollapsed()).toBe(false);
        expect(toggleAll().textContent).toContain('artemisApp.hyperion.quizQuestionPool.list.collapseAll');

        toggleAll().click();
        fixture.detectChanges();

        expect(collapsedIds()).toEqual([1, 2, 3]);
        expect(toggleAll().textContent).toContain('artemisApp.hyperion.quizQuestionPool.list.expandAll');
    });

    it('should unfold a single question on request and let collapse all and expand all override the single choices', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        fixture.detectChanges();
        const [firstList] = fixture.debugElement.queryAll(By.directive(QuizQuestionPoolItemListComponent));

        firstList.triggerEventHandler('toggleCollapsed', 2);
        expect(collapsedIds()).toEqual([1, 3]);
        expect(component.allQuestionsCollapsed()).toBe(false);

        // Not everything is folded, so the button collapses all again, including the question unfolded on its own.
        component.toggleAllQuestionsCollapsed();
        expect(collapsedIds()).toEqual([1, 2, 3]);

        component.toggleAllQuestionsCollapsed();
        expect(collapsedIds()).toEqual([]);
        component.toggleQuestionCollapsed(1);
        expect(collapsedIds()).toEqual([1]);
        expect(component.allQuestionsCollapsed()).toBe(false);

        component.toggleAllQuestionsCollapsed();
        component.toggleQuestionCollapsed(3);
        component.toggleQuestionCollapsed(3);
        expect(collapsedIds()).toEqual([1, 2, 3]);
    });

    it('should collapse questions loaded later until expand all is chosen and offer the button even without a competency filter', () => {
        const all = [question(1, 9, 'Arrays'), question(2, 9, 'Arrays')];
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'getQuestions').mockImplementation(pagesOf(all));
        component.refresh();
        fixture.detectChanges();

        expect(component.competencyOptions()).toHaveLength(1);
        expect(element('#pool-competency-filter')).toBeNull();

        all.push(question(4, 9, 'Arrays'));
        component.refresh();
        fixture.detectChanges();
        expect(collapsedIds()).toEqual([1, 2, 4]);
        expect(component.allQuestionsCollapsed()).toBe(true);

        byTestId('pool-toggle-collapse-all').click();
        all.push(question(5, 9, 'Arrays'));
        component.refresh();
        fixture.detectChanges();

        expect(collapsedIds()).toEqual([]);
    });

    it('should offer no collapse button while no question is listed', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'getQuestions').mockImplementation(pagesOf([]));
        component.refresh();
        fixture.detectChanges();

        expect(component.allQuestionsCollapsed()).toBe(false);
        expect(byTestId('pool-toggle-collapse-all')).toBeNull();
    });

    it('should show the status card and the course options side by side on wide screens, status first, and keep the dialogs out of the column of sections', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        fixture.detectChanges();
        const column = element(':scope > div.flex-col');
        const row = byTestId('pool-status-row');
        const status = row.querySelector('[data-testid="pool-progress-card"]') as HTMLElement;
        const access = row.querySelector('[data-testid="pool-course-access"]') as HTMLElement;

        // Outside the column, the empty hosts of the dialogs add no gap.
        expect(column).not.toBeNull();
        expect(element('jhi-quiz-question-pool-settings-dialog')).not.toBeNull();
        expect(column.querySelector('jhi-quiz-question-pool-settings-dialog, jhi-quiz-question-pool-create-quiz-dialog')).toBeNull();
        for (const card of ['pool-course-access', 'pool-progress-card']) {
            expect(column.querySelector(`[data-testid="${card}"]`)?.classList).toContain('border');
        }
        expect(row.classList).toContain('grid');
        expect(row.classList).toContain('xl:grid-cols-[minmax(0,3fr)_minmax(max-content,2fr)]');
        // The switch rows sit in the middle of the card, which is as high as the status card.
        expect(access.classList).toContain('[&_.tumaet-ui-card-body]:justify-center');
        expect([...row.children]).toEqual([status, access]);
        // Each switch keeps its width and moves below the title when the card is too narrow for both.
        for (const testId of ['pool-student-practice-toggle', 'pool-overnight-toggle']) {
            const toggle = access.querySelector(`[data-testid="${testId}-enable"]`)!.closest('jhi-enabled-toggle')!;
            expect(toggle.classList).toContain('shrink-0');
            expect(toggle.parentElement?.classList).toContain('flex-wrap');
        }
    });

    it('should give the status card the whole width for an editor, who sees no course options', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
        fixture.detectChanges();
        const row = fixture.nativeElement.querySelector('[data-testid="pool-status-row"]') as HTMLElement;

        expect(row.querySelector('[data-testid="pool-course-access"]')).toBeNull();
        expect(row.classList).not.toContain('xl:grid-cols-[minmax(0,3fr)_minmax(max-content,2fr)]');
    });

    it('should keep the old list, dimmed, until the list of the new filters arrives, ignore an older answer and append nothing to the old list', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const all = arrayQuestions(60);
        const filteredPage = new Subject<PoolQuestionPage>();
        const staleList = new Subject<PoolQuestionPage>();
        let answerSlowly = false;
        const listSpy = vi.spyOn(poolService, 'getQuestions').mockImplementation((courseId, listQuery) => {
            if (listQuery.competencyIds?.includes(10)) {
                return filteredPage;
            }
            return answerSlowly ? staleList : pagedOf(all)(courseId, listQuery);
        });
        component.refresh();
        component.loadMoreQuestions();
        expect(component.questions()).toHaveLength(40);
        const list = () => byTestId('pool-question-list');
        const loadedIds = () => component.questions().map((item) => item.id);
        const oldIds = all.slice(0, 40).map((item) => item.id);
        // A refresh with the old filters is still pending when the filters change.
        answerSlowly = true;
        component.refresh();

        component.selectCompetencies([10]);
        fixture.detectChanges();

        expect(loadedIds()).toEqual(oldIds);
        expect(component.pendingFilterChange()).toBeDefined();
        expect(list().getAttribute('aria-busy')).toBe('true');
        expect(list().classList).toContain('opacity-50');
        const callsBefore = listSpy.mock.calls.length;
        component.loadMoreQuestions();
        expect(listSpy.mock.calls).toHaveLength(callsBefore);

        staleList.next(page(all.slice(40, 60), all.length));
        staleList.complete();
        expect(loadedIds()).toEqual(oldIds);
        expect(component.pendingFilterChange()).toBeDefined();

        filteredPage.next(
            page(
                all.slice(0, 20).map((item) => ({ ...item, competencies: [{ id: 10, title: 'Loops' }] })),
                60,
            ),
        );
        filteredPage.complete();
        fixture.detectChanges();

        expect(component.questions()).toHaveLength(20);
        expect(component.pendingFilterChange()).toBeUndefined();
        expect(list().getAttribute('aria-busy')).toBe('false');
        expect(list().classList).not.toContain('opacity-50');
        component.loadMoreQuestions();
        expect(listSpy.mock.calls.at(-1)).toEqual([1, { competencyIds: [10], lectureUnitIds: [], page: 1, size: 20 }]);
    });

    it('should send the selected competencies and lecture units with the next page and with the refresh while a build runs', () => {
        setupWithBuilds();
        const listSpy = vi.spyOn(poolService, 'getQuestions').mockImplementation(pagedOf(arrayQuestions(30)));
        vi.spyOn(poolService, 'getLectureUnits').mockReturnValue(of([lectureUnit(9, 90, 'Unit 9', 30)]));
        component.refresh();
        component.selectCompetencies([9]);
        component.selectLectureUnits([90]);
        expect(component.questions()).toHaveLength(20);

        component.loadMoreQuestions();

        expect(listSpy).toHaveBeenLastCalledWith(1, { competencyIds: [9], lectureUnitIds: [90], page: 1, size: 20 });
        expect(component.questions()).toHaveLength(30);

        vi.mocked(poolService.getProgress).mockReturnValue(of(progressWith({ running: true })));
        component.startBuild();
        listSpy.mockClear();
        vi.advanceTimersByTime(3000);

        expect(listSpy).toHaveBeenCalledExactlyOnceWith(1, { competencyIds: [9], lectureUnitIds: [90], page: 0, size: 40 });
        expect(component.questions()).toHaveLength(30);
    });

    it('should drop the old list when the list of the new filters cannot be loaded', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(alertService, 'error');
        vi.spyOn(poolService, 'getQuestions').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));

        component.selectCompetencies([10]);

        expect(component.questions()).toEqual([]);
        expect(component.pendingFilterChange()).toBeUndefined();
        expect(alertService.error).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.errors.loadFailed');
    });

    it('should load the next page on request and append it', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const all = Array.from({ length: 250 }, (_, index) => question(index + 1, 9, 'Arrays'));
        const listSpy = vi
            .spyOn(poolService, 'getQuestions')
            .mockImplementation((_courseId, query) => of(page(all.slice(query.page * query.size, (query.page + 1) * query.size), all.length)));
        component.refresh();
        expect(component.questions()).toHaveLength(20);
        expect(component.totalQuestionCount()).toBe(250);
        expect(component.remainingQuestions()).toBe(230);

        component.loadMoreQuestions();

        expect(listSpy.mock.calls.at(-1)).toEqual([1, { competencyIds: [], lectureUnitIds: [], page: 1, size: 20 }]);
        expect(component.questions()).toHaveLength(40);
        expect(component.questions().at(-1)?.id).toBe(40);
        expect(component.remainingQuestions()).toBe(210);
    });

    it('should drop the previous course and its polling when the route moves to another course', () => {
        vi.useFakeTimers();
        const params = new Subject<Record<string, string>>();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true }, params.asObservable());
        const progressSpy = vi.spyOn(poolService, 'getProgress').mockReturnValue(of({ ...progress, running: true }));
        params.next({ courseId: '1' });
        component.selectCompetencies([9]);
        component.openSettingsDialog();
        expect(component.courseId()).toBe(1);
        expect(component.questions()).toHaveLength(2);
        expect(component.isRunning()).toBe(true);
        const pollsOfFirstCourse = progressSpy.mock.calls.filter((call) => call[0] === 1).length;

        progressSpy.mockReturnValue(of({ ...progress, running: false }));
        vi.spyOn(poolService, 'getQuestions').mockImplementation(pagesOf([]));
        params.next({ courseId: '2' });
        vi.advanceTimersByTime(6000);

        expect(component.courseId()).toBe(2);
        expect(component.questions()).toEqual([]);
        expect(component.selectedCompetencyIds()).toEqual([]);
        expect(component.settingsDialogVisible()).toBe(false);
        expect(component.isRunning()).toBe(false);
        expect(progressSpy.mock.calls.filter((call) => call[0] === 1)).toHaveLength(pollsOfFirstCourse);
        expect(progressSpy).toHaveBeenCalledWith(2);
    });

    it('should ignore a question list requested during an earlier visit of the same course', () => {
        const params = new Subject<Record<string, string>>();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true }, params.asObservable());
        const earlier = new Subject<PoolQuestionPage>();
        const getQuestions = vi.spyOn(poolService, 'getQuestions').mockReturnValue(earlier.asObservable());
        params.next({ courseId: '1' });
        component.selectCompetencies([9]);
        getQuestions.mockReturnValue(new Subject<PoolQuestionPage>().asObservable());

        params.next({ courseId: '2' });
        params.next({ courseId: '1' });
        // the list of the competency filter of the earlier visit arrives while the course is shown again without filters
        earlier.next(page([question(1, 9, 'Arrays'), question(2, 9, 'Arrays')]));

        expect(component.questions()).toEqual([]);
        expect(component.totalQuestionCount()).toBe(0);
    });

    it('should drop a draw started during an earlier visit of the same course', () => {
        const params = new Subject<Record<string, string>>();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: false }, params.asObservable());
        const response = new Subject<PoolSelection>();
        vi.spyOn(poolService, 'selectQuestions').mockReturnValue(response);
        const offerSpy = vi.spyOn(handoffService, 'offer');
        params.next({ courseId: '1' });
        component.createQuiz({ competencyIds: [9], count: 2 });

        params.next({ courseId: '2' });
        params.next({ courseId: '1' });
        response.next({ questions: questions().slice(0, 2), requested: 2, competencyIdsWithoutQuestions: [] });

        expect(component.courseId()).toBe(1);
        expect(response.observed).toBe(false);
        expect(offerSpy).not.toHaveBeenCalled();
        expect(router.navigate).not.toHaveBeenCalled();
        expect(component.isCreatingQuiz()).toBe(false);
    });

    it('should ignore a late build start and a late settings save of a previous course', () => {
        vi.useFakeTimers();
        const params = new Subject<Record<string, string>>();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true }, params.asObservable());
        const progressSpy = vi.spyOn(poolService, 'getProgress').mockReturnValue(of({ ...progress, running: false }));
        params.next({ courseId: '1' });
        const lateStart = new Subject<{ started: boolean; enqueued: number }>();
        const lateSave = new Subject<PoolSettings>();
        vi.spyOn(poolService, 'startBuild').mockReturnValue(lateStart.asObservable());
        vi.spyOn(poolService, 'updateSettings').mockReturnValue(lateSave.asObservable());
        component.startBuild();
        component.openSettingsDialog();
        component.saveSettings({ ...settings, singleChoiceQuestionsPerTenSlides: 30 });

        params.next({ courseId: '2' });
        const pollsOfFirstCourse = progressSpy.mock.calls.filter((call) => call[0] === 1).length;
        lateStart.next({ started: true, enqueued: 12 });
        lateStart.complete();
        lateSave.next({ ...settings, poolGenerationEnabled: true, singleChoiceQuestionsPerTenSlides: 30 });
        lateSave.complete();
        vi.advanceTimersByTime(6000);

        expect(progressSpy.mock.calls.filter((call) => call[0] === 1)).toHaveLength(pollsOfFirstCourse);
        expect(component.settings()).toEqual(settings);
    });

    it('should neither cancel a build nor save settings of a course that is no longer shown when the confirmation is accepted', () => {
        const params = new Subject<Record<string, string>>();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true }, params.asObservable());
        params.next({ courseId: '1' });
        component.progress.set({ ...progress, running: true });
        const cancelSpy = vi.spyOn(poolService, 'cancelBuild').mockReturnValue(of(undefined));
        const saveSpy = vi.spyOn(poolService, 'updateSettings').mockReturnValue(of(settings));
        const warningSpy = vi.spyOn(alertService, 'warning');
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);

        component.confirmCancelBuild();
        const cancelConfirmation = confirmationService.request(undefined)!;
        params.next({ courseId: '2' });
        expect(confirmationService.request(undefined)).toBeUndefined();
        cancelConfirmation.accept();

        component.progress.set({ ...progress, running: true });
        component.saveSettings({ ...settings, singleChoiceQuestionsPerTenSlides: 30 });
        const saveConfirmation = confirmationService.request(undefined)!;
        params.next({ courseId: '1' });
        saveConfirmation.accept();

        expect(cancelSpy).not.toHaveBeenCalled();
        expect(saveSpy).not.toHaveBeenCalled();
        expect(warningSpy).toHaveBeenCalledTimes(2);
        expect(warningSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.courseChanged');
    });

    it('should keep polling when a progress request fails once', () => {
        vi.useFakeTimers();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'startBuild').mockReturnValue(of({ started: true, enqueued: 12 }));
        const progressSpy = vi.spyOn(poolService, 'getProgress');
        progressSpy
            .mockReturnValueOnce(throwError(() => new Error('network')))
            .mockReturnValueOnce(of({ ...progress, running: true }))
            .mockReturnValueOnce(of({ ...progress, running: false }));

        component.startBuild();
        vi.advanceTimersByTime(3000);
        expect(component.isRunning()).toBe(false);
        vi.advanceTimersByTime(3000);
        expect(component.isRunning()).toBe(true);
        vi.advanceTimersByTime(3000);
        expect(component.isRunning()).toBe(false);
        const callsAfterStop = progressSpy.mock.calls.length;
        vi.advanceTimersByTime(6000);

        expect(progressSpy.mock.calls.length).toBe(callsAfterStop);
    });

    it('should skip poll ticks while a progress request is pending and replace one that times out', () => {
        vi.useFakeTimers();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'startBuild').mockReturnValue(of({ started: true, enqueued: 12 }));
        const slow = new Subject<PoolProgress>();
        const hung = new Subject<PoolProgress>();
        const progressSpy = vi.spyOn(poolService, 'getProgress').mockReturnValueOnce(slow.asObservable()).mockReturnValueOnce(hung.asObservable());
        component.startBuild();
        const callsAtStart = progressSpy.mock.calls.length;

        vi.advanceTimersByTime(6000);
        expect(progressSpy.mock.calls.length).toBe(callsAtStart + 1);
        slow.next({ ...progress, running: true });
        slow.complete();
        expect(component.isRunning()).toBe(true);

        vi.advanceTimersByTime(3000);
        expect(progressSpy.mock.calls.length).toBe(callsAtStart + 2);
        vi.advanceTimersByTime(9000);
        expect(progressSpy.mock.calls.length).toBe(callsAtStart + 2);
        vi.advanceTimersByTime(3000);
        expect(progressSpy.mock.calls.length).toBe(callsAtStart + 3);
    });

    it('should reuse the rendered groups when a page is appended or a refresh returns the same questions', () => {
        setupWithBuilds(0);
        const all = arrayQuestions(30);
        vi.spyOn(poolService, 'getQuestions').mockImplementation(pagedOf(all));
        component.refresh();
        fixture.detectChanges();
        const group = () => byTestId('pool-unit-90');
        const list = () => fixture.debugElement.query(By.directive(QuizQuestionPoolItemListComponent)).componentInstance;
        const renderedGroup = group();
        const renderedList = list();

        component.loadMoreQuestions();
        fixture.detectChanges();
        expect(component.questions()).toHaveLength(30);
        expect(group()).toBe(renderedGroup);
        expect(list()).toBe(renderedList);

        vi.mocked(poolService.getProgress).mockReturnValue(of(progressWith({ running: true })));
        component.startBuild();
        vi.advanceTimersByTime(3000);
        fixture.detectChanges();
        expect(component.questions().map((item) => item.id)).toEqual(all.map((item) => item.id));
        expect(group()).toBe(renderedGroup);
        expect(list()).toBe(renderedList);
    });

    it('should keep the loaded questions that a running build pushed beyond the refreshed range instead of dropping them', () => {
        setupWithBuilds(0);
        // more questions than the refreshes reload, so that questions remain beyond the refreshed range
        const pool = arrayQuestions(45);
        const listSpy = vi.spyOn(poolService, 'getQuestions').mockImplementation(pagedOf(pool));
        component.refresh();
        vi.mocked(poolService.getProgress).mockReturnValue(of(progressWith({ running: true })));
        // the build accepted question 100 within the loaded range, which pushes question 20 out of the reloaded twenty
        pool.splice(1, 0, question(100, 9, 'Arrays'));

        component.startBuild();
        vi.advanceTimersByTime(3000);

        expect(component.questions().map((item) => item.id)).toEqual([1, 100, ...Array.from({ length: 18 }, (_, index) => index + 2), 20]);

        // the next refresh reloads as many questions as are loaded, rounded up to whole pages, and a question missing before the last one is gone
        pool.splice(
            pool.findIndex((item) => item.id === 5),
            1,
        );
        vi.advanceTimersByTime(3000);
        expect(listSpy).toHaveBeenLastCalledWith(1, { competencyIds: [], lectureUnitIds: [], page: 0, size: 40 });
        expect(component.questions().map((item) => item.id)).not.toContain(5);
        expect(component.questions().map((item) => item.id)).toContain(20);
    });

    it('should drop the questions loaded beyond the refresh limit once the pool changed, so that the next page loads a question the build added among them', () => {
        setupWithBuilds(0);
        const pool = arrayQuestions(600);
        const listSpy = vi.spyOn(poolService, 'getQuestions').mockImplementation(pagedOf(pool));
        component.refresh();
        for (let page = 1; page < 26; page++) {
            component.loadMoreQuestions();
        }
        expect(component.questions()).toHaveLength(520);
        vi.mocked(poolService.getProgress).mockReturnValue(of(progressWith({ running: true })));
        const ids = () => component.questions().map((item) => item.id);

        // while the pool is unchanged, the questions beyond the 500 a refresh reloads stay
        component.startBuild();
        vi.advanceTimersByTime(3000);
        expect(listSpy).toHaveBeenLastCalledWith(1, { competencyIds: [], lectureUnitIds: [], page: 0, size: 500 });
        expect(component.questions()).toHaveLength(520);

        // the build accepted question 1000 at position 510, beyond the refreshed range: the questions beyond it go
        pool.splice(509, 0, question(1000, 9, 'Arrays'));
        vi.advanceTimersByTime(3000);
        expect(component.questions()).toHaveLength(500);

        // the next page starts right after the refreshed range, so it holds the new question
        component.loadMoreQuestions();
        expect(listSpy).toHaveBeenLastCalledWith(1, { competencyIds: [], lectureUnitIds: [], page: 25, size: 20 });
        expect(ids()[509]).toBe(1000);
    });

    it('should drop the loaded questions a refresh that holds the whole pool lacks, such as those of a unit the build deleted', () => {
        setupWithBuilds(0);
        const loaded = [question(1, 9, 'Arrays'), question(2, 10, 'Loops')];
        const listSpy = vi.spyOn(poolService, 'getQuestions').mockReturnValue(of(page(loaded)));
        component.refresh();
        vi.mocked(poolService.getProgress).mockReturnValue(of(progressWith({ running: true })));
        listSpy.mockReturnValue(of(page([loaded[0]])));

        component.startBuild();
        vi.advanceTimersByTime(3000);

        expect(component.questions().map((item) => item.id)).toEqual([1]);
    });

    it('should keep polling until the final question list arrives', () => {
        vi.useFakeTimers();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'startBuild').mockReturnValue(of({ started: true, enqueued: 12 }));
        const progressSpy = vi.spyOn(poolService, 'getProgress').mockReturnValue(of({ ...progress, running: false }));
        let failedOnce = false;
        const questionsSpy = vi.spyOn(poolService, 'getQuestions').mockImplementation(() => {
            if (!failedOnce) {
                failedOnce = true;
                return throwError(() => new Error('network'));
            }
            return of(page(questions()));
        });
        component.startBuild();
        const progressCallsAtStart = progressSpy.mock.calls.length;
        const questionCallsAtStart = questionsSpy.mock.calls.length;

        vi.advanceTimersByTime(3000);
        expect(questionsSpy.mock.calls.length).toBe(questionCallsAtStart + 1);
        vi.advanceTimersByTime(3000);
        expect(questionsSpy.mock.calls.length).toBe(questionCallsAtStart + 2);
        expect(progressSpy.mock.calls.length).toBe(progressCallsAtStart + 2);
        vi.advanceTimersByTime(6000);

        expect(progressSpy.mock.calls.length).toBe(progressCallsAtStart + 2);
    });

    it('should keep polling while the course waits for its next overnight turn and reload the questions only while it is built', () => {
        vi.useFakeTimers();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const progressSpy = vi
            .spyOn(poolService, 'getProgress')
            .mockReturnValueOnce(of({ ...progress, overnightCoursesAhead: 2 }))
            .mockReturnValueOnce(of({ ...progress, overnightCoursesAhead: 1 }))
            .mockReturnValueOnce(of({ ...progress, running: true }))
            .mockReturnValueOnce(of({ ...progress, overnightCoursesAhead: 0 }))
            .mockReturnValueOnce(of({ ...progress, overnightCoursesAhead: 0 }))
            .mockReturnValue(of(progress));
        const questionsSpy = vi.spyOn(poolService, 'getQuestions');
        const questionCalls = () => questionsSpy.mock.calls.length;

        component.loadPool(1);
        const afterLoad = questionCalls();

        // waiting, one course ahead: only the place in the queue changes
        vi.advanceTimersByTime(3000);
        expect(component.progress()?.overnightCoursesAhead).toBe(1);
        expect(questionCalls()).toBe(afterLoad);
        // the course's turn
        vi.advanceTimersByTime(3000);
        expect(component.isRunning()).toBe(true);
        expect(questionCalls()).toBe(afterLoad + 1);
        // the turn ended with questions left: the list is reloaded once, then the course waits again
        vi.advanceTimersByTime(3000);
        expect(questionCalls()).toBe(afterLoad + 2);
        vi.advanceTimersByTime(3000);
        expect(questionCalls()).toBe(afterLoad + 2);
        // the run is over: the final list is loaded and polling ends
        vi.advanceTimersByTime(3000);
        expect(questionCalls()).toBe(afterLoad + 3);
        const pollsAtEnd = progressSpy.mock.calls.length;
        vi.advanceTimersByTime(9000);

        expect(progressSpy.mock.calls.length).toBe(pollsAtEnd);
    });

    it('should ignore a progress response requested before another build started', () => {
        vi.useFakeTimers();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'startBuild').mockReturnValue(of({ started: true, enqueued: 3 }));
        const delayed = new Subject<PoolProgress>();
        const progressSpy = vi.spyOn(poolService, 'getProgress').mockReturnValue(delayed.asObservable());
        component.startBuild();
        vi.advanceTimersByTime(3000);

        component.startBuild();
        delayed.next({ ...progress, running: false });
        delayed.complete();

        expect(component.isRunning()).toBe(false);
        progressSpy.mockClear();
        progressSpy.mockReturnValue(of({ ...progress, running: true }));
        vi.advanceTimersByTime(3000);

        expect(progressSpy).toHaveBeenCalledOnce();
        expect(component.isRunning()).toBe(true);
    });

    it('should keep polling for a build started while the final question list of the previous build is pending', () => {
        vi.useFakeTimers();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const progressSpy = vi.spyOn(poolService, 'getProgress').mockReturnValue(of({ ...progress, running: true }));
        vi.spyOn(poolService, 'startBuild').mockReturnValue(of({ started: true, enqueued: 3 }));
        component.startBuild();
        vi.advanceTimersByTime(3000);

        const finalList = new Subject<PoolQuestionPage>();
        vi.spyOn(poolService, 'getQuestions').mockReturnValue(finalList.asObservable());
        progressSpy.mockReturnValue(of({ ...progress, running: false }));
        vi.advanceTimersByTime(3000);

        component.startBuild();
        finalList.next(page(questions()));
        finalList.complete();

        vi.spyOn(poolService, 'getQuestions').mockImplementation(pagesOf(questions()));
        progressSpy.mockClear();
        progressSpy.mockReturnValue(of({ ...progress, running: true }));
        vi.advanceTimersByTime(3000);

        expect(progressSpy).toHaveBeenCalledOnce();
        expect(component.isRunning()).toBe(true);
    });

    it('should measure a running build by its judged and failed items', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });

        component.progress.set({ ...progress, running: true, judged: 4, failed: 1 });
        expect(component.plannedCount()).toBe(10);
        expect(component.progressPercent()).toBe(50);
        component.progress.set({ ...progress, running: true, total: 0 });
        expect(component.progressPercent()).toBe(0);
    });

    it('should measure an idle pool against the questions it holds after the next build', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        component.plan.set({ planned: 40, missing: 30 });
        fixture.detectChanges();

        expect(component.plannedCount()).toBe(40);
        expect(component.progressPercent()).toBe(25);
        // the next build adds the missing questions and retries the planned ones that are not accepted
        expect(component.missingInNextBuild()).toBe(33);
        expect(progress.accepted + component.missingInNextBuild()).toBe(component.plannedCount());
        expect(fixture.nativeElement.querySelector('[data-testid="pool-next-build-missing"]')).not.toBeNull();

        component.plan.set({ planned: 4, missing: 0 });
        expect(component.plannedCount()).toBe(10);
        expect(component.progressPercent()).toBe(100);
        expect(component.missingInNextBuild()).toBe(3);
        expect(progress.accepted + component.missingInNextBuild()).toBe(component.plannedCount());

        component.plan.set({ planned: 40, missing: 30 });
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="pool-next-build-missing"]')).not.toBeNull();

        component.progress.set({ ...progress, running: true });
        fixture.detectChanges();

        expect(component.plannedCount()).toBe(10);
        expect(component.missingInNextBuild()).toBe(0);
        expect(fixture.nativeElement.querySelector('[data-testid="pool-next-build-missing"]')).toBeNull();
    });

    it('should name the courses ahead in the running overnight run, or the next overnight run while overnight generation is on and questions are missing', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const next = '2026-12-06T21:00:00Z';
        const queued = () => byTestId('pool-overnight-queued');
        const nextRun = () => byTestId('pool-next-overnight-build');
        component.settings.set({ ...settings, poolGenerationEnabled: true });
        component.plan.set({ planned: 40, missing: 30 });
        component.progress.set(progressWith({ nextOvernightBuild: next }));
        fixture.detectChanges();

        expect(component.nextOvernightBuild()).toBe(next);
        expect(nextRun()?.textContent).toContain('artemisApp.hyperion.quizQuestionPool.progress.nextOvernightBuild');
        expect(queued()).toBeNull();

        component.progress.set(progressWith({ nextOvernightBuild: next, overnightCoursesAhead: 0 }));
        fixture.detectChanges();

        expect(component.nextOvernightBuild()).toBeUndefined();
        expect(queued()?.getAttribute('jhiTranslate')).toBe('artemisApp.hyperion.quizQuestionPool.progress.overnightQueued');
        expect(nextRun()).toBeNull();

        component.progress.set(progressWith({ nextOvernightBuild: next }));
        component.plan.set({ planned: 10, missing: 0 });
        // the next run retries the questions that are not accepted yet
        expect(component.nextOvernightBuild()).toBe(next);
        component.progress.set(progressWith({ accepted: 10, rejected: 0, failed: 0, toRetry: 0, nextOvernightBuild: next }));
        expect(component.nextOvernightBuild()).toBeUndefined();

        component.plan.set({ planned: 40, missing: 30 });
        component.settings.set({ ...settings, poolGenerationEnabled: false });
        expect(component.nextOvernightBuild()).toBeUndefined();

        component.settings.set({ ...settings, poolGenerationEnabled: true });
        component.progress.set(progressWith({ running: true, nextOvernightBuild: next }));
        fixture.detectChanges();
        expect(component.nextOvernightBuild()).toBeUndefined();
        expect(nextRun()).toBeNull();
    });

    it('should reload the plan once a build ends and after settings are saved', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const planSpy = vi.spyOn(poolService, 'getPlan').mockReturnValue(of({ planned: 20, missing: 0 }));
        component.progress.set({ ...progress, running: true });
        vi.spyOn(poolService, 'getProgress').mockReturnValue(of({ ...progress, running: false }));

        component.refresh();

        expect(planSpy).toHaveBeenCalledWith(1);
        expect(component.plan()).toEqual({ planned: 20, missing: 0 });

        planSpy.mockClear();
        vi.spyOn(poolService, 'updateSettings').mockReturnValue(of(settings));
        component.saveSettings(settings);

        expect(planSpy).toHaveBeenCalledWith(1);
    });

    it('should start a build, report the added questions and poll until the build ends', () => {
        vi.useFakeTimers();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'startBuild').mockReturnValue(of({ started: true, enqueued: 12 }));
        const successSpy = vi.spyOn(alertService, 'success');
        const progressSpy = vi.spyOn(poolService, 'getProgress');
        progressSpy.mockReturnValueOnce(of({ ...progress, running: true })).mockReturnValueOnce(of({ ...progress, running: false }));

        component.startBuild();
        const pollsAtStart = progressSpy.mock.calls.length;

        expect(successSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.progress.started', { count: 12 });

        vi.advanceTimersByTime(3000);
        expect(progressSpy.mock.calls.length).toBe(pollsAtStart + 1);
        expect(component.isRunning()).toBe(true);

        vi.advanceTimersByTime(3000);
        expect(component.isRunning()).toBe(false);
        vi.advanceTimersByTime(6000);
        expect(progressSpy.mock.calls.length).toBe(pollsAtStart + 2);
    });

    it('should cancel a running build after confirmation and leave the cancelling state once the build has stopped', () => {
        vi.useFakeTimers();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const cancelSpy = vi.spyOn(poolService, 'cancelBuild').mockReturnValue(of(undefined));
        const successSpy = vi.spyOn(alertService, 'success');
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
        component.progress.set({ ...progress, running: true });

        component.confirmCancelBuild();
        expect(cancelSpy).not.toHaveBeenCalled();
        confirmationService.request(undefined)!.accept();

        expect(cancelSpy).toHaveBeenCalledWith(1);
        expect(component.isCancelling()).toBe(true);
        expect(successSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.progress.cancelRequested');

        vi.advanceTimersByTime(3000);

        expect(component.isCancelling()).toBe(false);
        expect(component.isRunning()).toBe(false);
    });

    it('should explain a cancel request that finds no running build', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'cancelBuild').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
        const warningSpy = vi.spyOn(alertService, 'warning');
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
        component.progress.set({ ...progress, running: true });

        component.confirmCancelBuild();
        confirmationService.request(undefined)!.accept();

        expect(warningSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.progress.cancelNotRunning');
        expect(component.isCancelling()).toBe(false);
    });

    it('should warn when a build is already running', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'startBuild').mockReturnValue(of({ started: false, enqueued: 0 }));
        const warningSpy = vi.spyOn(alertService, 'warning');

        component.startBuild();

        expect(warningSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.progress.alreadyRunning');
        component.ngOnDestroy();
        expect(component.isRunning()).toBe(false);
    });

    it('should report a failed build start', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'startBuild').mockReturnValue(throwError(() => new Error('boom')));
        const errorSpy = vi.spyOn(alertService, 'error');

        component.startBuild();

        expect(errorSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.progress.buildFailed');
        expect(component.isStartingBuild()).toBe(false);
    });

    it('should reload the progress instead of adding its own alert when the server has no model configured', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'startBuild').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
        const progressSpy = vi.spyOn(poolService, 'getProgress').mockReturnValue(of({ ...progress, modelConfigured: false }));
        const errorSpy = vi.spyOn(alertService, 'error');

        component.startBuild();
        fixture.detectChanges();

        expect(errorSpy).not.toHaveBeenCalled();
        expect(progressSpy).toHaveBeenCalledWith(1);
        expect(component.isModelMissing()).toBe(true);
        expect(fixture.nativeElement.querySelector('[data-testid="pool-model-missing"]')).not.toBeNull();
    });

    it('should show the progress bar, the generated against the planned questions in one sentence without failures and the build state in the status card', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        interpolateStatus();
        component.progress.set(progressWith({ accepted: 6 }));
        fixture.detectChanges();
        const card = byTestId('pool-progress-card');

        expect(card.querySelector('tumaet-ui-progress-bar')).not.toBeNull();
        expect(card.querySelector('dl')).toBeNull();
        expect(card.querySelector('[data-testid="pool-progress-generated"]')?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
            `6 / ${component.plannedCount()} questions generated.`,
        );
        expect(card.textContent).toContain('artemisApp.hyperion.quizQuestionPool.progress.idle');
    });

    it('sets up an empty course with its saved generation parameters, starts the first build and opens practice only once the pool is complete', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const overnight = vi.spyOn(poolService, 'updateOvernightGeneration').mockReturnValue(of(undefined));
        const pending = new Subject<PoolSettings>();
        // Without a question in use, the server lets practice wait for the first complete pool.
        const access = vi.spyOn(poolService, 'updateStudentPracticeAccess').mockReturnValue(pending);
        const waiting = { ...settings, openStudentPracticeWhenComplete: true, poolGenerationEnabled: true };
        // The page reads the stored settings again once the build it polls has ended.
        vi.mocked(poolService.getSettings).mockReturnValue(of(waiting));
        const saveParameters = vi.spyOn(poolService, 'updateSettings');
        const build = vi.spyOn(poolService, 'startBuild').mockReturnValue(of({ started: true, enqueued: 24 }));
        component.progress.set(progressWith({ total: 0 }));
        component.plan.set({ planned: 24, missing: 24 });
        const unit = lectureUnit(1, 7, 'Sorting', 0);
        component.lectureUnits.set([unit, { ...unit, competencyId: 2 }, { ...unit, lectureUnitId: 8, excluded: true }]);
        fixture.detectChanges();

        expect(byTestId('pool-setup-estimate').textContent?.trim()).toBe('24');
        expect(byTestId('pool-setup-sources').textContent?.trim()).toBe('1');
        expect(component.lectureUnitCount()).toBe(2);
        byTestId('pool-setup-button').click();
        component.setupSmartQuizzes();
        expect(overnight).toHaveBeenCalledExactlyOnceWith(1, true);
        expect(access).toHaveBeenCalledExactlyOnceWith(1, true, true);
        expect(build).not.toHaveBeenCalled();
        pending.next(waiting);
        pending.complete();
        fixture.detectChanges();

        expect(build).toHaveBeenCalledExactlyOnceWith(1);
        expect(component.settings()).toEqual(waiting);
        expect(saveParameters).not.toHaveBeenCalled();
        expect(byTestId('pool-setup')).toBeNull();
    });

    it('should keep the settings a refresh read during setup and take only the course options from what setup stored', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'updateOvernightGeneration').mockReturnValue(of(undefined));
        const stored = { ...settings, singleChoiceQuestionsPerTenSlides: 10, openStudentPracticeWhenComplete: true, poolGenerationEnabled: true };
        vi.spyOn(poolService, 'updateStudentPracticeAccess').mockReturnValue(of(stored));
        const build = new Subject<{ started: boolean; enqueued: number }>();
        vi.spyOn(poolService, 'startBuild').mockReturnValue(build);
        component.progress.set(progressWith({ total: 0 }));
        component.plan.set({ planned: 24, missing: 24 });
        fixture.detectChanges();

        component.setupSmartQuizzes();
        // a refresh reads the settings after setup stored the course options and before the build answers; a later read is still under way
        const refreshed = { ...stored, singleChoiceQuestionsPerTenSlides: 30 };
        vi.mocked(poolService.getSettings).mockReturnValue(new Subject<PoolSettings>());
        component.settings.set(refreshed);
        build.next({ started: true, enqueued: 24 });
        build.complete();

        expect(component.settings()).toEqual(refreshed);
    });

    it('should keep the course options a refresh read after setup stored them, such as overnight generation another instructor turned off', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'updateOvernightGeneration').mockReturnValue(of(undefined));
        const stored = { ...settings, openStudentPracticeWhenComplete: true, poolGenerationEnabled: true };
        vi.spyOn(poolService, 'updateStudentPracticeAccess').mockReturnValue(of(stored));
        const build = new Subject<{ started: boolean; enqueued: number }>();
        vi.spyOn(poolService, 'startBuild').mockReturnValue(build);
        component.progress.set(progressWith({ total: 0 }));
        component.plan.set({ planned: 24, missing: 24 });
        fixture.detectChanges();

        component.setupSmartQuizzes();
        const turnedOff = { ...stored, poolGenerationEnabled: false };
        vi.mocked(poolService.getSettings).mockReturnValue(of(turnedOff));
        component.refresh();
        build.next({ started: true, enqueued: 24 });
        build.complete();

        expect(component.settings()).toEqual(turnedOff);
    });

    it('should take the course options setup stored when a refresh read after them fails', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'updateOvernightGeneration').mockReturnValue(of(undefined));
        const stored = { ...settings, openStudentPracticeWhenComplete: true, poolGenerationEnabled: true };
        vi.spyOn(poolService, 'updateStudentPracticeAccess').mockReturnValue(of(stored));
        const build = new Subject<{ started: boolean; enqueued: number }>();
        vi.spyOn(poolService, 'startBuild').mockReturnValue(build);
        component.progress.set(progressWith({ total: 0 }));
        component.plan.set({ planned: 24, missing: 24 });
        fixture.detectChanges();

        component.setupSmartQuizzes();
        vi.mocked(poolService.getSettings).mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
        component.refresh();
        build.next({ started: true, enqueued: 24 });
        build.complete();

        expect(component.settings()?.poolGenerationEnabled).toBe(true);
        expect(component.settings()?.openStudentPracticeWhenComplete).toBe(true);
    });

    it('should show practice that the server lets wait for the first complete pool as enabled with a note, and stop waiting without asking when it is turned off', async () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const waiting = { ...settings, openStudentPracticeWhenComplete: true };
        const access = vi.spyOn(poolService, 'updateStudentPracticeAccess').mockReturnValueOnce(of(waiting)).mockReturnValueOnce(of(settings));
        const note = () => byTestId('pool-student-practice-pending');
        await fixture.whenStable();

        pressToggle('pool-student-practice-toggle', 'enable');

        expect(component.settings()).toEqual(waiting);
        expect(toggleShowsEnabled('pool-student-practice-toggle')).toBe(true);
        expect(note().textContent).toContain('artemisApp.hyperion.quizQuestionPool.access.opensWhenComplete');

        // the settings read again show that practice still waits
        vi.mocked(poolService.getSettings).mockReturnValue(of(waiting));
        pressToggle('pool-student-practice-toggle', 'disable');

        expect(confirmations().request(undefined)).toBeUndefined();
        expect(access).toHaveBeenLastCalledWith(1, false);
        expect(component.settings()).toEqual(settings);
        expect(toggleShowsEnabled('pool-student-practice-toggle')).toBe(false);
        expect(note()).toBeNull();

        component.settings.set({ ...settings, studentPracticeEnabled: true });
        fixture.detectChanges();

        expect(toggleShowsEnabled('pool-student-practice-toggle')).toBe(true);
        expect(note()).toBeNull();
    });

    it('should ask before turning off practice shown as waiting that a build opened since the settings were read', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const access = vi.spyOn(poolService, 'updateStudentPracticeAccess').mockReturnValue(of(settings));
        component.settings.set({ ...settings, openStudentPracticeWhenComplete: true });
        const opened = { ...settings, studentPracticeEnabled: true };
        vi.mocked(poolService.getSettings).mockReturnValue(of(opened));

        component.setStudentPractice(false);

        expect(component.settings()).toEqual(opened);
        expect(access).not.toHaveBeenCalled();
        acceptConfirmation();
        expect(access).toHaveBeenCalledExactlyOnceWith(1, false);
    });

    it('offers only setup and the generation settings before setup, without separate switches or a one-time build, and says that setup opens practice once the pool is complete', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        showEmptyCourse();
        fixture.detectChanges();

        expect(byTestId('pool-setup-button')).not.toBeNull();
        expect(byTestId('pool-settings-button')).not.toBeNull();
        expect(byTestId('pool-manual-options')).toBeNull();
        expect(byTestId('pool-manual-build-button')).toBeNull();
        expect(byTestId('pool-course-access')).toBeNull();
        expect(element('jhi-enabled-toggle')).toBeNull();
        expect(byTestId('pool-setup').textContent).toContain('artemisApp.hyperion.quizQuestionPool.setup.effects');
    });

    describe('student practice while only reviewed questions are used', () => {
        it('should neither show a stored request to open practice as waiting nor explain it, since no build opens practice then', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
            component.settings.set({ ...settings, openStudentPracticeWhenComplete: true, onlyReviewedQuestions: true });
            fixture.detectChanges();

            expect(component.practiceWaitsForPool()).toBe(false);
            expect(toggleShowsEnabled('pool-student-practice-toggle')).toBe(false);
            expect(byTestId('pool-student-practice-pending')).toBeNull();

            // once the course uses every question again, the stored request waits for the first complete pool as before
            component.settings.set({ ...settings, openStudentPracticeWhenComplete: true });
            fixture.detectChanges();

            expect(toggleShowsEnabled('pool-student-practice-toggle')).toBe(true);
            expect(byTestId('pool-student-practice-pending')).not.toBeNull();
        });

        it('should open practice by hand at once, also while a stored request would otherwise show it as waiting', async () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
            const access = vi.spyOn(poolService, 'updateStudentPracticeAccess').mockReturnValue(of({ ...settings, onlyReviewedQuestions: true, studentPracticeEnabled: true }));
            component.settings.set({ ...settings, openStudentPracticeWhenComplete: true, onlyReviewedQuestions: true });
            fixture.detectChanges();
            await fixture.whenStable();

            pressToggle('pool-student-practice-toggle', 'enable');

            expect(access).toHaveBeenCalledExactlyOnceWith(1, true);
            expect(component.settings()?.studentPracticeEnabled).toBe(true);
            expect(toggleShowsEnabled('pool-student-practice-toggle')).toBe(true);
            expect(byTestId('pool-student-practice-pending')).toBeNull();
        });

        it('should not load the settings again when a build ends, since no build opens practice then', () => {
            setupWithBuilds();
            component.settings.set({ ...settings, openStudentPracticeWhenComplete: true, onlyReviewedQuestions: true });
            const progressSpy = vi.mocked(poolService.getProgress).mockReturnValue(of(progressWith({ running: true })));
            component.startBuild();
            vi.advanceTimersByTime(3000);
            vi.mocked(poolService.getSettings).mockClear();

            progressSpy.mockReturnValue(of(progress));
            vi.advanceTimersByTime(3000);

            expect(poolService.getSettings).not.toHaveBeenCalled();
            expect(component.settings()?.studentPracticeEnabled).toBe(false);
        });

        it('should say before setup that practice does not open by itself', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
            showEmptyCourse();
            component.settings.set({ ...settings, onlyReviewedQuestions: true });
            fixture.detectChanges();

            expect(byTestId('pool-setup-effects').textContent).toContain('artemisApp.hyperion.quizQuestionPool.setup.effectsOnlyReviewed');
        });
    });

    it('loads the settings again when a build ends while practice waits for the first complete pool, so that the opened practice shows', () => {
        setupWithBuilds();
        component.settings.set({ ...settings, openStudentPracticeWhenComplete: true });
        const progressSpy = vi.mocked(poolService.getProgress).mockReturnValue(of(progressWith({ running: true })));
        component.startBuild();
        vi.advanceTimersByTime(3000);
        vi.mocked(poolService.getSettings).mockClear();
        vi.mocked(poolService.getSettings).mockReturnValue(of({ ...settings, studentPracticeEnabled: true }));

        progressSpy.mockReturnValue(of(progress));
        vi.advanceTimersByTime(3000);

        expect(poolService.getSettings).toHaveBeenCalledExactlyOnceWith(1);
        expect(component.settings()?.studentPracticeEnabled).toBe(true);
        expect(component.settings()?.openStudentPracticeWhenComplete).toBe(false);
    });

    it('keeps the ordinary build controls for a pool that was built before and is empty again', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        component.progress.set(progressWith({ total: 0, built: true }));
        fixture.detectChanges();

        expect(component.needsSetup()).toBe(false);
        expect(byTestId('pool-setup')).toBeNull();
        expect(byTestId('pool-progress-empty')).not.toBeNull();
    });

    it('waits for the new plan after changing question counts before offering setup', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        component.progress.set({ ...progress, total: 0 });
        component.plan.set({ planned: 12, missing: 12 });
        const updated = { ...settings, singleChoiceQuestionsPerTenSlides: 5 };
        vi.spyOn(poolService, 'updateSettings').mockReturnValue(of(updated));
        const pending = new Subject<{ planned: number; missing: number }>();
        vi.mocked(poolService.getPlan).mockReturnValue(pending);
        component.saveSettings(updated);
        fixture.detectChanges();
        const button = fixture.nativeElement.querySelector('[data-testid="pool-setup-button"]');
        expect(button.disabled).toBe(true);
        expect(fixture.nativeElement.querySelector('[data-testid="pool-setup-estimate"]')).toBeNull();
        pending.next({ planned: 6, missing: 6 });
        fixture.detectChanges();
        expect(button.disabled).toBe(false);
        expect(fixture.nativeElement.querySelector('[data-testid="pool-setup-estimate"]').textContent.trim()).toBe('6');
    });

    describe('setup card', () => {
        const unit = (id: number, atlasReadable = true): PoolUnlinkedUnit => ({ lectureUnitId: id, name: `Unit ${id}`, lectureTitle: 'Lecture', atlasReadable });
        const withoutCompetencies: PoolSetupMaterial = { competencyCount: 0, unitsWithMaterial: 3, unlinkedUnits: [unit(41), unit(42), unit(43, false)] };
        const partlyUnlinked: PoolSetupMaterial = { competencyCount: 2, unitsWithMaterial: 5, unlinkedUnits: [unit(41), unit(42, false)] };
        const success: CompetencyOrchestrationResult = { status: CompetencyOrchestrationStatus.Success };

        /** Shows the setup card of a course with the given material and plan, with Atlas's AI features available or not. */
        function showSetup(material: PoolSetupMaterial, options: { atlas?: boolean; missing?: number; agentToggle?: boolean } = {}): void {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
            const atlas = options.atlas ?? false;
            vi.spyOn(TestBed.inject(ProfileService), 'isModuleFeatureActive').mockImplementation(
                (feature) => atlas && (feature === MODULE_FEATURE_ATLAS || feature === MODULE_FEATURE_ATLASLLM),
            );
            TestBed.inject(FeatureToggleService).initializeFeatureToggles(options.agentToggle === false ? [] : [FeatureToggle.AtlasAgent]);
            component.progress.set(progressWith({ total: 0 }));
            const missing = options.missing ?? 0;
            component.plan.set({ planned: missing, missing });
            component.setupMaterial.set(material);
            fixture.detectChanges();
        }

        const text = (testId: string): string => byTestId(testId)?.textContent ?? '';

        it('keeps the general message and the link to the lectures when no lecture unit has material', () => {
            showSetup({ competencyCount: 2, unitsWithMaterial: 0, unlinkedUnits: [] }, { atlas: true });

            expect(component.setupGap()).toBe('noMaterial');
            expect(text('pool-setup-no-material')).toContain('artemisApp.hyperion.quizQuestionPool.setup.noMaterial');
            expect(element('[data-testid="pool-setup-no-material"] a').getAttribute('href')).toBe('/course-management/1/lectures');
            expect(byTestId('pool-setup-link-units')).toBeNull();
        });

        it('asks for competencies when units have material but the course has none, and links to competency management', () => {
            const translate = vi.spyOn(MockTranslateService.prototype, 'get');
            showSetup(withoutCompetencies);

            expect(component.setupGap()).toBe('noCompetencies');
            expect(text('pool-setup-gap')).toContain('artemisApp.hyperion.quizQuestionPool.setup.noCompetencies');
            expect(translate).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.setup.noCompetencies', { count: 3 });
            expect(byTestId('pool-setup-create-competencies').getAttribute('href')).toBe('/course-management/1/competency-management');
            expect(byTestId('pool-setup-link-lectures')).toBeNull();
            expect(byTestId('pool-setup-link-atlas')).toBeNull();
            expect(byTestId('pool-setup-no-material')).toBeNull();
        });

        it('names the units no competency links and links to the lectures when the course has competencies', () => {
            const translate = vi.spyOn(MockTranslateService.prototype, 'get');
            showSetup(partlyUnlinked);

            expect(component.setupGap()).toBe('unlinkedUnits');
            expect(text('pool-setup-unlinked')).toContain('Unit 41 (Lecture)');
            expect(text('pool-setup-unlinked')).toContain('Unit 42 (Lecture)');
            expect(translate).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.setup.unlinkedUnits', { count: 2 });
            expect(byTestId('pool-setup-link-lectures').getAttribute('href')).toBe('/course-management/1/lectures');
            expect(byTestId('pool-setup-create-competencies')).toBeNull();
        });

        it('names the units no competency links next to the estimate when the linked ones give the pool questions', () => {
            showSetup(partlyUnlinked, { missing: 12 });

            expect(text('pool-setup-estimate')).toContain('12');
            expect(text('pool-setup-gap')).toContain('artemisApp.hyperion.quizQuestionPool.setup.unlinkedUnits');
            expect(byTestId('pool-setup-link-lectures')).not.toBeNull();
        });

        it('offers to create competencies next to Atlas when the course has none, and tells to create them for the units Atlas cannot read', () => {
            const translate = vi.spyOn(MockTranslateService.prototype, 'get');
            showSetup({ competencyCount: 0, unitsWithMaterial: 2, unlinkedUnits: [unit(41), unit(42, false)] }, { atlas: true });

            const atlasButton = byTestId('pool-setup-link-atlas');
            const createCompetencies = byTestId('pool-setup-create-competencies');
            expect(atlasButton.textContent).toContain('artemisApp.hyperion.quizQuestionPool.setup.linkWithAtlas');
            expect(createCompetencies.textContent).toContain('artemisApp.hyperion.quizQuestionPool.setup.createCompetencies');
            expect(createCompetencies.getAttribute('href')).toBe('/course-management/1/competency-management');
            // both buttons share one row
            expect(createCompetencies.parentElement).toBe(atlasButton.parentElement);
            expect(byTestId('pool-setup-link-lectures')).toBeNull();
            expect(translate).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.setup.atlasUnreadableNoCompetencies', { count: 1 });
            expect(translate).not.toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.setup.atlasUnreadable', expect.anything());
        });

        it('offers only Atlas when the course has competencies, and tells to link the units Atlas cannot read by hand', () => {
            const translate = vi.spyOn(MockTranslateService.prototype, 'get');
            showSetup(partlyUnlinked, { atlas: true });

            expect(byTestId('pool-setup-link-atlas').textContent).toContain('artemisApp.hyperion.quizQuestionPool.setup.linkWithAtlas');
            expect(byTestId('pool-setup-create-competencies')).toBeNull();
            expect(byTestId('pool-setup-link-lectures')).toBeNull();
            expect(translate).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.setup.atlasUnreadable', { count: 1 });
            expect(translate).not.toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.setup.atlasUnreadableNoCompetencies', expect.anything());
        });

        it('hides the button that creates competencies while Atlas links', () => {
            showSetup(withoutCompetencies, { atlas: true });
            vi.spyOn(poolService, 'linkWithAtlas').mockReturnValue(new Subject<CompetencyOrchestrationResult>().asObservable());
            expect(byTestId('pool-setup-create-competencies')).not.toBeNull();

            byTestId<HTMLButtonElement>('pool-setup-link-atlas').click();
            fixture.detectChanges();

            expect(byTestId('pool-setup-atlas-progress')).not.toBeNull();
            expect(byTestId('pool-setup-create-competencies')).toBeNull();
            expect(byTestId('pool-setup-atlas-unreadable')).toBeNull();
        });

        it.each([
            ['without the Atlas module features', { atlas: false }],
            ['while the AtlasAgent toggle is off', { atlas: true, agentToggle: false }],
        ])('offers the manual button %s', (_case, options) => {
            showSetup(withoutCompetencies, options);

            expect(byTestId('pool-setup-link-atlas')).toBeNull();
            expect(byTestId('pool-setup-create-competencies')).not.toBeNull();
        });

        it('offers the manual button when Atlas could read none of the unlinked units', () => {
            showSetup({ competencyCount: 2, unitsWithMaterial: 4, unlinkedUnits: [unit(42, false)] }, { atlas: true });

            expect(byTestId('pool-setup-link-atlas')).toBeNull();
            expect(byTestId('pool-setup-atlas-unreadable')).toBeNull();
            expect(byTestId('pool-setup-link-lectures')).not.toBeNull();
        });

        it('links the units one after another with progress, counts a failed run, and reloads the material, the plan and the lecture units afterwards', () => {
            const material: PoolSetupMaterial = { competencyCount: 0, unitsWithMaterial: 3, unlinkedUnits: [unit(41), unit(42), unit(43)] };
            showSetup(material, { atlas: true });
            const runs = new Map<number, Subject<CompetencyOrchestrationResult>>([41, 42, 43].map((id) => [id, new Subject<CompetencyOrchestrationResult>()]));
            const link = vi.spyOn(poolService, 'linkWithAtlas').mockImplementation((id) => runs.get(id)!.asObservable());
            // afterwards a competency links the first and the last unit; the run on the second one failed
            vi.mocked(poolService.getSetupMaterial).mockReturnValue(of({ competencyCount: 2, unitsWithMaterial: 3, unlinkedUnits: [unit(42)] }));
            vi.mocked(poolService.getPlan).mockReturnValue(of({ planned: 20, missing: 20 }));
            const planReads = vi.mocked(poolService.getPlan).mock.calls.length;
            const unitReads = vi.mocked(poolService.getLectureUnits).mock.calls.length;
            const translate = vi.spyOn(MockTranslateService.prototype, 'get');

            byTestId<HTMLButtonElement>('pool-setup-link-atlas').click();
            fixture.detectChanges();

            expect(link).toHaveBeenCalledExactlyOnceWith(41);
            expect(component.atlasLinking()).toEqual({ current: 1, total: 3 });
            expect(text('pool-setup-atlas-progress')).toContain('artemisApp.hyperion.quizQuestionPool.setup.atlasProgress');
            expect(translate).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.setup.atlasProgress', { current: 1, total: 3 });
            expect(byTestId('pool-setup-link-atlas')).toBeNull();
            expect(byTestId<HTMLButtonElement>('pool-setup-button').disabled).toBe(true);

            runs.get(41)!.next(success);
            runs.get(41)!.complete();
            expect(link).toHaveBeenLastCalledWith(42);
            expect(component.atlasLinking()).toEqual({ current: 2, total: 3 });

            runs.get(42)!.error(new HttpErrorResponse({ status: 502 }));
            expect(link).toHaveBeenLastCalledWith(43);
            runs.get(43)!.next(success);
            runs.get(43)!.complete();
            fixture.detectChanges();

            expect(component.atlasLinking()).toBeUndefined();
            expect(component.atlasLinkResult()).toEqual({ total: 3, linked: 2, failed: 1 });
            expect(text('pool-setup-atlas-result')).toContain('artemisApp.hyperion.quizQuestionPool.setup.atlasFailed');
            expect(element('[data-testid="pool-setup-review-competencies"]').getAttribute('href')).toBe('/course-management/1/competency-management');
            expect(vi.mocked(poolService.getPlan).mock.calls.length).toBe(planReads + 1);
            expect(vi.mocked(poolService.getLectureUnits).mock.calls.length).toBe(unitReads + 1);
            expect(text('pool-setup-estimate')).toContain('20');
            // the unit still unlinked stays named, and Atlas can be tried on it again
            expect(text('pool-setup-gap')).toContain('artemisApp.hyperion.quizQuestionPool.setup.unlinkedUnits');
            expect(byTestId('pool-setup-link-atlas')).not.toBeNull();
            expect(byTestId<HTMLButtonElement>('pool-setup-button').disabled).toBe(false);
        });

        it('counts a run Atlas finished only partly as not finished and warns', () => {
            showSetup({ competencyCount: 0, unitsWithMaterial: 2, unlinkedUnits: [unit(41), unit(42)] }, { atlas: true });
            // the language model failed on the first unit after Atlas had created a competency and linked the unit to it
            const partial: CompetencyOrchestrationResult = {
                status: CompetencyOrchestrationStatus.Partial,
                appliedActions: [
                    { type: AppliedActionType.Create, competencyId: 9, competencyTitle: 'Loops', detail: 'Created', justification: 'No competency covers loops' },
                    { type: AppliedActionType.Assign, competencyId: 9, competencyTitle: 'Loops', lectureUnitId: 41, detail: 'Linked', justification: 'The unit teaches loops' },
                ],
                failureReason: CompetencyOrchestrationFailureReason.LlmError,
            };
            vi.spyOn(poolService, 'linkWithAtlas').mockImplementation((id) => of(id === 41 ? partial : success));
            vi.mocked(poolService.getSetupMaterial).mockReturnValue(of({ competencyCount: 1, unitsWithMaterial: 2, unlinkedUnits: [] }));
            const translate = vi.spyOn(MockTranslateService.prototype, 'get');

            component.linkWithAtlas();
            fixture.detectChanges();

            expect(component.atlasLinkResult()).toEqual({ total: 2, linked: 2, failed: 1 });
            expect(byTestId('pool-setup-atlas-result').getAttribute('data-severity')).toBe('warn');
            expect(translate).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.setup.atlasFailed', { failed: 1 });
        });

        it('stops after the current unit when another course is shown, leaving the other units unlinked', () => {
            const params = new Subject<Record<string, string>>();
            setup({ isAtLeastEditor: true, isAtLeastInstructor: true }, params);
            params.next({ courseId: '1' });
            vi.spyOn(TestBed.inject(ProfileService), 'isModuleFeatureActive').mockReturnValue(true);
            TestBed.inject(FeatureToggleService).initializeFeatureToggles([FeatureToggle.AtlasAgent]);
            component.progress.set(progressWith({ total: 0 }));
            component.plan.set({ planned: 0, missing: 0 });
            component.setupMaterial.set(withoutCompetencies);
            const run = new Subject<CompetencyOrchestrationResult>();
            const link = vi.spyOn(poolService, 'linkWithAtlas').mockReturnValue(run.asObservable());

            component.linkWithAtlas();
            params.next({ courseId: '2' });
            run.next(success);
            run.complete();

            expect(link).toHaveBeenCalledExactlyOnceWith(41);
            expect(component.atlasLinking()).toBeUndefined();
            expect(component.atlasLinkResult()).toBeUndefined();
        });

        it('refreshes the unlinked units when an instructor links them in another tab', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
            const reads = vi.mocked(poolService.getSetupMaterial);
            reads.mockClear();
            vi.mocked(poolService.getProgress).mockReturnValue(of(progressWith({ total: 0 })));

            reads.mockReturnValueOnce(of(partlyUnlinked));
            component.refresh();
            expect(component.setupMaterial()).toEqual(partlyUnlinked);
            component.refresh();

            expect(reads).toHaveBeenCalledTimes(2);
            expect(component.setupMaterial()).toEqual(linkedMaterial);
            expect(component.setupGap()).toBeUndefined();
        });

        it('does not read the material for an editor', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
            vi.mocked(poolService.getProgress).mockReturnValue(of(progressWith({ total: 0 })));

            component.refresh();

            expect(poolService.getSetupMaterial).not.toHaveBeenCalled();
        });

        it('does not read the material for a course that does not need setup', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: true });

            component.refresh();

            expect(poolService.getSetupMaterial).not.toHaveBeenCalled();
        });
    });

    it('distinguishes an unavailable plan from an empty plan, retries, and leaves setup to instructors', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.mocked(poolService.getProgress).mockReturnValue(of({ ...progress, total: 0 }));
        vi.mocked(poolService.getPlan)
            .mockReturnValueOnce(throwError(() => new Error('offline')))
            .mockReturnValue(of({ planned: 0, missing: 0 }));
        const overnight = vi.spyOn(poolService, 'updateOvernightGeneration');
        component.refresh();
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="pool-setup-unavailable"]')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="pool-setup-no-material"]')).toBeNull();
        component.refresh();
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="pool-setup-no-material"] a').getAttribute('href')).toBe('/course-management/1/lectures');
        expect(fixture.nativeElement.querySelector('[data-testid="pool-setup-button"]').disabled).toBe(true);
        component.setupSmartQuizzes();
        component.course.set({ isAtLeastEditor: true } as Course);
        component.plan.set({ planned: 12, missing: 12 });
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="pool-setup-button"]')).toBeNull();
        component.setupSmartQuizzes();
        expect(overnight).not.toHaveBeenCalled();
    });

    it('refreshes persisted options after a partial setup, allowing the instructor to retry', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.mocked(poolService.getProgress).mockReturnValue(of({ ...progress, total: 0 }));
        vi.mocked(poolService.getPlan).mockReturnValue(of({ planned: 12, missing: 12 }));
        component.refresh();
        vi.spyOn(poolService, 'updateOvernightGeneration').mockReturnValue(of(undefined));
        vi.spyOn(poolService, 'updateStudentPracticeAccess')
            .mockReturnValueOnce(throwError(() => new Error('offline')))
            .mockReturnValue(of({ ...settings, poolGenerationEnabled: true, openStudentPracticeWhenComplete: true }));
        vi.mocked(poolService.getSettings)
            .mockReturnValueOnce(of({ ...settings, poolGenerationEnabled: true }))
            .mockReturnValue(of({ ...settings, poolGenerationEnabled: true, openStudentPracticeWhenComplete: true }));
        const build = vi
            .spyOn(poolService, 'startBuild')
            .mockReturnValueOnce(throwError(() => new Error('unavailable')))
            .mockReturnValue(of({ started: false, enqueued: 0 }));
        const error = vi.spyOn(alertService, 'error');
        const warning = vi.spyOn(alertService, 'warning');
        component.setupSmartQuizzes();
        expect(build).not.toHaveBeenCalled();
        expect(component.settings()?.poolGenerationEnabled).toBe(true);
        expect(error).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.setup.enableFailed');
        component.setupSmartQuizzes();
        expect(error).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.setup.buildFailedOvernightEnabled');
        expect(component.isStartingBuild()).toBe(false);
        expect(component.isSavingSettings()).toBe(false);
        component.setupSmartQuizzes();
        expect(warning).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.progress.alreadyRunning');
    });

    it('finishes an accepted setup for the original course after navigation', () => {
        const params = new Subject<Record<string, string>>();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true }, params);
        params.next({ courseId: '1' });
        component.progress.set({ ...progress, total: 0 });
        component.plan.set({ planned: 12, missing: 12 });
        const pending = new Subject<void>();
        vi.spyOn(poolService, 'updateOvernightGeneration').mockReturnValue(pending);
        const access = vi.spyOn(poolService, 'updateStudentPracticeAccess').mockReturnValue(of({ ...settings, openStudentPracticeWhenComplete: true }));
        const build = vi.spyOn(poolService, 'startBuild').mockReturnValue(of({ started: true, enqueued: 12 }));
        component.setupSmartQuizzes();
        params.next({ courseId: '2' });
        pending.next();
        pending.complete();
        expect(access).toHaveBeenCalledExactlyOnceWith(1, true, true);
        expect(build).toHaveBeenCalledExactlyOnceWith(1);
        expect(component.settings()).toEqual(settings);
        expect(component.isStartingBuild()).toBe(false);
    });

    it('should explain the missing local model and offer no build while the server has none configured', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        component.progress.set({ ...progress, total: 0, modelConfigured: false });
        fixture.detectChanges();

        expect(component.isModelMissing()).toBe(true);
        expect(fixture.nativeElement.querySelector('[data-testid="pool-model-missing"]')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="pool-setup-button"]').disabled).toBe(true);

        component.progress.set({ ...progress, total: 0 });
        fixture.detectChanges();

        expect(component.isModelMissing()).toBe(false);
        expect(fixture.nativeElement.querySelector('[data-testid="pool-model-missing"]')).toBeNull();
    });

    it('should open the settings dialog, store the edited settings and close it', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const changed = { ...settings, poolGenerationEnabled: true, singleChoiceQuestionsPerTenSlides: 30 };
        const updateSpy = vi.spyOn(poolService, 'updateSettings').mockReturnValue(of(changed));
        const successSpy = vi.spyOn(alertService, 'success');

        component.openSettingsDialog();
        expect(component.settingsDialogVisible()).toBe(true);
        component.saveSettings(changed);

        expect(updateSpy).toHaveBeenCalledWith(1, changed);
        expect(component.settings()).toEqual(changed);
        expect(component.settingsDialogVisible()).toBe(false);
        expect(component.isSavingSettings()).toBe(false);
        expect(successSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.settings.saved');
    });

    it('should ask for confirmation before storing settings while a build runs', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const changed = { ...settings, singleChoiceQuestionsPerTenSlides: 5 };
        const updateSpy = vi.spyOn(poolService, 'updateSettings').mockReturnValue(of(changed));
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
        component.progress.set({ ...progress, running: true });

        component.saveSettings(changed);
        expect(updateSpy).not.toHaveBeenCalled();
        confirmationService.request(undefined)!.accept();

        expect(updateSpy).toHaveBeenCalledWith(1, changed);
        expect(component.settings()).toEqual(changed);
    });

    it('should keep the settings dialog open while a save is pending and after it fails', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const pending = new Subject<PoolSettings>();
        vi.spyOn(poolService, 'updateSettings').mockReturnValue(pending.asObservable());
        const errorSpy = vi.spyOn(alertService, 'error');
        component.openSettingsDialog();

        component.saveSettings({ ...settings, hardPercent: 30 });
        expect(component.isSavingSettings()).toBe(true);
        expect(component.settingsDialogVisible()).toBe(true);

        pending.error(new Error('boom'));

        expect(component.isSavingSettings()).toBe(false);
        expect(component.settingsDialogVisible()).toBe(true);
        expect(component.settings()).toEqual(settings);
        expect(errorSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.settings.saveFailed');
    });

    it('should replace a question once its exclusion is saved and reload the lecture units with their counts', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
        const excluded = { ...question(1, 9, 'Arrays'), reviewState: 'EXCLUDED' as const };
        const reviewSpy = vi.spyOn(poolService, 'review').mockReturnValue(of(excluded));
        const unitsSpy = vi.mocked(poolService.getLectureUnits);
        const unitCallsBefore = unitsSpy.mock.calls.length;

        component.review({ questionId: 1, reviewState: 'EXCLUDED' });

        expect(reviewSpy).toHaveBeenCalledWith(1, 1, 'EXCLUDED');
        expect(component.questions().find((item) => item.id === 1)?.reviewState).toBe('EXCLUDED');
        expect(component.busyQuestionIds().has(1)).toBe(false);
        expect(unitsSpy.mock.calls).toHaveLength(unitCallsBefore + 1);

        reviewSpy.mockReturnValue(of({ ...excluded, reviewState: 'PENDING' }));
        component.review({ questionId: 1, reviewState: 'PENDING' });

        expect(reviewSpy).toHaveBeenLastCalledWith(1, 1, 'PENDING');
        expect(component.questions().find((item) => item.id === 1)?.reviewState).toBe('PENDING');
    });

    it('should keep an exclusion stored after a question list request started', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const staleList = new Subject<PoolQuestionPage>();
        vi.spyOn(poolService, 'getQuestions').mockReturnValue(staleList.asObservable());
        component.refresh();
        const excluded = { ...questions()[0], reviewState: 'EXCLUDED' as const };
        vi.spyOn(poolService, 'review').mockReturnValue(of(excluded));
        component.review({ questionId: 1, reviewState: 'EXCLUDED' });
        expect(component.questions().find((question) => question.id === 1)?.reviewState).toBe('EXCLUDED');

        staleList.next(page(questions()));
        staleList.complete();

        expect(component.questions().find((question) => question.id === 1)?.reviewState).toBe('EXCLUDED');
        expect(component.questions().find((question) => question.id === 2)?.reviewState).toBe('PENDING');
    });

    it('should keep the newest question list when an older request answers later', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const first = new Subject<PoolQuestionPage>();
        const second = new Subject<PoolQuestionPage>();
        const lists = [first, second];
        vi.spyOn(poolService, 'getQuestions').mockImplementation(() => lists.shift()!.asObservable());
        component.refresh();
        component.refresh();
        const newest = questions();
        const older = newest.map((question) => ({ ...question, reviewState: 'EXCLUDED' as const }));

        second.next(page(newest));
        second.complete();
        first.next(page(older));
        first.complete();

        expect(component.questions().map((question) => question.reviewState)).toEqual(['PENDING', 'PENDING', 'PENDING']);
    });

    it('should list the lecture units per competency and exclude one only after confirmation', () => {
        const units = [
            {
                competencyId: 9,
                competencyTitle: 'Arrays',
                lectureUnitId: 4,
                lectureUnitName: 'Arrays in Java',
                excluded: false,
                questionCount: 12,
            },
            {
                competencyId: 9,
                competencyTitle: 'Arrays',
                lectureUnitId: 6,
                lectureUnitName: 'Arrays, continued',
                excluded: true,
                questionCount: 0,
            },
            {
                competencyId: 10,
                competencyTitle: 'Loops',
                lectureUnitId: 4,
                lectureUnitName: 'Arrays in Java',
                excluded: false,
                questionCount: 12,
            },
        ];
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'getLectureUnits').mockReturnValue(of(units));
        const relevanceSpy = vi.spyOn(poolService, 'updateLectureUnitRelevance').mockReturnValue(of(true));
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
        component.refresh();
        fixture.detectChanges();

        expect(component.lectureUnitGroups().map((group) => [group.competencyId, group.units.length])).toEqual([
            [9, 2],
            [10, 1],
        ]);
        expect(component.excludedUnitCount()).toBe(1);

        component.toggleLectureUnit(units[0]);
        expect(relevanceSpy).not.toHaveBeenCalled();
        confirmationService.request(undefined)!.accept();
        expect(relevanceSpy).toHaveBeenCalledWith(1, 4, true);

        component.toggleLectureUnit(units[1]);
        expect(relevanceSpy).toHaveBeenLastCalledWith(1, 6, false);
    });

    it('should show the name, the lecture and the slide coverage in a lecture unit row, whose text wraps beside a button that keeps its place, and no coverage for a text unit', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const unit: PoolLectureUnit = {
            ...lectureUnit(9, 4, 'Arrays in Java, with a long name that needs more than one line on a narrow screen', 12, 'Lecture 1'),
            slideCoverage: { covered: 14, testable: 18, percent: 78 },
        };
        const translateSpy = vi.spyOn(TestBed.inject(TranslateService), 'get');
        showUnits([unit, lectureUnit(9, 6, 'Arrays, as a text', 12)]);

        expect(byTestId('pool-unit-slide-coverage-4').textContent).toBe('artemisApp.hyperion.quizQuestionPool.units.slideCoverage');
        // units of two lectures may share a name, so the row names the lecture
        expect(byTestId('pool-unit-lecture-4').textContent?.trim()).toBe('· Lecture 1');
        expect(byTestId('pool-unit-lecture-6')).toBeNull();
        expect(translateSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.units.slideCoverage', { covered: 14, testable: 18, percent: 78 });
        expect(byTestId('pool-unit-row-9-6')).not.toBeNull();
        expect(byTestId('pool-unit-slide-coverage-6')).toBeNull();

        const row = byTestId('pool-unit-row-9-4');
        const info = byTestId('pool-unit-info-9-4');
        const button = byTestId('pool-unit-toggle-9-4');
        // on phones the button sits below the text, which keeps the width of the row; from sm on beside it
        expect(row.classList).toContain('flex');
        expect(row.classList).toContain('sm:flex-row');
        expect(row.classList).toContain('sm:items-center');
        expect(row.classList).not.toContain('flex-wrap');
        expect(row.contains(info) && row.contains(button)).toBe(true);
        expect(info.classList).toContain('flex-1');
        expect(info.classList).toContain('min-w-0');
        expect(info.contains(button)).toBe(false);
        expect(button.parentElement?.classList).toContain('shrink-0');
        expect(info.textContent?.replace(/\s+/g, ' ').trim()).toBe(`${unit.lectureUnitName} · Lecture 1 · artemisApp.hyperion.quizQuestionPool.units.slideCoverage`);
    });

    it.each([false, true])('should block excluding and including a lecture unit (excluded: %s) while a build runs and say why', (excluded) => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        showUnits([{ ...lectureUnit(9, 4, 'Arrays'), excluded }]);
        component.progress.set(progressWith({ running: true }));
        fixture.detectChanges();
        const button = byTestId<HTMLButtonElement>('pool-unit-toggle-9-4');

        expect(button.disabled).toBe(true);
        expect(hoverTooltip(button.parentElement!)).toContain('artemisApp.hyperion.quizQuestionPool.units.changeBlocked');

        component.progress.set(progress);
        fixture.detectChanges();
        expect(button.disabled).toBe(false);
    });

    it('should separate the competencies of the lecture units panel from each other but not the units within one', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        showUnits([lectureUnit(9, 4, 'Arrays'), lectureUnit(9, 6, 'Arrays, continued'), lectureUnit(10, 8, 'Loops')]);

        const first = byTestId('pool-units-competency-9');
        const second = byTestId('pool-units-competency-10');
        expect(first.parentElement).toBe(second.parentElement);
        expect(first.parentElement?.classList).toContain('divide-y');
        const rows = Array.from(first.querySelectorAll('[data-testid^="pool-unit-row-"]'));
        expect(rows).toHaveLength(2);
        for (const row of rows) {
            expect([...row.classList].some((name) => name.startsWith('border'))).toBe(false);
        }
    });

    it('should not exclude a lecture unit of a course that is no longer shown when the confirmation is accepted', () => {
        const params = new Subject<Record<string, string>>();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true }, params.asObservable());
        params.next({ courseId: '1' });
        const relevanceSpy = vi.spyOn(poolService, 'updateLectureUnitRelevance').mockReturnValue(of(true));
        const warningSpy = vi.spyOn(alertService, 'warning');
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);

        component.toggleLectureUnit({
            competencyId: 9,
            competencyTitle: 'Arrays',
            lectureUnitId: 4,
            lectureUnitName: 'Arrays in Java',
            excluded: false,
            questionCount: 12,
        });
        const confirmation = confirmationService.request(undefined)!;
        params.next({ courseId: '2' });
        confirmation.accept();

        expect(relevanceSpy).not.toHaveBeenCalled();
        expect(warningSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.courseChanged');
    });

    it('should explain a refused exclusion while a build runs', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'updateLectureUnitRelevance').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
        const errorSpy = vi.spyOn(alertService, 'error');
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);

        component.toggleLectureUnit({
            competencyId: 9,
            competencyTitle: 'Arrays',
            lectureUnitId: 4,
            lectureUnitName: 'Arrays in Java',
            excluded: false,
            questionCount: 1,
        });
        confirmationService.request(undefined)!.accept();

        expect(errorSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.errors.buildRunning');
        expect(component.busyLectureUnitIds().size).toBe(0);
    });

    it('should fold and unfold the lecture units from anywhere in their header row', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const header = document.createElement('div');
        header.className = 'tumaet-ui-panel-header';
        const title = document.createElement('span');
        header.append(title);

        expect(component.unitsCollapsed()).toBe(true);
        component.toggleUnitsFromHeader({ target: title } as unknown as MouseEvent);
        expect(component.unitsCollapsed()).toBe(false);
    });

    it('should delete a question after the instructor confirms', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const deleteSpy = vi.spyOn(poolService, 'deleteQuestion').mockReturnValue(of(undefined));
        const successSpy = vi.spyOn(alertService, 'success');
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
        const unitReads = vi.mocked(poolService.getLectureUnits).mock.calls.length;

        component.confirmDeleteQuestion(2);
        expect(deleteSpy).not.toHaveBeenCalled();
        confirmationService.request(undefined)!.accept();

        expect(deleteSpy).toHaveBeenCalledWith(1, 2);
        // the slide coverage of the question's unit is read again
        expect(vi.mocked(poolService.getLectureUnits).mock.calls.length).toBeGreaterThan(unitReads);
        expect(component.questions().map((question) => question.id)).toEqual([1, 3]);
        expect(component.totalQuestionCount()).toBe(2);
        expect(successSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.list.deleted');
    });

    it('drops the competency filter after deleting its last question', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        component.selectCompetencies([10]);
        expect(component.questions().map((item) => item.id)).toEqual([3]);
        vi.spyOn(poolService, 'deleteQuestion').mockReturnValue(of(undefined));
        vi.mocked(poolService.getQuestions).mockImplementation(pagesOf(questions().slice(0, 2)));

        component.confirmDeleteQuestion(3);
        fixture.debugElement.injector.get(TumAetUiConfirmationService).request(undefined)!.accept();

        expect(component.selectedCompetencyIds()).toEqual([]);
        expect(component.questions().map((item) => item.id)).toEqual([1, 2]);
    });

    it('should not let a list response requested before a deletion bring the deleted question back', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const pendingList = new Subject<PoolQuestionPage>();
        vi.spyOn(poolService, 'getQuestions').mockReturnValue(pendingList.asObservable());
        component.refresh();
        vi.spyOn(poolService, 'deleteQuestion').mockReturnValue(of(undefined));
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);

        component.confirmDeleteQuestion(2);
        confirmationService.request(undefined)!.accept();
        pendingList.next(page(questions()));

        expect(component.questions().map((item) => item.id)).not.toContain(2);
    });

    it('should not delete a question of a course that is no longer shown when the confirmation is accepted', () => {
        const params = new Subject<Record<string, string>>();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true }, params.asObservable());
        params.next({ courseId: '1' });
        const deleteSpy = vi.spyOn(poolService, 'deleteQuestion').mockReturnValue(of(undefined));
        const warningSpy = vi.spyOn(alertService, 'warning');
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);

        component.confirmDeleteQuestion(2);
        const confirmation = confirmationService.request(undefined)!;
        params.next({ courseId: '2' });
        expect(confirmationService.request(undefined)).toBeUndefined();
        confirmation.accept();

        expect(deleteSpy).not.toHaveBeenCalled();
        expect(warningSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.list.deleteCourseChanged');
    });

    it('should not delete the pool of a course that is no longer shown when the typed confirmation is accepted', () => {
        const params = new Subject<Record<string, string>>();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true, title: 'Programming' }, params.asObservable());
        params.next({ courseId: '1' });
        const deleteDialogService = TestBed.inject(DeleteDialogService);
        let confirm: (() => void) | undefined;
        vi.spyOn(deleteDialogService, 'openDeleteDialog').mockImplementation((options) => {
            confirm = options.delete as () => void;
        });
        const deleteSpy = vi.spyOn(poolService, 'deleteQuestions').mockReturnValue(of(3));
        const warningSpy = vi.spyOn(alertService, 'warning');

        component.confirmDeleteQuestions();
        params.next({ courseId: '2' });
        confirm!();

        expect(deleteSpy).not.toHaveBeenCalled();
        expect(warningSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.list.deleteCourseChanged');
    });

    it('should show a question as the editor saved it and keep it against a list response requested before', () => {
        setup({ isAtLeastEditor: true });
        const pendingList = new Subject<PoolQuestionPage>();
        vi.spyOn(poolService, 'getQuestions').mockReturnValue(pendingList.asObservable());
        component.refresh();
        const successSpy = vi.spyOn(alertService, 'success');
        const edited: PoolQuestion = { ...question(2, 9, 'Arrays'), editedAt: '2026-12-06T12:00:00Z' };

        component.applyEditedQuestion(edited);
        pendingList.next(page(questions()));

        expect(component.questions().find((item) => item.id === 2)!.editedAt).toBe('2026-12-06T12:00:00Z');
        expect(successSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.edit.saved');
    });

    it('should revert an edited question after the editor confirms', () => {
        setup({ isAtLeastEditor: true });
        vi.spyOn(alertService, 'success');
        const revertSpy = vi.spyOn(poolService, 'revertQuestion').mockReturnValue(of(question(2, 9, 'Arrays')));
        component.applyEditedQuestion({ ...question(2, 9, 'Arrays'), editedAt: '2026-12-06T12:00:00Z' });

        component.confirmRevertQuestion(2);
        expect(revertSpy).not.toHaveBeenCalled();
        acceptConfirmation();

        expect(revertSpy).toHaveBeenCalledWith(1, 2, 2);
        expect(component.questions().find((item) => item.id === 2)!.editedAt).toBeUndefined();
        expect(alertService.success).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.edit.reverted');
    });

    it('should revert the version of the question shown when the editor asked, so the server refuses a revert of an edit saved meanwhile', () => {
        setup({ isAtLeastEditor: true });
        const revertSpy = vi.spyOn(poolService, 'revertQuestion').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
        component.applyEditedQuestion({ ...question(2, 9, 'Arrays'), editedAt: '2026-12-06T12:00:00Z' });

        component.confirmRevertQuestion(2);
        // another editor saved a newer edit, which a refresh shows while the confirmation is open
        component.applyEditedQuestion({ ...question(2, 9, 'Arrays, edited elsewhere'), editedAt: '2026-12-06T13:00:00Z', version: 3 });
        acceptConfirmation();

        expect(revertSpy).toHaveBeenCalledWith(1, 2, 2);
    });

    it('should load the questions again when an exclusion answers with an earlier version than the page shows', () => {
        setup({ isAtLeastEditor: true });
        // another editor saved version 3, which a refresh shows before the exclusion, stored on version 3, answers with version 2
        const later: PoolQuestion = { ...question(2, 9, 'Arrays, edited elsewhere'), version: 3 };
        const getQuestions = vi.spyOn(poolService, 'getQuestions').mockReturnValue(of(page(questions().map((item) => (item.id === 2 ? later : item)))));
        component.refresh();
        const requests = getQuestions.mock.calls.length;
        vi.spyOn(poolService, 'review').mockReturnValue(of({ ...question(2, 9, 'Arrays'), reviewState: 'EXCLUDED' as const }));

        component.review({ questionId: 2, reviewState: 'EXCLUDED' });

        expect(component.questions().find((item) => item.id === 2)?.version).toBe(3);
        expect(getQuestions.mock.calls.length).toBeGreaterThan(requests);
    });

    it('should keep a later version a refresh showed when the response of an earlier edit or revert of the question arrives', () => {
        setup({ isAtLeastEditor: true });
        const pendingRevert = new Subject<PoolQuestion>();
        vi.spyOn(poolService, 'revertQuestion').mockReturnValue(pendingRevert);
        component.confirmRevertQuestion(2);
        acceptConfirmation();
        // another editor saved version 4, which a refresh shows before the responses of this page's earlier edit and revert arrive
        const later: PoolQuestion = { ...question(2, 9, 'Arrays, edited elsewhere'), editedAt: '2026-12-06T13:00:00Z', version: 4 };
        vi.spyOn(poolService, 'getQuestions').mockReturnValue(of(page(questions().map((item) => (item.id === 2 ? later : item)))));
        component.refresh();

        component.applyEditedQuestion({ ...question(2, 9, 'Arrays'), editedAt: '2026-12-06T12:00:00Z', version: 3 });
        pendingRevert.next({ ...question(2, 9, 'Arrays'), version: 3 });

        expect(component.questions().find((item) => item.id === 2)).toEqual(later);
    });

    it.each([
        [new HttpErrorResponse({ status: 400, error: { errorKey: 'notEdited' } }), 'artemisApp.hyperion.quizQuestionPool.edit.errors.notEdited'],
        [new HttpErrorResponse({ status: 409 }), 'artemisApp.hyperion.quizQuestionPool.edit.errors.conflict'],
        [new HttpErrorResponse({ status: 500 }), 'artemisApp.hyperion.quizQuestionPool.edit.errors.revertFailed'],
    ])('should explain a refused revert (%#) with %s', (refusal, key) => {
        setup({ isAtLeastEditor: true });
        vi.spyOn(alertService, 'error');
        vi.spyOn(poolService, 'revertQuestion').mockReturnValue(throwError(() => refusal));

        component.confirmRevertQuestion(2);
        acceptConfirmation();

        expect(alertService.error).toHaveBeenCalledWith(key);
    });

    it('should explain a refused deletion while a build runs', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'deleteQuestion').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
        const errorSpy = vi.spyOn(alertService, 'error');
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);

        component.confirmDeleteQuestion(2);
        confirmationService.request(undefined)!.accept();

        expect(errorSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.errors.buildRunning');
        expect(component.questions()).toHaveLength(3);
    });

    it('should offer the delete button only to instructors', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="pool-delete-questions"]')).toBeNull();
    });

    it('should drop a selected competency that has no questions left and keep the others', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        vi.spyOn(poolService, 'getQuestions').mockImplementation(pagesOf([question(3, 10, 'Loops')]));

        component.selectCompetencies([9, 10]);
        expect(component.selectedCompetencyIds()).toEqual([10]);

        component.selectCompetencies([9]);
        expect(component.selectedCompetencyIds()).toEqual([]);
        expect(component.questions().map((item) => item.id)).toEqual([3]);
    });

    describe('reviewed mark', () => {
        const reviewed = (): PoolQuestion => ({ ...question(1, 9, 'Arrays'), reviewedAt: '2026-12-08T10:30:00Z', reviewerName: 'Ada Lovelace' });

        it('should mark a question as reviewed on the version shown, keep it busy meanwhile and show the stored question', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
            const pending = new Subject<PoolQuestion>();
            const markSpy = vi.spyOn(poolService, 'markReviewed').mockReturnValue(pending.asObservable());

            component.markReviewed({ questionId: 1, reviewed: true, version: 2 });

            expect(markSpy).toHaveBeenCalledWith(1, 1, true, 2);
            expect(component.busyQuestionIds().has(1)).toBe(true);
            // a second click while the first one is saved sends nothing
            component.markReviewed({ questionId: 1, reviewed: false, version: 2 });
            expect(markSpy).toHaveBeenCalledOnce();

            pending.next(reviewed());
            pending.complete();

            expect(component.questions().find((item) => item.id === 1)).toEqual(reviewed());
            expect(component.busyQuestionIds().has(1)).toBe(false);
        });

        it('should reload the slide coverage after a review unless the course uses every question', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
            vi.spyOn(poolService, 'markReviewed').mockReturnValue(of(reviewed()));
            const unitsSpy = vi.mocked(poolService.getLectureUnits);

            // the course uses every question, so a review leaves the questions in use and their coverage as they are
            let unitCallsBefore = unitsSpy.mock.calls.length;
            component.markReviewed({ questionId: 1, reviewed: true, version: 2 });
            expect(unitsSpy.mock.calls).toHaveLength(unitCallsBefore);

            component.settings.set({ ...settings, onlyReviewedQuestions: true });
            unitCallsBefore = unitsSpy.mock.calls.length;
            component.markReviewed({ questionId: 1, reviewed: true, version: 2 });
            expect(unitsSpy.mock.calls).toHaveLength(unitCallsBefore + 1);
        });

        it('should reload the slide coverage after a review for an editor, who does not read the settings', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
            vi.spyOn(poolService, 'markReviewed').mockReturnValue(of(reviewed()));
            const unitsSpy = vi.mocked(poolService.getLectureUnits);
            const unitCallsBefore = unitsSpy.mock.calls.length;

            component.markReviewed({ questionId: 1, reviewed: true, version: 2 });

            expect(unitsSpy.mock.calls).toHaveLength(unitCallsBefore + 1);
        });

        it('should explain a mark refused because the question changed meanwhile and load the questions again', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
            vi.spyOn(poolService, 'markReviewed').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409 })));
            const errorSpy = vi.spyOn(alertService, 'error');
            const getQuestions = vi.mocked(poolService.getQuestions);
            const requests = getQuestions.mock.calls.length;

            component.markReviewed({ questionId: 1, reviewed: true, version: 1 });

            expect(errorSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.list.reviewedConflict');
            expect(getQuestions.mock.calls.length).toBeGreaterThan(requests);
            expect(component.busyQuestionIds().has(1)).toBe(false);
        });

        it('should report any other failed mark and leave the question as it was', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
            vi.spyOn(poolService, 'markReviewed').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 400, error: { errorKey: 'excluded' } })));
            const errorSpy = vi.spyOn(alertService, 'error');

            component.markReviewed({ questionId: 1, reviewed: true, version: 2 });

            expect(errorSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.list.reviewFailed');
            expect(component.questions().find((item) => item.id === 1)?.reviewedAt).toBeUndefined();
            expect(component.busyQuestionIds().has(1)).toBe(false);
        });

        it('should load the questions again when a mark answers with an earlier version than the page shows', () => {
            setup({ isAtLeastEditor: true });
            // another editor saved version 3, which a refresh shows before the mark, stored on version 2, answers
            const later: PoolQuestion = { ...question(1, 9, 'Arrays, edited elsewhere'), version: 3 };
            const getQuestions = vi.spyOn(poolService, 'getQuestions').mockReturnValue(of(page(questions().map((item) => (item.id === 1 ? later : item)))));
            component.refresh();
            const requests = getQuestions.mock.calls.length;
            vi.spyOn(poolService, 'markReviewed').mockReturnValue(of(reviewed()));

            component.markReviewed({ questionId: 1, reviewed: true, version: 2 });

            expect(component.questions().find((item) => item.id === 1)?.version).toBe(3);
            expect(getQuestions.mock.calls.length).toBeGreaterThan(requests);
        });

        it('should reload the slide coverage once the setting for reviewed questions changes, and only then', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
            const unitsSpy = vi.mocked(poolService.getLectureUnits);
            const updateSpy = vi.spyOn(poolService, 'updateSettings').mockReturnValue(of({ ...settings, singleChoiceQuestionsPerTenSlides: 20 }));

            let unitCallsBefore = unitsSpy.mock.calls.length;
            component.saveSettings({ ...settings, singleChoiceQuestionsPerTenSlides: 20 });
            expect(unitsSpy.mock.calls).toHaveLength(unitCallsBefore);

            updateSpy.mockReturnValue(of({ ...settings, onlyReviewedQuestions: true }));
            unitCallsBefore = unitsSpy.mock.calls.length;
            component.saveSettings({ ...settings, onlyReviewedQuestions: true });
            expect(component.settings()?.onlyReviewedQuestions).toBe(true);
            expect(unitsSpy.mock.calls).toHaveLength(unitCallsBefore + 1);
        });

        it('should reload the slide coverage after a saved edit, which removes the review, unless the course uses every question', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
            vi.spyOn(alertService, 'success');
            const unitsSpy = vi.mocked(poolService.getLectureUnits);
            component.settings.set({ ...settings, onlyReviewedQuestions: true });
            component.questions.update((questions) => questions.map((item) => (item.id === 1 ? reviewed() : item)));

            let unitCallsBefore = unitsSpy.mock.calls.length;
            component.applyEditedQuestion({ ...question(1, 9, 'Arrays, edited'), editedAt: '2026-12-08T11:00:00Z', version: 3 });
            expect(component.questions().find((item) => item.id === 1)?.reviewedAt).toBeUndefined();
            expect(unitsSpy.mock.calls).toHaveLength(unitCallsBefore + 1);

            // a course that uses every question keeps its coverage, so nothing loads again
            component.settings.set({ ...settings, onlyReviewedQuestions: false });
            unitCallsBefore = unitsSpy.mock.calls.length;
            component.applyEditedQuestion({ ...question(1, 9, 'Arrays, edited again'), editedAt: '2026-12-08T12:00:00Z', version: 4 });
            expect(unitsSpy.mock.calls).toHaveLength(unitCallsBefore);
        });

        it('should reload the slide coverage after a saved edit for an editor, who does not read the settings', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
            vi.spyOn(alertService, 'success');
            const unitsSpy = vi.mocked(poolService.getLectureUnits);
            const unitCallsBefore = unitsSpy.mock.calls.length;

            component.applyEditedQuestion({ ...question(1, 9, 'Arrays, edited'), editedAt: '2026-12-08T11:00:00Z', version: 3 });

            expect(unitsSpy.mock.calls).toHaveLength(unitCallsBefore + 1);
        });

        it('should show the removed review and reload the slide coverage when an edit is reverted, unless the course uses every question', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
            vi.spyOn(alertService, 'success');
            component.settings.set({ ...settings, onlyReviewedQuestions: true });
            const editedAndReviewed: PoolQuestion = { ...reviewed(), editedAt: '2026-12-08T09:00:00Z' };
            component.questions.update((questions) => questions.map((item) => (item.id === 1 ? editedAndReviewed : item)));
            // the server removes the review, which vouched for the edited text only
            const revertSpy = vi.spyOn(poolService, 'revertQuestion').mockReturnValue(of({ ...question(1, 9, 'Arrays'), version: 3 }));
            const unitsSpy = vi.mocked(poolService.getLectureUnits);
            let unitCallsBefore = unitsSpy.mock.calls.length;

            component.confirmRevertQuestion(1);
            acceptConfirmation();

            const reverted = component.questions().find((item) => item.id === 1)!;
            expect(reverted.editedAt).toBeUndefined();
            expect(reverted.reviewedAt).toBeUndefined();
            expect(reverted.reviewerName).toBeUndefined();
            expect(unitsSpy.mock.calls).toHaveLength(unitCallsBefore + 1);

            // a course that uses every question keeps its coverage, so nothing loads again
            component.settings.set({ ...settings, onlyReviewedQuestions: false });
            component.questions.update((questions) => questions.map((item) => (item.id === 1 ? { ...editedAndReviewed, version: 4 } : item)));
            revertSpy.mockReturnValue(of({ ...question(1, 9, 'Arrays'), version: 5 }));
            unitCallsBefore = unitsSpy.mock.calls.length;

            component.confirmRevertQuestion(1);
            acceptConfirmation();

            expect(revertSpy).toHaveBeenLastCalledWith(1, 1, 4);
            expect(unitsSpy.mock.calls).toHaveLength(unitCallsBefore);
        });

        it('should pass the marks of the question lists on to the page', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
            fixture.detectChanges();
            const markSpy = vi.spyOn(poolService, 'markReviewed').mockReturnValue(of(reviewed()));
            const list = fixture.debugElement.query(By.directive(QuizQuestionPoolItemListComponent)).componentInstance as QuizQuestionPoolItemListComponent;

            list.markReviewed.emit({ questionId: 1, reviewed: true, version: 2 });

            expect(markSpy).toHaveBeenCalledWith(1, 1, true, 2);
        });
    });

    it('should report a failed review decision', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: false });
        vi.spyOn(poolService, 'review').mockReturnValue(throwError(() => new Error('boom')));
        const errorSpy = vi.spyOn(alertService, 'error');

        component.review({ questionId: 1, reviewState: 'EXCLUDED' });

        expect(errorSpy).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.list.reviewFailed');
        expect(component.questions().find((q) => q.id === 1)?.reviewState).toBe('PENDING');
        expect(component.busyQuestionIds().has(1)).toBe(false);
    });

    it('should retry a failed initial instructor settings request and show externally changed course options on refresh', () => {
        const params = new Subject<Record<string, string>>();
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true }, params);
        const external = { ...settings, studentPracticeEnabled: true, poolGenerationEnabled: true };
        vi.mocked(poolService.getSettings)
            .mockReturnValueOnce(throwError(() => new Error('failed')))
            .mockReturnValueOnce(of(external));
        params.next({ courseId: '1' });
        expect(component.settings()).toBeUndefined();

        component.refresh();
        fixture.detectChanges();

        expect(component.settings()).toEqual(external);
        expect(fixture.nativeElement.querySelector('[data-testid="pool-course-access"]')).not.toBeNull();
    });

    it('should ignore late settings reads after another refresh, an access update, or a generation form save', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
        const slow = new Subject<PoolSettings>();
        const external = { ...settings, poolGenerationEnabled: true };
        vi.mocked(poolService.getSettings).mockReturnValueOnce(slow).mockReturnValueOnce(of(external)).mockReturnValue(slow);
        component.refresh();
        component.refresh();
        slow.next(settings);
        expect(component.settings()).toEqual(external);

        const pending = new Subject<PoolSettings>();
        vi.spyOn(poolService, 'updateStudentPracticeAccess').mockReturnValue(pending);
        component.setStudentPractice(true);
        const externalGeneration = { ...external, singleChoiceQuestionsPerTenSlides: 5 };
        vi.mocked(poolService.getSettings).mockReturnValueOnce(of(externalGeneration));
        component.refresh();
        component.refresh();
        // The server answers with every stored setting, including the generation changed elsewhere.
        pending.next({ ...externalGeneration, studentPracticeEnabled: true });
        pending.complete();
        slow.next(settings);
        const enabled = { ...externalGeneration, studentPracticeEnabled: true };
        expect(component.settings()).toEqual(enabled);

        component.refresh();
        const generation = { ...enabled, singleChoiceQuestionsPerTenSlides: 30 };
        vi.spyOn(poolService, 'updateSettings').mockReturnValue(of(generation));
        component.saveSettings(generation);
        slow.next(settings);
        expect(component.settings()).toEqual(generation);
    });

    it('should reload progress and questions on refresh', () => {
        setup({ isAtLeastEditor: true, isAtLeastInstructor: true });

        component.refresh();

        expect(poolService.getProgress).toHaveBeenCalledTimes(2);
        expect(poolService.getQuestions).toHaveBeenCalledTimes(2);
    });

    describe('filter bar', () => {
        /** The panel's units: unit 90 is listed under both competencies, unit 110 has no questions. */
        const units = (): PoolLectureUnit[] => [
            lectureUnit(9, 90, 'Unit 9', 2, 'Week 1'),
            lectureUnit(10, 100, 'Unit 10', 1, 'Week 2'),
            lectureUnit(10, 90, 'Unit 9', 2, 'Week 1'),
            lectureUnit(10, 110, 'Unit 11', 0, 'Week 3'),
        ];

        function setupWithUnits(course: Partial<Course> = { isAtLeastEditor: true, isAtLeastInstructor: true, title: 'Programming' }): void {
            setup(course);
            vi.spyOn(poolService, 'getLectureUnits').mockReturnValue(of(units()));
            component.refresh();
            fixture.detectChanges();
        }

        /** The rows of the open select panel's options, which the overlay renders outside the fixture. */
        function optionRows(): HTMLElement[] {
            return Array.from(document.querySelectorAll<HTMLElement>('.cdk-overlay-container li[role="option"]'));
        }

        /** The labels of the open select panel's options. */
        function optionLabels(): string[] {
            return optionRows().map((option) => option.textContent?.trim() ?? '');
        }

        it('should keep a selected lecture unit that a superseded read of the lecture units does not have', () => {
            setupWithUnits();
            const older = new Subject<PoolLectureUnit[]>();
            // the first read is answered last; every later read already offers the new unit 120
            vi.spyOn(poolService, 'getLectureUnits')
                .mockReturnValue(of([...units(), lectureUnit(10, 120, 'Unit 12')]))
                .mockReturnValueOnce(older);
            component.refresh();
            component.refresh();
            component.selectLectureUnits([120]);

            older.next(units());

            expect(component.selectedLectureUnitIds()).toEqual([120]);
        });

        it('should name both filter fields for screen readers by their filter', () => {
            setupWithUnits();

            const names = ['#pool-competency-filter', '#pool-lecture-unit-filter'].map((selector) => element(selector).getAttribute('aria-label'));

            expect(names).toEqual(['artemisApp.hyperion.quizQuestionPool.filter.competency', 'artemisApp.hyperion.quizQuestionPool.filter.lectureUnit']);
        });

        it('should offer every lecture unit with questions once, named with its lecture, and load the questions of the selected one', () => {
            setupWithUnits();

            expect(component.lectureUnitOptions()).toEqual([
                { id: 90, title: 'Unit 9 (Week 1)' },
                { id: 100, title: 'Unit 10 (Week 2)' },
            ]);
            expect(element('label[for="pool-lecture-unit-filter"]').textContent?.trim()).toBe('artemisApp.hyperion.quizQuestionPool.filter.lectureUnit');
            const order = Array.from(
                byTestId('pool-list-toolbar').querySelectorAll(
                    '#pool-competency-filter, #pool-lecture-unit-filter, [data-testid="pool-toggle-collapse-all"], [data-testid="pool-delete-questions"]',
                ),
            ).map((item) => item.id || item.getAttribute('data-testid'));
            expect(order).toEqual(['pool-competency-filter', 'pool-lecture-unit-filter', 'pool-toggle-collapse-all', 'pool-delete-questions']);
            // The title bar has no delete action of its own.
            expect(fixture.nativeElement.querySelectorAll('[data-testid="pool-delete-questions"]')).toHaveLength(1);

            component.selectLectureUnits([100]);
            fixture.detectChanges();

            expect(poolService.getQuestions).toHaveBeenLastCalledWith(1, { competencyIds: [], lectureUnitIds: [100], page: 0, size: 20 });
            expect(component.groups().map((unit) => unit.id)).toEqual([100]);

            component.selectLectureUnits([90, 100]);
            expect(poolService.getQuestions).toHaveBeenLastCalledWith(1, { competencyIds: [], lectureUnitIds: [90, 100], page: 0, size: 20 });
            expect(component.groups().map((unit) => unit.id)).toEqual([90, 100]);

            component.selectLectureUnits([]);
            expect(component.groups().map((unit) => unit.id)).toEqual([90, 100]);
        });

        it('should list the lecture units linked to any selected competency and the competencies linked to any selected unit, always with the selected ones', () => {
            setupWithUnits();
            // Unit 120 is linked to competency 9 only.
            vi.mocked(poolService.getLectureUnits).mockReturnValue(of([...units(), lectureUnit(9, 120, 'Unit 12', 1, 'Week 4')]));
            component.refresh();
            const shownUnits = () => component.shownLectureUnitOptions().map((option) => option.id);
            const shownCompetencies = () => component.shownCompetencyOptions().map((option) => option.id);
            expect(shownUnits()).toEqual([90, 100, 120]);
            expect(shownCompetencies()).toEqual([9, 10]);

            component.selectCompetencies([9]);
            expect(shownUnits()).toEqual([90, 120]);
            component.selectCompetencies([10]);
            expect(shownUnits()).toEqual([90, 100]);
            component.selectCompetencies([9, 10]);
            expect(shownUnits()).toEqual([90, 100, 120]);

            component.selectCompetencies([]);
            component.selectLectureUnits([100]);
            expect(shownCompetencies()).toEqual([10]);
            component.selectLectureUnits([120]);
            expect(shownCompetencies()).toEqual([9]);
            component.selectLectureUnits([100, 120]);
            expect(shownCompetencies()).toEqual([9, 10]);

            component.selectLectureUnits([100]);
            component.selectCompetencies([9]);
            expect(shownCompetencies()).toEqual([9, 10]);
            expect(shownUnits()).toEqual([90, 100, 120]);
        });

        it('should combine both filters and say so when no question matches them', () => {
            setupWithUnits();

            component.selectCompetencies([9]);
            component.selectLectureUnits([90]);
            fixture.detectChanges();
            expect(poolService.getQuestions).toHaveBeenLastCalledWith(1, { competencyIds: [9], lectureUnitIds: [90], page: 0, size: 20 });
            expect(component.questions().map((item) => item.id)).toEqual([1, 2]);
            expect(byTestId('pool-filter-no-match')).toBeNull();

            component.selectCompetencies([9, 10]);
            component.selectLectureUnits([90, 100]);
            expect(component.questions().map((item) => item.id)).toEqual([1, 2, 3]);

            component.selectCompetencies([10]);
            component.selectLectureUnits([90]);
            fixture.detectChanges();
            expect(component.questions()).toHaveLength(0);
            expect(byTestId('pool-filter-no-match').textContent).toContain('artemisApp.hyperion.quizQuestionPool.filter.noMatch');
        });

        it('should offer no lecture unit filter while at most one lecture unit has questions', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
            vi.spyOn(poolService, 'getLectureUnits').mockReturnValue(of([lectureUnit(9, 90, 'Unit 9', 3), lectureUnit(10, 100, 'Unit 10', 0)]));
            component.refresh();
            fixture.detectChanges();

            expect(element('#pool-lecture-unit-filter')).toBeNull();
        });

        it('should keep a filter that holds a selection when only one option remains, so that the selection can be cleared', () => {
            setup({ isAtLeastEditor: true, isAtLeastInstructor: true });
            vi.spyOn(poolService, 'getLectureUnits').mockReturnValue(of([lectureUnit(9, 90, 'Unit 9', 3), lectureUnit(10, 100, 'Unit 10', 2)]));
            component.refresh();
            component.selectLectureUnits([90]);
            // the other unit was excluded and lost its questions, so the filter offers only the selected unit
            vi.spyOn(poolService, 'getLectureUnits').mockReturnValue(of([lectureUnit(9, 90, 'Unit 9', 3), lectureUnit(10, 100, 'Unit 10', 0)]));
            component.refresh();
            fixture.detectChanges();

            expect(component.selectedLectureUnitIds()).toEqual([90]);
            expect(element('#pool-lecture-unit-filter')).not.toBeNull();
        });

        it.each([
            ['pool-competency-filter', 'selectCompetencies', ['Arrays', 'Loops'], [9, 10]],
            ['pool-lecture-unit-filter', 'selectLectureUnits', ['Unit 9 (Week 1)', 'Unit 10 (Week 2)'], [90, 100]],
        ] as const)('should let the instructor choose several options of %s', (filterId, method, labels, ids) => {
            setupWithUnits();
            const selectSpy = vi.spyOn(component, method);
            const trigger = element(`#${filterId}`);
            expect(trigger.getAttribute('role')).toBe('combobox');

            trigger.click();
            fixture.detectChanges();
            expect(optionLabels()).toEqual(labels);
            optionRows()[0].click();
            fixture.detectChanges();
            optionRows()[1].click();
            fixture.detectChanges();

            expect(selectSpy).toHaveBeenLastCalledWith([...ids]);
            expect(optionRows().map((option) => option.getAttribute('aria-selected'))).toEqual(['true', 'true']);
        });

        it.each([
            [[], [], 'all'],
            [[9, 10], [90, 100], 'competenciesInUnits'],
            [[], [90], 'units'],
            [[9], [], 'competencies'],
            [[9], [90], 'competenciesInUnits'],
        ] as const)(
            'should describe the deletion for competencies %j and lecture units %j as %s, only a filter without a selection restricting nothing',
            (competencyIds, unitIds, kind) => {
                setupWithUnits();
                component.selectCompetencies([...competencyIds]);
                component.selectLectureUnits([...unitIds]);
                fixture.detectChanges();

                expect(component.deleteScope().kind).toBe(kind);
                expect(element('#pool-delete-scope-help').textContent?.trim()).toBe(`artemisApp.hyperion.quizQuestionPool.list.deleteScope.${kind}`);
            },
        );

        it.each([
            {
                scope: 'every question of the course while nothing is selected',
                competencyIds: [],
                unitIds: [],
                question: 'questionAll',
                names: { competencies: '', units: '' },
                count: 3,
            },
            {
                scope: 'the questions of the selected competencies',
                competencyIds: [9],
                unitIds: [],
                question: 'questionCompetencies',
                names: { competencies: '“Arrays”', units: '' },
                count: 2,
            },
            {
                scope: 'the questions of the selected lecture units alone',
                competencyIds: [],
                unitIds: [90],
                question: 'questionUnits',
                names: { competencies: '', units: '“Unit 9 (Week 1)”' },
                count: 2,
            },
        ])(
            'should delete $scope after the course title was typed, name them in the confirmation and reload the whole list',
            ({ competencyIds, unitIds, question, names, count }) => {
                setupWithUnits();
                vi.spyOn(alertService, 'success');
                interpolateNames();
                const dialog = catchDeleteDialog();
                const deleteSpy = vi.spyOn(poolService, 'deleteQuestions').mockReturnValue(of(count));
                component.selectCompetencies(competencyIds);
                component.selectLectureUnits(unitIds);
                fixture.detectChanges();

                byTestId('pool-delete-questions').click();

                expect(dialog.options?.entityTitle).toBe('Programming');
                expect(dialog.options?.deleteQuestion).toBe(`artemisApp.hyperion.quizQuestionPool.deleteDialog.${question}`);
                expect(dialog.options?.translateValues).toEqual({ ...names, count });
                // the dialog asks for the course title before it deletes
                expect(dialog.options?.requireConfirmationOnlyForAdditionalChecks).toBe(false);
                dialog.confirm();

                expect(deleteSpy).toHaveBeenCalledWith(1, competencyIds, unitIds);
                expect(alertService.success).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.deleteDialog.deleted', { count });
                expect(component.selectedCompetencyIds()).toEqual([]);
                expect(component.selectedLectureUnitIds()).toEqual([]);
                expect(poolService.getQuestions).toHaveBeenLastCalledWith(1, { competencyIds: [], lectureUnitIds: [], page: 0, size: 20 });
                expect(component.questions()).toHaveLength(3);
            },
        );

        it('should keep a lecture unit filter chosen while a deletion of other units ran', () => {
            setupWithUnits();
            interpolateNames();
            component.selectLectureUnits([90]);
            fixture.detectChanges();
            const dialog = catchDeleteDialog();
            const deleted = new Subject<number>();
            vi.spyOn(poolService, 'deleteQuestions').mockReturnValue(deleted.asObservable());

            byTestId('pool-delete-questions').click();
            dialog.confirm();
            component.selectLectureUnits([100]);
            deleted.next(2);
            deleted.complete();

            expect(component.selectedLectureUnitIds()).toEqual([100]);
        });

        it('should request the list of a filter change again that a single deletion made stale', () => {
            setupWithUnits();
            const staleList = new Subject<PoolQuestionPage>();
            const getQuestions = vi.spyOn(poolService, 'getQuestions').mockReturnValueOnce(staleList.asObservable());
            vi.spyOn(poolService, 'deleteQuestion').mockReturnValue(of(undefined));
            component.selectLectureUnits([90]);

            component.confirmDeleteQuestion(2);
            fixture.debugElement.injector.get(TumAetUiConfirmationService).request(undefined)!.accept();
            staleList.next(page(questions()));

            expect(component.pendingFilterChange()).toBeUndefined();
            expect(getQuestions).toHaveBeenLastCalledWith(1, { competencyIds: [], lectureUnitIds: [90], page: 0, size: 20 });
        });

        it('should not offer to delete after a response drops a selected competency the pool no longer offers until the list without it arrives', () => {
            setupWithUnits();
            const unfiltered = new Subject<PoolQuestionPage>();
            // the list of competency 9 is empty, and the pool no longer offers competency 9
            vi.spyOn(poolService, 'getQuestions')
                .mockReturnValueOnce(of(page([])))
                .mockReturnValueOnce(unfiltered.asObservable());
            const openDialog = vi.spyOn(TestBed.inject(DeleteDialogService), 'openDeleteDialog');

            component.selectCompetencies([9]);
            fixture.detectChanges();

            expect(component.selectedCompetencyIds()).toEqual([]);
            expect(byTestId<HTMLButtonElement>('pool-delete-questions').disabled).toBe(true);
            component.confirmDeleteQuestions();
            expect(openDialog).not.toHaveBeenCalled();

            unfiltered.next(page(questions()));
            fixture.detectChanges();
            expect(byTestId<HTMLButtonElement>('pool-delete-questions').disabled).toBe(false);
        });

        it('should not offer to delete after the list of a new filter failed to load, since its count is unknown', () => {
            setupWithUnits();
            vi.spyOn(poolService, 'getQuestions').mockReturnValue(throwError(() => new Error('boom')));
            const openDialog = vi.spyOn(TestBed.inject(DeleteDialogService), 'openDeleteDialog');

            component.selectLectureUnits([90]);
            fixture.detectChanges();

            expect(byTestId<HTMLButtonElement>('pool-delete-questions').disabled).toBe(true);
            component.confirmDeleteQuestions();
            expect(openDialog).not.toHaveBeenCalled();
        });

        it('should not offer to delete again until the list of the filters a deletion cleared has arrived', () => {
            setupWithUnits();
            interpolateNames();
            component.selectCompetencies([9]);
            fixture.detectChanges();
            const dialog = catchDeleteDialog();
            vi.spyOn(poolService, 'deleteQuestions').mockReturnValue(of(2));
            const unfiltered = new Subject<PoolQuestionPage>();
            vi.spyOn(poolService, 'getQuestions').mockReturnValue(unfiltered.asObservable());

            byTestId('pool-delete-questions').click();
            dialog.confirm();
            fixture.detectChanges();

            expect(component.selectedCompetencyIds()).toEqual([]);
            expect(byTestId<HTMLButtonElement>('pool-delete-questions').disabled).toBe(true);

            unfiltered.next(page(questions()));
            fixture.detectChanges();
            expect(byTestId<HTMLButtonElement>('pool-delete-questions').disabled).toBe(false);
        });

        it('should not offer to delete while the list of a new filter has not arrived, since the count would name the earlier list', () => {
            setupWithUnits();
            const pendingList = new Subject<PoolQuestionPage>();
            vi.spyOn(poolService, 'getQuestions').mockReturnValue(pendingList.asObservable());

            component.selectLectureUnits([90]);
            fixture.detectChanges();
            expect(byTestId<HTMLButtonElement>('pool-delete-questions').disabled).toBe(true);

            pendingList.next(page(questions()));
            fixture.detectChanges();
            expect(byTestId<HTMLButtonElement>('pool-delete-questions').disabled).toBe(false);
        });

        it('should delete only the questions of the selected options when every offered option is selected', () => {
            setupWithUnits();
            interpolateNames();
            const dialog = catchDeleteDialog();
            const deleteSpy = vi.spyOn(poolService, 'deleteQuestions').mockReturnValue(of(3));
            component.selectCompetencies([9, 10]);
            component.selectLectureUnits([90, 100]);
            fixture.detectChanges();

            byTestId('pool-delete-questions').click();

            // a question of a lecture unit the filter no longer offers keeps out of the deletion, so the confirmation names what is sent
            expect(dialog.options?.deleteQuestion).toBe('artemisApp.hyperion.quizQuestionPool.deleteDialog.questionCompetenciesInUnits');
            expect(dialog.options?.translateValues).toEqual({ competencies: component.deleteScopeNames().competencies, units: component.deleteScopeNames().units, count: 3 });
            dialog.confirm();
            expect(deleteSpy).toHaveBeenCalledWith(1, [9, 10], [90, 100]);
        });

        it('should show the delete button only once the pool holds a question, not for planned, rejected, failed or given-up items alone', () => {
            setupWithUnits();
            component.progress.set(progressWith({ accepted: 0, rejected: 2, failed: 3, givenUp: 1, toRetry: 10 }));
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('[data-testid="pool-delete-questions"]')).toBeNull();

            // the accepted questions include the excluded ones, which the list shows as well
            component.progress.set(progressWith({ accepted: 1, rejected: 2, failed: 3, givenUp: 1 }));
            fixture.detectChanges();
            expect(byTestId<HTMLButtonElement>('pool-delete-questions').disabled).toBe(false);
        });

        it('should show the delete button while a build runs only once the pool holds a question, then disabled with its tooltip', () => {
            setupWithUnits();
            component.progress.set(progressWith({ running: true, accepted: 0, toRetry: 10 }));
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('[data-testid="pool-delete-questions"]')).toBeNull();

            component.progress.set(progressWith({ running: true, accepted: 1 }));
            fixture.detectChanges();
            const button = byTestId<HTMLButtonElement>('pool-delete-questions');
            expect(button.disabled).toBe(true);
            expect(hoverTooltip(button.parentElement!)?.trim()).toBe('artemisApp.hyperion.quizQuestionPool.list.deleteBlocked');
        });

        it('should not offer to delete when the filters match no question', () => {
            setupWithUnits();
            vi.spyOn(poolService, 'getQuestions').mockReturnValue(
                of({
                    items: [],
                    totalCount: 0,
                    competencies: [
                        { id: 9, title: 'Arrays' },
                        { id: 10, title: 'Loops' },
                    ],
                }),
            );
            const openDialog = vi.spyOn(TestBed.inject(DeleteDialogService), 'openDeleteDialog');

            component.selectCompetencies([10]);
            component.selectLectureUnits([90]);
            fixture.detectChanges();

            expect(component.selectedCompetencyIds()).toEqual([10]);
            expect(byTestId<HTMLButtonElement>('pool-delete-questions').disabled).toBe(true);
            component.confirmDeleteQuestions();
            expect(openDialog).not.toHaveBeenCalled();
        });

        it('should explain in its tooltip that nothing can be deleted while a build runs', () => {
            setupWithUnits();
            component.progress.set(progressWith({ running: true }));
            fixture.detectChanges();
            const button = byTestId<HTMLButtonElement>('pool-delete-questions');

            expect(button.disabled).toBe(true);
            expect(hoverTooltip(button.parentElement!)?.trim()).toBe('artemisApp.hyperion.quizQuestionPool.list.deleteBlocked');
        });

        it('should delete the questions of the selected competencies in the selected lecture units only and name both in its tooltip and confirmation', () => {
            setupWithUnits();
            interpolateNames();
            const dialog = catchDeleteDialog();
            const deleteSpy = vi.spyOn(poolService, 'deleteQuestions').mockReturnValue(of(2));
            const button = () => byTestId('pool-delete-questions');
            const scopeHelp = () => element('#pool-delete-scope-help').textContent?.trim();
            component.selectCompetencies([9]);
            fixture.detectChanges();
            // The button only says "Delete"; what it deletes is its tooltip and its description.
            expect(button().textContent?.trim()).toBe('artemisApp.hyperion.quizQuestionPool.list.delete');
            expect(button().getAttribute('aria-describedby')).toBe('pool-delete-scope-help');
            expect(scopeHelp()).toBe('artemisApp.hyperion.quizQuestionPool.list.deleteScope.competencies');
            expect(hoverTooltip(button().parentElement!)?.trim()).toBe('artemisApp.hyperion.quizQuestionPool.list.deleteScope.competencies');

            component.selectLectureUnits([90]);
            fixture.detectChanges();
            expect(button().textContent?.trim()).toBe('artemisApp.hyperion.quizQuestionPool.list.delete');
            expect(scopeHelp()).toBe('artemisApp.hyperion.quizQuestionPool.list.deleteScope.competenciesInUnits');
            expect(component.deleteScopeNames()).toEqual({ competencies: '“Arrays”', units: '“Unit 9 (Week 1)”' });
            expect(hoverTooltip(button().parentElement!)?.trim()).toBe('artemisApp.hyperion.quizQuestionPool.list.deleteScope.competenciesInUnits');

            button().click();
            expect(dialog.options?.entityTitle).toBe('Programming');
            expect(dialog.options?.deleteConfirmationText).toBe('artemisApp.hyperion.quizQuestionPool.deleteDialog.typeCourseTitle');
            expect(dialog.options?.deleteQuestion).toBe('artemisApp.hyperion.quizQuestionPool.deleteDialog.questionCompetenciesInUnits');
            expect(dialog.options?.translateValues).toEqual({ competencies: '“Arrays”', units: '“Unit 9 (Week 1)”', count: 2 });
            dialog.confirm();

            expect(deleteSpy).toHaveBeenCalledWith(1, [9], [90]);
            // The competencies keep their questions in other lecture units, so only the lecture units leave the filter.
            expect(component.selectedCompetencyIds()).toEqual([9]);
            expect(component.selectedLectureUnitIds()).toEqual([]);
        });

        it('should name the selected competencies and lecture units in the current language', () => {
            setupWithUnits();
            const translateService = TestBed.inject(TranslateService);
            vi.spyOn(translateService, 'instant').mockImplementation((key: string | string[], params?: object) => {
                const name = (params as { name?: string } | undefined)?.name;
                const quotes = translateService.getCurrentLang() === 'de' ? ['„', '“'] : ['“', '”'];
                return name === undefined ? key.toString() : `${quotes[0]}${name}${quotes[1]}`;
            });
            component.selectCompetencies([9]);
            expect(component.deleteScopeNames().competencies).toBe('“Arrays”');

            translateService.use('de');

            expect(component.deleteScopeNames().competencies).toBe('„Arrays“');
        });

        it('should give the number of the selected competencies instead of their names once there are more than three', () => {
            setupWithUnits();
            interpolateNames();
            component.competencyOptions.set([1, 2, 3, 4, 5].map((id) => ({ id, title: `Competency ${id}` })));

            component.selectedCompetencyIds.set([1, 2, 3]);
            expect(component.deleteScopeNames().competencies).toBe('“Competency 1”, “Competency 2” or “Competency 3”');

            component.selectedCompetencyIds.set([1, 2, 3, 4]);
            expect(component.deleteScopeNames().competencies).toBe('any of 4 competencies');
        });

        it('should drop a selected lecture unit from the filter once it has no questions left', () => {
            setupWithUnits();
            component.selectLectureUnits([90, 100]);
            expect(component.selectedLectureUnitIds()).toEqual([90, 100]);

            vi.mocked(poolService.getLectureUnits).mockReturnValue(of([lectureUnit(9, 90, 'Unit 9', 2), lectureUnit(10, 100, 'Unit 10', 0), lectureUnit(10, 120, 'Unit 12', 1)]));
            component.refresh();

            expect(component.selectedLectureUnitIds()).toEqual([90]);
            expect(poolService.getQuestions).toHaveBeenLastCalledWith(1, { competencyIds: [], lectureUnitIds: [90], page: 0, size: 20 });
        });
    });
});
