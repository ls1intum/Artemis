import { Component, computed, effect, inject, input, linkedSignal, output, signal, viewChild } from '@angular/core';
import { FormsModule, NgModel } from '@angular/forms';
import { PROGRAMMING_EXERCISE_SHORT_NAME_MAX_LENGTH, SHORT_NAME_PATTERN } from 'app/foundation/constants/input.constants';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseCreationConfig } from 'app/programming/manage/update/programming-exercise-creation-config';
import { ExerciseTitleChannelNameComponent } from 'app/exercise/exercise-title-channel-name/exercise-title-channel-name.component';
import { ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { removeSpecialCharacters } from 'app/foundation/util/utils';
import { CourseExistingExerciseDetailsType, ExerciseService } from 'app/exercise/services/exercise.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { DifficultyLevel, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { CustomNotIncludedInValidatorDirective } from 'app/foundation/validators/custom-not-included-in-validator.directive';
import { CategorySelectorComponent } from 'app/exercise/category-selector/category-selector.component';
import { ProgrammingExerciseDifficultyComponent } from '../difficulty/programming-exercise-difficulty.component';
import { KeyValuePipe } from '@angular/common';
import { RemoveKeysPipe } from 'app/foundation/pipes/remove-keys.pipe';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';

const MAXIMUM_TRIES_TO_GENERATE_UNIQUE_SHORT_NAME = 200;
/** A shorter title cannot yield a short name, which has at least three characters. */
export const MINIMUM_TITLE_LENGTH = 3;

/** The short name that follows from a title, or undefined when its Latin letters and digits do not form a valid one. */
function deriveShortName(title: string | undefined): string | undefined {
    const shortName = removeSpecialCharacters(title ?? '').slice(0, PROGRAMMING_EXERCISE_SHORT_NAME_MAX_LENGTH);
    return SHORT_NAME_PATTERN.test(shortName) ? shortName : undefined;
}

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
        CategorySelectorComponent,
        ProgrammingExerciseDifficultyComponent,
        KeyValuePipe,
        RemoveKeysPipe,
        TumAetUiInputDirective,
        TumAetUiMessageComponent,
    ],
    host: { class: 'contents' },
})
export class ProgrammingExerciseInformationComponent {
    private readonly exerciseService = inject(ExerciseService);
    private readonly alertService = inject(AlertService);

    protected readonly PROGRAMMING_EXERCISE_SHORT_NAME_MAX_LENGTH = PROGRAMMING_EXERCISE_SHORT_NAME_MAX_LENGTH;

    programmingExerciseCreationConfig = input.required<ProgrammingExerciseCreationConfig>();
    isImport = input.required<boolean>();
    isExamMode = input.required<boolean>();
    programmingExercise = input.required<ProgrammingExercise>();
    /** Passed on its own, because the checklist can change it in the same exercise object. */
    readonly difficulty = input<DifficultyLevel>();
    isSimpleMode = input.required<boolean>();
    isEditFieldDisplayedRecord = input.required<Record<ProgrammingExerciseInputField, boolean>>();
    courseId = input<number>();
    /** Whether the short name is valid or cannot be edited here. */
    private readonly currentShortName = linkedSignal(() => this.programmingExercise().shortName);
    private readonly shortNameEditable = computed(() => !this.programmingExercise().id || this.programmingExerciseCreationConfig().isImportFromExistingExercise);
    readonly isShortNameDisallowed = computed(() => this.shortNameEditable() && this.alreadyUsedShortNames().has(this.currentShortName() ?? ''));
    readonly isShortNameFieldValid = computed(() => {
        if (!this.shortNameField() || !this.shortNameEditable()) {
            return true;
        }
        const name = this.currentShortName() ?? '';
        return (
            name.length >= 3 &&
            name.length <= PROGRAMMING_EXERCISE_SHORT_NAME_MAX_LENGTH &&
            !!name.match(this.programmingExerciseCreationConfig().shortNamePattern) &&
            !this.isShortNameDisallowed()
        );
    });
    /** Emits the exercise after a derived short name was written onto it. The form was checked before that and has to look for problems again. */
    readonly programmingExerciseChange = output<ProgrammingExercise>();

