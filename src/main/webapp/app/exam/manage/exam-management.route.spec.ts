import { describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, CanActivateFn, CanMatchFn, Route, Router, RouterStateSnapshot, Routes, UrlSegment } from '@angular/router';
import { Observable, firstValueFrom, of } from 'rxjs';
import { examManagementRoutes } from 'app/exam/manage/exam-management.route';
import { courseManagementRoutes } from 'app/course/manage/course-management.route';
import appRoutes from 'app/app.routes';
import { UserRouteAccessService } from 'app/core/auth/user-route-access-service';
import { ProjectorViewsComponent } from 'app/exam/manage/supervision/projector-views/projector-views.component';
import { IS_AT_LEAST_EDITOR, IS_AT_LEAST_TUTOR } from 'app/foundation/constants/authority.constants';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { canLeaveCodeEditorTutorAssessmentContainer } from 'app/programming/manage/assess/code-editor-tutor-assessment-container/code-editor-tutor-assessment-container.guard';

describe('examManagementRoutes', () => {
    const TEXT_EXERCISE_PATH = ':examId/exercise-groups/:exerciseGroupId/text-exercises/:exerciseId';

    const shellRoute = examManagementRoutes.find((route) => route.path === '' && !!route.children?.length);
    const standaloneRoutes = examManagementRoutes.filter((route) => route !== shellRoute);

    const segmentsOf = (url: string) => url.split('/').map((path) => new UrlSegment(path, {}));

    /**
     * The full-width workspaces are matched before the shell, so anything they claim never reaches the shell's own
     * children. These guards keep that ordering from swallowing ordinary exam pages.
     */
    it('keeps the post-exam tutor training routes outside editor guards and resolvers', async () => {
        const root = appRoutes.find((route) => route.path === 'course-management' && !!route.loadChildren)!;
        const container = courseManagementRoutes.find((route) => route.path === '' && !!route.children)!;
        const examMount = container.children!.find((route) => route.path === ':courseId/exams')!;
        for (const ancestor of [root, container, examMount]) {
            expect(ancestor.canActivate).toBeUndefined();
            expect(ancestor.resolve).toBeUndefined();
        }
        expect(examMount.data?.['authorities']).toEqual(IS_AT_LEAST_TUTOR);
        const modeling = standaloneRoutes.find(
            (route) => route.path === ':examId/exercise-groups/:exerciseGroupId/modeling-exercises/:exerciseId/example-submissions/:exampleSubmissionId',
        )!;
        expect(modeling.resolve).toBeUndefined();
        expect(modeling.data?.['authorities']).toEqual(IS_AT_LEAST_TUTOR);
        expect(modeling.canActivate).toEqual([UserRouteAccessService]);
        const text = standaloneRoutes.find(
            (route) => route.path === ':examId/exercise-groups/:exerciseGroupId/text-exercises/:exerciseId/example-submissions/:exampleSubmissionId',
        )!;
        expect(text.resolve).toBeUndefined();
        expect(text.canActivate).toBeUndefined();
        const children = await (text.loadChildren as () => Promise<Routes>)();
        expect(children[0].resolve).toBeUndefined();
        expect(children[0].data?.['authorities']).toEqual(IS_AT_LEAST_TUTOR);
        expect(children[0].canActivate).toEqual([UserRouteAccessService]);
    });

    it('matches the full-width workspaces before the shell', () => {
        expect(shellRoute).toBeDefined();
        expect(examManagementRoutes.indexOf(shellRoute!)).toBe(examManagementRoutes.length - 1);
        expect(standaloneRoutes.some((route) => route.path === ':examId/test-runs/:testRunId/conduction')).toBe(true);
    });

    it('asks before leaving a programming assessment with unsaved changes, as in a course', () => {
        const assessmentRoutes = standaloneRoutes.filter((route) => /programming-exercises\/:exerciseId\/submissions\/:submissionId\/assessments?(\/|$)/.test(route.path ?? ''));
        expect(assessmentRoutes).toHaveLength(2);
        for (const route of assessmentRoutes) {
            expect(route.canDeactivate).toEqual([canLeaveCodeEditorTutorAssessmentContainer]);
        }
    });

    it('leaves the text exercise detail page to the shell and takes only its assessment editors', () => {
        const standaloneTextRoute = standaloneRoutes.find((route) => route.path === TEXT_EXERCISE_PATH);
        expect(standaloneTextRoute).toBeDefined();
        expect(shellRoute!.children?.some((route) => route.path === TEXT_EXERCISE_PATH)).toBe(true);

        // The lazily loaded config has an empty path of its own (the detail page), so without this guard the
        // standalone entry would claim the bare exercise url and render it without the exam sidebar and title bar.
        const canMatch = standaloneTextRoute!.canMatch?.[0] as CanMatchFn;
        expect(canMatch).toBeDefined();

        // The guard only reads the segments; the route and the partial snapshot are there to satisfy the signature.
        const snapshot = {} as Parameters<CanMatchFn>[2];
        const detailUrl = '39/exercise-groups/41/text-exercises/29';
        expect(canMatch({} as Route, segmentsOf(detailUrl), snapshot)).toBe(false);
        expect(canMatch({} as Route, segmentsOf(`${detailUrl}/submissions/7/assessment`), snapshot)).toBe(true);
        expect(canMatch({} as Route, segmentsOf(`${detailUrl}/submissions/new/assessment`), snapshot)).toBe(true);
    });

    it('marks exactly the forms with sections, so that the list of exams is closed beside them', () => {
        const marked = shellRoute!.children!.filter((route) => route.data?.hasFormSections).map((route) => route.path!);

        expect(marked).toEqual(expect.arrayContaining(['new', ':examId/edit', 'import/:examId']));
        expect(marked.filter((path) => path.includes('-exercises/'))).toHaveLength(16);
        expect(marked).toHaveLength(19);
        expect(marked.every((path) => /(^|\/)(new|edit|import\/:\w+|import-from-file)$/.test(path))).toBe(true);
    });

    it('keeps the exercise detail pages of the other exercise types inside the shell', () => {
        const detailPaths = [
            ':examId/exercise-groups/:exerciseGroupId/modeling-exercises/:exerciseId',
            ':examId/exercise-groups/:exerciseGroupId/programming-exercises/:exerciseId',
            ':examId/exercise-groups/:exerciseGroupId/file-upload-exercises/:exerciseId',
            ':examId/exercise-groups/:exerciseGroupId/quiz-exercises/:exerciseId',
        ];

        for (const path of detailPaths) {
            expect(
                shellRoute!.children?.some((route) => route.path === path),
                path,
            ).toBe(true);
            expect(
                standaloneRoutes.some((route) => route.path === path),
                path,
            ).toBe(false);
        }
    });

    describe('projector views page', () => {
        const SUPERVISION_PATH = ':examId/supervision';
        const supervisionRoute = shellRoute?.children?.find((route) => route.path === SUPERVISION_PATH);

        it('resolves to the projector views component', async () => {
            expect(supervisionRoute).toBeDefined();
            const component = await (supervisionRoute!.loadComponent as () => Promise<unknown>)();

            expect(component).toBe(ProjectorViewsComponent);
        });

        it('is an editor page before the exam detail route', () => {
            const children = shellRoute!.children ?? [];
            const supervisionIndex = children.indexOf(supervisionRoute!);
            const detailIndex = children.findIndex((route) => route.path === ':examId');

            expect(supervisionIndex).toBeGreaterThan(-1);
            expect(detailIndex).toBeGreaterThan(-1);
            expect(supervisionIndex).toBeLessThan(detailIndex);
            expect(supervisionRoute?.data?.['authorities']).toEqual(IS_AT_LEAST_EDITOR);
            expect(supervisionRoute?.data?.['pageTitle']).toBe('artemisApp.examSupervision.title');
        });

        it('guards the page with the user access check and the exam supervision feature toggle', async () => {
            expect(supervisionRoute?.canActivate).toHaveLength(2);
            expect(supervisionRoute?.canActivate?.[0]).toBe(UserRouteAccessService);
            expect(typeof supervisionRoute?.canActivate?.[1]).toBe('function');

            const getFeatureToggleActive = vi.fn().mockReturnValue(of(true));
            TestBed.configureTestingModule({
                providers: [
                    { provide: FeatureToggleService, useValue: { getFeatureToggleActive } },
                    { provide: Router, useValue: { createUrlTree: vi.fn() } },
                ],
            });
            const guard = supervisionRoute!.canActivate![1] as CanActivateFn;
            const result = TestBed.runInInjectionContext(() => guard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot)) as Observable<boolean>;

            await expect(firstValueFrom(result)).resolves.toBe(true);
            expect(getFeatureToggleActive).toHaveBeenCalledWith(FeatureToggle.ExamSupervision);
        });
    });
});
