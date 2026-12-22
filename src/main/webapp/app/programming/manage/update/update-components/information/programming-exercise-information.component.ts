import { Component, OnInit, computed, effect, inject, input, model, signal, viewChild, viewChildren } from '@angular/core';
import { FormsModule, NgModel } from '@angular/forms';
import { PROFILE_LOCALCI } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { PROGRAMMING_EXERCISE_SHORT_NAME_MAX_LENGTH } from 'app/foundation/constants/input.constants';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseCreationConfig } from 'app/programming/manage/update/programming-exercise-creation-config';
import { ProgrammingExerciseRepositoryAndBuildPlanDetailsComponent } from 'app/programming/shared/build-details/programming-exercise-repository-and-build-plan-details/programming-exercise-repository-and-build-plan-details.component';
import { ExerciseTitleChannelNameComponent } from 'app/exercise/exercise-title-channel-name/exercise-title-channel-name.component';
import { TableEditableFieldComponent } from 'app/shared-ui/table/editable-field/table-editable-field.component';
import { ImportOptions } from 'app/programming/manage/programming-exercises';
import { ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { auxiliaryRepositoryInputId } from 'app/programming/manage/update/programming-exercise-form-sections';
import { removeSpecialCharacters } from 'app/foundation/util/utils';
import { CourseExistingExerciseDetailsType, ExerciseService } from 'app/exercise/services/exercise.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ButtonSize, ButtonType } from 'app/shared-ui/components/buttons/button/button.component';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { ProgrammingExerciseEditCheckoutDirectoriesComponent } from 'app/programming/shared/build-details/programming-exercise-edit-checkout-directories/programming-exercise-edit-checkout-directories.component';
import { BuildPlanCheckoutDirectoriesDTO } from 'app/programming/shared/entities/build-plan-checkout-directories-dto';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { CustomNotIncludedInValidatorDirective } from 'app/foundation/validators/custom-not-included-in-validator.directive';
import { RemoveAuxiliaryRepositoryButtonComponent } from '../../remove-auxiliary-repository-button.component';
import { ButtonComponent } from 'app/shared-ui/components/buttons/button/button.component';
import { AddAuxiliaryRepositoryButtonComponent } from '../../add-auxiliary-repository-button.component';
import { CategorySelectorComponent } from 'app/exercise/category-selector/category-selector.component';
import { ProgrammingExerciseDifficultyComponent } from '../difficulty/programming-exercise-difficulty.component';
import { KeyValuePipe } from '@angular/common';
import { RemoveKeysPipe } from 'app/foundation/pipes/remove-keys.pipe';
import { AuxiliaryRepository } from 'app/programming/shared/entities/programming-exercise-auxiliary-repository-model';
import { CellTemplateRef, ColumnDef, TableViewComponent, TableViewOptions } from 'app/shared-ui/table-view/table-view';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { deepClone } from 'app/foundation/util/deep-clone.util';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';

const MAXIMUM_TRIES_TO_GENERATE_UNIQUE_SHORT_NAME = 200;

@Component({
    selector: 'jhi-programming-exercise-info',
    templateUrl: './programming-exercise-information.component.html',
    styleUrls: ['../../../../shared/programming-exercise-form.css', 'programming-exercise-information.component.css'],
    imports: [
        FormSectionComponent,
        TranslateDirective,
        HelpIconComponent,
        ExerciseTitleChannelNameComponent,
        FormsModule,
        CustomNotIncludedInValidatorDirective,
        ProgrammingExerciseRepositoryAndBuildPlanDetailsComponent,
        ProgrammingExerciseEditCheckoutDirectoriesComponent,
        TableEditableFieldComponent,
        RemoveAuxiliaryRepositoryButtonComponent,
        ButtonComponent,
        AddAuxiliaryRepositoryButtonComponent,
        CategorySelectorComponent,
        ProgrammingExerciseDifficultyComponent,
        KeyValuePipe,
        RemoveKeysPipe,
        TableViewComponent,
        ArtemisTranslatePipe,
        TumAetUiCheckboxComponent,
        TumAetUiInputDirective,
        TumAetUiMessageComponent,
    ],
    host: { class: 'contents' },
})
export class ProgrammingExerciseInformationComponent implements OnInit {
    private readonly exerciseService = inject(ExerciseService);
    private readonly alertService = inject(AlertService);
    private readonly profileService = inject(ProfileService);

    protected readonly auxiliaryRepositoryInputId = auxiliaryRepositoryInputId;
    protected readonly ButtonType = ButtonType;
    protected readonly ButtonSize = ButtonSize;
    protected readonly faPlus = faPlus;
    protected readonly PROGRAMMING_EXERCISE_SHORT_NAME_MAX_LENGTH = PROGRAMMING_EXERCISE_SHORT_NAME_MAX_LENGTH;

    programmingExerciseCreationConfig = input.required<ProgrammingExerciseCreationConfig>();
    isImport = input.required<boolean>();
    isExamMode = input.required<boolean>();
    programmingExercise = input.required<ProgrammingExercise>();
    importOptions = input.required<ImportOptions>();
    isSimpleMode = input.required<boolean>();
    isEditFieldDisplayedRecord = input.required<Record<ProgrammingExerciseInputField, boolean>>();
    courseId = input<number>();
    isAuxiliaryRepositoryInputValid = model.required<boolean>();

    exerciseTitleChannelComponent = viewChild.required(ExerciseTitleChannelNameComponent);
    tableEditableFields = viewChildren(TableEditableFieldComponent);

    shortNameField = viewChild<NgModel>('shortName');

    readonly auxRepoNameTemplate = viewChild<CellTemplateRef<AuxiliaryRepository>>('auxRepoNameTemplate');
    readonly auxCheckoutDirTemplate = viewChild<CellTemplateRef<AuxiliaryRepository>>('auxCheckoutDirTemplate');
    readonly auxDescriptionTemplate = viewChild<CellTemplateRef<AuxiliaryRepository>>('auxDescriptionTemplate');

    readonly auxiliaryRepoTableOptions: TableViewOptions = {
        lazy: false,
        paginated: false,
        showSearch: false,
        striped: true,
    };

    readonly auxiliaryRepoColumns = computed<ColumnDef<AuxiliaryRepository>[]>(() => [
        {
            field: 'name',
            headerKey: 'artemisApp.programmingExercise.auxiliaryRepository.repositoryName',
            // The archive importer finds each repository's files by its exported name.
            templateRef: this.isImport() ? undefined : this.auxRepoNameTemplate(),
        },
        {
            field: 'checkoutDirectory',
            headerKey: 'artemisApp.programmingExercise.auxiliaryRepository.checkoutDirectory',
            templateRef: this.auxCheckoutDirTemplate(),
        },
        {
            field: 'description',
            headerKey: 'artemisApp.programmingExercise.auxiliaryRepository.description',
            templateRef: this.auxDescriptionTemplate(),
        },
    ]);

    isShortNameFieldValid = signal<boolean>(false);
    isShortNameFromAdvancedMode = signal<boolean>(false);

    alreadyUsedExerciseNames = signal<Set<string>>(new Set());
    alreadyUsedShortNames = signal<Set<string>>(new Set());

    exerciseTitle = signal<string | undefined>(undefined);

    readonly editRepositoryCheckoutPath = signal(false);
    readonly submissionBuildPlanCheckoutRepositories = signal<BuildPlanCheckoutDirectoriesDTO>(undefined!);

    readonly isLocalCIEnabled = signal(true);

    constructor() {
        effect(() => {
            // Mirror the former ngOnChanges(programmingExercise): seed the working title from the bound exercise.
            this.exerciseTitle.set(this.programmingExercise().title);
        });

        effect(() => {
            this.defineShortNameOnEditModeChangeIfNotDefinedInAdvancedMode();
        });

        effect(() => {
            this.generateShortNameWhenInSimpleMode();
        });

        effect((onCleanup) => {
            const subscription = this.shortNameField()?.valueChanges?.subscribe(() => this.updateIsShortNameValid());
            onCleanup(() => subscription?.unsubscribe());
        });

        effect((onCleanup) => {
            const subscriptions = this.tableEditableFields().map((field) => field.editingInput?.valueChanges?.subscribe(() => this.updateIsAuxiliaryRepositoryInputValid()));
            onCleanup(() => subscriptions.forEach((subscription) => subscription?.unsubscribe()));
            this.updateIsAuxiliaryRepositoryInputValid();
        });

        effect(() => {
            this.fetchAndInitializeTakenTitlesAndShortNames();
        });
    }

    ngOnInit() {
        this.isLocalCIEnabled.set(this.profileService.isProfileActive(PROFILE_LOCALCI));
    }

    /**
     * Reacts to a title change emitted by the title/channel-name component. Updating {@link exerciseTitle} re-triggers the
     * short-name generation effect, which (in simple mode) derives a unique short name from the new title.
     * @param newTitle the new exercise title
     */
    updateShortName(newTitle: string) {
        this.exerciseTitle.set(newTitle);
    }

    private updateIsAuxiliaryRepositoryInputValid(): void {
        const editingPossible = !this.isSimpleMode() || this.isEditFieldDisplayedRecord().addAuxiliaryRepository;
        // While editing is not possible the inputs are not in the page, so nothing can be said about the values.
        if (editingPossible) {
            const config = this.programmingExerciseCreationConfig();
            const inputsValid = this.tableEditableFields().every((field) => field.editingInput?.valid);
            this.isAuxiliaryRepositoryInputValid.set(
                !this.programmingExercise().auxiliaryRepositories?.length ||
                    (inputsValid && !config.auxiliaryRepositoryDuplicateDirectories && !config.auxiliaryRepositoryDuplicateNames),
            );
        }
    }

    /** The table can show the repositories in another order than the exercise. */
    protected repositoryIndex(repository: AuxiliaryRepository): number {
        return this.programmingExercise().auxiliaryRepositories!.indexOf(repository);
    }

    toggleEditRepositoryCheckoutPath() {
        this.editRepositoryCheckoutPath.update((editRepositoryCheckoutPath) => !editRepositoryCheckoutPath);
    }

    updateSubmissionBuildPlanCheckoutDirectories(buildPlanCheckoutDirectoriesDTO: BuildPlanCheckoutDirectoriesDTO) {
        this.submissionBuildPlanCheckoutRepositories.set(buildPlanCheckoutDirectoriesDTO);
    }

    onAssigmentRepositoryCheckoutPathChange(event: string) {
        this.programmingExercise().buildConfig!.assignmentCheckoutPath = event;
        // We need to create a new object to trigger the change detection
        this.programmingExercise().buildConfig = deepClone(this.programmingExercise().buildConfig!);
    }

    onTestRepositoryCheckoutPathChange(event: string) {
        this.programmingExercise().buildConfig!.testCheckoutPath = event;
        // We need to create a new object to trigger the change detection
        this.programmingExercise().buildConfig = deepClone(this.programmingExercise().buildConfig!);
    }

    onSolutionRepositoryCheckoutPathChange(event: string) {
        this.programmingExercise().buildConfig!.solutionCheckoutPath = event;
        // We need to create a new object to trigger the change detection
        this.programmingExercise().buildConfig = deepClone(this.programmingExercise().buildConfig!);
    }

    private fetchAndInitializeTakenTitlesAndShortNames() {
        const courseId = this.courseId() ?? this.programmingExercise().course?.id;
        if (courseId) {
            this.exerciseService.getExistingExerciseDetailsInCourse(courseId, ExerciseType.PROGRAMMING).subscribe((exerciseDetails: CourseExistingExerciseDetailsType) => {
                this.alreadyUsedExerciseNames.set(exerciseDetails.exerciseTitles ?? new Set());
                this.alreadyUsedShortNames.set(exerciseDetails.shortNames ?? new Set());
            });
        }
    }

    private generateShortNameWhenInSimpleMode() {
        const shouldNotGenerateShortName = !this.isSimpleMode() || this.programmingExerciseCreationConfig().isEdit;
        if (shouldNotGenerateShortName) {
            this.isShortNameFromAdvancedMode.set(this.isShortNameFieldValid());
            return;
        }
        let newShortName = this.exerciseTitle() ?? this.programmingExercise().title;
        if (this.isImport() || this.isShortNameFromAdvancedMode()) {
            newShortName = this.programmingExercise().shortName;
        }

        if (newShortName && newShortName.length > 3) {
            const sanitizedShortName = removeSpecialCharacters(newShortName).slice(0, PROGRAMMING_EXERCISE_SHORT_NAME_MAX_LENGTH);
            // noinspection UnnecessaryLocalVariableJS: not inlined because the variable name improves readability
            const uniqueShortName = this.ensureShortNameIsUnique(sanitizedShortName);
            this.programmingExercise().shortName = uniqueShortName;
        }

        this.updateIsShortNameValid();
    }

    private defineShortNameOnEditModeChangeIfNotDefinedInAdvancedMode() {
        if (this.isSimpleMode()) {
            this.updateIsShortNameValid();
        }
    }

    private updateIsShortNameValid() {
        this.isShortNameFieldValid.set(this.getIsShortNameFieldValid());
    }

    private getIsShortNameFieldValid() {
        return this.shortNameField() === undefined || this.shortNameField()?.control?.status === 'VALID' || this.shortNameField()?.control?.status === 'DISABLED';
    }

    private ensureShortNameIsUnique(shortName: string): string {
        let newShortName = shortName;
        let counter = 1;
        while (this.alreadyUsedShortNames().has(newShortName)) {
            if (counter > MAXIMUM_TRIES_TO_GENERATE_UNIQUE_SHORT_NAME) {
                this.alertService.error('artemisApp.error.shortNameGenerationFailed');
                break;
            }
            // Truncate the base so that base + counter suffix still fits within the max length.
            const suffix = `${counter}`;
            const truncatedBase = shortName.slice(0, PROGRAMMING_EXERCISE_SHORT_NAME_MAX_LENGTH - suffix.length);
            newShortName = `${truncatedBase}${suffix}`;
            counter++;
        }
        return newShortName;
    }
}
