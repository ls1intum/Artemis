import { ResolveData, Route } from '@angular/router';
import { UserRouteAccessService } from 'app/core/auth/user-route-access-service';
import { IS_AT_LEAST_EDITOR } from 'app/foundation/constants/authority.constants';

interface ExerciseUpdateRouteConfig {
    loadComponent: NonNullable<Route['loadComponent']>;
    pageTitle: string;
    resolve?: ResolveData;
}

interface ExerciseUpdateRouteOptions {
    /** Replaces the page title of the exercise type, e.g. for an import. */
    pageTitle?: string;
    canDeactivate?: Route['canDeactivate'];
}

/** Shares the update component, resolver and editor access policy between course and exam routes.
 * Paths, title overrides and leaving guards stay with the caller because those differ between contexts.
 */
export function createExerciseUpdateRoute(config: ExerciseUpdateRouteConfig): (path: string, options?: ExerciseUpdateRouteOptions) => Route {
    return (path, { pageTitle = config.pageTitle, canDeactivate } = {}) => {
        const route: Route = {
            path,
            loadComponent: config.loadComponent,
            data: { authorities: IS_AT_LEAST_EDITOR, pageTitle, hasFormSections: true },
            canActivate: [UserRouteAccessService],
        };
        if (config.resolve) {
            route.resolve = config.resolve;
        }
        if (canDeactivate) {
            route.canDeactivate = canDeactivate;
        }
        return route;
    };
}
