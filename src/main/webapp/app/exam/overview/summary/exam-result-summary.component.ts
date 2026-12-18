import { EMPTY, Observable, Subject, Subscription, catchError, defer, expand, filter, interval, map, of, retry, switchMap, take, takeWhile, tap, throwError, timer } from 'rxjs';
import { HttpErrorResponse } from '@angular/common/http';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { StudentExamService } from 'app/exam/manage/student-exams/student-exam.service';
import { Component, DestroyRef, ElementRef, OnInit, effect, inject, input, output, signal, untracked } from '@angular/core';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { Exercise, ExerciseType, IncludedInOverallScore, getIcon } from 'app/exercise/shared/entities/exercise/exercise.model';
import dayjs from 'dayjs/esm';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { isRealExam } from 'app/exam/overview/exam.utils';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { ThemeService } from 'app/core/theme/shared/theme.service';
import { ExerciseResult, StudentExamWithGradeDTO } from 'app/exam/manage/exam-scores/exam-score-dtos.model';
import { ExamParticipationService } from 'app/exam/overview/services/exam-participation.service';
import { PlagiarismCasesService } from 'app/plagiarism/shared/services/plagiarism-cases.service';
import { PlagiarismCaseInfo } from 'app/plagiarism/shared/entities/PlagiarismCaseInfo';
import { PlagiarismVerdict } from 'app/plagiarism/shared/entities/PlagiarismVerdict';
import { IconProp } from '@fortawesome/fontawesome-svg-core';
import { roundScorePercentSpecifiedByCourseSettings } from 'app/foundation/util/utils';
import { getLatestResultOfStudentParticipation } from 'app/exercise/participation/participation.utils';
import { evaluateTemplateStatus, getResultIconClass, getTextColorClass } from 'app/exercise/result/result.utils';
import { Submission, getLatestSubmissionResult } from 'app/exercise/shared/entities/submission/submission.model';
import { Participation } from 'app/exercise/shared/entities/participation/participation.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { faArrowUp } from '@fortawesome/free-solid-svg-icons/faArrowUp';
import { faEye } from '@fortawesome/free-solid-svg-icons/faEye';
import { faEyeSlash } from '@fortawesome/free-solid-svg-icons/faEyeSlash';
import { faFolderOpen } from '@fortawesome/free-solid-svg-icons/faFolderOpen';
import { faInfoCircle } from '@fortawesome/free-solid-svg-icons/faInfoCircle';
import { faPrint } from '@fortawesome/free-solid-svg-icons/faPrint';
import { captureException } from 'app/core/error-reporting/capture-exception';
import { AlertService } from 'app/foundation/service/alert.service';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { isExamResultPublished } from 'app/exam/overview/exam.utils';
import { Course } from 'app/course/shared/entities/course.model';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ExamGeneralInformationComponent } from '../general-information/exam-general-information.component';
import { ExamResultOverviewComponent } from './result-overview/exam-result-overview.component';
import { CollapsibleCardComponent } from './collapsible-card/collapsible-card.component';
import { ExamResultSummaryExerciseCardHeaderComponent } from 'app/exam/overview/summary/exercises/header/exam-result-summary-exercise-card-header.component';
import { ProgrammingExerciseExampleSolutionRepoDownloadComponent } from 'app/programming/shared/actions/example-solution-repo-download/programming-exercise-example-solution-repo-download.component';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { TextExamSummaryComponent } from 'app/exam/overview/summary/exercises/text-exam-summary/text-exam-summary.component';
import { ModelingExamSummaryComponent } from 'app/exam/overview/summary/exercises/modeling-exam-summary/modeling-exam-summary.component';
import { QuizExamSummaryComponent } from 'app/exam/overview/summary/exercises/quiz-exam-summary/quiz-exam-summary.component';
import { FileUploadExamSummaryComponent } from 'app/exam/overview/summary/exercises/file-upload-exam-summary/file-upload-exam-summary.component';
import { ComplaintsStudentViewComponent } from 'app/assessment/overview/complaints-for-students/complaints-student-view.component';
import { ProgrammingExamSummaryComponent } from 'app/exam/overview/summary/exercises/programming-exam-summary/programming-exam-summary.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ExampleSolutionComponent } from 'app/exercise/example-solution/example-solution.component';
import { ExamRequestAiFeedbackButtonComponent } from 'app/exam/overview/summary/exam-request-ai-feedback-button/exam-request-ai-feedback-button.component';
import { CourseSidebarToggleButtonComponent } from 'app/course/shared/course-sidebar-toggle-button/course-sidebar-toggle-button.component';
import { ExamExerciseHeaderComponent } from 'app/exam/overview/exercises/exam-exercise-header/exam-exercise-header.component';
import { cloneWith, deepClone } from 'app/foundation/util/deep-clone.util';

export type ResultSummaryExerciseInfo = {
    icon: IconProp;
    isCollapsed: boolean;
    achievedPoints?: number;
    achievedPercentage?: number;
    colorClass?: string;
    resultIconClass?: IconProp;

    submission?: Submission;
    participation?: Participation;
    displayExampleSolution: boolean;
    releaseTestsWithExampleSolution: boolean;
};

