import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnDestroy, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCardComponent } from '@tumaet/ui-angular/card';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiEmptyStateActionsDirective, TumAetUiEmptyStateComponent } from '@tumaet/ui-angular/empty-state';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiPanelComponent } from '@tumaet/ui-angular/panel';
import { TumAetUiProgressBarComponent } from '@tumaet/ui-angular/progress-bar';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faAnglesDown } from '@fortawesome/free-solid-svg-icons/faAnglesDown';
import { faAnglesUp } from '@fortawesome/free-solid-svg-icons/faAnglesUp';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { faGear } from '@fortawesome/free-solid-svg-icons/faGear';
import { faListCheck } from '@fortawesome/free-solid-svg-icons/faListCheck';
import { faPlay } from '@fortawesome/free-solid-svg-icons/faPlay';
import { faRotate } from '@fortawesome/free-solid-svg-icons/faRotate';
import { faStop } from '@fortawesome/free-solid-svg-icons/faStop';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { EMPTY, Observable, Subject, Subscription, interval, of } from 'rxjs';
import { catchError, exhaustMap, finalize, map, shareReplay, switchMap, takeUntil, tap, timeout } from 'rxjs/operators';
import { HttpErrorResponse } from '@angular/common/http';
import { TranslateService } from '@ngx-translate/core';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { AlertService } from 'app/foundation/service/alert.service';
import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';
import { ActionType } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { ButtonType } from 'app/shared-ui/components/buttons/button/button.component';
import { InfiniteScrollDirective } from 'app/shared-ui/infinite-scroll/infinite-scroll.directive';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { EnabledToggleComponent } from 'app/shared-ui/enabled-toggle/enabled-toggle.component';
import { CourseTitleBarTitleComponent } from 'app/course/shared/course-title-bar-title/course-title-bar-title.component';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { Course } from 'app/course/shared/entities/course.model';
import { QuizQuestionPoolService } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.service';
import { QuizQuestionPoolItemListComponent } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool-item-list/quiz-question-pool-item-list.component';
import { QuizQuestionPoolCreateQuizDialogComponent } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool-create-quiz-dialog/quiz-question-pool-create-quiz-dialog.component';
import { QuizQuestionHandoffService } from 'app/quiz/manage/update/quiz-question-handoff.service';
import { QuizQuestionPoolSettingsDialogComponent } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool-settings-dialog/quiz-question-pool-settings-dialog.component';
import {
    CompetencyOption,
    PoolLectureUnit,
    PoolLectureUnitGroup,
    PoolPlan,
    PoolProgress,
    PoolQuestion,
    PoolQuestionPage,
    PoolReviewRequest,
    PoolSelectionCandidate,
    PoolSelectionRequest,
    PoolSettings,
} from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';

interface LectureUnitGroup {
    id: number;
    name: string;
    questions: PoolQuestion[];
}

/** How many questions one request loads; the list grows by this many when its end scrolls into view or on "load more". */
const PAGE_SIZE = 20;
/** The most questions one refresh reloads while a build runs; the server caps requests at this size. */
const MAX_REFRESH_SIZE = 500;
/** How often progress and questions are reloaded while a build runs. */
const POLL_INTERVAL_MS = 3000;
/** How long a progress request may stay unanswered before the next poll tick replaces it. */
const POLL_TIMEOUT_MS = 10000;

/**
 * The per-course page of Hyperion's quiz question pool: progress and build trigger, the course's pool settings, and the pool's
 * questions grouped by lecture unit: those the filter accepted, which are used unless an instructor excludes them.
 */
