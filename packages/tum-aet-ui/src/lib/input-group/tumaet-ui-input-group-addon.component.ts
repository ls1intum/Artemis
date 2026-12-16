import { ChangeDetectionStrategy, Component } from '@angular/core';

/**
 * Text or icon beside the field of a `tumaet-ui-input-group`, such as a currency symbol or unit; its border follows the field's hover and
 * focus state. It is not part of the field's accessible name, so a unit the reader needs belongs in the label as well.
 */
@Component({
    selector: 'tumaet-ui-input-group-addon',
    template: '<ng-content />',
    styleUrl: './tumaet-ui-input-group-addon.component.css',
    host: {
        class:
            'tumaet-ui-input-group-addon tumaet:bg-control-background tumaet:text-muted tumaet:border-y ' +
            'tumaet:first:border-s tumaet:first:rounded-s-md tumaet:last:border-e tumaet:last:rounded-e-md',
    },
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiInputGroupAddonComponent {}
