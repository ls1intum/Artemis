import { HyperionStatusState } from 'app/hyperion/shared/status/hyperion-status.component';
import { HyperionRefinementPreviewComponent } from './hyperion-refinement-preview.component';
import { HyperionRunInputComponent } from './hyperion-run-input.component';
import { EMPTY, catchError, filter, merge, of, switchMap } from 'rxjs';
import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { TumAetUiCardComponent } from '@tumaet/ui-angular/card';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiMessageComponent, TumAetUiMessageSeverity } from '@tumaet/ui-angular/message';
import { TumAetUiPanelComponent } from '@tumaet/ui-angular/panel';

import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { getCourseId } from 'app/exercise/shared/entities/exercise/exercise.model';
import { HyperionGenerationActivityFacade } from 'app/hyperion/exercise-generation/hyperion-generation-activity.facade';
import { HyperionArtifactsComponent } from 'app/hyperion/exercise-generation/run/hyperion-artifacts.component';
import { TeachingReviewContext } from 'app/hyperion/exercise-generation/model/hyperion-teaching-review';
import { artifactFiles } from 'app/hyperion/exercise-generation/artifacts/hyperion-artifact-file';
import { HyperionRunHeaderComponent } from 'app/hyperion/exercise-generation/run/hyperion-run-header.component';
import { HyperionRunOutcomeCheck, HyperionRunOutcomeComponent, HyperionRunOutcomeView } from 'app/hyperion/exercise-generation/run/hyperion-run-outcome.component';
import { HyperionRunProgressComponent } from 'app/hyperion/exercise-generation/run/hyperion-run-progress.component';
import { HyperionRunUsageComponent } from 'app/hyperion/exercise-generation/run/hyperion-run-usage.component';
import { HYPERION_STAGE_COUNT, HyperionRunOutcome, runOutcome, stageLabelKey, stagePosition, stageStates } from 'app/hyperion/exercise-generation/model/hyperion-generation-stages';
import { activityView, awaitingApproval, formatClockTime, formatElapsed, isStalled } from 'app/hyperion/exercise-generation/model/hyperion-generation-activity';
import { serverTimeSignal } from 'app/hyperion/exercise-generation/hyperion-server-time.util';
import { HyperionRunAnnouncerService } from 'app/hyperion/exercise-generation/run/hyperion-run-announcer.service';
import { HyperionJobRegistryService } from 'app/hyperion/exercise-generation/state/hyperion-job-registry.service';
import { latestTerminalEvent } from 'app/hyperion/exercise-generation/hyperion-generation-activity.utils';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { RepositoryType } from 'app/programming/shared/code-editor/model/code-editor.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';

/** The status word shown next to the dot, and the dot state that goes with it. */
type RunStatus = 'queued' | 'running' | 'cancelling' | 'saved' | 'needsReview' | 'partial' | 'failed' | 'cancelled' | 'notStarted' | 'historyExpired' | 'unknown' | 'reverted';

const STATUS_DOT_STATE: Record<RunStatus, HyperionStatusState> = {
    reverted: 'success',
    queued: 'queued',
    running: 'running',
    cancelling: 'running',
    saved: 'success',
    needsReview: 'warning',
    partial: 'warning',
    failed: 'danger',
    cancelled: 'neutral',
    notStarted: 'neutral',
    historyExpired: 'neutral',
    unknown: 'unknown',
};

const OUTCOME_STATUS: Record<HyperionRunOutcome, RunStatus> = {
    saved: 'saved',
    needsReview: 'needsReview',
    partial: 'partial',
    failed: 'failed',
    cancelled: 'cancelled',
};

const OUTCOME_SEVERITY: Record<HyperionRunOutcome, TumAetUiMessageSeverity> = {
    saved: 'success',
    needsReview: 'warn',
    partial: 'warn',
    failed: 'error',
    cancelled: 'warn',
};

/** The `generation.outcome.*` key prefix for each outcome; the run page owns this so the copy stays in one place. */
const OUTCOME_COPY: Record<HyperionRunOutcome, string> = {
    saved: 'saved',
    needsReview: 'review',
    partial: 'partial',
    failed: 'failed',
    cancelled: 'cancelled',
};

