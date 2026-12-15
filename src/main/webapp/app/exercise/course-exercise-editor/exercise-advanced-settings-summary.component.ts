import { Component, input } from '@angular/core';
import { TranslateDirective } from 'app/foundation/language/translate.directive';

@Component({
    selector: 'jhi-exercise-advanced-settings-summary',
    templateUrl: './exercise-advanced-settings-summary.component.html',
    imports: [TranslateDirective],
})
export class ExerciseAdvancedSettingsSummaryComponent {
    readonly settings = input.required<readonly string[]>();
}
