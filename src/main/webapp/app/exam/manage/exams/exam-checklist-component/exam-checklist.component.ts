import { ExamConductionCountsState } from './exam-conduction-counts-state';
import { Component, OnDestroy, OnInit, effect, inject, input, signal } from '@angular/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { isActingAsPracticeExam, isRealExam } from 'app/exam/overview/exam.utils';
import { ExamChecklist } from 'app/exam/shared/entities/exam-checklist.model';
import { faChartBar } from '@fortawesome/free-solid-svg-icons/faChartBar';
import { faEye } from '@fortawesome/free-solid-svg-icons/faEye';
import { faHeartBroken } from '@fortawesome/free-solid-svg-icons/faHeartBroken';
import { faListAlt } from '@fortawesome/free-solid-svg-icons/faListAlt';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { faThList } from '@fortawesome/free-solid-svg-icons/faThList';
import { faUser } from '@fortawesome/free-solid-svg-icons/faUser';
import { faWrench } from '@fortawesome/free-solid-svg-icons/faWrench';
import { ExamChecklistService } from 'app/exam/manage/exams/exam-checklist-component/exam-checklist.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { ExamManagementService } from 'app/exam/manage/services/exam-management.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { HttpErrorResponse } from '@angular/common/http';
import dayjs from 'dayjs/esm';
import { StudentExamService } from 'app/exam/manage/student-exams/student-exam.service';
import { Subject, Subscription } from 'rxjs';
import { captureException } from 'app/core/error-reporting/capture-exception';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ChecklistCheckComponent } from 'app/shared-ui/components/checklist-check/checklist-check.component';
import { ExamChecklistExerciseGroupTableComponent } from './exam-checklist-exercisegroup-table/exam-checklist-exercisegroup-table.component';
import { RouterLink } from '@angular/router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ProgressBarComponent } from 'app/exercise/dashboards/tutor-participation-graph/progress-bar/progress-bar.component';
import { ExamEditWorkingTimeComponent } from './exam-edit-workingtime-dialog/exam-edit-working-time.component';
import { ExamLiveAnnouncementCreateButtonComponent } from './exam-announcement-dialog/exam-live-announcement-create-button.component';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MODULE_FEATURE_PLAGIARISM, MODULE_FEATURE_TEXT } from 'app/app.constants';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { FeatureOverlayComponent } from 'app/shared-ui/components/feature-overlay/feature-overlay.component';

@Component({
    selector: 'jhi-exam-checklist',
    templateUrl: './exam-checklist.component.html',
    imports: [
        TranslateDirective,
        ChecklistCheckComponent,
        ExamChecklistExerciseGroupTableComponent,
        RouterLink,
        FaIconComponent,
        ProgressBarComponent,
        ExamEditWorkingTimeComponent,
        ExamLiveAnnouncementCreateButtonComponent,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        HelpIconComponent,
        TumAetUiButtonDirective,
        TumAetUiTableDirective,
        FeatureOverlayComponent,
    ],
})
export class ExamChecklistComponent implements OnInit, OnDestroy {
    private examChecklistService = inject(ExamChecklistService);
    private websocketService = inject(WebsocketService);
    private examManagementService = inject(ExamManagementService);
    private alertService = inject(AlertService);
    private studentExamService = inject(StudentExamService);
    private profileService = inject(ProfileService);

    exam = input.required<Exam>();
    getExamRoutesByIdentifier = input.required<(identifier: string) => (string | number | undefined)[]>();

    constructor() {
        effect(() => {
            this.updateChecklistState();
        });
    }
    private longestWorkingTimeSub: Subscription | undefined = undefined;