/** Displays generation progress, retained artifacts, and the saved result. */
@Component({
    selector: 'jhi-hyperion-run-inspector',
    templateUrl: './hyperion-run-inspector.component.html',
    styleUrl: './hyperion-run-inspector.component.css',
    changeDetection: ChangeDetectionStrategy.OnPush,
    providers: [HyperionGenerationActivityFacade, HyperionRunAnnouncerService],
    imports: [
        TumAetUiDialogComponent,
        ArtemisTranslatePipe,
        TranslateDirective,
        HyperionArtifactsComponent,
        HyperionRunInputComponent,
        HyperionRefinementPreviewComponent,
        HyperionRunHeaderComponent,
        HyperionRunOutcomeComponent,
        HyperionRunProgressComponent,
        HyperionRunUsageComponent,
        TumAetUiButtonComponent,
        TumAetUiCardComponent,
        TumAetUiMessageComponent,
        TumAetUiPanelComponent,
    ],
})
export class HyperionRunInspectorComponent {
    private readonly translateService = inject(TranslateService);
    private readonly announcer = inject(HyperionRunAnnouncerService);
    private readonly facade = inject(HyperionGenerationActivityFacade);
    private readonly registry = inject(HyperionJobRegistryService);
    private readonly programmingExerciseService = inject(ProgrammingExerciseService);
    readonly inspectedExerciseId = input.required<number>();
    readonly showStepCounter = input(true);
    readonly inspectedRunId = input<string>();
    protected readonly runId = this.inspectedRunId;
    protected readonly variant = computed(() => this.facade.run()?.kind === 'VARIANT');
    protected readonly jobId = this.facade.jobId;
    protected readonly canRevert = this.facade.canRevert;
    protected readonly reverting = this.facade.reverting;
    protected readonly reverted = this.facade.reverted;
    protected readonly confirmRevertVisible = this.facade.confirmRevertVisible;
    protected readonly revertPartialRepositories = this.facade.revertPartialRepositories;
    protected readonly undoKey = computed(() => (this.facade.effectiveRevertMode() === 'ADAPT' ? 'undoAdaptation' : 'undoGeneration'));

    /** The canonical exercise is loaded for the inspected ID, never inherited from the host route. */
    private readonly refreshedExercise = signal<ProgrammingExercise | undefined>(undefined);
    protected readonly exerciseId = this.inspectedExerciseId;
    protected readonly exercise = this.refreshedExercise.asReadonly();
    protected readonly courseId = computed(() => getCourseId(this.exercise()));

    protected readonly events = this.facade.events;
    protected readonly fileChanges = this.facade.fileChanges;
    protected readonly running = this.facade.running;
    protected readonly statusLoading = this.facade.statusLoading;
    protected readonly statusLoadFailed = this.facade.statusLoadFailed;
    protected readonly ownedByCaller = this.facade.ownedByCaller;
    protected readonly cancelRequested = this.facade.cancelRequested;
    protected readonly runInput = this.facade.input;
    protected readonly specDocument = this.facade.specDocument;
    protected readonly repairRound = this.facade.repairRound;
    /**
     * What the run has spent, or `undefined` when nothing may honestly be shown.
     *
     * Owner-only, and absent rather than zeroed: an instructor watching someone else's run gets no spend figures at
     * all, because the server withholds them and an empty meter would read as a run that cost nothing.
     */
    protected readonly spend = this.facade.spend;

    protected readonly outcome = computed(() => runOutcome(this.events()));
    protected readonly terminal = computed(() => this.outcome() !== undefined || (!!this.facade.run() && !this.running()));
    // A design alone also counts as retained material. Review starts only after the worker publishes a mechanically verified snapshot.
    protected readonly previewExerciseId = computed(() =>
        this.running() && !this.terminal() && this.ownedByCaller() && this.facade.artifactsRetained() && this.events().some((event) => event.phase === 'REVIEWING')
            ? this.exerciseId()
            : undefined,
    );
    protected readonly stages = computed(() => stageStates(this.events(), this.outcome()));
    /** `Step 2 of 5`, from position in the fixed five stages rather than from completion, so it never walks backwards. */
    protected readonly stepPosition = computed(() => stagePosition(this.stages()));
    protected readonly stepTotal = HYPERION_STAGE_COUNT;
    protected readonly fileCount = computed(() => artifactFiles(this.fileChanges()).length);
    /**
     * Whether the page can still reach the server.
     *
     * The stall wording promises the run is "still connected", so the promise is withdrawn the moment the status check
     * itself starts failing - at which point the page reports a lost connection instead, in its own words.
     */
    protected readonly connected = computed(() => !this.statusLoadFailed());
    /** What the agent is doing, rendered inside the ladder under the stage that is running. */
    protected readonly activityView = computed(() => activityView(this.events(), this.outcome(), this.fileChanges()));
    /** The newest thing the server said, shown under the stage it belongs to. */
    protected readonly liveMessage = computed(() => this.events().findLast((event) => event.message)?.message);

