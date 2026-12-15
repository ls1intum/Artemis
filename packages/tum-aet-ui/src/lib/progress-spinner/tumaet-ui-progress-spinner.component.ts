import { ChangeDetectionStrategy, Component, input } from '@angular/core';

/**
 * Indeterminate loading indicator, for a wait of unknown length. The host is a busy `status` element: give it an `ariaLabel` that says
 * what is loading. It is 100px square; set both width and height on the host to resize it.
 */
@Component({
    selector: 'tumaet-ui-progress-spinner',
    templateUrl: './tumaet-ui-progress-spinner.component.html',
    styleUrl: './tumaet-ui-progress-spinner.component.css',
    host: {
        class: 'tumaet-ui-progress-spinner',
        role: 'status',
        'aria-busy': 'true',
        '[attr.aria-label]': 'ariaLabel()',
    },
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiProgressSpinnerComponent {
    readonly ariaLabel = input<string>();
}