@Component({
    selector: 'jhi-quiz-question-pool',
    templateUrl: './quiz-question-pool.component.html',
    imports: [
        NgTemplateOutlet,
        RouterLink,
        FaIconComponent,
        TumAetUiButtonDirective,
        TumAetUiCardComponent,
        TumAetUiConfirmDialogComponent,
        TumAetUiEmptyStateActionsDirective,
        TumAetUiEmptyStateComponent,
        TumAetUiMessageComponent,
        TumAetUiPanelComponent,
        TumAetUiProgressBarComponent,
        TumAetUiTagComponent,
        EnabledToggleComponent,
        TumAetUiTooltipDirective,
        HelpIconComponent,
        InfiniteScrollDirective,
        TranslateDirective,
        ArtemisTranslatePipe,
        ArtemisDatePipe,
        CourseTitleBarTitleComponent,
        CourseTitleBarTitleDirective,
        CourseTitleBarActionsDirective,
        QuizQuestionPoolItemListComponent,
        QuizQuestionPoolSettingsDialogComponent,
        QuizQuestionPoolCreateQuizDialogComponent,
    ],
    providers: [TumAetUiConfirmationService],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class QuizQuestionPoolComponent implements OnInit, OnDestroy {
    private readonly route = inject(ActivatedRoute);
    private readonly router = inject(Router);
    private readonly handoffService = inject(QuizQuestionHandoffService);
    private readonly destroyRef = inject(DestroyRef);
    private readonly courseManagementService = inject(CourseManagementService);
    private readonly poolService = inject(QuizQuestionPoolService);
    private readonly alertService = inject(AlertService);
    private readonly translateService = inject(TranslateService);
    private readonly confirmationService = inject(TumAetUiConfirmationService);
    private readonly deleteDialogService = inject(DeleteDialogService);

    readonly faPlay = faPlay;
    readonly faRotate = faRotate;
    readonly faListCheck = faListCheck;
    readonly faGear = faGear;
    readonly faTrash = faTrash;
    readonly faCircleInfo = faCircleInfo;
    readonly faStop = faStop;
    readonly faBan = faBan;
    readonly faTriangleExclamation = faTriangleExclamation;
    protected readonly faAnglesDown = faAnglesDown;
    protected readonly faAnglesUp = faAnglesUp;

    readonly courseId = signal<number | undefined>(undefined);
    readonly course = signal<Course | undefined>(undefined);
    readonly progress = signal<PoolProgress | undefined>(undefined);
    /** The pool a build would plan with the stored settings; reloaded when the settings, the pool or the build state change. */
    readonly plan = signal<PoolPlan | undefined>(undefined);
    readonly setupDetailsFailed = signal(false);
    readonly questions = signal<PoolQuestion[]>([]);
    /** How many questions the pool holds across all pages. */
    readonly totalQuestionCount = signal(0);
    /** The lecture units the pool generates from; the panel listing them starts folded. */
    readonly lectureUnits = signal<PoolLectureUnit[]>([]);
    readonly lectureUnitCount = computed(() => new Set(this.lectureUnits().map((unit) => unit.lectureUnitId)).size);
    readonly setupSourceUnitCount = computed(() => (this.lectureUnitCount() ? this.lectureUnitCount() - this.excludedUnitCount() : undefined));
    readonly unitsCollapsed = signal(true);
    readonly busyLectureUnitIds = signal<ReadonlySet<number>>(new Set());
    readonly isLoadingMore = signal(false);
    readonly isDeleting = signal(false);
    /** Error text for the bulk-delete dialog; an empty value closes it. */
    private readonly deleteError = new Subject<string>();
    readonly settings = signal<PoolSettings | undefined>(undefined);
    private readonly courseChanged = new Subject<void>();
    readonly settingsDialogVisible = signal(false);
    readonly createQuizDialogVisible = signal(false);
    /** The questions a draw may take, counted per cell; loaded when the create-quiz dialog opens. */
    readonly selectionCandidates = signal<PoolSelectionCandidate[]>([]);
    readonly isLoadingCandidates = signal(false);
    readonly isCreatingQuiz = signal(false);
    /** The competencies the create-quiz dialog offers: those with a lecture unit on the page. */
    readonly quizCompetencies = computed<CompetencyOption[]>(() => {
        const competencies = new Map<number, CompetencyOption>();
        for (const unit of this.lectureUnits()) {
            if (!competencies.has(unit.competencyId)) {
                competencies.set(unit.competencyId, { id: unit.competencyId, title: unit.competencyTitle });
            }
        }
        return [...competencies.values()];
    });
    /** Whether the user may delete every question of the course. */
    readonly canDeleteQuestions = computed(() => this.isInstructor() && !!this.progress() && !this.needsSetup());
    readonly isLoading = signal(false);
    readonly isStartingBuild = signal(false);
    /** Whether the running build was asked to stop and has not reported its end yet. */
    readonly isCancelling = signal(false);
    readonly isSavingSettings = signal(false);
    readonly busyQuestionIds = signal<ReadonlySet<number>>(new Set());
    /** Whether "Collapse all" was chosen more recently than "Expand all"; questions start collapsed to their title line. */
    private readonly questionsCollapsedByDefault = signal(true);
    /** The questions folded or unfolded one by one since then, which differ from that default. */
    private readonly questionsToggledOnTheirOwn = signal<ReadonlySet<number>>(new Set());

    /** A later refresh or a completed settings update supersedes an unfinished read. */
    private settingsRead?: Subscription;
    private planRead?: Subscription;
    private progressRead?: Subscription;
    private pollingSubscription?: Subscription;

    /** The pending draw for a new quiz; closing the create-quiz dialog or changing the course cancels it. */
    private createQuizSubscription?: Subscription;

    /** Advances whenever polling is requested; a final refresh stops polling only while no later request has been made. */
    private pollGeneration = 0;

    /** Orders question-list requests against stored exclusions. */
    private requestSequence = 0;

    /** The sequence number at which a question's exclusion was last stored, by question id. */
    private readonly reviewSequences = new Map<number, number>();

    /** The sequence number of the question-list request whose response the list shows. */
    private appliedQuestionsAt = 0;

    readonly isInstructor = computed(() => !!this.course()?.isAtLeastInstructor);
    readonly canReview = computed(() => !!this.course()?.isAtLeastEditor);
    readonly canDelete = computed(() => !!this.course()?.isAtLeastInstructor);
    readonly isRunning = computed(() => !!this.progress()?.running);
    /** A previously built pool can be empty again after deleting questions or cancelling a build. */
    readonly needsSetup = computed(() => {
        const progress = this.progress();
        return progress?.total === 0 && !progress.running && !progress.built;
    });
    /** Whether the server reported that the pool has no model endpoint, so no build can start. */
    readonly isModelMissing = computed(() => this.progress()?.modelConfigured === false);
    /** The questions the pool holds once the next build is complete: those it holds now plus those that build would add. */
    readonly nextBuildCount = computed(() => (this.progress()?.total ?? 0) + (this.plan()?.missing ?? 0));
    /**
     * The planned questions: those of the running build while one runs, otherwise those the pool holds after the next build. A build
     * adds questions and never removes them, so lowering the settings leaves this number as it is.
     */
    readonly plannedCount = computed(() => (this.isRunning() ? (this.progress()?.total ?? 0) : this.nextBuildCount()));
    /**
     * Questions the next build would generate, shown while no build runs: those it adds and the planned ones that are not accepted yet, so
     * that the generated questions and these add up to the planned ones.
     */
    readonly missingInNextBuild = computed(() => (this.isRunning() ? 0 : (this.plan()?.missing ?? 0) + (this.progress()?.toRetry ?? 0)));
    /**
     * When the next overnight run starts, shown while the course has overnight generation on, its pool misses questions and it waits in no
     * running overnight run; undefined otherwise.
     */
    readonly nextOvernightBuild = computed(() => {
        const progress = this.progress();
        if (!this.settings()?.poolGenerationEnabled || this.missingInNextBuild() === 0 || progress?.overnightCoursesAhead !== undefined) {
            return undefined;
        }
        return progress?.nextOvernightBuild;
    });
    readonly progressPercent = computed(() => {
        const progress = this.progress();
        const planned = this.plannedCount();
        if (!progress || planned === 0) {
            return 0;
        }
        return Math.round(((progress.judged + progress.failed) / planned) * 100);
    });
    readonly remainingQuestions = computed(() => Math.max(0, this.totalQuestionCount() - this.questions().length));
    /** The lecture units grouped by the competency they are listed under, in the server's order. */
    readonly lectureUnitGroups = computed<PoolLectureUnitGroup[]>(() => {
        const groups = new Map<number, PoolLectureUnitGroup>();
        for (const unit of this.lectureUnits()) {
            let group = groups.get(unit.competencyId);
            if (!group) {
                group = { competencyId: unit.competencyId, competencyTitle: unit.competencyTitle, units: [] };
                groups.set(unit.competencyId, group);
            }
            group.units.push(unit);
        }
        return [...groups.values()];
    });
    readonly excludedUnitCount = computed(
        () =>
            new Set(
                this.lectureUnits()
                    .filter((unit) => unit.excluded)
                    .map((unit) => unit.lectureUnitId),
            ).size,
    );
    /** The loaded questions grouped by lecture unit, in the server's order. */
    readonly groups = computed<LectureUnitGroup[]>(() => {
        const groups = new Map<number, LectureUnitGroup>();
        for (const question of this.questions()) {
            let unit = groups.get(question.lectureUnitId);
            if (!unit) {
                unit = { id: question.lectureUnitId, name: question.lectureUnitName, questions: [] };
                groups.set(question.lectureUnitId, unit);
            }
            unit.questions.push(question);
        }
        return [...groups.values()];
    });
    /** The loaded questions folded to a single line with their title. */
    readonly collapsedQuestionIds = computed<ReadonlySet<number>>(() => {
        const collapsedByDefault = this.questionsCollapsedByDefault();
        const toggledOnTheirOwn = this.questionsToggledOnTheirOwn();
        return new Set(
            this.questions()
                .map((question) => question.id)
                .filter((id) => collapsedByDefault !== toggledOnTheirOwn.has(id)),
        );
    });
    /** Whether every loaded question is folded, so that the shared button offers to expand them all. */
    readonly allQuestionsCollapsed = computed(() => this.questions().length > 0 && this.collapsedQuestionIds().size === this.questions().length);

    ngOnInit(): void {
        this.route.params.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
            const courseId = Number(params['courseId']);
            this.resetCourseState();
            this.courseId.set(courseId);
            this.loadCourse(courseId);
        });
    }

    /**
     * Drops the state of the course shown so far, including its polling, so that a course change never shows or refreshes the old one.
     */
    private resetCourseState(): void {
        this.courseChanged.next();
        this.stopPolling();
        this.course.set(undefined);
        this.progress.set(undefined);
        this.plan.set(undefined);
        this.questions.set([]);
        this.totalQuestionCount.set(0);
        this.lectureUnits.set([]);
        this.unitsCollapsed.set(true);
        this.busyLectureUnitIds.set(new Set());
        this.settings.set(undefined);
        this.settingsDialogVisible.set(false);
        this.cancelDraw();
        this.createQuizDialogVisible.set(false);
        this.selectionCandidates.set([]);
        this.busyQuestionIds.set(new Set());
        this.isCancelling.set(false);
        this.reviewSequences.clear();
        this.appliedQuestionsAt = 0;
        this.confirmationService.close(undefined);
    }

    private isCurrent(courseId: number): boolean {
        return this.courseId() === courseId;
    }

    /** Loads how many questions a draw may take, then opens the create-quiz dialog for the course shown when it was requested. */
    openCreateQuizDialog(): void {
        const courseId = this.courseId();
        if (!courseId || this.isLoadingCandidates()) {
            return;
        }
        this.isLoadingCandidates.set(true);
        this.poolService
            .getSelectionCandidates(courseId)
            .pipe(
                finalize(() => this.isLoadingCandidates.set(false)),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: (candidates) => {
                    if (!this.isCurrent(courseId)) {
                        return;
                    }
                    this.selectionCandidates.set(candidates);
                    this.createQuizDialogVisible.set(true);
                },
                error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.createQuiz.failed'),
            });
    }

    /**
     * Draws the requested questions from the pool and opens the quiz editor with them. A draw that yields nothing keeps the dialog
     * open; a draw that yields fewer than requested opens the editor with what it yielded and says so.
     */
    createQuiz(request: PoolSelectionRequest): void {
        const courseId = this.courseId();
        if (!courseId || this.isCreatingQuiz()) {
            return;
        }
        this.isCreatingQuiz.set(true);
        this.createQuizSubscription = this.poolService
            .selectQuestions(courseId, request)
            .pipe(
                finalize(() => this.isCreatingQuiz.set(false)),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: (selection) => {
                    if (!this.isCurrent(courseId)) {
                        return;
                    }
                    const questions = selection.questions.flatMap((question) => (question.question ? [question.question] : []));
                    if (!questions.length) {
                        this.alertService.warning('artemisApp.hyperion.quizQuestionPool.createQuiz.none');
                        return;
                    }
                    if (questions.length < selection.requested) {
                        this.alertService.info('artemisApp.hyperion.quizQuestionPool.createQuiz.fewer', { selected: questions.length, requested: selection.requested });
                    }
                    const offerId = this.handoffService.offer(courseId, questions);
                    this.createQuizDialogVisible.set(false);
                    this.router.navigate(['/course-management', courseId, 'quiz-exercises', 'new']).then(
                        (opened) => {
                            if (!opened) {
                                this.handoffService.clear(offerId);
                            }
                        },
                        () => this.handoffService.clear(offerId),
                    );
                },
                error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.createQuiz.failed'),
            });
    }

    /**
     * Shows or hides the create-quiz dialog; hiding it cancels a pending draw, so the quiz editor does not open afterwards.
     *
     * @param visible whether the dialog is shown
     */
    setCreateQuizDialogVisible(visible: boolean): void {
        if (!visible) {
            this.cancelDraw();
        }
        this.createQuizDialogVisible.set(visible);
    }

    private cancelDraw(): void {
        this.createQuizSubscription?.unsubscribe();
        this.createQuizSubscription = undefined;
    }

    /**
     * Replaces the question list with a server response, unless the response of a later request is shown already. Questions whose
     * exclusion was stored after the request started keep their newer state until a later response carries it.
     *
     * @param page        the response
     * @param requestedAt the sequence number of the request
     * @param keepTail    whether the loaded questions that a running build pushed beyond the refreshed range stay, see {@link withLoadedTail};
     *                    a response that holds the whole pool leaves nothing beyond it, so then no loaded question stays that it lacks. When more
     *                    questions are loaded than a refresh reloads and the pool changed, the unrefreshed ones go instead: the next page is asked
     *                    for by the number of loaded questions, so a question the build added among them would never be loaded
     */
    private applyQuestions(page: PoolQuestionPage, requestedAt: number, keepTail = false): void {
        if (requestedAt < this.appliedQuestionsAt) {
            return;
        }
        this.appliedQuestionsAt = requestedAt;
        const knownTotal = this.totalQuestionCount();
        this.questions.update((current) => {
            const refreshed = this.keepNewerDecisions(current, page.items, requestedAt);
            if (!keepTail || page.items.length >= page.totalCount) {
                return refreshed;
            }
            if (current.length > MAX_REFRESH_SIZE && poolChanged(current, refreshed, knownTotal, page.totalCount)) {
                return refreshed;
            }
            return withLoadedTail(current, refreshed);
        });
        this.totalQuestionCount.set(page.totalCount);
    }

    /** Takes the server's questions, except those whose exclusion was stored after the request started. */
    private keepNewerDecisions(current: PoolQuestion[], incoming: PoolQuestion[], requestedAt: number): PoolQuestion[] {
        const byId = new Map(current.map((question) => [question.id, question]));
        return incoming.map((question) => ((this.reviewSequences.get(question.id) ?? 0) > requestedAt ? (byId.get(question.id) ?? question) : question));
    }

    /** The size that reloads every question shown so far in one request. */
    private refreshSize(loaded: number): number {
        return Math.min(MAX_REFRESH_SIZE, Math.max(PAGE_SIZE, Math.ceil(loaded / PAGE_SIZE) * PAGE_SIZE));
    }

    /**
     * Reloads the first {@code size} questions and replaces the list with them.
     *
     * @param courseId the course
     * @param size     how many questions to reload
     * @param keepTail whether loaded questions that the build pushed beyond the reloaded range stay, as the polling refresh wants it
     * @returns completes after the list was replaced; a failed request completes without a value
     */
    private reloadQuestions(courseId: number, size: number, keepTail = false): Observable<unknown> {
        const requestedAt = ++this.requestSequence;
        return this.poolService.getQuestions(courseId, { page: 0, size }).pipe(
            tap((page) => {
                if (this.isCurrent(courseId)) {
                    this.applyQuestions(page, requestedAt, keepTail);
                }
            }),
        );
    }

    /** Appends the next page of the grouped list. */
    loadMoreQuestions(): void {
        const courseId = this.courseId();
        if (!courseId || this.isLoading() || this.isLoadingMore() || this.remainingQuestions() === 0) {
            return;
        }
        this.isLoadingMore.set(true);
        const requestedAt = ++this.requestSequence;
        const page = Math.floor(this.questions().length / PAGE_SIZE);
        this.poolService
            .getQuestions(courseId, { page, size: PAGE_SIZE })
            .pipe(
                finalize(() => this.isLoadingMore.set(false)),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: (result) => {
                    if (this.isCurrent(courseId) && requestedAt > this.appliedQuestionsAt) {
                        const known = new Set(this.questions().map((question) => question.id));
                        this.questions.update((current) => [...current, ...result.items.filter((question) => !known.has(question.id))]);
                        this.totalQuestionCount.set(result.totalCount);
                    }
                },
                error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.errors.loadFailed'),
            });
    }

    ngOnDestroy(): void {
        this.stopPolling();
    }

    private loadCourse(courseId: number): void {
        this.courseManagementService
            .find(courseId)
            .pipe(takeUntil(this.courseChanged), takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (response) => {
                    if (!this.isCurrent(courseId)) {
                        return;
                    }
                    this.course.set(response.body ?? undefined);
                    this.refresh();
                },
                error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.errors.loadFailed'),
            });
    }

    /**
     * Reloads progress and questions, and keeps polling while a build is running or the course waits for its next turn in the running overnight run.
     */
    loadPool(courseId: number): void {
        this.isLoading.set(true);
        this.loadProgress(courseId);
        this.loadPlan(courseId);
        this.loadLectureUnits(courseId);
        this.reloadQuestions(courseId, PAGE_SIZE)
            .pipe(
                finalize(() => this.isLoading.set(false)),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.errors.loadFailed'),
            });
    }

    private loadProgress(courseId: number): void {
        this.progressRead?.unsubscribe();
        this.progressRead = this.poolService
            .getProgress(courseId)
            .pipe(takeUntil(this.courseChanged), takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (progress) => {
                    if (!this.isCurrent(courseId)) {
                        return;
                    }
                    this.applyProgress(progress);
                    if (followsBuilds(progress)) {
                        this.startPolling(courseId);
                    }
                },
                error: () => this.setupDetailsLoadFailed(),
            });
    }

    /** Takes a progress response; a build that has stopped ends the cancelling state and brings the plan and the lecture units up to date. */
    private applyProgress(progress: PoolProgress): void {
        const wasRunning = !!this.progress()?.running;
        this.progress.set(progress);
        if (!progress.running) {
            this.isCancelling.set(false);
            const courseId = this.courseId();
            if (wasRunning && courseId) {
                this.loadPlan(courseId);
                this.loadLectureUnits(courseId);
            }
        }
    }

    /** Loads the lecture units the pool generates from. */
    private loadLectureUnits(courseId: number): void {
        this.poolService
            .getLectureUnits(courseId)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (units) => {
                    if (!this.isCurrent(courseId)) {
                        return;
                    }
                    this.lectureUnits.set(units);
                },
                error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.errors.loadFailed'),
            });
    }

    /**
     * Excludes a lecture unit from generation after a confirmation, since its questions are deleted, or includes it again at once.
     *
     * @param unit the lecture unit
     */
    toggleLectureUnit(unit: PoolLectureUnit): void {
        const courseId = this.courseId();
        if (!courseId) {
            return;
        }
        if (unit.excluded) {
            this.setLectureUnitExcluded(courseId, unit.lectureUnitId, false);
            return;
        }
        this.confirmationService.confirm({
            header: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.units.excludeConfirmHeader'),
            message: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.units.excludeConfirmMessage', { unit: unit.lectureUnitName }),
            icon: faTriangleExclamation,
            acceptLabel: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.units.exclude'),
            acceptSeverity: 'danger',
            rejectLabel: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.settings.cancel'),
            rejectSeverity: 'secondary',
            accept: () => this.setLectureUnitExcluded(courseId, unit.lectureUnitId, true),
        });
    }

    private setLectureUnitExcluded(courseId: number, lectureUnitId: number, excluded: boolean): void {
        if (!this.isCurrent(courseId)) {
            this.alertService.warning('artemisApp.hyperion.quizQuestionPool.courseChanged');
            return;
        }
        if (this.busyLectureUnitIds().has(lectureUnitId)) {
            return;
        }
        this.busyLectureUnitIds.update((ids) => new Set([...ids, lectureUnitId]));
        this.poolService
            .updateLectureUnitRelevance(courseId, lectureUnitId, excluded)
            .pipe(
                finalize(() =>
                    this.busyLectureUnitIds.update((ids) => {
                        const next = new Set(ids);
                        next.delete(lectureUnitId);
                        return next;
                    }),
                ),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: () => {
                    if (this.isCurrent(courseId)) {
                        this.alertService.success(excluded ? 'artemisApp.hyperion.quizQuestionPool.units.excluded' : 'artemisApp.hyperion.quizQuestionPool.units.included');
                        this.loadPool(courseId);
                    }
                },
                error: (error: HttpErrorResponse) => this.alertService.error(this.deleteErrorKey(error, 'artemisApp.hyperion.quizQuestionPool.units.relevanceFailed')),
            });
    }

    private loadPlan(courseId: number): void {
        this.planRead?.unsubscribe();
        this.plan.set(undefined);
        this.planRead = this.poolService
            .getPlan(courseId)
            .pipe(takeUntil(this.courseChanged), takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (plan) => {
                    if (this.isCurrent(courseId)) {
                        this.plan.set(plan);
                    }
                },
                error: () => {
                    this.setupDetailsLoadFailed();
                },
            });
    }

    private loadSettings(courseId: number): void {
        this.settingsRead?.unsubscribe();
        this.settingsRead = this.poolService
            .getSettings(courseId)
            .pipe(takeUntil(this.courseChanged), takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (settings) => this.settings.set(settings),
                error: () => this.setupDetailsLoadFailed(),
            });
    }

    private setupDetailsLoadFailed(): void {
        this.setupDetailsFailed.set(true);
        this.alertService.error('artemisApp.hyperion.quizQuestionPool.errors.loadFailed');
    }

    /** Starts the first build with the saved generation settings and opts the course into overnight updates and student practice. */
    setupSmartQuizzes(): void {
        const courseId = this.courseId();
        if (
            !courseId ||
            !this.isInstructor() ||
            !this.needsSetup() ||
            !this.settings() ||
            !this.plan()?.missing ||
            this.isModelMissing() ||
            this.isSavingSettings() ||
            this.isStartingBuild()
        ) {
            return;
        }
        this.isSavingSettings.set(true);
        const enableOptions = this.poolService.updateOvernightGeneration(courseId, true).pipe(switchMap(() => this.poolService.updateStudentPracticeAccess(courseId, true)));
        this.requestBuild(courseId, enableOptions);
    }

    startBuild(): void {
        const courseId = this.courseId();
        if (!courseId || this.isStartingBuild()) {
            return;
        }
        this.requestBuild(courseId);
    }

    private requestBuild(courseId: number, enableOptions?: Observable<void>): void {
        this.isStartingBuild.set(true);
        let optionsSaved = false;
        const build = enableOptions
            ? enableOptions.pipe(
                  tap(() => (optionsSaved = true)),
                  switchMap(() => this.poolService.startBuild(courseId)),
                  // Once accepted by the instructor, finish setup for this course even if they navigate to another page.
                  shareReplay({ bufferSize: 1, refCount: false }),
              )
            : this.poolService.startBuild(courseId);
        build
            .pipe(
                takeUntil(this.courseChanged),
                takeUntilDestroyed(this.destroyRef),
                finalize(() => {
                    this.isStartingBuild.set(false);
                    if (enableOptions) {
                        this.isSavingSettings.set(false);
                    }
                }),
            )
            .subscribe({
                next: (result) => {
                    if (!this.isCurrent(courseId)) {
                        return;
                    }
                    if (enableOptions) {
                        this.settingsRead?.unsubscribe();
                        this.settings.update((settings) => settings && cloneWith(settings, { studentPracticeEnabled: true, poolGenerationEnabled: true }));
                    }
                    if (this.needsSetup()) {
                        this.progress.update((progress) => progress && cloneWith(progress, { running: true }));
                        this.loadProgress(courseId);
                    }
                    if (result.started) {
                        this.alertService.success('artemisApp.hyperion.quizQuestionPool.progress.started', { count: result.enqueued });
                    } else {
                        this.alertService.warning('artemisApp.hyperion.quizQuestionPool.progress.alreadyRunning');
                    }
                    this.startPolling(courseId);
                },
                error: (error: unknown) => {
                    if (enableOptions) {
                        this.alertService.error('artemisApp.hyperion.quizQuestionPool.setup.' + (optionsSaved ? 'buildFailedOvernightEnabled' : 'enableFailed'));
                        this.refresh();
                        return;
                    }
                    // The server's own alert explains that an administrator has to configure the model; reloading shows the page's notice.
                    if (error instanceof HttpErrorResponse && error.status === 503) {
                        this.refresh();
                        return;
                    }
                    this.alertService.error('artemisApp.hyperion.quizQuestionPool.progress.buildFailed');
                },
            });
    }

    /**
     * Folds or unfolds the lecture units panel when a click lands anywhere in its header row. The panel's own toggle button handles its
     * clicks itself and stays the control for keyboard users.
     */
    toggleUnitsFromHeader(event: MouseEvent): void {
        if (this.isHeaderClick(event)) {
            this.unitsCollapsed.update((collapsed) => !collapsed);
        }
    }

    /** Whether a click landed in a panel's header row but not on the panel's own toggle button. */
    private isHeaderClick(event: MouseEvent): boolean {
        const target = event.target as Element | null;
        return !!target?.closest('.tumaet-ui-panel-header') && !target.closest('.tumaet-ui-panel-toggler');
    }

    /** Asks for confirmation, then stops the running build after its current step. */
    confirmCancelBuild(): void {
        const courseId = this.courseId();
        if (!courseId) {
            return;
        }
        this.confirmationService.confirm({
            header: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.progress.cancelConfirmHeader'),
            message: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.progress.cancelConfirmMessage'),
            icon: faTriangleExclamation,
            acceptLabel: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.progress.cancelConfirmAccept'),
            acceptSeverity: 'danger',
            rejectLabel: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.progress.cancelConfirmReject'),
            rejectSeverity: 'secondary',
            accept: () => this.cancelBuild(courseId),
        });
    }

    private cancelBuild(courseId: number): void {
        if (!this.isCurrent(courseId)) {
            this.alertService.warning('artemisApp.hyperion.quizQuestionPool.courseChanged');
            return;
        }
        if (this.isCancelling()) {
            return;
        }
        this.isCancelling.set(true);
        this.poolService
            .cancelBuild(courseId)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: () => {
                    if (this.isCurrent(courseId)) {
                        this.alertService.success('artemisApp.hyperion.quizQuestionPool.progress.cancelRequested');
                        this.startPolling(courseId);
                    }
                },
                error: (error: HttpErrorResponse) => {
                    this.isCancelling.set(false);
                    if (error.status === 409) {
                        this.alertService.warning('artemisApp.hyperion.quizQuestionPool.progress.cancelNotRunning');
                        this.loadProgress(courseId);
                    } else {
                        this.alertService.error('artemisApp.hyperion.quizQuestionPool.progress.cancelFailed');
                    }
                },
            });
    }

    refresh(): void {
        const courseId = this.courseId();
        if (courseId) {
            this.setupDetailsFailed.set(false);
            this.loadPool(courseId);
            if (this.isInstructor()) {
                this.loadSettings(courseId);
            }
        }
    }

    /**
     * Turns practice on or off. Turning it on opens the student tab at once. Turning it off also interrupts access to active attempts, so it
     * asks first.
     *
     * @param enabled whether students may practice
     */
    setStudentPractice(enabled: boolean): void {
        const courseId = this.courseId();
        const settings = this.settings();
        if (!courseId || !settings || !this.isInstructor() || this.isSavingSettings() || settings.studentPracticeEnabled === enabled) {
            return;
        }
        if (enabled) {
            this.storeStudentPractice(courseId, enabled);
            return;
        }
        const prefix = 'artemisApp.hyperion.quizQuestionPool.access.';
        this.confirmationService.confirm({
            header: this.translateService.instant(prefix + 'confirmTitle'),
            message: this.translateService.instant(prefix + 'confirmMessage'),
            icon: faTriangleExclamation,
            acceptLabel: this.translateService.instant(prefix + 'confirmDisable'),
            acceptSeverity: 'danger',
            rejectLabel: this.translateService.instant(prefix + 'keepEnabled'),
            rejectSeverity: 'secondary',
            accept: () => this.storeStudentPractice(courseId, false),
        });
    }

    /** Updates only the overnight schedule, including while a manual build is running. */
    setOvernightGeneration(enabled: boolean): void {
        const courseId = this.courseId();
        const settings = this.settings();
        if (courseId && settings?.poolGenerationEnabled !== enabled) {
            this.storeCourseOption(courseId, this.poolService.updateOvernightGeneration(courseId, enabled), (current) => cloneWith(current, { poolGenerationEnabled: enabled }));
        }
    }

    /** Stores student access. */
    private storeStudentPractice(courseId: number, enabled: boolean): void {
        this.storeCourseOption(courseId, this.poolService.updateStudentPracticeAccess(courseId, enabled), (current) => cloneWith(current, { studentPracticeEnabled: enabled }));
    }

    /**
     * Stores one course option; the switches show the stored state, which a failed change leaves as it was.
     *
     * @param courseId the course
     * @param update   the request that stores the option
     * @param apply    the settings after the change
     */
    private storeCourseOption(courseId: number, update: Observable<void>, apply: (current: PoolSettings) => PoolSettings): void {
        if (!this.isCurrent(courseId)) {
            this.alertService.warning('artemisApp.hyperion.quizQuestionPool.courseChanged');
            return;
        }
        const settings = this.settings();
        if (!this.isInstructor() || !settings || this.isSavingSettings()) {
            return;
        }
        this.isSavingSettings.set(true);
        update
            .pipe(
                takeUntil(this.courseChanged),
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.isSavingSettings.set(false)),
            )
            .subscribe({
                next: () => {
                    this.settingsRead?.unsubscribe();
                    this.settings.set(apply(this.settings() ?? settings));
                },
                error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.settings.saveFailed'),
            });
    }

    openSettingsDialog(): void {
        if (this.settings()) {
            this.settingsDialogVisible.set(true);
        }
    }

    /**
     * Stores the settings the dialog hands over and closes it on success; on failure the dialog stays open with its draft. While a
     * build runs, the instructor first confirms that the change reaches the next build only.
     *
     * @param settings the edited settings
     */
    saveSettings(settings: PoolSettings): void {
        const courseId = this.courseId();
        if (!courseId) {
            return;
        }
        if (!this.isRunning()) {
            this.storeSettings(courseId, settings);
            return;
        }
        this.confirmationService.confirm({
            header: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.settings.nextBuildHeader'),
            message: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.settings.nextBuildMessage'),
            icon: faCircleInfo,
            acceptLabel: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.settings.nextBuildAccept'),
            rejectLabel: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.settings.cancel'),
            rejectSeverity: 'secondary',
            accept: () => this.storeSettings(courseId, settings),
        });
    }

    private storeSettings(courseId: number, settings: PoolSettings): void {
        if (!this.isCurrent(courseId)) {
            this.alertService.warning('artemisApp.hyperion.quizQuestionPool.courseChanged');
            return;
        }
        if (this.isSavingSettings()) {
            return;
        }
        this.isSavingSettings.set(true);
        this.poolService
            .updateSettings(courseId, settings)
            .pipe(
                takeUntil(this.courseChanged),
                finalize(() => this.isSavingSettings.set(false)),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: (stored) => {
                    if (!this.isCurrent(courseId)) {
                        return;
                    }
                    this.settingsRead?.unsubscribe();
                    this.settings.set(stored);
                    this.loadPlan(courseId);
                    this.settingsDialogVisible.set(false);
                    this.alertService.success('artemisApp.hyperion.quizQuestionPool.settings.saved');
                },
                error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.settings.saveFailed'),
            });
    }

    /** Folds one question to its title line, or unfolds it. */
    toggleQuestionCollapsed(questionId: number): void {
        this.questionsToggledOnTheirOwn.update((ids) => {
            const next = new Set(ids);
            if (!next.delete(questionId)) {
                next.add(questionId);
            }
            return next;
        });
    }

    /** Folds every question to its title line, also those loaded later, or unfolds them all, also those loaded later, once every listed one is folded. */
    toggleAllQuestionsCollapsed(): void {
        this.questionsCollapsedByDefault.set(!this.allQuestionsCollapsed());
        this.questionsToggledOnTheirOwn.set(new Set());
    }

    /** Excludes a question from practice and quizzes, or uses an excluded one again. */
    review(request: PoolReviewRequest): void {
        const courseId = this.courseId();
        if (!courseId || this.busyQuestionIds().has(request.questionId)) {
            return;
        }
        this.busyQuestionIds.update((ids) => new Set([...ids, request.questionId]));
        this.poolService
            .review(courseId, request.questionId, request.reviewState)
            .pipe(
                finalize(() =>
                    this.busyQuestionIds.update((ids) => {
                        const next = new Set(ids);
                        next.delete(request.questionId);
                        return next;
                    }),
                ),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: (updated) => {
                    if (this.isCurrent(courseId)) {
                        this.replaceQuestion(updated);
                        this.loadLectureUnits(courseId);
                    }
                },
                error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.list.reviewFailed'),
            });
    }

    /**
     * Shows a question as the server returned it after a change made on this page. A question-list response requested before the change keeps
     * the newer question until a later response carries it.
     */
    private replaceQuestion(updated: PoolQuestion): void {
        this.reviewSequences.set(updated.id, ++this.requestSequence);
        this.questions.update((questions) => questions.map((question) => (question.id === updated.id ? updated : question)));
    }

    /** Asks for confirmation, then removes one question from the pool of the course shown when the dialog opened. */
    confirmDeleteQuestion(questionId: number): void {
        const courseId = this.courseId();
        if (!courseId) {
            return;
        }
        this.confirmationService.confirm({
            header: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.list.deleteConfirmHeader'),
            message: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.list.deleteConfirmMessage'),
            icon: faTriangleExclamation,
            acceptLabel: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.list.delete'),
            acceptSeverity: 'danger',
            rejectLabel: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.settings.cancel'),
            rejectSeverity: 'secondary',
            accept: () => this.deleteQuestion(courseId, questionId),
        });
    }

    private deleteQuestion(courseId: number, questionId: number): void {
        if (!this.isCurrent(courseId)) {
            this.alertService.warning('artemisApp.hyperion.quizQuestionPool.list.deleteCourseChanged');
            return;
        }
        if (this.busyQuestionIds().has(questionId)) {
            return;
        }
        this.busyQuestionIds.update((ids) => new Set([...ids, questionId]));
        this.poolService
            .deleteQuestion(courseId, questionId)
            .pipe(
                finalize(() =>
                    this.busyQuestionIds.update((ids) => {
                        const next = new Set(ids);
                        next.delete(questionId);
                        return next;
                    }),
                ),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: () => {
                    if (!this.isCurrent(courseId)) {
                        return;
                    }
                    this.appliedQuestionsAt = ++this.requestSequence;
                    if (this.questions().some((question) => question.id === questionId)) {
                        this.questions.update((questions) => questions.filter((question) => question.id !== questionId));
                        this.totalQuestionCount.update((total) => Math.max(0, total - 1));
                    }
                    this.alertService.success('artemisApp.hyperion.quizQuestionPool.list.deleted');
                    this.loadProgress(courseId);
                    this.loadPlan(courseId);
                    // the slide coverage of the question's lecture unit may have counted a slide only this question tested
                    this.loadLectureUnits(courseId);
                },
                error: (error: HttpErrorResponse) => this.alertService.error(this.deleteErrorKey(error, 'artemisApp.hyperion.quizQuestionPool.list.deleteFailed')),
            });
    }

    /**
     * Opens the delete dialog for every question of the course and requires the course title. The dialog says how many listed questions that
     * are. The deletion applies to the course shown when the dialog opened and is refused if another course is shown when it is confirmed.
     */
    confirmDeleteQuestions(): void {
        const course = this.course();
        const courseId = this.courseId();
        if (!course || !courseId) {
            return;
        }
        const prefix = 'artemisApp.hyperion.quizQuestionPool.deleteDialog.';
        this.deleteDialogService.openDeleteDialog({
            entityTitle: course.title ?? '',
            deleteQuestion: prefix + 'questionAll',
            deleteConfirmationText: prefix + 'typeCourseTitle',
            translateValues: { count: this.totalQuestionCount() },
            actionType: ActionType.Delete,
            buttonType: ButtonType.ERROR,
            requireConfirmationOnlyForAdditionalChecks: false,
            dialogError: this.deleteError.asObservable(),
            delete: () => this.deleteQuestions(courseId),
        });
    }

    private deleteQuestions(courseId: number): void {
        if (!this.isCurrent(courseId)) {
            this.deleteError.next('');
            this.alertService.warning('artemisApp.hyperion.quizQuestionPool.list.deleteCourseChanged');
            return;
        }
        if (this.isDeleting()) {
            return;
        }
        this.isDeleting.set(true);
        this.poolService
            .deleteQuestions(courseId)
            .pipe(
                finalize(() => this.isDeleting.set(false)),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: (deleted) => {
                    this.deleteError.next('');
                    if (this.isCurrent(courseId)) {
                        this.alertService.success('artemisApp.hyperion.quizQuestionPool.deleteDialog.deleted', { count: deleted });
                        this.loadPool(courseId);
                    }
                },
                error: (error: HttpErrorResponse) =>
                    this.deleteError.next(this.translateService.instant(this.deleteErrorKey(error, 'artemisApp.hyperion.quizQuestionPool.deleteDialog.failed'))),
            });
    }

    /** A conflict means a build is running; every other failure gets the given text. */
    private deleteErrorKey(error: HttpErrorResponse, fallbackKey: string): string {
        return error.status === 409 ? 'artemisApp.hyperion.quizQuestionPool.errors.buildRunning' : fallbackKey;
    }

    /**
     * Polls progress while a build is running or the course waits for its next turn in the running overnight run, and reloads the questions
     * while a build is running and once after it stopped; while the course only waits, its place in the queue is all that changes. Polling ends
     * once a progress response reports neither and the question list requested on it has arrived; a failed request leaves polling on, so the
     * next tick asks again. A request to poll made while that list or the progress request is pending, such as a new build, keeps polling on,
     * and a progress response requested before it is ignored.
     */
    private startPolling(courseId: number): void {
        this.pollGeneration++;
        if (this.pollingSubscription) {
            return;
        }
        this.pollingSubscription = interval(POLL_INTERVAL_MS)
            .pipe(
                exhaustMap(() => {
                    const generation = this.pollGeneration;
                    return this.poolService.getProgress(courseId).pipe(
                        timeout(POLL_TIMEOUT_MS),
                        map((progress) => ({ progress, generation })),
                        catchError(() => EMPTY),
                    );
                }),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: ({ progress, generation }) => {
                    if (!this.isCurrent(courseId)) {
                        this.stopPolling();
                        return;
                    }
                    if (generation !== this.pollGeneration) {
                        return;
                    }
                    const wasRunning = this.isRunning();
                    this.applyProgress(progress);
                    if (!progress.running && !wasRunning && progress.overnightCoursesAhead !== undefined) {
                        return;
                    }
                    this.succeeded(this.reloadQuestions(courseId, this.refreshSize(this.questions().length), true))
                        .pipe(takeUntilDestroyed(this.destroyRef))
                        .subscribe((listLoaded) => {
                            if (this.isCurrent(courseId) && !followsBuilds(progress) && listLoaded && generation === this.pollGeneration) {
                                this.stopPolling();
                            }
                        });
                },
            });
    }

    /** Completes with whether the refresh succeeded. */
    private succeeded(refresh: Observable<unknown>): Observable<boolean> {
        return refresh.pipe(
            map(() => true),
            catchError(() => of(false)),
        );
    }

    private stopPolling(): void {
        this.pollingSubscription?.unsubscribe();
        this.pollingSubscription = undefined;
    }
}

