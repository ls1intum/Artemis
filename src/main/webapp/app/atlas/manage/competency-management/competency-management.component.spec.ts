import { vi } from 'vitest';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MockComponent, MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { Subject, of, throwError } from 'rxjs';
import { CompetencyManagementComponent } from 'app/atlas/manage/competency-management/competency-management.component';
import { AgentChatModalComponent } from 'app/atlas/manage/agent-chat-modal/agent-chat-modal.component';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { DocumentationButtonComponent } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { MockHasAnyAuthorityDirective } from 'test/helpers/mocks/directive/mock-has-any-authority.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ImportAllCompetenciesComponent } from 'app/atlas/manage/competency-management/import-all-competencies.component';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { IrisSettingsService } from 'app/iris/manage/settings/shared/iris-settings.service';
import { IrisCourseSettingsWithRateLimitDTO } from 'app/iris/shared/entities/settings/iris-course-settings.model';
import { MODULE_FEATURE_ATLAS, MODULE_FEATURE_ATLASLLM, MODULE_FEATURE_IRIS } from 'app/app.constants';
import { CompetencyManagementTableComponent } from 'app/atlas/manage/competency-management/competency-management-table.component';
import { CourseCompetencyApi } from 'app/openapi/api/course-competency-api';
import { CourseCompetencyProgress } from 'app/openapi/model/course-competency-progress';
import { CourseCompetencyResponse } from 'app/openapi/model/course-competency-response';
import { ImportAllCourseCompetenciesModalComponent } from 'app/atlas/manage/import-all-course-competencies-modal/import-all-course-competencies-modal.component';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { MockFeatureToggleService } from 'test/helpers/mocks/service/mock-feature-toggle.service';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';

