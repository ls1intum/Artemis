import { TestBed } from '@angular/core/testing';
import { StudentExamService } from 'app/exam/manage/student-exams/student-exam.service';
import { AccountService } from 'app/core/auth/account.service';
import { HttpClient, HttpResponse, provideHttpClient } from '@angular/common/http';
import { of } from 'rxjs';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { StudentExamWithGradeDTO } from 'app/exam/manage/exam-scores/exam-score-dtos.model';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Course } from 'app/course/shared/entities/course.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { Exercise, getCourseFromExercise } from 'app/exercise/shared/entities/exercise/exercise.model';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
describe('Student Exam Service', () => {
    let httpClient: any;
    let httpClientPutSpy: any;
    let service: StudentExamService;
    let accountService: AccountService;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                {
                    provide: AccountService,
                    useValue: {
                        setAccessRightsForCourse: vi.fn(),
                    },
                },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        });

        service = TestBed.inject(StudentExamService);
        accountService = TestBed.inject(AccountService);
        httpClient = TestBed.inject(HttpClient);
        httpClientPutSpy = vi.spyOn(httpClient, 'put');
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should connect the exercises of a found student exam with its exam, so that their course is known', () => {
        const course = { id: 1, accuracyOfScores: 2 } as Course;
        const exam = { id: 2, course } as Exam;
        // the server sends the exercise group without its exam
        const exercise = { id: 4, exerciseGroup: { id: 5, title: 'Group', isMandatory: true } } as Exercise;
        const studentExam = { id: 3, exam, exercises: [exercise] } as StudentExam;
        vi.spyOn(httpClient, 'get').mockReturnValue(of(new HttpResponse({ body: { studentExam } as StudentExamWithGradeDTO })));

        let found: StudentExamWithGradeDTO | null = null;
        service.find(1, 2, 3).subscribe((response) => (found = response.body));

        const foundExercise = found!.studentExam!.exercises![0];
        expect(foundExercise).toBe(exercise);
        expect(getCourseFromExercise(foundExercise)).toBe(course);
        expect(foundExercise.exerciseGroup).toEqual(expect.objectContaining({ id: 5, title: 'Group', isMandatory: true, exam }));
        expect(accountService.setAccessRightsForCourse).toHaveBeenCalledWith(course);
    });

    it('should call correct url if toggling submitted state and unsubmit is false', () => {
        service.toggleSubmittedState(1, 2, 3, false);
        expect(httpClientPutSpy).toHaveBeenCalledOnce();
        expect(httpClientPutSpy.mock.calls[0]).toHaveLength(3);
        expect(httpClientPutSpy.mock.calls[0][0]).toContain('toggle-to-submitted');
    });

    it('should call correct url if toggling submitted state and unsubmit is true', () => {
        service.toggleSubmittedState(1, 2, 3, true);
        expect(httpClientPutSpy).toHaveBeenCalledOnce();
        expect(httpClientPutSpy.mock.calls[0]).toHaveLength(3);
        expect(httpClientPutSpy.mock.calls[0][0]).toContain('toggle-to-unsubmitted');
    });

    it.each([
        {
            exam: {
                course: {
                    id: 1,
                },
            },
        },
        {
            exam: {
                course: undefined,
            },
        },
        {
            exam: undefined,
        },
        undefined,
    ] as StudentExam[])('should fetch and process an exam correctly on find and updateWorkingTime', (payloadExam) => {
        const findResponse = new HttpResponse<StudentExamWithGradeDTO>({ body: { studentExam: payloadExam } as StudentExamWithGradeDTO });
        const getSpy = vi.spyOn(httpClient, 'get').mockReturnValue(of(findResponse));

        let returnedExam;
        service.find(1, 2, 3).subscribe((result) => (returnedExam = result));

        expect(getSpy).toHaveBeenCalledOnce();
        expect(getSpy).toHaveBeenCalledWith(`api/exam/courses/1/exams/2/student-exams/3`, { observe: 'response' });
        expect(returnedExam).toBe(findResponse);
        expect(accountService.setAccessRightsForCourse).toHaveBeenCalledTimes(payloadExam?.exam?.course ? 1 : 0);

        const updateResponse = new HttpResponse<StudentExam>({ body: payloadExam });
        const patchSpy = vi.spyOn(httpClient, 'patch').mockReturnValue(of(updateResponse));
        service.updateWorkingTime(1, 2, 3, 10).subscribe((result) => (returnedExam = result));

        expect(patchSpy).toHaveBeenCalledOnce();
        expect(patchSpy).toHaveBeenCalledWith(`api/exam/courses/1/exams/2/student-exams/3/working-time`, 10, { observe: 'response' });
        expect(returnedExam).toBe(updateResponse);
        expect(accountService.setAccessRightsForCourse).toHaveBeenCalledTimes(payloadExam?.exam?.course ? 2 : 0);
    });

    it('should give the exercises of a found student exam the access rights of the course of the exam', () => {
        vi.mocked(accountService.setAccessRightsForCourse).mockImplementation((course: Course) => {
            course.isAtLeastTutor = true;
            course.isAtLeastEditor = true;
            course.isAtLeastInstructor = true;
        });
        // The exercises of a student exam reference neither their course nor their exam.
        const exercise = { id: 5, exerciseGroup: { id: 4 } } as Exercise;
        const studentExam = { exam: { course: { id: 1 } }, exercises: [exercise] } as StudentExam;
        vi.spyOn(httpClient, 'get').mockReturnValue(of(new HttpResponse<StudentExamWithGradeDTO>({ body: { studentExam } as StudentExamWithGradeDTO })));

        service.find(1, 2, 3).subscribe();

        expect(exercise.isAtLeastTutor).toBe(true);
        expect(exercise.isAtLeastEditor).toBe(true);
        expect(exercise.isAtLeastInstructor).toBe(true);
    });
});
