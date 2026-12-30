import { Component, input } from '@angular/core';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';

@Component({
    selector: 'jhi-quiz-save-status',
    imports: [TranslateDirective, TumAetUiTooltipDirective],
    host: { class: 'contents' },
    template: `
        @if (saving()) {
            <span class="save-status save-status--pending" jhiTranslate="artemisApp.quizExercise.edit.saving"></span>
        } @else if (!pending()) {
            <span class="save-status save-status--saved" jhiTranslate="artemisApp.quizExercise.edit.saved"></span>
        } @else if (valid()) {
            <span class="save-status save-status--pending" jhiTranslate="artemisApp.quizExercise.edit.pendingChanges"></span>
        }
        @if (warnings().length) {
            <ng-template #warningDetails>
                @for (warning of warnings(); track warning) {
                    <p [jhiTranslate]="warning.translateKey" [translateValues]="warning.translateValues"></p>
                }
            </ng-template>
            <span class="save-status save-status--warning" [tumAetUiTooltip]="warningDetails" tumAetUiTooltipPlacement="top">
                <span jhiTranslate="artemisApp.quizExercise.edit.warning"></span>
                <span>({{ warnings().length }})</span>
            </span>
        }
    `,
})
export class QuizSaveStatusComponent {
    readonly saving = input.required<boolean>();
    readonly pending = input.required<boolean>();
    readonly valid = input.required<boolean>();
    readonly warnings = input.required<ValidationReason[]>();
}
