import { Component, effect, inject, input, signal } from '@angular/core';
import { Subscription } from 'rxjs';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ProgrammingExerciseService, TestRepositoryPush } from 'app/programming/manage/services/programming-exercise.service';

@Component({
    selector: 'jhi-test-repository-push-history',
    templateUrl: './test-repository-push-history.component.html',
    imports: [ArtemisDatePipe, ArtemisTranslatePipe, TumAetUiButtonDirective],
})
export class TestRepositoryPushHistoryComponent {
    private readonly service = inject(ProgrammingExerciseService);
    readonly exerciseId = input.required<number>();
    protected readonly expanded = signal(false);
    protected readonly loading = signal(false);
    protected readonly failed = signal(false);
    protected readonly entries = signal<TestRepositoryPush[]>([]);
    protected readonly nextBeforeId = signal<number | undefined>(undefined);
    protected readonly prefix = 'artemisApp.programmingExercise.testsHistory.';
    private request?: Subscription;

    constructor() {
        effect((onCleanup) => {
            this.exerciseId();
            this.expanded.set(false);
            this.entries.set([]);
            this.nextBeforeId.set(undefined);
            onCleanup(() => this.request?.unsubscribe());
        });
    }

    protected toggle() {
        this.expanded.update((open) => !open);
        if (this.expanded()) {
            this.load();
        } else {
            this.request?.unsubscribe();
        }
    }

    protected load(beforeId?: number) {
        this.failed.set(false);
        this.loading.set(true);
        if (!beforeId) {
            this.entries.set([]);
            this.nextBeforeId.set(undefined);
        }
        this.request = this.service.getTestRepositoryPushes(this.exerciseId(), beforeId).subscribe({
            next: (page) => {
                this.entries.update((existing) => existing.concat(page.entries ?? []));
                this.nextBeforeId.set(page.nextBeforeId);
                this.loading.set(false);
            },
            error: () => {
                this.failed.set(true);
                this.loading.set(false);
            },
        });
    }
}
