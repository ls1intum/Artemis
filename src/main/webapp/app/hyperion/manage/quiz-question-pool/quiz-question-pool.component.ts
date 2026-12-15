import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnDestroy, OnInit, computed, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCardComponent } from '@tumaet/ui-angular/card';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiEmptyStateActionsDirective, TumAetUiEmptyStateComponent } from '@tumaet/ui-angular/empty-state';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiPanelComponent } from '@tumaet/ui-angular/panel';
import { TumAetUiProgressBarComponent } from '@tumaet/ui-angular/progress-bar';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiToggleSwitchComponent } from '@tumaet/ui-angular/toggle-switch';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faCircleCheck } from '@fortawesome/free-solid-svg-icons/faCircleCheck';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { faGear } from '@fortawesome/free-solid-svg-icons/faGear';
import { faListCheck } from '@fortawesome/free-solid-svg-icons/faListCheck';
import { faPlay } from '@fortawesome/free-solid-svg-icons/faPlay';
import { faRotate } from '@fortawesome/free-solid-svg-icons/faRotate';
import { faStop } from '@fortawesome/free-solid-svg-icons/faStop';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { EMPTY, Observable, Subject, Subscription, forkJoin, interval, of } from 'rxjs';
import { catchError, defaultIfEmpty, exhaustMap, finalize, map, shareReplay, switchMap, takeUntil, tap, timeout } from 'rxjs/operators';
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
    PoolBuildTrigger,
    PoolCompetency,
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
    PoolSettingsFact,
} from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';

interface LectureUnitGroup {
    id: number;
    name: string;
    questions: PoolQuestion[];
}

interface CompetencyGroup {
    id: number;
    title: string;
    units: LectureUnitGroup[];
}

/** How many questions one request loads; the list grows by this many when its end scrolls into view or on "load more". */
const PAGE_SIZE = 20;
/** The most questions one refresh reloads while a build runs; the server caps requests at this size. */
const MAX_REFRESH_SIZE = 500;
/** How often progress and questions are reloaded while a build runs. */
const POLL_INTERVAL_MS = 3000;
/** How long a progress request may stay unanswered before the next poll tick replaces it. */
const POLL_TIMEOUT_MS = 10000;

const SETTINGS_KEY_PREFIX = 'artemisApp.hyperion.quizQuestionPool.settings.';

/**
 * The facts of the settings a build plans its questions with, in summary order; each is marked as changed when the reference settings
 * differ in it.
 */
function buildFactsOf(settings: PoolSettings, reference?: PoolSettings): PoolSettingsFact[] {
    const multipleChoice: PoolSettingsFact = settings.multipleChoiceEnabled
        ? {
              key: SETTINGS_KEY_PREFIX + (settings.multipleChoiceMinCorrectOptions === settings.multipleChoiceMaxCorrectOptions ? 'summaryMultipleOnFixed' : 'summaryMultipleOn'),
              values: {
                  count: settings.multipleChoiceQuestionsPerLectureUnit,
                  min: settings.multipleChoiceMinCorrectOptions,
                  max: settings.multipleChoiceMaxCorrectOptions,
              },
              changed:
                  !!reference &&
                  (!reference.multipleChoiceEnabled ||
                      reference.multipleChoiceQuestionsPerLectureUnit !== settings.multipleChoiceQuestionsPerLectureUnit ||
                      reference.multipleChoiceMinCorrectOptions !== settings.multipleChoiceMinCorrectOptions ||
                      reference.multipleChoiceMaxCorrectOptions !== settings.multipleChoiceMaxCorrectOptions),
          }
        : { key: SETTINGS_KEY_PREFIX + 'summaryMultipleOff', values: {}, changed: !!reference && reference.multipleChoiceEnabled };
    return [
        {
            key: SETTINGS_KEY_PREFIX + 'summarySingle',
            values: { count: settings.singleChoiceQuestionsPerLectureUnit },
            changed: !!reference && reference.singleChoiceQuestionsPerLectureUnit !== settings.singleChoiceQuestionsPerLectureUnit,
        },
        multipleChoice,
        {
            key: SETTINGS_KEY_PREFIX + 'summaryMix',
            values: { easy: settings.easyPercent, medium: settings.mediumPercent, hard: settings.hardPercent },
            changed:
                !!reference &&
                (reference.easyPercent !== settings.easyPercent || reference.mediumPercent !== settings.mediumPercent || reference.hardPercent !== settings.hardPercent),
        },
    ];
}

