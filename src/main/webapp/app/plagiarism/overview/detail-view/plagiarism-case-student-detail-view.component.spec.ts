import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { PlagiarismCaseStudentDetailViewComponent } from 'app/plagiarism/overview/detail-view/plagiarism-case-student-detail-view.component';
import { PlagiarismCasesService } from 'app/plagiarism/shared/services/plagiarism-cases.service';
import { ActivatedRoute, Params } from '@angular/router';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { PlagiarismCase, PlagiarismCaseExercise } from 'app/plagiarism/shared/entities/PlagiarismCase';
import { PlagiarismVerdict } from 'app/plagiarism/shared/entities/PlagiarismVerdict';
import dayjs from 'dayjs/esm';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { CourseConversationsService } from 'app/communication/service/course-conversations.service';
import { MockCourseConversationsService } from 'test/helpers/mocks/service/mock-course-conversations.service';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { CommunicationService } from 'app/communication/service/communication.service';
import { PageType } from 'app/communication/communication.util';
import { Post } from 'app/communication/shared/entities/post.model';

describe('Plagiarism Cases Student View Component', () => {
    let component: PlagiarismCaseStudentDetailViewComponent;
    let fixture: ComponentFixture<PlagiarismCaseStudentDetailViewComponent>;
    let plagiarismCasesService: PlagiarismCasesService;
    let plagiarismCasesServiceSpy: ReturnType<typeof vi.spyOn>;

    const ancestorRouteParamsSubject = new BehaviorSubject<Params>({ courseId: 1 });
    const routeParamsSubject = new BehaviorSubject<Params>({ plagiarismCaseId: 1 });

    const parentRoute = {
        params: ancestorRouteParamsSubject.asObservable(),
    } as any as ActivatedRoute;
    const route = { parent: parentRoute, params: routeParamsSubject.asObservable() } as any as ActivatedRoute;

    const exercise = {
        id: 1,
        title: 'Test Exercise',
        type: ExerciseType.TEXT,
        courseId: 2,
        courseTitle: 'Test Course',
    } as PlagiarismCaseExercise;

    const plagiarismCase = {
        id: 1,
        exercise,
        verdict: PlagiarismVerdict.PLAGIARISM,
        post: { id: 1 },
        student: { name: 'Test User' },
    } as PlagiarismCase;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: route },
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: CourseConversationsService, useClass: MockCourseConversationsService },
                { provide: WebsocketService, useClass: MockWebsocketService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(PlagiarismCaseStudentDetailViewComponent);
        component = fixture.componentInstance;
        plagiarismCasesService = TestBed.inject(PlagiarismCasesService);
        plagiarismCasesServiceSpy = vi.spyOn(plagiarismCasesService, 'getPlagiarismCaseDetailForStudent');
        plagiarismCasesServiceSpy.mockImplementation((courseId: number, plagiarismCaseId: number) =>
            of<PlagiarismCase>({
                ...plagiarismCase,
                id: plagiarismCaseId,
            }),
        );
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should set plagiarism case on initialization', async () => {
        const setCourseSpy = vi.spyOn(fixture.debugElement.injector.get(CommunicationService), 'setCourse');
        component.ngOnInit();
        await Promise.resolve();
        expect(component.courseId).toBe(1);
        expect(component.plagiarismCaseId).toBe(1);
        await Promise.resolve();
        expect(component.plagiarismCase()).toEqual(plagiarismCase);
        expect(setCourseSpy).toHaveBeenCalledWith(expect.objectContaining({ id: 1, title: exercise.courseTitle }));
    });

    it('should set isAfterDueDate', async () => {
        const now = dayjs();
        exercise.dueDate = now.add(1, 'day').toISOString();
        component.ngOnInit();
        await Promise.resolve();
        expect(component.isAfterDueDate()).toBe(false);
    });

    it('should unset isAfterDueDate', async () => {
        const now = dayjs();
        exercise.dueDate = now.subtract(1, 'day').toISOString();
        component.ngOnInit();
        await Promise.resolve();
        expect(component.isAfterDueDate()).toBe(true);
    });

    it('should load plagiarism case on route update', async () => {
        component.ngOnInit();
        await Promise.resolve();

        // Test courseId change
        ancestorRouteParamsSubject.next({ courseId: 2 });
        await Promise.resolve();

        expect(component.courseId).toBe(2);
        expect(component.plagiarismCaseId).toBe(1);
        await Promise.resolve();
        expect(component.plagiarismCase()?.id).toBe(1);

        expect(plagiarismCasesServiceSpy).toHaveBeenCalledOnce();

        // Test plagiarismCaseId update with the same id
        routeParamsSubject.next({ plagiarismCaseId: 1 });
        await Promise.resolve();

        // plagiarismCaseId does not change so it should not update.
        expect(plagiarismCasesServiceSpy).toHaveBeenCalledOnce();

        // Test plagiarismCaseId change
        routeParamsSubject.next({ plagiarismCaseId: 2 });
        await Promise.resolve();

        expect(component.courseId).toBe(2);
        expect(component.plagiarismCaseId).toBe(2);
        await Promise.resolve();
        expect(component.plagiarismCase()?.id).toBe(2);

        expect(plagiarismCasesServiceSpy).toHaveBeenCalledTimes(2);

        // Test both courseId and plagiarismCaseId change
        ancestorRouteParamsSubject.next({ courseId: 3 });
        routeParamsSubject.next({ plagiarismCaseId: 4 });
        await Promise.resolve();

        expect(component.courseId).toBe(3);
        expect(component.plagiarismCaseId).toBe(4);
        await Promise.resolve();
        expect(component.plagiarismCase()?.id).toBe(4);

        expect(plagiarismCasesServiceSpy).toHaveBeenCalledTimes(3);
    });

    describe('links, posts and clean-up', () => {
        let communicationService: CommunicationService;
        let postsSubject: Subject<Post[]>;

        const respondWith = (caseExercise: PlagiarismCaseExercise) =>
            plagiarismCasesServiceSpy.mockImplementation((courseId: number, plagiarismCaseId: number) => of<PlagiarismCase>({ id: plagiarismCaseId, exercise: caseExercise }));

        beforeEach(() => {
            ancestorRouteParamsSubject.next({ courseId: 1 });
            routeParamsSubject.next({ plagiarismCaseId: 1 });
            communicationService = fixture.debugElement.injector.get(CommunicationService);
            vi.spyOn(communicationService, 'getFilteredPosts').mockImplementation(() => {});
            postsSubject = new Subject<Post[]>();
            vi.spyOn(communicationService, 'posts', 'get').mockReturnValue(postsSubject.asObservable());
        });

        it('should start without posts, link or passed due date before the case is loaded', () => {
            expect(component.posts()).toEqual([]);
            expect(component.affectedExerciseRouterLink()).toEqual([]);
            expect(component.isAfterDueDate()).toBe(false);
        });

        it('should link to the affected course exercise and load the posts of the case', () => {
            const setPageTypeSpy = vi.spyOn(communicationService, 'setPageType');
            respondWith({ id: 7, type: ExerciseType.TEXT, courseTitle: 'Course' } as PlagiarismCaseExercise);

            component.ngOnInit();

            expect(plagiarismCasesServiceSpy).toHaveBeenCalledWith(1, 1);
            expect(component.affectedExerciseRouterLink()).toEqual(['/courses', 1, 'exercises', 7]);
            expect(setPageTypeSpy).toHaveBeenCalledWith(PageType.PLAGIARISM_CASE_STUDENT);
            expect(communicationService.getFilteredPosts).toHaveBeenCalledWith({ plagiarismCaseId: 1 });
        });

        it('should link to the exam result for an exam exercise', () => {
            respondWith({ id: 7, type: ExerciseType.TEXT, examId: 5 } as PlagiarismCaseExercise);

            component.ngOnInit();

            expect(component.affectedExerciseRouterLink()).toEqual(['/courses', 1, 'exams', 5]);
        });

        it('should show the posts of the communication service', () => {
            respondWith({ id: 7, type: ExerciseType.TEXT } as PlagiarismCaseExercise);
            const posts = [{ id: 3, content: 'Please explain', plagiarismCase: { id: 1 } }] as Post[];
            component.ngOnInit();

            postsSubject.next(posts);

            expect(component.posts()).toEqual(posts);
        });

        it('should ignore route and post changes after it has been destroyed', () => {
            respondWith({ id: 7, type: ExerciseType.TEXT } as PlagiarismCaseExercise);
            component.ngOnInit();

            component.ngOnDestroy();
            routeParamsSubject.next({ plagiarismCaseId: 2 });
            postsSubject.next([{ id: 3, plagiarismCase: { id: 2 } }] as Post[]);

            expect(plagiarismCasesServiceSpy).toHaveBeenCalledOnce();
            expect(component.posts()).toEqual([]);
        });
    });

    it('should show that an unavailable case cannot be shown and load the next case', () => {
        routeParamsSubject.next({ plagiarismCaseId: 5 });
        plagiarismCasesServiceSpy.mockImplementation((courseId: number, plagiarismCaseId: number) =>
            plagiarismCaseId === 6 ? throwError(() => new HttpErrorResponse({ status: 404 })) : of({ ...plagiarismCase, id: plagiarismCaseId }),
        );
        fixture.detectChanges();
        expect(component.plagiarismCase()?.id).toBe(5);

        routeParamsSubject.next({ plagiarismCaseId: 6 });
        expect(component.plagiarismCase()).toBeUndefined();
        expect(component.unavailable()).toBe(true);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="plagiarism-case-unavailable"]')).not.toBeNull();

        routeParamsSubject.next({ plagiarismCaseId: 7 });
        expect(component.unavailable()).toBe(false);
        expect(component.plagiarismCase()?.id).toBe(7);
    });

    it('should ignore the answer for a case the route left', () => {
        routeParamsSubject.next({ plagiarismCaseId: 8 });
        const slowAnswer = new Subject<PlagiarismCase>();
        plagiarismCasesServiceSpy.mockImplementation((courseId: number, plagiarismCaseId: number) =>
            plagiarismCaseId === 8 ? slowAnswer.asObservable() : of({ ...plagiarismCase, id: plagiarismCaseId }),
        );
        component.ngOnInit();

        routeParamsSubject.next({ plagiarismCaseId: 9 });
        slowAnswer.next({ ...plagiarismCase, id: 8 });

        expect(component.plagiarismCase()?.id).toBe(9);
    });

    it('should leave other failures to the alert service', () => {
        routeParamsSubject.next({ plagiarismCaseId: 10 });
        plagiarismCasesServiceSpy.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
        component.ngOnInit();

        expect(component.plagiarismCase()).toBeUndefined();
        expect(component.unavailable()).toBe(false);
    });

    it('should show only the posts of the current case', () => {
        routeParamsSubject.next({ plagiarismCaseId: 1 });
        const postsSubject = new Subject<Post[]>();
        vi.spyOn(fixture.debugElement.injector.get(CommunicationService), 'posts', 'get').mockReturnValue(postsSubject.asObservable());
        component.ngOnInit();

        postsSubject.next([
            { id: 1, plagiarismCase: { id: 2 } },
            { id: 2, plagiarismCase: { id: 1 } },
        ]);

        expect(component.posts().map((post) => post.id)).toEqual([2]);
    });
});