    private readonly terminalEvent = computed(() => latestTerminalEvent(this.events()));

    protected readonly status = computed<RunStatus>(() => {
        if (this.reverted()) return 'reverted';
        const outcome = this.outcome();
        if (outcome) {
            return OUTCOME_STATUS[outcome];
        }
        if (this.cancelRequested()) {
            return 'cancelling';
        }
        if (this.running()) {
            // Another instructor's run streams no events to this reader, yet it is running, not waiting to start.
            return this.events().length > 0 || !this.ownedByCaller() ? 'running' : 'queued';
        }
        if (this.historyExpired()) return 'historyExpired';
        if (this.facade.run() && !this.running()) return 'unknown';
        if (this.facade.jobId() !== undefined) {
            return 'queued';
        }
        // "Nothing has run" and "we could not find out" are different facts, and only the second is a problem the
        // instructor might act on. Reporting the first as `unknown` made an untouched exercise read as a broken one.
        return this.statusLoadFailed() ? 'unknown' : 'notStarted';
    });

    protected readonly statusDotState = computed(() => STATUS_DOT_STATE[this.status()]);
    protected readonly statusLabelKey = computed(() => `artemisApp.hyperion.generation.status.${this.status()}`);

    /** The run's exercise in words: `Java · Gradle · Medium`, every part a translation key. */
    protected readonly metaLabelKeys = computed(() => {
        const exercise = this.exercise();
        return [
            exercise?.programmingLanguage ? `artemisApp.ProgrammingLanguage.${exercise.programmingLanguage}` : undefined,
            exercise?.projectType ? `artemisApp.programmingExercise.projectTypes.${exercise.projectType}` : undefined,
            exercise?.difficulty ? `artemisApp.exercise.${exercise.difficulty.toLowerCase()}` : undefined,
        ].filter((key): key is string => key !== undefined);
    });

    protected readonly startedAt = computed(() => this.events().find((event) => event.type === 'STARTED')?.timestamp ?? this.facade.run()?.startedAt);
    protected readonly endedAt = computed(() => this.terminalEvent()?.timestamp);

    /** Nothing has ever run for this exercise: no job, and no outstanding or failed status check to explain why. */
    protected readonly notStarted = computed(() => this.facade.jobId() === undefined && !this.statusLoading() && !this.statusLoadFailed());

    /** An authoritative idle response can retain undo metadata after its replay events expire. */
    protected readonly historyExpired = computed(
        () => this.jobId() !== undefined && !this.facade.run() && !this.running() && this.events().length === 0 && !this.statusLoading() && !this.statusLoadFailed(),
    );
    protected readonly idleTitleKey = computed(() => `artemisApp.hyperion.generation.run.${this.historyExpired() ? 'historyExpiredTitle' : 'notStartedTitle'}`);
    protected readonly idleHintKey = computed(() => `artemisApp.hyperion.generation.run.${this.historyExpired() ? 'historyExpiredHint' : 'notStartedHint'}`);

    protected readonly awaitingApproval = computed(() => this.cancelAvailable() && !this.cancelRequested() && awaitingApproval(this.events()));
    protected readonly cancelAvailable = computed(() => !this.terminal() && this.running() && this.ownedByCaller() && this.facade.cancellable());
    /** How long a finished run took, for the folded stage strip. Static: a terminal run has no clock left to tick. */
    protected readonly runDuration = computed(() => {
        const startedAt = this.startedAt();
        const endedAt = this.endedAt();
        if (!startedAt || !endedAt) {
            return undefined;
        }
        const seconds = Math.max(0, Math.floor((Date.parse(endedAt) - Date.parse(startedAt)) / 1000));
        return Number.isFinite(seconds) ? formatElapsed(seconds) : undefined;
    });

    protected readonly stageStripHeaderKey = computed(() =>
        this.runDuration() ? 'artemisApp.hyperion.generation.run.stageStripWithDuration' : 'artemisApp.hyperion.generation.run.stageStrip',
    );
    protected readonly stageStripHeaderParams = computed(() => ({ total: this.stepTotal, duration: this.runDuration() }));

