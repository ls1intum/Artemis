import { CanDeactivate, NavigationCancel, NavigationCancellationCode, NavigationEnd, NavigationError, NavigationSkipped, Router } from '@angular/router';
import { Service, inject } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { ComponentCanDeactivate } from 'app/foundation/guard/can-deactivate.model';

@Service()
export class PendingChangesGuard implements CanDeactivate<ComponentCanDeactivate> {
    private translateService = inject(TranslateService);
    private router = inject(Router);

    /**
     * The component the user agreed to leave in the current navigation. A guard of the target can redirect that navigation, for example the logo link to `/`,
     * which redirects to the course list. The redirect starts a new navigation away from the same component, which must not ask a second time.
     */
    private confirmedLeave?: ComponentCanDeactivate;

    constructor() {
        this.router.events.subscribe((event) => {
            const finished = event instanceof NavigationEnd || event instanceof NavigationError || event instanceof NavigationSkipped || event instanceof NavigationCancel;
            const redirected = event instanceof NavigationCancel && event.code === NavigationCancellationCode.Redirect;
            if (finished && !redirected) {
                this.confirmedLeave = undefined;
            }
        });
    }

    /**
     * Function which returns whether a component can be deactivated
     * @param component the component to leave. Angular passes `null` when the route has no active component, e.g. while it is being destroyed, and there are no
     *                  pending changes to protect then.
     *
     * @returns boolean | Observable<boolean>
     */
    canDeactivate(component: ComponentCanDeactivate | null): boolean {
        if (!component || component === this.confirmedLeave || component.canDeactivate()) {
            return true;
        }
        const warning = component.canDeactivateWarning || this.translateService.instant('pendingChanges');
        if (!confirm(warning)) {
            return false;
        }
        this.confirmedLeave = component;
        return true;
    }
}
