import { Component, OnDestroy, OnInit, computed, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TextExerciseService } from 'app/text/manage/text-exercise/service/text-exercise.service';
import { downloadFile, downloadZipFileFromResponse } from 'app/foundation/util/download.util';
import { PlagiarismResult } from 'app/plagiarism/shared/entities/PlagiarismResult';
import { downloadCsv } from 'app/foundation/util/csv-download.util';
import { PlagiarismComparison } from 'app/plagiarism/shared/entities/PlagiarismComparison';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { PlagiarismOptions } from 'app/plagiarism/shared/entities/PlagiarismOptions';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { tap } from 'rxjs/operators';
import { TranslateService } from '@ngx-translate/core';
import { faChevronDown } from '@fortawesome/free-solid-svg-icons/faChevronDown';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { faExclamationTriangle } from '@fortawesome/free-solid-svg-icons/faExclamationTriangle';
import { faQuestionCircle } from '@fortawesome/free-solid-svg-icons/faQuestionCircle';
import { FeatureToggle } from 'app/foundation/feature-toggle/feature-toggle.service';
import { Range } from 'app/foundation/util/utils';
import { PlagiarismCasesService } from 'app/plagiarism/shared/services/plagiarism-cases.service';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMenuComponent, TumAetUiMenuItemDirective, TumAetUiMenuTriggerDirective } from '@tumaet/ui-angular/menu';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { AlertService, AlertType } from 'app/foundation/service/alert.service';
import { Subscription } from 'rxjs';
import { PlagiarismResultDTO, PlagiarismResultStatsDTO } from 'app/plagiarism/shared/entities/PlagiarismResultDTO';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FeatureToggleDirective } from 'app/foundation/feature-toggle/feature-toggle.directive';
import { FormsModule } from '@angular/forms';
import { PlagiarismSidebarComponent } from '../plagiarism-sidebar/plagiarism-sidebar.component';
import { PlagiarismDetailsComponent } from '../plagiarism-details/plagiarism-details.component';
import { PlagiarismRunDetailsComponent } from '../plagiarism-run-details/plagiarism-run-details.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { PlagiarismInspectorService } from 'app/plagiarism/manage/plagiarism-inspector/plagiarism-inspector.service';

// The largest value of a Java int, which the server reads the detection options as
const MAX_INT = 2147483647;

/**
 * Whether the value is an integer between min and max. An empty number input yields null, which is not an integer.
 */
const isIntegerInRange = (value: number, min: number, max: number) => Number.isInteger(value) && value >= min && value <= max;

export type PlagiarismCheckState = {
    state: 'COMPLETED' | 'RUNNING';
    messages: string;
};

@Component({
    selector: 'jhi-plagiarism-inspector',
    styleUrls: ['./plagiarism-inspector.component.css'],
    templateUrl: './plagiarism-inspector.component.html',
    imports: [
        FaIconComponent,
        TranslateDirective,
        FeatureToggleDirective,
        TumAetUiButtonDirective,
        TumAetUiCheckboxComponent,
        TumAetUiDialogComponent,
        TumAetUiInputDirective,
        TumAetUiMenuComponent,
        TumAetUiMenuItemDirective,
        TumAetUiMenuTriggerDirective,
        TumAetUiProgressSpinnerComponent,
        TumAetUiTooltipDirective,
        FormsModule,
        PlagiarismSidebarComponent,
        PlagiarismDetailsComponent,
        PlagiarismRunDetailsComponent,
        ArtemisTranslatePipe,
    ],
})
export class PlagiarismInspectorComponent implements OnInit, OnDestroy {
    private route = inject(ActivatedRoute);
    private programmingExerciseService = inject(ProgrammingExerciseService);
    private textExerciseService = inject(TextExerciseService);
    private websocketService = inject(WebsocketService);
    private translateService = inject(TranslateService);
    private inspectorService = inject(PlagiarismInspectorService);
    private plagiarismCasesService = inject(PlagiarismCasesService);
    private alertService = inject(AlertService);