/**
 * The per-course page of Hyperion's quiz question pool: progress and build trigger, the course's pool settings, and the pool's
 * questions grouped by competency and lecture unit with the filter's verdicts and the review decision on each.
 */
@Component({
    selector: 'jhi-quiz-question-pool',
    templateUrl: './quiz-question-pool.component.html',
    imports: [
        FormsModule,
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
        TumAetUiSelectComponent,
        TumAetUiTagComponent,
        TumAetUiToggleSwitchComponent,
        TumAetUiTooltipDirective,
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
    readonly faCircleCheck = faCircleCheck;
    readonly faCircleInfo = faCircleInfo;
    readonly faStop = faStop;
    readonly faBan = faBan;
    readonly faTriangleExclamation = faTriangleExclamation;

    readonly courseId = signal<number | undefined>(undefined);
    readonly course = signal<Course | undefined>(undefined);
    readonly progress = signal<PoolProgress | undefined>(undefined);
    /** The pool a build would plan with the stored settings; reloaded when the settings, the pool or the build state change. */
    readonly plan = signal<PoolPlan | undefined>(undefined);
    readonly setupDetailsFailed = signal(false);
    readonly questions = signal<PoolQuestion[]>([]);
    /** How many questions match the current competency filter across all pages. */
    readonly totalQuestionCount = signal(0);
    /** Flagged questions, undecided ones first, shown as a queue above the grouped list while no competency is selected. */
    readonly needsReviewQuestions = signal<PoolQuestion[]>([]);
    readonly needsReviewTotal = signal(0);
    /** How many flagged questions across the whole queue await a decision, as the server counted them and adjusted by later decisions. */
    readonly pendingInQueue = signal(0);
    /** Whether the queue is folded away; it folds on its own once every flagged question has a decision. */
    readonly queueCollapsed = signal(false);
    /** The lecture units the pool generates from; the panel listing them starts folded. */
    readonly lectureUnits = signal<PoolLectureUnit[]>([]);
    readonly lectureUnitCount = computed(() => new Set(this.lectureUnits().map((unit) => unit.lectureUnitId)).size);
    readonly setupSourceUnitCount = computed(() => (this.lectureUnitCount() ? this.lectureUnitCount() - this.excludedUnitCount() : undefined));
    readonly unitsCollapsed = signal(true);
    readonly busyLectureUnitIds = signal<ReadonlySet<number>>(new Set());
    readonly competencyOptions = signal<PoolCompetency[]>([]);
    readonly isLoadingMore = signal(false);
    readonly isLoadingMoreNeedsReview = signal(false);
    readonly isDeleting = signal(false);
    /** Error text for the bulk-delete dialog; an empty value closes it. */
    private readonly deleteError = new Subject<string>();
    readonly settings = signal<PoolSettings | undefined>(undefined);
    private readonly courseChanged = new Subject<void>();
    private readonly overnightSwitch = viewChild<TumAetUiToggleSwitchComponent>('overnightSwitch');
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
    readonly selectedCompetencyId = signal<number | undefined>(undefined);
    readonly isLoading = signal(false);
    readonly isStartingBuild = signal(false);
    /** Whether the running build was asked to stop and has not reported its end yet. */
    readonly isCancelling = signal(false);
    readonly isSavingSettings = signal(false);
    readonly busyQuestionIds = signal<ReadonlySet<number>>(new Set());

    /** A later refresh or a completed settings update supersedes an unfinished read. */
    private settingsRead?: Subscription;
    private planRead?: Subscription;
    private progressRead?: Subscription;
    private pollingSubscription?: Subscription;

    /** The pending draw for a new quiz; closing the create-quiz dialog or changing the course cancels it. */
    private createQuizSubscription?: Subscription;

    /** Advances whenever polling is requested; a final refresh stops polling only while no later request has been made. */
    private pollGeneration = 0;

    /** Orders question-list requests against stored review decisions. */
    private requestSequence = 0;

    /** The sequence number at which a question's review decision was last stored, by question id. */
    private readonly reviewSequences = new Map<number, number>();

    /** The sequence number of the question-list request whose response the list shows. */
    private appliedQuestionsAt = 0;

    /** The sequence number of the review-queue request whose response the queue shows. */
    private appliedQueueAt = 0;

    /** Whether a decision was made after the queue was last loaded, so polling must not stop before a newer queue response is applied. */
    private queueOutdated = false;

    /** Whether every flagged question had a decision at the last queue response; the queue folds and unfolds only when this changes. */
    private queueFullyReviewed = false;

    readonly isInstructor = computed(() => !!this.course()?.isAtLeastInstructor);
    readonly canReview = computed(() => !!this.course()?.isAtLeastEditor);
    readonly canDelete = computed(() => !!this.course()?.isAtLeastInstructor);
    readonly isRunning = computed(() => !!this.progress()?.running);
    /** A previously built pool can be empty again after deleting questions or cancelling a build. */
    readonly needsSetup = computed(() => {
        const progress = this.progress();
        return progress?.total === 0 && !progress.running && !progress.lastBuild;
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
    /** Questions the next build would add, shown while no build runs. */
    readonly missingInNextBuild = computed(() => (this.isRunning() ? 0 : (this.plan()?.missing ?? 0)));
    readonly progressPercent = computed(() => {
        const progress = this.progress();
        const planned = this.plannedCount();
        if (!progress || planned === 0) {
            return 0;
        }
        return Math.round(((progress.judged + progress.failed) / planned) * 100);
    });
    /** The settings the running build was planned with, while a build runs and they differ from the stored settings in what a build uses. */
    readonly runningBuildSettings = computed(() => {
        const build = this.progress()?.buildSettings;
        const stored = this.settings();
        return build && stored && this.isRunning() && buildFactsOf(stored, build).some((fact) => fact.changed) ? build : undefined;
    });
    readonly runningBuildFacts = computed<PoolSettingsFact[]>(() => {
        const build = this.runningBuildSettings();
        if (!build) {
            return [];
        }
        return [{ key: SETTINGS_KEY_PREFIX + 'summaryPlanned', values: { count: this.progress()?.total ?? 0 }, changed: false }, ...buildFactsOf(build)];
    });
    /** The stored settings as the summary lists them, with the facts the running build differs in marked as changed. */
    readonly settingsFacts = computed<PoolSettingsFact[]>(() => {
        const stored = this.settings();
        if (!stored) {
            return [];
        }
        const facts = buildFactsOf(stored, this.runningBuildSettings());
        if (this.runningBuildSettings() && this.plan()) {
            const count = this.nextBuildCount();
            const planned = { key: SETTINGS_KEY_PREFIX + 'summaryPlanned', values: { count }, changed: count !== this.progress()?.total };
            return [planned, ...facts];
        }
        return facts;
    });
    readonly remainingQuestions = computed(() => Math.max(0, this.totalQuestionCount() - this.questions().length));
    readonly lastBuild = computed(() => this.progress()?.lastBuild);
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
    readonly changedUnitCount = computed(
        () =>
            new Set(
                this.lectureUnits()
                    .filter((unit) => unit.materialChanged)
                    .map((unit) => unit.lectureUnitId),
            ).size,
    );
    readonly remainingNeedsReview = computed(() => Math.max(0, this.needsReviewTotal() - this.needsReviewQuestions().length));
    readonly showNeedsReviewQueue = computed(() => this.selectedCompetencyId() === undefined && this.needsReviewQuestions().length > 0);
    /** Whether every flagged question of the whole queue, loaded or not, has a decision. */
    readonly allFlaggedReviewed = computed(() => this.needsReviewTotal() > 0 && this.pendingInQueue() === 0);
    readonly groups = computed<CompetencyGroup[]>(() => {
        const groups = new Map<number, CompetencyGroup>();
        for (const question of this.questions()) {
            let group = groups.get(question.competencyId);
            if (!group) {
                group = { id: question.competencyId, title: question.competencyTitle, units: [] };
                groups.set(question.competencyId, group);
            }
            let unit = group.units.find((candidate) => candidate.id === question.lectureUnitId);
            if (!unit) {
                unit = { id: question.lectureUnitId, name: question.lectureUnitName, questions: [] };
                group.units.push(unit);
            }
            unit.questions.push(question);
        }
        return [...groups.values()];
    });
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
        this.needsReviewQuestions.set([]);
        this.needsReviewTotal.set(0);
        this.pendingInQueue.set(0);
        this.queueCollapsed.set(false);
        this.queueFullyReviewed = false;
        this.lectureUnits.set([]);
        this.unitsCollapsed.set(true);
        this.busyLectureUnitIds.set(new Set());
        this.competencyOptions.set([]);
        this.settings.set(undefined);
        this.settingsDialogVisible.set(false);
        this.cancelDraw();
        this.createQuizDialogVisible.set(false);
        this.selectionCandidates.set([]);
        this.selectedCompetencyId.set(undefined);
        this.busyQuestionIds.set(new Set());
        this.isCancelling.set(false);
        this.reviewSequences.clear();
        this.appliedQuestionsAt = 0;
        this.appliedQueueAt = 0;
        this.queueOutdated = false;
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
     * review decision was stored after the request started keep their newer state until a later response carries it.
     */
    private applyQuestions(page: PoolQuestionPage, requestedAt: number): void {
        if (requestedAt < this.appliedQuestionsAt) {
            return;
        }
        this.appliedQuestionsAt = requestedAt;
        this.questions.update((current) => this.keepNewerDecisions(current, page.items, requestedAt));
        this.totalQuestionCount.set(page.totalCount);
        this.competencyOptions.set(page.competencies);
        const selected = this.selectedCompetencyId();
        const courseId = this.courseId();
        if (selected !== undefined && courseId && !page.competencies.some((competency) => competency.id === selected)) {
            this.selectedCompetencyId.set(undefined);
            this.loadPool(courseId);
        }
    }

    /** Takes the server's questions, except those whose review decision was stored after the request started. */
    private keepNewerDecisions(current: PoolQuestion[], incoming: PoolQuestion[], requestedAt: number): PoolQuestion[] {
        const byId = new Map(current.map((question) => [question.id, question]));
        return incoming.map((question) => ((this.reviewSequences.get(question.id) ?? 0) > requestedAt ? (byId.get(question.id) ?? question) : question));
    }

    /** The size that reloads every question shown so far in one request. */
    private refreshSize(loaded: number): number {
        return Math.min(MAX_REFRESH_SIZE, Math.max(PAGE_SIZE, Math.ceil(loaded / PAGE_SIZE) * PAGE_SIZE));
    }

    /**
     * Reloads the first {@code size} questions of the current competency filter and replaces the list with them.
     *
     * @returns completes after the list was replaced; a failed request completes without a value
     */
    private reloadQuestions(courseId: number, size: number): Observable<unknown> {
        const requestedAt = ++this.requestSequence;
        return this.poolService.getQuestions(courseId, { competencyId: this.selectedCompetencyId(), page: 0, size }).pipe(
            tap((page) => {
                if (this.isCurrent(courseId)) {
                    this.applyQuestions(page, requestedAt);
                }
            }),
        );
    }

    /**
     * Reloads the first {@code size} flagged questions, undecided ones first, or clears the queue while a competency is selected.
     * The queue folds when none of them awaits a decision.
     */
    private reloadNeedsReview(courseId: number, size: number): Observable<unknown> {
        if (this.selectedCompetencyId() !== undefined) {
            this.needsReviewQuestions.set([]);
            this.needsReviewTotal.set(0);
            this.pendingInQueue.set(0);
            this.queueOutdated = false;
            return EMPTY;
        }
        const requestedAt = ++this.requestSequence;
        return this.poolService.getQuestions(courseId, { flagged: true, page: 0, size }).pipe(
            tap((page) => {
                if (!this.isCurrent(courseId) || requestedAt < this.appliedQueueAt) {
                    return;
                }
                this.appliedQueueAt = requestedAt;
                this.queueOutdated = false;
                this.needsReviewQuestions.update((current) => this.keepNewerDecisions(current, page.items, requestedAt));
                this.needsReviewTotal.set(page.totalCount);
                this.pendingInQueue.set(this.pendingOf(page));
                this.foldQueueWhenReviewChanges();
            }),
        );
    }

    /**
     * Folds the queue when its last flagged question gets a decision and unfolds it when undecided ones arrive again. A fold or unfold by
     * the user holds until that changes, so refreshes during a build keep it.
     */
    private foldQueueWhenReviewChanges(): void {
        const allReviewed = this.allFlaggedReviewed();
        if (allReviewed !== this.queueFullyReviewed) {
            this.queueFullyReviewed = allReviewed;
            this.queueCollapsed.set(allReviewed);
        }
    }

    /** The pending count of a queue response, which was requested after the last decision or deletion on the page. */
    private pendingOf(page: PoolQuestionPage): number {
        return Math.max(0, page.pendingCount ?? page.items.filter((question) => question.reviewState === 'PENDING').length);
    }

    /** Changes the pending count by a decision or deletion made on the page until the next queue response replaces it. */
    private changePending(change: number): void {
        this.pendingInQueue.update((pending) => Math.max(0, pending + change));
    }

    /**
     * Discards every queue response requested before a decision, which may or may not include it, and reloads the queue with the loaded
     * range and a page that was being loaded.
     */
    private replaceQueueAfterDecision(courseId: number): void {
        this.appliedQueueAt = this.requestSequence;
        this.queueOutdated = true;
        const loaded = this.needsReviewQuestions().length + (this.isLoadingMoreNeedsReview() ? PAGE_SIZE : 0);
        this.reloadNeedsReview(courseId, this.refreshSize(loaded))
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({ error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.errors.loadFailed') });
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
            .getQuestions(courseId, { competencyId: this.selectedCompetencyId(), page, size: PAGE_SIZE })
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

    /**
     * Loads 20 more questions of the review queue. Decisions move questions behind the undecided ones in the server's order, so the
     * queue reloads its whole range including the next 20 instead of asking for the page after the loaded ones. Past the largest range
     * one request may load, it reloads that range while decided questions in it hide unseen undecided ones, which the server orders first,
     * and otherwise appends the questions not loaded yet, skipping pages the queue already holds.
     */
    loadMoreNeedsReview(): void {
        const courseId = this.courseId();
        if (!courseId || this.isLoadingMoreNeedsReview() || this.remainingNeedsReview() === 0) {
            return;
        }
        this.isLoadingMoreNeedsReview.set(true);
        const loaded = this.needsReviewQuestions().length;
        let more: Observable<unknown>;
        if (loaded + PAGE_SIZE <= MAX_REFRESH_SIZE) {
            more = this.reloadNeedsReview(courseId, loaded + PAGE_SIZE);
        } else if (this.decidedQuestionsHideUndecidedOnes()) {
            more = this.reloadNeedsReview(courseId, MAX_REFRESH_SIZE);
        } else {
            more = this.appendNeedsReviewPage(courseId, Math.floor(loaded / PAGE_SIZE));
        }
        more.pipe(
            finalize(() => this.isLoadingMoreNeedsReview.set(false)),
            takeUntilDestroyed(this.destroyRef),
        ).subscribe({ error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.errors.loadFailed') });
    }

    /**
     * Appends the questions of the review queue from the given page on that are not loaded yet. Pages whose questions are all loaded
     * already, which decisions can cause by reordering the queue, are skipped until a page brings new ones or the queue ends.
     */
    /** Whether decided questions occupy the loaded range while undecided questions the server orders before them are not loaded. */
    private decidedQuestionsHideUndecidedOnes(): boolean {
        const loadedPending = this.needsReviewQuestions().filter((question) => question.reviewState === 'PENDING').length;
        return loadedPending < this.needsReviewQuestions().length && this.pendingInQueue() > loadedPending;
    }

    private appendNeedsReviewPage(courseId: number, page: number, requestedAt = ++this.requestSequence): Observable<unknown> {
        return this.poolService.getQuestions(courseId, { flagged: true, page, size: PAGE_SIZE }).pipe(
            switchMap((result) => {
                if (!this.isCurrent(courseId) || requestedAt <= this.appliedQueueAt) {
                    return EMPTY;
                }
                const known = new Set(this.needsReviewQuestions().map((question) => question.id));
                const unseen = result.items.filter((question) => !known.has(question.id));
                if (unseen.length === 0 && (page + 1) * PAGE_SIZE < result.totalCount) {
                    return this.appendNeedsReviewPage(courseId, page + 1, requestedAt);
                }
                this.needsReviewQuestions.update((current) => [...current, ...unseen]);
                this.needsReviewTotal.set(result.totalCount);
                this.pendingInQueue.set(this.pendingOf(result));
                return of(result);
            }),
        );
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
     * Reloads progress and questions, and keeps polling while a build is running.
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
            .subscribe({ error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.errors.loadFailed') });
        this.reloadNeedsReview(courseId, PAGE_SIZE)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({ error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.errors.loadFailed') });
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
                    if (progress.running) {
                        this.startPolling(courseId);
                    }
                },
                error: () => this.setupDetailsLoadFailed(),
            });
    }

    /** Takes a progress response; a build that has stopped ends the cancelling state and brings the plan up to date. */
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

    private loadLectureUnits(courseId: number): void {
        this.poolService
            .getLectureUnits(courseId)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (units) => {
                    if (this.isCurrent(courseId)) {
                        this.lectureUnits.set(units);
                    }
                },
                error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.errors.loadFailed'),
            });
    }

    /** The label key of a build's trigger. */
    triggerLabelKey(trigger: PoolBuildTrigger): string {
        return 'artemisApp.hyperion.quizQuestionPool.progress.trigger.' + trigger;
    }

    /**
     * Excludes a lecture unit from generation after a confirmation, since its unreviewed questions are deleted, or includes it again at
     * once.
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

    /** Start the first build with the saved generation settings and opt the course into both practice and overnight updates. */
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
     * Folds or unfolds the review queue when a click lands anywhere in its header row. The panel's own toggle button handles its
     * clicks itself and stays the control for keyboard users.
     */
    toggleQueueFromHeader(event: MouseEvent): void {
        if (this.isHeaderClick(event)) {
            this.queueCollapsed.update((collapsed) => !collapsed);
        }
    }

    /** Folds or unfolds the lecture units panel when a click lands anywhere in its header row. */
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

    /** Enabling practice opens the student tab immediately. Disabling also interrupts access to active attempts. */
    toggleStudentPractice(): void {
        const courseId = this.courseId();
        const settings = this.settings();
        if (!courseId || !settings || !this.isInstructor() || this.isSavingSettings()) {
            return;
        }
        if (!settings.studentPracticeEnabled) {
            this.storeCourseOption(courseId, 'studentPracticeEnabled', true);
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
            accept: () => this.storeCourseOption(courseId, 'studentPracticeEnabled', false),
        });
    }

    /** Updates only the overnight schedule, including while a manual build is running. */
    setOvernightGeneration(enabled: boolean): void {
        const courseId = this.courseId();
        if (courseId) {
            this.storeCourseOption(courseId, 'poolGenerationEnabled', enabled);
        }
    }

    private storeCourseOption(courseId: number, option: 'studentPracticeEnabled' | 'poolGenerationEnabled', enabled: boolean): void {
        if (!this.isCurrent(courseId)) {
            this.alertService.warning('artemisApp.hyperion.quizQuestionPool.courseChanged');
            return;
        }
        const settings = this.settings();
        if (!this.isInstructor() || !settings || this.isSavingSettings() || settings[option] === enabled) {
            return;
        }
        this.isSavingSettings.set(true);
        const update =
            option === 'studentPracticeEnabled' ? this.poolService.updateStudentPracticeAccess(courseId, enabled) : this.poolService.updateOvernightGeneration(courseId, enabled);
        update
            .pipe(
                takeUntil(this.courseChanged),
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.isSavingSettings.set(false)),
            )
            .subscribe({
                next: () => {
                    this.settingsRead?.unsubscribe();
                    this.settings.set(cloneWith(this.settings() ?? settings, { [option]: enabled }));
                },
                error: () => {
                    // The native switch already moved even if its binding still holds the saved value.
                    if (option === 'poolGenerationEnabled') {
                        this.overnightSwitch()?.writeValue(this.settings()?.poolGenerationEnabled ?? settings.poolGenerationEnabled);
                    }
                    this.alertService.error('artemisApp.hyperion.quizQuestionPool.settings.saveFailed');
                },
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

    /** Shows the questions of one competency, or of all; the old list is dropped at once, so nothing is appended to it while the new one loads. */
    selectCompetency(competencyId: number | undefined): void {
        this.selectedCompetencyId.set(competencyId);
        this.appliedQuestionsAt = ++this.requestSequence;
        this.questions.set([]);
        this.totalQuestionCount.set(0);
        const courseId = this.courseId();
        if (courseId) {
            this.loadPool(courseId);
        }
    }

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
                        this.reviewSequences.set(updated.id, ++this.requestSequence);
                        const previous = this.needsReviewQuestions().find((question) => question.id === updated.id);
                        if (previous && previous.reviewState !== updated.reviewState) {
                            this.changePending((updated.reviewState === 'PENDING' ? 1 : 0) - (previous.reviewState === 'PENDING' ? 1 : 0));
                            this.replaceQueueAfterDecision(courseId);
                        } else if (!previous && updated.flagged) {
                            this.reloadNeedsReview(courseId, this.refreshSize(this.needsReviewQuestions().length))
                                .pipe(takeUntilDestroyed(this.destroyRef))
                                .subscribe({ error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.errors.loadFailed') });
                        }
                        this.questions.update((questions) => questions.map((question) => (question.id === updated.id ? updated : question)));
                        this.needsReviewQuestions.update((queue) => queue.map((question) => (question.id === updated.id ? updated : question)));
                        this.foldQueueWhenReviewChanges();
                    }
                },
                error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.list.reviewFailed'),
            });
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
                    const deletedAt = ++this.requestSequence;
                    this.appliedQuestionsAt = deletedAt;
                    this.appliedQueueAt = deletedAt;
                    if (this.questions().some((question) => question.id === questionId)) {
                        this.questions.update((questions) => questions.filter((question) => question.id !== questionId));
                        this.totalQuestionCount.update((total) => Math.max(0, total - 1));
                    }
                    const queued = this.needsReviewQuestions().find((question) => question.id === questionId);
                    if (queued) {
                        this.needsReviewQuestions.update((queue) => queue.filter((question) => question.id !== questionId));
                        this.needsReviewTotal.update((total) => Math.max(0, total - 1));
                        if (queued.reviewState === 'PENDING') {
                            this.changePending(-1);
                        }
                        this.foldQueueWhenReviewChanges();
                        if (this.needsReviewQuestions().length === 0 && this.needsReviewTotal() > 0) {
                            this.reloadNeedsReview(courseId, PAGE_SIZE)
                                .pipe(takeUntilDestroyed(this.destroyRef))
                                .subscribe({ error: () => this.alertService.error('artemisApp.hyperion.quizQuestionPool.errors.loadFailed') });
                        }
                    }
                    this.alertService.success('artemisApp.hyperion.quizQuestionPool.list.deleted');
                    this.loadProgress(courseId);
                    this.loadPlan(courseId);
                },
                error: (error: HttpErrorResponse) => this.alertService.error(this.deleteErrorKey(error, 'artemisApp.hyperion.quizQuestionPool.list.deleteFailed')),
            });
    }

    /**
     * Opens the delete dialog for every question of one competency, or of the whole pool, and requires the course title. The deletion
     * applies to the course shown when the dialog opened and is refused if another course is shown when it is confirmed.
     *
     * @param competencyId the competency to clear, or undefined for the whole pool
     */
    confirmDeleteQuestions(competencyId?: number): void {
        const course = this.course();
        const courseId = this.courseId();
        if (!course || !courseId) {
            return;
        }
        const competency = competencyId === undefined ? undefined : this.competencyOptions().find((option) => option.id === competencyId);
        this.deleteDialogService.openDeleteDialog({
            entityTitle: course.title ?? '',
            deleteQuestion: competency ? 'artemisApp.hyperion.quizQuestionPool.deleteDialog.questionCompetency' : 'artemisApp.hyperion.quizQuestionPool.deleteDialog.questionAll',
            deleteConfirmationText: 'artemisApp.hyperion.quizQuestionPool.deleteDialog.typeCourseTitle',
            translateValues: competency ? { competency: competency.title } : { count: this.progress()?.total ?? 0 },
            actionType: ActionType.Delete,
            buttonType: ButtonType.ERROR,
            requireConfirmationOnlyForAdditionalChecks: false,
            dialogError: this.deleteError.asObservable(),
            delete: () => this.deleteQuestions(courseId, competencyId),
        });
    }

    private deleteQuestions(courseId: number, competencyId?: number): void {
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
            .deleteQuestions(courseId, competencyId)
            .pipe(
                finalize(() => this.isDeleting.set(false)),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: (deleted) => {
                    this.deleteError.next('');
                    if (this.isCurrent(courseId)) {
                        this.alertService.success('artemisApp.hyperion.quizQuestionPool.deleteDialog.deleted', { count: deleted });
                        if (competencyId === undefined || competencyId === this.selectedCompetencyId()) {
                            this.selectedCompetencyId.set(undefined);
                        }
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
     * Polls progress and questions until a progress response reports no running build and both the question list and the review queue
     * requested on it have arrived; a failed request leaves polling on, so the next tick asks again. A request to poll made while those
     * or the progress request are pending, such as a new build, keeps polling on, and a progress response requested before it is ignored.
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
                    this.applyProgress(progress);
                    forkJoin([
                        this.succeeded(this.reloadNeedsReview(courseId, this.refreshSize(this.needsReviewQuestions().length))),
                        this.succeeded(this.reloadQuestions(courseId, this.refreshSize(this.questions().length))),
                    ])
                        .pipe(takeUntilDestroyed(this.destroyRef))
                        .subscribe(([queueLoaded, listLoaded]) => {
                            if (this.isCurrent(courseId) && !progress.running && queueLoaded && listLoaded && !this.queueOutdated && generation === this.pollGeneration) {
                                this.stopPolling();
                            }
                        });
                },
            });
    }

    /** Completes with whether the refresh succeeded; a refresh that has nothing to load counts as succeeded. */
    private succeeded(refresh: Observable<unknown>): Observable<boolean> {
        return refresh.pipe(
            map(() => true),
            defaultIfEmpty(true),
            catchError(() => of(false)),
        );
    }

    private stopPolling(): void {
        this.pollingSubscription?.unsubscribe();
        this.pollingSubscription = undefined;
    }
}
