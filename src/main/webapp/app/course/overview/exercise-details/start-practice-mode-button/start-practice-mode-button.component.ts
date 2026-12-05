import { Component, DestroyRef, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { FeatureToggle } from 'app/foundation/feature-toggle/feature-toggle.service';
import { finalize } from 'rxjs/operators';
import { faPlayCircle } from '@fortawesome/free-solid-svg-icons/faPlayCircle';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { repositoryDeadlinePassed } from 'app/programming/shared/utils/repository-deadline';
import { Exercise, ExerciseType, getCourseFromExercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { ParticipationService } from 'app/exercise/participation/participation.service';
import { InitializationState } from 'app/exercise/shared/entities/participation/participation.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { CourseExerciseService } from 'app/exercise/course-exercises/course-exercise.service';
import { ExerciseActionButtonComponent } from 'app/shared-ui/components/buttons/exercise-action-button/exercise-action-button.component';
import { FeatureToggleDirective } from 'app/foundation/feature-toggle/feature-toggle.directive';
import { TumAetUiPopoverComponent, TumAetUiPopoverTriggerDirective } from '@tumaet/ui-angular/popover';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

let nextTeamHintId = 0;

@Component({
    selector: 'jhi-start-practice-mode-button',
    templateUrl: './start-practice-mode-button.component.html',
    styleUrls: ['./start-practice-mode-button.component.css'],
    imports: [
        ExerciseActionButtonComponent,
        FeatureToggleDirective,
        TumAetUiPopoverComponent,
        TumAetUiPopoverTriggerDirective,
        TranslateDirective,
        ArtemisTranslatePipe,
        TumAetUiTooltipDirective,
    ],
})
export class StartPracticeModeButtonComponent {
    private courseExerciseService = inject(CourseExerciseService);
    private alertService = inject(AlertService);
    private participationService = inject(ParticipationService);
    private destroyRef = inject(DestroyRef);

    readonly FeatureToggle = FeatureToggle;

    readonly smallButtons = input.required<boolean>();
    readonly exercise = input.required<Exercise>();
    readonly practiceModeStarted = output<StudentParticipation>();

    private readonly _startingPracticeMode = signal(false);
    private readonly _gradedStudentParticipation = signal<StudentParticipation | undefined>(undefined);

    readonly startingPracticeMode = computed(() => this._startingPracticeMode());
    readonly gradedStudentParticipation = computed(() => this._gradedStudentParticipation());
    readonly isProgrammingExercise = computed(() => this.exercise().type === ExerciseType.PROGRAMMING);
    readonly practiceClosed = repositoryDeadlinePassed(() => (this.isProgrammingExercise() ? getCourseFromExercise(this.exercise())?.endDate : undefined));
    /** Practice of a team exercise is individual, which the button explains. */
    readonly isTeamExercise = computed(() => !!this.exercise().teamMode);
    /** Unique per button, because the header and the exercise list can show a button of the same exercise at once. */
    readonly teamHintId = `start-practice-team-hint-${nextTeamHintId++}`;

    // Icons
    faPlayCircle = faPlayCircle;

    constructor() {
        effect(() => {
            const exercise = this.exercise();
            untracked(() => {
                if (!exercise) {
                    return;
                }
                // The graded participation of a team exercise belongs to the team: its practice is individual and always starts from the template.
                this._gradedStudentParticipation.set(
                    exercise.teamMode ? undefined : this.participationService.getSpecificStudentParticipation(exercise.studentParticipations ?? [], false),
                );
            });
        });
    }

    startPractice(useGradedParticipation: boolean): void {
        // The buttons are only disabled after the next render, so ignore a second click that arrives before that
        if (this._startingPracticeMode() || this.practiceClosed()) {
            return;
        }
        const exercise = this.exercise();
        this._startingPracticeMode.set(true);
        this.courseExerciseService
            .startPractice(exercise.id!, useGradedParticipation, exercise)
            .pipe(
                finalize(() => {
                    if (!this.destroyRef.destroyed) {
                        this._startingPracticeMode.set(false);
                    }
                }),
            )
            .subscribe({
                next: (participation) => {
                    // The service completes the start even if the details-to-editor redirect destroyed this button.
                    if (this.destroyRef.destroyed || this.exercise().id !== exercise.id) {
                        return;
                    }
                    if (exercise.type === ExerciseType.PROGRAMMING) {
                        if (participation?.initializationState === InitializationState.INITIALIZED) {
                            if ((exercise as ProgrammingExercise).allowOfflineIde) {
                                this.alertService.success('artemisApp.exercise.personalRepositoryClone');
                            } else {
                                this.alertService.success('artemisApp.exercise.personalRepositoryOnline');
                            }
                        } else {
                            this.alertService.error('artemisApp.exercise.startError');
                        }
                    }
                    if (participation) {
                        this.practiceModeStarted.emit(participation);
                    }
                },
                error: () => {
                    if (this.destroyRef.destroyed || this.exercise().id !== exercise.id) {
                        return;
                    }
                    this.alertService.error('artemisApp.exercise.startError');
                },
            });
    }
}
