import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, Injector, OnDestroy, OnInit, afterNextRender, computed, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCardComponent } from '@tumaet/ui-angular/card';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiEmptyStateActionsDirective, TumAetUiEmptyStateComponent } from '@tumaet/ui-angular/empty-state';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiMultiSelectComponent } from '@tumaet/ui-angular/multi-select';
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
import { faWandMagicSparkles } from '@fortawesome/free-solid-svg-icons/faWandMagicSparkles';
import { EMPTY, Observable, Subject, Subscription, from, interval, of } from 'rxjs';
import { catchError, concatMap, exhaustMap, finalize, map, shareReplay, switchMap, takeUntil, tap, timeout } from 'rxjs/operators';
import { HttpErrorResponse } from '@angular/common/http';
import { TranslateService } from '@ngx-translate/core';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { getCurrentLocaleSignal } from 'app/foundation/util/global.utils';
import { AlertService } from 'app/foundation/service/alert.service';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MODULE_FEATURE_ATLAS, MODULE_FEATURE_ATLASLLM } from 'app/app.constants';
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
    PoolAtlasLinkResult,
    PoolAtlasLinking,
    PoolCompetency,
    PoolLectureUnit,
    PoolLectureUnitGroup,
    PoolLectureUnitOption,
    PoolPlan,
    PoolProgress,
    PoolQuestion,
    PoolQuestionPage,
    PoolReviewRequest,
    PoolReviewedRequest,
    PoolSelectionCandidate,
    PoolSelectionRequest,
    PoolSettings,
    PoolSettingsUpdate,
    PoolSetupGap,
    PoolSetupMaterial,
} from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';
import { CompetencyOrchestrationStatus } from 'app/openapi/model/competency-orchestration-status';

/** What the delete button deletes: every question of the course, or the questions of some competencies, of some lecture units or of both. */
interface DeleteScope {
    kind: 'all' | 'units' | 'competencies' | 'competenciesInUnits';
    competencyIds: number[];
    lectureUnitIds: number[];
}

interface LectureUnitGroup {
    id: number;
    name: string;
    questions: PoolQuestion[];
}

/** How many questions one request loads; the list grows by this many when its end scrolls into view or on "load more". */
const PAGE_SIZE = 20;
/** The most names the delete button's tooltip and confirmation list before they give the number instead. */
const MAX_LISTED_NAMES = 3;
/** The most questions one refresh reloads while a build runs; the server caps requests at this size. */
const MAX_REFRESH_SIZE = 500;
/** How often progress and questions are reloaded while a build runs. */
const POLL_INTERVAL_MS = 3000;
/** How long a progress request may stay unanswered before the next poll tick replaces it. */
const POLL_TIMEOUT_MS = 10000;

