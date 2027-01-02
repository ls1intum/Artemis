import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, input, linkedSignal, output } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { DatePipe } from '@angular/common';
import { DiffMatchPatch, DiffOperation } from 'diff-match-patch-typescript';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { HyperionExerciseGenerationApi } from 'app/openapi/api/hyperion-exercise-generation-api';
import { getRefinementPreviewResource } from 'app/openapi/api/hyperion-exercise-generation-resources';
import { serverTimeSignal } from '../hyperion-server-time.util';

/** The instructor approves a server-held revision. Files displayed here are never submitted for persistence. */
@Component({
    selector: 'jhi-hyperion-refinement-preview',
    templateUrl: './hyperion-refinement-preview.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [ArtemisTranslatePipe, DatePipe, TranslateDirective, TumAetUiButtonComponent],
})
export class HyperionRefinementPreviewComponent {
    private readonly api = inject(HyperionExerciseGenerationApi);
    private readonly destroyRef = inject(DestroyRef);
    readonly exerciseId = input.required<number>();
    readonly jobId = input.required<string>();
    readonly cancelled = output<{ exerciseId: number; jobId: string }>();

    private readonly now = serverTimeSignal();
    protected readonly response = getRefinementPreviewResource(this.exerciseId, this.jobId);
    protected readonly proposal = computed(() => {
        const preview = this.response.hasValue() ? this.response.value() : undefined;
        return preview?.jobId === this.jobId() && preview.changes.length && Date.parse(preview.expiresAt) > this.now() ? preview : undefined;
    });
    protected readonly selection = linkedSignal({ source: this.proposal, computation: () => 0 });
    protected readonly current = computed(() => this.proposal()?.changes[this.selection()]);
    protected readonly operation = DiffOperation;
    protected readonly changes = computed(() => {
        const file = this.current();
        if (!file) return [];
        const differ = new DiffMatchPatch();
        const edits = differ.diff_main(file.before ?? '', file.after ?? '');
        differ.diff_cleanupSemantic(edits);
        return edits;
    });
    protected readonly state = linkedSignal({ source: this.jobId, computation: (): 'idle' | 'pending' | 'accepted' | 'failed' => 'idle' });

    protected approve(): void {
        const proposal = this.proposal();
        if (!proposal || this.state() !== 'idle') return;
        const exercise = this.exerciseId();
        this.state.set('pending');
        this.api
            .approveRefinement(exercise, proposal.jobId, proposal.digest)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: () => {
                    if (this.jobId() === proposal.jobId) this.state.set('accepted');
                },
                error: () => {
                    if (this.jobId() === proposal.jobId) this.state.set('failed');
                },
            });
    }
}
