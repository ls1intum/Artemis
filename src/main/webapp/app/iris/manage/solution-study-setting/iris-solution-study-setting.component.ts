import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, numberAttribute, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { MODULE_FEATURE_IRIS } from 'app/app.constants';
import { AccountService } from 'app/core/auth/account.service';
import { ExerciseMode } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { IrisSettingsService } from 'app/iris/manage/settings/shared/iris-settings.service';
import { IrisCourseSettingsDTO } from 'app/iris/shared/entities/settings/iris-course-settings.model';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';

/**
 * Lets an instructor add a course exercise to the Iris solution study while creating or importing it. A saved exercise only shows
 * whether it is part of the study: added later, students could already have started it without the questionnaire. The list lives in
 * the course's Iris settings, so the exercise form calls {@link addIfChecked} with the id of the exercise it saved.
 */
@Component({
    selector: 'jhi-iris-solution-study-setting',
    template: `
        @if (settings()) {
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
            </section>
        }
    `,
    imports: [FormsModule, TumAetUiCheckboxComponent, TranslateDirective, HelpIconComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class IrisSolutionStudySettingComponent {
    private readonly destroyRef = inject(DestroyRef);
    private readonly profileService = inject(ProfileService);
    private readonly accountService = inject(AccountService);
    private readonly irisSettingsService = inject(IrisSettingsService);

    /** The id of the saved exercise being edited; absent while it is created or imported. */
    readonly exerciseId = input<number>();
    /** The course the exercise is saved in; the programming exercise form takes it from the route, which holds it as text on an import. */
    readonly courseId = input<number | undefined, number | string | undefined>(undefined, { transform: numberAttribute });
    /** The mode chosen in the form: the groups and the start are per student, so a team exercise cannot be part of the study. */
    readonly exerciseMode = input<ExerciseMode>();

    protected readonly teamExercise = computed(() => this.exerciseMode() === ExerciseMode.TEAM);

    protected readonly settings = signal<IrisCourseSettingsDTO | undefined>(undefined);
    protected readonly included = signal(false);

    constructor() {
        // A box checked before the mode was switched to team would otherwise stay checked, though it is not saved.
        effect(() => {
            if (this.teamExercise()) {
                untracked(() => this.included.set(false));
            }
        });
        effect(() => {
            const courseId = this.courseId();
            if (!courseId || !this.profileService.isModuleFeatureActive(MODULE_FEATURE_IRIS) || !this.accountService.isAtLeastInstructorInCourseWithId(courseId)) {
                return;
            }
            untracked(() =>
                this.irisSettingsService
                    .getCourseSettingsWithRateLimit(courseId)
                    .pipe(takeUntilDestroyed(this.destroyRef))
                    .subscribe((response) => {
                        const exerciseId = this.exerciseId();
                        this.included.set(!!exerciseId && !!response?.settings.solutionStudyExerciseIds?.includes(exerciseId));
                        this.settings.set(response?.settings);
                    }),
            );
        });
    }

    /** Adds the exercise just created or imported to the study if the box is checked. Not bound to this component, so leaving the form does not cancel it. */
    addIfChecked(savedExerciseId: number): void {
        const settings = this.settings();
        if (!settings || this.exerciseId() || this.teamExercise() || !this.included()) {
            return;
        }
        this.irisSettingsService
            .updateCourseSettings(this.courseId()!, cloneWith(settings, { solutionStudyExerciseIds: [...(settings.solutionStudyExerciseIds ?? []), savedExerciseId] }))
            .subscribe();
    }
}