    /**
     * The exercise for which plagiarism is to be detected.
     */
    readonly exercise = signal<Exercise>(undefined!);

    /**
     * Result of the automated plagiarism detection
     */
    readonly plagiarismResult = signal<PlagiarismResult | undefined>(undefined);

    /**
     * Statistics for the automated plagiarism detection result
     */
    readonly plagiarismResultStats = signal<PlagiarismResultStatsDTO | undefined>(undefined);

    /**
     * True, if an automated plagiarism detection is running; false otherwise.
     */
    readonly detectionInProgress = signal(false);

    readonly detectionInProgressMessage = signal('');

    /**
     * Index of the currently selected comparison.
     */
    readonly selectedComparisonId = signal<number | undefined>(undefined);

    /**
     * True, if the plagiarism details tab is active.
     */
    readonly showRunDetails = signal(false);

    /**
     * True, if the plagiarism options should be displayed.
     */
    showOptions = false;

    /**
     * If true, the plagiarism detection will return the generated jplag report.
     */
    generateJPlagReport = false;

    /**
     * Minimum similarity (%) of the comparisons to return.
     */
    readonly similarityThreshold = signal(90);

    /**
     * Ignore submissions with a score less than `minimumScore` in plagiarism detection.
     */
    readonly minimumScore = signal(0);

    /**
     * Ignore submissions with a size less than `minimumSize` in plagiarism detection.
     */
    readonly minimumSize = signal(50);

    /**
     * The minimumScore option is only configurable, if this value is true.
     */
    readonly enableMinimumScore = signal(false);

    /**
     * The minimumSize option is only configurable, if this value is true.
     */
    readonly enableMinimumSize = signal(false);

    /**
     * Whether each detection option is an integer in the range the server accepts. The server reads them as Java int, so the minimum size is at most 2147483647.
     * Disabled options are not checked, because they are sent as 0.
     */
    readonly isSimilarityThresholdValid = computed(() => isIntegerInRange(this.similarityThreshold(), 0, 100));
    readonly isMinimumScoreValid = computed(() => !this.enableMinimumScore() || isIntegerInRange(this.minimumScore(), 0, 100));
    readonly isMinimumSizeValid = computed(() => !this.enableMinimumSize() || isIntegerInRange(this.minimumSize(), 0, MAX_INT));
    readonly areOptionsValid = computed(() => this.isSimilarityThresholdValid() && this.isMinimumScoreValid() && this.isMinimumSizeValid());
    /**
     * Comparisons that are currently visible (might differ from the original set as filtering can be applied)
     */
    readonly visibleComparisons = signal<PlagiarismComparison[] | undefined>(undefined);
    readonly chartFilterApplied = signal(false);
    /**
     * Offset of the currently visible comparisons to the original set in order to keep the numbering even if comparisons are filtered
     */
    readonly sidebarOffset = signal(0);

    /**
     * Whether all plagiarism comparisons should be deleted. If this is true, comparisons with the status "approved" or "denied" will also be deleted
     */
    readonly deleteAllPlagiarismComparisons = signal(false);

    /**
     * Controls the visibility of the clean-up confirmation dialog.
     */
    readonly cleanUpModalVisible = signal(false);

    readonly FeatureToggle = FeatureToggle;
    readonly PROGRAMMING = ExerciseType.PROGRAMMING;

    // Icons
    faQuestionCircle = faQuestionCircle;
    faExclamationTriangle = faExclamationTriangle;
    faChevronRight = faChevronRight;
    faChevronDown = faChevronDown;
    private plagiarismWebsocketSubscription?: Subscription;

    ngOnInit() {
        this.route.data.subscribe(({ exercise }) => {
            this.exercise.set(exercise);

            this.registerToPlagarismDetectionTopic();
            this.getLatestPlagiarismResult();
        });
    }

