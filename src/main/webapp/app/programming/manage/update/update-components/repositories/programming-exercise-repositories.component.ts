import { Component, computed, effect, inject, input, model, signal, viewChild, viewChildren } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { PROFILE_LOCALCI } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { ProgrammingExercise, ProgrammingLanguage } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseCreationConfig } from 'app/programming/manage/update/programming-exercise-creation-config';
import { ProgrammingExerciseRepositoryAndBuildPlanDetailsComponent } from 'app/programming/shared/build-details/programming-exercise-repository-and-build-plan-details/programming-exercise-repository-and-build-plan-details.component';
import { TableEditableFieldComponent } from 'app/shared-ui/table/editable-field/table-editable-field.component';
import { ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { auxiliaryRepositoryInputId } from 'app/programming/manage/update/programming-exercise-form-sections';
import { ButtonSize, ButtonType } from 'app/shared-ui/components/buttons/button/button.component';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { ProgrammingExerciseEditCheckoutDirectoriesComponent } from 'app/programming/shared/build-details/programming-exercise-edit-checkout-directories/programming-exercise-edit-checkout-directories.component';
import { BuildPlanCheckoutDirectoriesDTO } from 'app/programming/shared/entities/build-plan-checkout-directories-dto';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { RemoveAuxiliaryRepositoryButtonComponent } from '../../remove-auxiliary-repository-button.component';
import { ButtonComponent } from 'app/shared-ui/components/buttons/button/button.component';
import { AddAuxiliaryRepositoryButtonComponent } from '../../add-auxiliary-repository-button.component';
import { AuxiliaryRepository } from 'app/programming/shared/entities/programming-exercise-auxiliary-repository-model';
import { CellTemplateRef, ColumnDef, TableViewComponent, TableViewOptions } from 'app/shared-ui/table-view/table-view';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { deepClone } from 'app/foundation/util/deep-clone.util';

@Component({
    selector: 'jhi-programming-exercise-repositories',
    templateUrl: './programming-exercise-repositories.component.html',
    styleUrls: ['../../../../shared/programming-exercise-form.css'],
    imports: [
        TranslateDirective,
        HelpIconComponent,
        FormsModule,
        ProgrammingExerciseRepositoryAndBuildPlanDetailsComponent,
        ProgrammingExerciseEditCheckoutDirectoriesComponent,
        TableEditableFieldComponent,
        RemoveAuxiliaryRepositoryButtonComponent,
        ButtonComponent,
        AddAuxiliaryRepositoryButtonComponent,
        TableViewComponent,
        ArtemisTranslatePipe,
        TumAetUiInputDirective,
        TumAetUiMessageComponent,
    ],
    host: { class: 'block' },
})
export class ProgrammingExerciseRepositoriesComponent {
    private readonly profileService = inject(ProfileService);

    protected readonly auxiliaryRepositoryInputId = auxiliaryRepositoryInputId;
    protected readonly ButtonType = ButtonType;
    protected readonly ButtonSize = ButtonSize;
    protected readonly faPlus = faPlus;

    readonly programmingExercise = input.required<ProgrammingExercise>();
    readonly programmingExerciseCreationConfig = input.required<ProgrammingExerciseCreationConfig>();
    readonly isImport = input.required<boolean>();
    readonly isEditFieldDisplayedRecord = input.required<Record<ProgrammingExerciseInputField, boolean>>();
    readonly shortNameValid = input.required<boolean>();
    readonly showAuxiliaryRepositories = input(false);
    /** The language and the checkout of the solution are passed separately, because the form changes them in place, which would not update the preview. */
    readonly programmingLanguage = input<ProgrammingLanguage>();
    readonly checkoutSolutionRepository = input(false);
    readonly isAuxiliaryRepositoryInputValid = model.required<boolean>();

    private readonly tableEditableFields = viewChildren(TableEditableFieldComponent);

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

    readonly editRepositoryCheckoutPath = signal(false);
    readonly submissionBuildPlanCheckoutRepositories = signal<BuildPlanCheckoutDirectoriesDTO>(undefined!);

    protected readonly isLocalCIEnabled = signal(this.profileService.isProfileActive(PROFILE_LOCALCI));

    constructor() {
        effect((onCleanup) => {
            const subscriptions = this.tableEditableFields().map((field) => field.editingInput?.valueChanges?.subscribe(() => this.updateIsAuxiliaryRepositoryInputValid()));
            onCleanup(() => subscriptions.forEach((subscription) => subscription?.unsubscribe()));
            this.updateIsAuxiliaryRepositoryInputValid();
        });
    }

    protected checkoutPathsEditable(): boolean {
        return this.isLocalCIEnabled() && !this.isImport() && !this.programmingExerciseCreationConfig().isEdit && this.isEditFieldDisplayedRecord().editRepositoriesCheckoutPath;
    }

    private updateIsAuxiliaryRepositoryInputValid(): void {
        // While editing is not possible the inputs are not in the page, so nothing can be said about the values.
        if (this.isEditFieldDisplayedRecord().addAuxiliaryRepository) {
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
}
