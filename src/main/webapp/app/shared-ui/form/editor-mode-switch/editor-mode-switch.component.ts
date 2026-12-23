import { Component, input, output } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TumAetUiSelectButtonComponent } from '@tumaet/ui-angular/select-button';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faBars } from '@fortawesome/free-solid-svg-icons/faBars';
import { faSliders } from '@fortawesome/free-solid-svg-icons/faSliders';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';

/** Switches an exercise form between its simple and its advanced view. */
@Component({
    selector: 'jhi-editor-mode-switch',
    templateUrl: './editor-mode-switch.component.html',
    imports: [FormsModule, TumAetUiSelectButtonComponent, TumAetUiTooltipDirective, FaIconComponent, ArtemisTranslatePipe, TranslateDirective],
    host: { 'data-testid': 'editor-mode-switch' },
})
export class EditorModeSwitchComponent {
    readonly simple = input.required<boolean>();
    /** Translation key that says why the mode cannot be changed right now. Setting it disables the switch. */
    readonly disabledReason = input<string>();
    readonly simpleChange = output<boolean>();

    protected readonly reasonId = 'editor-mode-switch-reason';

    protected readonly options = [
        {
            simple: true,
            icon: faBars,
            labelKey: 'artemisApp.exercise.form.mode.simple',
            nameKey: 'artemisApp.exercise.form.mode.simpleName',
            tooltipKey: 'artemisApp.programmingExercise.home.simpleModeTooltip',
        },
        {
            simple: false,
            icon: faSliders,
            labelKey: 'artemisApp.exercise.form.mode.advanced',
            nameKey: 'artemisApp.exercise.form.mode.advancedName',
            tooltipKey: 'artemisApp.programmingExercise.home.advancedModeTooltip',
        },
    ];
}
