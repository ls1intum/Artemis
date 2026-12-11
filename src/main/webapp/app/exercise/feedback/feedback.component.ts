import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonComponent, TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiBarChartComponent, TumAetUiBarChartConfig } from '@tumaet/ui-angular/chart';
import { TumAetUiDialogRef } from '@tumaet/ui-angular/dialog';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

import { Component, DestroyRef, Injector, OnInit, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { HttpErrorResponse } from '@angular/common/http';

import { catchError, finalize, map, take } from 'rxjs/operators';
import { EMPTY, of } from 'rxjs';
import { BuildLogEntryArray, BuildLogType } from 'app/localci/shared/entities/build-log.model';
import { checkSubsequentFeedbackInAssessment } from 'app/assessment/shared/entities/feedback.model';
import { Badge, ResultService } from 'app/exercise/result/result.service';
import { ResultApi } from 'app/openapi/api/result-api';
import { toFeedbacksOfResult } from 'app/assessment/shared/util/feedback-response.util';
import { Exercise, ExerciseType, getCourseFromExercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { BuildLogService } from 'app/programming/shared/services/build-log.service';
import { ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { isProgrammingExerciseParticipation } from 'app/programming/shared/utils/programming-exercise.utils';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { roundValueSpecifiedByCourseSettings } from 'app/foundation/util/utils';
import { faCircleNotch } from '@fortawesome/free-solid-svg-icons/faCircleNotch';
import { faExclamationTriangle } from '@fortawesome/free-solid-svg-icons/faExclamationTriangle';
import { axisTickFormattingWithPercentageSign } from 'app/exercise/statistics-graph/util/statistics-graph.utils';
import { Course } from 'app/course/shared/entities/course.model';
import dayjs from 'dayjs/esm';
import { FeedbackItemService, FeedbackItemServiceImpl } from 'app/exercise/feedback/item/feedback-item-service';
import { ProgrammingFeedbackItemService } from 'app/exercise/feedback/item/programming-feedback-item.service';
import { FeedbackService } from 'app/exercise/feedback/services/feedback.service';
import { evaluateTemplateStatus, isOnlyCompilationTested, isStudentParticipation, resultIsPreliminary } from '../result/result.utils';
import { FeedbackNode } from 'app/exercise/feedback/node/feedback-node';
import { FeedbackChartData } from 'app/exercise/feedback/chart/feedback-chart-data';
import { stackedBarChart } from 'app/shared-ui/chart/tum-aet-ui-chart-adapters';
import { FeedbackChartService } from 'app/exercise/feedback/chart/feedback-chart.service';
import { isFeedbackGroup } from 'app/exercise/feedback/group/feedback-group';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { NgTemplateOutlet, UpperCasePipe } from '@angular/common';
import { FeedbackNodeComponent } from './node/feedback-node.component';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisTimeAgoPipe } from 'app/foundation/pipes/artemis-time-ago.pipe';
import { Participation, getLatestSubmission } from 'app/exercise/shared/entities/participation/participation.model';
import { FeedbackItem, FeedbackItemCodeReference, FeedbackItemCodeReferenceLine } from 'app/exercise/feedback/item/feedback-item';
import { ProgrammingExerciseParticipationService } from 'app/programming/manage/services/programming-exercise-participation.service';

const CODE_REFERENCE_CONTEXT_LINES = 2;
const MAX_DISPLAYED_CODE_REFERENCE_LINES = 50;

// Modal -> Result details view
@Component({
    selector: 'jhi-result-detail',
    templateUrl: './feedback.component.html',
    imports: [
        TumAetUiButtonComponent,
        TumAetUiTagComponent,
        TumAetUiTooltipDirective,
        TranslateDirective,
        FaIconComponent,
        TumAetUiBarChartComponent,
        TumAetUiButtonDirective,
        NgTemplateOutlet,
        FeedbackNodeComponent,
        UpperCasePipe,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        ArtemisTimeAgoPipe,
    ],
})
export class FeedbackComponent implements OnInit {
    private translateService = inject(TranslateService);
    private resultApi = inject(ResultApi);
    private buildLogService = inject(BuildLogService);
    private feedbackService = inject(FeedbackService);
    private feedbackChartService = inject(FeedbackChartService);
    private programmingExerciseParticipationService = inject(ProgrammingExerciseParticipationService);
    private injector = inject(Injector);
    private readonly destroyRef = inject(DestroyRef);
    readonly dialogRef = inject(TumAetUiDialogRef, { optional: true });

    readonly BuildLogType = BuildLogType;
    readonly AssessmentType = AssessmentType;
    readonly ExerciseType = ExerciseType;
    readonly resultIsPreliminary = resultIsPreliminary;
    readonly roundValueSpecifiedByCourseSettings = roundValueSpecifiedByCourseSettings;
    readonly xAxisFormatting = axisTickFormattingWithPercentageSign;

    private showTestDetails = false;

    // Read-only signal inputs. Supplied either via template bindings ([result], [participation], …) or, when the
    // component is opened through TumAetUiDialogService, via `inputValues` — the dialog service applies those with setInputs,
    // so the same signal inputs serve both paths and no imperative "value + getter/setter" facade is needed.
    readonly result = input.required<Result>();
    readonly participation = input.required<Participation>();
    /**
     * Specify the feedback.testCase.id values that should be shown, all other values will not be visible.
     * Used to show only feedback related to a specific task. Omitted (undefined) in the standalone feedback view.
     */
    readonly feedbackFilter = input<number[] | undefined>(undefined);
    /** Translate key for an HTML message that is displayed at the top of the result details, if defined. */
    readonly messageKey = input<string | undefined>(undefined);
    readonly latestDueDate = input<dayjs.Dayjs | undefined>(undefined);
    readonly taskName = input<string | undefined>(undefined);
    readonly numberOfNotExecutedTests = input<number | undefined>(undefined);
    /**
     * For programming exercises with individual due dates automatic feedbacks for tests marked as AFTER_DUE_DATE
     * are hidden until the last student can no longer submit. Students should be informed why some feedbacks seem
     * to be missing from the result.
     */
    readonly showMissingAutomaticFeedbackInformation = input(false);

    // These inputs may be omitted by callers: the component derives the effective value below (and can override it at
    // runtime), so read `resolvedExercise` / `exerciseType` / `scoreChartVisible` internally, never the raw inputs.
    readonly exercise = input<Exercise | undefined>(undefined);
    readonly showScoreChart = input(false);

    /** The exercise to show feedback for; defaults to the participation's exercise when not bound. */
    readonly resolvedExercise = computed<Exercise | undefined>(() => this.exercise() ?? this.participation()?.exercise);
    /**
     * The exercise type: the resolved exercise's type, or PROGRAMMING when only a programming participation is known.
     * There is no dedicated input — every caller previously passed `exercise.type`, so it is derived here instead.
     */
    readonly exerciseType = computed<ExerciseType | undefined>(
        () => this.resolvedExercise()?.type ?? (isProgrammingExerciseParticipation(this.participation()) ? ExerciseType.PROGRAMMING : undefined),
    );
    readonly completedAiScore = computed(() => {
        const result = this.result();
        return result.assessmentType === AssessmentType.AUTOMATIC_ATHENA && result.successful === true && Number.isFinite(result.score) ? result.score : undefined;
    });

    readonly isExamReviewPage = input(false);
    readonly isPrinting = input(false);

    // Icons
    faCircleNotch = faCircleNotch;
    faExclamationTriangle = faExclamationTriangle;
    readonly isLoading = signal(false);
    readonly loadingFailed = signal(false);
    readonly buildLogsLoading = signal(false);
    readonly buildLogsFailed = signal(false);
    readonly buildLogs = signal<BuildLogEntryArray | undefined>(undefined);
    readonly course = signal<Course | undefined>(undefined);
    readonly isOnlyCompilationTested = signal<boolean>(undefined!);

    readonly commitHash = signal<string | undefined>(undefined);

    private readonly languageChange = toSignal(this.translateService.onLangChange ?? EMPTY);
    readonly chartData = computed<FeedbackChartData>(() => {
        const aiScore = this.completedAiScore();
        if (aiScore !== undefined) {
            this.languageChange();
            return {
                xScaleMax: Math.max(100, aiScore),
                colors: ['var(--tumaet-ui-state-success)'],
                results: [{ name: 'scores', series: [{ name: this.translateService.instant('artemisApp.result.detail.feedback'), value: aiScore }] }],
            };
        }
        const exercise = this.resolvedExercise();
        const nodes = this.feedbackItemNodes();
        if (this.result().assessmentType !== AssessmentType.AUTOMATIC_ATHENA && exercise && nodes?.length) {
            return this.feedbackChartService.create(nodes, exercise);
        }
        return { colors: [], results: [], xScaleMax: 0 };
    });
    readonly scoreChartVisible = computed(() => this.showScoreChart() && this.chartData().results.length > 0);
    readonly scoreChartData = computed(() => {
        const { results, colors } = this.chartData();
        return stackedBarChart(results, colors);
    });
    readonly scoreChartConfig = computed<TumAetUiBarChartConfig>(() => ({
        horizontal: true,
        stacked: true,
        maxBarThickness: 25,
        xAxis: { max: this.chartData().xScaleMax, tickFormatter: (value) => this.xAxisFormatting(String(value)) },
        yAxis: { display: false },
        legend: { position: 'bottom' },
        tooltip: false,
    }));

    readonly badge = signal<Badge | undefined>(undefined);

    feedbackItemService!: FeedbackItemService; // set in ngOnInit() (selected based on exercise type)
    readonly feedbackItemNodes = signal<FeedbackNode[] | undefined>(undefined);
    readonly snippetLines = signal<ReadonlyMap<FeedbackItemCodeReference, FeedbackItemCodeReferenceLine[]>>(new Map());

    /**
     * Load the result feedbacks if necessary and assign them to the component.
     * When a result has feedbacks assigned to it, no server call will be executed.
     */
    ngOnInit(): void {
        // Inputs are supplied via template bindings or, for the TumAetUiDialogService case, via `inputValues` (setInput),
        // so they are already populated here regardless of how the component was opened.
        this.isLoading.set(true);

        this.initializeExerciseInformation();

        this.feedbackItemService =
            this.exerciseType() === ExerciseType.PROGRAMMING ? this.injector.get(ProgrammingFeedbackItemService) : this.injector.get(FeedbackItemServiceImpl);
        this.initFeedbackInformation();

        this.commitHash.set(this.getCommitHash().slice(0, 11));

        this.isOnlyCompilationTested.set(
            isOnlyCompilationTested(
                this.result(),
                this.participation(),
                evaluateTemplateStatus(this.resolvedExercise(), this.result().submission?.participation, this.result(), false),
                this.resolvedExercise(),
            ),
        );
    }

    /**
     * Sets up the information related to the exercise.
     */
    private initializeExerciseInformation() {
        // `exercise` and `exerciseType` are resolved reactively (see their computed signals above); here we only
        // derive the non-signal state that depends on them.
        const exercise = this.resolvedExercise();
        if (exercise) {
            this.course.set(getCourseFromExercise(exercise));
        }

        this.showTestDetails =
            exercise?.isAtLeastTutor || (this.exerciseType() === ExerciseType.PROGRAMMING && (exercise as ProgrammingExercise)?.showTestNamesToStudents) || false;
    }

    /**
     * Fetches additional information about feedbacks and build logs if required.
     */
    private initFeedbackInformation() {
        this.loadFeedbackDetails();
        this.loadBuildLogs();
    }

    /** Retry a failed details request without discarding already available build logs. */
    loadFeedbackDetails(): void {
        this.isLoading.set(true);
        this.loadingFailed.set(false);
        const result = this.result();
        const feedbacks = result.feedbacks;
        const request = feedbacks?.length
            ? of(feedbacks)
            : this.resultApi.getResultDetails(this.participation().id!, result.id!).pipe(map((response) => toFeedbacksOfResult(response, result)));
        request
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.isLoading.set(false)),
            )
            .subscribe({
                next: (feedbacks) => {
                    if (feedbacks?.length) {
                        feedbacks.forEach((feedback) => (feedback.result = result));
                        result.feedbacks = feedbacks;
                        const filteredFeedback = this.feedbackService.filterFeedback(feedbacks, this.feedbackFilter());
                        checkSubsequentFeedbackInAssessment(filteredFeedback);
                        const feedbackItems = this.feedbackItemService.create(filteredFeedback, this.showTestDetails);
                        const exercise = this.resolvedExercise();
                        if (exercise) {
                            this.snippetLines.set(new Map());
                            this.feedbackItemNodes.set(this.feedbackItemService.group(feedbackItems, exercise));
                            this.enrichFeedbackItemsWithCodeReferences(feedbackItems);
                        }
                        if (this.isExamReviewPage()) {
                            this.expandFeedbackItemGroups();
                        }
                    }
                    const isPreliminaryProgrammingResult = this.exerciseType() === ExerciseType.PROGRAMMING && result.assessmentType === AssessmentType.AUTOMATIC_ATHENA;
                    if (isStudentParticipation(this.participation()) && !isPreliminaryProgrammingResult) {
                        this.badge.set(ResultService.evaluateBadge(this.participation(), result));
                    }
                },
                error: () => this.loadingFailed.set(true),
            });
    }

    /** Load or explicitly retry the logs of the selected result independently of feedback details. */
    loadBuildLogs(): void {
        const result = this.result();
        const participation = this.participation();
        const submission = result.submission ?? getLatestSubmission(participation);
        const buildFailed = submission && 'buildFailed' in submission && submission.buildFailed === true;
        if (
            result.assessmentType === AssessmentType.AUTOMATIC_ATHENA ||
            this.exerciseType() !== ExerciseType.PROGRAMMING ||
            participation.id === undefined ||
            (!buildFailed && result.successful !== false)
        ) {
            return;
        }
        this.buildLogsLoading.set(true);
        this.buildLogsFailed.set(false);
        this.buildLogService
            .getBuildLogs(participation.id, result.id)
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.buildLogsLoading.set(false)),
            )
            .subscribe({
                next: (logs) => this.buildLogs.set(BuildLogEntryArray.fromBuildLogs(logs)),
                error: (error: HttpErrorResponse) => {
                    // Older servers return 403 when no failed-build logs are available. Other failures stay visible.
                    if (error.status === 403) {
                        this.buildLogs.set(BuildLogEntryArray.fromBuildLogs([]));
                    } else {
                        this.buildLogsFailed.set(true);
                    }
                },
            });
    }

    private enrichFeedbackItemsWithCodeReferences(feedbackItems: FeedbackItem[]): void {
        const participation = this.participation();
        const exerciseId = this.resolvedExercise()?.id;
        const participationId = participation.id;
        const commitHash = (this.result().submission as ProgrammingSubmission)?.commitHash;
        const referencedFilePaths = [...new Set(feedbackItems.flatMap((item) => (item.codeReference ? [item.codeReference.filePath] : [])))];
        if (this.exerciseType() !== ExerciseType.PROGRAMMING || exerciseId === undefined || participationId === undefined || !commitHash || referencedFilePaths.length === 0) {
            return;
        }

        this.programmingExerciseParticipationService
            .getSelectedParticipationRepositoryFilesAtCommit(exerciseId, participationId, commitHash, referencedFilePaths)
            .pipe(
                take(1),
                takeUntilDestroyed(this.destroyRef),
                catchError(() => EMPTY),
            )
            .subscribe((fileContentByPath) => {
                if (!fileContentByPath) {
                    return;
                }
                const snippetLines = new Map<FeedbackItemCodeReference, FeedbackItemCodeReferenceLine[]>();
                for (const { codeReference } of feedbackItems) {
                    const fileContent = codeReference && fileContentByPath.get(codeReference.filePath);
                    if (codeReference && fileContent) {
                        snippetLines.set(codeReference, this.getReferencedLines(fileContent, codeReference.line, codeReference.lineEnd ?? codeReference.line));
                    }
                }
                this.snippetLines.set(snippetLines);
            });
    }

    private getReferencedLines(fileContent: string, lineStart: number, lineEnd: number): FeedbackItemCodeReferenceLine[] {
        const lines = fileContent.split(/\r?\n/);
        const firstLine = Math.max(1, lineStart - CODE_REFERENCE_CONTEXT_LINES);
        const lastLine = Math.min(lines.length, lineEnd + CODE_REFERENCE_CONTEXT_LINES, firstLine + MAX_DISPLAYED_CODE_REFERENCE_LINES - 1);
        return lines.slice(firstLine - 1, lastLine).map((code, index) => {
            const line = firstLine + index;
            return { line, code, referenced: line >= lineStart && line <= lineEnd };
        });
    }

    feedbackNodeKey(node: FeedbackNode) {
        return isFeedbackGroup(node) ? node.name : ((node as FeedbackItem).feedbackReference ?? node);
    }

    getCommitHash(): string {
        return (this.result()?.submission as ProgrammingSubmission)?.commitHash ?? 'n.a.';
    }

    private expandFeedbackItemGroups() {
        this.feedbackItemNodes()?.forEach((feedbackNode) => {
            if (isFeedbackGroup(feedbackNode)) {
                feedbackNode.open = true;
            }
        });
    }
}
