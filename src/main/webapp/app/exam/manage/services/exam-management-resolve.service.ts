import { StudentExamService } from 'app/exam/manage/student-exams/student-exam.service';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExamManagementService } from 'app/exam/manage/services/exam-management.service';
import { Service, inject } from '@angular/core';
import { ActivatedRouteSnapshot, Resolve } from '@angular/router';
import { Observable, filter, map, of } from 'rxjs';
import { HttpResponse } from '@angular/common/http';
import { StudentExamWithGradeDTO } from 'app/exam/manage/exam-scores/exam-score-dtos.model';
import { Course } from 'app/course/shared/entities/course.model';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { catchError } from 'rxjs/operators';

@Service()
export class CourseResolve implements Resolve<Course | null> {
    private courseManagementService = inject(CourseManagementService);

    resolve(route: ActivatedRouteSnapshot): Observable<Course | null> {
        const courseId = route.params['courseId'];

        if (courseId) {
            return this.courseManagementService.findForManagement(courseId).pipe(
                map((response) => response.body),
                catchError(() => of(null)),
            );
        }

        return of(null);
    }
}

@Service()
export class ExamResolve implements Resolve<Exam> {
    private examManagementService = inject(ExamManagementService);

    /**
     * Loads the exam for editing or import, or initializes a new exam with the available text templates.
     * The new exam form keeps its built-in defaults if loading the templates fails.
     * @param route Contains the information about the route to be resolved
     */
    resolve(route: ActivatedRouteSnapshot): Observable<Exam> {
        const courseId = route.params['courseId'] ? route.params['courseId'] : undefined;
        const examId = route.params['examId'] ? route.params['examId'] : undefined;
        const withExerciseGroups = route.data['requestOptions'] ? route.data['requestOptions'].withExerciseGroups : false;
        const isImport = route.data['requestOptions']?.forImport ?? false;
        if (isImport && examId) {
            // When importing an exam, the courseId cannot be used, as the exam.course.id may deviate from the target course id
            // Additionally, the exercises are needed to select the exercises, that should be imported alongside the exam
            return this.examManagementService.findWithExercisesAndWithoutCourseId(examId).pipe(
                filter((response: HttpResponse<Exam>) => response.ok),
                map((response: HttpResponse<Exam>) => response.body!),
            );
        } else if (courseId && examId) {
            return this.examManagementService.find(courseId, examId, withExerciseGroups).pipe(
                filter((response: HttpResponse<Exam>) => response.ok),
                map((response: HttpResponse<Exam>) => response.body!),
            );
        }
        if (!courseId) {
            return of(new Exam());
        }
        return this.examManagementService.getExamTextTemplates(courseId).pipe(
            map((templates) => {
                const exam = new Exam();
                exam.startText = templates.startText ?? exam.startText;
                exam.endText = templates.endText ?? exam.endText;
                exam.confirmationStartText = templates.confirmationStartText ?? exam.confirmationStartText;
                exam.confirmationEndText = templates.confirmationEndText ?? exam.confirmationEndText;
                return exam;
            }),
            catchError(() => of(new Exam())),
        );
    }
}

@Service()
export class StudentExamResolve implements Resolve<StudentExamWithGradeDTO> {
    private studentExamService = inject(StudentExamService);

    /**
     * Resolves the route by extracting the studentExamId and returns the student exam with that id if it exists
     * or creates a new student exam otherwise.
     * @param route Contains the information about the route to be resolved
     */
    resolve(route: ActivatedRouteSnapshot): Observable<StudentExamWithGradeDTO> {
        const courseId = route.params['courseId'] || undefined;
        const examId = route.params['examId'] || undefined;
        const studentExamId = route.params['studentExamId'] ? route.params['studentExamId'] : route.params['testRunId'];
        if (courseId && examId && studentExamId) {
            return this.studentExamService.find(courseId, examId, studentExamId).pipe(
                filter((response) => response.ok),
                map((response) => response.body!),
            );
        }
        return of(new StudentExamWithGradeDTO());
    }
}
