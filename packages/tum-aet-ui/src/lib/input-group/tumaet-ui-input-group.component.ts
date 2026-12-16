import { ChangeDetectionStrategy, Component } from '@angular/core';

/**
 * Joins a field and `tumaet-ui-input-group-addon` elements, such as a currency symbol or unit, into one control with shared borders. Place
 * them as direct children; the field can be an `input[tumAetUiInput]`, a `tumaet-ui-input-number` or a `tumaet-ui-date-picker`.
 */
@Component({
    selector: 'tumaet-ui-input-group',
    template: '<ng-content />',
    styleUrl: './tumaet-ui-input-group.component.css',
    host: {
        class: 'tumaet-ui-input-group',
    },
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiInputGroupComponent {}
