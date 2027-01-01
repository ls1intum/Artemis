import { ChangeDetectionStrategy, Component, effect, inject, input, model, signal, untracked } from '@angular/core';
import { AlertService } from 'app/foundation/service/alert.service';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { getCourseId } from 'app/exercise/shared/entities/exercise/exercise.model';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { RouterLink } from '@angular/router';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { ConsistencyCheckApi } from 'app/openapi/api/consistency-check-api';
import { ConsistencyError } from 'app/openapi/model/consistency-error';

/** An inconsistency with the course that its table row links to. */
interface Inconsistency extends ConsistencyError {
    programmingExerciseCourseId?: number;
}

@Component({
    selector: 'jhi-consistency-check',
    templateUrl: './consistency-check.component.html',
    imports: [
        TranslateDirective,
        FaIconComponent,
        RouterLink,
        ArtemisTranslatePipe,
        TumAetUiDialogComponent,
        TumAetUiProgressSpinnerComponent,
        TumAetUiTableDirective,
        TumAetUiTableLayoutComponent,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ConsistencyCheckComponent {
    private readonly consistencyCheckApi = inject(ConsistencyCheckApi);
    private readonly alertService = inject(AlertService);

    /** Two-way visibility, driven by the parent. */
    readonly visible = model<boolean>(false);
    /** The programming exercises whose consistency should be checked. */
    readonly exercisesToCheck = input<ProgrammingExercise[]>([]);

    readonly inconsistencies = signal<Inconsistency[]>([]);
    readonly isLoading = signal(true);

    // Icons
    faTimes = faTimes;
    faCheck = faCheck;

    constructor() {
        // Run the check on each open, not just once in ngOnInit; untracked so a mid-open change doesn't re-trigger.
        effect(() => {
            if (this.visible()) {
                untracked(() => this.runCheck());
            }
        });
    }

    private runCheck(): void {
        this.inconsistencies.set([]);
        this.isLoading.set(true);
        const exercisesToCheck = this.exercisesToCheck();
        if (exercisesToCheck.length === 0) {
            this.isLoading.set(false);
            return;
        }
        let exercisesRemaining = exercisesToCheck.length;
        exercisesToCheck.forEach((exercise) => {
            const course = getCourseId(exercise);
            this.consistencyCheckApi.checkConsistencyOfProgrammingExercise(exercise.id!).subscribe({
                next: (inconsistencies) => {
                    const updatedInconsistencies = this.inconsistencies().concat(inconsistencies);
                    updatedInconsistencies.forEach((inconsistency) => (inconsistency.programmingExerciseCourseId = course || undefined));
                    this.inconsistencies.set(updatedInconsistencies);
                    if (--exercisesRemaining === 0) {
                        this.isLoading.set(false);
                    }
                },
                error: (err) => {
                    this.alertService.error(err);
                    this.isLoading.set(false);
                },
            });
        });
    }

    closeModal() {
        this.visible.set(false);
    }
}
