import { HyperionEditorAction } from 'app/hyperion/code-editor/ai-actions/hyperion-editor-action';
import { runOutcome } from 'app/hyperion/exercise-generation/model/hyperion-generation-stages';
import { ExerciseVariantAiModalWizardComponent } from 'app/hyperion/variants/exercise-variant-ai-modal-wizard.component';
import { variantGenerationBlocker } from 'app/hyperion/variants/exercise-variant-ai-modal.utils';
import { generationCapabilityBlocker, hasSupportedProgrammingConfiguration, injectGenerationCapabilities } from 'app/hyperion/exercise-generation/hyperion-generation-capabilities';
import { HyperionJobRegistryService } from 'app/hyperion/exercise-generation/state/hyperion-job-registry.service';
import {
    ChangeDetectionStrategy,
    Component,
    DestroyRef,
    Injector,
    OnDestroy,
    afterRenderEffect,
    computed,
    effect,
    inject,
    linkedSignal,
    signal,
    untracked,
    viewChild,
} from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { FormsModule } from '@angular/forms';
import { A11yModule } from '@angular/cdk/a11y';
import { ProgrammingExerciseStudentTriggerBuildButtonComponent } from 'app/programming/shared/actions/trigger-build-button/student/programming-exercise-student-trigger-build-button.component';
import { CodeEditorContainerComponent } from 'app/programming/manage/code-editor/container/code-editor-container.component';
import { IncludedInScoreBadgeComponent } from 'app/exercise/exercise-headers/included-in-score-badge/included-in-score-badge.component';
import { UpdatingResultComponent } from 'app/exercise/result/updating-result/updating-result.component';
import {
    CodeEditorInstructorBaseContainerComponent,
    LOADING_STATE,
} from 'app/programming/manage/code-editor/instructor-and-editor-container/code-editor-instructor-base-container.component';
import { ProgrammingExerciseEditableInstructionComponent } from 'app/programming/manage/instructions-editor/programming-exercise-editable-instruction.component';
import { ProgrammingExerciseInstructionComponent } from 'app/programming/shared/instructions-render/programming-exercise-instruction.component';
import { IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { faArrowLeft } from '@fortawesome/free-solid-svg-icons/faArrowLeft';
import { faArrowRight } from '@fortawesome/free-solid-svg-icons/faArrowRight';
import { faCaretDown } from '@fortawesome/free-solid-svg-icons/faCaretDown';
import { faCheckDouble } from '@fortawesome/free-solid-svg-icons/faCheckDouble';
import { faCircleNotch } from '@fortawesome/free-solid-svg-icons/faCircleNotch';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { faTimesCircle } from '@fortawesome/free-solid-svg-icons/faTimesCircle';
import { MarkdownEditorHeight } from 'app/editor/markdown-editor/monaco/markdown-editor-monaco.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ProgrammingExerciseInstructorExerciseStatusComponent } from '../../status/programming-exercise-instructor-exercise-status.component';
import { RepositoryType } from 'app/programming/shared/code-editor/model/code-editor.model';
import { isPracticeMode } from 'app/exercise/shared/entities/participation/student-participation.model';
import { isCourseEnded } from 'app/exercise/util/exercise.utils';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { deepClone } from 'app/foundation/util/deep-clone.util';
import { AlertService } from 'app/foundation/service/alert.service';
import { facArtemisIntelligence } from 'app/foundation/icons/icons';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { Observable, Subject, finalize, take, takeUntil, tap } from 'rxjs';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ProblemStatementAiOperationsHelper } from 'app/hyperion/problem-statement/problem-statement-ai-operations.helper';
import { FeatureToggle } from 'app/foundation/feature-toggle/feature-toggle.service';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiMenuComponent, TumAetUiMenuItemDirective, TumAetUiMenuTriggerDirective } from '@tumaet/ui-angular/menu';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { ConsistencyCheckApi } from 'app/openapi/api/consistency-check-api';
import { ArtemisIntelligenceService } from 'app/hyperion/editor/artemis-intelligence/artemis-intelligence.service';
import { ConsistencyIssueCategory } from 'app/openapi/model/consistency-issue-category';
import { Severity } from 'app/openapi/model/severity';
import { ExerciseReviewCommentService } from 'app/exercise/review/exercise-review-comment.service';
import { ReviewAdaptExerciseDialogComponent, ReviewAdaptExerciseDialogResult } from 'app/hyperion/review/adapt-exercise-dialog/review-adapt-exercise-dialog.component';
import { HyperionExerciseGenerationService } from 'app/hyperion/exercise-generation/hyperion-exercise-generation.service';
import { ReviewThreadLocation } from 'app/exercise/shared/entities/review/review-thread-location.model';
import { CommentContent } from 'app/openapi/model/comment-content';
import { CommentThread } from 'app/openapi/model/comment-thread';
import { CommentThreadLocationType } from 'app/openapi/model/comment-thread-location-type';
import { CommentType } from 'app/openapi/model/comment-type';
import { ConsistencyIssueCommentContent, ConsistencyIssueCommentContentContentTypeEnum } from 'app/openapi/model/consistency-issue-comment-content';
import { AdaptFinding, getFirstCommentByCreatedDateThenId, mapRepositoryToThreadLocationType, selectedThreadsFindings } from 'app/exercise/review/review-comment-utils';
import { ButtonSize } from 'app/shared-ui/components/buttons/button/button.component';
import { DiffReviewBannerComponent } from 'app/programming/shared/diff-review-banner/diff-review-banner.component';
import { LineChange } from 'app/programming/shared/utils/diff.utils';
import { ProblemStatementService } from 'app/hyperion/problem-statement/problem-statement.service';
import { InlineRefinementEvent } from 'app/hyperion/problem-statement/problem-statement.utils';
import { HyperionGenerationActivityFacade, HyperionGenerationCompletedEvent } from 'app/hyperion/exercise-generation/hyperion-generation-activity.facade';
import { Router } from '@angular/router';
import { HYPERION_GENERATION_BLOCKER_KEY, hyperionGenerationBlocker, usesCanonicalProblemStatementSync } from 'app/hyperion/exercise-generation/hyperion-generation-support';
import { serverTimeSignal } from 'app/hyperion/exercise-generation/hyperion-server-time.util';
import { CodeEditorAiActionsComponent } from 'app/hyperion/code-editor/ai-actions/code-editor-ai-actions.component';

const SEVERITY_ORDER: Record<Severity, number> = {
    ['HIGH']: 0,
    ['MEDIUM']: 1,
    ['LOW']: 2,
};

const APPLIED_GENERATION_REFRESH_STATE = 'appliedHyperionGenerationRefresh';
const HYPERION_RELOAD_CONFIRMATION_KEY = 'hyperionReloadSavedExerciseConfirmation';

interface AppliedGenerationRefresh {
    exerciseId: number;
    jobId: string;
}