    ngOnDestroy(): void {
        this.plagiarismWebsocketSubscription?.unsubscribe();
    }

    /**
     * Registers to the websocket topic of the plagiarism check
     * to get feedback about the progress
     */
    registerToPlagarismDetectionTopic() {
        const topic = this.getPlagarismDetectionTopic();
        this.plagiarismWebsocketSubscription = this.websocketService
            .subscribe<PlagiarismCheckState>(topic)
            .pipe(tap((plagiarismCheckState: PlagiarismCheckState) => this.handlePlagiarismCheckStateChange(plagiarismCheckState)))
            .subscribe();
    }

    /**
     * Gets the url to the plagiarism detection websocket topic.
     */
    getPlagarismDetectionTopic() {
        let topic = '/topic/';
        switch (this.exercise().type) {
            case ExerciseType.PROGRAMMING:
                topic += 'programming-exercises';
                break;
            case ExerciseType.TEXT:
                topic += 'text-exercises';
                break;
        }
        return topic + '/' + this.exercise().id + '/plagiarism-check';
    }

    /**
     * Handles the state change by updating the progress state. Fetches latest
     * results once plagiarism detection is done.
     *
     * @param plagiarismCheckState the state plagiarism check
     */
    handlePlagiarismCheckStateChange(plagiarismCheckState: PlagiarismCheckState) {
        const { state, messages } = plagiarismCheckState;
        this.detectionInProgress.set(state === 'RUNNING');
        this.detectionInProgressMessage.set(state === 'RUNNING' ? messages : this.translateService.instant('artemisApp.plagiarism.loading'));

        if (state === 'COMPLETED') {
            this.detectionInProgressMessage.set(this.translateService.instant('artemisApp.plagiarism.fetchingResults'));
            this.getLatestPlagiarismResult();
        }
    }

    /**
     * Fetch the latest plagiarism result. There might be no plagiarism result for the given exercise yet.
     */
    getLatestPlagiarismResult() {
        this.detectionInProgress.set(true);

        switch (this.exercise().type) {
            case ExerciseType.PROGRAMMING: {
                this.programmingExerciseService.getLatestPlagiarismResult(this.exercise().id!).subscribe({
                    next: (result) => this.handlePlagiarismResult(result),
                    error: () => this.handleError(),
                });
                return;
            }
            case ExerciseType.TEXT: {
                this.textExerciseService.getLatestPlagiarismResult(this.exercise().id!).subscribe({
                    next: (result) => this.handlePlagiarismResult(result),
                    error: () => this.handleError(),
                });
                return;
            }
            default: {
                this.detectionInProgress.set(false);
            }
        }
    }

    checkPlagiarism() {
        if (!this.areOptionsValid()) {
            return;
        }
        const minimumScore = this.enableMinimumScore() ? this.minimumScore() : 0;
        const minimumSize = this.enableMinimumSize() ? this.minimumSize() : 0;

        const options = new PlagiarismOptions(this.similarityThreshold(), minimumScore, minimumSize);

        if (this.generateJPlagReport) {
            this.checkPlagiarismJPlagReport(options);
        } else {
            this.checkPlagiarismJPlag(options);
        }
    }

    selectComparisonWithID(id: number) {
        this.selectedComparisonId.set(id);
        this.showRunDetails.set(false);
    }

    /**
     * This method triggers the plagiarism detection for programming exercises and downloads the zipped report generated by JPlag.
     */
    checkPlagiarismJPlagReport(options?: PlagiarismOptions) {
        this.detectionInProgress.set(true);

        this.programmingExerciseService.checkPlagiarismJPlagReport(this.exercise().id!, options).subscribe({
            next: (response: HttpResponse<Blob>) => {
                this.detectionInProgress.set(false);
                downloadZipFileFromResponse(response);
            },
            error: (error: HttpErrorResponse) => {
                // Note: for some reason the alert is not shown, we do it manually with a workaround, because the message (part of the body) is not accessible in the error
                const errorMessage = error.headers.get('x-artemisapp-error');
                if (errorMessage === 'error.notEnoughSubmissions') {
                    this.alertService.addAlert({
                        type: AlertType.DANGER,
                        message: 'Insufficient amount of valid and long enough submissions available for comparison',
                        disableTranslation: true,
                    });
                }
                this.handleError();
            },
        });
    }

