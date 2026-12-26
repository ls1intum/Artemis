import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { StudentExamDetailComponent } from 'app/exam/manage/student-exams/student-exam-detail/student-exam-detail.component';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Course } from 'app/course/shared/entities/course.model';
import { User } from 'app/account/user/user.model';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { MockProvider } from 'ng-mocks';
import { StudentExamApi } from 'app/openapi/api/student-exam-api';
import type { StudentExam as GeneratedStudentExam } from 'app/openapi/model/student-exam';
import { StudentExamService } from 'app/exam/manage/student-exams/student-exam.service';
import { of } from 'rxjs';
import { ActivatedRoute } from '@angular/router';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import dayjs from 'dayjs/esm';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { ParticipationType } from 'app/exercise/shared/entities/participation/participation.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { GradeType } from 'app/assessment/shared/entities/grading-scale.model';
import { ExamMode } from 'app/exam/shared/entities/exam-mode.model';
import { StudentExamWithGradeDTO } from 'app/exam/manage/exam-scores/exam-score-dtos.model';
import { UMLDiagramType } from '@tumaet/apollon/model';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

describe('StudentExamDetailComponent', () => {
    let studentExamDetailComponentFixture: ComponentFixture<StudentExamDetailComponent>;
    let studentExamDetailComponent: StudentExamDetailComponent;
    let course: Course;
    let student: User;
    let studentExam: StudentExam;
    let studentExam2: StudentExam;
    let studentExamWithGrade: StudentExamWithGradeDTO;
    let exercise: Exercise;
    let exam: Exam;
    let studentParticipation: StudentParticipation;
    let result: Result;

    let studentExamService: any;
    let studentExamApi: StudentExamApi;

    beforeEach(async () => {
        course = { id: 1 };

        student = {
            internal: true,
            name: 'name',
            login: 'login',
            email: 'email',
            visibleRegistrationNumber: 'visibleRegistrationNumber',
        };

        exam = {
            course,
            id: 1,
            examUsers: [
                {
                    didCheckImage: false,
                    didCheckLogin: false,
                    didCheckName: false,
                    didCheckRegistrationNumber: false,
                    ...student,
                    user: student,
                },
            ],
            visibleDate: dayjs().add(120, 'seconds'),
            startDate: dayjs().add(200, 'seconds'),
            endDate: dayjs().add(7400, 'seconds'),
        };

        result = { score: 40 };
        studentParticipation = new StudentParticipation(ParticipationType.STUDENT);
        const submission = new TextSubmission();
        submission.results = [result];
        submission.participation = studentParticipation;
        studentParticipation.submissions = [submission];

        exercise = new ModelingExercise(UMLDiagramType.ActivityDiagram, course, new ExerciseGroup());
        exercise.maxPoints = 100;
        exercise.studentParticipations = [studentParticipation];

        studentExam = {
            id: 1,
            workingTime: 7200,
            exam,
            user: student,
            exercises: [exercise],
            numberOfExamSessions: 0,
        };
        studentExam2 = {
            id: 2,
            workingTime: 3600,
            exam,
            user: student,
            submitted: true,
            submissionDate: dayjs(),
            exercises: [exercise],
            numberOfExamSessions: 0,
        };

        studentExamWithGrade = {
            studentExam,
            maxPoints: 100,
            gradeType: GradeType.NONE,
            studentResult: {
                userId: 1,
                name: 'user1',
                login: 'user1',
                email: 'user1@tum.de',
                registrationNumber: '111',
                overallPointsAchieved: 40,
                overallScoreAchieved: 40,
                overallPointsAchievedInFirstCorrection: 90,
                submitted: true,
                hasPassed: true,
            },
        } as StudentExamWithGradeDTO;

        // The real server responses are slimmed DTOs, not the full StudentExam entity fixtures above — model that
        // here so the mocked service methods match the actual `StudentExamService` return types.
        const updateWorkingTimeResponseBody: GeneratedStudentExam = { id: studentExam.id!, workingTime: studentExam.workingTime, testRun: !!studentExam.testRun };
        const toggleSubmittedStateResponseBody: GeneratedStudentExam = {
            id: studentExam2.id!,
            submitted: true,
            submissionDate: dayjs().toISOString(),
            testRun: !!studentExam2.testRun,
        };

        await TestBed.configureTestingModule({
            providers: [
                MockProvider(StudentExamService, {
                    updateWorkingTime: () => of(updateWorkingTimeResponseBody),
                }),
                MockProvider(StudentExamApi, {
                    toggleStudentExamToSubmitted: () => of(toggleSubmittedStateResponseBody),
                    unsubmitStudentExam: () => of({ id: studentExam2.id!, submitted: false, testRun: false }),
                }),
                {
                    provide: ActivatedRoute,
                    useValue: {
                        data: of({ studentExam: studentExamWithGrade }),
                        params: of({ courseId: 1 }),
                        url: of([]),
                    },
                },
                MockProvider(AlertService),
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        }).compileComponents();

        studentExamDetailComponentFixture = TestBed.createComponent(StudentExamDetailComponent);
        studentExamDetailComponent = studentExamDetailComponentFixture.componentInstance;
        studentExamService = TestBed.inject(StudentExamService);
        studentExamApi = TestBed.inject(StudentExamApi);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('initialize', () => {
        studentExamDetailComponentFixture.detectChanges();

        expect(course.id).toBe(1);
        expect(studentExamDetailComponent.achievedTotalPoints()).toBe(40);
    });

    it.each([
        { expected: 2, actual: 1, testRun: false, warn: true },
        { expected: 1, actual: 0, testRun: false, warn: true },
        { expected: 1, actual: 1, testRun: false, warn: false },
        { expected: 2, actual: 1, testRun: true, warn: false },
    ])('shows the missing exercise warning for $actual of $expected exercises (test run=$testRun)', ({ expected, actual, testRun, warn }) => {
        exam.numberOfExercisesInExam = expected;
        studentExam.testRun = testRun;
        studentExam.exercises = actual ? [exercise] : undefined; // The detail response omits empty lists.
        studentExamDetailComponentFixture.detectChanges();
        expect(!!studentExamDetailComponentFixture.nativeElement.querySelector('[data-testid="missing-exercises-warning"]')).toBe(warn);
    });

    it('should save working time', () => {
        const studentExamSpy = vi.spyOn(studentExamService, 'updateWorkingTime');
        studentExamDetailComponentFixture.detectChanges();

        studentExamDetailComponent.saveWorkingTime();
        expect(studentExamSpy).toHaveBeenCalledOnce();
        expect(studentExamDetailComponent.isSavingWorkingTime()).toBe(false);
        expect(course.id).toBe(1);
        expect(studentExamDetailComponent.achievedTotalPoints()).toBe(40);
        expect(studentExamDetailComponent.maxTotalPoints()).toBe(100);
    });

    it('should merge the working-time response into the loaded student exam without wiping other fields', () => {
        // The server response for the working-time PATCH is a slimmed DTO: no `user`/`exercises`, and its nested
        // `exam` lacks `startDate`/`gracePeriod`. Ensure saveWorkingTime() merges instead of replacing wholesale.
        exam.gracePeriod = 300;
        const slimmedResponseBody: GeneratedStudentExam = {
            id: studentExam.id!,
            workingTime: 4200,
            submissionDate: undefined,
            testRun: false,
            exam: { id: exam.id!, title: exam.title, examMode: ExamMode.REAL, workingTime: 4200 },
        };
        const studentExamSpy = vi.spyOn(studentExamService, 'updateWorkingTime').mockReturnValue(of(slimmedResponseBody));
        studentExamDetailComponentFixture.detectChanges();

        studentExamDetailComponent.saveWorkingTime();

        expect(studentExamSpy).toHaveBeenCalledOnce();
        // the working time is taken from the response...
        expect(studentExamDetailComponent.studentExam()!.workingTime).toBe(4200);
        expect(studentExamDetailComponent.workingTimeSeconds()).toBe(4200);
        // ...but fields the response omits stay intact from the previously-loaded full student exam
        expect(studentExamDetailComponent.studentExam()!.user).toEqual(student);
        expect(studentExamDetailComponent.studentExam()!.exercises).toEqual([exercise]);
        expect(studentExamDetailComponent.studentExam()!.exam!.startDate).toEqual(exam.startDate);
        expect(studentExamDetailComponent.studentExam()!.exam!.gracePeriod).toEqual(exam.gracePeriod);
    });

    it('should not increase points when save working time is called more than once', () => {
        const studentExamSpy = vi.spyOn(studentExamService, 'updateWorkingTime');
        studentExamDetailComponentFixture.detectChanges();
        studentExamDetailComponent.saveWorkingTime();
        studentExamDetailComponent.saveWorkingTime();
        studentExamDetailComponent.saveWorkingTime();
        expect(studentExamSpy).toHaveBeenCalledTimes(3);
        expect(studentExamDetailComponent.isSavingWorkingTime()).toBe(false);
        expect(course.id).toBe(1);
        expect(studentExamDetailComponent.achievedTotalPoints()).toBe(40);
        expect(studentExamDetailComponent.maxTotalPoints()).toBe(100);
    });

    it('should disable the working time form while saving', () => {
        studentExamDetailComponent.studentExam.set(studentExam);
        studentExamDetailComponent.isSavingWorkingTime.set(true);
        expect(studentExamDetailComponent.isWorkingTimeFormDisabled()).toBe(true);
    });

    it('should disable the working time form after a test run is submitted', () => {
        studentExamDetailComponent.isTestRun.set(true);
        studentExamDetailComponent.studentExam.set(studentExam);

        studentExamDetailComponent.studentExam.update((s) => ({ ...s!, submitted: false }));
        expect(studentExamDetailComponent.isWorkingTimeFormDisabled()).toBe(false);

        studentExamDetailComponent.studentExam.update((s) => ({ ...s!, submitted: true }));
        expect(studentExamDetailComponent.isWorkingTimeFormDisabled()).toBe(true);
    });

    it('should disable the working time form if there is no exam', () => {
        studentExamDetailComponent.isTestRun.set(false);
        studentExamDetailComponent.studentExam.set(studentExam);

        studentExamDetailComponent.studentExam.update((s) => ({ ...s!, exam: undefined }));
        expect(studentExamDetailComponent.isWorkingTimeFormDisabled()).toBe(true);
    });

    it('should get isExamOver', () => {
        studentExamDetailComponent.studentExam.set(studentExam);
        studentExam.exam!.gracePeriod = 100;
        expect(studentExamDetailComponent.isExamOver()).toBe(false);
        studentExam.exam!.startDate = dayjs().add(-20, 'seconds');
        // Re-set to refresh signal-based computation
        studentExamDetailComponent.studentExam.set({ ...studentExam });
        expect(studentExamDetailComponent.isExamOver()).toBe(false);
        studentExam.exam!.startDate = dayjs().add(-7400, 'seconds');
        studentExamDetailComponent.studentExam.set({ ...studentExam });
        expect(studentExamDetailComponent.isExamOver()).toBe(true);
        studentExamDetailComponent.studentExam.set({ ...studentExam, exam: undefined });
        expect(studentExamDetailComponent.isExamOver()).toBe(false);
    });

    it('should toggle to unsubmitted', () => {
        const toggleSubmittedStateSpy = vi.spyOn(studentExamApi, 'toggleStudentExamToSubmitted');
        studentExamDetailComponentFixture.detectChanges();
        expect(studentExamDetailComponent.studentExam()!.submitted).toBeUndefined();
        expect(studentExamDetailComponent.studentExam()!.submissionDate).toBeUndefined();

        studentExamDetailComponent.toggle();

        expect(toggleSubmittedStateSpy).toHaveBeenCalledOnce();
        expect(toggleSubmittedStateSpy).toHaveBeenCalledWith(1, exam.id, studentExam.id);
        expect(studentExamDetailComponent.studentExam()!.submitted).toBe(true);
        // the toggle uses the current time as submission date,
        // therefore no useful assertion about a concrete value is possible here
        expect(studentExamDetailComponent.studentExam()!.submissionDate).toBeDefined();
    });

    it('should unsubmit a submitted student exam', () => {
        const unsubmitSpy = vi.spyOn(studentExamApi, 'unsubmitStudentExam');
        const submitSpy = vi.spyOn(studentExamApi, 'toggleStudentExamToSubmitted');
        studentExamDetailComponentFixture.detectChanges();
        studentExamDetailComponent.studentExam.update((current) => cloneWith(current!, { submitted: true }));

        studentExamDetailComponent.toggle();

        expect(unsubmitSpy).toHaveBeenCalledOnce();
        expect(submitSpy).not.toHaveBeenCalled();
        expect(studentExamDetailComponent.studentExam()!.submitted).toBe(false);
        expect(studentExamDetailComponent.studentExam()!.submissionDate).toBeUndefined();
    });

    it('should open the confirmation dialog and toggle on confirm', () => {
        const toggleSpy = vi.spyOn(studentExamDetailComponent, 'toggle').mockImplementation(() => {});

        studentExamDetailComponent.openConfirmationModal();
        expect(studentExamDetailComponent.confirmToggleVisible()).toBe(true);
        expect(toggleSpy).not.toHaveBeenCalled();

        studentExamDetailComponent.confirmToggleSubmission();
        expect(studentExamDetailComponent.confirmToggleVisible()).toBe(false);
        expect(toggleSpy).toHaveBeenCalledOnce();
    });

    it('should close the confirmation dialog on cancel without toggling', () => {
        const toggleSpy = vi.spyOn(studentExamDetailComponent, 'toggle').mockImplementation(() => {});

        studentExamDetailComponent.openConfirmationModal();
        expect(studentExamDetailComponent.confirmToggleVisible()).toBe(true);

        studentExamDetailComponent.cancelToggleSubmission();
        expect(studentExamDetailComponent.confirmToggleVisible()).toBe(false);
        expect(toggleSpy).not.toHaveBeenCalled();
    });

    it.each([
        [true, undefined, 'artemisApp.studentExams.bonus'],
        [false, '2.0', 'artemisApp.studentExams.gradeBeforeBonus'],
        [false, undefined, 'artemisApp.studentExams.grade'],
    ])('should get the correct grade explanation label', (isBonus: boolean, gradeAfterBonus: string | undefined, gradeExplanation: string) => {
        studentExamDetailComponent.isBonus.set(isBonus);
        studentExamDetailComponent.gradeAfterBonus.set(gradeAfterBonus);
        expect(studentExamDetailComponent.gradeExplanation()).toBe(gradeExplanation);
    });

    it('should set exam grade', () => {
        studentExamDetailComponent.gradingScaleExists.set(false);
        studentExamDetailComponent.passed.set(false);
        studentExamDetailComponent.isBonus.set(true);

        const studentExamWithGradeFromServer = {
            ...studentExamWithGrade,
            gradeType: GradeType.GRADE,
            studentResult: {
                ...studentExamWithGrade.studentResult,
                overallGrade: '1.3',
                gradeWithBonus: {
                    bonusGrade: 0.3,
                    finalGrade: 1.0,
                },
            },
        };

        studentExamDetailComponent.setExamGrade(studentExamWithGradeFromServer);

        expect(studentExamDetailComponent.gradingScaleExists()).toBe(true);
        expect(studentExamDetailComponent.passed()).toBe(true);
        expect(studentExamDetailComponent.isBonus()).toBe(false);
        expect(studentExamDetailComponent.grade()).toBe(studentExamWithGradeFromServer.studentResult.overallGrade);
        expect(studentExamDetailComponent.gradeAfterBonus()).toBe(studentExamWithGradeFromServer.studentResult.gradeWithBonus.finalGrade.toString());
    });

    describe('change student exam to submitted button', () => {
        beforeEach(() => {
            setupComponentToDisplayExamSubmittedButton();
        });

        const ADJUST_SUBMITTED_STATE_BUTTON_ID = '#adjust-submitted-state-button';

        it('should NOT be disabled when individual working time is over', async () => {
            // Trigger ngOnInit via detectChanges first
            studentExamDetailComponentFixture.detectChanges();
            await studentExamDetailComponentFixture.whenStable();

            // Make exam over by setting old start date and instructor permissions
            studentExam.exam!.startDate = dayjs().add(-7400, 'seconds');
            studentExam.exam!.gracePeriod = 0;
            studentExam.workingTime = 60;
            const courseWithInstructor = { ...course, isAtLeastInstructor: true };
            studentExamDetailComponent.course.set(courseWithInstructor);
            studentExamDetailComponent.student.set(student);
            studentExamDetailComponent.studentExam.set({ ...studentExam });
            studentExamDetailComponent.isPracticeExam.set(false);

            studentExamDetailComponentFixture.detectChanges();
            await studentExamDetailComponentFixture.whenStable();
            studentExamDetailComponentFixture.detectChanges();

            const buttonElement = studentExamDetailComponentFixture.nativeElement.querySelector(ADJUST_SUBMITTED_STATE_BUTTON_ID);
            expect(buttonElement).toBeTruthy();
            expect(buttonElement.disabled).toBe(false);
        });

        it('should be disabled when individual working time is NOT over', async () => {
            // Trigger ngOnInit via detectChanges first
            studentExamDetailComponentFixture.detectChanges();
            await studentExamDetailComponentFixture.whenStable();

            // Future start date, exam not over
            studentExam.exam!.startDate = dayjs().add(7400, 'seconds');
            studentExam.exam!.gracePeriod = 0;
            studentExam.workingTime = 60;
            const courseWithInstructor = { ...course, isAtLeastInstructor: true };
            studentExamDetailComponent.course.set(courseWithInstructor);
            studentExamDetailComponent.student.set(student);
            studentExamDetailComponent.studentExam.set({ ...studentExam });
            studentExamDetailComponent.isPracticeExam.set(false);

            studentExamDetailComponentFixture.detectChanges();
            await studentExamDetailComponentFixture.whenStable();
            studentExamDetailComponentFixture.detectChanges();

            const buttonElement = studentExamDetailComponentFixture.nativeElement.querySelector(ADJUST_SUBMITTED_STATE_BUTTON_ID);
            expect(buttonElement).toBeTruthy();
            expect(buttonElement.disabled).toBe(true);
        });
    });

    /**
     * Sets up the component to be in a state where the button should be displayed when not considering {@link StudentExamDetailComponent#isExamOver}
     */
    function setupComponentToDisplayExamSubmittedButton() {
        studentExamDetailComponent.student.set(student);
        studentExamDetailComponent.studentExam.set(studentExam);
        const courseWithInstructor = { ...course, isAtLeastInstructor: true };
        studentExamDetailComponent.course.set(courseWithInstructor);
        studentExamDetailComponent.isPracticeExam.set(false);
    }
});
