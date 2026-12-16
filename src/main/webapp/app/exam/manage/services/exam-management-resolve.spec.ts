import { ExamResolve, StudentExamResolve } from 'app/exam/manage/services/exam-management-resolve.service';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot } from '@angular/router';
import { MockProvider } from 'ng-mocks';
import { firstValueFrom, of, throwError } from 'rxjs';
import { HttpResponse } from '@angular/common/http';
import { ExamManagementService } from 'app/exam/manage/services/exam-management.service';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { StudentExamService } from 'app/exam/manage/student-exams/student-exam.service';
import { StudentExamWithGradeDTO } from 'app/exam/manage/exam-scores/exam-score-dtos.model';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
describe('Exam Resolve', () => {
    let resolve: ExamResolve;
    let examManagementService: ExamManagementService;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [ExamResolve, MockProvider(ExamManagementService)],
        });

        resolve = TestBed.inject(ExamResolve);
        examManagementService = TestBed.inject(ExamManagementService);
    });

    afterEach(() => vi.restoreAllMocks());

    it('should fetch the exam if courseId and examId are given', async () => {
        const loadTemplates = vi.spyOn(examManagementService, 'getExamTextTemplates');
        const findSpy = vi.spyOn(examManagementService, 'find').mockReturnValue(of(new HttpResponse({ status: 200, body: { id: 1 } })));
        const examObservable = resolve.resolve({
            params: {
                courseId: 1,
                examId: 2,
            },
            data: {
                requestOptions: {
                    withExerciseGroups: true,
                },
            },
        } as any as ActivatedRouteSnapshot);

        let receivedExam = undefined;
        examObservable.subscribe((exam) => (receivedExam = exam));
        await Promise.resolve();

        expect(findSpy).toHaveBeenCalledOnce();
        expect(findSpy).toHaveBeenCalledWith(1, 2, true);
        expect(loadTemplates).not.toHaveBeenCalled();
        expect(receivedExam).toEqual({ id: 1 });
    });

    it('should create a new exam if courseId and/or examId are not given', async () => {
        const findSpy = vi.spyOn(examManagementService, 'find');
        const examObservable = resolve.resolve({
            params: {},
            data: {
                requestOptions: {
                    withExerciseGroups: true,
                },
            },
        } as any as ActivatedRouteSnapshot);

        let receivedExam = undefined;
        examObservable.subscribe((exam) => (receivedExam = exam));
        await Promise.resolve();

        expect(findSpy).not.toHaveBeenCalled();
        expect(receivedExam).toEqual(new Exam());
    });

    it('prefills all configured text fields for a new exam', async () => {
        const templates = {
            startText: 'Exam instructions',
            endText: 'Exam follow-up',
            confirmationStartText: 'Start declaration',
            confirmationEndText: 'End declaration',
        };
        const loadTemplates = vi.spyOn(examManagementService, 'getExamTextTemplates').mockReturnValue(of(templates));

        const exam = await firstValueFrom(resolve.resolve({ params: { courseId: 1 }, data: {} } as unknown as ActivatedRouteSnapshot));

        expect(loadTemplates).toHaveBeenCalledExactlyOnceWith(1);
        expect(exam).toBeInstanceOf(Exam);
        expect(exam).toMatchObject(templates);
    });

    it('prefills available templates and keeps the defaults for null or omitted texts', async () => {
        vi.spyOn(examManagementService, 'getExamTextTemplates').mockReturnValue(of({ startText: null, endText: 'Exam follow-up', confirmationEndText: 'End declaration' }));

        const exam = await firstValueFrom(resolve.resolve({ params: { courseId: 1 }, data: {} } as unknown as ActivatedRouteSnapshot));
        const defaultExam = new Exam();

        expect(exam.startText).toBe(defaultExam.startText);
        expect(exam.endText).toBe('Exam follow-up');
        expect(exam.confirmationStartText).toBe(defaultExam.confirmationStartText);
        expect(exam.confirmationEndText).toBe('End declaration');
    });

    it('still opens the new exam form when template loading fails', async () => {
        vi.spyOn(examManagementService, 'getExamTextTemplates').mockReturnValue(throwError(() => new Error('Templates unavailable')));

        const exam = await firstValueFrom(resolve.resolve({ params: { courseId: 1 }, data: {} } as unknown as ActivatedRouteSnapshot));

        expect(exam).toEqual(new Exam());
    });

    it('should fetch the exam for an import', async () => {
        const loadTemplates = vi.spyOn(examManagementService, 'getExamTextTemplates');
        const findSpy = vi.spyOn(examManagementService, 'findWithExercisesAndWithoutCourseId').mockReturnValue(of(new HttpResponse({ status: 200, body: { id: 1 } })));
        const examObservable = resolve.resolve({
            params: {
                examId: 2,
            },
            url: of([{ path: 'import' }]),
            data: {
                requestOptions: {
                    forImport: true,
                },
            },
        } as any as ActivatedRouteSnapshot);

        let receivedExam = undefined;
        examObservable.subscribe((exam) => (receivedExam = exam));
        await Promise.resolve();

        expect(findSpy).toHaveBeenCalledOnce();
        expect(findSpy).toHaveBeenCalledWith(2);
        expect(loadTemplates).not.toHaveBeenCalled();
        expect(receivedExam).toEqual({ id: 1 });
    });
});

describe('Student Exam Resolve', () => {
    let resolve: StudentExamResolve;
    let studentExamService: StudentExamService;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [StudentExamResolve, MockProvider(StudentExamService)],
        });

        resolve = TestBed.inject(StudentExamResolve);
        studentExamService = TestBed.inject(StudentExamService);
    });

    afterEach(() => vi.restoreAllMocks());

    it('should fetch the student exam if courseId, examId and studentExamId are given', async () => {
        const response = { status: 200, body: { maxPoints: 10, studentExam: { id: 1 } } as StudentExamWithGradeDTO };
        const findSpy = vi.spyOn(studentExamService, 'find').mockReturnValue(of(new HttpResponse(response)));
        const examObservable = resolve.resolve({
            params: {
                courseId: 1,
                examId: 2,
                studentExamId: 3,
            },
        } as any as ActivatedRouteSnapshot);

        let receivedExamWithGrade: StudentExamWithGradeDTO | undefined = undefined;
        examObservable.subscribe((examWithGrade) => (receivedExamWithGrade = examWithGrade));
        await Promise.resolve();

        expect(findSpy).toHaveBeenCalledOnce();
        expect(findSpy).toHaveBeenCalledWith(1, 2, 3);
        expect(receivedExamWithGrade!.maxPoints).toBe(10);
        expect(receivedExamWithGrade!.studentExam).toEqual({ id: 1 });
    });

    it('should create a new student exam if courseId and/or examId and/or studentExamId are not given', async () => {
        const findSpy = vi.spyOn(studentExamService, 'find');
        const examObservable = resolve.resolve({
            params: {},
        } as any as ActivatedRouteSnapshot);

        let receivedExam = undefined;
        examObservable.subscribe((exam) => (receivedExam = exam));
        await Promise.resolve();

        expect(findSpy).not.toHaveBeenCalled();
        expect(receivedExam).toEqual(new StudentExamWithGradeDTO());
    });
});
