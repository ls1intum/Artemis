import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { PlagiarismCaseInstructorDetailViewComponent } from 'app/plagiarism/manage/instructor-view/detail-view/plagiarism-case-instructor-detail-view.component';
import { PlagiarismCasesService } from 'app/plagiarism/shared/services/plagiarism-cases.service';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { PlagiarismCase, PlagiarismCaseExercise, PlagiarismCaseVerdictResponse } from 'app/plagiarism/shared/entities/PlagiarismCase';
import { provideHttpClient } from '@angular/common/http';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { ReplaySubject, of } from 'rxjs';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { PlagiarismVerdict } from 'app/plagiarism/shared/entities/PlagiarismVerdict';
import { CommunicationService } from 'app/communication/service/communication.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { Post } from 'app/communication/shared/entities/post.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { User } from 'app/account/user/user.model';
import { MockProvider } from 'ng-mocks';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';

describe('Plagiarism Cases Instructor View Component', () => {
    let component: PlagiarismCaseInstructorDetailViewComponent;
    let fixture: ComponentFixture<PlagiarismCaseInstructorDetailViewComponent>;
    let plagiarismCasesService: PlagiarismCasesService;
    let saveVerdictSpy: ReturnType<typeof vi.spyOn>;

    const route = { snapshot: { paramMap: convertToParamMap({ courseId: 1, plagiarismCaseId: 1 }) } } as any as ActivatedRoute;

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

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: route },
                SessionStorageService,
                { provide: AccountService, useClass: MockAccountService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: WebsocketService, useClass: MockWebsocketService },
                MockProvider(AlertService),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(PlagiarismCaseInstructorDetailViewComponent);
        component = fixture.componentInstance;
        plagiarismCasesService = TestBed.inject(PlagiarismCasesService);
        vi.spyOn(plagiarismCasesService, 'getPlagiarismCaseDetailForInstructor').mockReturnValue(of(plagiarismCase));
        saveVerdictSpy = vi.spyOn(plagiarismCasesService, 'saveVerdict');
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should set plagiarism case and exercises on initialization', async () => {
        const setCourseSpy = vi.spyOn(fixture.debugElement.injector.get(CommunicationService), 'setCourse');
        component.ngOnInit();
        await Promise.resolve();
        expect(component.courseId()).toBe(1);
        expect(component.plagiarismCaseId).toBe(1);
        expect(component.plagiarismCase()).toEqual(plagiarismCase);
        expect(component.currentAccount?.id).toBe(99);
        expect(setCourseSpy).toHaveBeenCalledWith(expect.objectContaining({ id: 1, title: exercise.courseTitle }));
    });

    it('should render the verdict forms as tabs and keep the typed warning when switching tabs', async () => {
        component.courseId.set(1);
        component.plagiarismCaseId = 1;
        component.plagiarismCase.set({ id: 1, exercise });
        component.posts.set([]);
        fixture.detectChanges();
        await fixture.whenStable();

        const element = fixture.nativeElement as HTMLElement;
        const tabs = Array.from(element.querySelectorAll<HTMLElement>('[role="tab"]'));
        expect(tabs.map((tab) => tab.getAttribute('data-testid'))).toEqual([
            'plagiarism-verdict-tab-plagiarism',
            'plagiarism-verdict-tab-point-deduction',
            'plagiarism-verdict-tab-warning',
        ]);
        expect(component.activeTab).toBe(1);

        tabs[2].click();
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(component.activeTab).toBe(3);
        const textarea = element.querySelector('textarea') as HTMLTextAreaElement;
        textarea.value = 'Please cite your sources';
        textarea.dispatchEvent(new Event('input'));

        tabs[0].click();
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(component.activeTab).toBe(1);
        expect(component.verdictMessage()).toBe('Please cite your sources');
        // the panels stay in the document, so a typed message survives a change of tab
        expect(element.querySelector('textarea')).not.toBeNull();
    });

    it('should throw when saving plagiarism case plagiarism verdict before student is notified', () => {
        component.courseId.set(1);
        component.plagiarismCaseId = 1;
        component.plagiarismCase.set({ id: 1 });
        expect(() => component.saveVerdict()).toThrow(Error);
        expect(() => component.savePointDeductionVerdict()).toThrow(Error);
        expect(() => component.saveWarningVerdict()).toThrow(Error);
        expect(() => component.saveNoPlagiarismVerdict()).toThrow(Error);
    });

    const verdictBy = { id: 8, login: 'instructor', name: 'Instructor' };
    const verdictDate = '2026-11-03T10:00:00Z';

    function verdictResponse(verdict: PlagiarismVerdict, fields: { verdictMessage?: string; verdictPointDeduction?: number } = {}): PlagiarismCaseVerdictResponse {
        return { verdict, verdictMessage: fields.verdictMessage, verdictPointDeduction: fields.verdictPointDeduction ?? 0, verdictBy, verdictDate };
    }

    it('should save plagiarism case plagiarism verdict', async () => {
        saveVerdictSpy.mockReturnValue(of(verdictResponse(PlagiarismVerdict.PLAGIARISM)));
        component.posts.set([{ id: 1, plagiarismCase: { id: 1 } }]);
        component.courseId.set(3);
        component.plagiarismCaseId = 5;
        component.plagiarismCase.set({ id: 1 });
        component.saveVerdict();
        // toStrictEqual also fails on a field sent as undefined that the verdict does not use.
        expect(saveVerdictSpy.mock.calls).toStrictEqual([[3, 5, { verdict: PlagiarismVerdict.PLAGIARISM }]]);
        await Promise.resolve();
        expect(component.plagiarismCase()).toEqual({ id: 1, verdict: PlagiarismVerdict.PLAGIARISM, verdictBy, verdictDate });
    });

    it('should save plagiarism case warning verdict', async () => {
        saveVerdictSpy.mockReturnValue(of(verdictResponse(PlagiarismVerdict.WARNING, { verdictMessage: 'message' })));
        component.posts.set([{ id: 1, plagiarismCase: { id: 1 } }]);
        component.courseId.set(3);
        component.plagiarismCaseId = 5;
        component.plagiarismCase.set({ id: 1 });
        component.verdictMessage.set('message');
        component.saveWarningVerdict();
        expect(saveVerdictSpy.mock.calls).toStrictEqual([[3, 5, { verdict: PlagiarismVerdict.WARNING, verdictMessage: 'message' }]]);
        await Promise.resolve();
        expect(component.plagiarismCase()).toEqual({ id: 1, verdict: PlagiarismVerdict.WARNING, verdictMessage: 'message', verdictBy, verdictDate });
    });

    it('should save plagiarism case point deduction verdict', async () => {
        saveVerdictSpy.mockReturnValue(of(verdictResponse(PlagiarismVerdict.POINT_DEDUCTION, { verdictPointDeduction: 80 })));
        component.posts.set([{ id: 1, plagiarismCase: { id: 1 } }]);
        component.courseId.set(3);
        component.plagiarismCaseId = 5;
        component.plagiarismCase.set({ id: 1 });
        component.verdictPointDeduction.set(80);
        component.savePointDeductionVerdict();
        expect(saveVerdictSpy.mock.calls).toStrictEqual([[3, 5, { verdict: PlagiarismVerdict.POINT_DEDUCTION, verdictPointDeduction: 80 }]]);
        await Promise.resolve();
        expect(component.plagiarismCase()).toEqual({ id: 1, verdict: PlagiarismVerdict.POINT_DEDUCTION, verdictPointDeduction: 80, verdictBy, verdictDate });
    });

    it('should save plagiarism case no plagiarism verdict', async () => {
        saveVerdictSpy.mockReturnValue(of(verdictResponse(PlagiarismVerdict.NO_PLAGIARISM)));
        component.posts.set([{ id: 1, plagiarismCase: { id: 1 } }]);
        component.courseId.set(3);
        component.plagiarismCaseId = 5;
        component.plagiarismCase.set({ id: 1 });
        component.saveNoPlagiarismVerdict();
        expect(saveVerdictSpy.mock.calls).toStrictEqual([[3, 5, { verdict: PlagiarismVerdict.NO_PLAGIARISM }]]);
        await Promise.resolve();
        expect(component.plagiarismCase()).toEqual({ id: 1, verdict: PlagiarismVerdict.NO_PLAGIARISM, verdictBy, verdictDate });
    });

    it('should create student notification for course exercise', () => {
        const translateService = TestBed.inject(TranslateService);
        const translateServiceSpy = vi.spyOn(translateService, 'instant');

        component.plagiarismCase.set(plagiarismCase);
        component.currentAccount = { id: 99, name: 'user' } as User;
        component.createEmptyPost();
        expect(component.createdPost().plagiarismCase).toEqual({ id: 1 });
        expect(component.createdPost().title).toBe('artemisApp.plagiarism.plagiarismCases.notification.title');
        expect(component.createdPost().content).toBe('artemisApp.plagiarism.plagiarismCases.notification.body');

        expect(translateServiceSpy).toHaveBeenCalledTimes(3);
        expect(translateServiceSpy).toHaveBeenCalledWith(
            'artemisApp.plagiarism.plagiarismCases.notification.body',
            expect.objectContaining({
                student: plagiarismCase.student!.name,
                instructor: 'user',
                exercise: plagiarismCase.exercise!.title,
                inCourseOrExam: 'artemisApp.plagiarism.plagiarismCases.notification.inCourse',
                courseOrExam: exercise.courseTitle,
            }),
        );
    });

    it('should create student notification for exam exercise', () => {
        const translateService = TestBed.inject(TranslateService);
        const translateServiceSpy = vi.spyOn(translateService, 'instant');

        const examTitle = 'Exam Title';
        const examExercise = {
            id: 1,
            title: 'Test Exercise',
            type: ExerciseType.TEXT,
            courseId: 2,
            courseTitle: 'Test Course',
            examId: 3,
            examTitle,
        } as PlagiarismCaseExercise;
        const examPlagiarismCase = {
            id: 1,
            exercise: examExercise,
            verdict: PlagiarismVerdict.PLAGIARISM,
            post: { id: 1 },
            student: { name: 'Test User' },
        } as PlagiarismCase;
        component.plagiarismCase.set(examPlagiarismCase);
        component.currentAccount = { id: 99, name: 'user' } as User;
        component.createEmptyPost();
        expect(component.createdPost().plagiarismCase).toEqual({ id: 1 });
        expect(component.createdPost().title).toBe('artemisApp.plagiarism.plagiarismCases.notification.title');
        expect(component.createdPost().content).toBe('artemisApp.plagiarism.plagiarismCases.notification.body');

        expect(translateServiceSpy).toHaveBeenCalledTimes(3);
        expect(translateServiceSpy).toHaveBeenCalledWith(
            'artemisApp.plagiarism.plagiarismCases.notification.body',
            expect.objectContaining({
                student: examPlagiarismCase.student!.name,
                instructor: 'user',
                exercise: examPlagiarismCase.exercise!.title,
                inCourseOrExam: 'artemisApp.plagiarism.plagiarismCases.notification.inExam',
                courseOrExam: examTitle,
            }),
        );
    });

    it('should create student notification with empty names and titles', () => {
        const translateService = TestBed.inject(TranslateService);
        const translateServiceSpy = vi.spyOn(translateService, 'instant');

        component.plagiarismCase.set({
            id: 1,
            verdict: PlagiarismVerdict.PLAGIARISM,
            post: { id: 1 },
            student: undefined,
            exercise: undefined,
        } as PlagiarismCase);
        component.currentAccount = { id: 99, name: 'user' } as User;

        component.createEmptyPost();
        expect(component.createdPost().plagiarismCase).toEqual({ id: 1 });
        expect(component.createdPost().title).toBe('artemisApp.plagiarism.plagiarismCases.notification.title');
        expect(component.createdPost().content).toBe('artemisApp.plagiarism.plagiarismCases.notification.body');

        expect(translateServiceSpy).toHaveBeenCalledTimes(3);
        expect(translateServiceSpy).toHaveBeenCalledWith(
            'artemisApp.plagiarism.plagiarismCases.notification.body',
            expect.objectContaining({
                student: '',
                instructor: 'user',
                exercise: '',
                courseOrExam: '',
            }),
        );
    });

    it('should notify student', () => {
        const successSpy = vi.spyOn(TestBed.inject(AlertService), 'success');

        component.courseId.set(1);
        const newPost = { id: 3, plagiarismCase: { id: 1 } } as Post;
        component.onStudentNotified(newPost);

        expect(component.posts()).toHaveLength(1);
        expect(component.posts()![0].id).toBe(newPost.id);

        expect(successSpy).toHaveBeenCalledOnce();
        expect(successSpy).toHaveBeenCalledWith('artemisApp.plagiarism.plagiarismCases.studentNotified');
    });

    it('should not display post unrelated to the current plagiarism case', async () => {
        const communicationPostsSpy = vi.spyOn(fixture.debugElement.injector.get(CommunicationService), 'posts', 'get');
        const postsSubject = new ReplaySubject<Post[]>(1);
        communicationPostsSpy.mockReturnValue(postsSubject.asObservable());

        postsSubject.next([]);

        component.ngOnInit();
        await Promise.resolve();

        expect(component.posts()).toHaveLength(0);

        const relevantPost = { id: 1, plagiarismCase: { id: component.plagiarismCaseId } };
        postsSubject.next([relevantPost]);
        await Promise.resolve();

        expect(component.posts()).toHaveLength(1);
        expect(component.posts()![0].id).toBe(relevantPost.id);

        const irrelevantPost = { id: 2 };
        postsSubject.next([irrelevantPost]);
        await Promise.resolve();

        expect(component.posts()).toHaveLength(1);
        expect(component.posts()![0].id).toBe(relevantPost.id);
    });

    it('should delete post successfully', async () => {
        const communicationPostsSpy = vi.spyOn(fixture.debugElement.injector.get(CommunicationService), 'posts', 'get');
        const postsSubject = new ReplaySubject<Post[]>(1);
        communicationPostsSpy.mockReturnValue(postsSubject.asObservable());

        postsSubject.next([]);

        component.ngOnInit();
        await Promise.resolve();

        expect(component.posts()).toHaveLength(0);

        const relevantPost = { id: 1, plagiarismCase: { id: component.plagiarismCaseId } };
        postsSubject.next([relevantPost]);
        await Promise.resolve();

        expect(component.posts()).toHaveLength(1);
        expect(component.posts()![0].id).toBe(relevantPost.id);

        postsSubject.next([]);
        expect(component.posts()).toHaveLength(0);
    });
});
