import { Component, inject } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { HttpResponse } from '@angular/common/http';
import { ActivatedRoute, Route, RouteReuseStrategy, Router, Routes, UrlSegment, UrlSegmentGroup, UrlTree, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { TranslateService } from '@ngx-translate/core';
import { Subject, of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { COURSE_MANAGEMENT_EXTENSION_ROUTES } from './course-management-extension-routes';
import { courseManagementRoutes, presentationAssessmentUrlMatcher } from 'app/course/manage/course-management.route';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { PendingChangesGuard } from 'app/foundation/guard/pending-changes.guard';
import { FaqResolve } from 'app/communication/faq/faq-resolve.service';
import { ArtemisRouteReuseStrategy } from 'app/core/config/artemis-route-reuse.strategy';
import { PresentationAssessmentManagementComponent } from 'app/presentation/manage/presentation-assessment-management.component';
import { PresentationAssessmentService } from 'app/presentation/manage/presentation-assessment.service';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { SidebarCardMediumComponent } from 'app/course/sidebar/sidebar-card-medium/sidebar-card-medium.component';
import { SidebarCardItemComponent } from 'app/course/sidebar/sidebar-card-item/sidebar-card-item.component';
import { IS_AT_LEAST_INSTRUCTOR, IS_AT_LEAST_TUTOR } from 'app/foundation/constants/authority.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { GocastGuard } from 'app/videosource/gocast/gocast-guard.service';
import { UserRouteAccessService } from 'app/core/auth/user-route-access-service';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { HyperionGuard } from 'app/hyperion/shared/hyperion-guard.service';

@Component({ template: '' })
class CourseRouteDataProbe {
    readonly route = inject(ActivatedRoute);
}

function useDataProbe(route: Route): Route {
    return route.children ? { ...route, children: route.children.map(useDataProbe) } : { ...route, loadComponent: undefined, component: CourseRouteDataProbe };
}

function presentationRoutes(routes: Routes): Routes {
    return routes.flatMap((route) => (route.matcher === presentationAssessmentUrlMatcher ? [route] : presentationRoutes(route.children ?? [])));
}

async function setUpPresentationNavigation() {
    const findAllByCourseId = vi.fn((courseId: number) =>
        of(new HttpResponse({ body: [42, 43].map((id) => ({ id, title: `Course ${courseId}`, courseId, exerciseId: 7, instances: [] })) })),
    );
    const create = vi.fn().mockReturnValue(of(new HttpResponse({ body: { id: 43 } })));
    const getTitlesForCourseForStaff = vi.fn(() => of([]));
    const routes = presentationRoutes(courseManagementRoutes);
    expect(routes).toHaveLength(1);
    // Keep the real route data and component; isolate authorization and the surrounding course shell.
    await TestBed.configureTestingModule({
        providers: [
            provideRouter([{ path: 'course-management/:courseId', children: routes.map((route) => ({ ...route, canActivate: [], resolve: {} })) }]),
            { provide: RouteReuseStrategy, useClass: ArtemisRouteReuseStrategy },
            { provide: PresentationAssessmentService, useValue: { findAllByCourseId, create } },
            { provide: ExerciseService, useValue: { getTitlesForCourseForStaff } },
            { provide: AlertService, useValue: { success: vi.fn(), addAlert: vi.fn() } },
            { provide: TranslateService, useValue: { instant: (key: string) => key, onLangChange: new Subject(), onTranslationChange: new Subject() } },
        ],
    })
        .overrideComponent(PresentationAssessmentManagementComponent, {
            set: {
                imports: [SidebarCardMediumComponent],
                template: `
                    @for (item of sidebarData().pinnedData; track item.id) {
                        <jhi-medium-sidebar-card [sidebarItem]="item" />
                    }
                    @for (item of sidebarData().groupedData?.['linkedToExercise']?.entityData; track item.id) {
                        <jhi-medium-sidebar-card [sidebarItem]="item" [itemSelected]="true" />
                    }
                `,
            },
        })
        .overrideComponent(SidebarCardItemComponent, { set: { template: '' } })
        .compileComponents();
    const harness = await RouterTestingHarness.create();
    return { harness, findAllByCourseId, create, getTitlesForCourseForStaff };
}

describe('presentation assessment url matcher', () => {
    const segmentsOf = (path: string) => path.split('/').map((segment) => new UrlSegment(segment, {}));

    it.each([
        ['presentations', {}],
        ['presentations/42', { presentationId: '42' }],
        ['presentations/42/exercises/7', { presentationId: '42', exerciseId: '7' }],
    ])('matches %s and extracts its parameters', (path, expectedParams) => {
        const segments = segmentsOf(path);

        const result = presentationAssessmentUrlMatcher(segments, {} as UrlSegmentGroup, {} as Route);

        expect(result?.consumed).toEqual(segments);
        expect(Object.fromEntries(Object.entries(result?.posParams ?? {}).map(([name, segment]) => [name, segment.path]))).toEqual(expectedParams);
    });

    it.each(['lectures', 'presentations/42/exercises', 'presentations/42/lectures/7', 'presentations/42/exercises/7/teams', 'other/presentations'])('does not match %s', (path) => {
        expect(presentationAssessmentUrlMatcher(segmentsOf(path), {} as UrlSegmentGroup, {} as Route)).toBeNull();
    });
});

describe('presentation assessment route access', () => {
    it('should open the presentation page for tutors', () => {
        const [route] = presentationRoutes(courseManagementRoutes);

        expect(route.data?.['authorities']).toEqual(IS_AT_LEAST_TUTOR);
    });
});

describe('presentation course navigation', () => {
    it.each(['presentations', 'presentations/42', 'presentations/42/exercises/7'])('reloads the course and targets subsequent writes correctly for %s', async (path) => {
        const { harness, findAllByCourseId, create, getTitlesForCourseForStaff } = await setUpPresentationNavigation();
        const first = await harness.navigateByUrl(`/course-management/1/${path}`, PresentationAssessmentManagementComponent);
        const second = await harness.navigateByUrl(`/course-management/2/${path}`, PresentationAssessmentManagementComponent);
        expect(second).toBe(first);
        expect(second.courseId()).toBe(2);
        expect(second.presentationAssessments()[0].courseId).toBe(2);
        expect(findAllByCourseId).toHaveBeenCalledWith(1);
        expect(findAllByCourseId).toHaveBeenCalledWith(2);
        expect(getTitlesForCourseForStaff).toHaveBeenCalledWith(1);
        expect(getTitlesForCourseForStaff).toHaveBeenCalledWith(2);
        const detail = await harness.navigateByUrl('/course-management/2/presentations/42/exercises/7', PresentationAssessmentManagementComponent);
        const loadCount = findAllByCourseId.mock.calls.length;
        const exerciseLoadCount = getTitlesForCourseForStaff.mock.calls.length;
        const selected = await harness.navigateByUrl('/course-management/2/presentations/43/exercises/7', PresentationAssessmentManagementComponent);
        expect(selected).toBe(detail);
        expect(selected.selectedPresentationId()).toBe(43);
        expect(selected.contentReady()).toBe(true);
        const selectedLink = harness.routeNativeElement?.querySelector('a[href="/course-management/2/presentations/43/exercises/7"]');
        expect(selectedLink?.parentElement?.classList.contains('bg-selected')).toBe(true);
        const overviewLink = harness.routeNativeElement?.querySelector('a[href="/course-management/2/presentations"]');
        expect(overviewLink?.parentElement?.classList.contains('bg-selected')).toBe(false);
        expect(selected.sidebarData().groupedData?.['linkedToExercise'].entityData.find((item) => item.id === 43)?.routerLink).toBe(
            '/course-management/2/presentations/43/exercises/7',
        );
        expect(findAllByCourseId).toHaveBeenCalledTimes(loadCount);
        expect(getTitlesForCourseForStaff).toHaveBeenCalledTimes(exerciseLoadCount);
        second.handlePresentationDialogSave({ presentationAssessment: { title: 'New presentation', maxPoints: 10 } });
        expect(create).toHaveBeenCalledWith(2, expect.objectContaining({ title: 'New presentation' }));
    });

    it('keeps the component and its loaded data when moving between the overview, a presentation and an exercise-linked presentation', async () => {
        const { harness, findAllByCourseId, getTitlesForCourseForStaff } = await setUpPresentationNavigation();
        const overview = await harness.navigateByUrl('/course-management/1/presentations', PresentationAssessmentManagementComponent);
        const loadCount = findAllByCourseId.mock.calls.length;
        const exerciseLoadCount = getTitlesForCourseForStaff.mock.calls.length;

        const presentation = await harness.navigateByUrl('/course-management/1/presentations/42', PresentationAssessmentManagementComponent);
        const linkedPresentation = await harness.navigateByUrl('/course-management/1/presentations/43/exercises/7', PresentationAssessmentManagementComponent);
        const backToOverview = await harness.navigateByUrl('/course-management/1/presentations', PresentationAssessmentManagementComponent);

        expect(presentation).toBe(overview);
        expect(linkedPresentation).toBe(overview);
        expect(backToOverview).toBe(overview);
        expect(findAllByCourseId).toHaveBeenCalledTimes(loadCount);
        expect(getTitlesForCourseForStaff).toHaveBeenCalledTimes(exerciseLoadCount);
    });
});

describe('courseManagementRoutes', () => {
    const containerRoute = courseManagementRoutes.find((route) => route.path === '' && !!route.children?.length);

    it('does not handle the removed management overview inside the lazy route tree', () => {
        const overviewRoute = courseManagementRoutes.find((route) => route.path === '' && !route.children);

        expect(overviewRoute).toBeUndefined();
        expect(containerRoute).toBeDefined();
    });

    // Regression guard for #13189: the CourseManagementContainerComponent renders a full-bleed layout (its own
    // sidebar, title bar, and module-bg content box), so it must NOT be wrapped in the app-level module-background
    // card (see app.component.html). It must therefore declare usesModuleBackground: false explicitly to override the
    // parent `course-management` route's usesModuleBackground: true. Angular 22 inherits parent route data down to the
    // deepest activated child, so without this explicit false the container was wrapped
    // and shifted right, clipping content at the right edge.
    it('renders the container route full-bleed (usesModuleBackground: false)', () => {
        expect(containerRoute!.data?.['usesModuleBackground']).toBe(false);
    });

    // The course creation page brings the same frame itself (title bar above a scrolling card), so the app-level card
    // would nest a second background around it.
    it('renders the course creation route full-bleed (usesModuleBackground: false)', () => {
        const creationRoute = courseManagementRoutes.find((route) => route.path === 'new');

        expect(creationRoute!.data?.['usesModuleBackground']).toBe(false);
    });

    it('preloads the assessment, exercise and extension routes with tutor metadata', () => {
        const children = containerRoute!.children?.find((route) => route.path === ':courseId' && route.children)?.children ?? [];
        const lazyRoutes = children.filter((route) => route.path === '' && route.loadChildren);
        expect(lazyRoutes).toHaveLength(9);
        const extensions: Routes = [{ path: 'optional-exercise' }];
        TestBed.configureTestingModule({ providers: [{ provide: COURSE_MANAGEMENT_EXTENSION_ROUTES, useValue: extensions }] });
        expect(TestBed.runInInjectionContext(() => lazyRoutes[3].loadChildren!())).toBe(extensions);
        for (const route of lazyRoutes) {
            expect(route.data).toEqual({ authorities: IS_AT_LEAST_TUTOR });
            expect(route.canActivate).toBeUndefined();
            expect(route.canMatch).toBeUndefined();
        }
        const redirects = children.filter((route) => route.redirectTo === 'exercises');
        expect(redirects.map((route) => route.path)).toEqual(['text-exercises', 'modeling-exercises', 'file-upload-exercises', 'quiz-exercises', 'programming-exercises']);
        expect(children.indexOf(lazyRoutes[1])).toBeLessThan(children.indexOf(redirects[0]));
        expect(children.indexOf(redirects[4])).toBeLessThan(children.indexOf(lazyRoutes[2]));
    });

    it('resolves settings once per visit and shares the course across FAQ pages', async () => {
        const sections = containerRoute!.children!.flatMap((route) => {
            if (route.path === ':courseId/settings') return [route];
            if (route.path !== ':courseId' || !route.children) return [];
            return [{ ...route, children: route.children.filter((child) => child.path === 'settings' || child.path === 'faqs') }];
        });
        const findForManagement = vi.fn((id: string) => of(new HttpResponse({ body: { id: Number(id) } })));
        const faq = { id: 8 };
        TestBed.configureTestingModule({
            providers: [
                provideRouter([{ path: 'course-management', children: sections.map(useDataProbe) }]),
                { provide: RouteReuseStrategy, useClass: ArtemisRouteReuseStrategy },
                { provide: UserRouteAccessService, useValue: { canActivate: () => true } },
                { provide: CourseManagementService, useValue: { findForManagement } },
                { provide: FaqResolve, useValue: { resolve: () => faq } },
                { provide: PendingChangesGuard, useValue: { canDeactivate: () => true } },
            ],
        });

        const harness = await RouterTestingHarness.create();
        const editor = await harness.navigateByUrl('/course-management/1/settings', CourseRouteDataProbe);
        expect(editor.route.snapshot.data.course.id).toBe(1);
        expect(findForManagement).toHaveBeenCalledTimes(1);

        const list = await harness.navigateByUrl('/course-management/1/faqs', CourseRouteDataProbe);
        const course = list.route.snapshot.data.course;
        expect(course.id).toBe(1);
        expect(findForManagement).toHaveBeenCalledTimes(2);
        const create = await harness.navigateByUrl('/course-management/1/faqs/new', CourseRouteDataProbe);
        expect(create.route.parent!.snapshot.data.course).toBe(course);
        const edit = await harness.navigateByUrl('/course-management/1/faqs/8/edit', CourseRouteDataProbe);
        expect(edit.route.parent!.snapshot.data).toMatchObject({ course, faq });
        expect(findForManagement).toHaveBeenCalledTimes(2);

        const returned = await harness.navigateByUrl('/course-management/1/settings', CourseRouteDataProbe);
        expect(returned.route.snapshot.data.course).not.toBe(course);
        expect(findForManagement).toHaveBeenCalledTimes(3);
        const switched = await harness.navigateByUrl('/course-management/2/settings', CourseRouteDataProbe);
        expect(switched).not.toBe(returned);
        expect(switched.route.snapshot.data.course.id).toBe(2);
        expect(findForManagement).toHaveBeenCalledTimes(4);
    });

    it('asks before the form of a course is left with unsaved changes', () => {
        const settings = containerRoute!
            .children!.flatMap((route) => [route, ...(route.children ?? [])])
            .find((route) => route.path === 'settings' || route.path === ':courseId/settings');

        expect(settings!.canDeactivate).toEqual([PendingChangesGuard]);
        expect(courseManagementRoutes.find((route) => route.path === 'new')!.canDeactivate).toEqual([PendingChangesGuard]);
    });

    it('provides course grading inside the management container', () => {
        expect(containerRoute!.children?.some((route) => route.path === ':courseId/grading')).toBe(true);
    });

    it('provides team pages inside the management container', () => {
        expect(containerRoute!.children?.some((route) => route.path === ':courseId/exercises/:exerciseId/teams')).toBe(true);
    });

    it('redirects direct Smart Quizzes navigation when the feature is disabled', async () => {
        const route = containerRoute!.children!.find((candidate) => candidate.path === ':courseId/smart-quizzes')!;
        const getFeatureToggleActive = vi.fn(() => of(false));
        TestBed.configureTestingModule({
            providers: [
                provideRouter([{ path: 'course-management', children: [route] }]),
                { provide: UserRouteAccessService, useValue: { canActivate: () => true } },
                { provide: HyperionGuard, useValue: { canActivate: () => true } },
                { provide: FeatureToggleService, useValue: { getFeatureToggleActive } },
            ],
        });

        const harness = await RouterTestingHarness.create();
        await harness.navigateByUrl('/course-management/1/smart-quizzes');

        expect(TestBed.inject(Router).url).toBe('/');
        expect(getFeatureToggleActive).toHaveBeenCalledWith(FeatureToggle.SmartQuizzes);
    });

    it('provides instructor-only TUM.Live course connection management', () => {
        const route = containerRoute!.children?.find((candidate) => candidate.path === ':courseId/gocast-binding');

        expect(route).toBeDefined();
        expect(route!.data?.['authorities']).toEqual(IS_AT_LEAST_INSTRUCTOR);
        expect(route!.canActivate).toEqual([UserRouteAccessService, GocastGuard]);
    });

    it('blocks direct TUM.Live course connection navigation when the integration is unavailable', () => {
        TestBed.configureTestingModule({
            providers: [provideRouter([]), GocastGuard, { provide: ProfileService, useValue: { isGocastEnabled: () => false } }],
        });

        const result = TestBed.inject(GocastGuard).canActivate();
        expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe('/courses');
    });

    it('allows direct TUM.Live course connection navigation when the integration is available', () => {
        const route = containerRoute!.children?.find((candidate) => candidate.path === ':courseId/gocast-binding');
        expect(route?.canActivate).toContain(GocastGuard);
        TestBed.configureTestingModule({
            providers: [provideRouter([]), GocastGuard, { provide: ProfileService, useValue: { isGocastEnabled: () => true } }],
        });

        expect(TestBed.inject(GocastGuard).canActivate()).toBe(true);
    });
});