type StateBeforeResetting = {
    collapsedByExercise: Record<string, boolean>;
    isGradingKeyCollapsed: boolean;
    isBonusGradingKeyCollapsed: boolean;
};

/**
 * A programming result can reach the page before the grade information is able to include it: the websocket message is sent as soon as the result is saved, and the grade
 * information is read from what has been committed. The grade information is therefore asked again, with growing pauses, until it contains the result.
 */
const MAX_RELOADS_FOR_LIVE_RESULT = 4;
const LIVE_RESULT_RELOAD_DELAY_MS = 1000;
/** The grade information and the result of the websocket carry the same score; this absorbs the rounding of the server. */
const SCORE_TOLERANCE_IN_PERCENT = 0.05;

/** How long the PDF export waits for the modeling summaries to render and load their submission before it prints what is there. */
const MODELING_SUMMARY_WAIT_LIMIT_MS = 15_000;

@Component({
    selector: 'jhi-exam-participation-summary',
    templateUrl: './exam-result-summary.component.html',
    styleUrl: 'exam-result-summary.component.css',
    imports: [
        FaIconComponent,
        TranslateDirective,
        ExamGeneralInformationComponent,
        ExamResultOverviewComponent,
        CollapsibleCardComponent,
        ExamResultSummaryExerciseCardHeaderComponent,
        RouterLink,
        ProgrammingExerciseExampleSolutionRepoDownloadComponent,
        TumAetUiButtonDirective,
        TumAetUiMessageComponent,
        TumAetUiTagComponent,
        TumAetUiTooltipDirective,
        ExampleSolutionComponent,
        TextExamSummaryComponent,
        ModelingExamSummaryComponent,
        QuizExamSummaryComponent,
        FileUploadExamSummaryComponent,
        ComplaintsStudentViewComponent,
        ProgrammingExamSummaryComponent,
        ArtemisTranslatePipe,
        ExamRequestAiFeedbackButtonComponent,
        CourseSidebarToggleButtonComponent,
        ExamExerciseHeaderComponent,
    ],
})
export class ExamResultSummaryComponent implements OnInit {
    private elementRef = inject<ElementRef<HTMLElement>>(ElementRef);
    private route = inject(ActivatedRoute);
    private destroyRef = inject(DestroyRef);
    private serverDateService = inject(ArtemisServerDateService);
    private themeService = inject(ThemeService);
    private examParticipationService = inject(ExamParticipationService);
    private studentExamService = inject(StudentExamService);
    private plagiarismCasesService = inject(PlagiarismCasesService);
    private alertService = inject(AlertService);
    private participationWebsocketService = inject(ParticipationWebsocketService);

    private gradeRequest?: { studentExamId: number; subscription: Subscription };
    /** Numbers the grade requests in the order they were started, so that a response that was requested earlier never replaces one that was requested later. */
    private gradeRequestsStarted = 0;
    private latestAppliedGradeRequest = 0;
    private readonly gradeRequestNumbers = new WeakMap<StudentExamWithGradeDTO, number>();

    // make constants available to html for comparison
    readonly TEXT = ExerciseType.TEXT;
    readonly QUIZ = ExerciseType.QUIZ;
    readonly MODELING = ExerciseType.MODELING;
    readonly PROGRAMMING = ExerciseType.PROGRAMMING;
    readonly FILE_UPLOAD = ExerciseType.FILE_UPLOAD;
    readonly AssessmentType = AssessmentType;
    readonly IncludedInOverallScore = IncludedInOverallScore;
    readonly PlagiarismVerdict = PlagiarismVerdict;

    faFolderOpen = faFolderOpen;
    faInfoCircle = faInfoCircle;
    faPrint = faPrint;
    faEye = faEye;
    faEyeSlash = faEyeSlash;
    faArrowUp = faArrowUp;

    /**
     * Current student's exam.
     */
    readonly studentExam = input.required<StudentExam>();

    readonly plagiarismCaseInfos = signal<{ [exerciseId: number]: PlagiarismCaseInfo }>({});
    readonly exampleSolutionPublished = signal(false);

    private destroyed = false;

    /**
     * The newest result of each programming exercise that the student received through the websocket while the page was open, by exercise id.
     * The participation the exam was loaded with does not contain it, so everything that is derived from the participation reads it through this overlay.
     */
    private readonly liveResultsByExerciseId = new Map<number, { participationId: number; result: Result }>();
    private readonly liveResultArrived = new Subject<void>();

    constructor() {
        this.destroyRef.onDestroy(() => (this.destroyed = true));
        effect((onCleanup) => {
            const studentExam = this.studentExam();
            const instructorView = this.instructorView();
            const subscriptions = untracked(() => this.watchProgrammingResults(studentExam, instructorView));
            onCleanup(() => subscriptions.unsubscribe());
        });
        effect(() => {
            const se = this.studentExam();
            const gradeInfo = this.studentExamGradeInfoDTO();
            if (this.gradeRequest && this.gradeRequest.studentExamId !== se.id) {
                this.gradeRequest.subscription.unsubscribe();
            }
            if (gradeInfo) {
                if (gradeInfo.studentExam?.id !== undefined && gradeInfo.studentExam.id !== se.id) {
                    this.studentExamGradeInfoDTO.set(undefined);
                } else {
                    gradeInfo.studentExam = se;
                }
            }
            this.tryLoadPlagiarismCaseInfosForStudent();
        });
    }

