import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { Component, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { StudentExamApi } from 'app/openapi/api/student-exam-api';
import { Subscription, forkJoin } from 'rxjs';
import { tap } from 'rxjs/operators';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { Course } from 'app/course/shared/entities/course.model';
import { ExamManagementService } from 'app/exam/manage/services/exam-management.service';
import { ExamApi } from 'app/openapi/api/exam-api';
import { AlertService } from 'app/foundation/service/alert.service';
import { HttpErrorResponse } from '@angular/common/http';
import { Exam } from 'app/exam/shared/entities/exam.model';
import dayjs from 'dayjs/esm';
import { AccountService } from 'app/core/auth/account.service';
import { onError } from 'app/foundation/util/global.utils';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { faClipboardCheck } from '@fortawesome/free-solid-svg-icons/faClipboardCheck';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { faUserCheck } from '@fortawesome/free-solid-svg-icons/faUserCheck';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';

@Component({
    selector: 'jhi-exam-assessment-buttons',
    templateUrl: './exam-assessment-buttons.component.html',
    imports: [FaIconComponent, TranslateDirective, TumAetUiButtonDirective],
})
export class ExamAssessmentButtonsComponent implements OnInit {
    private route = inject(ActivatedRoute);
    private examManagementService = inject(ExamManagementService);
    private examApi = inject(ExamApi);
    private studentExamApi = inject(StudentExamApi);
    private courseService = inject(CourseManagementService);
    private alertService = inject(AlertService);
    private accountService = inject(AccountService);
    private artemisTranslatePipe = inject(ArtemisTranslatePipe);

    readonly courseId = signal<number>(undefined!);
    readonly examId = signal<number>(undefined!);
    studentExams: StudentExam[] = [];
    // Async-loaded, template-bound state — signals so writes schedule change detection under zoneless (no markForCheck).
    readonly course = signal<Course | undefined>(undefined);
    readonly exam = signal<Exam | undefined>(undefined);

    paramSub?: Subscription;
    readonly isLoading = signal(false);
    readonly isEvaluatingQuizExercises = signal(false);
    readonly isAssessingUnsubmittedExams = signal(false);
    readonly isExamOver = signal(false);
    readonly longestWorkingTime = signal<number | undefined>(undefined);
    readonly isAdmin = signal(false);

    // icons
    faClipboardCheck = faClipboardCheck;
    faSpinner = faSpinner;
    faUserCheck = faUserCheck;
    /**
     * Initialize the courseId and examId
     */
    ngOnInit(): void {
        this.courseId.set(Number(this.route.snapshot.paramMap.get('courseId')));
        this.examId.set(Number(this.route.snapshot.paramMap.get('examId')));
        this.loadAll();
    }

    private loadAll() {
        this.isLoading.set(true);
        this.paramSub = this.route.params.subscribe(() => {
            this.isAdmin.set(this.accountService.isAdmin());
            this.courseService.findForManagement(this.courseId()).subscribe((courseResponse) => {
                this.course.set(courseResponse.body!);
            });

            /*
            Prepare workingTimeObservable to perform the following on subscribe:
            - set the longestWorkingTime
            - trigger (re)calculation of whether the exam is over
             */
            const workingTimeObservable = this.studentExamApi.getLongestWorkingTimeForExam(this.courseId(), this.examId()).pipe(
                tap((value) => {
                    this.longestWorkingTime.set(value);
                    this.calculateIsExamOver();
                }),
            );

            /*
            Prepare examObservable to perform the following on subscribe:
            - set the exam
            - trigger (re)calculation of whether the exam is over
             */
            const examObservable = this.examManagementService.find(this.courseId(), this.examId(), true).pipe(
                tap((exam) => {
                    this.exam.set(exam);
                    this.calculateIsExamOver();
                }),
            );

            // Calculate hasStudentsWithoutExam only when both observables emitted
            forkJoin([workingTimeObservable, examObservable]).subscribe(() => {
                this.isLoading.set(false);
            });
        });
    }

    /**
     * Evaluates all the quiz exercises that belong to the exam
     */
    evaluateQuizExercises() {
        this.isEvaluatingQuizExercises.set(true);
        this.examApi.evaluateQuizExercises(this.courseId(), this.examId()).subscribe({
            next: (evaluatedExercises) => {
                this.alertService.success('artemisApp.studentExams.evaluateQuizExerciseSuccess', { number: evaluatedExercises });
                this.isEvaluatingQuizExercises.set(false);
            },
            error: (err: HttpErrorResponse) => {
                this.handleError('artemisApp.studentExams.evaluateQuizExerciseFailure', err);
                this.isEvaluatingQuizExercises.set(false);
            },
        });
    }

    assessUnsubmittedExamModelingAndTextParticipations() {
        this.isAssessingUnsubmittedExams.set(true);
        this.studentExamApi.assessUnsubmittedStudentExamsAndEmptySubmissions(this.courseId(), this.examId()).subscribe({
            next: () => {
                this.alertService.success('artemisApp.studentExams.assessUnsubmittedStudentExamsSuccess');
                this.isAssessingUnsubmittedExams.set(false);
            },
            error: (err: HttpErrorResponse) => {
                this.handleError('artemisApp.studentExams.assessUnsubmittedStudentExamsFailure', err);
                this.isAssessingUnsubmittedExams.set(false);
            },
        });
    }

    /**
     * Shows the translated error message if an error key is available in the error response. Otherwise it defaults to the generic alert.
     * @param translationString the string identifier in the translation service for the text. This is ignored if the response does not contain an error message or error key.
     * @param err the error response
     */
    private handleError(translationString: string, err: HttpErrorResponse) {
        let errorDetail;
        if (err?.error && err.error.errorKey) {
            errorDetail = this.artemisTranslatePipe.transform(err.error.errorKey);
        } else {
            errorDetail = err?.error?.message;
        }
        if (errorDetail) {
            this.alertService.error(translationString, { message: errorDetail });
        } else {
            // Sometimes the response does not have an error field, so we default to generic error handling
            onError(this.alertService, err);
        }
    }

    calculateIsExamOver() {
        const longestWorkingTime = this.longestWorkingTime();
        const exam = this.exam();
        if (longestWorkingTime && exam) {
            const startDate = dayjs(exam.startDate);
            let endDate = startDate.add(longestWorkingTime, 'seconds');
            if (exam.gracePeriod) {
                endDate = endDate.add(exam.gracePeriod, 'seconds');
            }
            this.isExamOver.set(endDate.isBefore(dayjs()));
        }
    }
}
