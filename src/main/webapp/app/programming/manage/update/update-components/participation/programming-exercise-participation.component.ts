import { Component, computed, input, linkedSignal, output, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faQuestionCircle } from '@fortawesome/free-solid-svg-icons/faQuestionCircle';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { TeamConfigFormGroupComponent } from 'app/exercise/team-config-form-group/team-config-form-group.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ProgrammingExerciseCreationConfig } from 'app/programming/manage/update/programming-exercise-creation-config';
import { ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { ProgrammingExerciseTheiaComponent } from 'app/programming/manage/update/update-components/theia/programming-exercise-theia.component';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';

/** How students take part: alone or in teams, where they work and whether they can create branches. */
@Component({
    selector: 'jhi-programming-exercise-participation',
    templateUrl: './programming-exercise-participation.component.html',
    imports: [
        ArtemisTranslatePipe,
        FaIconComponent,
        FormSectionComponent,
        FormsModule,
        HelpIconComponent,
        ProgrammingExerciseTheiaComponent,
        TeamConfigFormGroupComponent,
        TranslateDirective,
        TumAetUiCheckboxComponent,
        TumAetUiInputDirective,
        TumAetUiTooltipDirective,
    ],
    host: { class: 'contents' },
})
export class ProgrammingExerciseParticipationComponent {
    protected readonly faQuestionCircle = faQuestionCircle;

    readonly programmingExercise = input.required<ProgrammingExercise>();
    readonly programmingExerciseChange = output<ProgrammingExercise>();
    readonly programmingExerciseCreationConfig = input.required<ProgrammingExerciseCreationConfig>();
    /** Not required, because the navigation of the form reads {@link isDisplayed} before this section has its inputs. */
    readonly isEditFieldDisplayedRecord = input<Partial<Record<ProgrammingExerciseInputField, boolean>>>({});
    readonly onlineIdeAvailable = input(false);
    /** Passed separately like the project type, because the language section changes the exercise in place, which the exercise input does not signal. */
    readonly programmingLanguage = input<ProgrammingLanguage>();
    readonly projectType = input<ProjectType>();

    /** Whether the section has anything to show. The simple mode shows it only for a setting of it that has to be corrected. */
    readonly isDisplayed = computed(() => {
        const { participationMode, allowOfflineIde, allowOnlineIde } = this.isEditFieldDisplayedRecord();
        return !!(participationMode || allowOfflineIde || allowOnlineIde);
    });

    private readonly onlineIdeSettings = viewChild(ProgrammingExerciseTheiaComponent);
    readonly areOnlineIdeImagesLoading = computed(() => !!this.onlineIdeSettings()?.loading());

    /** Whether the online IDE was allowed at any time, so that its checkbox does not disappear when it is switched off. */
    private readonly wasOnlineIdeAllowed = linkedSignal<boolean, boolean>({
        source: () => !!this.programmingExercise().allowOnlineIde,
        computation: (allowed, previous) => allowed || !!previous?.value,
    });
    /** A server that does not offer the online IDE still needs the checkbox for an exercise that allows it, because it can only be switched off there. */
    protected readonly isOnlineIdeOffered = computed(() => this.onlineIdeAvailable() || this.wasOnlineIdeAllowed());

    protected readonly isOnlineCodeEditorDisplayed = computed(() => this.projectType() !== ProjectType.XCODE && !!this.isEditFieldDisplayedRecord().allowOnlineCodeEditor);
    protected readonly ideSelectionAlertKey = computed(() => `artemisApp.programmingExercise.allowOnlineEditor.${this.onlineIdeAvailable() ? 'alert' : 'alertNoTheia'}`);
}