    /**
     * Grade info for current student's exam.
     */
    readonly studentExamGradeInfoDTO = signal<StudentExamWithGradeDTO | undefined>(undefined);

    readonly isGradingKeyCollapsed = signal(true);
    readonly isBonusGradingKeyCollapsed = signal(true);

    readonly instructorView = input(false);
    readonly managementGradeInfo = input<StudentExamWithGradeDTO>();
    readonly isSidebarCollapsed = input(false);
    readonly toggleSidebar = output<void>();
    readonly refreshSummary = output<void>();

    readonly courseId = signal<number>(undefined!);

    readonly isTestRun = signal(false);
    readonly isRealExam = signal(true);

    testRunConduction = false;
    readonly practiceExamConduction = signal(false);

    readonly examWithOnlyIdAndStudentReviewPeriod = signal<Exam>(undefined!);

    readonly isBeforeStudentReviewEnd = signal(false);
    /**
     * Used to decide whether to instantiate the ComplaintInteractionComponent. We always instantiate the component if
     * the review dates are set and the review start date has passed.
     */
    readonly isAfterStudentReviewStart = signal(false);

    readonly exerciseInfos = signal<Record<number, ResultSummaryExerciseInfo>>({});

    /**
     * Passed to components with overlapping elements to ensure that the overlapping
     * elements are displayed in a different order for printing.
     */
    readonly isPrinting = signal(false);

    /**
     * Passed to components where the problem statement might be expanded or collapsed to ensure that
     * the problem statement is expanded while printing
     */
    readonly expandProblemStatement = signal(false);