    isProgrammingExercise() {
        return this.exercise()?.type === ExerciseType.PROGRAMMING;
    }

    /**
     * Trigger the server-side plagiarism detection and fetch its result.
     */
    checkPlagiarismJPlag(options?: PlagiarismOptions) {
        this.detectionInProgress.set(true);

        if (this.exercise().type === ExerciseType.TEXT) {
            this.textExerciseService.checkPlagiarism(this.exercise().id!, options).subscribe({
                next: (result) => this.handlePlagiarismResult(result),
                error: () => this.handleError(),
            });
        } else {
            this.programmingExerciseService.checkPlagiarism(this.exercise().id!, options).subscribe({
                next: (result) => this.handlePlagiarismResult(result),
                error: () => this.handleError(),
            });
        }
    }

    handleError() {
        this.detectionInProgress.set(false);
    }

    handlePlagiarismResult(result: PlagiarismResultDTO) {
        this.detectionInProgress.set(false);

        if (result?.plagiarismResult?.comparisons) {
            this.sortComparisonsForResult(result.plagiarismResult);
        }
        // a result opens its run details, also one without comparisons, which has no comparison to show instead
        this.showRunDetails.set(true);

        this.plagiarismResult.set(result?.plagiarismResult);
        this.plagiarismResultStats.set(result?.plagiarismResultStats);
        // a chart filter belongs to the previous result
        this.resetFilter();
    }

    sortComparisonsForResult(result: PlagiarismResult) {
        result.comparisons = result.comparisons.sort((a, b) => {
            // if the cases share the same similarity, we sort by the id
            if (b.similarity - a.similarity === 0) {
                return b.id - a.id;
            } else {
                return b.similarity - a.similarity;
            }
        });
    }

    /**
     * Download plagiarism detection results as JSON document.
     */
    downloadPlagiarismResultsJson() {
        const json = JSON.stringify(this.plagiarismResult());
        const blob = new Blob([json], { type: 'application/json' });

        downloadFile(blob, `plagiarism-result_${this.exercise().type}-exercise-${this.exercise().id}.json`);
    }

    /**
     * Download plagiarism detection results as CSV document.
     */
    downloadPlagiarismResultsCsv() {
        const plagiarismResult = this.plagiarismResult();
        if (plagiarismResult && plagiarismResult.comparisons.length > 0) {
            const rowData = plagiarismResult.comparisons.map((comparison) => {
                return {
                    Similarity: comparison.similarity,
                    Status: comparison.status,
                    'Participant 1': comparison.submissionA.studentLogin,
                    'Submission 1': comparison.submissionA.submissionId,
                    'Score 1': comparison.submissionA.score,
                    'Size 1': comparison.submissionA.size,
                    'Participant 2': comparison.submissionB.studentLogin,
                    'Submission 2': comparison.submissionB.submissionId,
                    'Score 2': comparison.submissionB.score,
                    'Size 2': comparison.submissionB.size,
                };
            });

            downloadCsv(rowData, {
                columnHeaders: ['Similarity', 'Status', 'Participant 1', 'Submission 1', 'Score 1', 'Size 1', 'Participant 2', 'Submission 2', 'Score 2', 'Size 2'],
                fileName: `plagiarism-result_${this.exercise().type}-exercise-${this.exercise().id}`,
                fieldSeparator: ';',
                quoteStrings: true,
                quoteCharacter: '"',
                decimalSeparator: 'locale',
            });
        }
    }