describe('CompetencyManagementComponent', () => {
    let fixture: ComponentFixture<CompetencyManagementComponent>;
    let component: CompetencyManagementComponent;
    let courseCompetencyApi: CourseCompetencyApi;
    let profileService: ProfileService;
    let irisSettingsService: IrisSettingsService;
    let dialogService: TumAetUiDialogService;
    let alertService: AlertService;
    let localStorageService: LocalStorageService;
    let featureToggleService: MockFeatureToggleService;

    let getProfileInfoSpy: ReturnType<typeof vi.spyOn>;
    let getAllForCourseSpy: ReturnType<typeof vi.spyOn>;
    let getIrisSettingsSpy: ReturnType<typeof vi.spyOn>;

    const courseId = 42;
    const courseCompetencies = [competencyResponse(1, 'competency'), competencyResponse(5, 'competency'), competencyResponse(3, 'prerequisite')];
    const courseProgress: CourseCompetencyProgress[] = [{ competencyId: 5, numberOfStudents: 8, numberOfMasteredStudents: 6, averageStudentScore: 90 }];

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [
                CompetencyManagementComponent,
                MockComponent(DocumentationButtonComponent),
                MockComponent(ImportAllCompetenciesComponent),
                MockComponent(CompetencyManagementTableComponent),
                MockPipe(ArtemisTranslatePipe),
                MockDirective(MarkdownDirective),
                MockPipe(ArtemisDatePipe),
                MockDirective(DeleteButtonDirective),
                MockDirective(MockHasAnyAuthorityDirective),
            ],
            declarations: [],
            providers: [
                provideRouter([]),
                { provide: AccountService, useClass: MockAccountService },
                MockProvider(AlertService),
                {
                    provide: AlertService,
                    useClass: MockAlertService,
                },
                {
                    provide: ProfileService,
                    useClass: MockProfileService,
                },
                {
                    provide: ActivatedRoute,
                    useValue: {
                        parent: {
                            params: of({
                                courseId,
                            }),
                        },
                    },
                },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: FeatureToggleService, useClass: MockFeatureToggleService },
                MockProvider(TumAetUiDialogService),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        courseCompetencyApi = TestBed.inject(CourseCompetencyApi);
        irisSettingsService = TestBed.inject(IrisSettingsService);
        profileService = TestBed.inject(ProfileService);
        alertService = TestBed.inject(AlertService);
        localStorageService = TestBed.inject(LocalStorageService);
        featureToggleService = TestBed.inject(FeatureToggleService) as unknown as MockFeatureToggleService;

        // Initialize the feature toggle service's subject before component creation
        featureToggleService.getFeatureToggles();

        getAllForCourseSpy = vi.spyOn(courseCompetencyApi, 'getCourseCompetenciesWithProgress').mockReturnValue(of(courseCompetencies));
        vi.spyOn(courseCompetencyApi, 'getAllCompetenciesCourseProgress').mockReturnValue(of(courseProgress));

        const profileInfoResponse = {
            activeModuleFeatures: [MODULE_FEATURE_IRIS],
        } as ProfileInfo;
        getProfileInfoSpy = vi.spyOn(profileService, 'getProfileInfo').mockReturnValue(profileInfoResponse);

        getIrisSettingsSpy = vi.spyOn(irisSettingsService, 'getCourseSettingsWithRateLimit').mockReturnValue(of(undefined));

        fixture = TestBed.createComponent(CompetencyManagementComponent);
        component = fixture.componentInstance;

        dialogService = TestBed.inject(TumAetUiDialogService);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should show generate button if IRIS is enabled', async () => {
        const irisSettingsResponse = {
            courseId: 1,
            settings: {
                enabled: true,
                variant: 'default',
                rateLimit: {},
            },
        } as IrisCourseSettingsWithRateLimitDTO;
        getIrisSettingsSpy.mockReturnValue(of(irisSettingsResponse));

        fixture.detectChanges();
        await fixture.whenStable();
        fixture.changeDetectorRef.detectChanges();

        expect(getProfileInfoSpy).toHaveBeenCalled();
        expect(getIrisSettingsSpy).toHaveBeenCalled();
    });

    it('should load competencies and prerequisites with the progress of the course', async () => {
        getAllForCourseSpy.mockRestore();
        vi.mocked(courseCompetencyApi.getAllCompetenciesCourseProgress).mockRestore();
        const httpTesting = TestBed.inject(HttpTestingController);

        fixture.detectChanges();
        httpTesting.expectOne({ method: 'GET', url: '/api/atlas/courses/42/course-competencies' }).flush(courseCompetencies);
        httpTesting.expectOne({ method: 'GET', url: '/api/atlas/courses/42/course-competencies/course-progress' }).flush(courseProgress);
        await fixture.whenStable();

        expect(component.competencies().map(({ id, courseProgress }) => [id, courseProgress])).toEqual([
            [1, undefined],
            [5, courseProgress[0]],
        ]);
        expect(component.prerequisites().map(({ id }) => id)).toEqual([3]);
    });

    it('should show the competencies when only their progress fails to load', async () => {
        const errorSpy = vi.spyOn(alertService, 'error');
        vi.mocked(courseCompetencyApi.getAllCompetenciesCourseProgress).mockReturnValue(throwError(() => new Error('Error')));

        fixture.detectChanges();
        await fixture.whenStable();

        expect(component.courseCompetencies()).toHaveLength(3);
        expect(errorSpy).not.toHaveBeenCalled();
    });

    it('should set isLoading correctly', async () => {
        const isLoadingSpy = vi.spyOn(component.isLoading, 'set');

        fixture.detectChanges();
        await fixture.whenStable();

        expect(isLoadingSpy).toHaveBeenNthCalledWith(1, true);
        expect(isLoadingSpy).toHaveBeenNthCalledWith(2, false);
    });

    it('should show alert when loading iris settings fails', async () => {
        const errorSpy = vi.spyOn(alertService, 'error');
        getIrisSettingsSpy.mockReturnValueOnce(throwError(() => ({})));

        fixture.detectChanges();
        await fixture.whenStable();

        expect(errorSpy).toHaveBeenCalledOnce();
    });

    it('should show alert when loading course competencies fails', async () => {
        const errorSpy = vi.spyOn(alertService, 'error');
        getAllForCourseSpy.mockReturnValueOnce(throwError(() => ({})));

        fixture.detectChanges();
        await fixture.whenStable();

        expect(errorSpy).toHaveBeenCalledOnce();
    });

    it('should open course competency explanation', () => {
        localStorageService.store<boolean>('alreadyVisitedCompetencyManagement', true);
        const openSpy = vi.spyOn(dialogService, 'open');
        fixture.detectChanges();

        component.openCourseCompetencyExplanation();
        expect(openSpy).toHaveBeenCalledOnce();
    });

    it('should import all competencies of the chosen course and add the new ones', async () => {
        localStorageService.store<boolean>('alreadyVisitedCompetencyManagement', true);
        const successSpy = vi.spyOn(alertService, 'success');
        const courseCompetencyImportOptions = { importRelations: true, importExercises: false, importLectures: false, sourceCourseId: 7 };
        vi.spyOn(dialogService, 'open').mockReturnValue({ onClose: of({ course: { id: 7, title: 'Source' }, courseCompetencyImportOptions }) } as any);
        fixture.detectChanges();
        await fixture.whenStable();

        const importing = component.openImportAllModal();
        await Promise.resolve();
        const request = TestBed.inject(HttpTestingController).expectOne({ method: 'POST', url: '/api/atlas/courses/42/course-competencies/import-all' });
        expect(request.request.body).toEqual(courseCompetencyImportOptions);
        // The server returns a competency that the course had already, and leaves out empty relations.
        request.flush([
            { competency: competencyResponse(5, 'competency') },
            { competency: competencyResponse(10, 'competency'), tailRelations: [{ id: 11, tailCompetencyId: 10, headCompetencyId: 20, relationType: 'EXTENDS' }] },
            { competency: competencyResponse(20, 'prerequisite') },
        ]);
        await importing;

        expect(component.competencies().map(({ id }) => id)).toEqual([1, 5, 10]);
        expect(component.prerequisites().map(({ id }) => id)).toEqual([3, 20]);
        expect(successSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.courseCompetency.importAll.success', { noOfCompetencies: 3, courseTitle: 'Source' });
    });

    it('should open import modal with correct options', () => {
        localStorageService.store<boolean>('alreadyVisitedCompetencyManagement', true);

        const dialogRef = {
            onClose: new Subject<unknown>(), // Never emits - we just test the modal opens
        } as any;

        const openSpy = vi.spyOn(dialogService, 'open').mockReturnValue(dialogRef);

        fixture.detectChanges();

        // The dialog stays open, so the promise never resolves
        void component.openImportAllModal();

        expect(openSpy).toHaveBeenCalledWith(
            ImportAllCourseCompetenciesModalComponent,
            expect.objectContaining({
                header: 'artemisApp.courseCompetency.importAll.title',
                size: 'medium',
                dismissableMask: false,
                data: { courseId },
            }),
        );
    });

    it('should open agent chat modal and pass the courseId', () => {
        localStorageService.store<boolean>('alreadyVisitedCompetencyManagement', true);
        const openSpy = vi.spyOn(dialogService, 'open');
        fixture.detectChanges();

        component['openAgentChatModal']();

        expect(openSpy).toHaveBeenCalledWith(
            AgentChatModalComponent,
            expect.objectContaining({
                ariaLabel: 'AI Assistant',
                showHeader: false,
                size: 'medium',
                dismissableMask: true,
                data: expect.objectContaining({ courseId }),
            }),
        );
    });

    it('should not enable the agent chat when Atlas is active but AtlasLLM is not', async () => {
        // The profile of an installation with competencies and no chat model: the AtlasAgent toggle may still be on,
        // and the instructor may still have the authority, but the agent endpoint is not registered on that server.
        getProfileInfoSpy.mockReturnValue({ activeModuleFeatures: [MODULE_FEATURE_ATLAS] } as ProfileInfo);
        vi.spyOn(featureToggleService, 'getFeatureToggleActive').mockReturnValue(of(true));
        vi.spyOn(TestBed.inject(AccountService), 'hasAnyAuthorityDirect').mockReturnValue(true);

        fixture.detectChanges();
        await fixture.whenStable();

        expect(component.agentChatEnabled()).toBe(false);
    });

    it('should enable the agent chat when AtlasLLM is active', async () => {
        getProfileInfoSpy.mockReturnValue({ activeModuleFeatures: [MODULE_FEATURE_ATLAS, MODULE_FEATURE_ATLASLLM] } as ProfileInfo);
        vi.spyOn(featureToggleService, 'getFeatureToggleActive').mockReturnValue(of(true));
        vi.spyOn(TestBed.inject(AccountService), 'hasAnyAuthorityDirect').mockReturnValue(true);

        fixture.detectChanges();
        await fixture.whenStable();

        expect(component.agentChatEnabled()).toBe(true);
    });

    it('should wire onCompetencyChanged callback to reload competencies', async () => {
        localStorageService.store<boolean>('alreadyVisitedCompetencyManagement', true);
        let capturedData: Record<string, unknown> | undefined;
        vi.spyOn(dialogService, 'open').mockImplementation((_component, config) => {
            capturedData = config?.data as Record<string, unknown>;
            return undefined as never;
        });
        fixture.detectChanges();
        await fixture.whenStable();

        component['openAgentChatModal']();

        expect(capturedData).toBeDefined();
        expect(typeof capturedData!['onCompetencyChanged']).toBe('function');

        const loadSpy = vi.spyOn(component as any, 'loadCourseCompetencies').mockResolvedValue(undefined);
        (capturedData!['onCompetencyChanged'] as () => void)();
        expect(loadSpy).toHaveBeenCalledOnce();
    });

    function competencyResponse(id: number, type: CourseCompetencyResponse['type']): CourseCompetencyResponse {
        return { id, type, title: `Competency ${id}`, masteryThreshold: 100, optional: false, generatedByAi: false };
    }
});
