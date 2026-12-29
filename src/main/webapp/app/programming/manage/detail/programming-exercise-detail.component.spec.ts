import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

// Mock the diff.utils module to avoid Monaco Editor issues in tests — must be hoisted above imports.
vi.mock('app/programming/shared/utils/diff.utils', async () => ({
    ...(await vi.importActual<typeof import('app/programming/shared/utils/diff.utils')>('app/programming/shared/utils/diff.utils')),
    processRepositoryDiff: vi.fn().mockImplementation((templateFiles, solutionFiles) => {
        // Handle the case where files are undefined (when repository fetch fails)
        if (!templateFiles || !solutionFiles) {
            return Promise.resolve(undefined);
        }
        return Promise.resolve({
            diffInformations: [
                {
                    originalFileContent: 'testing line differences',
                    modifiedFileContent: 'testing line diff\nnew line',
                    originalPath: 'Example.java',
                    modifiedPath: 'Example.java',
                    diffReady: true,
                    fileStatus: 'unchanged',
                    lineChange: {
                        addedLineCount: 2,
                        removedLineCount: 1,
                    },
                    title: 'Example.java',
                },
            ],
            totalLineChange: {
                addedLineCount: 2,
                removedLineCount: 1,
            },
        } as RepositoryDiffInformation);
    }),
}));

import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router } from '@angular/router';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { Subject, of, throwError } from 'rxjs';
import { ProgrammingExerciseDetailComponent } from 'app/programming/manage/detail/programming-exercise-detail.component';
import { Signal } from '@angular/core';
import { ProgrammingExercise, ProgrammingLanguage } from 'app/programming/shared/entities/programming-exercise.model';
import { BuildPhasesTemplateService } from 'app/programming/shared/services/build-phases-template.service';
import { BuildContainer } from 'app/programming/shared/entities/build-plan-phases.model';
import { DetailType } from 'app/shared-ui/detail-overview-list/detail-overview-list.component';
import { ProgrammingExerciseBuildConfig } from 'app/programming/shared/entities/programming-exercise-build.config';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { Course } from 'app/course/shared/entities/course.model';
import dayjs from 'dayjs/esm';
import { provideTranslateService } from '@ngx-translate/core';
import { StatisticsService } from 'app/exercise/statistics-graph/service/statistics.service';
import { ExerciseManagementStatisticsDto } from 'app/exercise/statistics/exercise-management-statistics-dto';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ProgrammingExerciseGradingService } from 'app/programming/manage/services/programming-exercise-grading.service';
import { MockProgrammingExerciseService } from 'test/helpers/mocks/service/mock-programming-exercise.service';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { MockComponent, MockProvider } from 'ng-mocks';
import { AlertService, AlertType } from 'app/foundation/service/alert.service';
import { DeimosBatchTriggerResponse, DeimosService } from 'app/programming/shared/services/deimos.service';
import { ConsistencyCheckService } from 'app/programming/manage/consistency-check/consistency-check.service';
import { ErrorType } from 'app/programming/shared/entities/consistency-check-result.model';
import { ConsistencyCheckComponent } from 'app/programming/manage/consistency-check/consistency-check.component';
import { MockProgrammingExerciseGradingService } from 'test/helpers/mocks/service/mock-programming-exercise-grading.service';
import { ExerciseMode } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TemplateProgrammingExerciseParticipation } from 'app/exercise/shared/entities/participation/template-programming-exercise-participation.model';
import { SolutionProgrammingExerciseParticipation } from 'app/exercise/shared/entities/participation/solution-programming-exercise-participation.model';
import { HttpContext, HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { ProgrammingLanguageFeatureService } from 'app/programming/shared/services/programming-language-feature/programming-language-feature.service';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { SubmissionPolicyService } from 'app/programming/manage/services/submission-policy.service';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ProfileInfo, ProgrammingLanguageFeature } from 'app/core/layouts/profiles/profile-info.model';
import { MODULE_FEATURE_METIS, MODULE_FEATURE_PLAGIARISM, MODULE_FEATURE_SANDBOX, MODULE_FEATURE_SANDBOX_POLICY_SUGGESTION } from 'app/app.constants';
import { MetisExerciseConfigDTO } from 'app/metis/shared/entities/metis.model';
import { MetisService } from 'app/metis/shared/services/metis.service';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { TextDetail } from 'app/shared-ui/detail-overview-list/detail.model';
import { RepositoryDiffInformation } from 'app/programming/shared/utils/diff.utils';
import { MockResizeObserver } from 'test/helpers/mocks/service/mock-resize-observer';
import { HttpHeaders } from '@angular/common/http';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import { ExerciseDetailStatisticsComponent } from 'app/exercise/statistics/exercise-detail-statistic/exercise-detail-statistics.component';
import { DetailOverviewListComponent } from 'app/shared-ui/detail-overview-list/detail-overview-list.component';
import { DocumentationButtonComponent } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import * as downloadUtil from 'app/foundation/util/download.util';
import { EntityDeletionProgress, EntityDeletionStatus, EntityDeletionType } from 'app/shared-ui/delete-dialog/entity-deletion-progress.model';
import { EntityDeletionService } from 'app/shared-ui/delete-dialog/service/entity-deletion.service';
import { MockEntityDeletionService } from 'test/helpers/mocks/service/mock-entity-deletion.service';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { SandboxApi } from 'app/openapi/api/sandbox-api';
import { SandboxPolicySuggestionApi } from 'app/openapi/api/sandbox-policy-suggestion-api';
import { SandboxConfiguration } from 'app/openapi/model/sandbox-configuration';

