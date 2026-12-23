import { Component, input, output } from '@angular/core';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { CourseExerciseEditor } from './course-exercise-editor';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { CategorySelectorComponent } from 'app/exercise/category-selector/category-selector.component';
import { DifficultyPickerComponent } from 'app/exercise/difficulty-picker/difficulty-picker.component';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';

/**
 * The general section of the Text, Modeling and File Upload forms. The content of the host is the start of the section, except for
 * `generalSettingsEnd`, which is its end. The host has no box, so that the section is an item of the page.
 */
@Component({
    selector: 'jhi-course-exercise-general-settings',
    templateUrl: './course-exercise-general-settings.component.html',
    host: { class: 'contents' },
    imports: [FormSectionComponent, TranslateDirective, HelpIconComponent, CategorySelectorComponent, DifficultyPickerComponent],
})
export class CourseExerciseGeneralSettingsComponent {
    readonly exercise = input.required<Exercise>();
    readonly exerciseChange = output<Exercise>();
    readonly editorMode = input.required<CourseExerciseEditor>();
    readonly isExamMode = input.required<boolean>();
    readonly existingCategories = input.required<ExerciseCategory[]>();
    updateCategories(categories: ExerciseCategory[]): void {
        const exercise = this.exercise();
        exercise.categories = categories;
        this.exerciseChange.emit(exercise);
    }
}
