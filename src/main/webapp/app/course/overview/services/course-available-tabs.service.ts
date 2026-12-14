import { OnDestroy, Service, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, finalize, of, shareReplay, skip, switchMap, take, tap } from 'rxjs';
import { CourseAvailableTabs } from 'app/course/shared/entities/course-available-tabs.model';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { AccountService } from 'app/core/auth/account.service';
import { onUserChange } from 'app/core/auth/user-change.util';
import { currentNavigationId } from 'app/course/overview/services/navigation-scope';

/**
 * Holds which course overview tabs are available for the course the user is currently in.
 *
 * Both the {@link CourseOverviewGuard} (which decides before a tab route activates) and the course container (which
 * renders the sidebar from it) read the same value, so entering a course costs exactly one `available-tabs` request and
 * selecting a tab therefore costs one request no matter which of them asks first.
 *
 * What is held is scoped to a single router navigation, so the guard and the sidebar of one tab selection share one
 * response while the next selection asks again. A course whose content changed — a lecture published, an exam made
 * visible — therefore shows the new tab on the next click rather than only after a page reload.
 */
@Service()
export class CourseAvailableTabsService implements OnDestroy {
    private readonly courseManagementService = inject(CourseManagementService);
    private readonly accountService = inject(AccountService);
    private readonly router = inject(Router);
    private readonly featureToggleService = inject(FeatureToggleService);

    private readonly state = signal<{ courseId: number; navigationId: number; tabs: CourseAvailableTabs } | undefined>(undefined);
    private inFlightRequest?: { courseId: number; navigationId: number; observable: Observable<CourseAvailableTabs> };

    private readonly smartQuizzesActive$ = this.featureToggleService.getFeatureToggleActive(FeatureToggle.SmartQuizzes);
    // A real toggle change invalidates a guard's completed response even if the course sidebar has not mounted yet.
    private readonly smartQuizzesSubscription = this.smartQuizzesActive$.pipe(skip(1)).subscribe(() => this.state.set(undefined));
    private readonly authenticationStateSubscription = onUserChange(this.accountService, () => this.clear());

    ngOnDestroy(): void {
        this.clear();
        this.authenticationStateSubscription?.unsubscribe();
        this.smartQuizzesSubscription.unsubscribe();
    }

    /**
     * The available tabs for the given course, or undefined when they are not currently held for it.
     * @param courseId the course to read the tabs for
     */
    tabsFor(courseId: number): CourseAvailableTabs | undefined {
        const current = this.state();
        // Guard on `current` itself: with optional chaining alone, an undefined courseId would compare equal to the
        // undefined of an empty state and wrongly report a hit
        return current && current.courseId === courseId && current.navigationId === currentNavigationId(this.router) ? current.tabs : undefined;
    }

    /**
     * Fetches the available tabs from the server and holds them as the current course's tabs, replacing whatever was
     * held before.
     * @param courseId the course to fetch the tabs for
     */
    load(courseId: number): Observable<CourseAvailableTabs> {
        const navigationId = currentNavigationId(this.router);
        const observable = this.smartQuizzesActive$.pipe(
            // If the platform setting changes during a request, every reader must receive the new server answer.
            switchMap(() => this.courseManagementService.getCourseAvailableTabs(courseId)),
            take(1),
            tap((tabs) => {
                if (this.inFlightRequest?.observable === observable && currentNavigationId(this.router) === navigationId) {
                    this.state.set({ courseId, navigationId, tabs });
                }
            }),
            finalize(() => {
                if (this.inFlightRequest?.observable === observable) {
                    this.inFlightRequest = undefined;
                }
            }),
            shareReplay({ bufferSize: 1, refCount: true }),
        );
        this.inFlightRequest = { courseId, navigationId, observable };
        return observable;
    }

    /**
     * Returns this navigation's held tabs or shares an unfinished request for the course. Concurrent readers therefore
     * cost one request, while a later navigation still fetches fresh availability.
     * @param courseId the course to get the tabs for
     */
    loadIfNeeded(courseId: number): Observable<CourseAvailableTabs> {
        const tabs = this.tabsFor(courseId);
        if (tabs) {
            return of(tabs);
        }
        const request = this.inFlightRequest;
        return request?.courseId === courseId && request.navigationId === currentNavigationId(this.router) ? request.observable : this.load(courseId);
    }

    /**
     * Drops the held tabs and prevents an older request from replacing them, so the next visit fetches again.
     */
    clear(): void {
        this.state.set(undefined);
        this.inFlightRequest = undefined;
    }
}
