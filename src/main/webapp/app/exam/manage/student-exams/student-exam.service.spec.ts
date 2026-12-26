import { TestBed } from '@angular/core/testing';
import { StudentExamService } from 'app/exam/manage/student-exams/student-exam.service';
import { AccountService } from 'app/core/auth/account.service';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { StudentExamWithGradeDTO } from 'app/exam/manage/exam-scores/exam-score-dtos.model';
import { Course } from 'app/course/shared/entities/course.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { Exercise, getCourseFromExercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

describe('Student Exam Service', () => {
    let httpMock: HttpTestingController;
    let service: StudentExamService;
    let accountService: AccountService;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [{ provide: AccountService, useValue: { setAccessRightsForCourse: vi.fn() } }, provideHttpClient(), provideHttpClientTesting()],
        });

        service = TestBed.inject(StudentExamService);
        accountService = TestBed.inject(AccountService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
        vi.restoreAllMocks();
    });

    it('should connect the exercises of a found student exam with its exam, so that their course is known', () => {
        const course = { id: 1, accuracyOfScores: 2 } as Course;
        const exam = { id: 2, course } as Exam;
        // the server sends the exercise group without its exam
        const exercise = { id: 4, exerciseGroup: { id: 5, title: 'Group', isMandatory: true } } as Exercise;
        const studentExam = { id: 3, exam, exercises: [exercise] } as StudentExam;

        let found: StudentExamWithGradeDTO | undefined;
        service.find(1, 2, 3).subscribe((result) => (found = result));
        httpMock.expectOne('/api/exam/courses/1/exams/2/student-exams/3').flush({ studentExam } as StudentExamWithGradeDTO);

        const foundExercise = found!.studentExam!.exercises![0];
        expect(getCourseFromExercise(foundExercise)).toEqual(course);
        expect(foundExercise.exerciseGroup).toEqual(expect.objectContaining({ id: 5, title: 'Group', isMandatory: true, exam: expect.objectContaining({ id: 2 }) }));
        expect(accountService.setAccessRightsForCourse).toHaveBeenCalledWith(expect.objectContaining({ id: 1 }));
    });

    it.each([{ exam: { course: { id: 1 } } }, { exam: { course: undefined } }, { exam: undefined }, undefined])(
        'should fetch and process an exam correctly on find and updateWorkingTime',
        (payloadStudentExam) => {
            let found: unknown;
            service.find(1, 2, 3).subscribe((result) => (found = result));

            const getRequest = httpMock.expectOne('/api/exam/courses/1/exams/2/student-exams/3');
            expect(getRequest.request.method).toBe('GET');
            const findBody = { studentExam: payloadStudentExam } as StudentExamWithGradeDTO;
            getRequest.flush(findBody);
            expect(found).toEqual(findBody);
            expect(accountService.setAccessRightsForCourse).toHaveBeenCalledTimes(payloadStudentExam?.exam?.course ? 1 : 0);

            let updated: unknown;
            service.updateWorkingTime(1, 2, 3, 10).subscribe((result) => (updated = result));

            const patchRequest = httpMock.expectOne('/api/exam/courses/1/exams/2/student-exams/3/working-time');
            expect(patchRequest.request.method).toBe('PATCH');
            expect(patchRequest.request.body).toBe(10);
            patchRequest.flush(payloadStudentExam ?? {});
            expect(updated).toEqual(payloadStudentExam ?? {});
            expect(accountService.setAccessRightsForCourse).toHaveBeenCalledTimes(payloadStudentExam?.exam?.course ? 2 : 0);
        },
    );

    it('should give the exercises of a found student exam the access rights of the course of the exam', () => {
        vi.mocked(accountService.setAccessRightsForCourse).mockImplementation((course: Course) => {
            course.isAtLeastTutor = true;
            course.isAtLeastEditor = true;
            course.isAtLeastInstructor = true;
        });
        // The exercises of a student exam reference neither their course nor their exam.
        const studentExam = { exam: { course: { id: 1 } }, exercises: [{ id: 5, exerciseGroup: { id: 4 } } as Exercise] } as StudentExam;

        let found: StudentExamWithGradeDTO | undefined;
        service.find(1, 2, 3).subscribe((result) => (found = result));
        httpMock.expectOne('/api/exam/courses/1/exams/2/student-exams/3').flush({ studentExam } as StudentExamWithGradeDTO);

        const exercise = found?.studentExam?.exercises?.[0];
        expect(exercise?.isAtLeastTutor).toBe(true);
        expect(exercise?.isAtLeastEditor).toBe(true);
        expect(exercise?.isAtLeastInstructor).toBe(true);
    });
});