    getMinimumSizeLabel() {
        switch (this.exercise().type) {
            case ExerciseType.PROGRAMMING: {
                return 'artemisApp.plagiarism.minimumTokenCount';
            }
            case ExerciseType.TEXT: {
                return 'artemisApp.plagiarism.minimumSize';
            }
            default: {
                return '';
            }
        }
    }

    /**
     * Return the translation identifier of the minimum size tooltip for the current exercise type.
     */
    getMinimumSizeTooltip() {
        switch (this.exercise().type) {
            case ExerciseType.PROGRAMMING: {
                return 'artemisApp.plagiarism.minimumTokenCountTooltipProgrammingExercise';
            }
            case ExerciseType.TEXT: {
                return 'artemisApp.plagiarism.minimumSizeTooltipTextExercise';
            }
            default: {
                return '';
            }
        }
    }

    /**
     * Filters the comparisons visible in {@link PlagiarismSidebarComponent} according to the selected similarity range
     * selected by the user in the chart
     * @param range the range selected by the user in the chart by clicking on a chart bar
     */
    filterByChart(range: Range): void {
        const visibleComparisons = this.inspectorService.filterComparisons(range, this.plagiarismResult()?.comparisons);
        this.visibleComparisons.set(visibleComparisons);
        const index = this.plagiarismResult()?.comparisons?.indexOf(visibleComparisons[0]) ?? 0;
        this.sidebarOffset.set(index !== -1 ? index : 0);
        this.chartFilterApplied.set(true);
    }

    /**
     * Resets the filter applied by chart interaction
     */
    resetFilter(): void {
        this.visibleComparisons.set(this.plagiarismResult()?.comparisons);
        this.chartFilterApplied.set(false);
        this.sidebarOffset.set(0);
    }

    /**
     * Auxiliary method called if the "Run details" Button is clicked
     * This additional logic is necessary in order to update the {@link PlagiarismRunDetailsComponent#bucketDTOs}
     * @param flag emitted by {@link PlagiarismSidebarComponent#showRunDetailsChange}
     */
    showSimilarityDistribution(flag: boolean): void {
        this.resetFilter();
        this.getLatestPlagiarismResult();
        this.showRunDetails.set(flag);
    }

    /**
     * Auxiliary method that returns the comparison currently selected by the user
     */
    getSelectedComparison(): PlagiarismComparison {
        // as the id is unique, the filtered array should always have length 1
        return this.visibleComparisons()!.filter((comparison) => comparison.id === this.selectedComparisonId())[0];
    }

    /**
     * Switches the state if all plagiarism comparisons should be deleted
     */
    toggleDeleteAllPlagiarismComparisons(): void {
        this.deleteAllPlagiarismComparisons.update((deleteAll) => !deleteAll);
    }

    /**
     * Clean up plagiarism results and related objects belonging to this exercise
     */
    cleanUpPlagiarism(): void {
        this.plagiarismCasesService.cleanUpPlagiarism(this.exercise().id!, this.plagiarismResult()!.id!, this.deleteAllPlagiarismComparisons()).subscribe({
            next: () => {
                if (this.deleteAllPlagiarismComparisons()) {
                    this.deleteAllPlagiarismComparisons.set(false);
                    this.plagiarismResult.set(undefined);
                } else {
                    this.deleteAllPlagiarismComparisons.set(false);
                    this.getLatestPlagiarismResult();
                }
            },
        });
    }

    /**
     * Open the dialog that requires the user's confirmation before cleaning up plagiarism results.
     */
    openCleanUpModal() {
        this.cleanUpModalVisible.set(true);
    }

    /**
     * Confirm the clean-up: close the dialog and trigger the clean-up.
     */
    confirmCleanUp() {
        this.cleanUpModalVisible.set(false);
        this.cleanUpPlagiarism();
    }
}
