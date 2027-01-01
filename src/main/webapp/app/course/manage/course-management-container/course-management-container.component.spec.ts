import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpErrorResponse, HttpHeaders, HttpResponse, provideHttpClient } from '@angular/common/http';
import { ActivatedRoute, NavigationEnd, Router } from '@angular/router';
import { CourseManagementResolve } from 'app/course/manage/services/course-management-resolve.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { EMPTY, Observable, Subject, of, throwError } from 'rxjs';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import dayjs from 'dayjs/esm';

import { HasAnyAuthorityDirective } from 'app/foundation/auth/has-any-authority.directive';
import { Authority } from 'app/foundation/constants/authority.constants';

import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { DueDateStat } from 'app/assessment/shared/assessment-dashboard/due-date-stat.model';

import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { EventManager } from 'app/foundation/service/event-manager.service';

import { AlertService } from 'app/foundation/service/alert.service';

import { MockProvider } from 'ng-mocks';
import { AfterViewInit, Component, EventEmitter, TemplateRef, signal, viewChild } from '@angular/core';
import { BarControlConfiguration, BarControlConfigurationProvider } from 'app/shared-ui/tab-bar/tab-bar';
import { CourseManagementContainerComponent } from 'app/course/manage/course-management-container/course-management-container.component';
import { COURSE_BODY_FILL_CLASS } from 'app/course/shared/course-base-container/course-body-fill.util';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';

import {
    MODULE_FEATURE_ATLAS,
    MODULE_FEATURE_ATLASLLM,
    MODULE_FEATURE_HYPERION,
    MODULE_FEATURE_IRIS,
    MODULE_FEATURE_LECTURE,
    MODULE_FEATURE_LTI,
    PROFILE_PROD,
} from 'app/app.constants';
import { MockFeatureToggleService } from 'test/helpers/mocks/service/mock-feature-toggle.service';
import { AutoOrchestrationNotificationService } from 'app/atlas/shared/services/auto-orchestration-notification.service';
import { MockCourseConversationsService } from 'test/helpers/mocks/service/mock-course-conversations.service';
import { CourseConversationsComponent } from 'app/communication/shared/course-conversations/course-conversations.component';
import { MockHasAnyAuthorityDirective } from 'test/helpers/mocks/directive/mock-has-any-authority.directive';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { CourseAdminService } from 'app/course/manage/services/course-admin.service';
import { CourseConversationsService } from 'app/communication/service/course-conversations.service';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { CourseStorageService } from 'app/course/manage/services/course-storage.service';
import { CourseAccessStorageService } from 'app/course/shared/services/course-access-storage.service';
import { CourseSidebarService } from 'app/course/overview/services/course-sidebar.service';
import { Course, CourseInformationSharingConfiguration } from 'app/course/shared/entities/course.model';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { CourseOperationProgressDTO, CourseOperationStatus, CourseOperationType } from 'app/course/shared/entities/course-operation-progress.model';

const endDate1 = dayjs().add(1, 'days');
const visibleDate1 = dayjs().subtract(1, 'days');
const dueDateStat1: DueDateStat = { inTime: 1, late: 0, total: 1 };

const exercise1: Exercise = {
    id: 5,
    numberOfAssessmentsOfCorrectionRounds: [dueDateStat1],
    studentAssignedTeamIdComputed: false,
    dueDate: dayjs().add(2, 'days'),
    secondCorrectionEnabled: true,
};

const courseEmpty: Course = {};

const exam1: Exam = { id: 3, endDate: endDate1, visibleDate: visibleDate1, course: courseEmpty };
const exam2: Exam = { id: 4, course: courseEmpty };
const exams: Exam[] = [exam1, exam2];

const course1: Course = {
    id: 1,
    title: 'Course1',
    exams,
    exercises: [exercise1],
    isAtLeastInstructor: true,
    isAtLeastEditor: true,
    isAtLeastTutor: true,
    description:
        'Nihilne te nocturnum praesidium Palati, nihil urbis vigiliae. Salutantibus vitae elit libero, a pharetra augue. Quam diu etiam furor iste tuus nos eludet? ' +
        'Fabio vel iudice vincam, sunt in culpa qui officia. Quam temere in vitiis, legem sancimus haerentia. Quisque ut dolor gravida, placerat libero vel, euismod.',
    courseInformationSharingConfiguration: CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING,
    courseIconPath: 'api/core/files/path/to/icon.png',
    onlineCourse: true,
};

@Component({
    template: '<ng-template #controls><button id="test-button">TestButton</button></ng-template>',
})
class ControlsTestingComponent implements BarControlConfigurationProvider, AfterViewInit {
    controlsRendered = new EventEmitter<void>();

    private controls = viewChild<TemplateRef<any>>('controls');
    public readonly controlConfiguration: BarControlConfiguration = {
        subject: new Subject<TemplateRef<any>>(),
    };

    ngAfterViewInit(): void {
        this.controlConfiguration.subject!.next(this.controls()!);
    }
}

