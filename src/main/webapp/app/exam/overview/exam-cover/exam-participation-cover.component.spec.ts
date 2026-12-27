import { EventEmitter } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormsModule } from '@angular/forms';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateService } from '@ngx-translate/core';
import { AccountService } from 'app/core/auth/account.service';
import { User } from 'app/account/user/user.model';
import { Course } from 'app/course/shared/entities/course.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { ExamParticipationCoverComponent } from 'app/exam/overview/exam-cover/exam-participation-cover.component';
import { ExamParticipationService } from 'app/exam/overview/services/exam-participation.service';
import { ExamGeneralInformationComponent } from 'app/exam/overview/general-information/exam-general-information.component';
import { ExamTimerComponent } from 'app/exam/overview/timer/exam-timer.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';
import dayjs from 'dayjs/esm';
import { MockComponent, MockDirective, MockPipe } from 'ng-mocks';
import { of } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { UI_RELOAD_TIME } from 'app/foundation/constants/exercise-exam-constants';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { MockCourseManagementService } from 'test/helpers/mocks/service/mock-course-management.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockExamParticipationService } from 'test/helpers/mocks/service/mock-exam-participation.service';
import { MockArtemisServerDateService } from 'test/helpers/mocks/service/mock-server-date.service';
import { ExamLiveEventsButtonComponent } from 'app/exam/overview/events/button/exam-live-events-button.component';
import { ExamStartInformationComponent } from 'app/exam/overview/exam-start-information/exam-start-information.component';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ExamMode } from 'app/exam/shared/entities/exam-mode.model';
import { EXAM_START_WAIT_TIME_MINUTES } from 'app/app.constants';

