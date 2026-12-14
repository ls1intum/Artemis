import { Component, computed, effect, inject, input, signal, untracked, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';
import { FeatureToggle } from 'app/foundation/feature-toggle/feature-toggle.service';
import { faBackward } from '@fortawesome/free-solid-svg-icons/faBackward';
import { ParticipationService } from 'app/exercise/participation/participation.service';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { ProgrammingExerciseParticipationService } from 'app/programming/manage/services/programming-exercise-participation.service';
import { InitializationState } from 'app/exercise/shared/entities/participation/participation.model';
import { getExerciseDueDate, isCourseEnded } from 'app/exercise/util/exercise.utils';
import { finalize, interval, map } from 'rxjs';
import { AlertService } from 'app/foundation/service/alert.service';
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
    private participationService = inject(ParticipationService);
    private programmingExerciseParticipationService = inject(ProgrammingExerciseParticipationService);
    private alertService = inject(AlertService);
    private readonly clock = inject(ArtemisServerDateService);

    readonly FeatureToggle = FeatureToggle;

    readonly exercise = input.required<ProgrammingExercise>();
    readonly participations = input.required<StudentParticipation[]>();
    readonly smallButtons = input.required<boolean>();

    readonly popover = viewChild<TumAetUiPopoverComponent>('resetPopover');

    private readonly now = toSignal(interval(1000).pipe(map(() => this.clock.now())), { initialValue: this.clock.now() });
    private readonly courseEnded = computed(() => isCourseEnded(this.exercise(), this.now()));
    private readonly _isLoading = signal(false);

    readonly gradedParticipation = computed(() => this.participationService.getSpecificStudentParticipation(this.participations(), false));
    readonly practiceParticipation = computed(() => this.participationService.getSpecificStudentParticipation(this.participations(), true));
    private readonly beforeIndividualDueDate = computed(() => {
        const dueDate = getExerciseDueDate(this.exercise(), this.gradedParticipation());
        return !dueDate || this.now().isBefore(dueDate);
    });
    readonly canReset = computed(
        () =>
            !this.courseEnded() &&
            (this.beforeIndividualDueDate()
                ? this.gradedParticipation()?.initializationState === InitializationState.INITIALIZED
                : this.practiceParticipation()?.initializationState === InitializationState.INITIALIZED),
    );
    private readonly resetTargetId = computed(() => (this.canReset() ? (this.practiceParticipation()?.id ?? this.gradedParticipation()?.id) : undefined));
    readonly isLoading = computed(() => this._isLoading());

    readonly faBackward = faBackward;

    constructor() {
        let previousTargetId: number | undefined;
        effect(() => {
            const targetId = this.resetTargetId();
            if (previousTargetId !== targetId) {
                untracked(() => this.popover()?.close());
            }
            previousTargetId = targetId;
        });
    }

    resetRepository(gradedParticipationId?: number) {
        // Ignore further clicks (or an Enter in the form) while a reset is already running
        const participationId = this.resetTargetId();
        if (this._isLoading() || participationId === undefined || isCourseEnded(this.exercise(), this.clock.now())) {
            return;
        }
        this._isLoading.set(true);
        this.programmingExerciseParticipationService
            .resetRepository(participationId, gradedParticipationId)
            .pipe(
                finalize(() => {
                    this._isLoading.set(false);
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
