import { Component, Injector, OnInit, afterNextRender, computed, effect, inject, signal, viewChild } from '@angular/core';
import { Location } from '@angular/common';
import { UnreferencedFeedbackComponent } from 'app/exercise/unreferenced-feedback/unreferenced-feedback.component';
import { firstValueFrom } from 'rxjs';
import { AlertService } from 'app/foundation/service/alert.service';
import { UMLDiagramType } from '@tumaet/apollon';
import { UMLModel, importDiagram } from '@tumaet/apollon/model';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { AccountService } from 'app/core/auth/account.service';
import { HttpErrorResponse } from '@angular/common/http';
import { TranslateService } from '@ngx-translate/core';
import { getTotalMaxPoints } from 'app/exercise/util/exercise.utils';
import dayjs from 'dayjs/esm';
import { ComplaintService } from 'app/assessment/shared/services/complaint.service';
import { ModelingSubmission } from 'app/modeling/shared/entities/modeling-submission.model';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { ModelingSubmissionService } from 'app/modeling/overview/modeling-submission/modeling-submission.service';
import { Feedback, FeedbackHighlightColor, FeedbackSuggestionType, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { Complaint, ComplaintType } from 'app/assessment/shared/entities/complaint.model';
import { ModelingAssessmentService } from 'app/modeling/manage/assess/modeling-assessment.service';
import { assessmentNavigateBack } from 'app/foundation/util/navigate-back.util';
import { AssessmentScore, StructuredGradingCriterionService } from 'app/exercise/structured-grading-criterion/structured-grading-criterion.service';
import { AssessmentSubmissionPanelComponent } from 'app/assessment/manage/assessment-submission-panel/assessment-submission-panel.component';
import { Submission, getSubmissionResultByCorrectionRound, getSubmissionResultById } from 'app/exercise/shared/entities/submission/submission.model';
import { getExerciseDashboardLink, getLinkToSubmissionAssessment } from 'app/foundation/util/navigation.utils';
import { ExerciseType, getCourseFromExercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { SubmissionService } from 'app/exercise/submission/submission.service';
import { ExampleSubmissionApi } from 'app/openapi/api/example-submission-api';
import { onError } from 'app/foundation/util/global.utils';
import { AssessmentNotPossibleYetState, alertIfAssessmentNotPossibleYet, getAssessmentNotPossibleYetState } from 'app/assessment/shared/util/assessment-availability.util';
import { parseCorrectionRound } from 'app/assessment/shared/util/correction-round.util';
import { AssessmentNotPossibleYetComponent } from 'app/assessment/shared/assessment-not-possible-yet/assessment-not-possible-yet.component';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { parseJson } from 'app/foundation/util/json.util';
import { Course } from 'app/course/shared/entities/course.model';
import { isAllowedToModifyFeedback, isAssessorOfResult } from 'app/assessment/manage/services/assessment.service';
import { AssessmentAfterComplaint } from 'app/assessment/manage/complaints-for-tutor/complaints-for-tutor.component';
import { AthenaService } from 'app/assessment/shared/services/athena.service';
import { AssessmentLayoutComponent } from 'app/assessment/manage/assessment-layout/assessment-layout.component';
import { ComplaintsForTutorComponent } from 'app/assessment/manage/complaints-for-tutor/complaints-for-tutor.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ModelingAssessmentComponent } from '../modeling-assessment.component';
import { FeedbackSuggestionsBannerComponent } from 'app/assessment/manage/feedback-suggestions-banner/feedback-suggestions-banner.component';
import { ModelingAssessmentTopRightDirective } from 'app/modeling/manage/assess/modeling-assessment-top-right.directive';
import { ModelingAssessmentLegendComponent, ModelingAssessmentLegendHighlight } from 'app/modeling/manage/assess/modeling-assessment-legend/modeling-assessment-legend.component';
import { AssessmentWorkspaceComponent } from 'app/assessment/manage/assessment-workspace/assessment-workspace.component';
import { AssessmentInstructionsTabsComponent } from 'app/assessment/manage/assessment-instructions/assessment-instructions-tabs/assessment-instructions-tabs.component';
import { AssessmentInstructionsComponent } from 'app/assessment/manage/assessment-instructions/assessment-instructions/assessment-instructions.component';
import { AssessmentNoteComponent } from 'app/assessment/manage/assessment-note/assessment-note.component';
import {
    AssessmentDetailsHeaderComponent,
    AssessmentDetailsTab,
    assessmentDetailsRailItems,
    isAssessmentDetailsTab,
} from 'app/assessment/manage/assessment-details-header/assessment-details-header.component';
import { AssessmentNote } from 'app/assessment/shared/entities/assessment-note.model';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { AiExperienceOptInService } from 'app/logos/ai-experience-opt-in.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MODULE_FEATURE_ATHENA } from 'app/app.constants';
import { FEEDBACK_CREDITS_OUT_OF_BOUNDS, alertUpdateAfterComplaintFailure, isCreditsOutOfBounds } from 'app/assessment/shared/util/feedback-credits-bounds.util';

@Component({
    selector: 'jhi-modeling-assessment-editor',
    templateUrl: './modeling-assessment-editor.component.html',
    styleUrls: ['./modeling-assessment-editor.component.css'],
    imports: [
        AssessmentLayoutComponent,
        ComplaintsForTutorComponent,
        TranslateDirective,
        ModelingAssessmentComponent,
        AssessmentWorkspaceComponent,
        AssessmentInstructionsComponent,
        AssessmentInstructionsTabsComponent,
        AssessmentNoteComponent,
        AssessmentDetailsHeaderComponent,
        AssessmentSubmissionPanelComponent,
        UnreferencedFeedbackComponent,
        RouterLink,
        FeedbackSuggestionsBannerComponent,
        ModelingAssessmentTopRightDirective,
        ModelingAssessmentLegendComponent,
        AssessmentNotPossibleYetComponent,
        TumAetUiButtonDirective,
        TumAetUiMessageComponent,
    ],
})
export class ModelingAssessmentEditorComponent implements OnInit {
    private alertService = inject(AlertService);
    private injector = inject(Injector);
    private datePipe = inject(ArtemisDatePipe);
    private router = inject(Router);
    private route = inject(ActivatedRoute);
    private modelingSubmissionService = inject(ModelingSubmissionService);
    private modelingAssessmentService = inject(ModelingAssessmentService);
    private accountService = inject(AccountService);
    private aiExperienceOptInService = inject(AiExperienceOptInService);
    private location = inject(Location);
    private translateService = inject(TranslateService);
    private complaintService = inject(ComplaintService);
    private structuredGradingCriterionService = inject(StructuredGradingCriterionService);
    private submissionService = inject(SubmissionService);
    private exampleSubmissionApi = inject(ExampleSubmissionApi);
    private athenaService = inject(AthenaService);
    private profileService = inject(ProfileService);

    /** Awarded, deducted and final points, scored as saving the assessment would; shown in the header of the submission panel. */
    readonly scoreSummary = signal<AssessmentScore>({ awarded: 0, deducted: 0, total: 0 });
    readonly submission = signal<ModelingSubmission | undefined>(undefined);
    readonly model = signal<UMLModel | undefined>(undefined);
    readonly modelingExercise = signal<ModelingExercise | undefined>(undefined);
    readonly course = signal<Course | undefined>(undefined);
    /** Feedback is mutated in place, so equal references must still notify consumers. */
    readonly result = signal<Result | undefined>(undefined, { equal: () => false });
    referencedFeedback: Feedback[] = [];
    readonly unreferencedFeedback = signal<Feedback[]>([]);
    automaticFeedback: Feedback[] = [];
    readonly highlightedElements = signal<Map<string, string>>(undefined!);
    readonly highlightMissingFeedback = signal(false);

    readonly legendHighlights = computed<ModelingAssessmentLegendHighlight[]>(() => {
        const highlights: ModelingAssessmentLegendHighlight[] = [];
        if (this.hasAutomaticFeedback() && !this.result()?.completionDate) {
            highlights.push({
                color: FeedbackHighlightColor.CYAN,
                text: this.isFeedbackSuggestionsEnabled()
                    ? 'artemisApp.modelingAssessment.legend.aiFeedbackSuggestions'
                    : 'artemisApp.modelingAssessment.legend.automaticAssessment',
                info: this.isFeedbackSuggestionsEnabled()
                    ? 'artemisApp.assessment.feedbackSuggestions.generativeAIAssessmentInfo'
                    : 'artemisApp.assessment.feedbackSuggestions.automaticAssessmentAvailable',
            });
        }
        if (this.highlightMissingFeedback()) {
            highlights.push({ color: FeedbackHighlightColor.RED, text: 'artemisApp.modelingAssessment.legend.missingAssessment' });
        }
        return highlights;
    });

    readonly assessmentsAreValid = signal(false);
    readonly nextSubmissionBusy = signal<boolean>(false);
    courseId!: number;
    examId = 0;
    exerciseId!: number;
    exerciseGroupId!: number;
    readonly exerciseDashboardLink = signal<string[]>([]);
    userId!: number;
    readonly isAssessor = signal(false);
    readonly complaint = signal<Complaint>(undefined!);
    ComplaintType = ComplaintType;
    readonly isLoading = signal(true);
    readonly loadingFeedbackSuggestions = signal(false);
    readonly isTestRun = signal(false);
    readonly hasAutomaticFeedback = signal(false);
    readonly hasAssessmentDueDatePassed = signal<boolean>(false);
    readonly correctionRound = signal(0);
    private correctionRoundFromUrl = 0;
    readonly resultId = signal<number>(0);
    readonly loadingInitialSubmission = signal(true);
    readonly assessmentNotPossibleYet = signal<AssessmentNotPossibleYetState | undefined>(undefined);
    highlightDifferences = false;
    isApollonModelLoaded = false;
    /** The open tab of the general feedback and notes panel. */
    readonly detailsTab = signal<AssessmentDetailsTab>('feedback');
    /** The icons of the collapsed details panel: one for each of its tabs. */
    readonly detailsRailItems = computed(() => assessmentDetailsRailItems({ complaintType: this.complaint()?.complaintType }));

    /** Opens the details tab whose icon was clicked in the collapsed panel. */
    selectDetailsTab(id: string): void {
        if (isAssessmentDetailsTab(id)) {
            this.detailsTab.set(id);
        }
    }
    /** The complaint whose tab was already opened for the assessor, so it is not opened again on every change. */
    private complaintTabOpenedFor?: number;

    private readonly unreferencedFeedbackList = viewChild(UnreferencedFeedbackComponent);
    /** The instructions, whose tabs the header of the instructions panel shows. */
    protected readonly instructions = viewChild(AssessmentInstructionsComponent);

    private cancelConfirmationText!: string;

    constructor() {
        const translateService = this.translateService;

        translateService.get('artemisApp.modelingAssessmentEditor.messages.confirmCancel').subscribe((text) => (this.cancelConfirmationText = text));

        // Answering the complaint is what the page is opened for, so its tab opens once for each complaint that still
        // awaits a response. The assessor can then switch to the general feedback without being sent back. The tab is only
        // selected once rendered: the tab list falls back to its first tab for a value none of its tabs has.
        effect(() => {
            const complaint = this.complaint();
            if (complaint?.id !== undefined && complaint.accepted === undefined && complaint.id !== this.complaintTabOpenedFor) {
                this.complaintTabOpenedFor = complaint.id;
                afterNextRender(() => this.detailsTab.set('complaint'), { injector: this.injector });
            }
        });
    }

    private get feedback(): Feedback[] {
        return [...this.referencedFeedback, ...this.unreferencedFeedback()];
    }

    allAssessmentFeedbacks(): Feedback[] {
        return this.feedback;
    }

    readonly getTotalMaxPoints = getTotalMaxPoints;

    onAssessmentNoteChange(assessmentNote: AssessmentNote): void {
        const result = this.result();
        if (result) {
            result.assessmentNote = assessmentNote;
        }
    }

    /** Adds a general feedback from the plus button of the general feedback tab. */
    addGeneralFeedback(): void {
        this.unreferencedFeedbackList()?.addUnreferencedFeedback();
    }

    /**
     * Whether the private tutor note has text, marked on its tab. A plain method, not a computed: the note is edited in place
     * on the result, which a computed would not notice.
     */
    hasTutorNote(): boolean {
        return !!this.result()?.assessmentNote?.note;
    }

    readonly isFeedbackSuggestionsEnabled = computed(
        () => Boolean(getCourseFromExercise(this.modelingExercise())?.athenaGradingFeedbackEnabled) && this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATHENA),
    );

    readonly requiresAiExperienceOptIn = computed(() => this.isFeedbackSuggestionsEnabled() && !this.aiExperienceOptInService.hasAcceptedAiUsage());
    readonly hasChosenNoAi = computed(() => this.aiExperienceOptInService.hasChosenNoAi());

    onOptInToAiFeedbackSuggestions(): void {
        // The router can reuse this component for another submission while the modal or the preference update is
        // pending; only fetch for the submission that showed the hint, and only while it is still unassessed.
        const submissionAtPrompt = this.submission();
        const resultAtPrompt = this.result();
        this.aiExperienceOptInService.promptForAiUsage(() => {
            if (this.submission() !== submissionAtPrompt || this.result() !== resultAtPrompt || !this.isEligibleForFeedbackSuggestions(this.feedback)) {
                return;
            }
            void this.fetchAndApplyFeedbackSuggestions();
        });
    }

    canApplyFeedbackSuggestions(): boolean {
        return this.isEligibleForFeedbackSuggestions(this.feedback);
    }

    /** Whether Athena suggestions may be added to the current assessment, i.e. it has no feedback from an assessor yet. */
    private isEligibleForFeedbackSuggestions(feedbacks: Feedback[]): boolean {
        const automaticFeedbackCount = feedbacks.filter((feedback) => feedback.type === FeedbackType.AUTOMATIC).length;
        // Referenced modeling suggestions are typed AUTOMATIC (unlike programming/text, which use MANUAL), so an
        // adapted suggestion still counts toward automaticFeedbackCount above even though it is no longer a fresh
        // assessment. Excluding any feedback that already carries a suggestion marker keeps this a genuine
        // "nothing assessed yet" check instead of re-fetching (and re-appending) suggestions on every reload.
        const hasPersistedSuggestions = feedbacks.some((feedback) => Feedback.getFeedbackSuggestionType(feedback) !== FeedbackSuggestionType.NO_SUGGESTION);
        return this.isFeedbackSuggestionsEnabled() && !hasPersistedSuggestions && feedbacks.length === automaticFeedbackCount;
    }

    ngOnInit() {
        void this.accountService.identity().then((user) => {
            this.userId = user!.id!;
        });

        this.route.queryParamMap.subscribe((queryParams) => {
            this.isTestRun.set(queryParams.get('testRun') === 'true');
            // The URL decides the round, and an unusable value means the first one; see parseCorrectionRound for why
            // Number() alone will not do. Only remembered here, not shown yet; see correctionRoundFromUrl.
            this.correctionRoundFromUrl = parseCorrectionRound(queryParams.get('correction-round'));
        });
        this.route.paramMap.subscribe((params) => {
            this.assessmentNotPossibleYet.set(undefined);
            this.courseId = Number(params.get('courseId'));
            this.exerciseId = Number(params.get('exerciseId'));
            if (params.has('examId')) {
                this.examId = Number(params.get('examId'));
                this.exerciseGroupId = Number(params.get('exerciseGroupId'));
            }

            this.exerciseDashboardLink.set(getExerciseDashboardLink(this.courseId, this.exerciseId, this.examId, this.isTestRun()));

            const submissionId = params.get('submissionId');
            this.resultId.set(Number(params.get('resultId')) || 0);
            this.correctionRound.set(this.correctionRoundFromUrl);
            if (submissionId === 'new') {
                this.loadRandomSubmission(this.exerciseId);
            } else {
                this.loadSubmission(Number(submissionId));
            }
        });
    }

    private async loadFeedbackSuggestions(exercise: ModelingExercise, submission: Submission): Promise<Feedback[]> {
        try {
            return (await firstValueFrom(this.athenaService.getModelingFeedbackSuggestions(exercise, submission))) ?? [];
        } catch (error) {
            if ((error as HttpErrorResponse)?.error?.errorKey === 'llmSelectionRequired') {
                // The assessor's AI Experience choice changed (e.g. in another tab) between this tab caching it and
                // this request; refresh so the opt-in hint reacts instead of showing a generic failure.
                await firstValueFrom(this.aiExperienceOptInService.refreshAiExperience());
            } else {
                this.alertService.error('artemisApp.modelingAssessmentEditor.messages.loadFeedbackSuggestionsFailed');
            }
            return [];
        }
    }

    private loadSubmission(submissionId: number): void {
        this.modelingSubmissionService.getSubmission(submissionId, this.correctionRound(), this.resultId()).subscribe({
            next: (submission: ModelingSubmission) => {
                this.handleReceivedSubmission(submission);
                this.validateFeedback();
            },
            error: (error: HttpErrorResponse) => {
                this.handleErrorResponse(error);
            },
        });
    }

    private loadRandomSubmission(exerciseId: number): void {
        this.modelingSubmissionService.getSubmissionWithoutAssessment(exerciseId, true, this.correctionRound()).subscribe({
            next: (submission?: ModelingSubmission) => {
                if (!submission) {
                    this.resetAssessmentState();
                    this.loadingInitialSubmission.set(false);
                    this.isLoading.set(false);
                    return;
                }

                this.handleReceivedSubmission(submission);
                this.validateFeedback();

                // Update the url with the new id, without reloading the page, to make the history consistent
                // Build the path through the router. Artemis uses path-based routing, so window.location.hash is empty
                // and using it here rewrites the address to the application root once the submission has loaded.
                const newUrl = this.router
                    .createUrlTree(
                        getLinkToSubmissionAssessment(
                            ExerciseType.MODELING,
                            this.courseId,
                            this.exerciseId,
                            submission.participation?.id,
                            submission.id!,
                            this.examId,
                            this.exerciseGroupId,
                        ),
                        { queryParams: this.route.snapshot.queryParams },
                    )
                    .toString();
                this.location.go(newUrl);
            },
            error: (error: HttpErrorResponse) => {
                this.handleErrorResponse(error);
            },
        });
    }

    private handleReceivedSubmission(submission: ModelingSubmission): void {
        this.loadingInitialSubmission.set(false);
        this.referencedFeedback = [];
        this.unreferencedFeedback.set([]);
        this.hasAutomaticFeedback.set(false);
        this.loadingFeedbackSuggestions.set(false);
        this.highlightedElements.set(undefined!);
        this.submission.set(submission);
        const studentParticipation = this.submission()!.participation as StudentParticipation;
        this.modelingExercise.set(studentParticipation.exercise);
        this.course.set(getCourseFromExercise(this.modelingExercise()));
        if (this.resultId() > 0) {
            this.result.set(getSubmissionResultById(submission, this.resultId()));
            this.correctionRound.set(this.result()?.correctionRound ?? 0);
        } else {
            this.result.set(getSubmissionResultByCorrectionRound(this.submission(), this.correctionRound()));
        }
        this.hasAssessmentDueDatePassed.set(!!this.modelingExercise()?.assessmentDueDate && dayjs(this.modelingExercise()!.assessmentDueDate).isBefore(dayjs()));

        if (this.submission()!.model) {
            this.model.set(importDiagram(parseJson(this.submission()!.model!)));
        } else {
            this.alertService.closeAll();
            this.alertService.warning('artemisApp.modelingAssessmentEditor.messages.noModel');
        }

        this.checkPermissions();
        this.getComplaint();

        if (this.result() && this.submission()) {
            this.submission()!.results = [this.result()!];
            this.result()!.submission = this.submission();
        }

        if (!this.modelingExercise()!.diagramType) {
            this.modelingExercise()!.diagramType = UMLDiagramType.ClassDiagram;
        }

        if (this.result()?.feedbacks) {
            this.result.set(this.modelingAssessmentService.convertResult(this.result()!));
        } else if (this.result()) {
            this.result()!.feedbacks = [];
            this.result.set(this.result());
        }

        this.handleFeedback(this.result()?.feedbacks);

        if ((!this.result()?.assessor || this.result()?.assessor?.id === this.userId) && !this.result()?.completionDate) {
            this.alertService.closeAll();
            this.alertService.info('artemisApp.modelingAssessmentEditor.messages.lock');
        }

        this.submissionService.handleFeedbackCorrectionRoundTag(this.correctionRound(), this.submission()!);

        this.isLoading.set(false);

        void this.maybeAutoFetchFeedbackSuggestions(this.result()?.feedbacks ?? []);
    }

    /**
     * Decides whether to auto-fetch Athena feedback suggestions for a freshly opened, unassessed submission, and
     * fetches them if so. Split out of handleReceivedSubmission() (which many synchronous call sites depend on)
     * so the AI Experience choice can be refreshed from the server first: another tab may have changed it since
     * this tab cached it, and firing the request on a stale "accepted" cache only to have the server reject it
     * produces a confusing generic error instead of the opt-in hint.
     */
    private async maybeAutoFetchFeedbackSuggestions(feedbacks: Feedback[]): Promise<void> {
        if (!this.isEligibleForFeedbackSuggestions(feedbacks)) {
            return;
        }
        // The router can reuse this component for another submission while the refresh is pending; that
        // submission runs its own eligibility check, so this continuation must not fetch on its behalf.
        const submissionAtStart = this.submission();
        const resultAtStart = this.result();
        await firstValueFrom(this.aiExperienceOptInService.refreshAiExperience());
        if (this.submission() !== submissionAtStart || this.result() !== resultAtStart || this.requiresAiExperienceOptIn()) {
            return;
        }
        void this.fetchAndApplyFeedbackSuggestions();
    }

    private async fetchAndApplyFeedbackSuggestions(): Promise<void> {
        const submissionAtStart = this.submission();
        const resultAtStart = this.result();
        if (!submissionAtStart || !this.modelingExercise()) {
            return;
        }
        this.loadingFeedbackSuggestions.set(true);
        try {
            const suggestions = await this.loadFeedbackSuggestions(this.modelingExercise()!, submissionAtStart);
            if (this.submission() !== submissionAtStart || this.result() !== resultAtStart) {
                return;
            }
            // Feedback suggestions are automatically accepted: add them directly to the editable feedback list.
            if (this.result()) {
                // Referenced modeling suggestions are typed AUTOMATIC (unlike programming/text, which use MANUAL),
                // so an assessment containing only already-persisted suggestions still satisfies the "automatic
                // feedback only" reload gate above and fetches Athena again. Skip anything already present so a
                // reload cannot append the same suggestion twice.
                const existingFeedback = this.result()?.feedbacks ?? [];
                const newSuggestions = suggestions.filter((suggestion) =>
                    existingFeedback.every(
                        (feedback) =>
                            feedback.reference !== suggestion.reference ||
                            Feedback.stripSuggestionPrefix(feedback.text ?? '') !== Feedback.stripSuggestionPrefix(suggestion.text ?? '') ||
                            feedback.detailText !== suggestion.detailText,
                    ),
                );
                this.result()!.feedbacks = [...existingFeedback, ...newSuggestions];
                this.result.set(this.result());
            }
            this.handleFeedback(this.result()?.feedbacks);
            // The submission was validated before the suggestions arrived. Validate again, otherwise the Submit button stays disabled until an assessor edits a feedback.
            this.validateFeedback();
        } finally {
            if (this.submission() == submissionAtStart) {
                this.loadingFeedbackSuggestions.set(false);
            }
        }
    }

    private updateApollonEditorWithFeedback(feedbacks: Feedback[]): void {
        this.referencedFeedback = feedbacks.filter((feedbackElement) => feedbackElement.reference);

        if (!this.isApollonModelLoaded) {
            this.isApollonModelLoaded = true;
            this.calculateTotalScore();
            this.submissionService.handleFeedbackCorrectionRoundTag(this.correctionRound(), this.submission()!);
        }

        this.validateFeedback();
    }

    private getComplaint(): void {
        if (!this.submission()) {
            return;
        }
        this.complaintService.findBySubmissionIdForAssessment(this.submission()!.id!).subscribe({
            next: (res) => {
                if (!res.body) {
                    return;
                }
                this.complaint.set(this.complaintService.convertComplaintFromServer(res.body, this.result()));
            },
            error: () => {
                this.onError();
            },
        });
    }

    private handleFeedback(feedback?: Feedback[]): void {
        if (!feedback || feedback.length === 0) {
            return;
        }

        this.referencedFeedback = feedback.filter((feedbackElement) => feedbackElement.reference);
        this.unreferencedFeedback.set(feedback.filter((feedbackElement) => !feedbackElement.reference));

        // Accepted/adapted suggestions persist as manual feedback with a suggestion-state text marker, so a plain
        // AUTOMATIC type check alone misses them on reload - it only ever sees suggestions merged in this session.
        this.hasAutomaticFeedback.set(
            feedback.some(
                (feedbackItem) => feedbackItem.type === FeedbackType.AUTOMATIC || Feedback.getFeedbackSuggestionType(feedbackItem) !== FeedbackSuggestionType.NO_SUGGESTION,
            ),
        );
        this.highlightAutomaticFeedback();

        if (this.highlightMissingFeedback()) {
            this.highlightElementsWithMissingFeedback();
        }

        this.calculateTotalScore();
    }

    private checkPermissions(): void {
        this.isAssessor.set(isAssessorOfResult(this.result(), this.userId, this.modelingExercise(), this.submission()?.participation));
    }

    get canOverride(): boolean {
        if (this.modelingExercise()) {
            if (this.modelingExercise()!.isAtLeastInstructor) {
                return true;
            }
            if (this.complaint() && this.isAssessor()) {
                return false;
            }
            let isBeforeAssessmentDueDate = true;
            if (this.modelingExercise()!.assessmentDueDate) {
                isBeforeAssessmentDueDate = dayjs().isBefore(this.modelingExercise()!.assessmentDueDate);
            }
            return this.isAssessor() && isBeforeAssessmentDueDate;
        }
        return false;
    }

    /** Set by the assessment layout when another user cancelled or took over the open assessment; the editor is read-only from then on. */
    readonly lockLost = signal(false);

    get readOnly(): boolean {
        return (
            this.lockLost() ||
            !isAllowedToModifyFeedback(this.isTestRun(), this.isAssessor(), this.hasAssessmentDueDatePassed(), this.result(), this.complaint(), this.modelingExercise())
        );
    }

    private handleErrorResponse(error: HttpErrorResponse): void {
        this.loadingInitialSubmission.set(false);
        this.submission.set(undefined);

        this.isLoading.set(false);
        const assessmentNotPossibleYet = getAssessmentNotPossibleYetState(error);
        if (error.error && error.error.errorKey === 'lockedSubmissionsLimitReached') {
            this.navigateBack();
        } else if (assessmentNotPossibleYet) {
            this.resetAssessmentState();
            this.assessmentNotPossibleYet.set(assessmentNotPossibleYet);
            this.alertService.closeAll();
        } else {
            this.onError();
        }
    }

    private resetAssessmentState(): void {
        this.submission.set(undefined);
        this.modelingExercise.set(undefined);
        this.result.set(undefined);
        this.model.set(undefined);
        this.isAssessor.set(false);
        this.hasAutomaticFeedback.set(false);
        this.loadingFeedbackSuggestions.set(false);
    }

    onError(): void {
        this.resetAssessmentState();
        this.alertService.closeAll();
        this.alertService.error('artemisApp.modelingAssessmentEditor.messages.loadSubmissionFailed');
    }

    onSaveAssessment() {
        if (!this.modelingAssessmentService.isFeedbackTextValid(this.feedback)) {
            this.alertService.error('artemisApp.modelingAssessmentEditor.messages.feedbackTextTooLong');
            return;
        }
        if (!Feedback.haveCreditsInBounds(this.feedback)) {
            this.alertService.error(FEEDBACK_CREDITS_OUT_OF_BOUNDS);
            return;
        }

        this.modelingAssessmentService.saveAssessment(this.result()!.id!, this.feedback, this.submission()!.id!, this.result()!.assessmentNote?.note).subscribe({
            next: (result: Result) => {
                this.result.set(result);
                this.handleFeedback(this.result()!.feedbacks);
                this.alertService.closeAll();
                this.alertService.success('artemisApp.modelingAssessmentEditor.messages.saveSuccessful');
            },
            error: (error: HttpErrorResponse) => {
                if (alertIfAssessmentNotPossibleYet(error, this.alertService, this.datePipe)) {
                    return;
                }
                this.alertService.closeAll();
                this.alertService.error(isCreditsOutOfBounds(error) ? FEEDBACK_CREDITS_OUT_OF_BOUNDS : 'artemisApp.modelingAssessmentEditor.messages.saveFailed');
            },
        });
    }

    onSubmitAssessment() {
        const totalNumberOfElements = (this.model()?.nodes.length ?? 0) + (this.model()?.edges.length ?? 0);
        if ((this.model() && this.referencedFeedback.length < totalNumberOfElements) || !this.assessmentsAreValid()) {
            const confirmationMessage = this.translateService.instant('artemisApp.modelingAssessmentEditor.messages.confirmSubmission');

            const isBeforeAssessmentDueDate = this.modelingExercise()?.assessmentDueDate && dayjs().isBefore(this.modelingExercise()!.assessmentDueDate);
            if (isBeforeAssessmentDueDate) {
                this.submitAssessment();
            } else {
                const confirm = window.confirm(confirmationMessage);
                if (confirm) {
                    this.submitAssessment();
                } else {
                    this.highlightMissingFeedback.set(true);
                    this.highlightElementsWithMissingFeedback();
                }
            }
        } else {
            this.submitAssessment();
        }
    }

    private submitAssessment() {
        if (!this.modelingAssessmentService.isFeedbackTextValid(this.feedback)) {
            this.alertService.error('artemisApp.modelingAssessmentEditor.messages.feedbackTextTooLong');
            return;
        }
        if (!Feedback.haveCreditsInBounds(this.feedback)) {
            this.alertService.error(FEEDBACK_CREDITS_OUT_OF_BOUNDS);
            return;
        }

        this.modelingAssessmentService.saveAssessment(this.result()!.id!, this.feedback, this.submission()!.id!, this.result()!.assessmentNote?.note, true).subscribe({
            next: (result: Result) => {
                this.result.set(result);

                this.alertService.closeAll();
                this.alertService.success('artemisApp.modelingAssessmentEditor.messages.submitSuccessful');

                this.highlightMissingFeedback.set(false);
            },
            error: (error: HttpErrorResponse) => {
                if (alertIfAssessmentNotPossibleYet(error, this.alertService, this.datePipe)) {
                    return;
                }
                let errorMessage = 'artemisApp.modelingAssessmentEditor.messages.submitFailed';
                if (isCreditsOutOfBounds(error)) {
                    errorMessage = FEEDBACK_CREDITS_OUT_OF_BOUNDS;
                } else if (error.error?.entityName && error.error.message) {
                    errorMessage = `artemisApp.${error.error.entityName}.${error.error.message}`;
                }
                this.alertService.closeAll();
                this.alertService.error(errorMessage);
            },
        });
    }

    onUpdateAssessmentAfterComplaint(assessmentAfterComplaint: AssessmentAfterComplaint): void {
        this.validateFeedback();
        if (!this.assessmentsAreValid()) {
            this.alertService.error('artemisApp.modelingAssessment.invalidAssessments');
            assessmentAfterComplaint.onError();
            return;
        }
        if (!Feedback.haveCreditsInBounds(this.feedback)) {
            this.alertService.error(FEEDBACK_CREDITS_OUT_OF_BOUNDS);
            assessmentAfterComplaint.onError();
            return;
        }

        const feedbacks = this.complaintService.getFeedbacksForUpdateAfterComplaint(this.feedback);
        const complaintResponse = this.complaintService.getComplaintResponseForUpdateAfterComplaint(assessmentAfterComplaint.complaintResponse);

        this.modelingAssessmentService.updateAssessmentAfterComplaint(feedbacks, complaintResponse, this.submission()!.id!, this.result()?.assessmentNote?.note).subscribe({
            next: (response) => {
                assessmentAfterComplaint.onSuccess();
                this.result.set(response.body!);
                this.alertService.closeAll();
                this.alertService.success('artemisApp.modelingAssessmentEditor.messages.updateAfterComplaintSuccessful');
            },
            error: (httpErrorResponse: HttpErrorResponse) => {
                assessmentAfterComplaint.onError();
                alertUpdateAfterComplaintFailure(this.alertService, httpErrorResponse, 'artemisApp.modelingAssessmentEditor.messages.updateAfterComplaintFailed');
            },
        });
    }

    onCancelAssessment() {
        const confirmCancel = window.confirm(this.cancelConfirmationText);
        if (confirmCancel) {
            this.modelingAssessmentService.cancelAssessment(this.submission()!.id!, this.result()?.id).subscribe(() => {
                this.navigateBack();
            });
        }
    }

    onFeedbackChanged(feedback: Feedback[]) {
        this.updateApollonEditorWithFeedback(feedback);
    }

    assessNext() {
        this.isLoading.set(true);
        this.nextSubmissionBusy.set(true);
        this.modelingSubmissionService.getSubmissionWithoutAssessment(this.modelingExercise()!.id!, true, this.correctionRound()).subscribe({
            next: (submission?: ModelingSubmission) => {
                if (!submission) {
                    this.submission.set(undefined);
                    return;
                }

                this.nextSubmissionBusy.set(false);
                this.isLoading.set(false);

                const url = getLinkToSubmissionAssessment(ExerciseType.MODELING, this.courseId, this.exerciseId, undefined, submission.id!, this.examId, this.exerciseGroupId);
                // Merge rather than replace: a supplied queryParams object drops every other parameter, testRun among them.
                void this.router.navigate(url, { queryParams: { 'correction-round': this.correctionRound() }, queryParamsHandling: 'merge' });
            },
            error: (error: HttpErrorResponse) => {
                this.nextSubmissionBusy.set(false);
                this.handleErrorResponse(error);
            },
        });
    }

    validateFeedback() {
        this.calculateTotalScore();
        // Every feedback, on the diagram or general, needs points and a description (or a grading instruction's feedback):
        // its title is only a heading, so an empty description would leave the student without the comment.
        // A diagram box with a comment but no title keeps the comment in `text` and no `detailText` (see ModelingAssessmentComponent).
        const referencedHaveComments = this.referencedFeedback.every(
            (feedback) => Feedback.hasCredits(feedback) && (Feedback.hasContent(feedback) || (feedback.detailText === undefined && !!feedback.text)),
        );
        const unreferencedHaveComments = this.unreferencedFeedback().every(Feedback.hasCreditsAndComment);
        this.assessmentsAreValid.set(this.feedback.length > 0 && referencedHaveComments && unreferencedHaveComments);
        this.submissionService.handleFeedbackCorrectionRoundTag(this.correctionRound(), this.submission()!);
    }

    navigateBack() {
        assessmentNavigateBack(this.location, this.router, this.modelingExercise(), this.isTestRun());
    }

    private highlightElementsWithMissingFeedback() {
        if (!this.model()) {
            return;
        }

        const updatedHighlights = this.highlightedElements()
            ? this.removeHighlightedFeedbackOfColor(this.highlightedElements(), FeedbackHighlightColor.RED)
            : new Map<string, string>();

        const referenceIds = this.referencedFeedback.map((feedback) => feedback.referenceId);
        for (const element of Object.values(this.model()!.nodes)) {
            if (!referenceIds.includes(element.id)) {
                updatedHighlights.set(element.id, FeedbackHighlightColor.RED);
            }
        }
        for (const element of Object.values(this.model()!.edges)) {
            if (!referenceIds.includes(element.id)) {
                updatedHighlights.set(element.id, FeedbackHighlightColor.RED);
            }
        }
        this.highlightedElements.set(updatedHighlights);
    }

    private highlightAutomaticFeedback() {
        if (this.result() && this.result()!.completionDate) {
            return;
        }

        const updatedHighlights = this.highlightedElements()
            ? this.removeHighlightedFeedbackOfColor(this.highlightedElements(), FeedbackHighlightColor.CYAN)
            : new Map<string, string>();

        for (const feedbackItem of this.referencedFeedback) {
            if (feedbackItem.type === FeedbackType.AUTOMATIC && feedbackItem.referenceId) {
                updatedHighlights.set(feedbackItem.referenceId, FeedbackHighlightColor.CYAN);
            }
        }
        this.highlightedElements.set(updatedHighlights);
    }

    private removeHighlightedFeedbackOfColor(highlightedElements: Map<string, string>, color: string) {
        return new Map<string, string>([...highlightedElements].filter(([, value]) => value !== color));
    }

    calculateTotalScore() {
        const maxPoints = getTotalMaxPoints(this.modelingExercise());
        // The exercise may not be loaded yet; capping against 0 points would wrongly show a score of 0 until it is.
        const cap = maxPoints > 0 ? maxPoints : Number.POSITIVE_INFINITY;
        this.scoreSummary.set(this.structuredGradingCriterionService.computeAssessmentScore(this.feedback, cap));
    }

    useStudentSubmissionAsExampleSubmission(): void {
        if (this.submission() && this.modelingExercise()) {
            this.exampleSubmissionApi.importExampleSubmission(this.modelingExercise()!.id!, this.submission()!.id!).subscribe({
                next: () => this.alertService.success('artemisApp.exampleSubmission.submitSuccessful'),
                error: (error: HttpErrorResponse) => onError(this.alertService, error),
            });
        }
    }
}
