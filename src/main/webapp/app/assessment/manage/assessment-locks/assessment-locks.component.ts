import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { Component, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { FileUploadAssessmentService } from 'app/fileupload/manage/assess/file-upload-assessment.service';
import { TranslateService } from '@ngx-translate/core';
import { Submission } from 'app/exercise/shared/entities/submission/submission.model';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { Observable, combineLatest } from 'rxjs';
import { map } from 'rxjs/operators';
import { Course } from 'app/course/shared/entities/course.model';
import { Exercise, getIcon, getIconTooltip } from 'app/exercise/shared/entities/exercise/exercise.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { ModelingAssessmentService } from 'app/modeling/manage/assess/modeling-assessment.service';
import { TextAssessmentService } from 'app/text/manage/assess/service/text-assessment.service';
import { ProgrammingAssessmentManualResultService } from 'app/programming/manage/assess/manual-result/programming-assessment-manual-result.service';
import { ExamManagementService } from 'app/exam/manage/services/exam-management.service';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faFolderOpen } from '@fortawesome/free-solid-svg-icons/faFolderOpen';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { getLinkToSubmissionAssessment } from 'app/foundation/util/navigation.utils';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { SubmissionExerciseType } from 'app/exercise/shared/entities/submission/submission-exercise-type.model';

@Component({
    selector: 'jhi-assessment-locks',
    templateUrl: './assessment-locks.component.html',
    imports: [
        TranslateDirective,
        FaIconComponent,
        TumAetUiTooltipDirective,
        RouterLink,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        TumAetUiButtonDirective,
        TumAetUiTableDirective,
        TumAetUiTableLayoutComponent,
    ],
})
export class AssessmentLocksComponent implements OnInit {
    private route = inject(ActivatedRoute);
    private alertService = inject(AlertService);
    private modelingAssessmentService = inject(ModelingAssessmentService);
    private textAssessmentService = inject(TextAssessmentService);
    private fileUploadAssessmentService = inject(FileUploadAssessmentService);
    private programmingAssessmentService = inject(ProgrammingAssessmentManualResultService);
    private courseService = inject(CourseManagementService);
    private examManagementService = inject(ExamManagementService);

    course?: Course;
    readonly courseId = signal<number>(undefined!);
    tutorId!: number; // set in ngOnInit() from route query params
    examId?: number;
    readonly showAll = signal(false);
    exercises: Exercise[] = [];

    // Locked submissions load asynchronously and the exam branch flips showAll — signals so they render under zoneless.
    readonly submissions = signal<Submission[]>([]);

    private cancelConfirmationText!: string; // set in constructor from a translation lookup before any assessment can be cancelled

    getIcon = getIcon;
    getIconTooltip = getIconTooltip;

    // Icons
    faBan = faBan;
    faFolderOpen = faFolderOpen;

    constructor() {
        const translateService = inject(TranslateService);
        translateService.get('artemisApp.assessment.messages.confirmCancel').subscribe((text) => (this.cancelConfirmationText = text));
    }

    public ngOnInit() {
        combineLatest([this.route.params, this.route.queryParams]).subscribe(([params, queryParams]) => {
            this.courseId.set(Number(params['courseId']));
            this.examId = Number(params['examId']);
            this.tutorId = Number(queryParams['tutorId']);

            this.getAllLockedSubmissions();
        });
    }

    /**
     * Get all locked submissions for course and user.
     */
    getAllLockedSubmissions() {
        let lockedSubmissionsObservable: Observable<Submission[]>;
        if (this.examId) {
            lockedSubmissionsObservable = this.examManagementService.findAllLockedSubmissionsOfExam(this.courseId(), this.examId);
            this.showAll.set(true);
        } else {
            lockedSubmissionsObservable = this.courseService.findAllLockedSubmissionsOfCourse(this.courseId()).pipe(map((response) => response.body ?? []));
        }
        lockedSubmissionsObservable.subscribe({
            next: (lockedSubmissions) => {
                this.submissions.update((submissions) => [...submissions, ...lockedSubmissions]);
            },
            error: (response: string) => this.onError(response),
        });
    }

    getAssessmentLink(submission: Submission): string[] {
        const exercise = submission.participation!.exercise!;
        return getLinkToSubmissionAssessment(exercise.type!, this.courseId(), exercise.id!, submission.participation?.id, submission.id!, this.examId, exercise.exerciseGroup?.id);
    }

    /**
     * Cancel the current assessment.
     * @param canceledSubmission submission
     */
    cancelAssessment(canceledSubmission: Submission) {
        const confirmCancel = window.confirm(this.cancelConfirmationText);
        if (confirmCancel) {
            switch (canceledSubmission.submissionExerciseType) {
                case SubmissionExerciseType.MODELING:
                    this.modelingAssessmentService.cancelAssessment(canceledSubmission.id!).subscribe();
                    break;
                case SubmissionExerciseType.TEXT:
                    if (canceledSubmission.participation?.exercise?.id) {
                        this.textAssessmentService.cancelAssessment(canceledSubmission.participation.id!, canceledSubmission.id!).subscribe();
                    }
                    break;
                case SubmissionExerciseType.FILE_UPLOAD:
                    this.fileUploadAssessmentService.cancelAssessment(canceledSubmission.id!).subscribe();
                    break;
                case SubmissionExerciseType.PROGRAMMING:
                    this.programmingAssessmentService.cancelAssessment(canceledSubmission.id!).subscribe();
                    break;
                default:
                    break;
            }
            this.submissions.set(this.submissions().filter((submission) => submission !== canceledSubmission));
        }
    }

    /**
     * Pass on an error to the browser console and the alertService.
     * @param error
     */
    private onError(error: string) {
        this.alertService.error(error);
    }
}