describe('ExamParticipationCoverComponent', () => {
    const course = { id: 456 } as Course;
    let exam: Exam;
    let studentExam: StudentExam;

    let component: ExamParticipationCoverComponent;
    let fixture: ComponentFixture<ExamParticipationCoverComponent>;
    let examParticipationService: ExamParticipationService;
    let accountService: AccountService;
    let artemisServerDateService: ArtemisServerDateService;

    /**
     * Helper that mutates the input objects (no setInput re-call), then forces
     * a re-render to flush effects.
     */
    function flushInputs() {
        fixture.detectChanges();
    }

    beforeEach(async () => {
        exam = new Exam();
        exam.course = course;
        exam.id = 123;
        exam.examMode = ExamMode.REAL;
        studentExam = new StudentExam();
        studentExam.testRun = false;
        studentExam.id = 1;

        await TestBed.configureTestingModule({
            imports: [
                FormsModule,
                FaIconComponent,
                ExamParticipationCoverComponent,
                MockPipe(ArtemisTranslatePipe),
                MockComponent(ExamTimerComponent),
                MockComponent(ExamGeneralInformationComponent),
                MockDirective(TranslateDirective),
                MockPipe(ArtemisDatePipe),
                MockComponent(ExamLiveEventsButtonComponent),
            ],
            providers: [
                { provide: CourseManagementService, useClass: MockCourseManagementService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: ExamParticipationService, useClass: MockExamParticipationService },
                { provide: ArtemisServerDateService, useClass: MockArtemisServerDateService },
            ],
        }).compileComponents();
        fixture = TestBed.createComponent(ExamParticipationCoverComponent);
        component = fixture.componentInstance;
        examParticipationService = TestBed.inject(ExamParticipationService);
        accountService = TestBed.inject(AccountService);
        artemisServerDateService = TestBed.inject(ArtemisServerDateService);

        fixture.componentRef.setInput('startView', false);
        fixture.componentRef.setInput('exam', exam);
        fixture.componentRef.setInput('studentExam', studentExam);
        fixture.componentRef.setInput('handInEarly', false);
        fixture.componentRef.setInput('handInPossible', true);
        fixture.componentRef.setInput('testRunStartTime', undefined);
    });

    afterEach(() => {
        component.ngOnDestroy();
        vi.clearAllMocks();
    });

    it('should select instructor-owner conduction from known course access before loading', () => {
        vi.spyOn(accountService, 'isAtLeastInstructorInCourse').mockReturnValue(true);
        const load = vi.spyOn(examParticipationService, 'loadStudentExamWithExercisesForConduction').mockReturnValue(of(studentExam));
        component.startExam();
        expect(load).toHaveBeenCalledWith(course.id, exam.id, studentExam.id, 'instructor-owner', expect.any(Function));
    });

    it('waits when the conduction response postpones a start that the cover already considers past', () => {
        const now = dayjs();
        exam.startDate = now.subtract(1, 'minute');
        const postponed = { id: studentExam.id, exam: { ...exam, startDate: now.add(2, 'minutes') } } as StudentExam;
        vi.spyOn(artemisServerDateService, 'now').mockReturnValue(now);
        vi.spyOn(examParticipationService, 'loadStudentExamWithExercisesForConduction').mockImplementation((courseId, examId, studentExamId, purpose, onServerLoad) => {
            onServerLoad!(postponed);
            return of(postponed);
        });
        const loaded = vi.spyOn(component.conductionLoaded, 'emit');
        const started = vi.spyOn(component.onExamStarted, 'emit');

        component.startExam();

        expect(loaded).toHaveBeenCalledExactlyOnceWith({ snapshot: postponed, coverAtRequest: studentExam });
        expect(component.waitingForExamStart()).toBe(true);
        expect(started).not.toHaveBeenCalled();
    });

    it('should initialize accountName when identity resolves', async () => {
        const user = { name: 'admin' } as User;
        vi.spyOn(accountService, 'identity').mockReturnValue(Promise.resolve(user));
        flushInputs();
        await Promise.resolve();
        expect(component.accountName()).toBe(user.name);
    });

    it('should update confirmation', () => {
        flushInputs();

        fixture.componentRef.setInput('startView', true);
        component.updateConfirmation();
        expect(component.startEnabled()).toBe(false);

        fixture.componentRef.setInput('startView', false);
        component.updateConfirmation();
        expect(component.endEnabled()).toBe(false);
    });

    it('should enable the end of the exam as soon as the confirmation checkbox is ticked', async () => {
        flushInputs();
        const checkbox = fixture.nativeElement.querySelector('#confirmBox') as HTMLInputElement;
        expect(checkbox).toBeTruthy();
        expect(component.endEnabled()).toBe(false);

        checkbox.click();
        await fixture.whenStable();

        expect(component.confirmed).toBe(true);
        expect(component.endEnabled()).toBe(true);

        checkbox.click();
        await fixture.whenStable();

        expect(component.confirmed).toBe(false);
        expect(component.endEnabled()).toBe(false);
    });

    it('should put the title of the hand-in page in a title row of its own', () => {
        flushInputs();

        const element: HTMLElement = fixture.nativeElement;
        expect(element.querySelector('[data-testid="exam-finished-header"] [data-testid="exam-finished-title"]')).not.toBeNull();
        expect(element.querySelector('[data-testid="exam-start-header"]')).toBeNull();
    });

    it('should inset the hand-in page by the 12px of the exam bar, so that its title starts where the title of the bar starts', () => {
        flushInputs();

        const card: HTMLElement = fixture.nativeElement.firstElementChild;
        expect(card.getAttribute('data-testid')).toBe('exam-cover');
        expect(card.classList).toContain('px-3');
        expect(card.classList).not.toContain('px-4!');
        expect(card.classList).not.toContain('px-6!');
        // the same 12px between the rule and the content as on the pages of the exam
        expect(fixture.nativeElement.querySelector('[data-testid="exam-finished-header"]').classList).toContain('mb-3');
    });

    it('should not reset the confirmation on a live schedule update while waiting for the exam start (issue #13071)', () => {
        flushInputs();

        // Student has confirmed and is counting down to the (pre-start) exam start.
        component.confirmed = true;
        component.startEnabled.set(true);
        component.waitingForExamStart.set(true);

        // A live schedule update replaces the exam object with a new start date.
        const rescheduledExam = new Exam();
        rescheduledExam.course = course;
        rescheduledExam.id = 123;
        rescheduledExam.examMode = ExamMode.REAL;
        rescheduledExam.startDate = dayjs().add(2, 'minutes');
        fixture.componentRef.setInput('exam', rescheduledExam);
        flushInputs();

        // The confirmation must survive so the countdown is not interrupted.
        expect(component.confirmed).toBe(true);
        expect(component.startEnabled()).toBe(true);
    });

    it('should start exam', async () => {
        vi.useFakeTimers();
        const localStudentExam = new StudentExam();
        localStudentExam.testRun = true;
        localStudentExam.id = 1;
        const exercise = { id: 99, type: ExerciseType.MODELING } as Exercise;
        localStudentExam.exercises = [exercise];
        fixture.componentRef.setInput('studentExam', localStudentExam);

        const saveStudentExamSpy = vi.spyOn(examParticipationService, 'saveStudentExamToLocalStorage');

        component.startExam();

        expect(saveStudentExamSpy).toHaveBeenCalledOnce();
        expect(saveStudentExamSpy).toHaveBeenCalledWith(exam!.course!.id, exam!.id, localStudentExam);

        const localStudentExam2 = new StudentExam();
        localStudentExam2.testRun = false;
        localStudentExam2.id = 1;
        fixture.componentRef.setInput('studentExam', localStudentExam2);

        const examWithStartDate = new Exam();
        examWithStartDate.course = course;
        examWithStartDate.id = 123;
        examWithStartDate.examMode = ExamMode.REAL;
        examWithStartDate.startDate = dayjs().subtract(1, 'days');
        fixture.componentRef.setInput('exam', examWithStartDate);

        vi.spyOn(examParticipationService, 'loadStudentExamWithExercisesForConduction').mockReturnValue(of(localStudentExam2));

        component.startExam();
        await Promise.resolve();
        expect(component.studentExam()).toEqual(localStudentExam2);

        const startDate = dayjs();
        const now = dayjs();
        const examFutureStart = new Exam();
        examFutureStart.course = course;
        examFutureStart.id = 123;
        examFutureStart.examMode = ExamMode.REAL;
        examFutureStart.startDate = startDate.add(1, 'hours');
        fixture.componentRef.setInput('exam', examFutureStart);
        vi.spyOn(artemisServerDateService, 'now').mockReturnValue(now);
        component.startExam();
        await Promise.resolve();
        vi.advanceTimersByTime(UI_RELOAD_TIME + 1); // simulate setInterval time passing
        expect(component.waitingForExamStart()).toBe(true);
        const difference = Math.ceil(examFutureStart.startDate.diff(now, 'seconds') / 60);
        expect(component.timeUntilStart()).toBe(difference + ' min');

        const examNoStart = new Exam();
        examNoStart.course = course;
        examNoStart.id = 123;
        examNoStart.examMode = ExamMode.REAL;
        examNoStart.startDate = undefined;
        fixture.componentRef.setInput('exam', examNoStart);
        component.startExam();
        await Promise.resolve();
        vi.advanceTimersByTime(UI_RELOAD_TIME + 1);
        expect(component.waitingForExamStart()).toBe(true);
        expect(component.timeUntilStart()).toBe('');

        // Case test exam
        const practiceExamStudent = new StudentExam();
        practiceExamStudent.testRun = false;
        practiceExamStudent.id = 1;
        const exercise1 = { id: 87, type: ExerciseType.TEXT } as Exercise;
        practiceExamStudent.exercises = [exercise1];
        fixture.componentRef.setInput('studentExam', practiceExamStudent);

        const practiceExam = new Exam();
        practiceExam.course = course;
        practiceExam.id = 123;
        practiceExam.examMode = ExamMode.PRACTICE;
        practiceExam.startDate = dayjs().subtract(1, 'days');
        fixture.componentRef.setInput('exam', practiceExam);

        vi.spyOn(examParticipationService, 'loadStudentExamWithExercisesForConduction').mockReturnValue(of(practiceExamStudent));

        component.startExam();
        await Promise.resolve();
        expect(component.studentExam()).toEqual(practiceExamStudent);

        const startDate1 = dayjs();
        const now1 = dayjs();
        const practiceExamFuture = new Exam();
        practiceExamFuture.course = course;
        practiceExamFuture.id = 123;
        practiceExamFuture.examMode = ExamMode.PRACTICE;
        practiceExamFuture.startDate = startDate1.add(2, 'hours');
        fixture.componentRef.setInput('exam', practiceExamFuture);
        vi.spyOn(artemisServerDateService, 'now').mockReturnValue(now1);
        component.startExam();
        await Promise.resolve();
        vi.advanceTimersByTime(UI_RELOAD_TIME + 1);
        expect(component.waitingForExamStart()).toBe(true);
        const difference1 = Math.ceil(practiceExamFuture.startDate.diff(now1, 's') / 60);
        expect(component.timeUntilStart()).toBe(difference1 + ' min');

        const practiceExamNoStart = new Exam();
        practiceExamNoStart.course = course;
        practiceExamNoStart.id = 123;
        practiceExamNoStart.examMode = ExamMode.PRACTICE;
        practiceExamNoStart.startDate = undefined;
        fixture.componentRef.setInput('exam', practiceExamNoStart);
        component.startExam();
        await Promise.resolve();
        vi.advanceTimersByTime(UI_RELOAD_TIME + 1);
        expect(component.waitingForExamStart()).toBe(true);
        expect(component.timeUntilStart()).toBe('');
    });

    it('test run should always have already started', () => {
        const localStudentExam = new StudentExam();
        localStudentExam.testRun = true;
        localStudentExam.id = 1;
        fixture.componentRef.setInput('studentExam', localStudentExam);
        expect(component.hasStarted()).toBe(true);
    });

    it('should update displayed times if exam suddenly started', () => {
        const localStudentExam = new StudentExam();
        localStudentExam.testRun = true;
        localStudentExam.id = 1;
        fixture.componentRef.setInput('studentExam', localStudentExam);

        const examWithDate = new Exam();
        examWithDate.course = course;
        examWithDate.id = 123;
        examWithDate.examMode = ExamMode.REAL;
        examWithDate.startDate = dayjs();
        fixture.componentRef.setInput('exam', examWithDate);

        (component as any).onExamStarted = new EventEmitter<StudentExam>();
        const eventSpy = vi.spyOn(component.onExamStarted, 'emit');

        component.updateDisplayedTimes(localStudentExam);
        expect(eventSpy).toHaveBeenCalledOnce();
    });

    it('should create the relative time text correctly', () => {
        let result = component.relativeTimeText(100);
        expect(result).toBe('1 min 40 s');
        result = component.relativeTimeText(10);
        expect(result).toBe('10 s');
    });

    it('should submit exam', () => {
        (component as any).onExamEnded = new EventEmitter<StudentExam>();
        const saveStudentExamSpy = vi.spyOn(component.onExamEnded, 'emit');
        component.submitExam();
        expect(saveStudentExamSpy).toHaveBeenCalledOnce();
    });

    it('should continue after handing in early', () => {
        (component as any).onExamContinueAfterHandInEarly = new EventEmitter<void>();
        const saveStudentExamSpy = vi.spyOn(component.onExamContinueAfterHandInEarly, 'emit');
        component.continueAfterHandInEarly();
        expect(saveStudentExamSpy).toHaveBeenCalledOnce();
    });

    it('should get start button enabled and end button enabled', () => {
        flushInputs();

        const trStudentExam = new StudentExam();
        trStudentExam.testRun = true;
        trStudentExam.id = 1;
        fixture.componentRef.setInput('studentExam', trStudentExam);
        expect(component.startButtonEnabled).toBe(false);

        const now = dayjs();
        vi.spyOn(artemisServerDateService, 'now').mockReturnValue(now);

        const realStudentExam = new StudentExam();
        realStudentExam.testRun = false;
        realStudentExam.id = 1;
        fixture.componentRef.setInput('studentExam', realStudentExam);

        component.enteredName = 'admin';
        component.accountName.set('admin');
        component.confirmed = true;

        const examVisible = new Exam();
        examVisible.course = course;
        examVisible.id = 123;
        examVisible.examMode = ExamMode.REAL;
        examVisible.visibleDate = dayjs().subtract(1, 'hours');
        fixture.componentRef.setInput('exam', examVisible);
        flushInputs();
        // a new exam resets the confirmation, so the student ticks the checkbox for this one
        component.confirmed = true;
        expect(component.startButtonEnabled).toBe(true);

        fixture.componentRef.setInput('handInPossible', true);
        expect(component.endButtonEnabled).toBe(true);
    });

    it('should render the end text and the end confirmation of the exam', async () => {
        exam.endText = 'End **text**';
        exam.confirmationEndText = 'I **confirm**';

        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('.markdown-preview strong')?.textContent).toBe('text');
            expect(fixture.nativeElement.querySelector('#formatted-confirmation-text strong')?.textContent).toBe('confirm');
        }, 5000);
        expect(fixture.nativeElement.querySelectorAll('label[for="confirmBox"]')).toHaveLength(1);
    });

    it('should show the default end confirmation if the exam has none', () => {
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelectorAll('label[for="confirmBox"]')).toHaveLength(2);
    });

    it('should get end button enabled', () => {
        component.enteredName = 'admin';
        expect(component.inserted).toBe(true);
    });

    it('should disable exam button', () => {
        flushInputs();

        const realStudentExam = new StudentExam();
        realStudentExam.testRun = false;
        realStudentExam.id = 1;
        fixture.componentRef.setInput('studentExam', realStudentExam);

        const now = dayjs();
        vi.spyOn(artemisServerDateService, 'now').mockReturnValue(now);
        component.enteredName = 'user';
        component.accountName.set('user');
        component.confirmed = true;

        const examFuture = new Exam();
        examFuture.course = course;
        examFuture.id = 123;
        examFuture.examMode = ExamMode.REAL;
        examFuture.visibleDate = dayjs().add(1, 'hours');
        fixture.componentRef.setInput('exam', examFuture);
        flushInputs();
        expect(component.startButtonEnabled).toBe(false);
    });
});

