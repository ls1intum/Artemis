import { TranslateService } from '@ngx-translate/core';
import { Service, Type, inject } from '@angular/core';
import { TumAetUiDialogRef, TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { ExerciseUpdateWarningComponent } from 'app/exercise/exercise-update-warning/exercise-update-warning.component';
import dayjs from 'dayjs/esm';

@Service()
export class ExerciseUpdateWarningService {
    private modalService = inject(TumAetUiDialogService);
    private readonly translateService = inject(TranslateService);

    private dialogRef!: TumAetUiDialogRef<void, ExerciseUpdateWarningComponent>; // assigned when the warning modal is opened in checkExerciseBeforeUpdate()

    instructionDeleted = false;
    creditChanged = false;
    usageCountChanged = false;
    immediateReleaseWarning = '';
    isSaving = false;

    isExamMode = false;

    /**
     * Open the modal with the given content for the given exercise.
     * @param component the content that should be shown
     */
    open(component: Type<ExerciseUpdateWarningComponent>): TumAetUiDialogRef<void, ExerciseUpdateWarningComponent> {
        const modalRef = this.modalService.open<ExerciseUpdateWarningComponent, void>(component, {
            size: 'large',
            showHeader: false,
            ariaLabel: this.translateService.instant('artemisApp.exercise.update.warning.warning'),
            dismissableMask: false,
            inputValues: {
                instructionDeleted: this.instructionDeleted,
                creditChanged: this.creditChanged,
                usageCountChanged: this.usageCountChanged,
                immediateReleaseWarning: this.immediateReleaseWarning,
            },
        });

        return modalRef;
    }

    /**
     * check if there might be unwanted changes and inform the instructor by opening warning modal before updating the exercise
     *
     * @param exercise the exercise for which the modal should be shown
     * @param backupExercise the previous version of the exercise, absent for creation and import
     * @param isExamMode flag that indicates if the exercise is part of an exam
     */
    checkExerciseBeforeUpdate(exercise: Exercise, backupExercise: Exercise | undefined, isExamMode: boolean): Promise<TumAetUiDialogRef<void, ExerciseUpdateWarningComponent>> {
        if (exercise.course?.testCourse) {
            return new Promise<TumAetUiDialogRef<void, ExerciseUpdateWarningComponent>>((resolve) => resolve(this.dialogRef));
        }

        this.initializeVariables(isExamMode);
        if (backupExercise) {
            this.loadExercise(exercise, backupExercise);
        }
        this.checkImmediateRelease(exercise, backupExercise);
        return new Promise<TumAetUiDialogRef<void, ExerciseUpdateWarningComponent>>((resolve) => {
            if (this.creditChanged || this.instructionDeleted || this.usageCountChanged || this.immediateReleaseWarning) {
                this.dialogRef = this.open(ExerciseUpdateWarningComponent);
            }
            resolve(this.dialogRef);
        });
    }

    /**
     * Resets all possible warnings and checks if the exercise is part of an exam
     */
    initializeVariables(isExamMode: boolean) {
        this.instructionDeleted = false;
        this.creditChanged = false;
        this.usageCountChanged = false;
        this.immediateReleaseWarning = '';
        this.isExamMode = isExamMode;
    }

    /**
     * check if the changes affect the existing results
     *  1. check if a grading criterion is deleted
     *  2. check for each grading instruction if:
     *          - it is deleted
     *          - the credit is changed
     *          - usage count is changed
     *
     * @param exercise the exercise for which the modal should be shown
     * @param backupExercise the previous version of the exercise
     */
    loadExercise(exercise: Exercise, backupExercise: Exercise): void {
        // check each grading criterion
        backupExercise.gradingCriteria?.forEach((backupCriterion) => {
            // find same grading criterion in backup exercise (necessary if the order has been changed)
            const updatedCriterion = exercise.gradingCriteria?.find((criterion) => criterion.id === backupCriterion.id);

            if (updatedCriterion) {
                backupCriterion.structuredGradingInstructions?.forEach((backupGradingInstruction) => {
                    const updatedGradingInstruction = updatedCriterion.structuredGradingInstructions?.find(
                        (gradingInstruction) => gradingInstruction.id === backupGradingInstruction.id,
                    );
                    if (updatedGradingInstruction) {
                        this.checkGradingInstruction(updatedGradingInstruction, backupGradingInstruction);
                    } else {
                        this.instructionDeleted = true;
                    }
                });
            } else {
                this.instructionDeleted = true;
            }
        });
    }

    /**
     * 1. compare backupInstruction and instruction
     * 2. set flags based on detected changes
     *
     * @param gradingInstruction changed instruction
     * @param backupGradingInstruction original not changed instruction
     */
    checkGradingInstruction(gradingInstruction: GradingInstruction, backupGradingInstruction: GradingInstruction): void {
        // checking whether structured grading instruction credits or usageCount changed
        this.creditChanged = this.creditChanged || gradingInstruction.credits !== backupGradingInstruction.credits;
        this.usageCountChanged = this.usageCountChanged || gradingInstruction.usageCount !== backupGradingInstruction.usageCount;
    }

    /**
     * Checks if the exercise will be released immediately to students and if students did not see the exercise before
     *
     * @param exercise the updated exercise
     * @param backupExercise the optional exercise before the update that might already be released
     */
    checkImmediateRelease(exercise: Exercise, backupExercise: Exercise | undefined) {
        const noReleaseDate = !exercise.releaseDate || !dayjs(exercise.releaseDate).isValid();
        const creationOrReleaseDateBefore = !backupExercise || !exercise.id || (backupExercise.releaseDate && dayjs(backupExercise.releaseDate).isValid());
        if (noReleaseDate && !this.isExamMode && creationOrReleaseDateBefore) {
            this.immediateReleaseWarning = exercise.startDate ? 'artemisApp.exercise.noReleaseDateWarning' : 'artemisApp.exercise.noReleaseAndStartDateWarning';
        }
    }
}
