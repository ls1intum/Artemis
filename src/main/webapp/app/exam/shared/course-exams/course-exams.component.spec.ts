import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, RouterModule } from '@angular/router';
import { CourseExamsComponent } from 'app/exam/shared/course-exams/course-exams.component';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExamForOverview } from 'app/exam/shared/entities/exam-for-overview.model';
import dayjs from 'dayjs/esm';
import { MockComponent, MockDirective, MockModule, MockPipe, MockProvider } from 'ng-mocks';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';
import { ExamParticipationService } from 'app/exam/overview/services/exam-participation.service';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { StudentExamDTO } from 'app/exam/shared/entities/student-exam-dto.model';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { CourseStorageService } from 'app/course/manage/services/course-storage.service';
import { SidebarComponent } from 'app/course/sidebar/sidebar.component';
import { SearchFilterComponent } from 'app/shared-ui/search-filter/search-filter.component';
import { SearchFilterPipe } from 'app/foundation/pipes/search-filter.pipe';
import { ExamMode } from 'app/exam/shared/entities/exam-mode.model';

import { FormsModule, ReactiveFormsModule } from '@angular/forms';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { CourseOverviewService } from 'app/course/overview/services/course-overview.service';
import { SidebarCardElement } from 'app/foundation/types/sidebar';
import { CourseOverviewTabDataService } from 'app/course/overview/services/course-overview-tab-data.service';
import { CourseTabRefreshService } from 'app/course/overview/services/course-tab-refresh.service';
import { signal } from '@angular/core';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { CourseConversationsService } from 'app/communication/service/course-conversations.service';
import { MockCourseConversationsService } from 'test/helpers/mocks/service/mock-course-conversations.service';

