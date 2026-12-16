import { ChangeDetectionStrategy, Component } from '@angular/core';

/** Container for the `tumaet-ui-tab-panel` elements of a `tumaet-ui-tabs`, with the inner spacing below the tab list. */
@Component({
    selector: 'tumaet-ui-tab-panels',
    template: '<ng-content />',
    styleUrl: './tumaet-ui-tab-panels.component.css',
    host: {
        class: 'tumaet-ui-tab-panels',
    },
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiTabPanelsComponent {}