    /** When the page last heard anything at all, so stale data on screen is marked as stale rather than passed off as current. */
    protected readonly lastUpdateTime = computed(() => formatClockTime(this.events().at(-1)?.timestamp));

    protected readonly adapting = computed(() => this.facade.mode() === 'ADAPT');

    protected readonly exerciseLink = computed(() => {
        const courseId = this.courseId();
        const exerciseId = this.exerciseId();
        if (courseId === undefined || exerciseId === undefined) return undefined;
        const group = this.exercise()?.exerciseGroup;
        if (group) {
            return group.id !== undefined && group.exam?.id !== undefined
                ? ['/course-management', courseId, 'exams', group.exam.id, 'exercise-groups', group.id, 'programming-exercises', exerciseId]
                : undefined;
        }
        return ['/course-management', courseId, 'programming-exercises', exerciseId];
    });

    protected readonly editorLink = computed(() => {
        const exerciseLink = this.exerciseLink();
        const participationId = this.exercise()?.templateParticipation?.id;
        return exerciseLink && participationId !== undefined ? [...exerciseLink, 'code-editor', RepositoryType.TEMPLATE, participationId] : undefined;
    });

    /** Whether the run completed a save, rather than only producing working files. */
    protected readonly savedToExercise = computed(() => this.terminalEvent()?.liveExerciseChanged === true);

    protected readonly teachingContext = computed<TeachingReviewContext | undefined>(() => {
        const jobId = this.jobId();
        const brief = this.runInput()?.prompt?.trim();
        const event = this.terminalEvent();
        if (!this.ownedByCaller() || !this.exercise()?.isAtLeastEditor || this.facade.mode() !== 'GENERATE' || this.variant() || !jobId || !brief) return undefined;
        if (
            this.running() ||
            this.reverted() ||
            this.revertPartialRepositories() ||
            !this.savedToExercise() ||
            event?.type !== 'DONE' ||
            (event.completionStatus !== 'SUCCESS' && event.completionStatus !== 'NEEDS_REVIEW')
        )
            return undefined;

        const exerciseLink = this.exerciseLink();
        return {
            jobId,
            brief,
            exerciseId: this.exerciseId(),
            versionId: event.verdict?.mechanicallyVerified && this.facade.artifactsRetained() ? event.savedExerciseVersionId : undefined,
            editLink: exerciseLink && !this.exercise()?.exerciseGroup ? [...exerciseLink, 'edit'] : undefined,
        };
    });

    protected readonly outcomeView = computed<HyperionRunOutcomeView | undefined>(() => {
        const outcome = this.outcome();
        if (!outcome) {
            return undefined;
        }
        const terminal = this.terminalEvent();
        const verdict = this.facade.verdict();
        const checks: HyperionRunOutcomeCheck[] = verdict
            ? [
                  { labelKey: `artemisApp.hyperion.generation.verdict.${verdict.solutionPassed ? 'solutionPasses' : 'solutionFails'}`, passed: verdict.solutionPassed },
                  { labelKey: `artemisApp.hyperion.generation.verdict.${verdict.templateFailed ? 'templateFails' : 'templatePasses'}`, passed: verdict.templateFailed },
                  {
                      labelKey: `artemisApp.hyperion.generation.verdict.${verdict.mechanicallyVerified ? 'consistencyPassed' : 'consistencyFailed'}`,
                      passed: verdict.mechanicallyVerified,
                  },
              ]
            : [];
        const copy = OUTCOME_COPY[outcome];
        return {
            severity: OUTCOME_SEVERITY[outcome],
            titleKey: `artemisApp.hyperion.generation.outcome.${copy}Title`,
            bodyKey: `artemisApp.hyperion.generation.outcome.${copy}Body`,
            terminationReasonKey:
                (outcome === 'failed' || outcome === 'cancelled') && terminal?.terminationReason
                    ? `artemisApp.hyperion.generation.terminationReason.${
                          outcome === 'failed' && terminal.terminationReason === 'RUN_FAILED' && this.facade.accountingState() === 'INCOMPLETE'
                              ? 'ACCOUNTING_INCOMPLETE'
                              : terminal.terminationReason
                      }`
                    : undefined,
            checks,
            testCountKey: verdict ? (verdict.testCount === 1 ? 'artemisApp.hyperion.generation.verdict.oneTest' : 'artemisApp.hyperion.generation.verdict.tests') : undefined,
            testCountParams: verdict ? { count: verdict.testCount } : undefined,
            verifiedExamples: verdict?.mechanicallyVerified ? verdict.verifiedExamples : undefined,
            // Only the server knows whether a candidate survived: a run whose sandbox died before its work was copied
            // out has nothing to inspect, and telling the instructor otherwise sends them looking for files that are gone.
            retained: !this.savedToExercise() && this.facade.artifactsRetained(),
            nothingRetained: !this.savedToExercise() && !this.facade.artifactsRetained(),
            // The server's own prose is English and technical; it belongs behind the disclosure, never in the headline.
            serverMessages: [...(terminal?.message ? [terminal.message] : []), ...(verdict?.reasons ?? [])],
            // Diagnostic rather than a figure: the model name belongs in the log, not on the surface reporting spend.
            models: this.spend()?.models ?? [],
            events: this.events(),
        };
    });