function isAppliedGenerationRefresh(value: unknown): value is AppliedGenerationRefresh {
    const candidate = value as AppliedGenerationRefresh | undefined;
    return typeof candidate === 'object' && candidate !== null && typeof candidate.exerciseId === 'number' && typeof candidate.jobId === 'string';
}

interface ConsistencyIssueNavigationIssue {
    threadId: number;
    targetType: CommentThreadLocationType;
    filePath?: string;
    lineNumber?: number;
    auxiliaryRepositoryId?: number;
    severity: Severity;
    category: ConsistencyIssueCategory;
}

@Component({
    selector: 'jhi-code-editor-instructor',
    templateUrl: './code-editor-instructor-and-editor-container.component.html',
    // Keep review comment state scoped to each editor container instance.
    providers: [ExerciseReviewCommentService, TumAetUiConfirmationService, HyperionGenerationActivityFacade],
    imports: [
        ExerciseVariantAiModalWizardComponent,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        CodeEditorContainerComponent,
        IncludedInScoreBadgeComponent,
        ProgrammingExerciseInstructorExerciseStatusComponent,
        TumAetUiMenuComponent,
        TumAetUiMenuItemDirective,
        TumAetUiMenuTriggerDirective,
        TumAetUiTooltipDirective,
        UpdatingResultComponent,
        ProgrammingExerciseStudentTriggerBuildButtonComponent,
        ProgrammingExerciseEditableInstructionComponent,
        ProgrammingExerciseInstructionComponent,
        FormsModule,
        A11yModule,
        DiffReviewBannerComponent,
        TumAetUiButtonDirective,
        TumAetUiConfirmDialogComponent,
        TumAetUiDialogComponent,
        ReviewAdaptExerciseDialogComponent,
        CodeEditorAiActionsComponent,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CodeEditorInstructorAndEditorContainerComponent extends CodeEditorInstructorBaseContainerComponent implements OnDestroy {
    protected readonly generationActivity = inject(HyperionGenerationActivityFacade);
    private readonly consistencyCheckApi = inject(ConsistencyCheckApi);
    private artemisIntelligenceService = inject(ArtemisIntelligenceService);
    private exerciseReviewCommentService = inject(ExerciseReviewCommentService);
    private readonly generationRegistry = inject(HyperionJobRegistryService);
    private confirmationService = inject(TumAetUiConfirmationService);
    private generationService = inject(HyperionExerciseGenerationService);
    private reviewRouter = inject(Router);
    private readonly editorDestroyRef = inject(DestroyRef);
    /** Shared helper that encapsulates all AI-powered problem statement operations. */
    readonly aiOps = new ProblemStatementAiOperationsHelper(
        inject(ProblemStatementService),
        inject(AlertService),
        inject(ArtemisIntelligenceService),
        inject(ProfileService),
        inject(DestroyRef),
        inject(Injector),
    );

    readonly resultComp = viewChild(UpdatingResultComponent);
    readonly editableInstructions = viewChild(ProgrammingExerciseEditableInstructionComponent);

    readonly IncludedInOverallScore = IncludedInOverallScore;
    readonly MarkdownEditorHeight = MarkdownEditorHeight;
    readonly sortedIssues = computed(() =>
        this.exerciseReviewCommentService
            .threads()
            .filter((thread) => thread.resolved !== true)
            .map((thread) => this.mapConsistencyThreadToNavigationIssue(thread))
            .filter((issue): issue is ConsistencyIssueNavigationIssue => issue !== undefined)
            .sort((a, b) => (SEVERITY_ORDER[a.severity] ?? SEVERITY_ORDER['MEDIUM']) - (SEVERITY_ORDER[b.severity] ?? SEVERITY_ORDER['MEDIUM']) || a.threadId - b.threadId),
    );

    // Delegate signals for template binding compatibility
    protected readonly allowSplitView = this.aiOps.allowSplitView;
    protected readonly addedLineCount = this.aiOps.addedLineCount;
    protected readonly removedLineCount = this.aiOps.removedLineCount;
    protected readonly isGeneratingOrRefining = this.aiOps.isGeneratingOrRefining;
    protected readonly isAiApplying = this.aiOps.isAiApplying;
    readonly showDiff = this.aiOps.showDiff;
    readonly hyperionEnabled = this.aiOps.hyperionEnabled;
    readonly hyperionGenerationSupported = this.aiOps.hyperionGenerationSupported;
    protected readonly isPromptNearLimit = this.aiOps.isPromptNearLimit;
    readonly shouldShowGenerateButton = this.aiOps.shouldShowGenerateButton;

    override readonly ButtonSize = ButtonSize;

    private readonly aiActions = viewChild(CodeEditorAiActionsComponent);
    /** The refinement prompt the AI actions edit; aliased to aiOps.userPrompt so the helper reads what was typed. */
    readonly refinementPrompt = this.aiOps.userPrompt;

    lineJumpOnFileLoad: number | undefined = undefined;
    fileToJumpOn: string | undefined = undefined;
    private repositorySwitchTarget: { repository: RepositoryType; auxiliaryRepositoryId?: number } | undefined;
    /**
     * The issue the consistency toolbar is parked on. It is derived from {@link sortedIssues} — while the toolbar is
     * open the selection falls back to the first issue whenever the current one disappears — but the toolbar's
     * next/previous buttons also set it directly, which is exactly what `linkedSignal` is for.
     */
    readonly selectedIssue = linkedSignal<{ toolbarVisible: boolean; issues: ConsistencyIssueNavigationIssue[] }, ConsistencyIssueNavigationIssue | undefined>({
        source: () => ({ toolbarVisible: this.showConsistencyIssuesToolbar(), issues: this.sortedIssues() }),
        computation: ({ toolbarVisible, issues }, previous) => {
            const current = previous?.value;
            if (!toolbarVisible || (current && issues.some((issue) => issue.threadId === current.threadId))) {
                return current;
            }
            return issues[0] ?? current;
        },
    });
    readonly variantDialogVisible = signal(false);
    readonly generationStartPending = signal(false);
    readonly generationRefreshPending = signal(false);
    private readonly deferredGenerationRefreshExerciseId = signal<number | undefined>(undefined);
    readonly generationRefreshFailed = signal(false);
    readonly generationRefreshBaselineUnknown = signal(false);
    readonly problemStatementHasUnsavedChanges = signal(false);
    readonly adaptSubmissionError = signal<string | undefined>(undefined);
    readonly adaptDialogVisible = signal(false);
    readonly adaptDialogFindings = signal<AdaptFinding[]>([]);
    readonly adaptDialogSelectedIds = signal<number[]>([]);
    private generationStartSequence = 0;
    private pendingGenerationRefreshJobId?: string;
    /** Present exactly while an adapt dialog opened by {@link openAdaptDialog} is still awaiting the user's decision. */
    private pendingAdaptDialog?: { exerciseId: number };
    private readonly exerciseChanged = new Subject<void>();

    // Icons
    protected readonly faPlus = faPlus;
    protected readonly faCaretDown = faCaretDown;
    protected readonly faTimes = faTimes;
    protected readonly faCircleNotch = faCircleNotch;
    protected readonly faTimesCircle = faTimesCircle;
    protected readonly faArrowLeft = faArrowLeft;
    protected readonly faArrowRight = faArrowRight;

    protected readonly faSpinner = faSpinner;
    protected readonly facArtemisIntelligence = facArtemisIntelligence;

    protected readonly RepositoryType = RepositoryType;
    protected readonly FeatureToggle = FeatureToggle;
    protected readonly faCheckDouble = faCheckDouble;
    private appliedGenerationRefresh: AppliedGenerationRefresh | undefined = (() => {
        const value: unknown = this.reviewRouter.currentNavigation()?.extras.state?.[APPLIED_GENERATION_REFRESH_STATE];
        return isAppliedGenerationRefresh(value) ? value : undefined;
    })();
    private readonly selectedAdaptFeedbackThreads = computed(() =>
        this.exerciseReviewCommentService.selectedFeedbackThreads().filter((thread) => !thread.resolved && !thread.outdated),
    );
    private readonly selectedAdaptFeedbackThreadIds = computed(() =>
        this.selectedAdaptFeedbackThreads()
            .map((thread) => thread.id)
            .filter((threadId): threadId is number => threadId !== undefined),
    );
    readonly selectedAdaptFeedbackCount = computed(() => this.selectedAdaptFeedbackThreadIds().length);

    constructor() {
        super();
        const requested = this.reviewRouter.currentNavigation()?.extras.info;
        if (requested instanceof HyperionEditorAction) {
            // The editor fetches its contents after this save. Reloading for it would discard the transient action.
            if (requested.completedJobId) {
                this.appliedGenerationRefresh = { exerciseId: requested.exerciseId, jobId: requested.completedJobId };
            }
            // Check the action after rendering so the menu has the latest blocked reason.
            const pending = afterRenderEffect(() => {
                const exercise = this.exercise();
                const actions = this.aiActions();
                const editor = this.codeEditorContainer();
                if (!exercise || exercise.id !== requested.exerciseId || !actions || !editor || editor.repositoryLoading() || this.repositorySetupBusy()) return;
                if (this.generationSupported() && this.generationActivity.statusLoading()) return;
                if (requested.action === 'adapt' && this.generationCapabilities.isLoading()) return;
                // Adaptation snapshots feedback and a consistency check needs the existing findings as its baseline.
                const threads = requested.action === 'refine' ? 'ready' : this.exerciseReviewCommentService.threadLoadState();
                if (threads === 'idle' || threads === 'loading') return;
                pending.destroy();
                if (threads === 'failed') return; // The review service already reported the error.
                untracked(() => this.applyEditorAction(requested.action, exercise, actions));
            });
        }
        this.aiOps.setChangeHandler({
            onContentChanged: (content, exercise) => {
                const currentExerciseId = this.exercise()?.id;
                if (currentExerciseId && exercise?.id && currentExerciseId !== exercise.id) {
                    return; // Ignore stale async results from a different exercise
                }
                this.onInstructionChanged(content);
            },
        });
        this.generationActivity.connect({
            exerciseId: computed(() => (this.generationSupported() ? this.exercise()?.id : undefined)),
            refreshingEditor: this.generationRefreshPending,
        });
        this.generationActivity.generationCompleted.pipe(takeUntilDestroyed()).subscribe((event) => this.onHyperionGenerationCompleted(event));
        this.generationActivity.generationReverted.pipe(takeUntilDestroyed()).subscribe(() => this.refreshAfterHyperionRepositoryChange());
        this.generationActivity.exerciseContentsInvalidated.pipe(takeUntilDestroyed()).subscribe((jobId) => {
            this.pendingGenerationRefreshJobId = jobId;
            this.refreshAfterHyperionRepositoryChange();
        });
        effect(() => {
            const exerciseId = this.deferredGenerationRefreshExerciseId();
            if (exerciseId === undefined || exerciseId !== this.exercise()?.id) return;
            const editor = this.codeEditorContainer();
            if (!editor || editor.repositoryLoading()) return;
            untracked(() => this.refreshAfterHyperionRepositoryChange());
        });
        // Review threads offer feedback selection through the shared review service, so the
        // generic editors between here and the thread widgets carry no Hyperion inputs.
        this.exerciseReviewCommentService.connectAdaptation({
            offered: this.adaptOffered,
            feedbackOffered: this.adaptOffered,
            blockedReason: this.adaptBlockedReason,
        });
    }

    override loadExercise(exerciseId: number): Observable<ProgrammingExercise> {
        const currentExerciseId = this.exercise()?.id;
        if (currentExerciseId !== undefined && currentExerciseId !== exerciseId) {
            this.invalidateHyperionLifecycleState();
        }
        return super.loadExercise(exerciseId).pipe(
            tap((exercise) => {
                this.problemStatementHasUnsavedChanges.set(false);
                if (exercise.id) {
                    this.connectExerciseEditorSync(exercise.id);
                    this.exerciseReviewCommentService.setExercise(exercise.id);
                    this.exerciseReviewCommentService.reloadThreads();
                }
                this.aiOps.loadTemplate(exercise);
                this.aiOps.currentProblemStatement.set(exercise.problemStatement ?? '');
            }),
        );
    }

    /**
     * Clears draft widgets and reloads review comment threads after a commit.
     */
    onCommit(): void {
        this.codeEditorContainer()?.monacoEditor()?.clearReviewCommentDrafts();
        this.exerciseReviewCommentService.reloadThreads();
    }

    /**
     * Clears problem-statement draft widgets and reloads review comment threads after saving.
     */
    onProblemStatementSaved(): void {
        this.problemStatementHasUnsavedChanges.set(false);
        this.editableInstructions()?.clearReviewCommentDrafts();
        this.exerciseReviewCommentService.reloadThreads();
    }

    protected onProblemStatementUnsavedChangesChanged(hasUnsavedChanges: boolean): void {
        this.problemStatementHasUnsavedChanges.set(hasUnsavedChanges);
    }

    protected onHyperionGenerationCompleted(event: HyperionGenerationCompletedEvent): void {
        if (event.completionStatus === 'NEEDS_REVIEW') {
            this.exerciseReviewCommentService.reloadThreads();
        }
        if (event.liveExerciseChanged === true) {
            if (this.wasGenerationRefreshApplied(event.jobId)) {
                return;
            }
            this.pendingGenerationRefreshJobId = event.jobId;
            this.refreshAfterHyperionRepositoryChange();
        }
    }

    protected readonly generationLink = computed(() => {
        const exerciseId = this.exercise()?.id;
        const courseId = this.exercise()?.course?.id;
        const jobId = this.generationActivity.jobId();
        const runId = jobId !== undefined && this.generationActivity.ownedByCaller() ? jobId : 'latest';
        return exerciseId !== undefined && courseId !== undefined
            ? this.reviewRouter.createUrlTree([], {
                  queryParams: { aiRun: `authoring:${exerciseId}:${runId}` },
                  queryParamsHandling: 'merge',
              })
            : undefined;
    });

    protected readonly variantOffered = computed(
        () => this.hyperionEnabled && this.hyperionGenerationSupported && !!this.exercise()?.id && !!this.exercise()?.isAtLeastEditor && !this.exercise()?.exerciseGroup,
    );

    protected readonly variantBlockedReason = computed(() => {
        const blocker = variantGenerationBlocker(this.exercise(), this.generationCapabilities.value(), this.generationCapabilities.isLoading());
        if (blocker) return blocker;
        const runBlocker = this.runStateBlockedReason();
        if (runBlocker) return runBlocker;
        return undefined;
    });

    private applyEditorAction(action: HyperionEditorAction['action'], exercise: ProgrammingExercise, actions: CodeEditorAiActionsComponent): void {
        const reason = action === 'adapt' ? this.adaptUnavailableReason() : action === 'refine' ? this.refineBlockedReason() : this.consistencyBlockedReason();
        if (reason) {
            this.alertService.warning(reason);
        } else if (action === 'adapt') {
            this.openAdaptDialog();
        } else if (action === 'refine') {
            actions.openRefinement();
        } else {
            this.checkConsistencies(exercise);
        }
    }

    protected openVariantDialog(): void {
        if (!this.variantOffered() || this.variantBlockedReason()) return;
        if (!this.canRefreshAfterHyperionRepositoryChange()) {
            this.alertService.warning('artemisApp.hyperion.generationActivity.saveChangesFirst');
            return;
        }
        this.variantDialogVisible.set(true);
    }

    protected openGenerationPage(): void {
        const link = this.generationLink();
        if (link) {
            void this.reviewRouter.navigateByUrl(link);
        }
    }

    private refreshAfterHyperionRepositoryChange(): void {
        const exerciseId = this.exercise()?.id;
        if (exerciseId === undefined || this.generationRefreshPending()) {
            return;
        }
        const editor = this.codeEditorContainer();
        if (!editor || editor.repositoryLoading()) {
            this.deferredGenerationRefreshExerciseId.set(exerciseId);
            return;
        }
        this.deferredGenerationRefreshExerciseId.set(undefined);
        if (this.adaptDialogVisible() || !this.canRefreshAfterHyperionRepositoryChange()) {
            this.generationRefreshFailed.set(true);
            this.generationRefreshBaselineUnknown.set(true);
            this.alertService.warning('artemisApp.hyperion.generationActivity.refreshBlockedByLocalEdits');
            return;
        }
        this.generationRefreshFailed.set(false);
        this.generationRefreshBaselineUnknown.set(false);
        this.markGenerationRefreshApplied(exerciseId, this.pendingGenerationRefreshJobId);
        this.generationRefreshPending.set(true);
        this.reloadEditor();
    }

    protected retryHyperionRefresh(): void {
        const exerciseId = this.exercise()?.id;
        const jobId = this.pendingGenerationRefreshJobId;
        if (exerciseId === undefined || jobId === undefined || !this.generationRefreshFailed() || this.generationRefreshPending()) {
            return;
        }
        this.confirmationService.confirm({
            key: HYPERION_RELOAD_CONFIRMATION_KEY,
            header: this.translateService.instant('artemisApp.hyperion.generationActivity.reloadSavedExerciseConfirmHeader'),
            message: this.translateService.instant('artemisApp.hyperion.generationActivity.reloadSavedExerciseConfirmMessage'),
            rejectLabel: this.translateService.instant('entity.action.cancel'),
            acceptLabel: this.translateService.instant('artemisApp.hyperion.generationActivity.reloadSavedExercise'),
            acceptSeverity: 'danger',
            accept: () => this.reloadSavedExercise(exerciseId, jobId),
        });
    }

    private reloadEditor(): void {
        window.location.reload();
    }

    private reloadSavedExercise(exerciseId: number, jobId: string): void {
        if (this.generationRefreshPending() || this.exercise()?.id !== exerciseId || this.pendingGenerationRefreshJobId !== jobId) {
            return;
        }
        this.generationRefreshFailed.set(false);
        this.generationRefreshBaselineUnknown.set(false);
        this.markGenerationRefreshApplied(exerciseId, jobId);
        this.generationRefreshPending.set(true);
        this.codeEditorContainer()?.allowNextUnloadWithoutConfirmation();
        this.reloadEditor();
    }

    private wasGenerationRefreshApplied(jobId: string): boolean {
        const applied = this.appliedGenerationRefresh;
        return applied?.exerciseId === this.exercise()?.id && applied?.jobId === jobId;
    }

    private markGenerationRefreshApplied(exerciseId: number, jobId: string | undefined): void {
        if (jobId === undefined) {
            return;
        }
        this.appliedGenerationRefresh = { exerciseId, jobId };
        this.persistNavigationStateEntry(APPLIED_GENERATION_REFRESH_STATE, this.appliedGenerationRefresh);
        if (this.pendingGenerationRefreshJobId === jobId) {
            this.pendingGenerationRefreshJobId = undefined;
        }
    }

    /**
     * Patches a single key into the state of the *current* history entry.
     *
     * Both markers written here (the applied-refresh job and the consumed auto-start flag) exist for exactly one
     * reason: to survive the full document reload performed by {@link reloadEditor}. They are read back through the
     * Router — Angular copies the restored entry's state into `Navigation.extras.state` on the initial navigation —
     * but they cannot be *written* through it. The Router's only public write path is a navigation, and a
     * same-URL navigation runs the whole transition (guards included) and may be cancelled, which would silently
     * drop the marker and leave the reload unguarded against repeating itself.
     */
    private persistNavigationStateEntry(key: string, value: unknown): void {
        const historyState: Record<string, unknown> = deepClone(window.history.state ?? {});
        historyState[key] = value;
        window.history.replaceState(historyState, '');
    }

    private canRefreshAfterHyperionRepositoryChange(): boolean {
        const codeEditor = this.codeEditorContainer();
        const codeEditorClean =
            (codeEditor?.canDeactivate?.() ?? false) && (codeEditor?.hasCleanRepositoryState?.() ?? false) && !(codeEditor?.hasReviewCommentDrafts?.() ?? false);
        const editableInstructions = this.editableInstructions();
        const problemStatementClean =
            !this.problemStatementHasUnsavedChanges() && !(editableInstructions?.unsavedChangesValue?.() ?? false) && !(editableInstructions?.hasReviewCommentDrafts?.() ?? false);
        return codeEditorClean && problemStatementClean;
    }

    /** Whether this deployment offers whole-exercise adaptation for the open exercise; why it may still be blocked is {@link adaptBlockedReason}. */
    protected readonly adaptOffered = computed(
        () => this.hyperionGenerationSupported && !!this.exercise()?.id && (this.exercise()?.isAtLeastEditor ?? false) && hasSupportedProgrammingConfiguration(this.exercise()),
    );

    /** Whether the run machinery (status polling, editing locks, reload after a save) applies to this exercise at all. */
    protected readonly generationSupported = computed(() => {
        const exercise = this.exercise();
        return usesCanonicalProblemStatementSync(exercise, this.hyperionGenerationSupported);
    });

    private readonly generationCapabilities = injectGenerationCapabilities(this.exercise, this.generationSupported);

    protected readonly isExerciseGenerationRunning = computed(() => {
        const activity = this.generationActivity;
        return this.generationStartPending() || this.generationRefreshPending() || (this.generationSupported() && (activity.statusLoading() || activity.running()));
    });

    protected readonly isExerciseGenerationActionBlocked = computed(() => {
        const activity = this.generationActivity;
        return (
            this.deferredGenerationRefreshExerciseId() !== undefined ||
            this.isExerciseGenerationRunning() ||
            this.generationRefreshFailed() ||
            (this.generationSupported() && activity.statusLoadFailed())
        );
    });

    protected isRepositoryEditable(exercise: ProgrammingExercise): boolean {
        const gradedAssignment = this.selectedRepository === RepositoryType.ASSIGNMENT && !isPracticeMode(this.selectedParticipation);
        return !this.isProblemStatementEditingLocked() && (gradedAssignment || !isCourseEnded(exercise));
    }

    protected readonly isProblemStatementEditingLocked = computed(() => {
        const activity = this.generationActivity;
        return (
            this.deferredGenerationRefreshExerciseId() !== undefined ||
            this.isExerciseGenerationRunning() ||
            this.generationRefreshBaselineUnknown() ||
            (this.generationSupported() && activity.statusLoadFailed())
        );
    });

    /** Server-adjusted clock, so an exercise whose release date passes while the editor is open turns ineligible on time. */
    private readonly now = serverTimeSignal();

    /**
     * Why this exercise cannot be adapted at all, as a translation key: the instructor's role, the exercise itself, or the
     * deployment. The menu item is disabled with it; every other reason is shown inside the dialog instead.
     */
    protected readonly adaptUnavailableReason = computed(() => {
        const exercise = this.exercise();
        if (!exercise?.isAtLeastEditor) {
            return HYPERION_GENERATION_BLOCKER_KEY + 'requiresEditor';
        }
        const blocker = hyperionGenerationBlocker(exercise, this.now());
        if (blocker) {
            return HYPERION_GENERATION_BLOCKER_KEY + blocker;
        }
        if (this.generationCapabilities.isLoading()) return HYPERION_GENERATION_BLOCKER_KEY + 'capabilitiesLoading';
        return generationCapabilityBlocker(this.generationCapabilities.value());
    });

    /**
     * Why adaptation cannot start right now, as a translation key, or `undefined` when it can. Ordered so the
     * instructor reads what to change first: their role, then the exercise, then what the run state is doing.
     */
    protected readonly adaptBlockedReason = computed(() => {
        const unavailable = this.adaptUnavailableReason();
        if (unavailable) return unavailable;
        if (this.repositorySetupBusy()) {
            return HYPERION_GENERATION_BLOCKER_KEY + 'repositorySetupBusy';
        }
        if (this.deferredGenerationRefreshExerciseId() !== undefined) return 'artemisApp.review.adaptExercise.checkingStatus';
        if (this.generationStartPending()) {
            return 'artemisApp.review.adaptExercise.starting';
        }
        if (this.generationActivity.running()) {
            return 'artemisApp.review.adaptExercise.runInProgress';
        }
        if (this.generationActivity.statusLoading()) {
            return 'artemisApp.review.adaptExercise.checkingStatus';
        }
        if (this.generationActivity.statusLoadFailed()) {
            return 'artemisApp.review.adaptExercise.statusUnavailable';
        }
        if (this.generationRefreshPending() || this.generationRefreshFailed()) {
            return this.adaptDialogVisible() ? 'artemisApp.review.adaptExercise.reloadDraftRequired' : 'artemisApp.review.adaptExercise.reloadRequired';
        }
        if (this.codeEditorContainer()?.repositoryLoading() ?? true) {
            return HYPERION_GENERATION_BLOCKER_KEY + 'repositorySetupBusy';
        }
        return undefined;
    });

    /** Why the problem-statement refinement cannot start right now: the same run lock as adaptation, plus its own operation being busy. */
    protected readonly refineBlockedReason = computed(() => {
        if (!this.exercise()?.isAtLeastEditor) {
            return HYPERION_GENERATION_BLOCKER_KEY + 'requiresEditor';
        }
        if (this.isAiApplying()) {
            return HYPERION_GENERATION_BLOCKER_KEY + 'problemStatementBusy';
        }
        return this.runStateBlockedReason();
    });

    protected readonly consistencyBlockedReason = computed(() => {
        if (!this.exercise()?.isAtLeastEditor) {
            return HYPERION_GENERATION_BLOCKER_KEY + 'requiresEditor';
        }
        if (this.isCheckingConsistency()) {
            return HYPERION_GENERATION_BLOCKER_KEY + 'consistencyCheckBusy';
        }
        return this.runStateBlockedReason();
    });

    /** An assignment repository being created or deleted: the exercise is changing underneath every AI action. */
    private readonly repositorySetupBusy = computed(
        () => this.loadingState() === LOADING_STATE.CREATING_ASSIGNMENT_REPO || this.loadingState() === LOADING_STATE.DELETING_ASSIGNMENT_REPO,
    );

    /** The part of {@link adaptBlockedReason} that also locks the other AI actions: repository setup, and an active or unknown run. */
    private readonly runStateBlockedReason = computed(() => {
        if (this.repositorySetupBusy()) {
            return HYPERION_GENERATION_BLOCKER_KEY + 'repositorySetupBusy';
        }
        if (!this.isExerciseGenerationActionBlocked()) {
            return undefined;
        }
        if (this.isExerciseGenerationRunning()) {
            return 'artemisApp.review.adaptExercise.runInProgress';
        }
        if (this.generationActivity.statusLoadFailed()) {
            return 'artemisApp.review.adaptExercise.statusUnavailable';
        }
        return 'artemisApp.review.adaptExercise.reloadRequired';
    });

    protected readonly openReviewThreads = computed(() => {
        const service = this.exerciseReviewCommentService;
        if (service.threadLoadState() !== 'ready' || !service.threads().length) return undefined;
        return service.threads().filter((thread) => !thread.resolved).length;
    });
    protected readonly generationOutcome = computed(() => (this.generationActivity.running() ? undefined : runOutcome(this.generationActivity.events())));

    /** Keep completed drafts available for review alongside active and interrupted runs. */
    protected readonly progressLink = computed(() =>
        this.generationSupported() &&
        (this.generationActivity.jobId() || this.isExerciseGenerationRunning() || this.generationRefreshFailed() || this.generationActivity.statusLoadFailed())
            ? this.generationLink()
            : undefined,
    );

    /** Operations with no indicator of their own; a generation run already shows as the progress link's status dot. */
    protected readonly aiActionsBusy = computed(() => this.isAiApplying() || this.isCheckingConsistency() || this.repositorySetupBusy());

    /**
     * Opens the adaptation dialog. It also opens while a run is active or the run state is unknown: the dialog then names
     * the reason, links to the run and keeps submitting disabled, so the action never appears to do nothing.
     */
    protected openAdaptDialog(): void {
        if (!this.adaptOffered() || this.adaptUnavailableReason()) {
            return;
        }
        const exerciseId = this.exercise()?.id;
        if (exerciseId === undefined) {
            return;
        }
        if (!this.canRefreshAfterHyperionRepositoryChange()) {
            this.alertService.warning('artemisApp.hyperion.generationActivity.saveChangesFirst');
            return;
        }
        this.adaptSubmissionError.set(undefined);
        this.adaptDialogFindings.set(
            selectedThreadsFindings(
                this.exerciseReviewCommentService
                    .threads()
                    .filter((thread) => !thread.resolved && !thread.outdated && thread.targetType !== CommentThreadLocationType.AuxiliaryRepo),
                this.translateService,
            ),
        );
        this.adaptDialogSelectedIds.set(this.selectedAdaptFeedbackThreadIds());
        this.pendingAdaptDialog = { exerciseId };
        this.adaptDialogVisible.set(true);
    }

    protected onAdaptDialogConfirmed(result: ReviewAdaptExerciseDialogResult): void {
        const pending = this.pendingAdaptDialog;
        if (!pending || this.exercise()?.id !== pending.exerciseId || this.adaptBlockedReason() || this.isExerciseGenerationActionBlocked()) {
            return;
        }
        if (result.selectedFeedbackThreadIds !== undefined) {
            this.exerciseReviewCommentService.selectedFeedbackThreadIds.set(result.selectedFeedbackThreadIds);
        }
        this.startAdaptation(result);
    }

    /** Runs for every dismissal — the cancel button, Escape, the backdrop, and the close icon alike. */
    protected onAdaptDialogHidden(): void {
        this.pendingAdaptDialog = undefined;
    }

    private startAdaptation({ instructions, scope }: ReviewAdaptExerciseDialogResult): void {
        const exerciseId = this.exercise()?.id;
        if (exerciseId === undefined || this.isExerciseGenerationActionBlocked()) {
            return;
        }
        if (!this.canRefreshAfterHyperionRepositoryChange()) {
            this.alertService.warning('artemisApp.hyperion.generationActivity.saveChangesFirst');
            return;
        }
        const selectedFeedbackThreadIds = this.selectedAdaptFeedbackThreadIds();
        const requestSequence = ++this.generationStartSequence;
        this.adaptSubmissionError.set(undefined);
        this.generationStartPending.set(true);
        this.generationService
            .generate(
                exerciseId,
                {
                    mode: 'ADAPT',
                    prompt: instructions,
                    selectedFeedbackThreadIds: selectedFeedbackThreadIds.length > 0 ? selectedFeedbackThreadIds : undefined,
                },
                scope,
            )
            .pipe(
                take(1),
                takeUntil(this.exerciseChanged),
                takeUntilDestroyed(this.editorDestroyRef),
                finalize(() => {
                    if (requestSequence === this.generationStartSequence) {
                        this.generationStartPending.set(false);
                    }
                }),
            )
            .subscribe({
                next: ({ jobId }) => {
                    if (requestSequence !== this.generationStartSequence || this.exercise()?.id !== exerciseId) {
                        return;
                    }
                    const exercise = this.exercise();
                    if (exercise?.course?.id !== undefined) {
                        this.generationRegistry.track({ jobId, exerciseId, courseId: exercise.course.id, exerciseTitle: exercise.title ?? '', mode: 'ADAPT' });
                    }
                    this.pendingAdaptDialog = undefined;
                    this.adaptDialogVisible.set(false);
                    this.exerciseReviewCommentService.clearSelectedFeedback();
                    this.generationActivity.attachToJob(jobId, 'ADAPT');
                    this.openGenerationPage();
                },
                error: (error: unknown) => {
                    if (requestSequence === this.generationStartSequence && this.exercise()?.id === exerciseId) {
                        const body = error instanceof HttpErrorResponse ? (error.error as { errorKey?: string } | undefined) : undefined;
                        const key = body?.errorKey === 'exerciseGenerationCapacityExceeded' ? 'generationCapacityUnavailable' : body?.errorKey;
                        const knownError = key === 'generationCapacityUnavailable' || key === 'exerciseGenerationRunning' || key === 'generationTokenBudgetExceeded';
                        this.adaptSubmissionError.set(knownError ? 'error.' + key : 'artemisApp.review.adaptExercise.startFailed');
                        if (!this.adaptDialogVisible()) {
                            this.alertService.error('artemisApp.hyperion.generationActivity.adaptStartFailed');
                        }
                    }
                },
            });
    }

    protected override canSwitchRepository(): boolean {
        const editor = this.codeEditorContainer();
        if (this.isProblemStatementEditingLocked() && editor && (!editor.canDeactivate() || editor.hasReviewCommentDrafts())) {
            this.alertService.warning('artemisApp.hyperion.generationActivity.repositorySwitchBlockedByLocalEdits');
            return false;
        }
        return true;
    }

    override ngOnDestroy() {
        this.closeHyperionOverlays();
        this.exerciseChanged.next();
        this.exerciseChanged.complete();
        this.aiOps.destroy();
        super.ngOnDestroy();
    }

    private invalidateHyperionLifecycleState(): void {
        this.generationStartSequence++;
        this.closeHyperionOverlays();
        this.exerciseChanged.next();
        this.generationStartPending.set(false);
        this.generationRefreshPending.set(false);
        this.deferredGenerationRefreshExerciseId.set(undefined);
        this.generationRefreshFailed.set(false);
        this.generationRefreshBaselineUnknown.set(false);
        this.problemStatementHasUnsavedChanges.set(false);
        this.pendingGenerationRefreshJobId = undefined;
    }

    private closeHyperionOverlays(): void {
        this.confirmationService.close(HYPERION_RELOAD_CONFIRMATION_KEY);
        // Dropping the pending decision before hiding keeps this programmatic close from running the cancel callback.
        this.pendingAdaptDialog = undefined;
        this.adaptDialogVisible.set(false);
        this.variantDialogVisible.set(false);
        this.aiActions()?.close();
    }

    /**
     * Checks whether a consistency check operation is currently running.
     *
     * @returns {boolean} `true` if either the rewrite or consistency check process is currently loading; otherwise `false`.
     */
    isCheckingConsistency(): boolean {
        return this.artemisIntelligenceService.isLoading();
    }

    /**
     * Runs a consistency check for the given programming exercise.
     *
     * First verifies that all required repositories are set up correctly.
     * If no setup issues are found, performs a full content consistency check.
     * Displays alerts for errors, warnings, or successful results.
     *
     * @param {ProgrammingExercise} exercise - The exercise to check.
     */
    checkConsistencies(exercise: ProgrammingExercise) {
        if (this.consistencyBlockedReason()) {
            return;
        }
        this.selectedIssue.set(undefined);
        this.showConsistencyIssuesToolbar.set(false);
        const existingConsistencyThreadIds = new Set(
            this.exerciseReviewCommentService
                .threads()
                .filter((thread) => this.extractConsistencyIssueContent(thread) !== undefined)
                .map((thread) => thread.id)
                .filter((id): id is number => id !== undefined),
        );

        if (!exercise.id) {
            this.alertService.error(this.translateService.instant('artemisApp.hyperion.consistencyCheck.checkFailedAlert'));
            return;
        }

        this.consistencyCheckApi.checkConsistencyOfProgrammingExercise(exercise.id).subscribe({
            // This first consistency check ensures, that the exercise has all repositories set up
            // This does not yet check the actual content of the exercise
            next: (inconsistencies) => {
                if (inconsistencies.length > 0) {
                    for (const inconsistency of inconsistencies) {
                        this.alertService.error(this.translateService.instant(`artemisApp.consistencyCheck.error.${inconsistency.type}`));
                    }
                    return;
                }

                // Now the content is checked
                this.artemisIntelligenceService.consistencyCheck(exercise.id!).subscribe({
                    next: () => {
                        this.exerciseReviewCommentService.reloadThreads(() => {
                            const hasNewPersistedIssues = this.sortedIssues().some((issue) => !existingConsistencyThreadIds.has(issue.threadId));
                            if (!hasNewPersistedIssues) {
                                this.alertService.success(this.translateService.instant('artemisApp.hyperion.consistencyCheck.noInconsistencies'));
                                return;
                            }
                            this.alertService.warning(this.translateService.instant('artemisApp.hyperion.consistencyCheck.inconsistenciesFoundAlert'));
                            this.showConsistencyIssuesToolbar.set(true);
                            // Opening the toolbar re-derives the selection, so the jump belongs to this action rather
                            // than to a reactive effect watching the selection.
                            this.jumpToSelectedIssue();
                        });
                    },
                    error: () => {
                        this.alertService.error(this.translateService.instant('artemisApp.hyperion.consistencyCheck.checkFailedAlert'));
                    },
                });
            },
            error: () => {
                this.alertService.error(this.translateService.instant('artemisApp.hyperion.consistencyCheck.checkFailedAlert'));
            },
        });
    }

    /**
     * Reverts all changes made during the refinement session and restores the original/snapshot state.
     * Syncs the reverted content back to the model.
     */
    revertAllRefinement(): void {
        this.aiOps.revertAllChanges(this.exercise(), this.editableInstructions());
    }

    /**
     * Closes the diff view after syncing the current editor content to the model.
     */
    closeDiff(): void {
        this.aiOps.closeDiffView(this.exercise(), this.editableInstructions());
    }

    /**
     * Cancels the ongoing problem statement generation or refinement.
     * Resets all in-progress states.
     */
    cancelAiOperation(): void {
        this.aiOps.cancelAiOperation();
    }

    /** Submits the full problem statement refinement typed into the AI actions' prompt. */
    submitRefinement(): void {
        if (this.refineBlockedReason() || !this.refinementPrompt().trim() || !this.exercise()) {
            return;
        }
        this.aiOps.handleProblemStatementAction(this.exercise(), this.editableInstructions());
    }

    /**
     * Handles inline refinement request from editor selection.
     */
    onInlineRefinement(event: InlineRefinementEvent): void {
        if (this.isExerciseGenerationActionBlocked()) return;
        this.aiOps.onInlineRefinement(this.exercise(), this.editableInstructions(), event);
    }

    readonly totalLocationsCount = computed(() => this.sortedIssues().length);
    readonly showConsistencyIssuesToolbar = signal(false);

    get currentGlobalIndex(): number {
        const issues = this.sortedIssues();
        if (!this.selectedIssue()) {
            return 0;
        }
        const index = issues.findIndex((issue) => issue.threadId === this.selectedIssue()?.threadId);
        return index >= 0 ? index + 1 : 0;
    }

    toggleConsistencyIssuesToolbar() {
        this.showConsistencyIssuesToolbar.update((v) => !v);
        if (this.showConsistencyIssuesToolbar()) {
            this.jumpToSelectedIssue();
        }
    }

    /** Moves the editor to whatever {@link selectedIssue} currently resolves to, if anything. */
    private jumpToSelectedIssue(): void {
        const issue = this.selectedIssue();
        if (issue) {
            this.jumpToLocation(issue);
        }
    }

    /**
     * Navigates through consistency issues globally.
     * @param {number} step - Direction to navigate (1 for next, -1 for previous).
     */
    navigateGlobal(step: number): void {
        const issues = this.sortedIssues();
        if (!issues.length) {
            return;
        }

        let currentIndex = -1;
        if (this.selectedIssue()) {
            currentIndex = issues.findIndex((issue) => issue.threadId === this.selectedIssue()?.threadId);
        }

        let newIndex = currentIndex + step;
        if (newIndex >= issues.length) {
            newIndex = 0;
        } else if (newIndex < 0) {
            newIndex = issues.length - 1;
        }

        this.selectedIssue.set(issues[newIndex]);
        this.jumpToLocation(this.selectedIssue()!);
    }

    /**
     * Navigates to a review-thread location emitted by review comment widgets.
     */
    onNavigateToReviewCommentLocation(location: ReviewThreadLocation): void {
        if (location.threadId !== undefined) {
            const selectedIssue = this.sortedIssues().find((issue) => issue.threadId === location.threadId);
            if (selectedIssue) {
                this.selectedIssue.set(selectedIssue);
            }
        }
        this.navigateToLocation(location);
    }

    /**
     * Helper to perform the actual editor jump.
     */
    private jumpToLocation(issue: ConsistencyIssueNavigationIssue) {
        this.navigateToLocation({
            targetType: issue.targetType,
            filePath: issue.filePath,
            lineNumber: issue.lineNumber,
            auxiliaryRepositoryId: issue.auxiliaryRepositoryId,
        });
    }

    private mapConsistencyThreadToNavigationIssue(thread: CommentThread): ConsistencyIssueNavigationIssue | undefined {
        const content = this.extractConsistencyIssueContent(thread);
        if (!content) {
            return undefined;
        }

        return {
            threadId: thread.id,
            targetType: thread.targetType,
            filePath: thread.filePath ?? thread.initialFilePath ?? undefined,
            lineNumber: thread.lineNumber ?? thread.initialLineNumber,
            auxiliaryRepositoryId: thread.auxiliaryRepositoryId,
            severity: content.severity,
            category: content.category,
        };
    }

    private extractConsistencyIssueContent(thread: CommentThread): ConsistencyIssueCommentContent | undefined {
        const firstComment = getFirstCommentByCreatedDateThenId(thread.comments);
        if (!firstComment || firstComment.type !== CommentType.ConsistencyCheck) {
            return undefined;
        }

        const content = firstComment.content as CommentContent | undefined;
        if (!content || content.contentType !== ConsistencyIssueCommentContentContentTypeEnum.ConsistencyCheck) {
            return undefined;
        }

        return content;
    }

    private navigateToLocation(location: { targetType: CommentThreadLocationType; filePath?: string; lineNumber?: number; auxiliaryRepositoryId?: number }): void {
        if (location.targetType === CommentThreadLocationType.ProblemStatement) {
            const codeEditorContainer = this.codeEditorContainer()!;
            codeEditorContainer.selectedFile = codeEditorContainer.problemStatementIdentifier;
            if (location.lineNumber !== undefined) {
                this.editableInstructions()?.jumpToLine(location.lineNumber);
            }
            return;
        }

        if (!location.filePath) {
            return;
        }

        const selectedRepository = this.codeEditorContainer()?.selectedRepository();
        const switchesRepository =
            selectedRepository === undefined ||
            location.targetType !== mapRepositoryToThreadLocationType(selectedRepository) ||
            (location.targetType === CommentThreadLocationType.AuxiliaryRepo &&
                location.auxiliaryRepositoryId !== undefined &&
                this.selectedRepositoryId !== location.auxiliaryRepositoryId);
        if (switchesRepository && !this.canSwitchRepository()) return;

        this.lineJumpOnFileLoad = location.lineNumber;
        this.fileToJumpOn = location.filePath;
        this.repositorySwitchTarget = undefined;

        try {
            const codeEditorContainer = this.codeEditorContainer()!;
            switch (location.targetType) {
                case CommentThreadLocationType.TemplateRepo:
                    if (codeEditorContainer.selectedRepository() !== RepositoryType.TEMPLATE) {
                        this.repositorySwitchTarget = { repository: RepositoryType.TEMPLATE };
                        void this.selectTemplateParticipation();
                        return;
                    }
                    break;
                case CommentThreadLocationType.SolutionRepo:
                    if (codeEditorContainer.selectedRepository() !== RepositoryType.SOLUTION) {
                        this.repositorySwitchTarget = { repository: RepositoryType.SOLUTION };
                        void this.selectSolutionParticipation();
                        return;
                    }
                    break;
                case CommentThreadLocationType.TestRepo:
                    if (codeEditorContainer.selectedRepository() !== RepositoryType.TESTS) {
                        this.repositorySwitchTarget = { repository: RepositoryType.TESTS };
                        void this.selectTestRepository();
                        return;
                    }
                    break;
                case CommentThreadLocationType.AuxiliaryRepo: {
                    const auxiliaryRepositoryId = location.auxiliaryRepositoryId;
                    if (
                        auxiliaryRepositoryId !== undefined &&
                        (codeEditorContainer.selectedRepository() !== RepositoryType.AUXILIARY || this.selectedRepositoryId !== auxiliaryRepositoryId)
                    ) {
                        this.repositorySwitchTarget = { repository: RepositoryType.AUXILIARY, auxiliaryRepositoryId };
                        void this.selectAuxiliaryRepository(auxiliaryRepositoryId);
                        return;
                    }
                    break;
                }
                default:
            }
        } catch {
            this.alertService.error('artemisApp.hyperion.consistencyCheck.navigationFailed');
            this.repositorySwitchTarget = undefined;
            this.lineJumpOnFileLoad = undefined;
            this.fileToJumpOn = undefined;
            return;
        }

        // Trigger manual load if already in correct repo
        this.onEditorLoaded();
    }

    /**
     * Ensures the target file is loaded once the editor is ready.
     *
     * If the file is already selected (and no load event will fire),
     * the file-load handler is invoked directly. Otherwise, selecting
     * the file triggers the normal load workflow.
     */
    onEditorLoaded() {
        if (this.fileToJumpOn && !this.repositorySwitchTarget) {
            const codeEditorContainer = this.codeEditorContainer()!;
            // File already loaded, no file-load event will fire.
            // Jump directly without re-running file-sync load/rebind.
            if (codeEditorContainer.selectedFile === this.fileToJumpOn) {
                this.performDeferredLineJump(this.fileToJumpOn);
                return;
            }

            // Will load file and signal to fileLoad when finished loading
            codeEditorContainer.selectedFile = this.fileToJumpOn;
        }
    }

    onRepositoryFilesLoaded(): void {
        const target = this.repositorySwitchTarget;
        if (!target) {
            return;
        }

        const codeEditorContainer = this.codeEditorContainer()!;
        if (
            codeEditorContainer.selectedRepository() !== target.repository ||
            (target.repository === RepositoryType.AUXILIARY && this.selectedRepositoryId !== target.auxiliaryRepositoryId)
        ) {
            return;
        }

        this.repositorySwitchTarget = undefined;
        this.onEditorLoaded();
    }

    /**
     * Performs a deferred jump to a specific line after a file has finished loading.
     *
     * @param {string} fileName
     *        The name of the file that was just loaded.
     */
    onFileLoad(fileName: string) {
        this.onFileSyncLoad(fileName);
        this.performDeferredLineJump(fileName);
    }

    /**
     * Performs the pending line jump when the target file is currently active.
     *
     * @param fileName The file that is currently active/loaded.
     */
    private performDeferredLineJump(fileName: string): void {
        if (this.fileToJumpOn === fileName) {
            if (this.lineJumpOnFileLoad !== undefined) {
                this.codeEditorContainer()!.jumpToLine(this.lineJumpOnFileLoad);
            }
            this.lineJumpOnFileLoad = undefined;
            this.fileToJumpOn = undefined;
        }
    }

    onDiffLineChange(event: { ready: boolean; lineChange: LineChange }): void {
        this.aiOps.onDiffLineChange(event);
    }

    override onInstructionChanged(markdown: string) {
        super.onInstructionChanged(markdown);
        this.aiOps.currentProblemStatement.set(markdown);
    }
}
