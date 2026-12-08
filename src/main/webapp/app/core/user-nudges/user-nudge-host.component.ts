import { Component, ViewContainerRef, effect, inject, viewChild } from '@angular/core';
import { UserNudgeCoordinatorService } from 'app/core/user-nudges/user-nudge-coordinator.service';

/** Renders a single nudge selected by {@link UserNudgeCoordinatorService}. */
@Component({
    selector: 'jhi-user-nudge-host',
    template: '<ng-container #nudgeOutlet />',
})
export class UserNudgeHostComponent {
    private readonly userNudgeCoordinatorService = inject(UserNudgeCoordinatorService);
    private readonly nudgeOutlet = viewChild('nudgeOutlet', { read: ViewContainerRef });

    constructor() {
        effect(() => {
            const outlet = this.nudgeOutlet();
            const nudge = this.userNudgeCoordinatorService.activeNudge();
            if (!outlet) {
                return;
            }

            outlet.clear();
            if (nudge) {
                outlet.createComponent(nudge.component);
            }
        });
    }
}
