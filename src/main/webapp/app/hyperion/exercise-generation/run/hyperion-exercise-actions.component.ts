import { ExerciseReviewCountsService } from '../review/exercise-review-counts.service';
import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable, toSignal } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';
import { catchError, exhaustMap, finalize, merge, of, startWith, switchMap, take, timer } from 'rxjs';
import { MODULE_FEATURE_HYPERION_EXERCISE_GENERATION } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';
import { CodeEditorAiActionsComponent } from 'app/hyperion/code-editor/ai-actions/code-editor-ai-actions.component';
import { HyperionEditorAction } from 'app/hyperion/code-editor/ai-actions/hyperion-editor-action';
import { ExerciseVariantAiModalWizardComponent } from 'app/hyperion/variants/exercise-variant-ai-modal-wizard.component';
import { variantGenerationBlocker } from 'app/hyperion/variants/exercise-variant-ai-modal.utils';
import { RepositoryType } from 'app/programming/shared/code-editor/model/code-editor.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { GenerationCapabilityRequestsService } from '../generation-capability-requests.service';
import { HyperionExerciseGenerationService } from '../hyperion-exercise-generation.service';
import { hasSupportedProgrammingConfiguration, programmingConfigurationBlocker } from '../hyperion-generation-capabilities';
import { HYPERION_GENERATION_BLOCKER_KEY, hyperionGenerationBlocker, usesCanonicalProblemStatementSync } from '../hyperion-generation-support';
import { runOutcome } from '../model/hyperion-generation-stages';
import { HyperionJobRegistryService, isTerminalHyperionJobStatus } from '../state/hyperion-job-registry.service';

/** Shared by programming exercise rows and the detail header. Editor operations use the editor's live checks. */
@Component({
    selector: 'jhi-hyperion-exercise-actions',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [CodeEditorAiActionsComponent, ExerciseVariantAiModalWizardComponent],
    template: `
        <jhi-code-editor-ai-actions
            [inEditor]="false"
            [reviewExerciseId]="exercise().id"
            [reviewCourseId]="courseId()"
            [openThreads]="reviewCounts()?.get(exercise().id!)"
            [progressLink]="progressLink()"
            [progressRunning]="!!run()?.running"
            [runOutcome]="run()?.outcome"
            (progressRequested)="openProgress()"
            [adaptOffered]="generationOffered()"
            [adaptUnavailableReason]="adaptBlocker()"
            (adaptRequested)="openEditor('adapt')"
            [variantOffered]="generationOffered() || (!listRow() && generationEnabled)"
            [variantBlockedReason]="variantBlocker()"
            (variantRequested)="openAiVariantWizard()"
            [refineBlockedReason]="runningReason()"
            [consistencyBlockedReason]="runningReason()"
            (refinementRequested)="openEditor('refine')"
            (consistencyRequested)="openEditor('check')"
        />
        @if (aiVariantModalVisible()) {
            <jhi-exercise-variant-ai-modal-wizard [(visible)]="aiVariantModalVisible" [sourceExercise]="exercise()" [courseId]="courseId()" />
        }
    `,
})
export class HyperionExerciseActionsComponent {
    private readonly summaries = inject(ExerciseReviewCountsService, { optional: true });
    private readonly service = inject(HyperionExerciseGenerationService);
    private readonly registry = inject(HyperionJobRegistryService);
    private readonly router = inject(Router);
    private readonly serverDate = inject(ArtemisServerDateService);
    private readonly destroyRef = inject(DestroyRef);
    private readonly alertService = inject(AlertService);
    private readonly capabilityRequests = inject(GenerationCapabilityRequestsService);
    protected readonly generationEnabled = inject(ProfileService).isModuleFeatureActive(MODULE_FEATURE_HYPERION_EXERCISE_GENERATION);

    readonly exercise = input.required<ProgrammingExercise>();
    readonly courseId = input.required<number>();
    readonly listRow = input(false);
    protected readonly reviewCounts = toSignal(toObservable(this.courseId).pipe(switchMap((courseId) => this.summaries?.forCourse(courseId) ?? of(undefined))));
    protected readonly variantPreflightPending = signal(false);
    protected readonly aiVariantModalVisible = signal(false);
    protected readonly generationOffered = computed(() => this.generationEnabled && !!this.exercise().isAtLeastEditor && hasSupportedProgrammingConfiguration(this.exercise()));
    protected readonly variantBlocker = computed(() => {
        const reason = programmingConfigurationBlocker(this.exercise());
        if (reason) return HYPERION_GENERATION_BLOCKER_KEY + reason;
        return this.variantPreflightPending() ? HYPERION_GENERATION_BLOCKER_KEY + 'capabilitiesLoading' : undefined;
    });
    protected readonly adaptBlocker = computed(() => {
        const reason = hyperionGenerationBlocker(this.exercise(), this.serverDate.now().valueOf());
        return reason && HYPERION_GENERATION_BLOCKER_KEY + reason;
    });
    protected readonly runningReason = computed(() => (this.run()?.running ? 'artemisApp.review.adaptExercise.runInProgress' : undefined));