describe('CourseManagementContainerComponent', () => {
    let component: CourseManagementContainerComponent;
    let fixture: ComponentFixture<CourseManagementContainerComponent>;
    let courseService: CourseManagementService;
    let courseStorageService: CourseStorageService;
    let courseAdminService: CourseAdminService;
    let courseAccessStorageService: CourseAccessStorageService;
    let eventManager: EventManager;
    let featureToggleService: FeatureToggleService;
    let courseConversationsService: CourseConversationsService;
    let profileService: ProfileService;
    let localStorageService: LocalStorageService;
    let router: Router;
    let route: ActivatedRoute;

    let findSpy: ReturnType<typeof vi.spyOn>;
    let findCourseSpy: ReturnType<typeof vi.spyOn>;
    let getCourseSummarySpy: ReturnType<typeof vi.spyOn>;
    let deleteSpy: ReturnType<typeof vi.spyOn>;
    let courseSidebarService: CourseSidebarService;
    let websocketService: WebsocketService;

    const course = {
        id: 1,
        courseInformationSharingConfiguration: CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING,
    } as Course;

    beforeEach(async () => {
        const storageMap = new Map<string, string>();
        vi.stubGlobal('localStorage', {
            getItem: vi.fn((key: string) => storageMap.get(key) ?? null),
            setItem: vi.fn((key: string, value: string) => storageMap.set(key, value)),
            removeItem: vi.fn((key: string) => storageMap.delete(key)),
            clear: vi.fn(() => storageMap.clear()),
        });
        route = {
            snapshot: { firstChild: { params: { courseId: course1.id }, routeConfig: { path: `course-management/${course1.id}/exercises` }, data: {} } },
        } as unknown as ActivatedRoute;

        await TestBed.configureTestingModule({
            imports: [CourseManagementContainerComponent],
            providers: [
                MockProvider(CourseManagementService),
                MockProvider(CourseStorageService),
                MockProvider(CourseAccessStorageService),
                MockProvider(CourseAdminService),
                MockProvider(EventManager),
                MockProvider(FeatureToggleService),
                MockProvider(WebsocketService),
                MockProvider(ArtemisServerDateService),
                MockProvider(AlertService),
                { provide: Router, useClass: MockRouter },
                { provide: ActivatedRoute, useValue: route },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: FeatureToggleService, useClass: MockFeatureToggleService },
                { provide: CourseConversationsService, useClass: MockCourseConversationsService },
                { provide: HasAnyAuthorityDirective, useClass: MockHasAnyAuthorityDirective },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        courseService = TestBed.inject(CourseManagementService);
        courseStorageService = TestBed.inject(CourseStorageService);
        courseAdminService = TestBed.inject(CourseAdminService);
        courseAccessStorageService = TestBed.inject(CourseAccessStorageService);
        eventManager = TestBed.inject(EventManager);
        featureToggleService = TestBed.inject(FeatureToggleService);
        profileService = TestBed.inject(ProfileService);
        localStorageService = TestBed.inject(LocalStorageService);
        courseSidebarService = TestBed.inject(CourseSidebarService);
        router = TestBed.inject(Router);
        websocketService = TestBed.inject(WebsocketService);

        vi.spyOn(websocketService, 'subscribe').mockReturnValue(EMPTY);
        findSpy = vi.spyOn(courseService, 'findForManagement').mockReturnValue(
            of(
                new HttpResponse({
                    body: course1,
                    headers: new HttpHeaders(),
                }),
            ),
        );
        findCourseSpy = findSpy;
        fixture = TestBed.createComponent(CourseManagementContainerComponent);
        component = fixture.componentInstance;
        component.isShownViaLti.set(false);
        courseConversationsService = fixture.debugElement.injector.get(CourseConversationsService);

        getCourseSummarySpy = vi.spyOn(courseAdminService, 'getCourseSummary').mockReturnValue(
            of(
                new HttpResponse({
                    body: {
                        numberOfStudents: 100,
                        numberOfTutors: 10,
                        numberOfEditors: 5,
                        numberOfInstructors: 2,
                        numberOfParticipations: 500,
                        numberOfSubmissions: 1000,
                        numberOfResults: 800,
                        numberOfConversations: 5,
                        numberOfPosts: 20,
                        numberOfAnswerPosts: 15,
                        numberOfCompetencies: 8,
                        numberOfCompetencyProgress: 50,
                        numberOfLearnerProfiles: 100,
                        numberOfIrisChatSessions: 10,
                        numberOfLLMTraces: 25,
                        numberOfBuilds: 10,
                        numberOfExams: 2,
                        numberOfExercises: 11,
                        numberOfProgrammingExercises: 5,
                        numberOfTextExercises: 2,
                        numberOfModelingExercises: 0,
                        numberOfQuizExercises: 3,
                        numberOfFileUploadExercises: 1,
                        numberOfLectures: 3,
                        numberOfFaqs: 5,
                        numberOfTutorialGroups: 2,
                    },
                    headers: new HttpHeaders(),
                }),
            ),
        );

        deleteSpy = vi.spyOn(courseAdminService, 'delete').mockReturnValue(of(new HttpResponse<void>()));
        // No operation is running by default
        vi.spyOn(courseAdminService, 'getOperationProgress').mockReturnValue(of(new HttpResponse<CourseOperationProgressDTO | null>({ body: null, status: 204 })));

        vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({
            activeModuleFeatures: [MODULE_FEATURE_ATLAS, MODULE_FEATURE_HYPERION, MODULE_FEATURE_IRIS, MODULE_FEATURE_LECTURE, MODULE_FEATURE_LTI],
            activeProfiles: [PROFILE_PROD],
            gocastEnabled: true,
        } as unknown as ProfileInfo);

        vi.spyOn(courseConversationsService, 'course', 'get').mockReturnValue(course);
        vi.spyOn(courseStorageService, 'getCourse').mockReturnValue(course1);
        vi.spyOn(featureToggleService, 'getFeatureToggleActive').mockReturnValue(of(true));
    });
    afterEach(() => {
        component?.ngOnDestroy();
        vi.restoreAllMocks();
        localStorageService?.clear();
        TestBed.inject(SessionStorageService).clear();
        vi.unstubAllGlobals();
    });

    it('should call necessary methods on init', async () => {
        const getCourseStub = vi.spyOn(courseStorageService, 'getCourse');
        const notifyAboutCourseAccessStub = vi.spyOn(courseAccessStorageService, 'onCourseAccessed');
        const getSidebarItems = vi.spyOn(component, 'getSidebarItems');

        await component['initializeCourseManagementContainerComponent']();

        expect(getCourseStub).toHaveBeenCalledWith(1);
        expect(getSidebarItems).toHaveBeenCalledTimes(3);
        expect(findSpy).toHaveBeenCalledExactlyOnceWith(1);
        expect(notifyAboutCourseAccessStub).toHaveBeenCalledWith(
            1,
            CourseAccessStorageService.STORAGE_KEY,
            CourseAccessStorageService.MAX_DISPLAYED_RECENTLY_ACCESSED_COURSES_OVERVIEW,
        );
    });

    it('should keep presentations hidden until a delayed feature toggle response enables them', async () => {
        const presentationToggle = new Subject<boolean>();
        vi.spyOn(featureToggleService, 'getFeatureToggleActive').mockImplementation((feature) =>
            feature === FeatureToggle.PresentationAssessments ? presentationToggle : of(true),
        );
        vi.spyOn(courseService, 'findForManagement').mockReturnValue(
            of(
                new HttpResponse({
                    body: { ...course1, presentationAssessmentsEnabled: true },
                }),
            ),
        );

        await component.ngOnInit();

        expect(component.sidebarItems().find((item) => item.title === 'Presentations')).toBeUndefined();

        presentationToggle.next(true);
        expect(component.sidebarItems().find((item) => item.title === 'Presentations')).toBeTruthy();

        presentationToggle.next(false);
        expect(component.sidebarItems().find((item) => item.title === 'Presentations')).toBeUndefined();
    });

    it.each([
        { role: 'tutor', isAtLeastTutor: true, shown: true },
        { role: 'student', isAtLeastTutor: false, shown: false },
    ])('should show presentations in the sidebar of a $role: $shown', ({ isAtLeastTutor, shown }) => {
        component.course.set({ ...course1, isAtLeastTutor, isAtLeastEditor: false, isAtLeastInstructor: false, presentationAssessmentsEnabled: true });
        component['presentationAssessmentsActive'].set(true);

        const sidebarItems = component.getSidebarItems();

        expect(sidebarItems.some((item) => item.title === 'Presentations')).toBe(shown);
    });

    it('should update the Smart Quizzes sidebar item when the feature is toggled', async () => {
        const smartQuizzesToggle = new Subject<boolean>();
        vi.spyOn(featureToggleService, 'getFeatureToggleActive').mockImplementation((feature) => (feature === FeatureToggle.SmartQuizzes ? smartQuizzesToggle : of(true)));
        vi.spyOn(courseService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: { ...course1, isAtLeastEditor: true } })));

        await component['initializeCourseManagementContainerComponent']();

        expect(component.sidebarItems().some((item) => item.testId === 'smart-quizzes')).toBe(false);
        smartQuizzesToggle.next(true);
        expect(component.sidebarItems().some((item) => item.testId === 'smart-quizzes')).toBe(true);
        smartQuizzesToggle.next(false);
        expect(component.sidebarItems().some((item) => item.testId === 'smart-quizzes')).toBe(false);
    });

    it('should keep the transparent presentation layout for a selected exercise-linked presentation', () => {
        route.snapshot.firstChild!.data = { transparentCourseBody: true };
        (router as unknown as MockRouter).setUrl('/course-management/1/presentations/17/exercises/7');

        expect(component.hasTransparentCourseBody()).toBe(true);
    });

    it('should subscribe to profileService and set values correctly', async () => {
        await component['initializeCourseManagementContainerComponent']();

        expect(component.isProduction).toBe(true);
        expect(component.isTestServer).toBe(false);
        expect(component.atlasEnabled).toBe(true);
        expect(component.irisEnabled).toBe(true);
        expect(component.hyperionEnabled).toBe(true);
        expect(component.ltiEnabled).toBe(true);
        expect(component.localCIActive).toBe(false);
    });

    it('uses the course resolved for preparation on entry and refreshes it after a modification', async () => {
        const child = route.snapshot.firstChild!;
        child.routeConfig!.resolve = { course: CourseManagementResolve };
        const resolvedCourse = { ...course1, title: 'Resolved for the guide' };
        child.data = { course: resolvedCourse };
        const subscribe = vi.spyOn(eventManager, 'subscribe');
        await component['initializeCourseManagementContainerComponent']();
        expect(component.course()).toBe(resolvedCourse);
        expect(findSpy).not.toHaveBeenCalled();

        const onModification = subscribe.mock.calls.find(([event]) => event === 'courseModification')![1];
        onModification({ name: 'courseModification', content: 'updated' });
        expect(findSpy).toHaveBeenCalledExactlyOnceWith(1);
        expect(component.course()).toEqual(course1);
    });

    it('should load course successfully', () => {
        component.courseId.set(1);
        component.loadCourse().subscribe(() => {
            expect(component.course()).toEqual(course1);
        });

        expect(findCourseSpy).toHaveBeenCalledWith(1);
    });

    it.each([
        { instructor: true, editor: true, link: '42/settings' },
        { instructor: false, editor: true, link: '/courses/42/settings' },
        { instructor: false, editor: false, link: '/courses/42/settings' },
    ])('provides a single accessible settings destination for instructor=$instructor, editor=$editor', ({ instructor, editor, link }) => {
        component.courseId.set(42);
        component.course.set({ ...course1, isAtLeastTutor: true, isAtLeastEditor: editor, isAtLeastInstructor: instructor });
        const bottomItems = component.getSidebarItems().filter((item) => item.bottom);
        expect(bottomItems.map((item) => item.routerLink)).toEqual([link]);
    });

    it('should create sidebar items based on course properties', () => {
        component.course.set({
            ...course1,
            isAtLeastEditor: true,
            isAtLeastInstructor: true,
            tutorialGroupsConfiguration: {},
            onlineCourse: true,
        });
        component.lectureEnabled = true;
        component.atlasEnabled = true;
        component.ltiEnabled = true;
        component.irisEnabled = true;
        component.hyperionEnabled = true;
        component.athenaEnabled = true;
        component.tutorialGroupEnabled = true;
        component.gocastEnabled = true;
        const sidebarItems = component.getSidebarItems();

        expect(sidebarItems.find((item) => item.title === 'Overview')).toBeTruthy();
        expect(sidebarItems.find((item) => item.title === 'Exercises')).toBeTruthy();
        expect(sidebarItems.find((item) => item.title === 'Lectures')).toBeTruthy();
        expect(sidebarItems.find((item) => item.title === 'Tutorials')).toBeTruthy();
        expect(sidebarItems.find((item) => item.title === 'Exams')).toBeTruthy();
        expect(sidebarItems.find((item) => item.title === 'Competency Management')).toBeTruthy();
        expect(sidebarItems.find((item) => item.title === 'FAQs')).toBeTruthy();

        expect(sidebarItems.find((item) => item.title === 'Communication')).toBeTruthy();
        expect(sidebarItems.find((item) => item.title === 'IRIS Settings')).toBeTruthy();
        expect(sidebarItems.find((item) => item.title === 'Athena Settings')).toBeTruthy();
        expect(sidebarItems.find((item) => item.title === 'Assessment Dashboard')).toBeTruthy();
        expect(sidebarItems.find((item) => item.title === 'Scores')).toBeTruthy();
        expect(sidebarItems.find((item) => item.title === 'Statistics')).toBeTruthy();
        expect(sidebarItems.find((item) => item.title === 'LTI Configuration')).toBeTruthy();
        expect(sidebarItems.find((item) => item.title === 'TUM.Live')).toBeTruthy();
        expect(sidebarItems.find((item) => item.title === 'Settings')).toBeTruthy();
    });

    it('should not include the TUM.Live sidebar item when the integration is unavailable', () => {
        component.course.set(course1);
        component.gocastEnabled = false;

        const sidebarItems = component.getSidebarItems();

        expect(sidebarItems.find((item) => item.title === 'TUM.Live')).toBeUndefined();
    });
    it('should not include Tutorials sidebar item when tutorial group module feature is disabled', () => {
        component.course.set({
            ...course1,
            isAtLeastEditor: true,
            isAtLeastInstructor: true,
            tutorialGroupsConfiguration: {},
        });
        component.lectureEnabled = true;
        component.atlasEnabled = true;
        // tutorialGroupEnabled defaults to false (module feature disabled)

        const sidebarItems = component.getSidebarItems();

        expect(sidebarItems.find((item) => item.title === 'Tutorials')).toBeUndefined();
    });

    it('should not include sidebar items for disabled features for non-instructors', async () => {
        const courseWithDisabledFeatures = {
            ...course1,
            isAtLeastEditor: true,
            isAtLeastInstructor: false,
            courseInformationSharingConfiguration: CourseInformationSharingConfiguration.DISABLED,
        };
        component.course.set(courseWithDisabledFeatures);
        const sidebarItems = component.getSidebarItems();
        expect(sidebarItems.find((item) => item.title === 'Communication')).toBeUndefined();
        expect(sidebarItems.find((item) => item.title === 'TUM.Live')).toBeUndefined();
        expect(sidebarItems.find((item) => item.title === 'FAQs')).toBeTruthy();
    });

    it('should subscribe to course updates when handleCourseIdChange is called', () => {
        component.courseId.set(1);
        component.handleCourseIdChange(2);

        expect(component.courseId()).toBe(2);
        expect(findSpy).toHaveBeenCalledWith(2);
    });

    it('should toggle sidebar for CourseConversationsComponent', () => {
        const mockConversationsComponent = {
            isCollapsed: signal(false),
            toggleSidebar: vi.fn(),
        } as unknown as CourseConversationsComponent;
        // we have to set this to trick the component into believing it is a CourseConversationsComponent
        Object.setPrototypeOf(mockConversationsComponent, CourseConversationsComponent.prototype);

        component.activatedComponentReference.set(mockConversationsComponent);

        component.handleToggleSidebar();
        expect(mockConversationsComponent.toggleSidebar).toHaveBeenCalled();
    });

    it('should not toggle sidebar for non-CourseConversationsComponent', () => {
        component.activatedComponentReference.set(undefined);

        expect(() => component.handleToggleSidebar()).not.toThrow();
    });

    it('should set the page title on the conversations sidebar when activated', () => {
        route.snapshot.firstChild!.data = { pageTitle: 'overview.communication' };
        const mockConversationsComponent = {
            isCollapsed: signal(false),
            setPageTitle: vi.fn(),
        } as unknown as CourseConversationsComponent;
        // we have to set this to trick the component into believing it is a CourseConversationsComponent
        Object.setPrototypeOf(mockConversationsComponent, CourseConversationsComponent.prototype);

        component.onSubRouteActivate(mockConversationsComponent);

        expect(mockConversationsComponent.setPageTitle).toHaveBeenCalledWith('overview.communication');
    });

    it('should fetch course deletion summary correctly', () => {
        component.course.set({
            ...course1,
            testCourse: true,
        });

        let receivedCategories: any[] | undefined;
        component.fetchCourseDeletionSummary().subscribe((categories) => {
            receivedCategories = categories;
        });

        expect(getCourseSummarySpy).toHaveBeenCalledWith(1);
        expect(receivedCategories).toBeDefined();
        expect(receivedCategories!.length).toBeGreaterThan(0);

        // Check users category
        const usersCategory = receivedCategories!.find((c) => c.titleKey === 'artemisApp.course.delete.summary.category.users');
        expect(usersCategory).toBeDefined();
        expect(usersCategory?.items.find((i: any) => i.labelKey === 'artemisApp.course.delete.summary.numberOfStudents')?.value).toBe(100);
        expect(usersCategory?.items.find((i: any) => i.labelKey === 'artemisApp.course.delete.summary.numberOfTutors')?.value).toBe(10);

        // Check exercises category
        const exercisesCategory = receivedCategories!.find((c) => c.titleKey === 'artemisApp.course.delete.summary.category.exercises');
        expect(exercisesCategory).toBeDefined();
        expect(exercisesCategory?.items.find((i: any) => i.labelKey === 'artemisApp.course.delete.summary.numberOfProgrammingExercises')?.value).toBe(5);

        // Check communication category
        const communicationCategory = receivedCategories!.find((c) => c.titleKey === 'artemisApp.course.delete.summary.category.communication');
        expect(communicationCategory).toBeDefined();
        expect(communicationCategory?.items.find((i: any) => i.labelKey === 'artemisApp.course.delete.summary.numberOfPosts')?.value).toBe(20);
    });

    it('should warn in the delete and the reset dialog about exams that lose their bonus', () => {
        component.course.set(course1);
        getCourseSummarySpy.mockReturnValue(of(new HttpResponse({ body: { numberOfStudents: 1, examsLosingBonus: ['Final Exam (Databases)'] } })));
        const warning = { titleKey: 'entity.delete.summary.lostBonusWarning', items: [], warningLines: ['Final Exam (Databases)'] };
        const firstCategories: unknown[] = [];

        component.fetchCourseDeletionSummary().subscribe((categories) => firstCategories.push(categories[0]));
        component.fetchCourseResetSummary().subscribe((categories) => firstCategories.push(categories[0]));

        expect(firstCategories).toEqual([warning, warning]);
    });

    it('should return empty array if course id is undefined when fetching deletion summary', () => {
        component.course.set({});

        component.fetchCourseDeletionSummary().subscribe((categories) => {
            expect(categories).toEqual([]);
        });
    });

    it('should return empty array if deletion summary is null', () => {
        component.course.set(course1);
        getCourseSummarySpy.mockReturnValue(of(new HttpResponse({ body: null })));

        component.fetchCourseDeletionSummary().subscribe((categories) => {
            expect(categories).toEqual([]);
        });
    });

    it('should only end the confirmation dialog when the server accepted the deletion', () => {
        const eventManagerSpy = vi.spyOn(eventManager, 'broadcast');
        const dialogErrorSourceSpy = vi.spyOn(component.dialogErrorSource, 'next');

        component.deleteCourse(1);

        expect(deleteSpy).toHaveBeenCalledExactlyOnceWith(1);
        expect(dialogErrorSourceSpy).toHaveBeenCalledExactlyOnceWith('');
        // The course is deleted in the background: the lists are told when the deletion is completed, not when it was accepted
        expect(eventManagerSpy).not.toHaveBeenCalled();
        // Navigation happens when progress overlay is closed, not immediately after delete
        expect(router.navigate).not.toHaveBeenCalled();
    });

    it('should handle error when deleting course', () => {
        const error = { message: 'Error deleting course' };
        deleteSpy.mockReturnValue(throwError(() => error));
        const dialogErrorSourceSpy = vi.spyOn(component.dialogErrorSource, 'next');

        component.deleteCourse(1);

        expect(dialogErrorSourceSpy).toHaveBeenCalledWith(error.message);
    });

    describe('background deletion progress', () => {
        const progress = (operationType: CourseOperationType, status: CourseOperationStatus): CourseOperationProgressDTO => ({
            operationType,
            status,
            stepsCompleted: 1,
            totalSteps: 14,
            itemsProcessed: 0,
            totalItems: 0,
            failed: 0,
            weightedProgressPercent: status === CourseOperationStatus.COMPLETED ? 100 : 10,
        });

        let progressTopic: Subject<CourseOperationProgressDTO>;

        beforeEach(() => {
            progressTopic = new Subject<CourseOperationProgressDTO>();
            vi.spyOn(websocketService, 'subscribe').mockReturnValue(progressTopic as Observable<unknown>);
            vi.spyOn(courseAdminService, 'getOperationProgress').mockReturnValue(of(new HttpResponse<CourseOperationProgressDTO | null>({ body: null, status: 204 })));
            component.courseId.set(1);
        });

        it('should show the progress of the deletion and tell the course lists once when it is completed', () => {
            const eventManagerSpy = vi.spyOn(eventManager, 'broadcast');
            component['subscribeToOperationProgress'](1);

            progressTopic.next(progress(CourseOperationType.DELETE, CourseOperationStatus.IN_PROGRESS));
            expect(component.operationProgress()?.status).toBe(CourseOperationStatus.IN_PROGRESS);
            expect(eventManagerSpy).not.toHaveBeenCalled();

            progressTopic.next(progress(CourseOperationType.DELETE, CourseOperationStatus.COMPLETED));
            progressTopic.next(progress(CourseOperationType.DELETE, CourseOperationStatus.COMPLETED));

            expect(component.operationProgress()?.status).toBe(CourseOperationStatus.COMPLETED);
            expect(eventManagerSpy).toHaveBeenCalledExactlyOnceWith({ name: 'courseListModification', content: 'artemisApp.course.deleted' });
            // The user is taken to the courses when the overlay is closed
            expect(router.navigate).not.toHaveBeenCalled();
        });

        it('should not announce a deleted course for a failed deletion or another operation', () => {
            const eventManagerSpy = vi.spyOn(eventManager, 'broadcast');
            component['subscribeToOperationProgress'](1);

            progressTopic.next(progress(CourseOperationType.DELETE, CourseOperationStatus.FAILED));
            progressTopic.next(progress(CourseOperationType.RESET, CourseOperationStatus.COMPLETED));
            progressTopic.next(progress(CourseOperationType.ARCHIVE, CourseOperationStatus.COMPLETED));

            expect(eventManagerSpy).not.toHaveBeenCalled();
        });

        it('should show a running deletion after the page was reloaded', () => {
            const running = progress(CourseOperationType.DELETE, CourseOperationStatus.IN_PROGRESS);
            vi.spyOn(courseAdminService, 'getOperationProgress').mockReturnValue(of(new HttpResponse({ body: running })));

            component['subscribeToOperationProgress'](1);

            expect(courseAdminService.getOperationProgress).toHaveBeenCalledExactlyOnceWith(1);
            expect(component.operationProgress()).toEqual(running);
        });

        it('should not replace a newer progress message by the status that was read after the reload', () => {
            const newer = progress(CourseOperationType.DELETE, CourseOperationStatus.COMPLETED);
            const read = new Subject<HttpResponse<CourseOperationProgressDTO | null>>();
            vi.spyOn(courseAdminService, 'getOperationProgress').mockReturnValue(read);

            component['subscribeToOperationProgress'](1);
            progressTopic.next(newer);
            read.next(new HttpResponse({ body: progress(CourseOperationType.DELETE, CourseOperationStatus.IN_PROGRESS) }));

            expect(component.operationProgress()).toEqual(newer);
        });

        it.each([
            ['no operation is known', of(new HttpResponse<CourseOperationProgressDTO | null>({ body: null, status: 204 }))],
            ['the operation is not a deletion', of(new HttpResponse({ body: progress(CourseOperationType.RESET, CourseOperationStatus.IN_PROGRESS) }))],
            ['the deletion already ended', of(new HttpResponse({ body: progress(CourseOperationType.DELETE, CourseOperationStatus.COMPLETED) }))],
            ['the course is gone', throwError(() => new HttpErrorResponse({ status: 404 }))],
            ['the status is not readable', throwError(() => new HttpErrorResponse({ status: 403 }))],
        ])('should show nothing after the reload when %s', (_description, response) => {
            vi.spyOn(courseAdminService, 'getOperationProgress').mockReturnValue(response as Observable<HttpResponse<CourseOperationProgressDTO | null>>);
            const alertSpy = vi.spyOn(TestBed.inject(AlertService), 'addAlert');

            component['subscribeToOperationProgress'](1);

            expect(component.operationProgress()).toBeUndefined();
            expect(alertSpy).not.toHaveBeenCalled();
        });

        it('should not read the status of the operation for a user who is no administrator', () => {
            vi.spyOn(TestBed.inject(AccountService), 'hasAdministratorAccess').mockReturnValue(false);

            component['subscribeToOperationProgress'](1);

            expect(courseAdminService.getOperationProgress).not.toHaveBeenCalled();
        });
    });

    it('should navigate to course management when closing delete progress', () => {
        component.operationProgress.set({
            operationType: CourseOperationType.DELETE,
            status: CourseOperationStatus.COMPLETED,
            stepsCompleted: 10,
            totalSteps: 10,
            itemsProcessed: 0,
            totalItems: 0,
            failed: 0,
            weightedProgressPercent: 100,
        });

        component.closeProgress();

        expect(component.operationProgress()).toBeUndefined();
        expect(router.navigate).toHaveBeenCalledExactlyOnceWith(['/courses']);
    });

    it('should not navigate when closing non-delete progress', () => {
        component.operationProgress.set({
            operationType: CourseOperationType.RESET,
            status: CourseOperationStatus.COMPLETED,
            stepsCompleted: 10,
            totalSteps: 10,
            itemsProcessed: 0,
            totalItems: 0,
            failed: 0,
            weightedProgressPercent: 100,
        });

        component.closeProgress();

        expect(component.operationProgress()).toBeUndefined();
        expect(router.navigate).not.toHaveBeenCalled();
    });

    it('should render controls if child has configuration', () => {
        const stubSubComponent = TestBed.createComponent(ControlsTestingComponent);
        fixture.detectChanges();
        component.courseBody()!.nativeElement = { scrollTop: 123 } as HTMLElement;
        component.onSubRouteActivate(stubSubComponent.componentInstance);
        stubSubComponent.detectChanges();
        expect(component.courseBody()?.nativeElement.scrollTop).toBe(0);

        const expectedButton = fixture.debugElement.query(By.css('#test-button'));
        expect(expectedButton).toBeNull();
    });

    it('should set hasSidebar when onSubRouteActivate is called on communication route', () => {
        vi.spyOn(router, 'url', 'get').mockReturnValue('/course-management/1/communication');

        component.onSubRouteActivate({});

        expect(component.communicationRouteLoaded()).toBe(true);
        expect(component.hasSidebar()).toBe(true);
    });

    it('should set hasSidebar to true when an intermediate route has hasSidebar: true', () => {
        vi.spyOn(router, 'url', 'get').mockReturnValue('/course-management/1/exams/3/students');
        route.snapshot = {
            firstChild: {
                data: { hasSidebar: true },
                firstChild: {
                    data: {},
                },
            },
        } as any;

        component.onSubRouteActivate({});

        expect(component.communicationRouteLoaded()).toBe(false);
        expect(component.hasSidebar()).toBe(true);
    });

    it('should set hasSidebar to true when a leaf route has hasSidebar: true', () => {
        vi.spyOn(router, 'url', 'get').mockReturnValue('/course-management/1/exams');
        route.snapshot = {
            firstChild: {
                data: {},
                firstChild: {
                    data: { hasSidebar: true },
                },
            },
        } as any;

        component.onSubRouteActivate({});

        expect(component.communicationRouteLoaded()).toBe(false);
        expect(component.hasSidebar()).toBe(true);
    });

    it('should set hasSidebar to false when no route in hierarchy has hasSidebar and not communication', () => {
        vi.spyOn(router, 'url', 'get').mockReturnValue('/course-management/1/exercises');
        route.snapshot = {
            firstChild: {
                data: {},
                firstChild: {
                    data: {},
                },
            },
        } as any;

        component.onSubRouteActivate({});

        expect(component.communicationRouteLoaded()).toBe(false);
        expect(component.hasSidebar()).toBe(false);
    });

    it('should set up conversation service if course has communication enabled', () => {
        const setUpConversationServiceSpy = vi.spyOn(courseConversationsService, 'setUpConversationService').mockImplementation(() => {
            return new Observable((subscriber) => subscriber.complete());
        });

        component.course.set({
            ...course1,
            courseInformationSharingConfiguration: CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING,
        });
        vi.spyOn(router, 'url', 'get').mockReturnValue('/course-management/1/communication');
        component.onSubRouteActivate({});
        fixture.detectChanges();

        expect(component.communicationRouteLoaded()).toBe(true);
        expect(setUpConversationServiceSpy).toHaveBeenCalled();
    });

    it('should toggle isNavbarCollapsed when toggleCollapseState is called', () => {
        component.isNavbarCollapsed.set(false);
        expect(component.isNavbarCollapsed()).toBe(false);

        component.toggleCollapseState();
        expect(component.isNavbarCollapsed()).toBe(true);

        component.toggleCollapseState();
        expect(component.isNavbarCollapsed()).toBe(false);
    });

    it('should get collapse state from localStorage on init', async () => {
        localStorageService.store<boolean>('navbar.collapseState', true);

        await component['initializeCourseManagementContainerComponent']();

        expect(component.isNavbarCollapsed()).toBe(true);

        localStorageService.store<boolean>('navbar.collapseState', false);

        component.getCollapseStateFromStorage();

        expect(component.isNavbarCollapsed()).toBe(false);
    });

    it('should set isNavbarCollapsed to false by default if not in localStorageService', async () => {
        localStorageService.remove('navbar.collapseState');

        await component['initializeCourseManagementContainerComponent']();

        expect(component.isNavbarCollapsed()).toBe(false);
    });

    it('should save collapse state to localStorage when toggleCollapseState is called', () => {
        component.isNavbarCollapsed.set(false);

        component.toggleCollapseState();

        expect(localStorageService.retrieve<boolean>('navbar.collapseState')).toBe(true);

        component.toggleCollapseState();

        expect(localStorageService.retrieve<boolean>('navbar.collapseState')).toBe(false);
    });

    it('should correctly determine if course is active', () => {
        const activeCourse = { ...course1, endDate: dayjs().add(1, 'day') } as Course;
        const inactiveCourse = { ...course1, endDate: dayjs().subtract(1, 'day') } as Course;
        const noEndDateCourse = { ...course1, endDate: null } as unknown as Course;

        expect(component.isCourseActive(activeCourse)).toBe(true);
        expect(component.isCourseActive(inactiveCourse)).toBe(false);
        expect(component.isCourseActive(noEndDateCourse)).toBe(true);
    });

    it('should subscribe to course modifications', async () => {
        const eventSubscription = vi.spyOn(eventManager, 'subscribe');
        await component['initializeCourseManagementContainerComponent']();

        expect(eventSubscription).toHaveBeenCalledWith('courseModification', expect.any(Function));
    });

    it('should unsubscribe from all subscriptions on destroy', () => {
        const ngUnsubscribeNextSpy = vi.spyOn(component.ngUnsubscribe, 'next');
        const ngUnsubscribeCompleteSpy = vi.spyOn(component.ngUnsubscribe, 'complete');

        component.ngOnDestroy();

        expect(ngUnsubscribeNextSpy).toHaveBeenCalled();
        expect(ngUnsubscribeCompleteSpy).toHaveBeenCalled();
    });

    it('should toggle sidebar via keyboard shortcut', () => {
        const handleToggleSidebarSpy = vi.spyOn(component, 'handleToggleSidebar');

        const event = new KeyboardEvent('keydown', {
            key: 'b',
            ctrlKey: true,
            shiftKey: true,
        });

        component.onKeyDownControlShiftB(event);

        expect(handleToggleSidebarSpy).toHaveBeenCalled();
    });

    it('should toggle collapse state via keyboard shortcut', () => {
        const toggleCollapseStateSpy = vi.spyOn(component, 'toggleCollapseState');

        const event = new KeyboardEvent('keydown', {
            key: 'm',
            ctrlKey: true,
        });

        component.onKeyDownControlM(event);

        expect(toggleCollapseStateSpy).toHaveBeenCalled();
    });

    it('should get page title from route data', () => {
        route.snapshot.firstChild!.data = { pageTitle: 'Test Page Title' };

        component.getPageTitle();

        expect(component.pageTitle()).toBe('Test Page Title');
    });

    it('should set empty page title when no route data available', () => {
        route.snapshot.firstChild!.data = {};

        component.getPageTitle();

        expect(component.pageTitle()).toBe('');
    });

    it('should handle component activation with controls', () => {
        const getPageTitleSpy = vi.spyOn(component, 'getPageTitle');
        const tryRenderControlsSpy = vi.spyOn(component as any, 'tryRenderControls').mockImplementation(() => {});

        const controlsComponent = {
            controlConfiguration: {
                subject: new Subject<TemplateRef<any>>(),
            },
            controlsRendered: new Subject<void>(),
        };

        component.onSubRouteActivate(controlsComponent);

        expect(getPageTitleSpy).toHaveBeenCalled();
        expect(component.controlConfiguration()).toBe(controlsComponent.controlConfiguration);

        const template = {} as TemplateRef<any>;
        controlsComponent.controlConfiguration.subject.next(template);

        controlsComponent.controlsRendered.next();

        expect(component.controls()).toBe(template);
        expect(tryRenderControlsSpy).toHaveBeenCalled();
    });

    it('should handle component deactivation and clean up controls', () => {
        const removeCurrentControlsViewSpy = vi.spyOn(component as any, 'removeCurrentControlsView');

        component.onSubRouteDeactivate();

        expect(removeCurrentControlsViewSpy).toHaveBeenCalled();
        expect(component.controls()).toBeUndefined();
        expect(component.controlConfiguration()).toBeUndefined();
    });

    it('should check for unread messages if messaging is enabled', () => {
        const checkForUnreadMessagesSpy = vi.spyOn(courseConversationsService, 'checkForUnreadMessages');
        const subscribeToHasUnreadMessagesSpy = vi.spyOn(component as any, 'subscribeToHasUnreadMessages');
        const courseWithMessaging = {
            ...course1,
            courseInformationSharingConfiguration: CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING,
        };
        component.course.set(courseWithMessaging);

        component.setupConversationService();
        expect(checkForUnreadMessagesSpy).toHaveBeenCalled();
        expect(checkForUnreadMessagesSpy).toHaveBeenCalledExactlyOnceWith(courseWithMessaging);
        expect(subscribeToHasUnreadMessagesSpy).toHaveBeenCalledExactlyOnceWith();
        expect(component.checkedForUnreadMessages()).toBe(true);
    });

    it('should not check for unread messages if communication is disabled', () => {
        const checkForUnreadMessagesSpy = vi.spyOn(courseConversationsService, 'checkForUnreadMessages');

        component.course.set({
            ...course1,
            courseInformationSharingConfiguration: CourseInformationSharingConfiguration.DISABLED,
        });

        component.setupConversationService();

        expect(checkForUnreadMessagesSpy).not.toHaveBeenCalled();
    });

    it('should toggle sidebar collapse state when courseSidebarService emits events', () => {
        fixture.detectChanges();

        courseSidebarService.openSidebar();
        expect(component.isSidebarCollapsed()).toBe(true);

        courseSidebarService.closeSidebar();
        expect(component.isSidebarCollapsed()).toBe(false);
    });

    it('should set isSettingsPage to false when not on settings page', async () => {
        vi.spyOn(router, 'url', 'get').mockReturnValue('/course-management/1/exercises');
        await component['initializeCourseManagementContainerComponent']();
        expect(component.isSettingsPage()).toBe(false);
    });
    it('should set isSettingsPage to true when on settings page', async () => {
        vi.spyOn(router, 'url', 'get').mockReturnValue('/course-management/1/settings');
        vi.spyOn(router, 'events', 'get').mockReturnValue(of(new NavigationEnd(0, '/course-management/1/settings', '')));
        await component['initializeCourseManagementContainerComponent']();
        expect(component.isSettingsPage()).toBe(true);
    });

    it('should not subscribe to auto orchestration notifications when AtlasLLM is inactive', async () => {
        // Atlas is active in the default profile of this spec, AtlasLLM is not, and the runtime toggle returns true.
        // Nothing publishes to the orchestrator topic on such a server, so the subscription must not be opened.
        const subscribeSpy = vi.spyOn(TestBed.inject(AutoOrchestrationNotificationService), 'subscribeToCourse');

        await component['initializeCourseManagementContainerComponent']();

        expect(subscribeSpy).not.toHaveBeenCalled();
    });

    it('should subscribe to auto orchestration notifications when AtlasLLM is active', async () => {
        vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({
            activeModuleFeatures: [MODULE_FEATURE_ATLAS, MODULE_FEATURE_ATLASLLM],
            activeProfiles: [PROFILE_PROD],
        } as unknown as ProfileInfo);
        const subscribeSpy = vi.spyOn(TestBed.inject(AutoOrchestrationNotificationService), 'subscribeToCourse');

        await component['initializeCourseManagementContainerComponent']();

        expect(subscribeSpy).toHaveBeenCalled();
    });
    it('broadcasts a successful course reset and clears the dialog error', () => {
        vi.spyOn(courseAdminService, 'reset').mockReturnValue(of(new HttpResponse<void>()));
        const broadcast = vi.spyOn(eventManager, 'broadcast');
        const message = vi.spyOn(component.dialogErrorSource, 'next');
        component.resetCourse(1);
        expect(courseAdminService.reset).toHaveBeenCalledExactlyOnceWith(1);
        expect(broadcast).toHaveBeenCalledExactlyOnceWith({ name: 'courseModification', content: 'artemisApp.course.reset' });
        expect(message).toHaveBeenCalledExactlyOnceWith('');
    });

    it('keeps the reset dialog open with the failed reset message', () => {
        vi.spyOn(courseAdminService, 'reset').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403, statusText: 'Forbidden' })));
        const broadcast = vi.spyOn(eventManager, 'broadcast');
        const message = vi.spyOn(component.dialogErrorSource, 'next');
        component.resetCourse(1);
        expect(message).toHaveBeenCalledWith(expect.stringContaining('403'));
        expect(broadcast).not.toHaveBeenCalled();
    });

    it.each([Authority.ADMIN, Authority.SUPER_ADMIN])('should offer to reset and to delete the course in the settings for %s', async (authority) => {
        vi.spyOn(TestBed.inject(AccountService), 'hasAnyAuthorityDirect').mockImplementation((authorities) => authorities.includes(authority));
        component.course.set(course1);
        fixture.detectChanges();
        await fixture.whenStable();
        component.isSettingsPage.set(true);
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('#reset-course')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('#delete-course')).not.toBeNull();
    });

    describe('course body fill', () => {
        const flushObserver = () => Promise.resolve();

        /** Appends a routed root with the given number of element children, as the router would. */
        function appendRoutedRoot(container: HTMLElement, childCount: number): HTMLElement {
            const root = document.createElement('div');
            for (let i = 0; i < childCount; i++) {
                root.appendChild(document.createElement('div'));
            }
            container.appendChild(root);
            return root;
        }

        async function renderCourseBody(): Promise<HTMLElement> {
            component.course.set(course1);
            fixture.detectChanges();
            await fixture.whenStable();
            return component.courseBody()!.nativeElement;
        }

        it('should mark the course body while the routed page renders one root element', async () => {
            const courseBody = await renderCourseBody();
            const root = appendRoutedRoot(courseBody, 1);
            await flushObserver();
            expect(courseBody.classList).toContain(COURSE_BODY_FILL_CLASS);

            root.appendChild(document.createElement('div'));
            await flushObserver();
            expect(courseBody.classList).not.toContain(COURSE_BODY_FILL_CLASS);
        });

        it('should observe a recreated course body and release the previous one', async () => {
            const previousCourseBody = await renderCourseBody();
            component.course.set(undefined);
            fixture.detectChanges();
            await fixture.whenStable();

            appendRoutedRoot(previousCourseBody, 1);
            await flushObserver();
            expect(previousCourseBody.classList).not.toContain(COURSE_BODY_FILL_CLASS);

            const courseBody = await renderCourseBody();
            expect(courseBody).not.toBe(previousCourseBody);
            appendRoutedRoot(courseBody, 1);
            await flushObserver();
            expect(courseBody.classList).toContain(COURSE_BODY_FILL_CLASS);
        });

        it('should stop observing when the shell is destroyed', async () => {
            const courseBody = await renderCourseBody();
            fixture.destroy();

            appendRoutedRoot(courseBody, 1);
            await flushObserver();
            expect(courseBody.classList).not.toContain(COURSE_BODY_FILL_CLASS);
        });
    });
});
