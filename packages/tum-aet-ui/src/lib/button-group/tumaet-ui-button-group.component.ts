import { ChangeDetectionStrategy, Component } from '@angular/core';

/**
 * Joins buttons into one segmented control by removing the inner corners and the borders between them. Its direct children must be either
 * all `tumaet-ui-button` or all native `<button tumAetUiButton>`; links are not joined. The host has the `group` role, so give it an
 * `aria-label` that names the set.
 */
@Component({
    selector: 'tumaet-ui-button-group',
    template: '<ng-content />',
    host: {
        role: 'group',
        class: 'tumaet-ui-button-group',
    },
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiButtonGroupComponent {}
