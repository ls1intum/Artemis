import { Component, computed, input, model, output } from '@angular/core';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ExerciseImportComponent } from 'app/exercise/import/exercise-import.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

/**
 * Lets the instructor pick an existing exercise of the given type, or an exported file, to import into an exercise
 * group. The dialog is created while it is open, so every opening starts on the list of existing exercises with an empty search.
 */
@Component({
    selector: 'jhi-exam-exercise-import-dialog',
    templateUrl: './exam-exercise-import-dialog.component.html',
    imports: [ArtemisTranslatePipe, ExerciseImportComponent, TumAetUiDialogComponent],
})
export class ExamExerciseImportDialogComponent {
    readonly visible = model(false);
    readonly exerciseType = input.required<ExerciseType>();
    /** The course of the exam, which owns the problem statement images of an exercise imported from a file. */
    readonly courseId = input.required<number>();
    /** Emits the exercise to import. An exercise read from a file has no id. */
    readonly imported = output<Exercise>();

    protected readonly headerKey = computed(() =>
        this.exerciseType() === ExerciseType.FILE_UPLOAD ? 'artemisApp.fileUploadExercise.home.importLabel' : `artemisApp.${this.exerciseType()}Exercise.home.importLabel`,
    );
}