/**
 * Whether the page follows the course's builds: while one is running, and while the course waits for its next turn in the running overnight
 * run, between whose turns no build is running.
 */
function followsBuilds(progress: PoolProgress): boolean {
    return progress.running || progress.overnightCoursesAhead !== undefined;
}

/**
 * Whether the pool changed since the loaded questions arrived: its size differs, or the refreshed questions are not the loaded ones at their
 * positions.
 */
function poolChanged(current: PoolQuestion[], refreshed: PoolQuestion[], knownTotal: number, total: number): boolean {
    return total !== knownTotal || refreshed.some((question, index) => question.id !== current[index]?.id);
}

/**
 * Keeps the end of the loaded list when a running build accepts questions within it: the refresh reloads only as many questions as were loaded,
 * so questions the build inserted push the last loaded ones beyond the refreshed range. Those stay at the end instead of vanishing, which would
 * shorten the page under the instructor's eyes and let the next scroll load them again. A question that is missing before the last refreshed
 * one is gone and stays gone.
 *
 * @param current   the loaded questions
 * @param refreshed the refreshed questions, in pool order
 * @returns the refreshed questions followed by the loaded ones that came after the last of them
 */
function withLoadedTail(current: PoolQuestion[], refreshed: PoolQuestion[]): PoolQuestion[] {
    const refreshedIds = new Set(refreshed.map((question) => question.id));
    let lastRefreshed = -1;
    current.forEach((question, index) => {
        if (refreshedIds.has(question.id)) {
            lastRefreshed = index;
        }
    });
    if (lastRefreshed < 0) {
        // none of the loaded questions is left, as after a change of all material: nothing to keep
        return refreshed;
    }
    return [...refreshed, ...current.slice(lastRefreshed + 1).filter((question) => !refreshedIds.has(question.id))];
}