    readonly examChecklist = signal<ExamChecklist | undefined>(undefined);
    isLoading = false;
    readonly pointsExercisesEqual = signal(false);
    readonly allExamsGenerated = signal(false);
    readonly allGroupsContainExercise = signal(false);
    readonly totalPoints = signal(false);
    readonly hasOptionalExercises = signal(false);
    readonly countMandatoryExercises = signal(0);
    // when it is a practice exam or a practice exam with a supervised session and the supervised session is over
    readonly isActingAsPracticeExam = signal<boolean>(undefined!);
    readonly isRealExam = signal<boolean>(undefined!);
    readonly isEvaluatingQuizExercises = signal(false);
    readonly isAssessingUnsubmittedExams = signal(false);
    readonly existsUnfinishedAssessments = signal(false);
    readonly existsUnassessedQuizzes = signal(false);
    readonly existsUnsubmittedExercises = signal(false);
    readonly isExamOver = signal(false);
    longestWorkingTime?: number;

    private readonly conductionCounts = new ExamConductionCountsState((exam) => this.examChecklistService.getExamConductionCounts(exam));
    readonly numberOfSubmitted = this.conductionCounts.numberOfSubmitted;
    readonly numberOfStarted = this.conductionCounts.numberOfStarted;
    readonly numberOfGeneratedStudentExams = this.conductionCounts.numberOfGeneratedStudentExams;

    readonly disabledExercises = signal<Exercise[]>([]);
    readonly plagiarismEnabled = signal(false);

    // Icons
    faEye = faEye;
    faHeartBroken = faHeartBroken;
    faWrench = faWrench;
    faUser = faUser;
    faListAlt = faListAlt;
    faThList = faThList;
    faSpinner = faSpinner;
    faChartBar = faChartBar;

    private dialogErrorSource = new Subject<string>();
    dialogError$ = this.dialogErrorSource.asObservable();
    private submittedSubscription?: Subscription;
    private startedSubscription?: Subscription;
    private statisticsSubscription?: Subscription;

