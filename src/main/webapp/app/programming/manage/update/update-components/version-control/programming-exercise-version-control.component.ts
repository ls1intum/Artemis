import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { Component, input } from '@angular/core';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FormsModule } from '@angular/forms';
import { ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';

@Component({
    selector: 'jhi-programming-exercise-version-control',
    templateUrl: './programming-exercise-version-control.component.html',
    imports: [FormSectionComponent, TranslateDirective, FormsModule, HelpIconComponent, TumAetUiCheckboxComponent, TumAetUiInputDirective],
    host: { class: 'contents' },
})
export class ProgrammingExerciseVersionControlComponent {
    programmingExercise = input.required<ProgrammingExercise>();
    isEditFieldDisplayedRecord = input.required<Record<ProgrammingExerciseInputField, boolean>>();
}