/**
 * The per-course page of Hyperion's quiz question pool: progress and build trigger, the course's pool settings, and the pool's
 * questions grouped by lecture unit: those the filter accepted, which are used unless they are excluded and, in a course that gives students
 * only reviewed questions, once they are marked as reviewed.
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
        TumAetUiMultiSelectComponent,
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
    private readonly injector = inject(Injector);
    private readonly profileService = inject(ProfileService);
    private readonly featureToggleService = inject(FeatureToggleService);
    /** The language of the texts the page composes itself, so that they follow a language switch. */
    private readonly currentLocale = getCurrentLocaleSignal(this.translateService);

    readonly faPlay = faPlay;
    readonly faRotate = faRotate;
    readonly faListCheck = faListCheck;
    readonly faGear = faGear;
    readonly faTrash = faTrash;
    readonly faCircleInfo = faCircleInfo;
    readonly faStop = faStop;
    readonly faBan = faBan;
    readonly faTriangleExclamation = faTriangleExclamation;
    readonly faWandMagicSparkles = faWandMagicSparkles;
    protected readonly faAnglesDown = faAnglesDown;
    protected readonly faAnglesUp = faAnglesUp;

    readonly courseId = signal<number | undefined>(undefined);
    readonly course = signal<Course | undefined>(undefined);
    readonly progress = signal<PoolProgress | undefined>(undefined);
    /** The pool a build would plan with the stored settings; reloaded when the settings, the pool or the build state change. */
    readonly plan = signal<PoolPlan | undefined>(undefined);
    readonly setupDetailsFailed = signal(false);
    /** What the setup finds in the course, loaded while the course needs setup, so that the setup card can say why nothing can be generated. */
    readonly setupMaterial = signal<PoolSetupMaterial | undefined>(undefined);
    /**
     * Why the setup finds nothing to generate from, as far as the material tells: no lecture unit with material, no competency, or units with
     * material that no competency links; undefined while the material is not loaded or every unit with material is linked.
     */
    readonly setupGap = computed<PoolSetupGap | undefined>(() => {
        const material = this.setupMaterial();
        if (!material) {
            return undefined;
        }
        if (material.unitsWithMaterial === 0) {
            return 'noMaterial';
        }
        if (material.competencyCount === 0) {
            return 'noCompetencies';
        }
        return material.unlinkedUnits.length > 0 ? 'unlinkedUnits' : undefined;
    });
    /**
     * Whether Atlas can link lecture units to competencies here, under the conditions of its own orchestration trigger: the Atlas and AtlasLLM
     * module features and the AtlasAgent feature toggle.
     */
    private readonly atlasAgentActive = toSignal(this.featureToggleService.getFeatureToggleActive(FeatureToggle.AtlasAgent), { initialValue: false });
    readonly atlasAvailable = computed(
        () => this.atlasAgentActive() && this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATLAS) && this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATLASLLM),
    );
    /** The unlinked units Atlas can link: it reads the content of a text unit and the description of a unit with slides, not its PDF. */
    readonly atlasLinkableUnits = computed(() => (this.atlasAvailable() ? (this.setupMaterial()?.unlinkedUnits ?? []).filter((unit) => unit.atlasReadable) : []));
    /** How many unlinked units Atlas cannot link because it cannot read them, shown while Atlas is offered for the others. */
    readonly atlasUnreadableUnitCount = computed(() =>
        this.atlasLinkableUnits().length ? (this.setupMaterial()?.unlinkedUnits.length ?? 0) - this.atlasLinkableUnits().length : 0,
    );
    /** The progress of linking the unlinked units with Atlas, one after another; undefined while no run lasts. */
    readonly atlasLinking = signal<PoolAtlasLinking | undefined>(undefined);
    /** The outcome of the last series of Atlas runs, shown until the page loads another course. */
    readonly atlasLinkResult = signal<PoolAtlasLinkResult | undefined>(undefined);
    private setupMaterialRead?: Subscription;
    readonly questions = signal<PoolQuestion[]>([]);
    /** How many questions match the current competency and lecture unit filters across all pages. */
    readonly totalQuestionCount = signal(0);
    /** The lecture units the pool generates from; the panel listing them starts folded. */
    readonly lectureUnits = signal<PoolLectureUnit[]>([]);
    readonly lectureUnitCount = computed(() => new Set(this.lectureUnits().map((unit) => unit.lectureUnitId)).size);
    readonly setupSourceUnitCount = computed(() => (this.lectureUnitCount() ? this.lectureUnitCount() - this.excludedUnitCount() : undefined));
    readonly unitsCollapsed = signal(true);
    readonly busyLectureUnitIds = signal<ReadonlySet<number>>(new Set());
    readonly competencyOptions = signal<PoolCompetency[]>([]);
    readonly isLoadingMore = signal(false);
    /**
     * The request sequence at which the filters last changed while the list of the new filters has not arrived yet. The old list stays shown,
     * dimmed, until then, so that the page does not collapse and jump to the top; no further page is loaded onto it meanwhile.
     */
    readonly pendingFilterChange = signal<number | undefined>(undefined);
    /** Whether the list of the current filters could not be loaded, so that its count is unknown and nothing is offered for deletion. */
    readonly questionCountUnknown = signal(false);
    private readonly listToolbar = viewChild<ElementRef<HTMLElement>>('listToolbar');
    readonly isDeleting = signal(false);
    /** Error text for the bulk-delete dialog; an empty value closes it. */
    private readonly deleteError = new Subject<string>();
    readonly settings = signal<PoolSettings | undefined>(undefined);
    /**
     * Whether practice waits for the first complete pool, which a build then opens. While the course gives students only reviewed questions, no
     * build opens practice, so a stored request does not wait for anything until the course uses every question again.
     */
    readonly practiceWaitsForPool = computed(() => {
        const settings = this.settings();
        return !!settings && settings.openStudentPracticeWhenComplete && !settings.studentPracticeEnabled && !settings.onlyReviewedQuestions;
    });
    /** Whether the practice switch shows practice on: while it is open, and while it waits for the first complete pool. */
    readonly practiceShownOn = computed(() => !!this.settings()?.studentPracticeEnabled || this.practiceWaitsForPool());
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
    /** The competencies the list is filtered by; a question matches when it assesses any of them, and none means every competency. */
    readonly selectedCompetencyIds = signal<number[]>([]);
    /** The lecture units the filter offers: every unit that has questions in the pool, once, in the order of the lecture units panel. */
    readonly lectureUnitOptions = computed<PoolLectureUnitOption[]>(() => {
        const options = new Map<number, PoolLectureUnitOption>();
        for (const unit of this.lectureUnits()) {
            if (unit.questionCount > 0 && !options.has(unit.lectureUnitId)) {
                const title = unit.lectureTitle ? `${unit.lectureUnitName} (${unit.lectureTitle})` : unit.lectureUnitName;
                options.set(unit.lectureUnitId, { id: unit.lectureUnitId, title });
            }
        }
        return [...options.values()];
    });
    /** The lecture units the list is filtered by; a question matches when it belongs to any of them, and none means every lecture unit. */
    readonly selectedLectureUnitIds = signal<number[]>([]);
    /** Whether the competency filter is shown: while it offers a choice, and while it holds a selection, which the instructor must be able to clear. */
    readonly showCompetencyFilter = computed(() => this.competencyOptions().length > 1 || this.selectedCompetencyIds().length > 0);
    /** Whether the lecture unit filter is shown: while it offers a choice, and while it holds a selection, which the instructor must be able to clear. */
    readonly showLectureUnitFilter = computed(() => this.lectureUnitOptions().length > 1 || this.selectedLectureUnitIds().length > 0);
    /**
     * The competencies the competency filter lists: with lecture units selected, those linked to any of them, and always the selected ones;
     * without, every competency.
     */
    readonly shownCompetencyOptions = computed<PoolCompetency[]>(() => {
        const unitIds = new Set(this.selectedLectureUnitIds());
        if (!unitIds.size) {
            return this.competencyOptions();
        }
        const shown = new Set(this.selectedCompetencyIds());
        for (const unit of this.lectureUnits()) {
            if (unitIds.has(unit.lectureUnitId)) {
                shown.add(unit.competencyId);
            }
        }
        return this.competencyOptions().filter((option) => shown.has(option.id));
    });
    /**
     * The lecture units the lecture unit filter lists: with competencies selected, those linked to any of them, and always the selected ones;
     * without, every lecture unit with questions.
     */
    readonly shownLectureUnitOptions = computed<PoolLectureUnitOption[]>(() => {
        const competencyIds = new Set(this.selectedCompetencyIds());
        if (!competencyIds.size) {
            return this.lectureUnitOptions();
        }
        const shown = new Set(this.selectedLectureUnitIds());
        for (const unit of this.lectureUnits()) {
            if (competencyIds.has(unit.competencyId)) {
                shown.add(unit.lectureUnitId);
            }
        }
        return this.lectureUnitOptions().filter((option) => shown.has(option.id));
    });
    /** Whether the list is filtered by a competency or a lecture unit. */
    readonly isFiltered = computed(() => this.selectedCompetencyIds().length > 0 || this.selectedLectureUnitIds().length > 0);
    /**
     * Whether the user may delete the questions the filters select, every question of the course without a filter. That takes a question the
     * list can show, an excluded one included: planned, failed or given-up items alone do not count.
     */
    readonly canDeleteQuestions = computed(() => this.isInstructor() && !this.needsSetup() && (this.progress()?.accepted ?? 0) > 0);
    /**
     * What the delete button deletes: the questions of the selected competencies and lecture units, and every question of the course when
     * neither filter has a selection. A filter with a selection restricts the deletion to it, also when every offered option is selected, since
     * a question can belong to a lecture unit or competency that the filter no longer offers.
     */
    readonly deleteScope = computed<DeleteScope>(() => {
        const competencyIds = this.selectedCompetencyIds();
        const lectureUnitIds = this.selectedLectureUnitIds();
        let kind: DeleteScope['kind'] = 'all';
        if (competencyIds.length && lectureUnitIds.length) {
            kind = 'competenciesInUnits';
        } else if (competencyIds.length) {
            kind = 'competencies';
        } else if (lectureUnitIds.length) {
            kind = 'units';
        }
        return { kind, competencyIds, lectureUnitIds };
    });
    /** The competencies and lecture units the delete button deletes, as its confirmation names them, in the current language. */
    readonly deleteScopeNames = computed(() => {
        this.currentLocale();
        return {
            competencies: this.namesOf(this.competencyOptions(), this.deleteScope().competencyIds, 'artemisApp.hyperion.quizQuestionPool.filter.competencyCount'),
            units: this.namesOf(this.lectureUnitOptions(), this.deleteScope().lectureUnitIds, 'artemisApp.hyperion.quizQuestionPool.filter.lectureUnitCount'),
        };
    });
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
    /** Counts the settings reads sent; setup takes the options it stored into the page only while no read sent after it stored them was shown. */
    private settingsReadsSent = 0;
    /** The number of the last settings read the page shows. */
    private settingsReadShown = 0;
    private planRead?: Subscription;
    /** A later read of the lecture units supersedes an unfinished one, whose units may lack one the instructor selected meanwhile. */
    private lectureUnitsRead?: Subscription;
    private progressRead?: Subscription;
    private pollingSubscription?: Subscription;

    /** The pending draw for a new quiz; closing the create-quiz dialog or changing the course cancels it. */
    private createQuizSubscription?: Subscription;

    /** Advances whenever polling is requested; a final refresh stops polling only while no later request has been made. */
    private pollGeneration = 0;

    /** Orders question-list requests against stored exclusions. */
    private requestSequence = 0;

    /** The sequence number at which a question's exclusion, edit or revert was last stored, by question id. */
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
        this.setupMaterialRead?.unsubscribe();
        this.setupMaterialRead = undefined;
        this.setupMaterial.set(undefined);
        this.atlasLinking.set(undefined);
        this.atlasLinkResult.set(undefined);
        this.questions.set([]);
        this.totalQuestionCount.set(0);
        this.lectureUnits.set([]);
        this.unitsCollapsed.set(true);
        this.busyLectureUnitIds.set(new Set());
        this.competencyOptions.set([]);
        this.settings.set(undefined);
        this.settingsDialogVisible.set(false);
        this.cancelDraw();
        this.createQuizDialogVisible.set(false);
        this.selectionCandidates.set([]);
        this.selectedCompetencyIds.set([]);
        this.selectedLectureUnitIds.set([]);
        this.pendingFilterChange.set(undefined);
        this.questionCountUnknown.set(false);
        this.busyQuestionIds.set(new Set());
        this.isCancelling.set(false);
        this.reviewSequences.clear();
        // every question list requested so far belongs to the course shown before, even when the same course is shown again
        this.appliedQuestionsAt = ++this.requestSequence;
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
     * exclusion, edit or revert was stored after the request started keep their newer state until a later response carries it.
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
        const tail = keepTail && this.pendingFilterChange() === undefined;
        const knownTotal = this.totalQuestionCount();
        this.questions.update((current) => {
            const refreshed = this.keepNewerDecisions(current, page.items, requestedAt);
            if (!tail || page.items.length >= page.totalCount) {
                return refreshed;
            }
            if (current.length > MAX_REFRESH_SIZE && poolChanged(current, refreshed, knownTotal, page.totalCount)) {
                return refreshed;
            }
            return withLoadedTail(current, refreshed);
        });
        this.totalQuestionCount.set(page.totalCount);
        this.questionCountUnknown.set(false);
        const filterChange = this.pendingFilterChange();
        if (filterChange !== undefined && requestedAt > filterChange) {
            this.pendingFilterChange.set(undefined);
            afterNextRender(() => this.keepToolbarInView(), { injector: this.injector });
        }
        this.competencyOptions.set(page.competencies);
        const offered = new Set(page.competencies.map((competency) => competency.id));
        const kept = this.selectedCompetencyIds().filter((id) => offered.has(id));
        if (kept.length < this.selectedCompetencyIds().length) {
            // dropping a selected competency the pool no longer offers changes the filter, so the count waits for the list without it
            this.selectCompetencies(kept);
        }
    }

    /** Takes the server's questions, except those whose exclusion, edit or revert was stored after the request started. */
    private keepNewerDecisions(current: PoolQuestion[], incoming: PoolQuestion[], requestedAt: number): PoolQuestion[] {
        const byId = new Map(current.map((question) => [question.id, question]));
        return incoming.map((question) => ((this.reviewSequences.get(question.id) ?? 0) > requestedAt ? (byId.get(question.id) ?? question) : question));
    }

    /** The size that reloads every question shown so far in one request. */
    private refreshSize(loaded: number): number {
        return Math.min(MAX_REFRESH_SIZE, Math.max(PAGE_SIZE, Math.ceil(loaded / PAGE_SIZE) * PAGE_SIZE));
    }

    /**
     * Reloads the first {@code size} questions of the current filters and replaces the list with them.
     *
     * @param courseId the course
     * @param size     how many questions to reload
     * @param keepTail whether loaded questions that the build pushed beyond the reloaded range stay, as the polling refresh wants it
     * @returns completes after the list was replaced; a failed request completes without a value
     */
    private reloadQuestions(courseId: number, size: number, keepTail = false): Observable<unknown> {
        const requestedAt = ++this.requestSequence;
        return this.poolService.getQuestions(courseId, { competencyIds: this.selectedCompetencyIds(), lectureUnitIds: this.selectedLectureUnitIds(), page: 0, size }).pipe(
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
        if (!courseId || this.isLoading() || this.isLoadingMore() || this.pendingFilterChange() !== undefined || this.remainingQuestions() === 0) {
            return;
        }
        this.isLoadingMore.set(true);
        const requestedAt = ++this.requestSequence;
        const page = Math.floor(this.questions().length / PAGE_SIZE);
        this.poolService
            .getQuestions(courseId, { competencyIds: this.selectedCompetencyIds(), lectureUnitIds: this.selectedLectureUnitIds(), page, size: PAGE_SIZE })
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
        const filterChange = this.pendingFilterChange();
        this.reloadQuestions(courseId, PAGE_SIZE)
            .pipe(
                finalize(() => this.isLoading.set(false)),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                error: () => {
                    // The old list does not match the new filters, so it goes once their list cannot be loaded.
                    if (filterChange !== undefined && this.pendingFilterChange() === filterChange) {
                        this.pendingFilterChange.set(undefined);
                        this.questions.set([]);
                        this.totalQuestionCount.set(0);
                        this.questionCountUnknown.set(true);
                    }
                    this.alertService.error('artemisApp.hyperion.quizQuestionPool.errors.loadFailed');
                },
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

    /**
     * Takes a progress response; a build that has stopped ends the cancelling state and brings the plan up to date, and the settings too while
     * student practice waits for the first complete pool, which the server opens when the build ends.
     */
    private applyProgress(progress: PoolProgress): void {
        const wasRunning = !!this.progress()?.running;
        this.progress.set(progress);
        // the setup card says why nothing can be generated, from the material read once while the course needs setup
        const setupCourseId = this.courseId();
        if (setupCourseId && this.isInstructor() && this.needsSetup() && !this.setupMaterial() && !this.setupMaterialRead) {
            this.loadSetupMaterial(setupCourseId);
        }
        if (!progress.running) {
            this.isCancelling.set(false);
            const courseId = this.courseId();
            if (wasRunning && courseId) {
                this.loadPlan(courseId);
                this.loadLectureUnits(courseId);
                if (this.isInstructor() && this.practiceWaitsForPool()) {
                    this.loadSettings(courseId);
                }
            }
        }
    }

    /** Loads the lecture units; a selected unit that has no questions any more leaves the filter, and the list is loaded again without it. */
    private loadLectureUnits(courseId: number): void {
        this.lectureUnitsRead?.unsubscribe();
        this.lectureUnitsRead = this.poolService
            .getLectureUnits(courseId)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (units) => {
                    if (!this.isCurrent(courseId)) {
                        return;
                    }
                    this.lectureUnits.set(units);
                    const offered = new Set(this.lectureUnitOptions().map((option) => option.id));
                    const kept = this.selectedLectureUnitIds().filter((id) => offered.has(id));
                    if (kept.length < this.selectedLectureUnitIds().length) {
                        this.selectLectureUnits(kept);
                    }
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

    /**
     * Reads what the setup finds in the course and hands it to `then` once the page shows it. A failed read leaves the setup card with its
     * general message.
     */
    private loadSetupMaterial(courseId: number, then?: (material: PoolSetupMaterial) => void): void {
        this.setupMaterialRead?.unsubscribe();
        this.setupMaterialRead = this.poolService
            .getSetupMaterial(courseId)
            .pipe(takeUntil(this.courseChanged), takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (material) => {
                    if (this.isCurrent(courseId)) {
                        this.setupMaterial.set(material);
                        then?.(material);
                    }
                },
                error: () => (this.setupMaterialRead = undefined),
            });
    }

    /**
     * Links the unlinked lecture units Atlas can read to competencies with the Atlas orchestrator, one unit after another, since Atlas refuses a
     * second run while one runs in the course; Atlas creates competencies where none fits. The setup button waits meanwhile. Afterwards the page
     * reads the material again, says how many units a competency links now and how many runs did not finish, and loads the plan and the lecture
     * units again, so that the estimate and the setup become available. A run does not finish when Atlas refuses or fails it, and when Atlas
     * finishes it only in part: its language model failed after Atlas had already created or linked competencies. Atlas answers the latter with
     * `207 Multi-Status` and the status `PARTIAL`, which the HTTP client delivers as a response rather than an error. Leaving the page stops
     * after the current unit; the units not linked yet stay unlinked, and the setup card offers them again.
     */
    linkWithAtlas(): void {
        const courseId = this.courseId();
        const unitIds = this.atlasLinkableUnits().map((unit) => unit.lectureUnitId);
        if (!courseId || !unitIds.length || this.atlasLinking() || this.isStartingBuild()) {
            return;
        }
        let failed = 0;
        this.atlasLinkResult.set(undefined);
        from(unitIds)
            .pipe(
                concatMap((unitId, index) => {
                    this.atlasLinking.set({ current: index + 1, total: unitIds.length });
                    // emits whether the run did not finish: Atlas finished it only in part, or refused or failed it
                    return this.poolService.linkWithAtlas(unitId).pipe(
                        map((result) => result.status === CompetencyOrchestrationStatus.Partial),
                        catchError(() => of(true)),
                    );
                }),
                finalize(() => this.atlasLinking.set(undefined)),
                takeUntil(this.courseChanged),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: (unfinished) => {
                    if (unfinished) {
                        failed++;
                    }
                },
                complete: () => {
                    if (!this.isCurrent(courseId)) {
                        return;
                    }
                    this.loadSetupMaterial(courseId, (material) => {
                        const stillUnlinked = new Set(material.unlinkedUnits.map((unit) => unit.lectureUnitId));
                        this.atlasLinkResult.set({ total: unitIds.length, linked: unitIds.filter((unitId) => !stillUnlinked.has(unitId)).length, failed });
                    });
                    this.loadPlan(courseId);
                    this.loadLectureUnits(courseId);
                },
            });
    }

    /** Reads the settings and hands them to `then` once the page shows them; a later read or settings update supersedes it. */
    private loadSettings(courseId: number, then?: (settings: PoolSettings) => void): void {
        this.settingsRead?.unsubscribe();
        const read = ++this.settingsReadsSent;
        this.settingsRead = this.poolService
            .getSettings(courseId)
            .pipe(takeUntil(this.courseChanged), takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (settings) => {
                    this.settingsReadShown = read;
                    this.settings.set(settings);
                    then?.(settings);
                },
                error: () => this.setupDetailsLoadFailed(),
            });
    }

    private setupDetailsLoadFailed(): void {
        this.setupDetailsFailed.set(true);
        this.alertService.error('artemisApp.hyperion.quizQuestionPool.errors.loadFailed');
    }

    /**
     * Starts the first build with the saved generation settings and opts the course into overnight updates. Student practice opens on its own
     * once the first pool is complete, so students never see a half-built pool; while the course gives students only reviewed questions, the
     * request waits and practice opens only when an instructor turns it on.
     */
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
        // Practice is requested before the pool holds a question in use, so the server opens it once the first pool is complete.
        const enableOptions = this.poolService.updateOvernightGeneration(courseId, true).pipe(switchMap(() => this.poolService.updateStudentPracticeAccess(courseId, true, true)));
        this.requestBuild(courseId, enableOptions);
    }

    startBuild(): void {
        const courseId = this.courseId();
        if (!courseId || this.isStartingBuild()) {
            return;
        }
        this.requestBuild(courseId);
    }

    private requestBuild(courseId: number, enableOptions?: Observable<PoolSettings>): void {
        this.isStartingBuild.set(true);
        let optionsSaved = false;
        let storedSettings: PoolSettings | undefined;
        let readsSentBeforeStored = 0;
        const build = enableOptions
            ? enableOptions.pipe(
                  tap((stored) => {
                      optionsSaved = true;
                      storedSettings = stored;
                      readsSentBeforeStored = this.settingsReadsSent;
                  }),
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
                    // A read sent after setup stored the options is newer than its response and shows the options itself, unless it failed.
                    if (storedSettings && this.settingsReadShown <= readsSentBeforeStored) {
                        // Only the two course options setup stored come from its response; the other settings stay as the page holds them.
                        const stored = storedSettings;
                        if (this.settingsReadsSent === readsSentBeforeStored) {
                            this.settingsRead?.unsubscribe();
                        }
                        this.settings.update((current) =>
                            current
                                ? cloneWith(current, {
                                      poolGenerationEnabled: stored.poolGenerationEnabled,
                                      studentPracticeEnabled: stored.studentPracticeEnabled,
                                      openStudentPracticeWhenComplete: stored.openStudentPracticeWhenComplete,
                                  })
                                : stored,
                        );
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
            if (this.setupMaterial() && !this.atlasLinking()) {
                this.setupMaterial.set(undefined);
                this.setupMaterialRead?.unsubscribe();
                this.setupMaterialRead = undefined;
                this.atlasLinkResult.set(undefined);
            }
            this.loadPool(courseId);
            if (this.isInstructor()) {
                this.loadSettings(courseId);
            }
        }
    }

    /**
     * Turns practice on or off. The switch shows practice on while it waits for the first complete pool, too. Turning it on opens practice
     * at once when the pool holds a question in use and otherwise once the first pool is complete, as the server decides; while the course gives
     * students only reviewed questions, it opens practice at once. Turning open practice
     * off also interrupts access to active attempts, so it asks first; turning off practice that only waits stops the waiting without asking,
     * once the settings read again show that practice did not open meanwhile.
     *
     * @param enabled whether students may practice
     */
    setStudentPractice(enabled: boolean): void {
        const courseId = this.courseId();
        const settings = this.settings();
        if (!courseId || !settings || !this.isInstructor() || this.isSavingSettings() || this.practiceShownOn() === enabled) {
            return;
        }
        if (enabled) {
            this.storeStudentPractice(courseId, true);
        } else if (settings.studentPracticeEnabled) {
            this.confirmDisableStudentPractice(courseId);
        } else {
            // A build may have opened the waiting practice since the settings were read.
            this.loadSettings(courseId, (current) => {
                if (current.studentPracticeEnabled) {
                    this.confirmDisableStudentPractice(courseId);
                } else if (current.openStudentPracticeWhenComplete) {
                    this.storeStudentPractice(courseId, false);
                }
            });
        }
    }

    private confirmDisableStudentPractice(courseId: number): void {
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

    /**
     * Stores student access and takes from the settings the server returns whether practice opened or waits for the first complete pool; the
     * other settings stay as the page holds them, which a refresh may have read after the request was sent.
     */
    private storeStudentPractice(courseId: number, enabled: boolean): void {
        this.storeCourseOption(courseId, this.poolService.updateStudentPracticeAccess(courseId, enabled), (current, stored) =>
            stored
                ? cloneWith(current, { studentPracticeEnabled: stored.studentPracticeEnabled, openStudentPracticeWhenComplete: stored.openStudentPracticeWhenComplete })
                : current,
        );
    }

    /**
     * Stores one course option; the switches show the stored state, which a failed change leaves as it was.
     *
     * @param courseId the course
     * @param update   the request that stores the option
     * @param apply    the settings after the change, from the current ones and what the request returned
     */
    private storeCourseOption<T>(courseId: number, update: Observable<T>, apply: (current: PoolSettings, stored: T | undefined) => PoolSettings): void {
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
                next: (stored) => {
                    this.settingsRead?.unsubscribe();
                    this.settings.set(apply(this.settings() ?? settings, stored));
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
    saveSettings(settings: PoolSettingsUpdate): void {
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

    private storeSettings(courseId: number, settings: PoolSettingsUpdate): void {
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
                    const usedOnlyReviewedQuestions = this.settings()?.onlyReviewedQuestions;
                    this.settings.set(stored);
                    this.loadPlan(courseId);
                    // the slide coverage counts the questions in use, which the setting for reviewed questions decides
                    if (stored.onlyReviewedQuestions !== usedOnlyReviewedQuestions) {
                        this.loadLectureUnits(courseId);
                    }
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

    /** Shows the questions that assess any of the competencies, or those of every competency for none, within the selected lecture units. */
    selectCompetencies(competencyIds: number[] | undefined): void {
        this.selectedCompetencyIds.set(competencyIds ?? []);
        this.reloadForFilters();
    }

    /** Shows the questions of any of the lecture units, or those of every unit for none, that assess one of the selected competencies. */
    selectLectureUnits(lectureUnitIds: number[] | undefined): void {
        this.selectedLectureUnitIds.set(lectureUnitIds ?? []);
        this.reloadForFilters();
    }

    /**
     * Names the selected options for the delete button: up to {@link MAX_LISTED_NAMES} quoted titles joined by "or", otherwise their number.
     *
     * @param options  the options of the filter
     * @param ids      the selected options
     * @param countKey the text that gives the number of the selected options
     */
    private namesOf(options: { id: number; title: string }[], ids: number[], countKey: string): string {
        const selected = new Set(ids);
        const titles = options.filter((option) => selected.has(option.id)).map((option) => option.title);
        if (titles.length > MAX_LISTED_NAMES) {
            return this.translateService.instant(countKey, { count: titles.length });
        }
        const quoted = titles.map((title) => this.translateService.instant('artemisApp.hyperion.quizQuestionPool.filter.quoted', { name: title }));
        if (quoted.length < 2) {
            return quoted.join('');
        }
        return `${quoted.slice(0, -1).join(', ')} ${this.translateService.instant('artemisApp.hyperion.quizQuestionPool.filter.or')} ${quoted.at(-1)}`;
    }

    /**
     * Loads the list of the new filters and keeps the old one, dimmed, until it arrives. Answers to requests made before ignore the change, and
     * no page is appended to the old list meanwhile.
     */
    private reloadForFilters(): void {
        this.appliedQuestionsAt = ++this.requestSequence;
        this.pendingFilterChange.set(this.appliedQuestionsAt);
        const courseId = this.courseId();
        if (courseId) {
            this.loadPool(courseId);
        }
    }

    /** Scrolls the filter bar back into view when the list of new filters is shorter and the page shrank past it. */
    private keepToolbarInView(): void {
        const toolbar = this.listToolbar()?.nativeElement;
        const bounds = toolbar?.getBoundingClientRect();
        if (toolbar && bounds && (bounds.bottom < 0 || bounds.top > window.innerHeight)) {
            toolbar.scrollIntoView({ block: 'nearest' });
        }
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
     * Marks a question as reviewed or removes the mark, as the exclusion does: the question is busy until the server answers and shows the stored
     * state. A question that changed since it was loaded is not marked; the page then loads the questions again, so that the instructor sees the
     * current version before marking it.
     */
    markReviewed(request: PoolReviewedRequest): void {
        const courseId = this.courseId();
        if (!courseId || this.busyQuestionIds().has(request.questionId)) {
            return;
        }
        this.busyQuestionIds.update((ids) => new Set([...ids, request.questionId]));
        this.poolService
            .markReviewed(courseId, request.questionId, request.reviewed, request.version)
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
                    if (!this.isCurrent(courseId)) {
                        return;
                    }
                    this.replaceQuestion(updated);
                    this.reloadCoverageAfterReviewChange(courseId);
                },
                error: (error: HttpErrorResponse) => {
                    if (error.status === 409) {
                        this.alertService.error('artemisApp.hyperion.quizQuestionPool.list.reviewedConflict');
                        if (this.isCurrent(courseId)) {
                            this.loadPool(courseId);
                        }
                        return;
                    }
                    this.alertService.error('artemisApp.hyperion.quizQuestionPool.list.reviewFailed');
                },
            });
    }

    /**
     * Shows a question as the server stored it after an instructor's edit. A saved edit removes the question's review, so the slide coverage is
     * loaded again as after a change of the review.
     */
    applyEditedQuestion(updated: PoolQuestion): void {
        this.replaceQuestion(updated);
        this.alertService.success('artemisApp.hyperion.quizQuestionPool.edit.saved');
        const courseId = this.courseId();
        if (courseId) {
            this.reloadCoverageAfterReviewChange(courseId);
        }
    }

    /**
     * Loads the lecture units again after a question's review changed: their slide coverage counts only reviewed questions while the course uses
     * only those. A course known to use every question needs no reload; editors do not read the setting, so for them the units load every time.
     */
    private reloadCoverageAfterReviewChange(courseId: number): void {
        if (this.settings()?.onlyReviewedQuestions !== false) {
            this.loadLectureUnits(courseId);
        }
    }

    /**
     * Asks for confirmation, then restores the question as generated in place of an instructor's edit. The revert names the version of the
     * question shown when the instructor asked for it, so that the server refuses it when another edit was saved meanwhile.
     */
    confirmRevertQuestion(questionId: number): void {
        const courseId = this.courseId();
        const version = this.questions().find((question) => question.id === questionId)?.version;
        if (!courseId || version === undefined) {
            return;
        }
        this.confirmationService.confirm({
            header: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.edit.revertConfirmHeader'),
            message: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.edit.revertConfirmMessage'),
            icon: faTriangleExclamation,
            acceptLabel: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.edit.revert'),
            acceptSeverity: 'danger',
            rejectLabel: this.translateService.instant('artemisApp.hyperion.quizQuestionPool.settings.cancel'),
            rejectSeverity: 'secondary',
            accept: () => this.revertQuestion(courseId, questionId, version),
        });
    }

    private revertQuestion(courseId: number, questionId: number, version: number): void {
        if (!this.isCurrent(courseId)) {
            this.alertService.warning('artemisApp.hyperion.quizQuestionPool.courseChanged');
            return;
        }
        if (this.busyQuestionIds().has(questionId)) {
            return;
        }
        this.busyQuestionIds.update((ids) => new Set([...ids, questionId]));
        this.poolService
            .revertQuestion(courseId, questionId, version)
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
                next: (updated) => {
                    if (this.isCurrent(courseId)) {
                        this.replaceQuestion(updated);
                        this.alertService.success('artemisApp.hyperion.quizQuestionPool.edit.reverted');
                        // a revert removes the review, so the slide coverage is loaded again as after a change of the review
                        this.reloadCoverageAfterReviewChange(courseId);
                    }
                },
                error: (error: HttpErrorResponse) => this.alertService.error(this.revertErrorKey(error)),
            });
    }

    /** A question that is not edited and a conflict each get their own text. */
    private revertErrorKey(error: HttpErrorResponse): string {
        if (error.status === 400 && error.error?.errorKey === 'notEdited') {
            return 'artemisApp.hyperion.quizQuestionPool.edit.errors.notEdited';
        }
        return error.status === 409 ? 'artemisApp.hyperion.quizQuestionPool.edit.errors.conflict' : 'artemisApp.hyperion.quizQuestionPool.edit.errors.revertFailed';
    }

    /**
     * Shows a question as the server returned it after a change made on this page, unless the page already shows a later version that a
     * question-list response read after the change; when the two differ in whether the question is excluded or reviewed, which the server stores
     * without a new version, the page loads the questions again. A question-list response requested before the change keeps the newer question
     * until a later response carries it.
     */
    private replaceQuestion(updated: PoolQuestion): void {
        const shown = this.questions().find((question) => question.id === updated.id);
        if (shown && shown.version > updated.version) {
            const courseId = this.courseId();
            if ((shown.reviewState !== updated.reviewState || shown.reviewedAt !== updated.reviewedAt) && courseId) {
                this.loadPool(courseId);
            }
            return;
        }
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
                    // The deleted question may have been the last one offering a selected competency.
                    if (this.pendingFilterChange() !== undefined || (this.selectedCompetencyIds().length && !this.totalQuestionCount())) {
                        this.reloadForFilters();
                    }
                },
                error: (error: HttpErrorResponse) => this.alertService.error(this.deleteErrorKey(error, 'artemisApp.hyperion.quizQuestionPool.list.deleteFailed')),
            });
    }

    /**
     * Opens the delete dialog for the questions the filters select, every question of the course without a filter, and requires the course
     * title. The dialog names what it deletes and how many listed questions that are; the failed, rejected and given-up items of that scope go
     * along unnamed. The deletion applies to the course shown when the dialog opened and is refused if another course is shown when it is
     * confirmed.
     */
    confirmDeleteQuestions(): void {
        const course = this.course();
        const courseId = this.courseId();
        // while the list of a new filter has not arrived, or could not be loaded, the count does not name what would be deleted; without a
        // question, nothing the dialog could name would be deleted
        if (!course || !courseId || this.pendingFilterChange() !== undefined || this.questionCountUnknown() || !this.totalQuestionCount()) {
            return;
        }
        const scope = this.deleteScope();
        const names = this.deleteScopeNames();
        const prefix = 'artemisApp.hyperion.quizQuestionPool.deleteDialog.';
        const questionKeys: Record<DeleteScope['kind'], string> = {
            all: 'questionAll',
            units: 'questionUnits',
            competencies: 'questionCompetencies',
            competenciesInUnits: 'questionCompetenciesInUnits',
        };
        this.deleteDialogService.openDeleteDialog({
            entityTitle: course.title ?? '',
            deleteQuestion: prefix + questionKeys[scope.kind],
            deleteConfirmationText: prefix + 'typeCourseTitle',
            translateValues: { competencies: names.competencies, units: names.units, count: this.totalQuestionCount() },
            actionType: ActionType.Delete,
            buttonType: ButtonType.ERROR,
            requireConfirmationOnlyForAdditionalChecks: false,
            dialogError: this.deleteError.asObservable(),
            delete: () => this.deleteQuestions(courseId, scope),
        });
    }

    private deleteQuestions(courseId: number, scope: DeleteScope): void {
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
            .deleteQuestions(courseId, scope.competencyIds, scope.lectureUnitIds)
            .pipe(
                finalize(() => this.isDeleting.set(false)),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                next: (deleted) => {
                    this.deleteError.next('');
                    if (this.isCurrent(courseId)) {
                        this.alertService.success('artemisApp.hyperion.quizQuestionPool.deleteDialog.deleted', { count: deleted });
                        // The filter of what was deleted would show nothing; within lecture units, the competencies keep questions elsewhere. A
                        // filter chosen while the deletion ran is the instructor's newer choice and stays.
                        const clearsCompetencies =
                            (scope.kind === 'all' || scope.kind === 'competencies') &&
                            this.selectedCompetencyIds().length > 0 &&
                            sameIds(this.selectedCompetencyIds(), scope.competencyIds);
                        const clearsUnits =
                            scope.kind !== 'competencies' && this.selectedLectureUnitIds().length > 0 && sameIds(this.selectedLectureUnitIds(), scope.lectureUnitIds);
                        if (clearsCompetencies) {
                            this.selectedCompetencyIds.set([]);
                        }
                        if (clearsUnits) {
                            this.selectedLectureUnitIds.set([]);
                        }
                        // cleared filters change the scope, so the count waits for the list of the new one, as after any filter change
                        if (clearsCompetencies || clearsUnits) {
                            this.reloadForFilters();
                        } else {
                            this.loadPool(courseId);
                        }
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

/** Whether two selections hold the same ids, in any order. */
function sameIds(selected: number[], other: number[]): boolean {
    return selected.length === other.length && selected.every((id) => other.includes(id));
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
