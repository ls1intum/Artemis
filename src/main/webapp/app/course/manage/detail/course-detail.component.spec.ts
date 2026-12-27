import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, DeferBlockBehavior, DeferBlockState, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, Data, Router, UrlTree, convertToParamMap } from '@angular/router';
import { BehaviorSubject, Subject, of } from 'rxjs';
import { CourseDetailComponent } from 'app/course/manage/detail/course-detail.component';
import { CoursePreparationComponent } from 'app/course/manage/preparation/course-preparation.component';
import { MockProvider } from 'ng-mocks';
import dayjs from 'dayjs/esm';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { HttpResponse } from '@angular/common/http';
import { CourseManagementDetailViewDto } from 'app/course/shared/entities/course-management-detail-view-dto.model';
import { EventManager } from 'app/foundation/service/event-manager.service';
import { Course } from 'app/course/shared/entities/course.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { IrisSettingsService } from 'app/iris/manage/settings/shared/iris-settings.service';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';
import { IrisCourseSettingsWithRateLimitDTO } from 'app/iris/shared/entities/settings/iris-course-settings.model';
import { OrganizationManagementService } from 'app/admin/organization-management/organization-management.service';

describe('Course Management Detail Component', () => {
    let component: CourseDetailComponent;
    let fixture: ComponentFixture<CourseDetailComponent>;
    let courseManagementService: CourseManagementService;
    let eventManager: EventManager;
    let irisSettingsService: IrisSettingsService;
    let profileService: ProfileService;

    const course: Course = {
        id: 123,
        title: 'Course Title',
        description: 'Cras mattis iudicium purus sit amet fermentum. Gallia est omnis divisa in partes tres, quarum.',
        endDate: dayjs().subtract(5, 'minutes'),
        courseArchivePath: 'some-path',
    };
    const dtoMock: CourseManagementDetailViewDto = {
        // assessments
        currentPercentageAssessments: 50,
        currentAbsoluteAssessments: 10,
        currentMaxAssessments: 20,
        // complaints
        currentPercentageComplaints: 60,
        currentAbsoluteComplaints: 6,
        currentMaxComplaints: 10,
        // feedback Request
        currentPercentageMoreFeedbacks: 70,
        currentAbsoluteMoreFeedbacks: 14,
        currentMaxMoreFeedbacks: 20,
        // average score
        currentPercentageAverageScore: 90,
        currentAbsoluteAverageScore: 90,
        currentMaxAverageScore: 100,
        // LLM
        currentTotalLlmCostInUsd: 82.3,
        unpricedLlmRequestCount: 0,
    };
    const courseDataSubject = new BehaviorSubject<Data>({ course: { ...course } });
    const mockActivatedRoute = {
        data: courseDataSubject.asObservable(),
        params: of({ courseId: course.id }),
        snapshot: { data: {}, paramMap: convertToParamMap({ courseId: course.id }) },
        queryParams: of({}),
        queryParamMap: of(convertToParamMap({})),
    } as unknown as ActivatedRoute;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [CourseDetailComponent],
            providers: [
                {
                    provide: ActivatedRoute,
                    useValue: mockActivatedRoute,
                },
                MockProvider(CourseManagementService),
                MockProvider(OrganizationManagementService, {
                    getOrganizationsByCourse: () => of([]),
                }),
                MockProvider(IrisSettingsService),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: AccountService, useClass: MockAccountService },
                MockProvider(EventManager),
                MockProvider(Router, { parseUrl: () => new UrlTree() }),
            ],
            deferBlockBehavior: DeferBlockBehavior.Manual,
        }).compileComponents();
        fixture = TestBed.createComponent(CourseDetailComponent);
        component = fixture.componentInstance;
        courseManagementService = TestBed.inject(CourseManagementService);
        irisSettingsService = TestBed.inject(IrisSettingsService);
        profileService = TestBed.inject(ProfileService);
        eventManager = TestBed.inject(EventManager);
        courseDataSubject.next({ course });
    });

    beforeEach(() => {
        const statsStub = vi.spyOn(courseManagementService, 'getCourseStatisticsForDetailView');
        statsStub.mockReturnValue(of(new HttpResponse({ body: dtoMock })));
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('waits for the instructor to show the overview before loading dashboard statistics, organizations or Iris', async () => {
        vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({ activeModuleFeatures: ['iris'] } as ProfileInfo);
        courseDataSubject.next({ course: { ...course, isAtLeastInstructor: true, onboardingDone: true } });
        const irisSpy = vi
            .spyOn(irisSettingsService, 'getCourseSettingsWithRateLimit')
            .mockReturnValue(of({ courseId: 123, settings: { enabled: true, variant: 'default', rateLimit: {} } } as IrisCourseSettingsWithRateLimitDTO));
        const stats = vi.mocked(courseManagementService.getCourseStatisticsForDetailView);
        const organizations = vi.spyOn(TestBed.inject(OrganizationManagementService), 'getOrganizationsByCourse');
        component.ngOnInit();
        expect(component['showOverview']()).toBe(false);
        component['onPreparationState']({ courseId: 123, expanded: true });
        expect(irisSpy).not.toHaveBeenCalled();
        expect(stats).not.toHaveBeenCalled();
        expect(organizations).not.toHaveBeenCalled();
        component['onPreparationState']({ courseId: 123, expanded: false });
        expect(component['showOverview']()).toBe(true);
        expect(irisSpy).toHaveBeenCalledExactlyOnceWith(123);
        expect(stats).toHaveBeenCalledExactlyOnceWith(123);
        expect(organizations).toHaveBeenCalledExactlyOnceWith(123);
        component['onPreparationState']({ courseId: 123, expanded: true });
        component['onPreparationState']({ courseId: 123, expanded: false });
        expect(stats).toHaveBeenCalledOnce();
    });

    it('drops pending dashboard data on course switch and ignores preparation events from the previous course', () => {
        const oldStats = new Subject<HttpResponse<CourseManagementDetailViewDto>>();
        const stats = vi.mocked(courseManagementService.getCourseStatisticsForDetailView);
        stats.mockReturnValueOnce(oldStats);
        component.ngOnInit();
        expect(stats).toHaveBeenCalledExactlyOnceWith(123);
        courseDataSubject.next({ course: { ...course, id: 456, isAtLeastInstructor: true } });
        component['onPreparationState']({ courseId: 123, expanded: false });
        oldStats.next(new HttpResponse({ body: dtoMock }));
        expect(component.courseDTO()).toBeUndefined();
        expect(component['showOverview']()).toBe(false);
        component['onPreparationState']({ courseId: 456, expanded: false });
        expect(stats).toHaveBeenLastCalledWith(456);
        expect(component.courseDTO()).toEqual(dtoMock);
    });

    it('closes the import dialog on course switch, so nothing is imported into the other course', async () => {
        courseDataSubject.next({ course: { ...course, isAtLeastInstructor: true } });
        fixture.detectChanges();
        component['onPreparationState']({ courseId: 123, expanded: false });
        await fixture.whenStable();
        const firstDialog = component['importDialog']();
        expect(firstDialog?.targetCourseId()).toBe(123);

        courseDataSubject.next({ course: { ...course, id: 456, isAtLeastInstructor: true } });
        await fixture.whenStable();
        expect(component['importDialog']()).toBeUndefined();

        component['onPreparationState']({ courseId: 456, expanded: false });
        await fixture.whenStable();
        expect(component['importDialog']()).not.toBe(firstDialog);
        expect(component['importDialog']()?.targetCourseId()).toBe(456);
    });

    it('scopes the overview opened by completing the detailed wizard to its own course', () => {
        const route = TestBed.inject(ActivatedRoute);
        route.queryParams = of({ fromOnboarding: 'true' });
        component.ngOnInit();
        expect(component.fromOnboarding()).toBe(true);
        courseDataSubject.next({ course: { ...course, id: 456, isAtLeastInstructor: true } });
        expect(component.fromOnboarding()).toBe(false);
        route.queryParams = of({});
    });

    it('scrolls to the features to explore after the wizard, and only then', async () => {
        const scrollIntoView = vi.fn();
        HTMLElement.prototype.scrollIntoView = scrollIntoView;
        const openOverview = async () => {
            courseDataSubject.next({ course: { ...course, isAtLeastInstructor: true } });
            fixture.detectChanges();
            component['onPreparationState']({ courseId: 123, expanded: false });
            await fixture.whenStable();
        };
        await openOverview();
        expect(fixture.nativeElement.querySelector('jhi-onboarding-explore')).toBeTruthy();
        expect(scrollIntoView).not.toHaveBeenCalled();

        component['fromWizardCourseId'].set(123);
        await openOverview();
        expect(scrollIntoView).toHaveBeenCalledOnce();

        // Opening and closing the checklist renders the section again, but the page stays where it is.
        component['onPreparationState']({ courseId: 123, expanded: true });
        await fixture.whenStable();
        await openOverview();
        expect(scrollIntoView).toHaveBeenCalledOnce();
    });

    it('opens the import dialog when the title bar asks for it', async () => {
        courseDataSubject.next({ course: { ...course, isAtLeastInstructor: true } });
        fixture.detectChanges();
        const [preparationBlock] = await fixture.getDeferBlocks();
        await preparationBlock.render(DeferBlockState.Complete);
        await fixture.whenStable();
        const open = vi.spyOn(component['importDialog']()!, 'open').mockImplementation(() => undefined);

        fixture.debugElement.query(By.directive(CoursePreparationComponent)).componentInstance.importRequested.emit();

        expect(open).toHaveBeenCalledOnce();
    });

    it('should not make iris settings call when not instructor', async () => {
        vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({ activeModuleFeatures: ['iris'] } as ProfileInfo);
        courseDataSubject.next({ course: { ...course, isAtLeastEditor: true } });
        const irisSpy = vi.spyOn(irisSettingsService, 'getCourseSettingsWithRateLimit');
        await component.ngOnInit();
        expect(irisSpy).not.toHaveBeenCalled();
    });

    it('should call registerChangeInCourses on init', async () => {
        const registerSpy = vi.spyOn(component, 'registerChangeInCourses');
        component.ngOnInit();
        await Promise.resolve();
        await Promise.resolve();
        expect(component.courseDTO()).toEqual(dtoMock);
        // Course will have organizations added from the mocked service
        const expectedCourse = Object.assign(new Course(), course, { organizations: [] });
        expect(component.course()).toEqual(expectedCourse);
        expect(registerSpy).toHaveBeenCalledOnce();
    });

    it('should destroy event subscriber onDestroy', async () => {
        const mockSubscription = {} as any;
        vi.spyOn(eventManager, 'subscribe').mockReturnValue(mockSubscription);
        await component.ngOnInit();
        const destroySpy = vi.spyOn(eventManager, 'destroy');
        component.ngOnDestroy();
        expect(destroySpy).toHaveBeenCalledOnce();
    });

    it.each([false, true])(`should return correct course-details with different settings enabled`, (allSettingsEnabled) => {
        const testCourse = { ...course };
        if (allSettingsEnabled) {
            component.ltiEnabled.set(true);
            testCourse.complaintsEnabled = true;
            testCourse.requestMoreFeedbackEnabled = true;
            testCourse.enrollmentEnabled = true;
            testCourse.unenrollmentEnabled = true;
            testCourse.organizations = [{ id: 32, name: 'TUM' }];
        }
        component.course.set(testCourse);
        component.getCourseDetailSections();
        for (const section of component.courseDetailSections()) {
            expect(section.headline).toBeTruthy();
            for (const detail of section.details) {
                expect(detail).toBeTruthy();
            }
        }
    });

    it('shows the settings beside each other in two columns and offers to change them to instructors only', async () => {
        component.ngOnInit();
        component.courseDetailSections.update((sections) => [...sections]);
        fixture.detectChanges();
        await fixture.whenStable();

        const element: HTMLElement = fixture.nativeElement;
        const columns = [...element.querySelectorAll('.overview-column')].map((column) =>
            [...column.querySelectorAll('.form-section-title')].map((title) => title.id.split('.').pop()),
        );
        expect(columns).toEqual([['general', 'enrollment', 'messaging'], ['mode']]);
        expect(element.querySelector('[id="detail-value-artemisApp.course.title"]')?.textContent).toContain('Course Title');
        expect(element.querySelector('[data-testid="edit-course-settings"]')).toBeNull();
        expect(element.querySelector('jhi-onboarding-explore')).toBeNull();

        component.course.set({ ...course, isAtLeastInstructor: true });
        component['onPreparationState']({ courseId: 123, expanded: false });
        fixture.detectChanges();
        await fixture.whenStable();
        expect(element.querySelector('[data-testid="edit-course-settings"]')).toBeTruthy();
        expect(element.querySelector('jhi-onboarding-explore')).toBeTruthy();
        expect(element.querySelector('[data-testid="course-onboarding"]')).toBeTruthy();
    });

    it('should keep the charts unmounted behind a geometry-bearing placeholder until the viewport defer block triggers', async () => {
        vi.spyOn(courseManagementService, 'getStatisticsData').mockReturnValue(of([]));
        component.course.set({ ...course, complaintsEnabled: true, requestMoreFeedbackEnabled: true, numberOfStudents: 42 });
        fixture.detectChanges();

        // Regression guard: the defer trigger must target a placeholder with real geometry, not an empty/zero-height sentinel.
        const placeholder = fixture.nativeElement.querySelector('.min-h-\\[480px\\]');
        expect(placeholder).toBeTruthy();
        expect(fixture.nativeElement.querySelector('jhi-course-detail-line-chart')).toBeNull();

        const chartsBlock = (await fixture.getDeferBlocks()).at(-1)!;
        expect(chartsBlock).toBeDefined();

        await chartsBlock.render(DeferBlockState.Complete);
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelectorAll('jhi-course-detail-doughnut-chart').length).toBeGreaterThan(0);
        expect(fixture.nativeElement.querySelector('jhi-course-detail-line-chart')).toBeTruthy();
    });

    it.each([
        { cost: 82.3, unpriced: 0, expected: '82.30 USD' },
        { cost: 70.30455752, unpriced: 2, expected: '≥ 70.30 USD' },
        { cost: 70.309, unpriced: 0, expected: '70.31 USD' },
        { cost: 70.309, unpriced: 2, expected: '≥ 70.30 USD' },
        { cost: 12345678, unpriced: 0, expected: '12.35M USD' },
        { cost: 0, unpriced: 0, expected: '0.00 USD' },
        { cost: 0.004, unpriced: 2, expected: '≥ 0.004 USD' },
        { cost: 0.00000001, unpriced: 0, expected: '0.00000001 USD' },
        { cost: 0, unpriced: 2, expected: 'artemisApp.course.detail.llmCostNotPriced' },
    ])('shows USD course costs without counting $unpriced unpriced requests as free', async ({ cost, unpriced, expected }) => {
        vi.spyOn(courseManagementService, 'getStatisticsData').mockReturnValue(of([]));
        fixture.detectChanges();
        await fixture.whenStable();
        component.isHyperionEnabled.set(true);
        component.courseDTO.set({ ...dtoMock, currentTotalLlmCostInUsd: cost, unpricedLlmRequestCount: unpriced });
        const chartsBlock = (await fixture.getDeferBlocks()).at(-1)!;
        await chartsBlock.render(DeferBlockState.Complete);
        fixture.detectChanges();
        await fixture.whenStable();

        const costCard = fixture.nativeElement.querySelector('[data-testid="course-llm-cost"]');
        expect(costCard.querySelector('[data-testid="course-chart-values"]').textContent).toContain(expected);
        expect(costCard.querySelector('[data-testid="course-llm-unpriced-requests"]') !== null).toBe(unpriced > 0);
    });
    it('reloads the role-appropriate projection and statistics when the course list changes', async () => {
        const events = new EventManager();
        vi.spyOn(eventManager, 'subscribe').mockImplementation(events.subscribe.bind(events));
        const updated = { ...course, title: 'Updated course', description: 'New description', numberOfStudents: 17 };
        const load = vi.spyOn(courseManagementService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: updated })));
        fixture.detectChanges();
        await fixture.whenStable();
        const statistics = vi.mocked(courseManagementService.getCourseStatisticsForDetailView);
        statistics.mockClear();

        events.broadcast({ name: 'courseListModification', content: 'updated' });
        fixture.detectChanges();

        expect(load).toHaveBeenCalledExactlyOnceWith(123);
        expect(statistics).toHaveBeenCalledExactlyOnceWith(123);
        expect(component.course()).toMatchObject(updated);
        expect(JSON.stringify(component.courseDetailSections())).toContain('Updated course');
        expect(fixture.nativeElement.textContent).toContain('Updated course');
    });
});
