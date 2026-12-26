import { Component, input, output } from '@angular/core';
import { DifficultyLevel } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { DifficultyPickerComponent } from 'app/exercise/difficulty-picker/difficulty-picker.component';

@Component({
    selector: 'jhi-programming-exercise-difficulty',
    templateUrl: './programming-exercise-difficulty.component.html',
    styleUrls: ['../../../../shared/programming-exercise-form.css'],
    imports: [TranslateDirective, DifficultyPickerComponent],
})
export class ProgrammingExerciseDifficultyComponent {
    programmingExercise = input.required<ProgrammingExercise>();
    readonly programmingExerciseChange = output<ProgrammingExercise>();
    readonly difficulty = input.required<DifficultyLevel | undefined>();
}