describe('ProgrammingExerciseDetailComponent', () => {
    let comp: ProgrammingExerciseDetailComponent;
    let fixture: ComponentFixture<ProgrammingExerciseDetailComponent>;
    let statisticsService: StatisticsService;
    let exerciseService: ProgrammingExerciseService;
    let alertService: AlertService;
    let profileService: ProfileService;
    let submissionPolicyService: SubmissionPolicyService;
    let programmingLanguageFeatureService: ProgrammingLanguageFeatureService;
    let statisticsServiceStub: ReturnType<typeof vi.spyOn>;
    let submissionPolicyServiceStub: ReturnType<typeof vi.spyOn>;
    let findWithTemplateAndSolutionParticipationStub: ReturnType<typeof vi.spyOn>;
    let getTemplateRepositoryFilesStub: ReturnType<typeof vi.spyOn>;
    let getSolutionRepositoryFilesStub: ReturnType<typeof vi.spyOn>;
    let router: Router;

    const mockProgrammingExercise = {
        id: 1,
        categories: [{ category: 'Important' }],
        templateParticipation: {
            id: 1,
        } as TemplateProgrammingExerciseParticipation,
        solutionParticipation: {
            id: 2,
        } as SolutionProgrammingExerciseParticipation,
    } as ProgrammingExercise;

    const mockDiffInformation = {
        diffInformations: [
            {
                originalFileContent: 'testing line differences',
                modifiedFileContent: 'testing line diff\nnew line',
                originalPath: 'Example.java',
                modifiedPath: 'Example.java',
                diffReady: false,
                fileStatus: 'unchanged',
                lineChange: {
                    addedLineCount: 2,
                    removedLineCount: 1,
                },
                title: 'Example.java',
            },
        ],
        totalLineChange: {
            addedLineCount: 2,
            removedLineCount: 1,
        },
    } as unknown as RepositoryDiffInformation;

    it('combines repository, checkout, result and comparison rows while retaining build configuration fields', () => {
        const section = comp.getExerciseDetailsLanguageSection(mockProgrammingExercise);
        const details = section.details.filter((detail) => !!detail);
        expect(details.map((detail) => detail.type)).toContain('detail-repository-build-overview');
        expect(
            details.filter((detail) => ['detail-repository-buttons', 'detail-test-status', 'detail-checkout-directories', 'detail-diff-report'].includes(detail.type)),
        ).toHaveLength(0);
        expect(details.map((detail) => detail.title)).toContain('artemisApp.programmingExercise.programmingLanguage');
        expect(details.map((detail) => detail.title)).toContain('artemisApp.programmingExercise.packageName');
    });

    const exerciseStatistics = {
        averageScoreOfExercise: 50,
        maxPointsOfExercise: 10,
        absoluteAveragePoints: 5,
        scoreDistribution: [5, 0, 0, 0, 0, 0, 0, 0, 0, 5],
        numberOfExerciseScores: 10,
        numberOfParticipations: 10,
        numberOfStudentsOrTeamsInCourse: 10,
        participationsInPercent: 100,
        numberOfPosts: 4,
        numberOfResolvedPosts: 2,
        resolvedPostsInPercent: 50,
    } as ExerciseManagementStatisticsDto;

    const profileInfo = {
        activeProfiles: [],
        activeModuleFeatures: [MODULE_FEATURE_PLAGIARISM],
    } as unknown as ProfileInfo;

    const metisConfig: MetisExerciseConfigDTO = {
        exerciseId: 123,
        enabled: true,
        windowStart: dayjs('2026-11-03T10:00:00'),
        windowEnd: dayjs('2026-11-03T10:20:00'),
        mainQuestionCount: 3,
        maxFollowUpsPerQuestion: 2,
        minSecondsPerQuestion: 60,
        maxSecondsPerQuestion: 300,
        answerLength: 3,
        complexity: 3,
        likertScalePoints: 5,
        followUpThreshold: 3,
        reviewRequired: true,
    };
    const metisService = { config: vi.fn() };

    beforeEach(async () => {
        metisService.config.mockReset().mockReturnValue(of(metisConfig));
        await TestBed.configureTestingModule({
            imports: [],
            providers: [
                { provide: EntityDeletionService, useClass: MockEntityDeletionService },
                MockProvider(AlertService),
                MockProvider(TumAetUiDialogService),
                MockProvider(ProgrammingLanguageFeatureService),
                LocalStorageService,
                SessionStorageService,
                { provide: ActivatedRoute, useValue: new MockActivatedRoute() },
                { provide: MetisService, useValue: metisService },
                { provide: ProfileService, useValue: new MockProfileService() },
                { provide: ProgrammingExerciseGradingService, useValue: new MockProgrammingExerciseGradingService() },
                { provide: ProgrammingExerciseService, useClass: MockProgrammingExerciseService },
                { provide: Router, useClass: MockRouter },
                { provide: WebsocketService, useClass: MockWebsocketService },
                provideHttpClient(),
                provideHttpClientTesting(),
                provideTranslateService(),
            ],
        })
            // Mock the heavy presentational children so the eager zoneless render does not pull in
            // their own dependencies (e.g. TumAetUiDialogService) or crash on missing inputs (doughnut chart).
            .overrideComponent(ProgrammingExerciseDetailComponent, {
                remove: {
                    imports: [ExerciseDetailStatisticsComponent, DetailOverviewListComponent, DocumentationButtonComponent, ConsistencyCheckComponent],
                },
                add: {
                    imports: [
                        MockComponent(ExerciseDetailStatisticsComponent),
                        MockComponent(DetailOverviewListComponent),
                        MockComponent(DocumentationButtonComponent),
                        MockComponent(ConsistencyCheckComponent),
                    ],
                },
            })
            .compileComponents();

        // Mock the ResizeObserver, which is not available in the test environment
        global.ResizeObserver = vi.fn().mockImplementation((callback: ResizeObserverCallback) => {
            return new MockResizeObserver(callback);
        });

        fixture = TestBed.createComponent(ProgrammingExerciseDetailComponent);
        comp = fixture.componentInstance;

        statisticsService = TestBed.inject(StatisticsService);
        statisticsServiceStub = vi.spyOn(statisticsService, 'getExerciseStatistics').mockReturnValue(of(exerciseStatistics));
        alertService = TestBed.inject(AlertService);
        exerciseService = TestBed.inject(ProgrammingExerciseService);
        profileService = TestBed.inject(ProfileService);
        submissionPolicyService = TestBed.inject(SubmissionPolicyService);

        programmingLanguageFeatureService = TestBed.inject(ProgrammingLanguageFeatureService);
        router = TestBed.inject(Router);

        findWithTemplateAndSolutionParticipationStub = vi
            .spyOn(exerciseService, 'findWithTemplateAndSolutionParticipationAndLatestResults')
            .mockReturnValue(of(new HttpResponse<ProgrammingExercise>({ body: mockProgrammingExercise })));
        getTemplateRepositoryFilesStub = vi
            .spyOn(exerciseService, 'getTemplateRepositoryTestFilesWithContent')
            .mockReturnValue(of(new Map([[mockDiffInformation.diffInformations[0].originalPath, mockDiffInformation.diffInformations[0].originalFileContent ?? '']])));
        getSolutionRepositoryFilesStub = vi
            .spyOn(exerciseService, 'getSolutionRepositoryTestFilesWithContent')
            .mockReturnValue(of(new Map([[mockDiffInformation.diffInformations[0].modifiedPath, mockDiffInformation.diffInformations[0].modifiedFileContent ?? '']])));
        submissionPolicyServiceStub = vi.spyOn(submissionPolicyService, 'getSubmissionPolicyOfProgrammingExercise').mockReturnValue(of(undefined));

        vi.spyOn(profileService, 'getProfileInfo').mockReturnValue(profileInfo);
        vi.spyOn(programmingLanguageFeatureService, 'getProgrammingLanguageFeature').mockReturnValue({
            plagiarismCheckSupported: true,
        } as ProgrammingLanguageFeature);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('shows the saved title with its exercise type instead of the database ID', () => {
        const exercise = new ProgrammingExercise(new Course(), undefined);
        exercise.id = 21715;
        exercise.title = 'H01E01 - Lectures';
        comp.programmingExercise.set(exercise);
        fixture.detectChanges();

        const heading = fixture.nativeElement.querySelector('h1') as HTMLElement;
        expect(heading).not.toBeNull();
        expect(heading.textContent).toContain(exercise.title);
        expect(heading.textContent).not.toContain('21715');
        expect(heading.querySelector('fa-icon')).not.toBeNull();
    });

    it('keeps version history as a link and moves secondary actions into a small menu', () => {
        const exercise = new ProgrammingExercise(new Course(), undefined);
        exercise.id = 21715;
        exercise.title = 'H01E01 - Lectures';
        exercise.isAtLeastEditor = true;
        comp.programmingExercise.set(exercise);
        comp.baseResource.set('/course-management/1/programming-exercises/21715/');
        fixture.detectChanges();

        const history = fixture.nativeElement.querySelector('[data-testid="exercise-version-history"]') as HTMLAnchorElement;
        expect(history?.tagName).toBe('A');
        expect(router.createUrlTree).toHaveBeenCalledWith([comp.baseResource(), 'version-history'], expect.anything());
        expect(fixture.nativeElement.querySelector('[data-testid="exercise-more-actions"]')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="edit-in-editor-action"]')).toBeNull();
    });

    it.each(['/course-management/1/programming-exercises/21715', '/course-management/1/exams/2/exercise-groups/3/programming-exercises/21715'])(
        'provides direct editor access from the toolbar under %s',
        (base) => {
            const exercise = new ProgrammingExercise(new Course(), undefined);
            exercise.id = 21715;
            exercise.isAtLeastEditor = true;
            exercise.templateParticipation = { id: 42 };
            comp.programmingExercise.set(exercise);
            comp.baseResource.set(base);
            fixture.detectChanges();
            const editor = fixture.nativeElement.querySelector('[data-testid="edit-in-editor-action"]') as HTMLAnchorElement;
            expect(editor).not.toBeNull();
            expect(editor.closest('[data-testid="exercise-editing-actions"]')).not.toBeNull();
            expect(router.createUrlTree).toHaveBeenCalledWith([base, 'code-editor', 'TEMPLATE', 42], expect.anything());

            comp.programmingExercise.set(Object.assign(new ProgrammingExercise(new Course(), undefined), { id: 21715, templateParticipation: { id: 42 } }));
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('[data-testid="edit-in-editor-action"]')).toBeNull();
        },
    );

    it('names the compact editing links when their visible labels are hidden', () => {
        const exercise = new ProgrammingExercise(new Course(), undefined);
        exercise.id = 21715;
        exercise.isAtLeastEditor = true;
        comp.programmingExercise.set(exercise);
        fixture.detectChanges();
        const links = fixture.nativeElement.querySelectorAll('[data-testid="exercise-editing-actions"] a') as NodeListOf<HTMLAnchorElement>;
        expect(Array.from(links, (link) => link.getAttribute('aria-label'))).toEqual(['entity.action.edit', 'artemisApp.programmingExercise.configureGrading.shortTitle']);
    });

    it('omits More actions when the editor has no available secondary commands', () => {
        const exercise = new ProgrammingExercise(new Course(), undefined);
        exercise.id = 21715;
        exercise.isAtLeastEditor = true;
        exercise.programmingLanguage = ProgrammingLanguage.PYTHON;
        comp.programmingExercise.set(exercise);
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid="exercise-more-actions"]')).toBeNull();
    });

    it('shows the linked competencies on the imported exercise detail page', () => {
        const exercise = new ProgrammingExercise(new Course(), undefined);
        exercise.competencyLinks = [
            { competency: { title: 'Sorting' }, weight: 1 },
            { competency: { title: 'Searching' }, weight: 1 },
        ];
        expect(comp.getExerciseDetailsProblemSection(exercise).details).toContainEqual({
            title: 'artemisApp.competency.link.title',
            type: DetailType.Text,
            data: { text: 'Sorting, Searching' },
        });
    });

    it('runs the selected Deimos batch and restores the action after success or failure', () => {
        const response = new Subject<DeimosBatchTriggerResponse>();
        const trigger = vi
            .spyOn(TestBed.inject(DeimosService), 'triggerExerciseBatch')
            .mockReturnValueOnce(response)
            .mockReturnValueOnce(throwError(() => new Error('Unavailable')));
        const success = vi.spyOn(alertService, 'success');
        const error = vi.spyOn(alertService, 'error');
        const selection = { from: dayjs('2026-01-01'), to: dayjs('2026-01-07') };
        comp.programmingExercise.set(new ProgrammingExercise(new Course(), undefined));
        comp.triggerExerciseDeimosBatch(selection);
        expect(trigger).not.toHaveBeenCalled();

        comp.programmingExercise.set(mockProgrammingExercise);
        comp.triggerExerciseDeimosBatch(selection);
        expect(trigger).toHaveBeenCalledWith(mockProgrammingExercise.id, selection.from, selection.to);
        expect(comp['deimosSubmitting']()).toBe(true);
        response.next({ runId: 'batch', status: 'queued' });
        expect(comp['deimosSubmitting']()).toBe(false);
        expect(success).toHaveBeenCalledWith('artemisApp.deimos.trigger.success');
        comp.triggerExerciseDeimosBatch(selection);
        expect(comp['deimosSubmitting']()).toBe(false);
        expect(error).toHaveBeenCalledWith('artemisApp.deimos.trigger.error');
    });

    it('checks the displayed exercise for inconsistencies when an editor opens its details', () => {
        const check = vi.spyOn(TestBed.inject(ConsistencyCheckService), 'checkConsistencyForProgrammingExercise').mockReturnValue(of([{ type: ErrorType.TEMPLATE_REPO_MISSING }]));
        const warning = vi.spyOn(alertService, 'warning');
        comp.programmingExercise.set({ ...mockProgrammingExercise, isAtLeastEditor: false });
        comp.checkAndAlertInconsistencies();
        expect(check).not.toHaveBeenCalled();

        const exercise = { ...mockProgrammingExercise, isAtLeastEditor: true };
        comp.programmingExercise.set(exercise);
        comp.checkAndAlertInconsistencies();
        expect(check).toHaveBeenCalledWith(exercise.id);
        expect(warning).toHaveBeenCalledWith('artemisApp.consistencyCheck.inconsistenciesFoundAlert');
        comp.checkConsistencies(exercise);
        expect(comp.consistencyExercises()).toEqual([exercise]);
        expect(comp.showConsistencyCheck()).toBe(true);
    });

    it('downloads the selected exercise and reports a failed download', () => {
        comp.programmingExercise.set(mockProgrammingExercise);
        const response = new HttpResponse({ body: new Blob(['exercise']) });
        const exportExercise = vi
            .spyOn(exerciseService, 'exportInstructorExercise')
            .mockReturnValueOnce(of(response))
            .mockReturnValueOnce(throwError(() => new Error('Failed')));
        const download = vi.spyOn(downloadUtil, 'downloadZipFileFromResponse').mockImplementation(() => undefined);
        const success = vi.spyOn(alertService, 'success');
        const error = vi.spyOn(alertService, 'error');

        comp.downloadExercise();

        expect(exportExercise).toHaveBeenCalledWith(mockProgrammingExercise.id);
        expect(download).toHaveBeenCalledExactlyOnceWith(response);
        expect(success).toHaveBeenCalledWith('artemisApp.programmingExercise.export.successMessageExercise');

        comp.downloadExercise();
        expect(error).toHaveBeenCalledWith('error.exportFailed');
    });

    it('should reload on participation change', async () => {
        const fetchRepositoryFilesSpy = vi.spyOn(comp, 'fetchRepositoryFiles');
        vi.spyOn(exerciseService, 'getLatestResult').mockReturnValue({ successful: true });
        comp.programmingExercise.set(mockProgrammingExercise);
        comp.programmingExerciseBuildConfig = mockProgrammingExercise.buildConfig;
        comp.onParticipationChange();
        // Allow the synchronous observable chain and the from(handleDiff()) promise to settle
        await new Promise((r) => setTimeout(r, 0));
        expect(fetchRepositoryFilesSpy).toHaveBeenCalledOnce();
        expect(getTemplateRepositoryFilesStub).toHaveBeenCalledOnce();
        expect(getSolutionRepositoryFilesStub).toHaveBeenCalledOnce();
    });

    describe('onInit for course exercise', () => {
        const programmingExercise = new ProgrammingExercise(new Course(), undefined);
        programmingExercise.id = 123;

        beforeEach(() => {
            const route = TestBed.inject(ActivatedRoute);
            route.snapshot.data = { programmingExercise };
        });

        it('should not be in exam mode', async () => {
            // WHEN
            comp.ngOnInit();

            // THEN
            expect(findWithTemplateAndSolutionParticipationStub).toHaveBeenCalledOnce();
            expect(submissionPolicyServiceStub).toHaveBeenCalledOnce();
            expect(getTemplateRepositoryFilesStub).toHaveBeenCalledOnce();
            expect(getSolutionRepositoryFilesStub).toHaveBeenCalledOnce();
            expect(statisticsServiceStub).toHaveBeenCalledOnce();
            // Allow the from(handleDiff()) promise chain to settle
            await new Promise((r) => setTimeout(r, 0));
            // Verify that the route exercise is preserved but participations are updated from API
            expect(comp.programmingExercise().id).toBe(programmingExercise.id);
            expect(comp.programmingExercise().templateParticipation).toEqual(mockProgrammingExercise.templateParticipation);
            expect(comp.programmingExercise().solutionParticipation).toEqual(mockProgrammingExercise.solutionParticipation);
            expect(comp.isExamExercise()).toBe(false);
            expect(comp.doughnutStats().participationsInPercent).toBe(100);
            expect(comp.doughnutStats().resolvedPostsInPercent).toBe(50);
            expect(comp.doughnutStats().absoluteAveragePoints).toBe(5);
            expect(comp.repositoryDiffInformation).toBeDefined();
            expect(comp.repositoryDiffInformation!.diffInformations).toHaveLength(1);
        });

        it.each([
            [true, 1],
            [false, 0],
        ])('should check the consistency onInit only for users who are at least editors (isEditor=%s)', (isEditor: boolean, expectedChecks: number) => {
            const programmingExercise = new ProgrammingExercise(new Course(), undefined);
            programmingExercise.id = 123;
            programmingExercise.isAtLeastEditor = isEditor;
            TestBed.inject(ActivatedRoute).snapshot.data = { programmingExercise };
            const check = vi.spyOn(TestBed.inject(ConsistencyCheckService), 'checkConsistencyForProgrammingExercise').mockReturnValue(of([]));

            comp.ngOnInit();

            expect(check).toHaveBeenCalledTimes(expectedChecks);
        });

        it('should handle repositoryFilesError gracefully', async () => {
            // Create a fresh programming exercise for this test
            const testExercise = new ProgrammingExercise(new Course(), undefined);
            testExercise.id = 456; // Different ID to avoid conflicts

            // Set up the route snapshot data for this test
            const route = TestBed.inject(ActivatedRoute);
            route.snapshot.data = { programmingExercise: testExercise };

            const errorSpy = vi.spyOn(alertService, 'error');

            // Mock the repository file services to throw errors only for this test
            const templateFilesSpy = vi
                .spyOn(exerciseService, 'getTemplateRepositoryTestFilesWithContent')
                .mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
            const solutionFilesSpy = vi
                .spyOn(exerciseService, 'getSolutionRepositoryTestFilesWithContent')
                .mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));

            comp.ngOnInit();

            // The error should be reported, and the page stops waiting for the diff
            await vi.waitFor(() => expect(comp.lineChangesLoading).toBe(false));
            expect(errorSpy).toHaveBeenCalledWith('artemisApp.programmingExercise.repositoryFilesError');

            // Repository diff information should not be set due to the error
            expect(comp.repositoryDiffInformation).toBeUndefined();

            // Clean up the spies
            templateFilesSpy.mockRestore();
            solutionFilesSpy.mockRestore();
        });
    });

    describe('onInit for exam exercise', () => {
        const exam = { id: 4, course: { id: 6 } as Course } as Exam;
        const exerciseGroup = { id: 9, exam };
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.id = 123;
        programmingExercise.exerciseGroup = exerciseGroup;

        beforeEach(() => {
            const route = TestBed.inject(ActivatedRoute);
            route.snapshot.data = { programmingExercise };
        });

        it('should be in exam mode', async () => {
            // WHEN
            comp.ngOnInit();

            // THEN — assert call counts synchronously before any macrotask triggers the framework's
            // initial change detection (which would re-run ngOnInit once more in zoneless mode).
            expect(findWithTemplateAndSolutionParticipationStub).toHaveBeenCalledOnce();
            expect(statisticsServiceStub).toHaveBeenCalledOnce();
            expect(getTemplateRepositoryFilesStub).toHaveBeenCalledOnce();
            expect(getSolutionRepositoryFilesStub).toHaveBeenCalledOnce();

            // Allow the synchronous observable chain and the from(handleDiff()) promise to settle
            await new Promise((r) => setTimeout(r, 0));

            // Verify that the route exercise is preserved but participations are updated from API
            expect(comp.programmingExercise().id).toBe(programmingExercise.id);
            expect(comp.programmingExercise().exerciseGroup).toEqual(exerciseGroup);
            expect(comp.programmingExercise().templateParticipation).toEqual(mockProgrammingExercise.templateParticipation);
            expect(comp.programmingExercise().solutionParticipation).toEqual(mockProgrammingExercise.solutionParticipation);
            expect(comp.isExamExercise()).toBe(true);
            expect(comp.repositoryDiffInformation).toBeDefined();
            expect(comp.repositoryDiffInformation!.diffInformations).toHaveLength(1);
        });
    });

    describe('canAccessParticipationsAndScores', () => {
        /**
         * Helper to compute canAccessParticipationsAndScores like ngOnInit does.
         * This simulates what happens when route data is received.
         */
        const computeCanAccessParticipationsAndScores = () => {
            comp.canAccessParticipationsAndScores.set((comp.programmingExercise()?.isAtLeastTutor && !comp.isExamExercise()) || !!comp.programmingExercise()?.isAtLeastInstructor);
        };

        it('should return true for course exercise when user is at least tutor', () => {
            const programmingExercise = new ProgrammingExercise(new Course(), undefined);
            programmingExercise.id = 1;
            programmingExercise.isAtLeastTutor = true;
            programmingExercise.isAtLeastInstructor = false;

            comp.programmingExercise.set(programmingExercise);
            comp.isExamExercise.set(false);
            computeCanAccessParticipationsAndScores();

            expect(comp.canAccessParticipationsAndScores()).toBe(true);
        });

        it('should return false for course exercise when user is not at least tutor', () => {
            const programmingExercise = new ProgrammingExercise(new Course(), undefined);
            programmingExercise.id = 1;
            programmingExercise.isAtLeastTutor = false;
            programmingExercise.isAtLeastInstructor = false;

            comp.programmingExercise.set(programmingExercise);
            comp.isExamExercise.set(false);
            computeCanAccessParticipationsAndScores();

            expect(comp.canAccessParticipationsAndScores()).toBe(false);
        });

        it('should return false for exam exercise when user is only tutor', () => {
            const programmingExercise = new ProgrammingExercise(new Course(), undefined);
            programmingExercise.id = 1;
            programmingExercise.isAtLeastTutor = true;
            programmingExercise.isAtLeastInstructor = false;

            comp.programmingExercise.set(programmingExercise);
            comp.isExamExercise.set(true);
            computeCanAccessParticipationsAndScores();

            expect(comp.canAccessParticipationsAndScores()).toBe(false);
        });

        it('should return true for exam exercise when user is at least instructor', () => {
            const programmingExercise = new ProgrammingExercise(new Course(), undefined);
            programmingExercise.id = 1;
            programmingExercise.isAtLeastTutor = true;
            programmingExercise.isAtLeastInstructor = true;

            comp.programmingExercise.set(programmingExercise);
            comp.isExamExercise.set(true);
            computeCanAccessParticipationsAndScores();

            expect(comp.canAccessParticipationsAndScores()).toBe(true);
        });
    });

    it('should list the containers of the build plan with their phases in the language section', () => {
        const programmingExercise = new ProgrammingExercise(new Course(), undefined);
        programmingExercise.id = 123;
        programmingExercise.buildConfig = new ProgrammingExerciseBuildConfig();
        programmingExercise.buildConfig.buildPlanConfiguration = JSON.stringify({
            containers: [
                { name: 'instructor_tests', dockerImage: 'image-a:1', phases: [{ name: 'test', script: 'echo test', condition: 'ALWAYS', forceRun: false, resultPaths: [] }] },
                { name: 'student_tests', phases: [{ name: 'check', script: 'echo check', condition: 'ALWAYS', forceRun: false, resultPaths: [] }] },
            ],
        });
        comp.localCIEnabled.set(true);
        comp.defaultDockerImage.set('language-default:1');

        const section = comp.getExerciseDetailsLanguageSection(programmingExercise);

        const containersDetail = section.details.find((detail) => detail && detail.type === DetailType.ProgrammingBuildContainers);
        expect(containersDetail).toBeDefined();
        const data = (containersDetail as { data: { containers: BuildContainer[]; defaultDockerImage: Signal<string | undefined> } }).data;
        expect(data.containers.map((container) => container.name)).toEqual(['instructor_tests', 'student_tests']);
        expect(data.containers.map((container) => container.phases.map((phase) => phase.name))).toEqual([['test'], ['check']]);
        expect(data.defaultDockerImage()).toBe('language-default:1');
    });

    it('should resolve the language default image without rebuilding the rendered sections', () => {
        const programmingExercise = new ProgrammingExercise(new Course(), undefined);
        programmingExercise.id = 123;
        programmingExercise.programmingLanguage = ProgrammingLanguage.JAVA;
        programmingExercise.buildConfig = new ProgrammingExerciseBuildConfig();
        programmingExercise.buildConfig.buildPlanConfiguration = JSON.stringify({
            containers: [{ name: 'student_tests', phases: [{ name: 'check', script: 'echo check', condition: 'ALWAYS', forceRun: false, resultPaths: [] }] }],
        });
        comp.programmingExercise.set(programmingExercise);
        // getExerciseDetails reads the build config from this field, not from the exercise
        comp.programmingExerciseBuildConfig = programmingExercise.buildConfig;
        comp.localCIEnabled.set(true);
        comp.exerciseDetailSections.set(comp.getExerciseDetails());
        const renderedSections = comp.exerciseDetailSections();
        const containersDetail = renderedSections.flatMap((section) => section.details).find((detail) => detail && detail.type === DetailType.ProgrammingBuildContainers) as {
            data: { defaultDockerImage: Signal<string | undefined> };
        };
        expect(containersDetail.data.defaultDockerImage()).toBeUndefined();
        const getTemplateStub = vi.spyOn(TestBed.inject(BuildPhasesTemplateService), 'getTemplate').mockReturnValue(of({ dockerImage: 'language-default:1', phases: [] }));

        comp.loadDefaultDockerImage(programmingExercise);

        expect(getTemplateStub).toHaveBeenCalledOnce();
        expect(comp.defaultDockerImage()).toBe('language-default:1');
        expect(comp.exerciseDetailSections()).toBe(renderedSections);
        expect(containersDetail.data.defaultDockerImage()).toBe('language-default:1');
    });

    it('should not list build containers when the build plan has none', () => {
        const programmingExercise = new ProgrammingExercise(new Course(), undefined);
        programmingExercise.id = 123;
        programmingExercise.buildConfig = new ProgrammingExerciseBuildConfig();
        comp.localCIEnabled.set(true);

        const section = comp.getExerciseDetailsLanguageSection(programmingExercise);

        expect(section.details.some((detail) => detail && detail.type === DetailType.ProgrammingBuildContainers)).toBe(false);
    });

    it('should create details', () => {
        const programmingExercise = new ProgrammingExercise(new Course(), undefined);
        programmingExercise.id = 123;
        comp.programmingExercise.set(programmingExercise);

        const sections = comp.getExerciseDetails();
        expect(sections).toBeDefined();
    });

    describe('build time window details', () => {
        const windowStart = dayjs('2026-10-01T10:00:00Z');
        const windowEnd = dayjs('2026-10-01T12:00:00Z');

        const windowDetails = (buildTimeWindow?: { start?: dayjs.Dayjs; end?: dayjs.Dayjs }) => {
            const programmingExercise = new ProgrammingExercise(new Course(), undefined);
            programmingExercise.id = 123;
            programmingExercise.buildConfig!.advancedSettings = buildTimeWindow ? { buildTimeWindow } : undefined;
            comp.programmingExercise.set(programmingExercise);
            return comp
                .getExerciseDetailsLanguageSection(programmingExercise)
                .details.filter((detail) => !!detail && detail.type === DetailType.Date && detail.title?.includes('buildTimeWindow'));
        };

        it('should show no row for an exercise without a window', () => {
            expect(windowDetails()).toEqual([]);
        });

        it('should show the start and the end of the window', () => {
            expect(windowDetails({ start: windowStart, end: windowEnd })).toEqual([
                { type: DetailType.Date, title: 'artemisApp.programmingExercise.buildTimeWindow.start', data: { date: windowStart } },
                { type: DetailType.Date, title: 'artemisApp.programmingExercise.buildTimeWindow.end', data: { date: windowEnd } },
            ]);
        });

        it('should show only the bound that is set', () => {
            expect(windowDetails({ start: windowStart }).map((detail) => detail && detail.title)).toEqual(['artemisApp.programmingExercise.buildTimeWindow.start']);
            expect(windowDetails({ end: windowEnd }).map((detail) => detail && detail.title)).toEqual(['artemisApp.programmingExercise.buildTimeWindow.end']);
        });
    });

    it.each([
        ['jenkins', true],
        ['localci', true],
        ['gitlabci', false],
    ])('should show the build plan edit button for profile %s: %s', (profile, editable) => {
        profileInfo.activeProfiles = [profile as string];
        const profileInfoStub = vi.spyOn(profileService, 'getProfileInfo').mockReturnValue(profileInfo);

        comp.ngOnInit();

        expect(profileInfoStub).toHaveBeenCalled();
        expect(comp.isBuildPlanEditable()).toBe(editable);
    });

    it('should delete programming exercise', () => {
        const routerNavigateSpy = vi.spyOn(router, 'navigateByUrl');
        vi.spyOn(exerciseService, 'delete').mockReturnValue(of(new HttpResponse({ body: null })));
        comp.programmingExercise.set(mockProgrammingExercise);
        comp.deleteProgrammingExercise({});
        expect(routerNavigateSpy).toHaveBeenCalledOnce();
    });

    it('should delete exam programming exercise', () => {
        const routerNavigateSpy = vi.spyOn(router, 'navigateByUrl');
        vi.spyOn(exerciseService, 'delete').mockReturnValue(of(new HttpResponse({ body: null })));
        comp.programmingExercise.set(mockProgrammingExercise);
        comp.isExamExercise.set(true);
        comp.deleteProgrammingExercise({});
        expect(routerNavigateSpy).toHaveBeenCalledOnce();
    });

    it('should stay on the page when the background deletion of the programming exercise failed', () => {
        (TestBed.inject(EntityDeletionService) as unknown as MockEntityDeletionService).status = EntityDeletionStatus.FAILED;
        const routerNavigateSpy = vi.spyOn(router, 'navigateByUrl');
        vi.spyOn(exerciseService, 'delete').mockReturnValue(of(new HttpResponse({ body: null })));
        comp.programmingExercise.set(mockProgrammingExercise);

        comp.deleteProgrammingExercise({});

        expect(routerNavigateSpy).not.toHaveBeenCalled();
    });

    it('should hand the programming exercise to the background deletion with the cleanup choices', () => {
        const deleteSpy = vi.spyOn(exerciseService, 'delete').mockReturnValue(of(new HttpResponse({ body: null })));
        comp.programmingExercise.set(mockProgrammingExercise);

        comp.deleteProgrammingExercise({ deleteStudentReposBuildPlans: true, deleteBaseReposBuildPlans: false });

        expect(deleteSpy).toHaveBeenCalledWith(mockProgrammingExercise.id, true, false);
        const deletionService = TestBed.inject(EntityDeletionService) as unknown as MockEntityDeletionService;
        expect(deletionService.delete).toHaveBeenCalledWith(
            expect.objectContaining({ entityType: EntityDeletionType.EXERCISE, entityId: mockProgrammingExercise.id }),
            expect.anything(),
        );
    });

    it('should show the progress of a deletion that is already running when an instructor opens the page', () => {
        const deletionService = TestBed.inject(EntityDeletionService) as unknown as MockEntityDeletionService;
        comp.programmingExercise.set({ ...mockProgrammingExercise, isAtLeastInstructor: true } as ProgrammingExercise);

        comp['resumeRunningDeletion']();

        expect(deletionService.resume).toHaveBeenCalledWith(
            expect.objectContaining({ entityType: EntityDeletionType.EXERCISE, entityId: mockProgrammingExercise.id }),
            expect.anything(),
        );
    });

    it('should not leave the page when the background deletion ends while the page shows another exercise', () => {
        const deletionService = TestBed.inject(EntityDeletionService) as unknown as MockEntityDeletionService;
        const ended$ = new Subject<EntityDeletionProgress>();
        deletionService.delete.mockReturnValueOnce(ended$);
        const routerNavigateSpy = vi.spyOn(router, 'navigateByUrl');
        vi.spyOn(exerciseService, 'delete').mockReturnValue(of(new HttpResponse({ body: null })));
        comp.programmingExercise.set(mockProgrammingExercise);
        comp.deleteProgrammingExercise({});

        comp.programmingExercise.set({ ...mockProgrammingExercise, id: mockProgrammingExercise.id! + 1 } as ProgrammingExercise);
        ended$.next({
            entityType: EntityDeletionType.EXERCISE,
            entityId: mockProgrammingExercise.id!,
            status: EntityDeletionStatus.COMPLETED,
            stepsCompleted: 1,
            totalSteps: 1,
            itemsProcessed: 0,
            totalItems: 0,
            weightedProgressPercent: 100,
        });

        expect(routerNavigateSpy).not.toHaveBeenCalled();
    });

    it('should not write to the closed delete dialog subject when the deletion request fails after the user left the page', () => {
        const deletionService = TestBed.inject(EntityDeletionService) as unknown as MockEntityDeletionService;
        const failed$ = new Subject<EntityDeletionProgress>();
        deletionService.delete.mockReturnValueOnce(failed$);
        vi.spyOn(exerciseService, 'delete').mockReturnValue(of(new HttpResponse({ body: null })));
        comp.programmingExercise.set(mockProgrammingExercise);
        const dialogErrorNextSpy = vi.spyOn(comp['dialogErrorSource'], 'next');

        comp.deleteProgrammingExercise({});
        fixture.destroy();
        failed$.error(new HttpErrorResponse({ status: 409, statusText: 'Conflict', url: '/api/programming/delete' }));

        expect(dialogErrorNextSpy).not.toHaveBeenCalled();
    });

    describe('suggestion of the security policies', () => {
        /** The protected members the template uses. */
        type Suggestion = { policySuggestionAvailable(): boolean; policySuggestionOpen(): boolean; policySuggestionRequested(): boolean; openPolicySuggestion(): void };

        let getConfiguration: ReturnType<typeof vi.spyOn>;
        let exercise: ProgrammingExercise;

        beforeEach(() => {
            exercise = new ProgrammingExercise(new Course(), undefined);
            exercise.id = 123;
            exercise.programmingLanguage = ProgrammingLanguage.JAVA;
            exercise.isAtLeastEditor = true;
            exercise.isAtLeastInstructor = true;
            TestBed.inject(ActivatedRoute).snapshot.data = { programmingExercise: exercise };
            getConfiguration = vi.spyOn(TestBed.inject(SandboxApi), 'getConfiguration').mockReturnValue(of<SandboxConfiguration>({ status: 'CONFIGURED' }));
            vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({
                ...profileInfo,
                activeModuleFeatures: [MODULE_FEATURE_PLAGIARISM, MODULE_FEATURE_SANDBOX_POLICY_SUGGESTION],
            } as ProfileInfo);
        });

        function suggestion(): Suggestion {
            return comp as unknown as Suggestion;
        }

        it('is offered to an instructor of a Java exercise whose sandbox is active and configured', () => {
            comp.ngOnInit();

            expect(getConfiguration).toHaveBeenCalledExactlyOnceWith(123, expect.objectContaining({ context: expect.any(HttpContext) }));
            // The page shows no error alert if the configuration cannot be read; the action is then just not offered.
            expect((getConfiguration.mock.calls[0][1] as { context: HttpContext }).context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
            expect(suggestion().policySuggestionAvailable()).toBe(true);
        });

        it.each<[string, () => void]>([
            ['an editor', () => (exercise.isAtLeastInstructor = false)],
            ['an exercise in another language', () => (exercise.programmingLanguage = ProgrammingLanguage.PYTHON)],
            ['a server that does not offer it', () => vi.spyOn(profileService, 'getProfileInfo').mockReturnValue(profileInfo)],
        ])('is not offered to %s, and the sandbox is not asked for then', (_case, arrange) => {
            arrange();

            comp.ngOnInit();

            expect(getConfiguration).not.toHaveBeenCalled();
            expect(suggestion().policySuggestionAvailable()).toBe(false);
        });

        it.each<[string, () => void]>([
            ['is not active', () => getConfiguration.mockReturnValue(of<SandboxConfiguration>({ status: 'INACTIVE' }))],
            ['is misconfigured', () => getConfiguration.mockReturnValue(of<SandboxConfiguration>({ status: 'MISCONFIGURED' }))],
            ['cannot be read', () => getConfiguration.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })))],
        ])('is not offered while the sandbox %s', (_case, arrange) => {
            arrange();

            comp.ngOnInit();

            expect(getConfiguration).toHaveBeenCalledOnce();
            expect(suggestion().policySuggestionAvailable()).toBe(false);
        });

        it('loads its dialog only when it is opened', async () => {
            const getPolicySuggestion = vi.spyOn(TestBed.inject(SandboxPolicySuggestionApi), 'getPolicySuggestion').mockReturnValue(of({}));
            comp.ngOnInit();
            fixture.detectChanges();
            await fixture.whenStable();
            expect(fixture.nativeElement.querySelector('jhi-sandbox-policy-suggestion-dialog')).toBeNull();
            expect(getPolicySuggestion).not.toHaveBeenCalled();

            suggestion().openPolicySuggestion();
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();

            expect(suggestion().policySuggestionRequested()).toBe(true);
            expect(suggestion().policySuggestionOpen()).toBe(true);
            expect(fixture.nativeElement.querySelector('jhi-sandbox-policy-suggestion-dialog')).not.toBeNull();
            expect(getPolicySuggestion).toHaveBeenCalledExactlyOnceWith(123, expect.anything());
        });
    });

    it('should generate structure oracle', async () => {
        const alertSpy = vi.spyOn(alertService, 'addAlert');
        vi.spyOn(exerciseService, 'generateStructureOracle').mockReturnValue(of('success'));
        comp.programmingExercise.set(mockProgrammingExercise);
        comp.generateStructureOracle();
        expect(alertSpy).toHaveBeenCalledWith({
            type: AlertType.SUCCESS,
            message: 'success',
            disableTranslation: true,
        });
    });

    it('should error on generate structure oracle', () => {
        const alertSpy = vi.spyOn(alertService, 'addAlert');
        vi.spyOn(exerciseService, 'generateStructureOracle').mockReturnValue(
            throwError(
                () =>
                    new HttpErrorResponse({
                        status: 500,
                        error: { message: 'Some error occurred.' },
                        headers: new HttpHeaders({ 'X-artemisApp-alert': 'error' }),
                    }),
            ),
        );
        comp.programmingExercise.set(mockProgrammingExercise);
        comp.generateStructureOracle();
        expect(alertSpy).toHaveBeenCalledWith({
            type: AlertType.DANGER,
            message: 'error',
            disableTranslation: true,
        });
    });

    it.each([
        ['a Java exercise', [MODULE_FEATURE_SANDBOX], ProgrammingLanguage.JAVA, true, true],
        ['a Java exercise without the sandbox module', [], ProgrammingLanguage.JAVA, true, false],
        ['a Python exercise', [MODULE_FEATURE_SANDBOX], ProgrammingLanguage.PYTHON, true, false],
        ['a Java exercise of a tutor', [MODULE_FEATURE_SANDBOX], ProgrammingLanguage.JAVA, false, false],
    ])('links the security policies only for editors of an exercise with a sandbox: %s', (_, activeModuleFeatures, programmingLanguage, isAtLeastEditor, isLinked) => {
        profileInfo.activeModuleFeatures = activeModuleFeatures;
        const detail = TestBed.createComponent(ProgrammingExerciseDetailComponent);
        profileInfo.activeModuleFeatures = [MODULE_FEATURE_PLAGIARISM];
        const exercise = Object.assign(new ProgrammingExercise(new Course(), undefined), { id: 21715, isAtLeastEditor, programmingLanguage });
        detail.componentInstance.programmingExercise.set(exercise);
        detail.componentInstance.baseResource.set('/course-management/1/programming-exercises/21715/');
        detail.detectChanges();

        expect(!!detail.nativeElement.querySelector('[data-testid="security-policies-action"]')).toBe(isLinked);
    });

    describe('comprehension check entry point', () => {
        const buttonSelector = '[data-testid="comprehension-check-button"]';

        function createTutorExercise(exerciseGroup?: ExerciseGroup): ProgrammingExercise {
            const course = new Course();
            course.id = 6;
            const exercise = new ProgrammingExercise(exerciseGroup ? undefined : course, exerciseGroup);
            exercise.id = 123;
            exercise.isAtLeastTutor = true;
            return exercise;
        }

        /** The module flag is read when the component is constructed, so every case renders a component of its own. */
        function render(activeModuleFeatures: string[], exercise: ProgrammingExercise): HTMLElement {
            profileInfo.activeModuleFeatures = activeModuleFeatures;
            const entryFixture = TestBed.createComponent(ProgrammingExerciseDetailComponent);
            const entryComponent = entryFixture.componentInstance;
            entryComponent.programmingExercise.set(exercise);
            entryComponent.isExamExercise.set(!!exercise.exerciseGroup);
            entryComponent.canAccessParticipationsAndScores.set(true);
            entryComponent.baseResource.set('/course-management/6/programming-exercises/123/');
            entryComponent.shortBaseResource.set('/course-management/6/');
            entryComponent.teamBaseResource.set('/course-management/6/exercises/123/');
            entryFixture.detectChanges();
            return entryFixture.nativeElement;
        }

        afterEach(() => {
            profileInfo.activeModuleFeatures = [MODULE_FEATURE_PLAGIARISM];
        });

        it('should show the dashboard button to a tutor of a course exercise when the module is active', () => {
            const element = render([MODULE_FEATURE_PLAGIARISM, MODULE_FEATURE_METIS], createTutorExercise());

            expect(element.querySelector(buttonSelector)).not.toBeNull();
        });

        it('should hide the dashboard and skip loading the configuration for a team exercise', () => {
            const exercise = createTutorExercise();
            exercise.mode = ExerciseMode.TEAM;
            TestBed.inject(ActivatedRoute).snapshot.data = { programmingExercise: exercise };

            const element = render([MODULE_FEATURE_PLAGIARISM, MODULE_FEATURE_METIS], exercise);

            expect(element.querySelector(buttonSelector)).toBeNull();
            expect(metisService.config).not.toHaveBeenCalled();
        });

        it('should hide the dashboard button for an exam exercise', () => {
            const exam = { id: 4, course: { id: 6 } as Course } as Exam;
            const element = render([MODULE_FEATURE_PLAGIARISM, MODULE_FEATURE_METIS], createTutorExercise({ id: 9, exam }));

            expect(element.querySelector(buttonSelector)).toBeNull();
        });

        it('should hide the dashboard button without the module feature', () => {
            const element = render([MODULE_FEATURE_PLAGIARISM], createTutorExercise());

            expect(element.querySelector(buttonSelector)).toBeNull();
        });

        it('should list the comprehension check configuration in the general section when the module is active', async () => {
            profileInfo.activeModuleFeatures = [MODULE_FEATURE_PLAGIARISM, MODULE_FEATURE_METIS];
            const entryComponent = TestBed.createComponent(ProgrammingExerciseDetailComponent).componentInstance;
            const route = TestBed.inject(ActivatedRoute);
            route.snapshot.data = { programmingExercise: createTutorExercise() };

            entryComponent.ngOnInit();
            await new Promise((resolve) => setTimeout(resolve, 0));

            expect(metisService.config).toHaveBeenCalledWith(123);
            expect(entryComponent.metisConfig()).toBe(metisConfig);
            const generalSection = entryComponent.getExerciseDetails()[0];
            const metisDetail = generalSection.details.find((detail) => !!detail && detail.title === 'artemisApp.metis.detail.title') as TextDetail | undefined;
            expect(metisDetail).toBeDefined();
            expect(metisDetail!.data.text).toContain('artemisApp.metis.detail.enabled');
            expect(metisDetail!.data.text).toContain('artemisApp.metis.detail.window');
            expect(metisDetail!.data.text).toContain('artemisApp.metis.detail.questions');
            expect(metisDetail!.data.text).toContain('artemisApp.metis.detail.reviewRequired');
        });

        it('should describe a disabled comprehension check in one word', () => {
            profileInfo.activeModuleFeatures = [MODULE_FEATURE_PLAGIARISM, MODULE_FEATURE_METIS];
            const entryComponent = TestBed.createComponent(ProgrammingExerciseDetailComponent).componentInstance;
            entryComponent.programmingExercise.set(createTutorExercise());
            entryComponent.metisConfig.set({ ...metisConfig, enabled: false, windowStart: undefined, windowEnd: undefined });

            const generalSection = entryComponent.getExerciseDetails()[0];
            const metisDetail = generalSection.details.find((detail) => !!detail && detail.title === 'artemisApp.metis.detail.title') as TextDetail | undefined;

            expect(metisDetail!.data.text).toBe('artemisApp.metis.detail.disabled');
        });

        it('should leave the configuration line out without the module feature', () => {
            comp.programmingExercise.set(createTutorExercise());

            const generalSection = comp.getExerciseDetails()[0];

            expect(metisService.config).not.toHaveBeenCalled();
            expect(generalSection.details.find((detail) => !!detail && detail.title === 'artemisApp.metis.detail.title')).toBeUndefined();
        });
    });
});
