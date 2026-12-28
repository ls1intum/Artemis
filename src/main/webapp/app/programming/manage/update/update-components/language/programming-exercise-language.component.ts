import { Component, computed, inject, input, output } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { getCurrentLocaleSignal } from 'app/foundation/util/global.utils';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { faExclamationTriangle } from '@fortawesome/free-solid-svg-icons/faExclamationTriangle';
import { ProgrammingExerciseCreationConfig } from 'app/programming/manage/update/programming-exercise-creation-config';
import { FormsModule, NgModel } from '@angular/forms';
import { TumAetUiSelectButtonComponent } from '@tumaet/ui-angular/select-button';
import { ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { APP_NAME_PATTERN_FOR_SWIFT, MAX_PACKAGE_NAME_LENGTH } from 'app/foundation/constants/input.constants';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { NgTemplateOutlet } from '@angular/common';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';

@Component({
    selector: 'jhi-programming-exercise-language',
    templateUrl: './programming-exercise-language.component.html',
    styleUrls: ['../../../../shared/programming-exercise-form.css'],
    imports: [
        FormSectionComponent,
        TranslateDirective,
        FormsModule,
        HelpIconComponent,
        FaIconComponent,
        NgTemplateOutlet,
        ArtemisTranslatePipe,
        TumAetUiCheckboxComponent,
        TumAetUiInputDirective,
        TumAetUiSelectButtonComponent,
        TumAetUiSelectComponent,
    ],
    host: { class: 'contents' },
})
export class ProgrammingExerciseLanguageComponent {
    private readonly translateService = inject(TranslateService);
    private readonly currentLocale = getCurrentLocaleSignal(this.translateService);

    readonly ProgrammingLanguage = ProgrammingLanguage;
    readonly ProjectType = ProjectType;

    readonly programmingExercise = input.required<ProgrammingExercise>();
    readonly programmingExerciseChange = output<ProgrammingExercise>();
    readonly programmingExerciseCreationConfig = input.required<ProgrammingExerciseCreationConfig>();
    isEditFieldDisplayedRecord = input.required<Record<ProgrammingExerciseInputField, boolean>>();
    readonly isImport = input(false);
    /** The answer of the AI belongs to the statement that is in the editor, which a new language or project type would replace. */
    readonly aiRequestRunning = input(false);

    /** The entries of the language select, labelled in the current language. */
    readonly languageOptions = computed(() => {
        this.currentLocale();
        return (this.programmingExerciseCreationConfig().supportedLanguages ?? []).map((language) => ({
            value: language,
            label: this.translateService.instant('artemisApp.ProgrammingLanguage.' + language) as string,
        }));
    });

    readonly projectTypeOptions = computed(() => {
        this.currentLocale();
        return (this.programmingExerciseCreationConfig().modePickerOptions ?? []).map(({ value, label, labelKey }) => ({
            value,
            label: label ?? (this.translateService.instant(labelKey!) as string),
        }));
    });

    faExclamationTriangle = faExclamationTriangle;

    readonly DOCKER_REGISTRY_LINKS = {
        ghcrLink: 'https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry',
        dockerhubLink: 'https://hub.docker.com/',
    };
    readonly DOCUMENTATION_LINK = 'https://docs.artemis.tum.de/instructor/exercises/programming-exercise';

    protected readonly APP_NAME_PATTERN_FOR_SWIFT = APP_NAME_PATTERN_FOR_SWIFT;
    protected readonly MAX_PACKAGE_NAME_LENGTH = MAX_PACKAGE_NAME_LENGTH;
    protected readonly packageNameErrorId = 'package-name-error';

    protected onPackageNameTyped(packageName: string) {
        this.programmingExercise().packageName = packageName;
        this.programmingExerciseCreationConfig().onPackageNameEdited();
        this.programmingExerciseChange.emit(this.programmingExercise());
    }

    /** A missing name only marks the field. The footer names it. */
    protected isPackageNameErrorShown(packageName: NgModel): boolean {
        return !!packageName.invalid && !!(packageName.dirty || packageName.touched) && !packageName.errors?.['required'];
    }

    /** What the language allows as a package name, which is too long for the line below the field. */
    protected packageNameRulesKey(): string {
        const { programmingLanguage, projectType } = this.programmingExercise();
        return `artemisApp.exercise.form.packageName.pattern.${programmingLanguage}${projectType === ProjectType.MAVEN_BLACKBOX ? '_BLACKBOX' : ''}`;
    }

    /** The change can be refused, so the control is set to the language that is in effect afterwards. */
    protected onLanguageChosen(language: unknown, model: NgModel) {
        model.control.setValue(this.programmingExerciseCreationConfig().onProgrammingLanguageChange(language as ProgrammingLanguage));
    }

    /** The change can be refused, so the control is set to the project type that is in effect afterwards. */
    protected onProjectTypeChosen(projectType: unknown, model: NgModel) {
        model.control.setValue(this.programmingExerciseCreationConfig().onProjectTypeChange(projectType as ProjectType));
    }
}