    // Only the detail page subscribes to exercise-specific state, including runs by another editor.
    private readonly exerciseId = computed(() => (!this.listRow() && usesCanonicalProblemStatementSync(this.exercise(), this.generationEnabled) ? this.exercise().id : undefined));
    private readonly status = toSignal(
        toObservable(this.exerciseId).pipe(
            switchMap((id) =>
                id === undefined
                    ? of(undefined)
                    : merge(timer(30_000, 30_000), this.service.subscribeToExerciseState(id)).pipe(
                          startWith(undefined),
                          exhaustMap(() => this.service.getStatus(id).pipe(catchError(() => of(undefined)))),
                          startWith(undefined),
                      ),
            ),
        ),
    );

    protected readonly run = computed(() => {
        if (this.listRow()) {
            if (!usesCanonicalProblemStatementSync(this.exercise(), this.generationEnabled)) return undefined;
            // The caller's job registry is already sorted newest first. Never poll for every row in the table.
            const entry = this.registry.entries().find((item) => item.courseId === this.courseId() && item.exerciseId === this.exercise().id);
            if (!entry) return undefined;
            const terminal = isTerminalHyperionJobStatus(entry.status);
            return { id: entry.jobId, running: !terminal, outcome: terminal ? entry.status : undefined };
        }
        const status = this.status();
        if (!status?.jobId) return undefined;
        return {
            id: status.ownedByCaller ? status.jobId : 'latest',
            running: status.running,
            outcome: status.running ? undefined : (runOutcome(status.events ?? []) ?? 'unknown'),
        };
    });
    protected readonly progressLink = computed(() => {
        const run = this.run();
        return run ? this.router.createUrlTree([], { queryParams: { aiRun: 'authoring:' + this.exercise().id + ':' + run.id }, queryParamsHandling: 'merge' }) : undefined;
    });

    protected openProgress(): void {
        const link = this.progressLink();
        if (link) void this.router.navigateByUrl(link);
    }

    protected openEditor(action: HyperionEditorAction['action']): void {
        const id = this.exercise().id;
        if (!id || !this.exercise().isAtLeastEditor) return;

        // A list row knows only the caller's runs. Check the latest save on click, including another editor's work.
        const current = this.status();
        const status = current === undefined && usesCanonicalProblemStatementSync(this.exercise(), this.generationEnabled) ? this.service.getStatus(id) : of(current);
        status.pipe(take(1), takeUntilDestroyed(this.destroyRef)).subscribe({
            next: (run) => {
                if (this.exercise().id !== id || !this.exercise().isAtLeastEditor) return;
                if (run?.running) {
                    this.alertService.warning('artemisApp.review.adaptExercise.runInProgress');
                    return;
                }
                void this.router.navigate(['/course-management', this.courseId(), 'programming-exercises', id, 'code-editor', RepositoryType.TEMPLATE, -1], {
                    info: new HyperionEditorAction(id, action, run?.jobId),
                });
            },
            error: () => this.alertService.warning('artemisApp.hyperion.generation.run.statusUnavailable'),
        });
    }

    protected openAiVariantWizard(): void {
        const exercise = this.exercise();
        if (!exercise.id || !this.generationOffered() || this.variantPreflightPending() || this.aiVariantModalVisible()) return;

        this.variantPreflightPending.set(true);
        this.capabilityRequests
            .describe(exercise.id)
            .pipe(
                take(1),
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.variantPreflightPending.set(false)),
            )
            .subscribe({
                next: (capabilities) => {
                    if (this.exercise().id !== exercise.id || !this.generationOffered()) return;
                    const blocker = variantGenerationBlocker(this.exercise(), capabilities);
                    if (blocker) this.alertService.warning(blocker);
                    else this.aiVariantModalVisible.set(true);
                },
                error: () => {
                    if (this.exercise().id === exercise.id && this.generationOffered()) {
                        this.alertService.warning('artemisApp.hyperion.generation.blocker.capabilitiesUnavailable');
                    }
                },
            });
    }
}
