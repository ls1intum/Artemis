import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, CanActivateFn, Route, Router, RouterStateSnapshot } from '@angular/router';
import { Observable, firstValueFrom, of } from 'rxjs';
import routes from 'app/app.routes';
import { UserRouteAccessService } from 'app/core/auth/user-route-access-service';
import { SeatingPlanWindowComponent } from 'app/exam/manage/supervision/seating-plan/seating-plan-window.component';
import { ToiletSignWindowComponent } from 'app/exam/manage/supervision/toilet-sign/toilet-sign-window.component';
import { IS_AT_LEAST_EDITOR } from 'app/foundation/constants/authority.constants';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';

describe('app.routes', () => {
    function findRoute(path: string): Route | undefined {
        return routes.find((route) => route.path === path);
    }

    describe('admin route layout', () => {
        it('must NOT use the global module-background wrapper', () => {
            // Regression guard (#admin sidebar/layout): the AdminContainerComponent is a self-contained layout that
            // renders its own module-bg sidebar and content cards on the plain page background (like the course
            // layouts). Wrapping it in the global `module-bg m-3 p-3` card again makes the sidebar blend into the
            // wrapper (invisible) and adds excessive left/right margin. It must stay disabled for the admin section.
            const adminRoute = findRoute('admin');
            expect(adminRoute).toBeDefined();
            expect(adminRoute?.data?.['usesModuleBackground']).toBe(false);
        });
    });

    describe('user settings layout', () => {
        it('loads only the redesigned settings routes', () => {
            const settingsRoutes = routes.filter((route) => route.path === '' && route.loadChildren);

            const userSettingsRoutes = settingsRoutes.filter((route) => route.loadChildren?.toString().includes('app/account/user/settings'));

            expect(userSettingsRoutes).toHaveLength(1);
            expect(userSettingsRoutes[0].loadChildren?.toString()).toContain('app/account/user/settings/user-settings.route');
            expect(userSettingsRoutes[0].loadChildren?.toString()).not.toContain('settings-v2');
        });
    });

    describe('legacy course management overview', () => {
        it('redirects at the root with a relative target before loading the management routes', () => {
            const managementRoutes = routes.filter((route) => route.path === 'course-management');

            expect(managementRoutes[0]?.pathMatch).toBe('full');
            expect(managementRoutes[0]?.redirectTo).toBe('courses');
            expect(managementRoutes[1]?.loadChildren).toBeDefined();
        });
    });

    describe('seating-plan projector window', () => {
        const PROJECTOR_PATH = 'course-management/:courseId/exams/:examId/supervision/seating-plan';
        const projectorRoute = findRoute(PROJECTOR_PATH);

        it('resolves to the seating-plan window component', async () => {
            expect(projectorRoute).toBeDefined();
            const component = await (projectorRoute!.loadComponent as () => Promise<unknown>)();

            expect(component).toBe(SeatingPlanWindowComponent);
        });

        it('is placed before both lazy course-management entries', () => {
            const projectorIndex = routes.indexOf(projectorRoute!);
            const lazyManagementRoutes = routes.filter((route) => route.path === 'course-management' && !!route.loadChildren);
            const lazyExamRoutes = routes.filter((route) => route.path === 'course-management/:courseId/exams');

            expect(projectorIndex).toBeGreaterThan(-1);
            expect(lazyManagementRoutes).toHaveLength(1);
            expect(lazyExamRoutes).toHaveLength(1);
            expect(projectorIndex).toBeLessThan(routes.indexOf(lazyManagementRoutes[0]));
            expect(projectorIndex).toBeLessThan(routes.indexOf(lazyExamRoutes[0]));
        });

        it('hides the shell and the global overlays for an editor', () => {
            expect(projectorRoute?.data?.['authorities']).toEqual(IS_AT_LEAST_EDITOR);
            expect(projectorRoute?.data?.['showSkeleton']).toBe(false);
            expect(projectorRoute?.data?.['usesModuleBackground']).toBe(false);
            expect(projectorRoute?.data?.['hidePageRibbon']).toBe(true);
            expect(projectorRoute?.data?.['hideGlobalOverlays']).toBe(true);
        });

        it('guards the route with the user access check and the exam supervision feature toggle', async () => {
            expect(projectorRoute?.canActivate).toHaveLength(2);
            expect(projectorRoute?.canActivate?.[0]).toBe(UserRouteAccessService);
            expect(typeof projectorRoute?.canActivate?.[1]).toBe('function');

            const getFeatureToggleActive = vi.fn().mockReturnValue(of(true));
            TestBed.configureTestingModule({
                providers: [
                    { provide: FeatureToggleService, useValue: { getFeatureToggleActive } },
                    { provide: Router, useValue: { createUrlTree: vi.fn() } },
                ],
            });
            const guard = projectorRoute!.canActivate![1] as CanActivateFn;
            const result = TestBed.runInInjectionContext(() => guard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot)) as Observable<boolean>;

            await expect(firstValueFrom(result)).resolves.toBe(true);
            expect(getFeatureToggleActive).toHaveBeenCalledWith(FeatureToggle.ExamSupervision);
        });
    });

    describe('toilet-sign projector window', () => {
        const TOILET_SIGN_PATH = 'course-management/:courseId/exams/:examId/supervision/toilet-sign';
        const toiletSignRoute = findRoute(TOILET_SIGN_PATH);

        it('resolves to the toilet-sign window component', async () => {
            expect(toiletSignRoute).toBeDefined();
            const component = await (toiletSignRoute!.loadComponent as () => Promise<unknown>)();

            expect(component).toBe(ToiletSignWindowComponent);
        });

        it('is placed before both lazy course-management entries', () => {
            const toiletSignIndex = routes.indexOf(toiletSignRoute!);
            const lazyManagementRoutes = routes.filter((route) => route.path === 'course-management' && !!route.loadChildren);
            const lazyExamRoutes = routes.filter((route) => route.path === 'course-management/:courseId/exams');

            expect(toiletSignIndex).toBeGreaterThan(-1);
            expect(lazyManagementRoutes).toHaveLength(1);
            expect(lazyExamRoutes).toHaveLength(1);
            expect(toiletSignIndex).toBeLessThan(routes.indexOf(lazyManagementRoutes[0]));
            expect(toiletSignIndex).toBeLessThan(routes.indexOf(lazyExamRoutes[0]));
        });

        it('hides the shell and the global overlays for an editor', () => {
            expect(toiletSignRoute?.data?.['authorities']).toEqual(IS_AT_LEAST_EDITOR);
            expect(toiletSignRoute?.data?.['showSkeleton']).toBe(false);
            expect(toiletSignRoute?.data?.['usesModuleBackground']).toBe(false);
            expect(toiletSignRoute?.data?.['hidePageRibbon']).toBe(true);
            expect(toiletSignRoute?.data?.['hideGlobalOverlays']).toBe(true);
        });

        it('guards the route with the user access check and the exam supervision feature toggle', async () => {
            expect(toiletSignRoute?.canActivate).toHaveLength(2);
            expect(toiletSignRoute?.canActivate?.[0]).toBe(UserRouteAccessService);
            expect(typeof toiletSignRoute?.canActivate?.[1]).toBe('function');

            const getFeatureToggleActive = vi.fn().mockReturnValue(of(true));
            TestBed.configureTestingModule({
                providers: [
                    { provide: FeatureToggleService, useValue: { getFeatureToggleActive } },
                    { provide: Router, useValue: { createUrlTree: vi.fn() } },
                ],
            });
            const guard = toiletSignRoute!.canActivate![1] as CanActivateFn;
            const result = TestBed.runInInjectionContext(() => guard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot)) as Observable<boolean>;

            await expect(firstValueFrom(result)).resolves.toBe(true);
            expect(getFeatureToggleActive).toHaveBeenCalledWith(FeatureToggle.ExamSupervision);
        });
    });
});