/**
 * The start page of the exam. It decides from the clock whether the start button may be used (from EXAM_START_WAIT_TIME_MINUTES before the start on). The application runs zoneless,
 * so nothing re-renders the page just because time passes: these tests wait for the page to catch up on its own, with the same scheduling as in the browser.
 */
describe('ExamParticipationCoverComponent start window', () => {
    const course = { id: 456 } as Course;

    let component: ExamParticipationCoverComponent;
    let fixture: ComponentFixture<ExamParticipationCoverComponent>;
    let serverNow: dayjs.Dayjs;

    function createExam(startInMinutes: number): Exam {
        const scheduledExam = new Exam();
        scheduledExam.course = course;
        scheduledExam.id = 123;
        scheduledExam.examMode = ExamMode.REAL;
        scheduledExam.visibleDate = serverNow.subtract(1, 'hours');
        scheduledExam.startDate = serverNow.add(startInMinutes, 'minutes');
        return scheduledExam;
    }

    const startButton = () => fixture.nativeElement.querySelector('[data-testid="start-exam"]') as HTMLButtonElement;
    const startHint = () => fixture.nativeElement.querySelector('[data-testid="start-exam-hint"]');

    /** The student has read the page, ticked the checkbox and signed with their name. */
    async function fillInStartPage(exam: Exam) {
        fixture.componentRef.setInput('exam', exam);
        fixture.detectChanges();
        await fixture.whenStable();
        component.accountName.set('admin');
        component.enteredName = 'admin';
        component.confirmed = true;
        await fixture.whenStable();
    }

    beforeEach(() => {
        // Only the interval of the component is faked: Angular schedules its rendering with other timers, which must keep running for whenStable().
        vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
        serverNow = dayjs();

        TestBed.configureTestingModule({
            imports: [FormsModule, ExamParticipationCoverComponent, MockPipe(ArtemisTranslatePipe), MockDirective(TranslateDirective), MockPipe(ArtemisDatePipe)],
            providers: [
                { provide: CourseManagementService, useClass: MockCourseManagementService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: ExamParticipationService, useClass: MockExamParticipationService },
                { provide: ArtemisServerDateService, useClass: MockArtemisServerDateService },
            ],
        }).overrideComponent(ExamParticipationCoverComponent, {
            // The live events and the exam information are not under test and need services of the running exam.
            remove: { imports: [ExamLiveEventsButtonComponent, ExamStartInformationComponent] },
            add: { imports: [MockComponent(ExamLiveEventsButtonComponent), MockComponent(ExamStartInformationComponent)] },
        });
        vi.spyOn(TestBed.inject(ArtemisServerDateService), 'now').mockImplementation(() => serverNow);

        fixture = TestBed.createComponent(ExamParticipationCoverComponent);
        component = fixture.componentInstance;
        const studentExam = new StudentExam();
        studentExam.testRun = false;
        studentExam.id = 1;
        fixture.componentRef.setInput('startView', true);
        fixture.componentRef.setInput('studentExam', studentExam);
    });

    afterEach(() => {
        fixture.destroy();
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('should render the start confirmation of the exam', async () => {
        const exam = createExam(1);
        exam.confirmationStartText = 'I **confirm**';
        fixture.componentRef.setInput('exam', exam);

        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('#formatted-confirmation-text strong')?.textContent).toBe('confirm');
        }, 5000);
        expect(fixture.nativeElement.querySelectorAll('label[for="confirmBox"]')).toHaveLength(1);
    });

    it('should show the default start confirmation if the exam has none', () => {
        fixture.componentRef.setInput('exam', createExam(1));
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelectorAll('label[for="confirmBox"]')).toHaveLength(2);
    });

    it('should enable the start button once the start window opens, without any interaction of the student', async () => {
        // The student prepared the start page while the window was still closed.
        await fillInStartPage(createExam(EXAM_START_WAIT_TIME_MINUTES + 1));
        expect(startButton().disabled).toBe(true);

        // Time passes and the window opens. Nothing the student does (no click, no typing) and no input of the component changes: the page has to notice on its own.
        serverNow = serverNow.add(2, 'minutes');
        await vi.advanceTimersByTimeAsync(2000);
        await fixture.whenStable();

        expect(startButton().disabled).toBe(false);
    });

    it('should disable the start button again when a live schedule update moves the start out of the window', async () => {
        await fillInStartPage(createExam(EXAM_START_WAIT_TIME_MINUTES - 1));
        expect(startButton().disabled).toBe(false);
        expect(startHint()).toBeNull();

        // The instructor postpones the exam, so that the start is outside of the window again.
        fixture.componentRef.setInput('exam', createExam(EXAM_START_WAIT_TIME_MINUTES + 30));
        await fixture.whenStable();
        // A new exam resets the confirmation, which alone would disable the button: confirm again so that only the start window decides.
        component.confirmed = true;
        await fixture.whenStable();

        // No timer is advanced, so the polling interval cannot be the one that noticed the postponement.
        expect(component.startWindowOpen()).toBe(false);
        expect(startButton().disabled).toBe(true);
        expect(startHint()).not.toBeNull();
    });

    it('should stop checking the clock when the page is left', async () => {
        await fillInStartPage(createExam(EXAM_START_WAIT_TIME_MINUTES + 1));
        expect(vi.getTimerCount()).toBeGreaterThan(0);

        fixture.destroy();

        expect(vi.getTimerCount()).toBe(0);
    });
});