    exerciseTitleChannelComponent = viewChild.required(ExerciseTitleChannelNameComponent);

    shortNameField = viewChild<NgModel>('shortName');

    /** Whether the user chose the short name: any valid one of the advanced mode, or an entry in the field that the simple mode shows. It no longer follows the title then. */
    private readonly isShortNameFromUser = signal(false);

    alreadyUsedExerciseNames = signal<Set<string>>(new Set());
    alreadyUsedShortNames = signal<Set<string>>(new Set());

    exerciseTitle = signal<string | undefined>(undefined);

    /**
     * The simple mode derives the short name of a new exercise from the title and hides the field. It shows the field while the title does not yield a short name, because
     * the user has to enter one then. A name that the user entered there stays visible, whatever the title becomes.
     */
    protected readonly isShortNameDisplayed = linkedSignal<{ simple: boolean; setting: boolean; fromUser: boolean; missing: boolean }, boolean>({
        source: () => {
            const title = this.exerciseTitle() ?? '';
            return {
                simple: this.isSimpleMode() && !this.programmingExerciseCreationConfig().isEdit,
                setting: this.isEditFieldDisplayedRecord().shortName,
                fromUser: this.isShortNameFromUser(),
                missing: title.length >= MINIMUM_TITLE_LENGTH && !deriveShortName(title),
            };
        },
        computation: ({ simple, setting, fromUser, missing }, previous) => {
            const isEnteredHere = fromUser && !!previous?.source.simple && previous.value;
            return setting || (simple && (fromUser ? isEnteredHere : missing));
        },
    }).asReadonly();

    constructor() {
        effect(() => {
            // Mirror the former ngOnChanges(programmingExercise): seed the working title from the bound exercise.
            this.exerciseTitle.set(this.programmingExercise().title);
        });

        effect(() => {
            this.generateShortNameWhenInSimpleMode();
        });

        effect(() => {
            this.fetchAndInitializeTakenTitlesAndShortNames();
        });
    }

    /**
     * Reacts to a title change emitted by the title/channel-name component. Updating {@link exerciseTitle} re-triggers the
     * short-name generation effect, which (in simple mode) derives a unique short name from the new title.
     * @param newTitle the new exercise title
     */
    updateShortName(newTitle: string) {
        this.exerciseTitle.set(newTitle);
    }

    /** In the simple mode the short name follows the title until the user enters one. */
    protected onShortNameEntered(shortName: string | undefined): void {
        this.programmingExercise().shortName = shortName;
        this.currentShortName.set(shortName);
        this.programmingExerciseChange.emit(this.programmingExercise());
        if (this.isSimpleMode() && shortName) {
            this.isShortNameFromUser.set(true);
        }
    }

    /** Leaving the field empty returns to the short name that follows from the title. While the user is still in the field, it waits for another entry. */
    protected onShortNameLeft(): void {
        if (this.isSimpleMode() && !this.programmingExercise().shortName) {
            this.isShortNameFromUser.set(false);
        }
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
            this.isShortNameFromUser.set(this.isShortNameFieldValid());
            return;
        }
        if (this.isShortNameFromUser() && this.isShortNameDisplayed()) {
            // The user sees the entry, and the field reports what is wrong with it.
            return;
        }
        let newShortName = this.exerciseTitle() ?? this.programmingExercise().title;
        if (this.isImport() || this.isShortNameFromUser()) {
            newShortName = this.programmingExercise().shortName;
        }

        const derivedShortName = deriveShortName(newShortName);
        if (derivedShortName) {
            const exercise = this.programmingExercise();
            const uniqueShortName = this.ensureShortNameIsUnique(derivedShortName);
            if (exercise.shortName !== uniqueShortName) {
                exercise.shortName = uniqueShortName;
                this.currentShortName.set(uniqueShortName);
                this.programmingExerciseChange.emit(exercise);
            }
        }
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