    private readonly now = serverTimeSignal();

    /**
     * The one thing worth interrupting a screen-reader user for, or nothing.
     *
     * Three triggers and no others - a stage change, entering the stalled state, a terminal outcome - each with a
     * stable identity so the announcement is made on entering the state rather than repeated while it lasts. The
     * elapsed clock, the counters and the per-file events are deliberately absent: a value that updates once a second
     * is not a status message.
     */
    private readonly announcement = computed<{ id: string; message: string } | undefined>(() => {
        const outcome = this.outcome();
        if (outcome) {
            return { id: `terminal:${outcome}`, message: this.translateService.instant(`artemisApp.hyperion.generation.outcome.${OUTCOME_COPY[outcome]}Title`) };
        }
        const liveness = this.activityView().liveness;
        if (isStalled(liveness, this.now())) {
            const minutes = Math.round(liveness!.stalledAfterMs / 60_000);
            const key = this.connected() ? 'artemisApp.hyperion.generation.run.stalledAnnouncement' : 'artemisApp.hyperion.generation.run.stalledOfflineAnnouncement';
            return { id: 'stalled', message: this.translateService.instant(key, { minutes }) };
        }
        const current = this.stages().find((stage) => stage.state === 'current');
        const position = this.stepPosition();
        if (!current || position === undefined) {
            return undefined;
        }
        return {
            id: `stage:${current.key}`,
            message: this.translateService.instant('artemisApp.hyperion.generation.run.stageAnnouncement', {
                position,
                total: this.stepTotal,
                stage: this.translateService.instant(stageLabelKey(current.key, this.adapting())),
            }),
        };
    });

    constructor() {
        this.facade.connect({ exerciseId: this.exerciseId, runId: this.runId, refreshingEditor: signal(false) });
        effect(() => {
            const announcement = this.announcement();
            if (announcement) {
                untracked(() => this.announcer.announce(announcement.id, announcement.message));
            }
        });

        // Opening the run page is what "seeing" a finished run means, so the navbar badge clears here.
        effect(() => {
            const jobId = this.facade.jobId();
            if (jobId && this.terminal()) {
                // Track the registry read too: its REST reconciliation may finish after this page receives the terminal stream event.
                this.registry.markSeen(jobId);
            }
        });

        // Initial inspection, save, and undo share one latest-response boundary for this exercise.
        effect((onCleanup) => {
            const exerciseId = this.exerciseId();
            this.refreshedExercise.set(undefined);
            if (exerciseId === undefined) return;
            const subscription = merge(of(undefined), this.facade.generationCompleted.pipe(filter((event) => event.liveExerciseChanged === true)), this.facade.generationReverted)
                .pipe(
                    switchMap(() =>
                        this.programmingExerciseService.find(exerciseId).pipe(
                            // Keep later refreshes available after a failed read; the artifacts panel reports load failures.
                            catchError(() => EMPTY),
                        ),
                    ),
                )
                .subscribe(({ body }) => this.refreshedExercise.set(body ?? undefined));
            onCleanup(() => subscription.unsubscribe());
        });
    }

    protected confirmRevert(): void {
        this.facade.confirmRevert();
    }

    protected acceptRevert(): void {
        this.facade.acceptRevert();
    }

    protected dismissRevert(): void {
        this.facade.dismissRevert();
    }

    protected cancel(target?: { exerciseId: number; jobId: string }): void {
        this.facade.cancel(target);
    }

    protected retryStatus(): void {
        this.facade.retryStatus();
    }
}
