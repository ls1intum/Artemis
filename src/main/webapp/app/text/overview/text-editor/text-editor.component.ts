import { NgTemplateOutlet } from '@angular/common';
import { Component, HostListener, OnDestroy, OnInit, computed, effect, inject, input, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { ExerciseStatementStylesDirective } from 'app/foundation/directives/exercise-statement-styles.directive';
import { AlertService } from 'app/foundation/service/alert.service';
import { ParticipationService } from 'app/exercise/participation/participation.service';
import { RatingComponent } from 'app/exercise/rating/rating.component';
import { TeamSubmissionSyncComponent } from 'app/exercise/team-submission-sync/team-submission-sync.component';
import { TeamParticipateInfoBoxComponent } from 'app/exercise/team/team-participate/team-participate-info-box.component';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { TextEditorService } from 'app/text/overview/service/text-editor.service';
import dayjs from 'dayjs/esm';
import { Subject, Subscription, merge } from 'rxjs';
import { StudentParticipation, isPracticeMode } from 'app/exercise/shared/entities/participation/student-participation.model';
import { Participation } from 'app/exercise/shared/entities/participation/participation.model';
import { debounceTime, distinctUntilChanged, map, skip } from 'rxjs/operators';
import { TextSubmissionService } from 'app/text/overview/service/text-submission.service';
import { ComponentCanDeactivate } from 'app/foundation/guard/can-deactivate.model';
import { EditorViewingPurpose, ExerciseSubmission } from 'app/exercise/shared/exercise-submission.interface';
import { Feedback } from 'app/assessment/shared/entities/feedback.model';
import { hasExerciseDueDatePassed } from 'app/exercise/util/exercise.utils';
import { AssessmentSubmissionPanelComponent } from 'app/assessment/manage/assessment-submission-panel/assessment-submission-panel.component';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { StringCountService } from 'app/text/overview/service/string-count.service';
import { AccountService } from 'app/core/auth/account.service';
import { getAllResultsOfAllSubmissions, getLatestSubmissionResult, getNewestResult, setLatestSubmissionResult } from 'app/exercise/shared/entities/submission/submission.model';
import { AthenaResultNotificationTracker, getUnreferencedFeedback, isAthenaAIResult } from 'app/exercise/result/result.utils';
import { onError } from 'app/foundation/util/global.utils';
import { Course } from 'app/course/shared/entities/course.model';
import { getCourseFromExercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { faListAlt } from '@fortawesome/free-regular-svg-icons/faListAlt';
import { faChevronDown } from '@fortawesome/free-solid-svg-icons/faChevronDown';
import { faCircleNotch } from '@fortawesome/free-solid-svg-icons/faCircleNotch';
import { faEye } from '@fortawesome/free-solid-svg-icons/faEye';
import { MAX_SUBMISSION_TEXT_LENGTH } from 'app/foundation/constants/input.constants';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { ResizeableContainerComponent } from 'app/shared-ui/resizeable-container/resizeable-container.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FormsModule } from '@angular/forms';
import { TextResultComponent } from '../text-result/text-result.component';
import { GeneralFeedbackComponent } from 'app/exercise/general-feedback/general-feedback.component';
import { FeedbackBottomPanelComponent } from 'app/exercise/feedback-bottom-panel/feedback-bottom-panel.component';
import { FeedbackSplitComponent } from 'app/exercise/feedback-bottom-panel/feedback-split.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ProblemStatementDirective } from 'app/exercise/shared/problem-statement.directive';
import { onTextEditorTab } from 'app/foundation/util/text.utils';
import { TranslateService } from '@ngx-translate/core';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { FeedbackService } from 'app/exercise/feedback/services/feedback.service';

@Component({
    selector: 'jhi-text-editor',
    templateUrl: './text-editor.component.html',
    providers: [ParticipationService],
    styleUrls: ['./text-editor.component.css'],
    // The page gives its panel no padding, so the editor adds it, unless the assessed submission panel fills the panel to its
    // edges; an exam summary has its own frame.
    host: {
        class: 'block',
        '[class.text-editor--fill]': 'fillsPanel',
    },
    imports: [
        ExerciseStatementStylesDirective,
        ResizeableContainerComponent,
        TeamParticipateInfoBoxComponent,
        TranslateDirective,
        FormsModule,
        TeamSubmissionSyncComponent,
        TextResultComponent,
        GeneralFeedbackComponent,
        FeedbackBottomPanelComponent,
        FeedbackSplitComponent,
        NgTemplateOutlet,
        RatingComponent,
        FaIconComponent,
        ProblemStatementDirective,
        AssessmentSubmissionPanelComponent,
        TumAetUiTagComponent,
        ArtemisTranslatePipe,
    ],
})
export class TextEditorComponent implements OnInit, OnDestroy, ComponentCanDeactivate, ExerciseSubmission {
    private route = inject(ActivatedRoute);
    private textSubmissionService = inject(TextSubmissionService);
    private textService = inject(TextEditorService);
    private alertService = inject(AlertService);
    private participationWebsocketService = inject(ParticipationWebsocketService);
    private stringCountService = inject(StringCountService);
    private accountService = inject(AccountService);
    private translateService = inject(TranslateService);
    private feedbackService = inject(FeedbackService);

    readonly MAX_CHARACTER_COUNT = MAX_SUBMISSION_TEXT_LENGTH;
    protected readonly Result = Result;
    protected readonly hasExerciseDueDatePassed = hasExerciseDueDatePassed;

    viewingPurpose = input<EditorViewingPurpose>('owner');
    participationId = input<number>();
    expandProblemStatement = input<boolean>(true);
    inputExercise = input<TextExercise>();
    inputSubmission = input<TextSubmission>();
    inputParticipation = input<StudentParticipation>();
    isExamSummary = input<boolean>(false);

    readonly textExercise = signal<TextExercise>(undefined!);
    readonly participation = signal<StudentParticipation>(undefined!);
    readonly result = signal<Result>(undefined!);
    /** The result as shown to the user: like {@link result}, but with the full text of each long feedback instead of its preview. */
    readonly displayedResult = signal<Result | undefined>(undefined);
    readonly submission = signal<TextSubmission>(undefined!);
    readonly course = signal<Course | undefined>(undefined);
    readonly isSaving = signal(false);
    /** Whether the general feedback panel at the bottom of the page shows its content. */
    readonly generalFeedbackExpanded = signal(true);
    private textEditorInput = new Subject<string>();
    textEditorInputObservable = this.textEditorInput.asObservable();
    private submissionChange = new Subject<TextSubmission>();
    submissionObservable = this.buildSubmissionObservable();
    // Is submitting always enabled?
    readonly isAllowedToSubmitAfterDueDate = signal<boolean>(false);
    // answer is the text that is stored in the user interface
    readonly answer = signal<string>('');
    // indicates if the assessment due date is in the past. the assessment will not be loaded and displayed to the student if it is not.
    isAfterAssessmentDueDate = false;
    readonly examMode = signal(false);

    // indicates, that it is an exam exercise and the publishResults date is in the past
    isAfterPublishDate = false;
    readonly isOwnerOfParticipation = signal<boolean>(false);
    readonly isReadOnlyWithShowResult = signal(false);
    // The team works on one shared submission of the graded participation. A practice participation of a team exercise belongs to a single student, so it is not shared.
    readonly teamCollaborationEnabled = computed(() => !!this.textExercise()?.teamMode && !isPracticeMode(this.participation()));
    // Icon
    farListAlt = faListAlt;
    faChevronDown = faChevronDown;
    faCircleNotch = faCircleNotch;
    faEye = faEye;

    // used in the html template
    protected readonly onTextEditorTab = onTextEditorTab;

    participationUpdateListener?: Subscription;
    private examSummaryReload?: Subscription;
    private failedExamSummaryReloadResultId?: number;
    private examSummaryReloadResultId?: number;
    private loadedExamSummaryResultId?: number;
    readonly sortedHistoryResults = signal<Result[]>([]);
    hasAthenaResultForLatestSubmission = false;
    submissionId: number | undefined;
    resultId: number | undefined;

    private readonly athenaResultNotificationTracker = new AthenaResultNotificationTracker();

    constructor() {
        effect(() => {
            const result = this.result();
            this.displayedResult.set(result);
            void this.showLongFeedbackTexts(result);
        });
    }

    /**
     * Shows the given result with the full text of its long feedback once that has loaded. A result that has been
     * replaced in the meantime is not shown again, and a failed load keeps the preview.
     */
    private async showLongFeedbackTexts(result: Result | undefined): Promise<void> {
        const feedbacks = result?.feedbacks;
        if (!result || !feedbacks?.length) {
            return;
        }
        try {
            const fullFeedbacks = await this.feedbackService.loadLongFeedbackTexts(feedbacks);
            if (fullFeedbacks !== feedbacks && this.result() === result) {
                this.displayedResult.set(cloneWith(result, { feedbacks: fullFeedbacks }));
            }
        } catch {
            // The request has already shown an error alert; the preview stays visible.
        }
    }

    ngOnInit() {
        if (this.inputValuesArePresent()) {
            this.setupComponentWithInputValues();
        } else {
            const participationId = this.participationId() !== undefined ? this.participationId() : Number(this.route.snapshot.paramMap.get('participationId'));
            this.submissionId = Number(this.route.snapshot.paramMap.get('submissionId')) || undefined;

            if (Number.isNaN(participationId)) {
                this.alertService.error('artemisApp.textExercise.error');
                return;
            }

            // When participationId is provided as input (e.g. in exam summary), route params won't contain it,
            // so we fetch directly instead of relying on the route.params subscription to trigger the fetch.
            if (this.participationId() !== undefined) {
                this.textService.get(participationId!, this.resultId, this.viewingPurpose()).subscribe({
                    next: (data: StudentParticipation) => {
                        this.updateParticipation(data, this.submissionId, this.resultId);
                        this.participationWebsocketService.addParticipation(this.participation(), this.textExercise());
                    },
                    error: (error: HttpErrorResponse) => onError(this.alertService, error),
                });
                this.isReadOnlyWithShowResult.set(!!this.submissionId);
            } else {
                this.route.params?.subscribe((params) => {
                    const newSubmissionId = Number(this.route.snapshot.paramMap.get('submissionId')) || undefined;
                    const newResultId = Number(this.route.snapshot.paramMap.get('resultId')) || undefined;
                    const newParticipationId = Number(params['participationId']);
                    const participationChanged = !Number.isNaN(newParticipationId) && newParticipationId !== this.participation()?.id;
                    const submissionOrResultChanged = newSubmissionId !== this.submissionId || newResultId !== this.resultId;
                    this.submissionId = newSubmissionId;
                    this.resultId = newResultId;
                    this.isReadOnlyWithShowResult.set(!!newSubmissionId);
                    if (participationChanged || submissionOrResultChanged) {
                        const participationIdToFetch = !Number.isNaN(newParticipationId) ? newParticipationId : this.participation()?.id;
                        if (participationIdToFetch === undefined) {
                            return;
                        }
                        this.textService.get(participationIdToFetch, this.resultId, this.viewingPurpose()).subscribe({
                            next: (data: StudentParticipation) => {
                                this.updateParticipation(data, this.submissionId, this.resultId);
                            },
                            error: (error: HttpErrorResponse) => onError(this.alertService, error),
                        });
                    } else {
                        this.updateParticipation(this.participation(), this.submissionId, this.resultId);
                    }
                });

                this.isReadOnlyWithShowResult.set(!!this.submissionId);
            }
        }
        this.participationUpdateListener?.unsubscribe();
        // Triggers on new result received
        this.participationUpdateListener = this.participationWebsocketService
            .subscribeForParticipationChanges()
            .pipe(skip(1))
            .subscribe((updatedParticipation: Participation | undefined) => {
                if (!updatedParticipation) {
                    return;
                }
                // subscribeForParticipationChanges() is backed by a single app-wide BehaviorSubject, so every
                // text-editor instance receives every participation change (including the ones emitted by other
                // instances when they call addParticipation()). Without this guard, multiple editors rendered
                // together - e.g. several text exercises in the exam result summary - would all overwrite their
                // own exercise/submission state with whichever participation was added last, making every text
                // summary display the last exercise. Only react to changes for our own participation.
                if (updatedParticipation?.id !== this.participation()?.id) {
                    return;
                }
                const changedParticipation = updatedParticipation as StudentParticipation;
                const athenaResults = this.athenaResultNotificationTracker.resultsToNotify(changedParticipation.submissions);
                for (const athenaResult of athenaResults) {
                    if (athenaResult.successful === false) {
                        this.alertService.error('artemisApp.exercise.athenaFeedbackFailed');
                    } else {
                        this.alertService.success('artemisApp.exercise.athenaFeedbackSuccessful', { title: this.textExercise()?.title ?? '' });
                        this.hasAthenaResultForLatestSubmission = true;
                    }
                }
                // The tracker has already counted these results as notified, so a reload that failed is retried from its own record.
                const newestResultId = getNewestResult(athenaResults.filter((result) => result.successful !== false))?.id;
                // A reload only returns the requested result, so an older one completing later must not replace the newer feedback.
                const isNewerThanReloaded = newestResultId !== undefined && newestResultId > (this.examSummaryReloadResultId ?? -1);
                const resultIdToReload = isNewerThanReloaded ? newestResultId : this.failedExamSummaryReloadResultId;
                // The reloaded participation holds the text blocks that the websocket copy lacks, so an update without a newer result keeps it.
                const newestUpdateResultId = getNewestResult(getAllResultsOfAllSubmissions(changedParticipation.submissions))?.id;
                const isOlderThanLoaded = this.isExamSummary() && newestUpdateResultId !== undefined && newestUpdateResultId <= (this.loadedExamSummaryResultId ?? -1);
                if (!isOlderThanLoaded) {
                    this.updateParticipation(changedParticipation, this.submissionId, this.resultId);
                }
                if (resultIdToReload !== undefined && this.isExamSummary() && this.participation()?.id !== undefined) {
                    this.reloadForExamSummary(resultIdToReload);
                }
            });
    }

    /**
     * Loads the participation with the given result again for the exam summary. Only the latest reload may write its
     * answer back, so an earlier one is cancelled rather than left to replace it. Starting it also supersedes a failed
     * reload, so a later update does not retry the older result and cancel this one.
     *
     * @param resultId the id of the result to load the participation with
     */
    private reloadForExamSummary(resultId: number): void {
        this.examSummaryReload?.unsubscribe();
        this.failedExamSummaryReloadResultId = undefined;
        this.examSummaryReloadResultId = resultId;
        this.examSummaryReload = this.textService.get(this.participation().id!, resultId, this.viewingPurpose()).subscribe({
            next: (data) => {
                this.loadedExamSummaryResultId = resultId;
                this.updateParticipation(data, this.submissionId, resultId);
            },
            error: (error: HttpErrorResponse) => {
                this.failedExamSummaryReloadResultId = resultId;
                onError(this.alertService, error);
            },
        });
    }

    private inputValuesArePresent(): boolean {
        return !!(this.inputExercise() || this.inputSubmission() || this.inputParticipation());
    }

    /**
     * Uses values directly passed to this component instead of subscribing to a participation to save resources
     *
     * <i>e.g. used within {@link ExamResultSummaryComponent} and the respective {@link ModelingExamSummaryComponent}
     * as directly after the exam no grading is present and only the student solution shall be displayed </i>
     * @private
     */
    private setupComponentWithInputValues() {
        if (this.inputExercise() !== undefined) {
            this.textExercise.set(this.inputExercise()!);
            this.examMode.set(!!this.textExercise().exerciseGroup);
        }
        if (this.inputSubmission() !== undefined) {
            this.submission.set(this.inputSubmission()!);
        }
        if (this.inputParticipation() !== undefined) {
            this.participation.set(this.inputParticipation()!);
        }

        if (this.submission()?.text) {
            this.answer.set(this.submission().text ?? '');
        }

        if (this.participation() && this.textExercise()) {
            this.athenaResultNotificationTracker.markAsNotified(this.participation().submissions);
            this.participationWebsocketService.addParticipation(this.participation(), this.textExercise());
        }
    }

    /**
     * Updates the participation, the submission selected can be chosen through submissionId, default undefined means latest
     * @param participation The participation data
     * @param submissionId The id of the submission of choice. undefined value defaults to the latest submission
     * @param resultId The id of the specific result to display. undefined value defaults to the latest assessment
     */
    private updateParticipation(participation: StudentParticipation, submissionId: number | undefined = undefined, resultId: number | undefined = undefined) {
        if (participation) {
            this.participation.set(participation);
        } else {
            return;
        }
        // Results that arrive with the participation are already shown, so re-emitting them must not notify.
        this.athenaResultNotificationTracker.markAsNotified(participation.submissions);
        this.textExercise.set(this.participation().exercise as TextExercise);
        this.examMode.set(!!this.textExercise().exerciseGroup);
        this.textExercise().studentParticipations = [this.participation()];
        this.checkIfSubmitAlwaysEnabled();
        this.isAfterAssessmentDueDate = !!this.textExercise().course && (!this.textExercise().assessmentDueDate || dayjs().isAfter(this.textExercise().assessmentDueDate));
        this.isAfterPublishDate = !!this.textExercise().exerciseGroup?.exam?.publishResultsDate && dayjs().isAfter(this.textExercise().exerciseGroup!.exam!.publishResultsDate);
        this.course.set(getCourseFromExercise(this.textExercise()));
        this.sortedHistoryResults.set(
            participation.submissions
                ?.flatMap((submission) => {
                    return (
                        submission.results
                            ?.filter((result) => this.canDisplayResult(result))
                            .map((result) => {
                                result.submission = submission;
                                return result;
                            }) ?? []
                    );
                })
                .sort((a, b) => (a.id ?? 0) - (b.id ?? 0)) || [],
        );

        if (this.participation().submissions?.length) {
            if (submissionId) {
                const foundSubmission = this.participation().submissions!.find((sub) => sub.id === submissionId)!;
                if (foundSubmission) {
                    this.submission.set(foundSubmission);
                } else {
                    this.submission.set(
                        this.participation()
                            .submissions!.sort((a, b) => (a.id ?? 0) - (b.id ?? 0))
                            .last() as TextSubmission,
                    );
                }
            } else {
                this.submission.set(
                    this.participation()
                        .submissions!.sort((a, b) => (a.id ?? 0) - (b.id ?? 0))
                        .last() as TextSubmission,
                );
            }

            setLatestSubmissionResult(this.submission(), getLatestSubmissionResult(this.submission()));
            // Keep raw requests on the submission for request locks and quota; select the assessment independently.
            const latestDisplayableResult = getNewestResult(this.submission().results?.filter((result) => this.canDisplayResult(result)));
            this.hasAthenaResultForLatestSubmission =
                this.submission().results?.some((result) => result.assessmentType === AssessmentType.AUTOMATIC_ATHENA && result.successful === true) ?? false;

            // If resultId is provided, find the specific result; otherwise use the latest assessment.
            if (resultId && this.submission()?.results) {
                const specificResult = this.submission().results?.find((result) => result.id === resultId);
                this.result.set((specificResult || latestDisplayableResult)!);
            } else if (!this.submission()?.results) {
                this.result.set(this.sortedHistoryResults().last()!);
            } else {
                this.result.set(latestDisplayableResult!);
            }
            if (this.result() && !this.result().submission) {
                this.result().submission = this.submission();
            }

            if (this.submission()?.text) {
                this.answer.set(this.submission().text ?? '');
            } else {
                // handles the case when a submission is empty
                this.answer.set('');
            }
        }
        // check whether the student looks at the result
        this.isOwnerOfParticipation.set(this.accountService.isOwnerOfParticipation(this.participation()));
    }

    private canDisplayResult(result: Result): boolean {
        return result.assessmentType !== AssessmentType.AUTOMATIC_ATHENA || result.successful === true;
    }

    ngOnDestroy() {
        // Auto-save unsaved changes when navigating away from the component.
        // This ensures students don't lose their work if they accidentally navigate away
        // without explicitly saving their text submission.
        if (!this.canDeactivate() && this.textExercise().id) {
            let newSubmission = new TextSubmission();
            if (this.submission()) {
                newSubmission = this.submission();
            }
            newSubmission.text = this.answer();
            if (this.submission()?.id) {
                this.textSubmissionService.update(newSubmission, this.textExercise().id!).subscribe((response) => {
                    this.submission.set(response.body!);
                    setLatestSubmissionResult(this.submission(), getLatestSubmissionResult(this.submission()));
                    // Reconnect the submission to its participation so that the submission status
                    // is displayed correctly in the result component after auto-save.
                    if (this.submission().participation) {
                        this.submission().participation!.submissions = [this.submission()];
                        this.participationWebsocketService.addParticipation(this.submission().participation as StudentParticipation, this.textExercise());
                    }
                });
            }
        }

        this.participationUpdateListener?.unsubscribe();
        this.examSummaryReload?.unsubscribe();
        if (this.participation()) {
            this.participationWebsocketService.unsubscribeForLatestResultOfParticipation(this.participation().id!, this.textExercise());
        }
    }

    private checkIfSubmitAlwaysEnabled() {
        const isInitializationAfterDueDate =
            this.textExercise().dueDate && this.participation().initializationDate && dayjs(this.participation().initializationDate).isAfter(this.textExercise().dueDate);
        this.isAllowedToSubmitAfterDueDate.set(!!isInitializationAfterDueDate && !this.participation().testRun && !dayjs().isAfter(this.participation().individualDueDate));
    }

    get isAutomaticResult(): boolean {
        return this.result()?.assessmentType === AssessmentType.AUTOMATIC_ATHENA;
    }
    /** True, if the due date is after the current date, or there is no due date, or the participation is a practice run */
    get isBeforeDueDate(): boolean {
        return (
            !this.examMode() &&
            (!!this.participation()?.testRun || (!!this.textExercise() && (!this.textExercise().dueDate || !hasExerciseDueDatePassed(this.textExercise(), this.participation()))))
        );
    }

    /** True, if the student may still change the submission: before the due date, and while no assessor has started on it */
    get isActive(): boolean {
        return this.isBeforeDueDate && (!this.result() || this.isAutomaticResult);
    }

    /**
     * Check whether or not a result exists and if, returns the unreferenced feedback of it
     */
    get unreferencedFeedback(): Feedback[] | undefined {
        const result = this.displayedResult();
        return result ? getUnreferencedFeedback(result.feedbacks) : undefined;
    }

    /**
     * Whether the result is AI feedback that contains no feedback at all. Such a result is complete, so it is not
     * shown as a pending assessment.
     */
    get isAthenaResultWithoutFeedback(): boolean {
        const result = this.result();
        return !!result && isAthenaAIResult(result) && result.successful === true && !result.feedbacks?.length;
    }

    /**
     * Whether the general feedback sits in the panel at the bottom of the page, as in the code editor. An exam summary is one
     * long page that a fixed panel would cut, so it keeps the feedback below the submission.
     */
    get showsGeneralFeedbackPanel(): boolean {
        return this.showsAssessedSubmission && !this.isExamSummary() && !!this.unreferencedFeedback?.length;
    }

    toggleGeneralFeedback(): void {
        this.generalFeedbackExpanded.update((expanded) => !expanded);
    }

    /**
     * Whether the page shows the box to write in rather than the submission read-only. The submission is saved with the submit button, not
     * automatically, and stays open until the due date, whatever result may exist; after that it is locked and waits for its assessment.
     * An assessed submission (feedback to show) is read-only with its feedback.
     */
    get isEditing(): boolean {
        if (this.isReadOnlyWithShowResult() || this.showsAssessedSubmission) {
            return false;
        }
        return this.isExamSummary() ? !this.result() : this.isBeforeDueDate || this.isAllowedToSubmitAfterDueDate();
    }

    /** Whether the box to write in accepts input: not in an exam summary, which only shows what was handed in. */
    get canWrite(): boolean {
        return this.isEditing && !this.isExamSummary();
    }

    /** Whether the page fills its panel to the edges: an assessed submission does, and so does the editor of a student who is still writing. */
    get fillsPanel(): boolean {
        return this.showsAssessedSubmission || !this.isExamSummary();
    }

    /** Whether the student reads an assessed submission, which the submission panel of the assessment page then frames. */
    get showsAssessedSubmission(): boolean {
        const result = this.result();
        return !!result?.feedbacks?.length && (!this.isAutomaticResult || this.isExamSummary() || this.isReadOnlyWithShowResult());
    }

    get wordCount(): number {
        return this.stringCountService.countWords(this.answer());
    }

    get characterCount(): number {
        return this.stringCountService.countCharacters(this.answer());
    }

    canDeactivate(): boolean {
        if (!this.submission()) {
            return true;
        }
        // an untouched submission has no text, whereas the answer is normalised to an empty string
        return (this.submission().text ?? '') === this.answer();
    }

    /**
     * Displays the alert for confirming refreshing or closing the page if there are unsaved changes
     * NOTE: while the beforeunload event might be deprecated in the future, it is currently the only way to display a confirmation dialog when the user tries to leave the page
     * @param event the beforeunload event
     */
    @HostListener('window:beforeunload', ['$event'])
    unloadNotification(event: BeforeUnloadEvent) {
        if (!this.canDeactivate()) {
            event.preventDefault();
            return this.translateService.instant('pendingChanges');
        }
        return true;
    }

    submitExercise() {
        if (this.isSaving()) {
            return;
        }

        if (!this.submission()) {
            return;
        }

        this.isSaving.set(true);
        this.submission.set(this.submissionForAnswer(this.answer()));
        const submissionToCreateOrUpdate = this.submission();
        // id undefined creates a new submission and setting results to undefined prevents foreign key constraints when deleting results from submission
        if (this.hasAthenaResultForLatestSubmission) {
            submissionToCreateOrUpdate.id = undefined;
            submissionToCreateOrUpdate.results = undefined;
        } else {
            setLatestSubmissionResult(submissionToCreateOrUpdate, getLatestSubmissionResult(this.submission()));
        }

        this.textSubmissionService.update(submissionToCreateOrUpdate, this.textExercise().id!).subscribe({
            next: (response) => {
                this.submission.set(response.body!);
                if (this.participation().team) {
                    // Make sure the team is not lost during update
                    const studentParticipation = this.submission().participation as StudentParticipation;
                    studentParticipation.team = this.participation().team;
                }
                setLatestSubmissionResult(this.submission(), getLatestSubmissionResult(this.submission()));
                this.submissionChange.next(this.submission());
                // reconnect so that the submission status is displayed correctly in the result.component
                this.submission().participation!.submissions = [this.submission()];
                this.participation.set(this.submission().participation as StudentParticipation);
                this.participation().exercise = this.textExercise();
                this.participationWebsocketService.addParticipation(this.participation(), this.textExercise());
                this.textExercise().studentParticipations = [this.participation()];
                this.result.set(getLatestSubmissionResult(this.submission())!);
                this.isSaving.set(false);
                if (!this.isAllowedToSubmitAfterDueDate()) {
                    this.alertService.success('entity.action.submitSuccessfulAlert');
                    this.hasAthenaResultForLatestSubmission = false;
                } else {
                    this.alertService.warning('entity.action.submitDueDateMissedAlert');
                }
            },
            error: (err: HttpErrorResponse) => {
                this.alertService.error(err.error.message);
                this.isSaving.set(false);
            },
        });
    }

    /**
     * Stream of submissions being emitted on:
     * 1. text editor input after a debounce time of 2 seconds
     * 2. manually triggered change on submission (e.g. when submit was clicked)
     */
    private buildSubmissionObservable() {
        const textEditorStream = this.textEditorInput
            .asObservable()
            .pipe(debounceTime(2000), distinctUntilChanged())
            .pipe(map((answer: string) => this.submissionForAnswer(answer)));
        const submissionChangeStream = this.submissionChange.asObservable();
        return merge(textEditorStream, submissionChangeStream);
    }

    private submissionForAnswer(answer: string): TextSubmission {
        // The submission signal starts out unset (`undefined!`), which the previous spread tolerated by yielding a
        // bare object; fall back to a fresh submission so the behaviour is unchanged.
        return cloneWith(this.submission() ?? new TextSubmission(), { text: answer, language: this.textService.predictLanguage(answer) });
    }

    onReceiveSubmissionFromTeam(submission: TextSubmission) {
        submission.participation!.exercise = this.textExercise();
        submission.participation!.submissions = [submission];
        // Keep the existing team on the participation
        const studentParticipation = submission.participation as StudentParticipation;
        studentParticipation.team = this.participation().team;
        this.updateParticipation(studentParticipation);
    }

    onTextEditorInput(event: Event) {
        this.textEditorInput.next((event.target as HTMLTextAreaElement).value);
    }
}