    ngOnInit() {
        const exam = this.exam();
        if (exam?.course?.id && exam?.id) {
            this.longestWorkingTimeSub = this.studentExamService.getLongestWorkingTimeForExam(exam.course.id, exam.id).subscribe((res) => {
                this.longestWorkingTime = res;
                this.calculateIsExamOver();
            });
        }
        this.plagiarismEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_PLAGIARISM));
        const profileInfo = this.profileService.getProfileInfo();
        this.disabledExercises.set(
            this.exam()
                .exerciseGroups?.flatMap((group) => group.exercises)
                .filter((exercise) => exercise !== undefined)
                .filter((exercise) => !this.isExerciseTypeEnabled(profileInfo.activeModuleFeatures, exercise?.type)) ?? [],
        );
    }

    private updateChecklistState() {
        this.isActingAsPracticeExam.set(isActingAsPracticeExam(this.exam()));
        this.isRealExam.set(isRealExam(this.exam()));
        this.pointsExercisesEqual.set(this.examChecklistService.checkPointsExercisesEqual(this.exam()));
        this.totalPoints.set(this.examChecklistService.checkTotalPointsMandatory(this.pointsExercisesEqual(), this.exam()));
        this.allGroupsContainExercise.set(this.examChecklistService.checkEachGroupContainsExercise(this.exam()));
        this.countMandatoryExercises.set(this.exam().exerciseGroups?.filter((group) => group.isMandatory)?.length ?? 0);
        this.hasOptionalExercises.set(this.countMandatoryExercises() < (this.exam().exerciseGroups?.length ?? 0));
        const exam = this.exam();
        this.statisticsSubscription?.unsubscribe();
        this.submittedSubscription?.unsubscribe();
        this.startedSubscription?.unsubscribe();
        this.conductionCounts.reset(exam);
        this.submittedSubscription = this.websocketService.subscribe<void>(this.examChecklistService.getSubmittedTopic(exam)).subscribe(() => this.conductionCounts.submitted());
        this.startedSubscription = this.websocketService.subscribe<void>(this.examChecklistService.getStartedTopic(exam)).subscribe(() => this.conductionCounts.started());
        this.statisticsSubscription = this.examChecklistService.getExamStatistics(exam).subscribe({
            next: (examStats) => {
                if (this.exam() !== exam) {
                    return;
                }
                this.examChecklist.set(examStats);
                this.allExamsGenerated.set(!!exam.numberOfExamUsers && exam.numberOfExamUsers > 0 && this.examChecklistService.checkAllExamsGenerated(exam, examStats));
                this.conductionCounts.initialize(examStats);
                if (this.isExamOver()) {
                    if (examStats.numberOfTotalExamAssessmentsFinishedByCorrectionRound !== undefined) {
                        const lastAssessmentFinished = examStats.numberOfTotalExamAssessmentsFinishedByCorrectionRound.last();
                        this.existsUnfinishedAssessments.set(lastAssessmentFinished !== examStats.numberOfTotalParticipationsForAssessment);
                    }
                }
                this.existsUnassessedQuizzes.set(examStats.existsUnassessedQuizzes);
                this.existsUnsubmittedExercises.set(examStats.existsUnsubmittedExercises);
            },
            error: () => this.conductionCounts.initialize(),
        });
    }

    ngOnDestroy(): void {
        this.submittedSubscription?.unsubscribe();
        this.startedSubscription?.unsubscribe();
        this.statisticsSubscription?.unsubscribe();
        this.conductionCounts.destroy();
        if (this.longestWorkingTimeSub) {
            this.longestWorkingTimeSub.unsubscribe();
        }
    }

    /**
     * Evaluates all the quiz exercises that belong to the exam
     */
    evaluateQuizExercises() {
        this.isEvaluatingQuizExercises.set(true);
        const exam = this.exam();
        if (exam.course?.id && exam.id) {
            this.examManagementService.evaluateQuizExercises(exam.course.id, exam.id).subscribe({
                next: (res) => {
                    this.alertService.success('artemisApp.studentExams.evaluateQuizExerciseSuccess', { number: res?.body });
                    this.existsUnassessedQuizzes.set(false);
                    this.isEvaluatingQuizExercises.set(false);
                },
                error: (error: HttpErrorResponse) => {
                    this.dialogErrorSource.next(error.message);
                    this.alertService.error('artemisApp.studentExams.evaluateQuizExerciseFailure');
                    this.isEvaluatingQuizExercises.set(false);
                },
            });
        } else {
            captureException(new Error(`Quiz exercises could not be evaluated due to missing course ID or exam ID`));
        }
    }

    /**
     * Evaluates all the unsubmitted Text and Modelling submissions to 0
     */
    assessUnsubmittedExamModelingAndTextParticipations() {
        this.isAssessingUnsubmittedExams.set(true);
        const exam = this.exam();
        if (exam.course?.id && exam.id) {
            this.examManagementService.assessUnsubmittedExamModelingAndTextParticipations(exam.course.id, exam.id).subscribe({
                next: (res) => {
                    this.alertService.success('artemisApp.studentExams.assessUnsubmittedStudentExamsSuccess', { number: res?.body });
                    this.existsUnsubmittedExercises.set(false);
                    this.isAssessingUnsubmittedExams.set(false);
                },
                error: (error: HttpErrorResponse) => {
                    this.dialogErrorSource.next(error.message);
                    this.alertService.error('artemisApp.studentExams.assessUnsubmittedStudentExamsFailure');
                    this.isAssessingUnsubmittedExams.set(false);
                },
            });
        } else {
            captureException(new Error(`Unsubmitted exercises could not be evaluated due to missing course ID or exam ID`));
        }
    }

    calculateIsExamOver() {
        if (this.longestWorkingTime && this.exam()) {
            const startDate = dayjs(this.exam().startDate);
            let endDate = startDate.add(this.longestWorkingTime, 'seconds');
            if (this.exam().gracePeriod) {
                endDate = endDate.add(this.exam().gracePeriod!, 'seconds');
            }
            this.isExamOver.set(endDate.isBefore(dayjs()));
        }
    }

    private isExerciseTypeEnabled(activeModuleFeatures: string[], exerciseType?: ExerciseType) {
        switch (exerciseType) {
            case ExerciseType.TEXT:
                return activeModuleFeatures.includes(MODULE_FEATURE_TEXT);
            // For now, all exercises are enabled by default
            default:
                return true;
        }
    }
}
