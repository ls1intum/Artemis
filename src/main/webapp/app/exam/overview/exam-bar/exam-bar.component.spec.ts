import { provideHttpClient } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { ExamBarComponent } from 'app/exam/overview/exam-bar/exam-bar.component';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { Submission } from 'app/exercise/shared/entities/submission/submission.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import dayjs from 'dayjs/esm';
import { MockProvider } from 'ng-mocks';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ExamMode } from 'app/exam/shared/entities/exam-mode.model';

describe('ExamBarComponent', () => {
    let fixture: ComponentFixture<ExamBarComponent>;
    let comp: ExamBarComponent;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [LocalStorageService, SessionStorageService, { provide: TranslateService, useClass: MockTranslateService }, MockProvider(AlertService), provideHttpClient()],
        }).compileComponents();

        fixture = TestBed.createComponent(ExamBarComponent);
        comp = fixture.componentInstance;

        const exam = new Exam();
        exam.title = 'Test Exam';
        const studentExam = new StudentExam();
        studentExam.exercises = [
            {
                id: 0,
                type: ExerciseType.PROGRAMMING,
                studentParticipations: [
                    {
                        submissions: [{ id: 3, isSynced: true } as Submission],
                    } as StudentParticipation,
                ],
            } as Exercise,
            { id: 1, type: ExerciseType.TEXT } as Exercise,
            { id: 2, type: ExerciseType.MODELING } as Exercise,
        ];

        fixture.componentRef.setInput('exam', exam);
        fixture.componentRef.setInput('studentExam', studentExam);
        fixture.componentRef.setInput('endDate', dayjs());
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('trigger emit and call saveExercise when the exam is about to end', () => {
        vi.spyOn(comp, 'saveExercise');
        vi.spyOn(comp.examAboutToEnd, 'emit');

        comp.triggerExamAboutToEnd();

        expect(comp.saveExercise).toHaveBeenCalledOnce();
        expect(comp.examAboutToEnd.emit).toHaveBeenCalledOnce();
    });

    it('should mark the bar itself, not its host, for the layout contract', () => {
        const bar: HTMLElement = fixture.nativeElement.querySelector('[data-testid="exam-bar"]');
        expect(bar.classList).toContain('exam-bar');
        expect(bar.classList).toContain('h-10');
    });

    it('should inset its title and its buttons by 12px, where the title of every page of the exam starts', () => {
        const bar: HTMLElement = fixture.nativeElement.querySelector('[data-testid="exam-bar"]');
        expect(bar.classList).toContain('px-3');
        expect(bar.classList).not.toContain('px-4!');
        expect(bar.classList).not.toContain('px-6!');
    });

    it('should make the hand-in early button 30px high like the buttons of a title row, so that it has 5px of air above and below it in the 40px bar', () => {
        const button: HTMLElement = fixture.nativeElement.querySelector('[data-testid="hand-in-early"]');
        expect(button.classList).toContain('tumaet-ui-btn');
        // 4px padding, a 20px line and the 1px border on both sides are 30px, where the small size of the kit alone is 34px. The important spelling beats the padding of the kit.
        expect([...button.parentElement!.classList]).toEqual(expect.arrayContaining(['[&_.tumaet-ui-btn]:py-1!', '[&_.tumaet-ui-btn]:leading-5!']));
    });

    it('should hand in the exam early', () => {
        vi.spyOn(comp.onExamHandInEarly, 'emit');
        vi.spyOn(comp, 'saveExercise');

        comp.handInEarly();
        expect(comp.onExamHandInEarly.emit).toHaveBeenCalledOnce();
    });

    it('should show the test run badge only while conducting a test run', () => {
        expect(fixture.nativeElement.querySelector('#testRunRibbon')).toBeNull();

        const testRun = new StudentExam();
        testRun.testRun = true;
        testRun.exercises = [];
        fixture.componentRef.setInput('studentExam', testRun);
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('#testRunRibbon')).not.toBeNull();
    });

    describe('signal-derived properties', () => {
        it('should derive exam properties from inputs', () => {
            const exam = new Exam();
            exam.title = 'Test Exam Title';
            exam.examMode = ExamMode.PRACTICE;
            const studentExam = new StudentExam();
            studentExam.testRun = true;
            studentExam.exercises = [{ id: 1 } as Exercise];

            fixture.componentRef.setInput('exam', exam);
            fixture.componentRef.setInput('studentExam', studentExam);

            expect(comp.examTitle()).toBe('Test Exam Title');
            expect(comp.exercises()).toEqual([{ id: 1 }]);
            expect(comp.practiceExam()).toBe(true);
            expect(comp.isTestRun()).toBe(true);
        });

        it('should handle undefined exam title', () => {
            const exam = new Exam();
            exam.title = undefined;
            const studentExam = new StudentExam();

            fixture.componentRef.setInput('exam', exam);
            fixture.componentRef.setInput('studentExam', studentExam);

            expect(comp.examTitle()).toBe('');
        });

        it('should handle undefined exercises', () => {
            const exam = new Exam();
            const studentExam = new StudentExam();
            studentExam.exercises = undefined;

            fixture.componentRef.setInput('exam', exam);
            fixture.componentRef.setInput('studentExam', studentExam);

            expect(comp.exercises()).toEqual([]);
        });
    });

    describe('saveExercise', () => {
        it('should mark submission as submitted for non-programming exercise', () => {
            const submission = { id: 1, submitted: false } as Submission;
            const studentExam = new StudentExam();
            studentExam.exercises = [
                {
                    id: 0,
                    type: ExerciseType.PROGRAMMING,
                    studentParticipations: [{ submissions: [{ id: 3, isSynced: true } as Submission] } as StudentParticipation],
                } as Exercise,
                {
                    id: 1,
                    type: ExerciseType.TEXT,
                    studentParticipations: [{ submissions: [submission] } as StudentParticipation],
                } as Exercise,
                { id: 2, type: ExerciseType.MODELING } as Exercise,
            ];
            fixture.componentRef.setInput('studentExam', studentExam);
            fixture.componentRef.setInput('exerciseIndex', 1);

            comp.saveExercise();

            expect(submission.submitted).toBe(true);
        });

        it('should not mark submission as submitted for programming exercise', () => {
            const submission = { id: 1, submitted: false, isSynced: true } as Submission;
            const studentExam = new StudentExam();
            studentExam.exercises = [
                {
                    id: 0,
                    type: ExerciseType.PROGRAMMING,
                    studentParticipations: [{ submissions: [submission] } as StudentParticipation],
                } as Exercise,
                { id: 1, type: ExerciseType.TEXT } as Exercise,
            ];
            fixture.componentRef.setInput('studentExam', studentExam);
            fixture.componentRef.setInput('exerciseIndex', 0);

            comp.saveExercise();

            expect(submission.submitted).toBe(false);
        });
    });
});
