import { AfterViewChecked, AfterViewInit, Component, EventEmitter, OnDestroy, computed, inject, input, model, viewChild } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { getCurrentLocaleSignal } from 'app/foundation/util/global.utils';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { faExclamationTriangle } from '@fortawesome/free-solid-svg-icons/faExclamationTriangle';
import { ProgrammingExerciseCreationConfig } from 'app/programming/manage/update/programming-exercise-creation-config';
import { FormsModule, NgModel } from '@angular/forms';
import { TumAetUiSelectButtonComponent } from '@tumaet/ui-angular/select-button';
import { ModePickerOption } from 'app/exercise/mode-picker/mode-picker.component';
import { Subject, Subscription } from 'rxjs';
import { ProgrammingExerciseTheiaComponent } from 'app/programming/manage/update/update-components/theia/programming-exercise-theia.component';
import { ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { APP_NAME_PATTERN_FOR_SWIFT, MAX_PACKAGE_NAME_LENGTH } from 'app/foundation/constants/input.constants';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { KeyValuePipe } from '@angular/common';
import { RemoveKeysPipe } from 'app/foundation/pipes/remove-keys.pipe';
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
        ProgrammingExerciseTheiaComponent,
        KeyValuePipe,
        RemoveKeysPipe,
        ArtemisTranslatePipe,
        TumAetUiCheckboxComponent,
        TumAetUiInputDirective,
        TumAetUiMessageComponent,
        TumAetUiSelectButtonComponent,
        TumAetUiSelectComponent,
    ],
    host: { class: 'contents' },
})
export class ProgrammingExerciseLanguageComponent implements AfterViewChecked, AfterViewInit, OnDestroy {
    private readonly translateService = inject(TranslateService);
    private readonly currentLocale = getCurrentLocaleSignal(this.translateService);

    readonly ProgrammingLanguage = ProgrammingLanguage;
    readonly ProjectType = ProjectType;

    readonly programmingExercise = model.required<ProgrammingExercise>();
    readonly programmingExerciseCreationConfig = input.required<ProgrammingExerciseCreationConfig>();
    isEditFieldDisplayedRecord = input.required<Record<ProgrammingExerciseInputField, boolean>>();
    /**
     * Whether the online IDE is allowed, passed separately from the exercise: the checkbox lives in the mode section and
     * changes the exercise in place, which would not make this section render the online IDE settings.
     */
    readonly allowOnlineIde = input(false);
    readonly isImport = input(false);

    /** The entries of the language select, labelled in the current language. */
    readonly languageOptions = computed(() => {
        this.currentLocale();
        return (this.programmingExerciseCreationConfig().supportedLanguages ?? []).map((language) => ({
            value: language,
            label: this.translateService.instant('artemisApp.ProgrammingLanguage.' + language) as string,
        }));
    });

    private projectTypeOptionsCache?: { source: ModePickerOption<ProjectType>[]; locale: string; options: { value: ProjectType; label: string }[] };

    /**
     * The entries of the project type control, labelled in the current language. This is a getter and not a computed signal
     * because the parent replaces the options on the same creation config object, which no signal notices.
     */
    get projectTypeOptions() {
        const source = this.programmingExerciseCreationConfig().modePickerOptions ?? [];
        const locale = this.currentLocale();
        if (this.projectTypeOptionsCache?.source !== source || this.projectTypeOptionsCache.locale !== locale) {
            const options = source.map(({ value, label, labelKey }) => ({ value, label: label ?? (this.translateService.instant(labelKey!) as string) }));
            this.projectTypeOptionsCache = { source, locale, options };
        }
        return this.projectTypeOptionsCache.options;
    }

    readonly selectLanguageField = viewChild<NgModel>('select');
    readonly packageNameField = viewChild<NgModel>('packageName');
    readonly programmingExerciseTheiaComponent = viewChild(ProgrammingExerciseTheiaComponent);

    formValid!: boolean; // assigned in calculateFormValid() (run after view init / field changes); parent reads it via `?? false`
    formValidChanges = new Subject<boolean>();

    fieldSubscriptions: (Subscription | undefined)[] = [];

    faExclamationTriangle = faExclamationTriangle;

    readonly DOCKER_REGISTRY_LINKS = {
        ghcrLink: 'https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry',
        dockerhubLink: 'https://hub.docker.com/',
    };
    readonly DOCUMENTATION_LINK = 'https://docs.artemis.tum.de/instructor/exercises/programming-exercise';

    protected readonly APP_NAME_PATTERN_FOR_SWIFT = APP_NAME_PATTERN_FOR_SWIFT;
    protected readonly MAX_PACKAGE_NAME_LENGTH = MAX_PACKAGE_NAME_LENGTH;

    ngAfterViewInit() {
        this.fieldSubscriptions.push(this.selectLanguageField()?.valueChanges?.subscribe(() => setTimeout(() => this.calculateFormValid())));
    }

    ngAfterViewChecked() {
        const packageNameField = this.packageNameField();
        if (!(packageNameField?.valueChanges as EventEmitter<string>)?.observed) {
            this.fieldSubscriptions.push(packageNameField?.valueChanges?.subscribe(() => setTimeout(() => this.calculateFormValid())));
        }
    }

    ngOnDestroy() {
        for (const subscription of this.fieldSubscriptions) {
            subscription?.unsubscribe();
        }
    }

    /** The change can be refused, so the control is set to the project type that is in effect afterwards. */
    protected onProjectTypeChosen(projectType: unknown, model: NgModel) {
        model.control.setValue(this.programmingExerciseCreationConfig().onProjectTypeChange(projectType as ProjectType));
    }

    calculateFormValid() {
        const selectLanguageField = this.selectLanguageField();
        const isPackageNameValid = this.isPackageNameValid();
        this.formValid = Boolean((selectLanguageField?.isDisabled || selectLanguageField?.valid) && isPackageNameValid);
        this.formValidChanges.next(this.formValid);
    }

    isPackageNameValid(): boolean {
        const packageNameField = this.packageNameField();
        const languageOrPackageExempt = !this.programmingExercise().programmingLanguage || !this.programmingExerciseCreationConfig().packageNameRequired;
        const fieldValidOrExempt = this.programmingExercise().projectType === ProjectType.XCODE || packageNameField?.isDisabled || packageNameField?.valid;
        return Boolean(languageOrPackageExempt || fieldValidOrExempt);
    }
}
