import { ChangeDetectionStrategy, Component, computed, inject, input, linkedSignal, numberAttribute } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { MODULE_FEATURE_IRIS } from 'app/app.constants';
import { AccountService } from 'app/core/auth/account.service';
import { ExerciseMode } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';

/** Existing exercises cannot join a study because students may already have started them. */
@Component({
    selector: 'jhi-iris-solution-study-setting',
    template: `
        @if (visible()) {
            <jhi-form-section titleKey="artemisApp.iris.solutionStudySetting.title">
                <p jhiTranslate="artemisApp.iris.solutionStudySetting.message"></p>
                <div class="mb-4 flex items-center gap-2">
                    <tumaet-ui-checkbox
                        name="irisSolutionStudy"
                        inputId="field_irisSolutionStudy"
                        data-testid="iris-solution-study-setting"
                        [disabled]="!!exerciseId() || teamExercise()"
                        [ngModelOptions]="{ standalone: true }"
                        [(ngModel)]="included"
                    />
                    <label class="mb-0" for="field_irisSolutionStudy" jhiTranslate="artemisApp.iris.solutionStudySetting.label"></label>
                    <jhi-help-icon text="artemisApp.iris.solutionStudySetting.help" />
                </div>
                @if (teamExercise()) {
                    <p class="text-muted-color" data-testid="iris-solution-study-team-hint" jhiTranslate="artemisApp.iris.solutionStudySetting.teamExercise"></p>
                }
            </jhi-form-section>
        }
    `,
    imports: [FormsModule, TumAetUiCheckboxComponent, TranslateDirective, HelpIconComponent, FormSectionComponent],
    // An empty box would add a gap to the form.
    host: { '[class.hidden]': '!visible()' },
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class IrisSolutionStudySettingComponent {
    private readonly profileService = inject(ProfileService);
    private readonly accountService = inject(AccountService);

    /** The id of the saved exercise being edited; absent while it is created or imported. */
    readonly exerciseId = input<number>();
    readonly inStudy = input(false);
    /** The course the exercise is saved in; the programming exercise form takes it from the route, which holds it as text on an import. */
    readonly courseId = input<number | undefined, number | string | undefined>(undefined, { transform: numberAttribute });
    readonly exerciseMode = input<ExerciseMode>();

    protected readonly teamExercise = computed(() => this.exerciseMode() === ExerciseMode.TEAM);

    protected readonly visible = computed(() => {
        const courseId = this.courseId();
        return !!courseId && this.profileService.isModuleFeatureActive(MODULE_FEATURE_IRIS) && this.accountService.isAtLeastInstructorInCourseWithId(courseId);
    });
    protected readonly included = linkedSignal(() => !this.teamExercise() && this.inStudy());

    readonly startStudy = computed(() => this.visible() && !this.exerciseId() && !this.teamExercise() && this.included());
}
