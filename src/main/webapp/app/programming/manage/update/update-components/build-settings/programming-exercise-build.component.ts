import { Component, computed, input, output, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ImportOptions } from 'app/programming/manage/programming-exercises';
import { ProgrammingExerciseCreationConfig } from 'app/programming/manage/update/programming-exercise-creation-config';
import { DisplayedBuildSettings } from 'app/programming/manage/update/programming-exercise-form-sections';
import { ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { ProgrammingExerciseBuildTimeWindowComponent } from 'app/programming/manage/update/update-components/build-time-window/programming-exercise-build-time-window.component';
import { ProgrammingExerciseRepositoriesComponent } from 'app/programming/manage/update/update-components/repositories/programming-exercise-repositories.component';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { BuildTimeWindowError } from 'app/programming/shared/utils/build-time-window.utils';
import { SandboxConfigurationCardComponent } from 'app/sandbox/manage/sandbox-configuration-card/sandbox-configuration-card.component';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { FormFoldComponent } from 'app/shared-ui/form/form-section/form-fold.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';

/** The template, the solution and the tests. */
const BASE_REPOSITORY_COUNT = 3;

@Component({
    selector: 'jhi-programming-exercise-build',
    templateUrl: './programming-exercise-build.component.html',
    imports: [
        ArtemisTranslatePipe,
        FormFoldComponent,
        FormSectionComponent,
        FormsModule,
        HelpIconComponent,
        ProgrammingExerciseBuildTimeWindowComponent,
        ProgrammingExerciseRepositoriesComponent,
        SandboxConfigurationCardComponent,
        TranslateDirective,
        TumAetUiCheckboxComponent,
    ],
    host: { class: 'contents' },
})
export class ProgrammingExerciseBuildComponent {
    readonly programmingExercise = input.required<ProgrammingExercise>();
    readonly programmingExerciseChange = output<ProgrammingExercise>();
    readonly programmingExerciseCreationConfig = input.required<ProgrammingExerciseCreationConfig>();
    readonly importOptions = input.required<ImportOptions>();
    readonly isImport = input.required<boolean>();
    readonly isSimpleMode = input(false);
    readonly isEditFieldDisplayedRecord = input.required<Record<ProgrammingExerciseInputField, boolean>>();
    readonly shortNameValid = input.required<boolean>();
    /** Passed separately, because other sections change the exercise and its config in place, which the inputs above do not signal. */
    readonly displayedSettings = input<DisplayedBuildSettings>();
    readonly repositoriesInvalid = input(false);
    readonly buildTimeWindowError = input<BuildTimeWindowError>();
    readonly showBuildTimeWindow = input(false);
    /** Whether the user may configure the sandbox. The card is in the page in both modes and visible in the advanced mode. */
    readonly showSandbox = input(false);

    readonly buildTimeWindowComponent = viewChild(ProgrammingExerciseBuildTimeWindowComponent);
    private readonly sandboxCard = viewChild(SandboxConfigurationCardComponent);

    /**
     * Whether the section has anything to show. Otherwise it is hidden, and the navigation of the form does not list it. The navigation is rendered before
     * this section has its inputs, so none of the inputs that this reads is required.
     */
    readonly isDisplayed = computed(() => {
        const settings = this.displayedSettings();
        return (
            !!settings?.staticCodeAnalysis ||
            !!settings?.sequentialTestRuns ||
            !!settings?.checkoutSolutionRepository ||
            !!settings?.recreateBuildPlans ||
            this.areRepositoriesDisplayed() ||
            this.showBuildTimeWindow() ||
            (!this.isSimpleMode() && !!this.sandboxCard()?.isAvailable())
        );
    });

    /** Whether the security policies, which are saved apart from the exercise, have changes that leaving the page would lose. */
    hasUnsavedPolicyChanges(): boolean {
        return !!this.sandboxCard()?.hasUnsavedPolicyChanges();
    }

    protected readonly areRepositoriesDisplayed = computed(() => !!this.displayedSettings()?.preview || !!this.displayedSettings()?.auxiliaryRepositories);

    protected get repositoryCount(): number {
        return BASE_REPOSITORY_COUNT + (this.programmingExercise().auxiliaryRepositories?.length ?? 0);
    }
}
