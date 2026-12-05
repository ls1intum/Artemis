import { Component, computed, effect, inject, input, signal, viewChild } from '@angular/core';
import { FeatureToggle } from 'app/foundation/feature-toggle/feature-toggle.service';
import { faBackward } from '@fortawesome/free-solid-svg-icons/faBackward';
import { getCourseFromExercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { ProgrammingExerciseParticipationService } from 'app/programming/manage/services/programming-exercise-participation.service';
import { InitializationState } from 'app/exercise/shared/entities/participation/participation.model';
import { repositoryDeadlinePassed } from 'app/programming/shared/utils/repository-deadline';
import { finalize } from 'rxjs/operators';
import { AlertService } from 'app/foundation/service/alert.service';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiPopoverComponent, TumAetUiPopoverTriggerDirective } from '@tumaet/ui-angular/popover';
import { FormsModule } from '@angular/forms';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ConfirmEntityNameComponent } from 'app/shared-ui/confirm-entity-name/confirm-entity-name.component';
import { ExerciseActionButtonComponent } from 'app/shared-ui/components/buttons/exercise-action-button/exercise-action-button.component';
import { FeatureToggleDirective } from 'app/foundation/feature-toggle/feature-toggle.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

@Component({
    selector: 'jhi-reset-repo-button',
    templateUrl: './reset-repo-button.component.html',
    styleUrls: ['./reset-repo-button.component.css'],
    imports: [
        ExerciseActionButtonComponent,
        FeatureToggleDirective,
        TumAetUiPopoverComponent,
        TumAetUiPopoverTriggerDirective,
        TumAetUiButtonDirective,
        FormsModule,
        TranslateDirective,
        ConfirmEntityNameComponent,
        ArtemisTranslatePipe,
    ],
})
export class ResetRepoButtonComponent {
    private readonly clock = inject(ArtemisServerDateService);
    private programmingExerciseParticipationService = inject(ProgrammingExerciseParticipationService);
    private alertService = inject(AlertService);

    readonly FeatureToggle = FeatureToggle;

    readonly exercise = input.required<ProgrammingExercise>();
    readonly participation = input.required<StudentParticipation>();
    readonly gradedParticipation = input<StudentParticipation>();
    readonly smallButtons = input.required<boolean>();

    readonly popover = viewChild<TumAetUiPopoverComponent>('resetPopover');

    private readonly deadline = computed(() => {
        const participation = this.participation();
        const exercise = this.exercise();
        const courseEnd = getCourseFromExercise(exercise)?.endDate;
        return participation.testRun ? courseEnd : (participation.individualDueDate ?? exercise.dueDate ?? courseEnd);
    });
    private readonly deadlinePassed = repositoryDeadlinePassed(this.deadline);
    private readonly practiceWindowStarted = repositoryDeadlinePassed(() => {
        const due = this.exercise().dueDate;
        if (!this.participation().testRun || !due) {
            return undefined;
        }
        const extension = this.gradedParticipation()?.individualDueDate;
        return extension && extension.isAfter(due) ? extension : due;
    });
    readonly resettableId = computed(() => {
        const participation = this.participation();
        if (participation.initializationState !== InitializationState.INITIALIZED || this.deadlinePassed() || (participation.testRun && !this.practiceWindowStarted())) {
            return undefined;
        }
        return participation.id;
    });
    readonly gradedSourceId = computed(() => (this.participation().testRun ? this.gradedParticipation()?.id : undefined));
    readonly isLoading = signal(false);
    readonly faBackward = faBackward;
    protected readonly confirmationId = signal<number | undefined>(undefined);

    constructor() {
        effect(() => {
            const confirmed = this.confirmationId();
            if (confirmed !== undefined && confirmed !== this.resettableId()) {
                this.confirmationId.set(undefined);
                this.popover()?.close();
            }
        });
    }

    resetRepository(gradedParticipationId?: number) {
        const participationId = this.resettableId();
        const deadline = this.deadline();
        // A suspended tab can receive the click before its deadline timer runs.
        if (participationId === undefined || participationId !== this.confirmationId() || (deadline && this.clock.now().isAfter(deadline)) || this.isLoading()) {
            return;
        }
        if (gradedParticipationId !== undefined && gradedParticipationId !== this.gradedSourceId()) {
            return;
        }
        this.isLoading.set(true);
        this.programmingExerciseParticipationService
            .resetRepository(participationId, gradedParticipationId)
            .pipe(
                finalize(() => {
                    this.isLoading.set(false);
                    this.popover()?.close();
                }),
            )
            .subscribe({
                next: () => {
                    this.alertService.success('artemisApp.exerciseActions.resetRepository.success');
                    window.scrollTo(0, 0);
                },
            });
    }
}
