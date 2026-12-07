import { Component, input, output } from '@angular/core';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { CourseExerciseEditor } from './course-exercise-editor';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { CategorySelectorComponent } from 'app/exercise/category-selector/category-selector.component';
import { DifficultyPickerComponent } from 'app/exercise/difficulty-picker/difficulty-picker.component';
import { TeamConfigFormGroupComponent } from 'app/exercise/team-config-form-group/team-config-form-group.component';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';

/** Category, difficulty and team controls shared by the Text and File Upload forms. */
@Component({
    selector: 'jhi-course-exercise-general-settings',
    templateUrl: './course-exercise-general-settings.component.html',
    imports: [TranslateDirective, HelpIconComponent, CategorySelectorComponent, DifficultyPickerComponent, TeamConfigFormGroupComponent],
})
export class CourseExerciseGeneralSettingsComponent {
    readonly exercise = input.required<Exercise>();
    readonly exerciseChange = output<Exercise>();
    readonly editorMode = input.required<CourseExerciseEditor>();
    readonly isExamMode = input.required<boolean>();
    readonly isImport = input.required<boolean>();
    readonly existingCategories = input.required<ExerciseCategory[]>();
    updateCategories(categories: ExerciseCategory[]): void {
        const exercise = this.exercise();
        exercise.categories = categories;
        this.exerciseChange.emit(exercise);
    }
}