    /**
     * Initialise the courseId from the current url
     */
    ngOnInit(): void {
        const studentExam = this.studentExam();
        // flags required to display test runs correctly
        this.isTestRun.set(this.route.snapshot.url[1]?.toString() === 'test-runs');
        this.isRealExam.set(isRealExam(studentExam.exam));
        this.testRunConduction = this.isTestRun() && this.route.snapshot.url[3]?.toString() === 'conduction';
        this.practiceExamConduction.set(!this.isRealExam() && !studentExam.submitted);
        this.courseId.set(Number(this.route.snapshot?.paramMap?.get('courseId') || this.route.parent?.parent?.snapshot.paramMap.get('courseId')));
        if (!studentExam?.id) {
            throw new Error('studentExam.id should be present to fetch grade info');
        }
        if (!studentExam?.exam?.id) {
            throw new Error('studentExam.exam.id should be present to fetch grade info');
        }
        if (!studentExam?.user?.id) {
            throw new Error('studentExam.user.id should be present to fetch grade info');
        }

        if (this.instructorView() || (!this.isRealExam() ? studentExam.submitted : isExamResultPublished(this.isTestRun(), studentExam.exam, this.serverDateService))) {
            const suppliedGrades = this.managementGradeInfo();
            const grades = this.instructorView()
                ? suppliedGrades
                    ? of(suppliedGrades)
                    : this.studentExamService.find(this.courseId(), studentExam.exam.id, studentExam.id).pipe(map((response) => response.body!))
                : defer(() => (this.studentExam().id === studentExam.id ? this.loadGradeInfo(studentExam.exam!.id!, studentExam.id!) : EMPTY)).pipe(
                      retry({
                          delay: (error: unknown, retryCount) => {
                              if (!(error instanceof HttpErrorResponse) || (error.status !== 0 && (error.status < 500 || error.status >= 600))) {
                                  return throwError(() => error);
                              }
                              return timer(Math.min(2000 * 2 ** Math.max(0, retryCount - 3), 30000));
                          },
                      }),
                      // The HTTP interceptor reports permanent failures; they must not become an endless retry loop.
                      catchError(() => EMPTY),
                  );
            // Poll quickly at first, then back off while results stay pending or refreshes keep failing.
            let pollCount = 0;
            const subscription = grades
                .pipe(
                    expand((gradeInfo) => {
                        const pendingAutomaticResults = !this.isRealExam() && !!gradeInfo.pendingExerciseIds?.length;
                        if (this.studentExam().id !== studentExam.id || (!pendingAutomaticResults && !gradeInfo.studentResult?.gradeWithBonus?.pending)) {
                            return EMPTY;
                        }
                        const pollDelay = Math.min(2000 * 2 ** Math.max(0, pollCount++ - 2), 30000);
                        return timer(pollDelay).pipe(
                            switchMap(() => {
                                if (this.studentExam().id !== studentExam.id) {
                                    return EMPTY;
                                }
                                return this.instructorView()
                                    ? this.studentExamService.find(this.courseId(), studentExam.exam!.id!, studentExam.id!).pipe(map((response) => response.body!))
                                    : this.loadGradeInfo(studentExam.exam!.id!, studentExam.id!);
                            }),
                            // A transient refresh failure leaves the pending state visible and retries on the next interval.
                            catchError((error: unknown) =>
                                error instanceof HttpErrorResponse && error.status !== 0 && (error.status < 500 || error.status >= 600) ? EMPTY : of(gradeInfo),
                            ),
                        );
                    }),
                    takeUntilDestroyed(this.destroyRef),
                )
                .subscribe((studentExamWithGrade: StudentExamWithGradeDTO) => this.applyGradeInfo(studentExam.id!, studentExamWithGrade));
            this.gradeRequest = { studentExamId: studentExam.id, subscription };
        }
        // after the grade request exists: a result that the stream replays on subscription has to be reconciled with the grade information as well
        this.liveResultArrived
            .pipe(
                switchMap(() => this.reloadGradeInfoUntilItContainsTheLiveResults()),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe(({ studentExamId, gradeInfo }) => this.applyGradeInfo(studentExamId, gradeInfo));

        this.exampleSolutionPublished.set(!!studentExam.exam?.exampleSolutionPublicationDate && dayjs().isAfter(studentExam.exam.exampleSolutionPublicationDate));

        this.setExamWithOnlyIdAndStudentReviewPeriod();

        this.isBeforeStudentReviewEnd.set(this.getIsBeforeStudentReviewEnd());
        this.isAfterStudentReviewStart.set(this.getIsAfterStudentReviewStart());
        this.watchPublicationAndReviewDates();
    }

    /**
     * Stores freshly loaded grade information and derives everything that is shown from it. What the student collapsed or opened stays as it is.
     */
    private applyGradeInfo(studentExamId: number, studentExamWithGrade: StudentExamWithGradeDTO): void {
        if (this.studentExam().id !== studentExamId) {
            return;
        }
        const requestNumber = this.gradeRequestNumbers.get(studentExamWithGrade);
        if (requestNumber !== undefined) {
            if (requestNumber < this.latestAppliedGradeRequest) {
                // requested before the response that is shown, so it may predate a result the shown one already contains
                return;
            }
            this.latestAppliedGradeRequest = requestNumber;
        }
        studentExamWithGrade.studentExam = this.studentExam();
        this.studentExamGradeInfoDTO.set(studentExamWithGrade);
        this.refreshExerciseInfos(studentExamWithGrade);
    }

    private loadGradeInfo(examId: number, studentExamId: number): Observable<StudentExamWithGradeDTO> {
        return defer(() => {
            const requestNumber = ++this.gradeRequestsStarted;
            return this.examParticipationService
                .loadStudentExamGradeInfoForSummary(this.courseId(), examId, studentExamId)
                .pipe(tap((gradeInfo) => this.gradeRequestNumbers.set(gradeInfo, requestNumber)));
        });
    }

    private refreshExerciseInfos(studentExamWithGrade?: StudentExamWithGradeDTO): void {
        const previous = this.exerciseInfos();
        const refreshed = this.getExerciseInfos(studentExamWithGrade);
        for (const [exerciseId, info] of Object.entries(refreshed)) {
            const before = previous[Number(exerciseId)];
            if (before) {
                info.isCollapsed = before.isCollapsed;
                info.displayExampleSolution = before.displayExampleSolution;
            }
        }
        this.exerciseInfos.set(refreshed);
    }

    /** Reconcile a refreshed exam with the results already received, then listen to its current participations. */
    private watchProgrammingResults(studentExam: StudentExam, instructorView: boolean): Subscription {
        const subscriptions = new Subscription();
        const previousResults = new Map(this.liveResultsByExerciseId);
        this.liveResultsByExerciseId.clear();
        for (const exercise of studentExam.exercises ?? []) {
            const participation = exercise.studentParticipations?.[0];
            if (instructorView || exercise.type !== ExerciseType.PROGRAMMING || exercise.id === undefined || participation?.id === undefined) {
                continue;
            }
            const submission = participation.submissions?.[0];
            const previous = previousResults.get(exercise.id);
            if (previous?.participationId === participation.id && this.isNewerExamResult(previous.result, submission?.id, getLatestSubmissionResult(submission))) {
                this.liveResultsByExerciseId.set(exercise.id, previous);
            }
            subscriptions.add(this.listenForLiveProgrammingResult(exercise.id, participation.id, submission));
        }
        const gradeInfo = this.studentExamGradeInfoDTO();
        this.refreshExerciseInfos(gradeInfo?.studentExam?.id === studentExam.id ? gradeInfo : undefined);
        return subscriptions;
    }

    private listenForLiveProgrammingResult(exerciseId: number, participationId: number, loadedSubmission?: Submission): Subscription {
        return this.participationWebsocketService
            .subscribeForLatestResultOfParticipation(participationId, true)
            .pipe(
                filter(
                    (result): result is Result =>
                        !!result?.id && !!result.completionDate && (result.assessmentType !== AssessmentType.AUTOMATIC_ATHENA || result.successful === true),
                ),
            )
            .subscribe((result) => {
                const live = this.liveResultsByExerciseId.get(exerciseId)?.result;
                const current = live ?? getLatestSubmissionResult(loadedSubmission);
                if (!this.isNewerExamResult(result, live?.submission?.id ?? loadedSubmission?.id, current)) {
                    return;
                }
                this.liveResultsByExerciseId.set(exerciseId, { participationId, result });
                this.refreshExerciseInfos(this.studentExamGradeInfoDTO());
                this.liveResultArrived.next();
            });
    }

    /** The exam summary loads the newest submission and, on it, the latest completed result by completion date and then id. */
    private isNewerExamResult(result: Result, shownSubmissionId?: number, shownResult?: Result): boolean {
        const submissionId = result.submission?.id;
        if (submissionId !== undefined && shownSubmissionId !== undefined && submissionId !== shownSubmissionId) {
            return submissionId > shownSubmissionId;
        }
        if (!shownResult?.completionDate) {
            return true;
        }
        if (shownResult.id === result.id) {
            return false;
        }
        const difference = dayjs(result.completionDate).diff(shownResult.completionDate);
        return difference > 0 || (difference === 0 && (result.id ?? 0) > (shownResult.id ?? 0));
    }

    private reloadGradeInfoUntilItContainsTheLiveResults(): Observable<{ studentExamId: number; gradeInfo: StudentExamWithGradeDTO }> {
        // Without grade information (the results are not published yet) there is nothing to bring up to date
        const studentExam = this.studentExam();
        if (this.gradeRequest?.studentExamId !== studentExam.id || !studentExam.exam?.id || !studentExam.id) {
            return EMPTY;
        }
        const studentExamId = studentExam.id;
        const load = () =>
            this.loadGradeInfo(studentExam.exam!.id!, studentExamId).pipe(
                // The HTTP interceptor reports the failure. The next result, or a reload of the page, tries again.
                catchError(() => EMPTY),
            );
        let reloads = 0;
        return load().pipe(
            expand((gradeInfo) =>
                this.containsLiveResults(gradeInfo) || reloads >= MAX_RELOADS_FOR_LIVE_RESULT
                    ? EMPTY
                    : timer(LIVE_RESULT_RELOAD_DELAY_MS * 2 ** reloads++).pipe(switchMap(() => load())),
            ),
            map((gradeInfo) => ({ studentExamId, gradeInfo })),
        );
    }

    private containsLiveResults(gradeInfo: StudentExamWithGradeDTO): boolean {
        return Array.from(this.liveResultsByExerciseId).every(([exerciseId, { result }]) => {
            const exerciseResult = Object.values(gradeInfo.studentResult?.exerciseGroupIdToExerciseResult ?? {}).find((candidate) => candidate.exerciseId === exerciseId);
            // no entry for the exercise: nothing is known about it, and asking again would not change that
            return !exerciseResult || Math.abs((exerciseResult.achievedScore ?? 0) - (result.score ?? 0)) <= SCORE_TOLERANCE_IN_PERCENT;
        });
    }

    private watchPublicationAndReviewDates(): void {
        if (this.instructorView() || this.isTestRun() || !this.isRealExam()) {
            return;
        }
        const studentExamId = this.studentExam().id;
        const published = this.resultsArePublished;
        const reviewStarted = this.getIsAfterStudentReviewStart();
        const beforeReviewEnd = this.getIsBeforeStudentReviewEnd();
        // The server withholds exercise results before publication. Reload the full authorized
        // summary at each deadline instead of only fetching totals or re-rendering cached data.
        interval(1000)
            .pipe(
                takeWhile(() => this.studentExam().id === studentExamId),
                filter(
                    () => this.resultsArePublished !== published || this.getIsAfterStudentReviewStart() !== reviewStarted || this.getIsBeforeStudentReviewEnd() !== beforeReviewEnd,
                ),
                take(1),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe(() => this.refreshSummary.emit());
    }

    get resultsArePublished(): boolean {
        if (this.isTestRun() || !this.isRealExam()) {
            return true;
        }

        if (this.testRunConduction || this.practiceExamConduction()) {
            return false;
        }

        const studentExam = this.studentExam();
        if (studentExam?.exam?.publishResultsDate) {
            return dayjs(studentExam.exam.publishResultsDate).isBefore(this.serverDateService.now());
        }

        return false;
    }

    private tryLoadPlagiarismCaseInfosForStudent() {
        const studentExam = this.studentExam();
        // If the exam has not yet ended, or we're only a few minutes after the end, we can assume that there are no plagiarism cases yet.
        // We should avoid trying to load them to reduce server load.
        if (studentExam?.exam?.endDate) {
            const endDateWithTimeExtension = dayjs(studentExam.exam.endDate).add(2, 'hours');
            if (dayjs().isBefore(endDateWithTimeExtension)) {
                return;
            }
        }

        const exerciseIds = studentExam?.exercises?.map((exercise) => exercise.id!);
        if (exerciseIds?.length && this.courseId()) {
            this.plagiarismCasesService.getPlagiarismCaseInfosForStudent(this.courseId(), exerciseIds).subscribe((plagiarismCaseInfos) => {
                this.plagiarismCaseInfos.set(plagiarismCaseInfos);
            });
        }
    }

    /**
     * called for exportPDF Button
     */
    async printPDF() {
        const stateBeforeResetting = this.expandExercisesAndGradingKeysBeforePrinting();

        this.isPrinting.set(true);
        this.expandProblemStatement.set(true);

        await this.waitForDeferredSummaries();
        if (this.destroyed) {
            // The student left the summary while the modeling content loaded: print() would print the page they went to.
            return;
        }
        await this.themeService.print();

        this.isPrinting.set(false);
        this.expandProblemStatement.set(false);

        this.resetExpandingExercisesAndGradingKeys(stateBeforeResetting);
    }

    /**
     * The modeling summaries are rendered in deferred blocks, because they bring the diagram editor, and each of them then loads its
     * submission. On a page that has just loaded, both may still be going on when the student exports the PDF, and the print dialog
     * would capture the page without the diagram and its feedback. So the export first waits for the code (the import resolves when the
     * chunk of the summary and the editor it imports have loaded), then until every modeling summary is rendered and none of them is
     * busy ({@link ModelingSubmissionComponent} sets aria-busy until its submission is loaded). The delay of {@link ThemeService.print}
     * covers the drawing of the diagram. The wait is bounded, and a chunk or a request that fails does not stop the export.
     */
    private async waitForDeferredSummaries(): Promise<void> {
        const modelingExercises = this.studentExam().exercises?.filter((exercise) => exercise.type === ExerciseType.MODELING) ?? [];
        if (!modelingExercises.length) {
            return;
        }
        const showsSubmission = (exercise: Exercise) => !!this.exerciseInfos()[exercise.id!]?.participation && !this.exerciseInfos()[exercise.id!]?.displayExampleSolution;
        // One limit for the code and for the rendering, so that a download that never finishes cannot block the export either
        const deadline = Date.now() + MODELING_SUMMARY_WAIT_LIMIT_MS;
        let limitTimer: ReturnType<typeof setTimeout> | undefined;
        const limit = new Promise<'timeout'>((resolve) => {
            limitTimer = setTimeout(() => resolve('timeout'), MODELING_SUMMARY_WAIT_LIMIT_MS);
        });
        let summaryLoadFailed = false;
        try {
            if (modelingExercises.some(showsSubmission) && (await Promise.race([this.loadModelingSummary(), limit])) === 'timeout') {
                return; // print what is there
            }
        } catch {
            summaryLoadFailed = true;
        } finally {
            clearTimeout(limitTimer);
        }
        const root: HTMLElement = this.elementRef.nativeElement;
        while (Date.now() < deadline) {
            const renderedSummaries = root.querySelectorAll('jhi-modeling-exam-summary').length;
            const busySubmissions = root.querySelectorAll('jhi-modeling-submission[aria-busy="true"]').length;
            const expectedSummaries = summaryLoadFailed ? 0 : modelingExercises.filter(showsSubmission).length;
            const expectedSolutions = modelingExercises.filter((exercise) => this.exerciseInfos()[exercise.id!]?.displayExampleSolution).length;
            const readySolutions = root.querySelectorAll('jhi-example-solution[data-modeling][aria-busy="false"]').length;
            if (renderedSummaries >= expectedSummaries && busySubmissions === 0 && readySolutions >= expectedSolutions) {
                return;
            }
            await new Promise<void>((resolve) => setTimeout(resolve, 50));
        }
    }

    /** Loads the code of the modeling summary. A method of its own, so that a test can hold the download back. */
    protected loadModelingSummary(): Promise<unknown> {
        return import('app/exam/overview/summary/exercises/modeling-exam-summary/modeling-exam-summary.component');
    }

    scrollToOverviewOrTop() {
        const searchedId = 'exam-summary-result-overview';
        // go to result overview if it exists, otherwise go to top
        const targetElement = document.getElementById(searchedId) || document.getElementById('exam-results-title');

        if (targetElement) {
            targetElement.scrollIntoView({
                behavior: 'smooth',
                block: 'start',
                inline: 'nearest',
            });
        }
    }

    private expandExercisesAndGradingKeysBeforePrinting() {
        const stateBeforeResetting = {
            collapsedByExercise: Object.fromEntries(Object.entries(this.exerciseInfos()).map(([id, info]) => [id, info.isCollapsed])),
            isGradingKeyCollapsed: this.isGradingKeyCollapsed(),
            isBonusGradingKeyCollapsed: this.isBonusGradingKeyCollapsed(),
        };

        this.expandExercises();

        this.isGradingKeyCollapsed.set(false);
        this.isBonusGradingKeyCollapsed.set(false);

        return stateBeforeResetting;
    }

    private resetExpandingExercisesAndGradingKeys(stateBeforeResetting: StateBeforeResetting) {
        this.exerciseInfos.update((current) =>
            Object.fromEntries(
                Object.entries(current).map(([id, info]) => [
                    id,
                    Object.hasOwn(stateBeforeResetting.collapsedByExercise, id) ? cloneWith(info, { isCollapsed: stateBeforeResetting.collapsedByExercise[id] }) : info,
                ]),
            ),
        );
        this.isGradingKeyCollapsed.set(stateBeforeResetting.isGradingKeyCollapsed);
        this.isBonusGradingKeyCollapsed.set(stateBeforeResetting.isBonusGradingKeyCollapsed);
    }

    private expandExercises() {
        Object.entries(this.exerciseInfos()).forEach((exerciseInfo: [string, ResultSummaryExerciseInfo]) => {
            exerciseInfo[1].isCollapsed = false;
        });
    }

    public generateLink(exercise: Exercise) {
        if (exercise?.studentParticipations?.length) {
            return ['/courses', this.courseId(), `${exercise.type}-exercises`, exercise.id, 'participate', exercise.studentParticipations[0].id];
        }
        return undefined;
    }

    /**
     * @param exercise
     * returns the students' submission for the exercise, undefined if no participation could be found
     */
    getSubmissionForExercise(exercise: Exercise) {
        return exercise ? this.getParticipationForExercise(exercise)?.submissions?.[0] : undefined;
    }

    /**
     * @param exercise
     * returns the students' submission for the exercise, undefined if no participation could be found
     */
    getParticipationForExercise(exercise: Exercise): StudentParticipation | undefined {
        const participation = exercise.studentParticipations?.[0] || undefined;
        const liveResult = exercise.id === undefined ? undefined : this.liveResultsByExerciseId.get(exercise.id)?.result;
        return participation && liveResult ? this.withResult(participation, liveResult) : participation;
    }

    /**
     * Returns a copy of the participation in which the result belongs to its submission, as if the exam had been loaded after the result was saved.
     * The participation of the exam stays as it is.
     */
    private withResult(participation: StudentParticipation, result: Result): StudentParticipation {
        const updated = deepClone(participation);
        const resultWithoutBackReference = cloneWith(result, { submission: undefined });
        const submissions = updated.submissions ?? [];
        const incomingSubmissionId = result.submission?.id;
        // A rebuild creates a new submission after the page was loaded. Its result belongs to that submission, and so does its commit, so it must not end up on the older one.
        // Only a result that does not name its submission falls back to the latest one the page knows.
        const submission = incomingSubmissionId === undefined ? submissions[0] : submissions.find((candidate) => candidate.id === incomingSubmissionId);
        if (submission) {
            submission.results = [resultWithoutBackReference];
        } else {
            // the newest submission comes first, as in the exam data
            updated.submissions = [cloneWith(result.submission ?? {}, { results: [resultWithoutBackReference] }), ...submissions];
        }
        return updated;
    }

    /**
     * We only need to pass these values to the ComplaintInteractionComponent
     */
    setExamWithOnlyIdAndStudentReviewPeriod() {
        const studentExam = this.studentExam();
        const exam = new Exam();
        exam.id = studentExam?.exam?.id;
        exam.examStudentReviewStart = studentExam?.exam?.examStudentReviewStart;
        exam.examStudentReviewEnd = studentExam?.exam?.examStudentReviewEnd;
        exam.course = studentExam?.exam?.course;
        this.examWithOnlyIdAndStudentReviewPeriod.set(exam);
    }

    private getIsAfterStudentReviewStart() {
        if (this.isTestRun() || !this.isRealExam()) {
            return true;
        }
        const studentExam = this.studentExam();
        if (studentExam?.exam?.examStudentReviewStart && studentExam.exam.examStudentReviewEnd) {
            return this.serverDateService.now().isAfter(studentExam.exam.examStudentReviewStart);
        }
        return false;
    }

    private getIsBeforeStudentReviewEnd() {
        if (this.isTestRun() || !this.isRealExam()) {
            return true;
        }
        const studentExam = this.studentExam();
        if (studentExam?.exam?.examStudentReviewStart && studentExam.exam.examStudentReviewEnd) {
            return this.serverDateService.now().isBefore(studentExam.exam.examStudentReviewEnd);
        }
        return false;
    }

    private getExerciseInfos(studentExamWithGrade?: StudentExamWithGradeDTO): Record<number, ResultSummaryExerciseInfo> {
        const exerciseInfos: Record<number, ResultSummaryExerciseInfo> = {};
        for (const exercise of this.studentExam()?.exercises ?? []) {
            if (exercise.id === undefined) {
                this.alertService.error('artemisApp.exam.error.cannotDisplayExerciseDetails', { exerciseGroupTitle: exercise.exerciseGroup?.title });
                const errorMessage = 'Cannot getExerciseInfos as exerciseId is undefined';
                captureException(new Error(errorMessage), {
                    extra: {
                        exercise,
                    },
                });
                continue;
            }

            const { textColorClass, resultIconClass } = this.getTextColorAndIconClassByExercise(exercise);

            exerciseInfos[exercise.id] = {
                icon: getIcon(exercise.type),
                isCollapsed: false,
                achievedPoints: this.getPointsByExerciseIdFromExam(exercise.id, studentExamWithGrade),
                achievedPercentage: this.getAchievedPercentageByExerciseId(exercise.id, studentExamWithGrade),
                colorClass: textColorClass,
                resultIconClass: resultIconClass,

                submission: this.getSubmissionForExercise(exercise),
                participation: this.getParticipationForExercise(exercise),
                displayExampleSolution: false,
                releaseTestsWithExampleSolution: exercise.type === ExerciseType.PROGRAMMING && !!(exercise as ProgrammingExercise).releaseTestsWithExampleSolution,
            };
        }
        return exerciseInfos;
    }

    private getPointsByExerciseIdFromExam(exerciseId: number, studentExamWithGrade?: StudentExamWithGradeDTO): number | undefined {
        if (!studentExamWithGrade) {
            return undefined;
        }

        const studentExamGradeInfoDTO = this.studentExamGradeInfoDTO();
        for (const achievedPointsPerExerciseKey in studentExamGradeInfoDTO?.achievedPointsPerExercise) {
            if (Number(achievedPointsPerExerciseKey) === exerciseId) {
                return studentExamGradeInfoDTO.achievedPointsPerExercise[Number(achievedPointsPerExerciseKey)];
            }
        }

        return undefined;
    }

    private getExerciseResultByExerciseId(exerciseId?: number): ExerciseResult | undefined {
        if (exerciseId === undefined) {
            return undefined;
        }

        const exerciseGroupResultMapping = this.studentExamGradeInfoDTO()?.studentResult?.exerciseGroupIdToExerciseResult;
        let exerciseResult = undefined;

        for (const key in exerciseGroupResultMapping) {
            if (key in exerciseGroupResultMapping && exerciseGroupResultMapping[Number(key)].exerciseId === exerciseId) {
                exerciseResult = exerciseGroupResultMapping[Number(key)];
                break;
            }
        }

        return exerciseResult;
    }

    toggleShowSampleSolution(exerciseId?: number) {
        if (exerciseId === undefined) {
            this.alertService.error('artemisApp.exam.error.cannotShowExampleSolution');
            const errorMessage = 'Cannot show sample solution because exercise id is undefined';
            captureException(new Error(errorMessage), {
                extra: {
                    exerciseId,
                },
            });

            return;
        }

        const exerciseInfos = this.exerciseInfos();
        exerciseInfos[exerciseId].displayExampleSolution = !exerciseInfos[exerciseId].displayExampleSolution;
    }

    private calculateAchievedPercentageFromScoreAndMaxPoints(achievedPoints?: number, maxScore?: number, course?: Course) {
        const canCalculatePercentage = maxScore !== undefined && achievedPoints !== undefined;
        if (canCalculatePercentage) {
            return roundScorePercentSpecifiedByCourseSettings(achievedPoints / maxScore, course);
        }

        return undefined;
    }

    private getAchievedPercentageFromResult(result: ExerciseResult, course?: Course) {
        if (result.achievedScore !== undefined) {
            return roundScorePercentSpecifiedByCourseSettings(result.achievedScore / 100, course);
        }

        return this.calculateAchievedPercentageFromScoreAndMaxPoints(result.achievedPoints, result.maxScore, course);
    }

    /**
     * This should only be needed when unsubmitted exercises are viewed, otherwise the results should be set
     */
    private getAchievedPercentageFromExamResults(exerciseId?: number, studentExamWithGrade?: StudentExamWithGradeDTO | undefined, course?: Course) {
        if (exerciseId === undefined) {
            return undefined;
        }

        const maxPoints = studentExamWithGrade?.studentExam?.exercises?.find((exercise) => exercise.id === exerciseId)?.maxPoints;
        const achievedPoints = this.getPointsByExerciseIdFromExam(exerciseId, studentExamWithGrade);

        return this.calculateAchievedPercentageFromScoreAndMaxPoints(achievedPoints, maxPoints, course);
    }

    getAchievedPercentageByExerciseId(exerciseId?: number, studentExamWithGrade?: StudentExamWithGradeDTO | undefined): number | undefined {
        const result = this.getExerciseResultByExerciseId(exerciseId);
        const course = this.studentExamGradeInfoDTO()?.studentExam?.exam?.course;

        if (result === undefined) {
            return this.getAchievedPercentageFromExamResults(exerciseId, studentExamWithGrade, course);
        }

        return this.getAchievedPercentageFromResult(result, course);
    }

    getTextColorAndIconClassByExercise(exercise: Exercise) {
        const participation = this.getParticipationForExercise(exercise)!;
        const showUngradedResults = false;
        let result = getLatestResultOfStudentParticipation(participation, showUngradedResults, exercise.type);

        // The exam grade info holds the authoritative achieved score (e.g. updated after an accepted
        // complaint), while the participation's result can be stale. Prefer that score so the color and
        // icon stay consistent with the displayed achieved percentage.
        const achievedScore = this.getExerciseResultByExerciseId(exercise.id)?.achievedScore;
        if (result && achievedScore !== undefined) {
            result = cloneWith(result, { score: achievedScore });
        }

        const isBuilding = false;
        const templateStatus = evaluateTemplateStatus(exercise, participation, result, isBuilding);

        return {
            textColorClass: getTextColorClass(result, participation, templateStatus),
            resultIconClass: getResultIconClass(result, participation, templateStatus),
        };
    }

    toggleCollapseExercise(exerciseInfo: ResultSummaryExerciseInfo) {
        return () => (exerciseInfo.isCollapsed = !exerciseInfo.isCollapsed);
    }

    protected readonly getIcon = getIcon;
}