describe('CourseExamsComponent', () => {
    let component: CourseExamsComponent;
    let componentFixture: ComponentFixture<CourseExamsComponent>;
    let courseStorageService: CourseStorageService;
    let courseOverviewService: CourseOverviewService;
    let examParticipationService: ExamParticipationService;
    let courseOverviewTabDataService: CourseOverviewTabDataService;
    let courseTabRefreshService: CourseTabRefreshService;
    const router = new MockRouter();

    const parentParamsSubject = new BehaviorSubject({ courseId: '1' });

    const visibleRealExam1 = {
        id: 1,
        visibleDate: dayjs().subtract(1, 'days'),
        startDate: dayjs().subtract(30, 'minutes'),
        examMode: ExamMode.REAL,
    } as Exam;

    const childParamsSubject = new BehaviorSubject({ examId: visibleRealExam1.id });

    const visibleRealExam2 = {
        id: 2,

        visibleDate: dayjs().subtract(2, 'days'),
        startDate: dayjs().subtract(1, 'days'),
        examMode: ExamMode.REAL,
    } as Exam;

    const notVisibleRealExam = {
        id: 3,
        visibleDate: dayjs().add(2, 'days'),
        startDate: dayjs().add(1, 'days'),
        examMode: ExamMode.REAL,
    } as Exam;

    const visiblePracticeExam1 = {
        id: 11,
        visibleDate: dayjs().subtract(1, 'days'),
        startDate: dayjs().subtract(30, 'minutes'),
        examMode: ExamMode.PRACTICE,
    } as Exam;

    const visiblePracticeExam2 = {
        id: 12,
        visibleDate: dayjs().subtract(4, 'days'),
        startDate: dayjs().subtract(1, 'days'),
        examMode: ExamMode.PRACTICE,
    } as Exam;

    const notVisiblePracticeExam = {
        id: 13,
        visibleDate: dayjs().add(2, 'days'),
        startDate: dayjs().add(1, 'days'),
        examMode: ExamMode.PRACTICE,
    } as Exam;

    // The practice-exams-per-user endpoint returns StudentExamDTO, whose nested `exam` is the slimmed
    const toExamForStudentExamDTO = (exam: Exam) => ({ id: exam.id!, title: exam.title, examMode: exam.examMode ?? ExamMode.REAL, workingTime: exam.workingTime ?? 0 });

    const studentExamForExam3AndSubmitted: StudentExamDTO = {
        id: 11,
        started: true,
        startedDate: dayjs().subtract(2, 'hour'),
        submitted: true,
        submissionDate: dayjs().subtract(1, 'hour'),
        testRun: false,
        exam: toExamForStudentExamDTO(visiblePracticeExam1),
    };

    const studentExamForExam3AndNotSubmitted: StudentExamDTO = {
        id: 12,
        started: true,
        startedDate: dayjs().subtract(2, 'hour'),
        testRun: false,
        exam: toExamForStudentExamDTO(visiblePracticeExam1),
    };

    beforeEach(() => {
        router.navigate.mockClear();
        router.navigate.mockImplementation(() => Promise.resolve(true));

        TestBed.configureTestingModule({
            imports: [
                RouterModule.forRoot([]),
                MockModule(FormsModule),
                MockModule(ReactiveFormsModule),
                MockDirective(TranslateDirective),
                CourseExamsComponent,
                SidebarComponent,
                MockComponent(SearchFilterComponent),
                MockPipe(ArtemisTranslatePipe),
                MockPipe(SearchFilterPipe),
            ],
            providers: [
                { provide: Router, useValue: router },
                {
                    provide: ActivatedRoute,
                    useValue: {
                        parent: {
                            params: parentParamsSubject.asObservable(),
                            snapshot: { params: { courseId: '1' } },
                        },
                        firstChild: {
                            params: childParamsSubject.asObservable(),
                            snapshot: { params: { examId: visibleRealExam1.id } },
                        },
                        pathFromRoot: [{ snapshot: { url: [{ path: 'courses' }, { path: '1' }] } }, { snapshot: { url: [{ path: 'exams' }] } }],
                        params: childParamsSubject.asObservable(),
                        snapshot: { params: { examId: visibleRealExam1.id } },
                    },
                },
                MockProvider(CourseStorageService),
                MockProvider(ArtemisServerDateService),
                MockProvider(ExamParticipationService),
                MockProvider(CourseOverviewTabDataService),
                MockProvider(CourseTabRefreshService),
                MockProvider(SessionStorageService),
                MockProvider(CourseOverviewService),
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: AccountService, useClass: MockAccountService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: CourseConversationsService, useClass: MockCourseConversationsService },
            ],
        })
            .compileComponents()
            .then(() => {
                courseStorageService = TestBed.inject(CourseStorageService);
                examParticipationService = TestBed.inject(ExamParticipationService);
                courseOverviewService = TestBed.inject(CourseOverviewService);
                courseOverviewTabDataService = TestBed.inject(CourseOverviewTabDataService);
                courseTabRefreshService = TestBed.inject(CourseTabRefreshService);

                (examParticipationService as any).examIsStarted$ = of(false);
                examParticipationService.currentlyLoadedStudentExam = new Subject<StudentExam>();
                (examParticipationService as any).testStudentExams = signal([]);

                vi.spyOn(courseTabRefreshService, 'reselections').mockReturnValue(new Subject<void>().asObservable());
                vi.spyOn(courseStorageService, 'getCourse').mockReturnValue({});
                vi.spyOn(courseOverviewTabDataService, 'loadExamsIfNeeded').mockReturnValue(
                    of([visibleRealExam1, visibleRealExam2, notVisibleRealExam, visiblePracticeExam1, visiblePracticeExam2, notVisiblePracticeExam] as ExamForOverview[]),
                );
                vi.spyOn(examParticipationService, 'loadStudentExamsForPracticeExamsPerCourseAndPerUserForOverviewPage').mockReturnValue(of(undefined));
                vi.spyOn(examParticipationService, 'getRealExamSidebarData').mockReturnValue(of([]));

                componentFixture = TestBed.createComponent(CourseExamsComponent);
                component = componentFixture.componentInstance;
            });
    });

    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('exam should be visible', () => {
        componentFixture.detectChanges();
        expect(component['isVisible'](visibleRealExam1)).toBe(true);
    });

    it('exam should not be visible', () => {
        componentFixture.detectChanges();
        expect(component['isVisible'](notVisibleRealExam)).toBe(false);
    });

    it('should correctly return StudentExams by id in reverse order', () => {
        const resultArray = [studentExamForExam3AndNotSubmitted, studentExamForExam3AndSubmitted];
        expect(component['getStudentExamForExamIdOrderedByIdReverse']([studentExamForExam3AndSubmitted, studentExamForExam3AndNotSubmitted], 11)).toEqual(resultArray);
    });

    it('should reuse the loaded exams when the routed tab component is recreated during the same course visit', async () => {
        componentFixture.detectChanges();
        await Promise.resolve();
        const firstExams = component.exams();

        componentFixture.destroy();
        const returnedFixture = TestBed.createComponent(CourseExamsComponent);
        const returnedComponent = returnedFixture.componentInstance;
        returnedFixture.detectChanges();
        await Promise.resolve();

        expect(courseOverviewTabDataService.loadExamsIfNeeded).toHaveBeenCalled();
        expect(returnedComponent.exams()).toBe(firstExams);
        expect(returnedComponent['realExamsOfCourse']()).toEqual([visibleRealExam2, visibleRealExam1]);
        expect(returnedComponent['practiceExamsOfCourse']()).toEqual([visiblePracticeExam2, visiblePracticeExam1]);

        returnedFixture.destroy();
    });

    it('should expose an empty exam list and a non-selected state when the overview request fails', async () => {
        vi.spyOn(courseOverviewTabDataService, 'loadExamsIfNeeded').mockReturnValue(throwError(() => new Error('network')));
        (TestBed.inject(ActivatedRoute) as any).firstChild.snapshot.params.examId = undefined;
        componentFixture = TestBed.createComponent(CourseExamsComponent);
        component = componentFixture.componentInstance;
        componentFixture.detectChanges();
        await Promise.resolve();

        expect(component.exams()).toEqual([]);
        expect(component.examSelected()).toBe(false);
        expect(router.navigate).not.toHaveBeenCalled();
    });

    it('should navigate to the last selected exam before considering an upcoming exam', async () => {
        router.navigate.mockClear();
        vi.spyOn(TestBed.inject(SessionStorageService), 'retrieve').mockReturnValue(42);
        const upcomingSpy = vi.spyOn(courseOverviewService, 'getUpcomingExam').mockReturnValue({ id: 43 } as Exam);
        (TestBed.inject(ActivatedRoute) as any).firstChild.snapshot.params.examId = undefined;
        childParamsSubject.next({ examId: undefined });
        componentFixture = TestBed.createComponent(CourseExamsComponent);
        component = componentFixture.componentInstance;
        componentFixture.detectChanges();
        await Promise.resolve();

        expect(upcomingSpy).toHaveBeenCalled();
        expect(router.navigate).toHaveBeenCalledWith([42], { relativeTo: TestBed.inject(ActivatedRoute), replaceUrl: true });
    });

    it('should navigate to the upcoming exam when none was selected previously', async () => {
        router.navigate.mockClear();
        vi.spyOn(TestBed.inject(SessionStorageService), 'retrieve').mockReturnValue(undefined);
        vi.spyOn(courseOverviewService, 'getUpcomingExam').mockReturnValue({ id: 43 } as Exam);
        (TestBed.inject(ActivatedRoute) as any).firstChild.snapshot.params.examId = undefined;
        childParamsSubject.next({ examId: undefined });
        componentFixture = TestBed.createComponent(CourseExamsComponent);
        component = componentFixture.componentInstance;
        componentFixture.detectChanges();
        await Promise.resolve();

        expect(router.navigate).toHaveBeenCalledWith([43], { relativeTo: TestBed.inject(ActivatedRoute), replaceUrl: true });
    });

    it('should gate the outlet for a supervised session exam that is selected by a later navigation', () => {
        const supervisedSessionExam = { ...visiblePracticeExam1, id: 77, examMode: ExamMode.PRACTICE_WITH_SUPERVISED_SESSION } as ExamForOverview;
        vi.spyOn(courseOverviewTabDataService, 'loadExamsIfNeeded').mockReturnValue(of([supervisedSessionExam]));
        const route = TestBed.inject(ActivatedRoute) as any;
        route.firstChild = undefined;
        componentFixture = TestBed.createComponent(CourseExamsComponent);
        component = componentFixture.componentInstance;
        componentFixture.detectChanges();
        component.testStudentExamsLoaded.set(false);
        expect(component.canRenderSelectedExam()).toBe(true);

        // the auto-navigation activates the exam child route only after the component exists
        route.firstChild = { snapshot: { params: { examId: 77 } } };
        router.setUrl('/courses/1/exams/77');

        expect(component.canRenderSelectedExam()).toBe(false);
        component.testStudentExamsLoaded.set(true);
        expect(component.canRenderSelectedExam()).toBe(true);
    });

    it('should keep the selected exam from the URL without redirecting', () => {
        (TestBed.inject(ActivatedRoute) as any).firstChild = { snapshot: { params: { examId: 1 } } };
        component['navigateToExam']();

        expect(component.examSelected()).toBe(true);
        expect(router.navigate).not.toHaveBeenCalled();
    });

    it('should correctly update new exams', async () => {
        const newExam = {
            id: 42,
            workingTime: 60,
        } as unknown as StudentExam;
        // exams are now fetched via loadExamsIfNeeded

        vi.spyOn(examParticipationService, 'getRealExamSidebarData').mockReturnValue(of([newExam as any]));
        componentFixture = TestBed.createComponent(CourseExamsComponent);
        component = componentFixture.componentInstance;
        componentFixture.detectChanges();
        // Allow promise from lastValueFrom in updateExams() to resolve
        await Promise.resolve();
        await Promise.resolve();
        expect(component['realExamWorkingTimeByExamId']().has(newExam.id!)).toBe(true);
    });

    it('should cancel previous request when a new course is loaded', async () => {
        // Destroy the component created in beforeEach to avoid duplicate subscriptions
        componentFixture.destroy();

        const subject1 = new Subject<StudentExamDTO[]>();
        const subject2 = new Subject<StudentExamDTO[]>();

        const getRealExamSidebarDataSpy = vi.spyOn(examParticipationService, 'getRealExamSidebarData').mockReturnValueOnce(subject1).mockReturnValueOnce(subject2);

        // Recreate the component
        componentFixture = TestBed.createComponent(CourseExamsComponent);
        component = componentFixture.componentInstance;

        // Triggers initial loadExams(1)
        componentFixture.detectChanges();
        await Promise.resolve();

        expect(getRealExamSidebarDataSpy).toHaveBeenCalledWith(1);

        // Switch to a new course
        parentParamsSubject.next({ courseId: '2' });
        componentFixture.detectChanges();
        await Promise.resolve();

        expect(getRealExamSidebarDataSpy).toHaveBeenCalledWith(2);

        // Resolve out-of-order (course 2 responds first, course 1 responds late)
        subject2.next([{ id: 43, workingTime: 120 } as StudentExamDTO]);
        subject1.next([{ id: 42, workingTime: 60 } as StudentExamDTO]);

        // Course 1 map should be ignored because its subscription was cancelled
        expect(component['realExamWorkingTimeByExamId']().has(42)).toBe(false);
        expect(component['realExamWorkingTimeByExamId']().get(43)).toBe(120);
    });

    it('should correctly return visible real exams ordered according to startedDate', async () => {
        componentFixture.detectChanges();
        await Promise.resolve();
        const resultArray = [visibleRealExam2, visibleRealExam1];
        expect(component['realExamsOfCourse']()).toEqual(resultArray);
    });

    it('should correctly return visible test exams ordered according to startedDate', async () => {
        componentFixture.detectChanges();
        await Promise.resolve();
        const resultArray = [visiblePracticeExam2, visiblePracticeExam1];
        expect(component['practiceExamsOfCourse']()).toEqual(resultArray);
    });

    it('should group all exams as test when all exams are test exams', () => {
        const practiceExams: Exam[] = [
            { id: 1, title: 'Test Exam 1', examMode: ExamMode.PRACTICE } as Exam,
            { id: 2, title: 'Test Exam 2', examMode: ExamMode.PRACTICE } as Exam,
            { id: 3, title: 'Test Exam 3', examMode: ExamMode.PRACTICE } as Exam,
        ];

        vi.spyOn(courseOverviewService, 'mapExamToSidebarCardElement').mockImplementation((exam) => ({ title: exam.title }) as SidebarCardElement);
        const groupedExams = component['groupExamsByRealOrTestOrAttempt']([], practiceExams, new Map());

        expect(groupedExams['real'].entityData).toHaveLength(0);
        expect(groupedExams['test'].entityData).toHaveLength(3);
        expect(courseOverviewService.mapExamToSidebarCardElement).toHaveBeenCalledTimes(3);
        expect(groupedExams['test'].entityData[0].title).toBe('Test Exam 1');
        expect(groupedExams['test'].entityData[1].title).toBe('Test Exam 2');
        expect(groupedExams['test'].entityData[2].title).toBe('Test Exam 3');
    });

    it('should group all exam types correctly and map to sidebar card elements', () => {
        const practiceExams: Exam[] = [
            { id: 1, title: 'Test Exam 1', examMode: ExamMode.PRACTICE } as Exam,
            { id: 2, title: 'Test Exam 2', examMode: ExamMode.PRACTICE } as Exam,
            { id: 3, title: 'Test Exam 3', examMode: ExamMode.PRACTICE } as Exam,
        ];

        const realExams: Exam[] = [
            { id: 1, title: 'Real Exam 1', examMode: ExamMode.REAL } as Exam,
            { id: 2, title: 'Real Exam 2', examMode: ExamMode.REAL } as Exam,
            { id: 3, title: 'Real Exam 3', examMode: ExamMode.REAL } as Exam,
        ];

        vi.spyOn(courseOverviewService, 'mapExamToSidebarCardElement').mockImplementation((exam) => ({ title: exam.title }) as SidebarCardElement);
        const groupedExams = component['groupExamsByRealOrTestOrAttempt'](realExams, practiceExams, new Map());

        expect(groupedExams['real'].entityData).toHaveLength(3);
        expect(groupedExams['test'].entityData).toHaveLength(3);
        expect(courseOverviewService.mapExamToSidebarCardElement).toHaveBeenCalledTimes(6);
        expect(groupedExams['test'].entityData[0].title).toBe('Test Exam 1');
        expect(groupedExams['test'].entityData[1].title).toBe('Test Exam 2');
        expect(groupedExams['test'].entityData[2].title).toBe('Test Exam 3');
        expect(groupedExams['real'].entityData[0].title).toBe('Real Exam 1');
        expect(groupedExams['real'].entityData[1].title).toBe('Real Exam 2');
        expect(groupedExams['real'].entityData[2].title).toBe('Real Exam 3');
    });

    it('should sort exams by startDate', () => {
        const exams: Exam[] = [
            { id: 1, title: 'Exam 1', startDate: dayjs().subtract(10, 'minutes') } as Exam,
            { id: 2, title: 'Exam 2', startDate: dayjs().subtract(30, 'minutes') } as Exam,
            { id: 3, title: 'Exam 3', startDate: dayjs().subtract(20, 'minutes') } as Exam,
        ];

        const sortedExams = [...exams].sort((a, b) => component['sortExamsByStartDate'](a, b));

        expect(sortedExams[0].id).toBe(2);
        expect(sortedExams[1].id).toBe(3);
        expect(sortedExams[2].id).toBe(1);
    });

    it('should toggle sidebar', () => {
        component.isCollapsed.set(false);
        component.toggleSidebar();
        expect(component.isCollapsed()).toBe(true);

        component.toggleSidebar();
        expect(component.isCollapsed()).toBe(false);
    });
});
