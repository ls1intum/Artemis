import { BreakpointObserver } from '@angular/cdk/layout';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { ActivatedRoute, Event, NavigationEnd, Router, RouterOutlet, convertToParamMap } from '@angular/router';
import { Course } from 'app/course/shared/entities/course.model';
import { ExamManagementComponent } from 'app/exam/manage/exam-management/exam-management.component';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExamManagementService } from 'app/exam/manage/services/exam-management.service';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { EventManager, EventWithContent } from 'app/foundation/service/event-manager.service';
import { EXAM_DELETED_EVENT, ExamDeletedEventContent } from 'app/exam/shared/entities/exam-deleted-event.model';
import { HasAnyAuthorityDirective } from 'app/foundation/auth/has-any-authority.directive';
import { ExamManagementNavigationSidebarComponent } from 'app/exam/manage/exam-management/exam-management-navigation-sidebar/exam-management-navigation-sidebar.component';
import { MockComponent, MockDirective, MockPipe } from 'ng-mocks';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { MockRouterLinkDirective } from 'test/helpers/mocks/directive/mock-router-link.directive';
import { DurationPipe } from 'app/foundation/pipes/artemis-duration.pipe';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AlertService } from 'app/foundation/service/alert.service';

describe('Exam Management Component', () => {
    const course = { id: 456 } as Course;
    const exam = new Exam();
    exam.course = course;
    exam.id = 123;

    let comp: ExamManagementComponent;
    let fixture: ComponentFixture<ExamManagementComponent>;
    let service: ExamManagementService;
    let courseManagementService: CourseManagementService;
    let eventManager: EventManager;
    let alertService: AlertService;
    let routerEventsSubject: Subject<Event>;
    let narrow: BehaviorSubject<{ matches: boolean }>;

    let mockRoute: any;
    let mockRouter: any;

    beforeEach(async () => {
        routerEventsSubject = new Subject<Event>();
        narrow = new BehaviorSubject<{ matches: boolean }>({ matches: false });
        mockRouter = {
            events: routerEventsSubject.asObservable(),
            url: '/course-management/456/exams',
            navigate: vi.fn(),
        };
        mockRoute = {
            snapshot: {
                paramMap: convertToParamMap({ courseId: course.id }),
                firstChild: undefined,
            },
        };

        await TestBed.configureTestingModule({
            imports: [
                ExamManagementComponent,
                MockDirective(HasAnyAuthorityDirective),
                MockPipe(ArtemisTranslatePipe),
                MockPipe(ArtemisDatePipe),
                MockRouterLinkDirective,
                MockPipe(DurationPipe),
            ],
            providers: [
                SessionStorageService,
                LocalStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: Router, useValue: mockRouter },
                { provide: ActivatedRoute, useValue: mockRoute },
                { provide: BreakpointObserver, useValue: { observe: () => narrow.asObservable() } },
                EventManager,
                AlertService,
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideComponent(ExamManagementComponent, {
                remove: { imports: [ExamManagementNavigationSidebarComponent, RouterOutlet] },
                add: { imports: [MockComponent(ExamManagementNavigationSidebarComponent), MockDirective(RouterOutlet)] },
            })
            .compileComponents();

        fixture = TestBed.createComponent(ExamManagementComponent);
        comp = fixture.componentInstance;
        service = TestBed.inject(ExamManagementService);
        courseManagementService = TestBed.inject(CourseManagementService);
        eventManager = TestBed.inject(EventManager);
        alertService = TestBed.inject(AlertService);
    });

    afterEach(() => {
        // completely restore all fakes created through the sandbox
        vi.restoreAllMocks();
    });

    it('should call find of courseManagementService to get course on init', () => {
        // GIVEN
        const responseFakeCourse = { body: course as Course } as HttpResponse<Course>;
        vi.spyOn(courseManagementService, 'findForManagement').mockReturnValue(of(responseFakeCourse));

        // WHEN
        comp.ngOnInit();

        // THEN
        expect(courseManagementService.findForManagement).toHaveBeenCalledOnce();
        expect(comp.course()).toEqual(course);
    });

    it('should handle error when courseManagementService.findForManagement fails', () => {
        const errorResponse = new HttpErrorResponse({ status: 404, statusText: 'Not Found' });
        vi.spyOn(courseManagementService, 'findForManagement').mockReturnValue(throwError(() => errorResponse));
        const alertSpy = vi.spyOn(alertService, 'error');

        comp.ngOnInit();

        expect(alertSpy).toHaveBeenCalled();
    });

    it('should call loadAllExamsForCourse on init', () => {
        // GIVEN
        const responseFakeCourse = { body: course as Course } as HttpResponse<Course>;
        vi.spyOn(courseManagementService, 'findForManagement').mockReturnValue(of(responseFakeCourse));
        const responseFakeExams = { body: [exam] } as HttpResponse<Exam[]>;
        vi.spyOn(service, 'findAllExamsForCourse').mockReturnValue(of(responseFakeExams));

        // WHEN
        comp.ngOnInit();

        // THEN
        expect(service.findAllExamsForCourse).toHaveBeenCalledOnce();
        expect(comp.exams()).toEqual([exam]);
    });

    it('should handle error when findAllExamsForCourse fails', () => {
        comp.course.set(course);
        const errorResponse = new HttpErrorResponse({ status: 404, statusText: 'Not Found' });
        vi.spyOn(service, 'findAllExamsForCourse').mockReturnValue(throwError(() => errorResponse));
        const alertSpy = vi.spyOn(alertService, 'error');

        comp.loadAllExamsForCourse();

        expect(alertSpy).toHaveBeenCalled();
    });

    it('should call findAllExamsForCourse on examListModification event being fired after registering for exam changes', () => {
        // GIVEN
        comp.course.set(course);
        const responseFakeExams = { body: [exam] } as HttpResponse<Exam[]>;
        vi.spyOn(service, 'findAllExamsForCourse').mockReturnValue(of(responseFakeExams));

        // WHEN
        comp.registerChangeInExams();
        eventManager.broadcast({ name: 'examListModification', content: 'dummy' });

        // THEN
        expect(service.findAllExamsForCourse).toHaveBeenCalledOnce();
        expect(comp.exams()).toEqual([exam]);
    });

    it('should drop a deleted exam from the shared list at once, without waiting for the list to be read again', () => {
        // GIVEN: the overview that a deletion navigates to renders this list, so a deleted exam in it would be asked for its statistics
        const other = new Exam();
        other.id = 124;
        comp.course.set(course);
        comp.exams.set([exam, other]);
        const findAllSpy = vi.spyOn(service, 'findAllExamsForCourse');
        comp.registerChangeInExams();

        // WHEN
        eventManager.broadcast(new EventWithContent<ExamDeletedEventContent>(EXAM_DELETED_EVENT, { examId: exam.id! }));

        // THEN
        expect(comp.exams()).toEqual([other]);
        expect(findAllSpy).not.toHaveBeenCalled();
    });

    it('should clear the current exam when the exam in view is deleted', () => {
        comp.course.set(course);
        comp.exams.set([exam]);
        comp.currentExam.set(exam);
        comp.registerChangeInExams();
        mockRoute.snapshot = { paramMap: convertToParamMap({ examId: exam.id }), firstChild: undefined };

        eventManager.broadcast(new EventWithContent<ExamDeletedEventContent>(EXAM_DELETED_EVENT, { examId: exam.id! }));

        expect(comp.exams()).toEqual([]);
        expect(comp.currentExam()).toBeUndefined();
    });

    it('should ignore an event of a deleted exam without an exam id, and stop listening once destroyed', () => {
        comp.course.set(course);
        comp.exams.set([exam]);
        comp.registerChangeInExams();

        eventManager.broadcast(new EventWithContent<unknown>(EXAM_DELETED_EVENT, undefined));
        eventManager.broadcast(EXAM_DELETED_EVENT);
        expect(comp.exams()).toEqual([exam]);

        comp.ngOnDestroy();
        eventManager.broadcast(new EventWithContent<ExamDeletedEventContent>(EXAM_DELETED_EVENT, { examId: exam.id! }));
        expect(comp.exams()).toEqual([exam]);
    });

    it('should toggle sidebar collapsed state', () => {
        expect(comp.isCollapsed()).toBe(false);
        comp.toggleSidebar();
        expect(comp.isCollapsed()).toBe(true);
        comp.toggleSidebar();
        expect(comp.isCollapsed()).toBe(false);
    });

    describe('on a phone', () => {
        const sidebar = () => fixture.nativeElement.querySelector('.exam-management-sidebar') as HTMLElement;
        const content = () => fixture.nativeElement.querySelector('.exam-management-content') as HTMLElement;
        const reopen = () => fixture.nativeElement.querySelector('[data-testid="course-sidebar-toggle"]') as HTMLButtonElement | null;
        const isSidebarShown = () => {
            fixture.detectChanges();
            const isShown = !sidebar().classList.contains('sidebar-collapsed');
            expect(sidebar().inert).toBe(!isShown);
            return isShown;
        };
        const isContentShown = () => content().style.display !== 'none';

        beforeEach(() => {
            vi.spyOn(courseManagementService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: course })));
            vi.spyOn(service, 'findAllExamsForCourse').mockReturnValue(of(new HttpResponse({ body: [exam] })));
        });

        it('shows the page or the sidebar, and the page first', () => {
            narrow.next({ matches: true });
            expect(isSidebarShown()).toBe(false);
            expect(isContentShown()).toBe(true);

            reopen()!.click();
            expect(isSidebarShown()).toBe(true);
            expect(isContentShown()).toBe(false);

            comp.toggleSidebar();
            expect(isSidebarShown()).toBe(false);
            expect(isContentShown()).toBe(true);
        });

        it('shows the page that is chosen in the sidebar', () => {
            narrow.next({ matches: true });
            fixture.detectChanges();
            comp.toggleSidebar();
            expect(isSidebarShown()).toBe(true);

            routerEventsSubject.next(new NavigationEnd(1, '/course-management/456/exams/123', '/course-management/456/exams/123'));
            expect(isSidebarShown()).toBe(false);
            expect(isContentShown()).toBe(true);
        });

        it.each([false, true])('leaves the sidebar of a wide page as it was (collapsed: %s)', (collapsed) => {
            if (collapsed) {
                comp.toggleSidebar();
            }
            expect(isSidebarShown()).toBe(!collapsed);

            narrow.next({ matches: true });
            expect(isSidebarShown()).toBe(false);
            comp.toggleSidebar();
            expect(isSidebarShown()).toBe(true);

            narrow.next({ matches: false });
            expect(isSidebarShown()).toBe(!collapsed);
            expect(isContentShown()).toBe(true);
            routerEventsSubject.next(new NavigationEnd(1, '/course-management/456/exams/123', '/course-management/456/exams/123'));
            expect(isSidebarShown()).toBe(!collapsed);
        });
    });

    describe('beside a form with sections', () => {
        const sidebar = () => fixture.nativeElement.querySelector('.exam-management-sidebar') as HTMLElement;
        const isListShown = () => {
            fixture.detectChanges();
            const isShown = !sidebar().classList.contains('sidebar-collapsed');
            expect(sidebar().inert).toBe(!isShown);
            return isShown;
        };
        const navigate = (hasFormSections: boolean) => {
            mockRoute.snapshot.firstChild = { firstChild: undefined, paramMap: convertToParamMap({ examId: exam.id }), data: { hasFormSections } };
            routerEventsSubject.next(new NavigationEnd(1, '/course-management/456/exams/123', '/course-management/456/exams/123'));
        };

        beforeEach(() => {
            vi.spyOn(courseManagementService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: course })));
            vi.spyOn(service, 'findAllExamsForCourse').mockReturnValue(of(new HttpResponse({ body: [exam] })));
        });

        it('closes the list of exams, also when the form is the first page', () => {
            mockRoute.snapshot.firstChild = { firstChild: undefined, paramMap: convertToParamMap({}), data: { hasFormSections: true } };

            expect(isListShown()).toBe(false);
        });

        it('opens the list on request and closes it again for the next form', () => {
            navigate(true);
            fixture.detectChanges();
            (fixture.nativeElement.querySelector('[data-testid="course-sidebar-toggle"]') as HTMLButtonElement).click();
            expect(isListShown()).toBe(true);
            // Unlike on a phone, the form stays beside it.
            expect((fixture.nativeElement.querySelector('.exam-management-content') as HTMLElement).style.display).toBe('');

            navigate(true);
            expect(isListShown()).toBe(false);
        });

        it.each([false, true])('leaves the list of the other pages as it was (closed: %s)', (closed) => {
            if (closed) {
                comp.toggleSidebar();
            }
            expect(isListShown()).toBe(!closed);

            navigate(true);
            expect(isListShown()).toBe(false);
            comp.toggleSidebar();
            expect(isListShown()).toBe(true);

            navigate(false);
            expect(isListShown()).toBe(!closed);
        });
    });

    it('should update currentExam when route has child with examId', () => {
        comp.exams.set([exam]);
        mockRoute.snapshot.firstChild = {
            firstChild: undefined,
            paramMap: convertToParamMap({ examId: exam.id }),
        };

        const responseFakeCourse = { body: course as Course } as HttpResponse<Course>;
        vi.spyOn(courseManagementService, 'findForManagement').mockReturnValue(of(responseFakeCourse));
        vi.spyOn(service, 'findAllExamsForCourse').mockReturnValue(of({ body: [exam] } as HttpResponse<Exam[]>));

        comp.ngOnInit();

        expect(comp.currentExam()).toEqual(exam);
    });

    it('should not set currentExam on direct exam import route', () => {
        comp.exams.set([exam]);
        mockRoute.snapshot.firstChild = {
            firstChild: undefined,
            paramMap: convertToParamMap({ examId: exam.id }),
            routeConfig: { path: 'import/:examId' },
        };

        const responseFakeCourse = { body: course as Course } as HttpResponse<Course>;
        vi.spyOn(courseManagementService, 'findForManagement').mockReturnValue(of(responseFakeCourse));
        vi.spyOn(service, 'findAllExamsForCourse').mockReturnValue(of({ body: [exam] } as HttpResponse<Exam[]>));

        comp.ngOnInit();

        expect(comp.currentExam()).toBeUndefined();
    });

    it('should set currentExam on exercise import route within an exam', () => {
        comp.exams.set([exam]);
        mockRoute.snapshot.firstChild = {
            firstChild: undefined,
            paramMap: convertToParamMap({ examId: exam.id, exerciseGroupId: 789, exerciseId: 101 }),
            routeConfig: { path: ':examId/exercise-groups/:exerciseGroupId/modeling-exercises/import/:exerciseId' },
        };

        const responseFakeCourse = { body: course as Course } as HttpResponse<Course>;
        vi.spyOn(courseManagementService, 'findForManagement').mockReturnValue(of(responseFakeCourse));
        vi.spyOn(service, 'findAllExamsForCourse').mockReturnValue(of({ body: [exam] } as HttpResponse<Exam[]>));

        comp.ngOnInit();

        expect(comp.currentExam()).toEqual(exam);
    });

    it('should update currentExam on NavigationEnd event', () => {
        comp.exams.set([exam]);
        mockRoute.snapshot.firstChild = {
            firstChild: undefined,
            paramMap: convertToParamMap({ examId: exam.id }),
        };

        const responseFakeCourse = { body: course as Course } as HttpResponse<Course>;
        vi.spyOn(courseManagementService, 'findForManagement').mockReturnValue(of(responseFakeCourse));
        vi.spyOn(service, 'findAllExamsForCourse').mockReturnValue(of({ body: [exam] } as HttpResponse<Exam[]>));

        comp.ngOnInit();
        expect(comp.currentExam()).toEqual(exam);

        // Simulate navigating to page without examId
        mockRoute.snapshot.firstChild = undefined;
        routerEventsSubject.next(new NavigationEnd(1, '/course-management/456/exams', '/course-management/456/exams'));

        expect(comp.currentExam()).toBeUndefined();
    });
});
