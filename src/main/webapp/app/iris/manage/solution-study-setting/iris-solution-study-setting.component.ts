import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, numberAttribute, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { MODULE_FEATURE_IRIS } from 'app/app.constants';
import { AccountService } from 'app/core/auth/account.service';
import { ExerciseMode } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { AlertService } from 'app/foundation/service/alert.service';
import { downloadFile } from 'app/foundation/util/download.util';
import { IrisSolutionStudyService } from 'app/iris/manage/solution-study/iris-solution-study.service';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';

/**
 * Lets an instructor add a course exercise to the Iris solution study while creating or importing it, and end the study of a saved one. A saved exercise
 * cannot be added: students could already have started it without the questionnaire. The exercise form calls {@link addIfChecked} with the id of the
 * exercise it saved.
 */
@Component({
    selector: 'jhi-iris-solution-study-setting',
    template: `
        @if (visible()) {
            <hr class="mb-12" />
            <section>
                <h3 jhiTranslate="artemisApp.iris.solutionStudySetting.title" id="artemisApp.iris.solutionStudySetting.title"></h3>
                <p jhiTranslate="artemisApp.iris.solutionStudySetting.message"></p>
                <div class="mb-4 flex items-center gap-2">
                    <tumaet-ui-checkbox
                        name="irisSolutionStudy"
                        inputId="field_irisSolutionStudy"
                        data-testid="iris-solution-study-setting"
                        [disabled]="!!exerciseId() || teamExercise()"
                        [(ngModel)]="included"
                    />
                    <label class="mb-0" for="field_irisSolutionStudy" jhiTranslate="artemisApp.iris.solutionStudySetting.label"></label>
                    <jhi-help-icon text="artemisApp.iris.solutionStudySetting.help" />
                </div>
                @if (teamExercise()) {
                    <p class="text-muted-color" data-testid="iris-solution-study-team-hint" jhiTranslate="artemisApp.iris.solutionStudySetting.teamExercise"></p>
                }
                @if (exerciseId() && included()) {
                    <p jhiTranslate="artemisApp.iris.solutionStudySetting.endHint"></p>
                    <div class="mb-4 flex gap-2">
                        <button
                            type="button"
                            tumAetUiButton
                            severity="secondary"
                            data-testid="iris-solution-study-export"
                            (click)="export()"
                            jhiTranslate="artemisApp.iris.solutionStudySetting.export"
                        ></button>
                        <button
                            type="button"
                            tumAetUiButton
                            severity="danger"
                            data-testid="iris-solution-study-end"
                            [disabled]="!exported()"
                            (click)="confirmEnd()"
                            jhiTranslate="artemisApp.iris.solutionStudySetting.end"
                        ></button>
                    </div>
                }
            </section>
            <tumaet-ui-confirm-dialog />
        }
    `,
    imports: [FormsModule, TumAetUiButtonDirective, TumAetUiCheckboxComponent, TumAetUiConfirmDialogComponent, TranslateDirective, HelpIconComponent],
    providers: [TumAetUiConfirmationService],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class IrisSolutionStudySettingComponent {
    private readonly destroyRef = inject(DestroyRef);
    private readonly profileService = inject(ProfileService);
    private readonly accountService = inject(AccountService);
    private readonly irisSolutionStudyService = inject(IrisSolutionStudyService);
    private readonly confirmation = inject(TumAetUiConfirmationService);
    private readonly translate = inject(TranslateService);
    private readonly alertService = inject(AlertService);

    /** The id of the saved exercise being edited; absent while it is created or imported. */
    readonly exerciseId = input<number>();
    /** The course the exercise is saved in; the programming exercise form takes it from the route, which holds it as text on an import. */
    readonly courseId = input<number | undefined, number | string | undefined>(undefined, { transform: numberAttribute });
    /** The mode chosen in the form: the groups and the start are per student, so a team exercise cannot be part of the study. */
    readonly exerciseMode = input<ExerciseMode>();

    protected readonly teamExercise = computed(() => this.exerciseMode() === ExerciseMode.TEAM);

    protected readonly visible = computed(() => {
        const courseId = this.courseId();
        return !!courseId && this.profileService.isModuleFeatureActive(MODULE_FEATURE_IRIS) && this.accountService.isAtLeastInstructorInCourseWithId(courseId);
    });
    protected readonly included = signal(false);
    /** Ending the study removes its data, so it is only possible once the instructor downloaded the export. */
    protected readonly exported = signal(false);

    constructor() {
        // A box checked before the mode was switched to team would otherwise stay checked, though it is not saved.
        effect(() => {
            if (this.teamExercise()) {
                untracked(() => this.included.set(false));
            }
        });
        effect(() => {
            const exerciseId = this.exerciseId();
            if (!exerciseId || !this.visible()) {
                return;
            }
            untracked(() =>
                this.irisSolutionStudyService
                    .isStudyExercise(exerciseId)
                    .pipe(takeUntilDestroyed(this.destroyRef))
                    .subscribe((inStudy) => this.included.set(inStudy)),
            );
        });
    }

    /** Adds the exercise just created or imported to the study if the box is checked. Not bound to this component, so leaving the form does not cancel it. */
    addIfChecked(savedExerciseId: number): void {
        if (!this.visible() || this.exerciseId() || this.teamExercise() || !this.included()) {
            return;
        }
        this.irisSolutionStudyService.addExercise(savedExerciseId).subscribe();
    }

    protected export(): void {
        const exerciseId = this.exerciseId()!;
        this.irisSolutionStudyService.export(exerciseId).subscribe({
            next: (zip) => {
                downloadFile(zip, `iris-solution-study-${exerciseId}.zip`);
                this.exported.set(true);
            },
            error: () => this.alertService.error('artemisApp.iris.solutionStudySetting.exportFailed'),
        });
    }

    protected confirmEnd(): void {
        this.confirmation.confirm({
            header: this.translate.instant('artemisApp.iris.solutionStudySetting.end'),
            message: this.translate.instant('artemisApp.iris.solutionStudySetting.endConfirm'),
            acceptLabel: this.translate.instant('artemisApp.iris.solutionStudySetting.end'),
            rejectLabel: this.translate.instant('entity.action.cancel'),
            acceptSeverity: 'danger',
            accept: () =>
                this.irisSolutionStudyService.end(this.exerciseId()!).subscribe({
                    next: () => this.included.set(false),
                    error: () => this.alertService.error('artemisApp.iris.solutionStudySetting.endFailed'),
                }),
        });
    }
}
