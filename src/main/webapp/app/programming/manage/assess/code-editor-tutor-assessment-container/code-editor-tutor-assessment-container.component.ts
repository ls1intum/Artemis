import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { Component, HostListener, Injector, OnDestroy, OnInit, afterNextRender, computed, effect, inject, input, output, signal, viewChild } from '@angular/core';
import { IncludedInScoreBadgeComponent } from 'app/exercise/exercise-headers/included-in-score-badge/included-in-score-badge.component';
import { cloneWith, deepClone } from 'app/foundation/util/deep-clone.util';
import { ResultComponent } from 'app/exercise/result/result.component';
import { UnreferencedFeedbackComponent } from 'app/exercise/unreferenced-feedback/unreferenced-feedback.component';
import { EMPTY, Observable, Subscription, firstValueFrom } from 'rxjs';
import dayjs from 'dayjs/esm';
import { TranslateService } from '@ngx-translate/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { AlertService } from 'app/foundation/service/alert.service';
import { ButtonSize } from 'app/shared-ui/components/buttons/button/button.component';
import { DomainService } from 'app/programming/shared/code-editor/services/code-editor-domain.service';
import { ExerciseType, IncludedInOverallScore, getCourseFromExercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ParticipationPrivacyService } from 'app/exercise/participation/participation-privacy.service';
import { DomainType, RepositoryType } from 'app/programming/shared/code-editor/model/code-editor.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { Complaint } from 'app/assessment/shared/entities/complaint.model';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { ProgrammingAssessmentManualResultService } from 'app/programming/manage/assess/manual-result/programming-assessment-manual-result.service';
import { ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import { Location, NgTemplateOutlet } from '@angular/common';
import { AccountService } from 'app/core/auth/account.service';
import { ProgrammingSubmissionService } from 'app/programming/shared/services/programming-submission.service';
import { ComplaintService } from 'app/assessment/shared/services/complaint.service';
import { CodeEditorContainerComponent } from 'app/programming/manage/code-editor/container/code-editor-container.component';
import { CodeEditorBuildOutputComponent } from 'app/programming/manage/code-editor/build-output/code-editor-build-output.component';
import { assessmentNavigateBack } from 'app/foundation/util/navigate-back.util';
import { Feedback, FeedbackSuggestionType, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { FEEDBACK_CREDITS_OUT_OF_BOUNDS, alertUpdateAfterComplaintFailure } from 'app/assessment/shared/util/feedback-credits-bounds.util';
import { StructuredGradingCriterionService } from 'app/exercise/structured-grading-criterion/structured-grading-criterion.service';
import { catchError, filter, switchMap, tap } from 'rxjs/operators';
import { CodeEditorRepositoryFileService } from 'app/programming/shared/code-editor/services/code-editor-repository.service';
import { DiffMatchPatch } from 'diff-match-patch-typescript';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { TemplateProgrammingExerciseParticipation } from 'app/exercise/shared/entities/participation/template-programming-exercise-participation.model';
import { getTotalMaxPoints } from 'app/exercise/util/exercise.utils';
import { getExerciseDashboardLink, getLinkToSubmissionAssessment, getLocalRepositoryLink } from 'app/foundation/util/navigation.utils';
import { getLatestSubmissionResult } from 'app/exercise/shared/entities/submission/submission.model';
import { isAllowedToModifyFeedback, isAssessorOfResult } from 'app/assessment/manage/services/assessment.service';
import { breakCircularResultBackReferences } from 'app/exercise/result/result.utils';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { faClockRotateLeft } from '@fortawesome/free-solid-svg-icons/faClockRotateLeft';
import { faExternalLink } from '@fortawesome/free-solid-svg-icons/faExternalLink';
import { faTimesCircle } from '@fortawesome/free-solid-svg-icons/faTimesCircle';
import { AssessmentAfterComplaint, ComplaintsForTutorComponent } from 'app/assessment/manage/complaints-for-tutor/complaints-for-tutor.component';
import { AssessmentNoteComponent } from 'app/assessment/manage/assessment-note/assessment-note.component';
import {
    AssessmentDetailsHeaderComponent,
    AssessmentDetailsTab,
    assessmentDetailsRailItems,
    isAssessmentDetailsTab,
} from 'app/assessment/manage/assessment-details-header/assessment-details-header.component';
import { AssessmentNote } from 'app/assessment/shared/entities/assessment-note.model';
import { AssessmentScoreTagsComponent } from 'app/assessment/manage/assessment-score-tags/assessment-score-tags.component';
import { AssessmentScore } from 'app/exercise/structured-grading-criterion/structured-grading-criterion.service';
import { AthenaService } from 'app/assessment/shared/services/athena.service';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { AssessmentLayoutComponent } from 'app/assessment/manage/assessment-layout/assessment-layout.component';
import { ProgrammingAssessmentRepoExportButtonComponent } from '../repo-export/export-button/programming-assessment-repo-export-button.component';
import { AssessmentInstructionsTabsComponent } from 'app/assessment/manage/assessment-instructions/assessment-instructions-tabs/assessment-instructions-tabs.component';
import { AssessmentInstructionsComponent } from 'app/assessment/manage/assessment-instructions/assessment-instructions/assessment-instructions.component';
import { FeedbackSuggestionsBannerComponent } from 'app/assessment/manage/feedback-suggestions-banner/feedback-suggestions-banner.component';
import { AssessmentNotPossibleYetState, alertIfAssessmentNotPossibleYet, getAssessmentNotPossibleYetState } from 'app/assessment/shared/util/assessment-availability.util';
import { parseCorrectionRound } from 'app/assessment/shared/util/correction-round.util';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { AiExperienceOptInService } from 'app/logos/ai-experience-opt-in.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MODULE_FEATURE_ATHENA } from 'app/app.constants';

@Component({
    selector: 'jhi-code-editor-tutor-assessment',
    templateUrl: './code-editor-tutor-assessment-container.component.html',
    styleUrls: ['./code-editor-tutor-assessment-container.component.css'],
    imports: [
        FaIconComponent,
        TranslateDirective,
        AssessmentLayoutComponent,
        NgTemplateOutlet,
        CodeEditorContainerComponent,
        CodeEditorBuildOutputComponent,
        IncludedInScoreBadgeComponent,
        RouterLink,
        ProgrammingAssessmentRepoExportButtonComponent,
        ResultComponent,
        AssessmentInstructionsComponent,
        AssessmentInstructionsTabsComponent,
        UnreferencedFeedbackComponent,
        FeedbackSuggestionsBannerComponent,
        ArtemisDatePipe,
        AssessmentDetailsHeaderComponent,
        AssessmentNoteComponent,
        ComplaintsForTutorComponent,
        AssessmentScoreTagsComponent,
        TumAetUiButtonDirective,
        TumAetUiMessageComponent,
    ],
})
export class CodeEditorTutorAssessmentContainerComponent implements OnInit, OnDestroy {
    private manualResultService = inject(ProgrammingAssessmentManualResultService);
    private router = inject(Router);
    private location = inject(Location);
    private accountService = inject(AccountService);
    private programmingSubmissionService = inject(ProgrammingSubmissionService);
    private domainService = inject(DomainService);
    private complaintService = inject(ComplaintService);
    private route = inject(ActivatedRoute);
    private alertService = inject(AlertService);
    private structuredGradingCriterionService = inject(StructuredGradingCriterionService);
    private repositoryFileService = inject(CodeEditorRepositoryFileService);
    private programmingExerciseService = inject(ProgrammingExerciseService);
    private translateService = inject(TranslateService);
    private athenaService = inject(AthenaService);
    private datePipe = inject(ArtemisDatePipe);
    private injector = inject(Injector);
    private aiExperienceOptInService = inject(AiExperienceOptInService);
    private profileService = inject(ProfileService);
    private participationPrivacyService = inject(ParticipationPrivacyService);

    readonly codeEditorContainer = viewChild<CodeEditorContainerComponent>(CodeEditorContainerComponent);
    ButtonSize = ButtonSize;
    PROGRAMMING = ExerciseType.PROGRAMMING;

    readonly diffMatchPatch = new DiffMatchPatch();
    readonly IncludedInOverallScore = IncludedInOverallScore;
    readonly getCourseFromExercise = getCourseFromExercise;

    paramSub?: Subscription;
    // Template-read state written in async callbacks (route params subscription + HTTP loads) must be
    // signal-backed under zoneless change detection, otherwise the loaded assessment editor never renders.
    readonly participation = signal<ProgrammingExerciseStudentParticipation>(undefined!);
    readonly exercise = signal<ProgrammingExercise>(undefined!);
    readonly submission = signal<ProgrammingSubmission | undefined>(undefined);
    // `equal: () => false` so re-setting the same reference after an in-place mutation still notifies (see
    // setAttributesForManualResult below) — CourseUpdateComponent.commitCourse uses the identical pattern. A
    // clone-and-replace here would detach this object from the one reachable via participation().submissions[0].results[0],
    // which is what feeds the code editor's inline feedback widgets; the two must stay the same object.
    readonly manualResult = signal<Result | undefined>(undefined, { equal: () => false });
    /** The badge needs a fresh input on each score change. Count the same tests the tutor can open in its feedback dialog. */
    readonly resultPreview = computed<Result | undefined>(() => {
        const result = this.manualResult();
        if (!result) {
            return undefined;
        }
        // The editor owns these graphs; keep their references out of the metadata clone.
        const { submission, feedbacks, ...metadata } = result;
        const tests = feedbacks?.filter(Feedback.isTestCaseFeedback);
        return cloneWith(metadata, {
            submission,
            feedbacks,
            testCaseCount: tests?.length ?? result.testCaseCount,
            passedTestCaseCount: tests?.filter(Feedback.testCasePassed).length ?? result.passedTestCaseCount,
        });
    });

    userId!: number; // set async in ngOnInit() from accountService.identity()
    // for assessment-layout
    readonly isTestRun = signal(false);
    readonly saveBusy = signal(false);
    readonly submitBusy = signal(false);
    readonly cancelBusy = signal(false);
    readonly nextSubmissionBusy = signal(false);
    readonly isAssessor = signal(false);
    readonly assessmentsAreValid = signal(false);
    readonly complaint = signal<Complaint>(undefined!);
    private cancelConfirmationText!: string; // set in constructor from an async translate subscription
    private acceptComplaintWithoutMoreScoreText!: string; // set in constructor from an async translate subscription
    // Fatal error state: when the participation can't be retrieved, the code editor is unusable for the student
    readonly loadingParticipation = signal(false);
    readonly participationCouldNotBeFetched = signal(false);
    // Set instead of participationCouldNotBeFetched when the exam is simply not over yet: the assessment editor is
    // unusable for a reason the tutor can act on, so we say when they can come back instead of "participation not found".
    // Kept as key + raw ISO date (not a translated string, and not a pre-formatted date) so that both the sentence and
    // the date follow language changes; the template formats the date with the artemisDate pipe.
    readonly assessmentNotPossibleYet = signal<AssessmentNotPossibleYetState | undefined>(undefined);
    // Set when the server answered with a submission that carries no result for the requested correction round. Without a
    // result there is nothing to assess or to answer a complaint with, so the editor is replaced by an explanation.
    readonly resultNotFound = signal(false);
    // Written only synchronously / never reassigned — may stay plain.
    showEditorInstructions = true;
    readonly hasAssessmentDueDatePassed = signal(false);
    readonly correctionRound = signal(0);
    /**
     * The round the URL names right now. This component has no resolver, so the `correction-round` parameter can change
     * without a submission being locked for it. That value must not become the round of the page on its own: the round
     * is sent to the server when the submission is locked and then indexes the results that come back, and those two may
     * not disagree. It therefore only reaches {@link correctionRound} when a load starts.
     */
    private correctionRoundFromUrl = 0;
    courseId!: number; // set in ngOnInit() from route params
    examId = 0;
    exerciseId!: number; // set in ngOnInit() from route params
    exerciseGroupId!: number; // set in ngOnInit() from route params (exam mode only)
    readonly exerciseDashboardLink = signal<string[]>([]);
    readonly localRepositoryLink = signal<string[]>([]);
    /**
     * Link to the commit history of the assessed student repository. Unlike {@link localRepositoryLink} it does not
     * depend on the editor-only template participation request. A tutor is only offered it while participant
     * information is visible: the history identifies the student, and the server refuses it during anonymous assessment.
     * Editors and instructors keep their access.
     */
    readonly commitHistoryLink = computed(() => {
        const participationId = this.participation()?.id;
        if (participationId === undefined) {
            return undefined;
        }
        // Read from the exercise and not from isAtLeastEditor, which is only set once the editor-only template participation request has returned.
        const exercise = this.exercise();
        if (!exercise?.isAtLeastEditor && this.participationPrivacyService.isParticipantInformationHidden(exercise)) {
            return undefined;
        }
        return [...getLocalRepositoryLink(this.courseId, this.exerciseId, RepositoryType.USER, participationId, this.exerciseGroupId, this.examId), 'commit-history'];
    });
    readonly loadingInitialSubmission = signal(true);
    highlightDifferences = false;
    readonly loadingFeedbackSuggestions = signal(false);

    readonly isAtLeastEditor = signal(false);

    readonly unreferencedFeedback = signal<Feedback[]>([]);
    /** The open tab of the build output, general feedback, notes and complaint panel below the instructions. */
    readonly detailsTab = signal<AssessmentDetailsTab>('feedback');
    /** The instructions, whose tabs the header of the instructions panel shows. */
    protected readonly instructions = viewChild(AssessmentInstructionsComponent);
    /** The icons of the collapsed panel under the editor: one for each of its tabs. */
    readonly assessmentRailItems = computed(() => assessmentDetailsRailItems({ showBuildOutput: true, complaintType: this.complaint()?.complaintType }));

    /** Opens the details tab whose icon was clicked in the collapsed panel. */
    selectDetailsTab(id: string): void {
        if (isAssessmentDetailsTab(id)) {
            this.detailsTab.set(id);
        }
    }
    /** The complaint whose tab was already opened for the assessor, so it is not opened again on every change. */
    private complaintTabOpenedFor?: number;
    private readonly unreferencedFeedbackList = viewChild(UnreferencedFeedbackComponent);
    // Signal-backed (not plain) so CodeEditorContainerComponent's badge-update effect reacts to it: Athena
    // suggestions are merged by mutating the existing manualResult/participation object in place, which would
    // not otherwise notify anything depending on participation()'s reference.
    readonly referencedFeedback = signal<Feedback[]>([]);
    readonly automaticFeedback = signal<Feedback[]>([]);
    // whether Athena feedback suggestions were auto-accepted into the feedback lists for this submission
    readonly hasAcceptedFeedbackSuggestions = signal(false);
    totalScoreBeforeAssessment!: number; // set in handleFeedback() before any read

    /**
     * Referenced (manual + automatic) feedback bound to CodeEditorContainerComponent's `referencedFeedback` input
     * for its file badges: manual on its own would omit automatic feedback (e.g. static analysis findings) that
     * the file badges counted before this feedback list was split into per-type signals.
     */
    readonly referencedFeedbackForBadges = computed(() => [...this.referencedFeedback(), ...this.automaticFeedback()]);

    /** Full assessment feedback for the unreferenced-feedback score summary. */
    allAssessmentFeedbacks(): Feedback[] {
        return [...this.referencedFeedback(), ...this.unreferencedFeedback(), ...this.automaticFeedback()];
    }

    readonly getTotalMaxPoints = getTotalMaxPoints;

    isFirstAssessment = false;
    readonly lockLimitReached = signal(false);

    templateParticipation!: TemplateProgrammingExerciseParticipation; // set in ngOnInit() from the fetched programming exercise
    templateFileSession: { [fileName: string]: string } = {};

    hasPendingChanges = false;
    // Incremented whenever a suggestion request starts or an assessment navigation begins, so a response for an
    // earlier request can recognise that it is stale and must not touch the current assessment.
    private feedbackSuggestionsRequestGeneration = 0;
    // Incremented whenever an assessment navigation begins, so a load that a later navigation replaced does not rewrite the URL.
    // Kept apart from the suggestion generation, which every suggestion request also increments.
    private assessmentLoadGeneration = 0;

    // listener, will get notified upon loading of feedback
    readonly onFeedbackLoaded = output();
    // function override, if set will be executed instead of going to the next submission page
    readonly overrideNextSubmission = input<(submissionId: number) => void>();

    // Icons
    faTimesCircle = faTimesCircle;
    faExternalLink = faExternalLink;
    faClockRotateLeft = faClockRotateLeft;
    faCircleInfo = faCircleInfo;

    /**
     * True whenever automatic or AI-suggested feedback is present: freshly generated automatic feedback, suggestions
     * accepted during this session ({@link hasAcceptedFeedbackSuggestions}), or - on reload - accepted/adapted
     * suggestions already persisted as manual feedback, which the two checks above cannot see.
     */
    readonly hasAutomaticFeedback = computed(
        () =>
            this.automaticFeedback().length > 0 ||
            this.hasAcceptedFeedbackSuggestions() ||
            [...this.referencedFeedback(), ...this.unreferencedFeedback()].some(
                (feedback) => Feedback.getFeedbackSuggestionType(feedback) !== FeedbackSuggestionType.NO_SUGGESTION,
            ),
    );

    readonly isFeedbackSuggestionsEnabled = computed(
        () => Boolean(getCourseFromExercise(this.exercise())?.athenaGradingFeedbackEnabled) && this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATHENA),
    );

    readonly requiresAiExperienceOptIn = computed(() => this.isFeedbackSuggestionsEnabled() && !this.aiExperienceOptInService.hasAcceptedAiUsage());
    readonly hasChosenNoAi = computed(() => this.aiExperienceOptInService.hasChosenNoAi());

    constructor() {
        this.translateService.get('artemisApp.assessment.messages.confirmCancel').subscribe((text) => (this.cancelConfirmationText = text));
        this.translateService.get('artemisApp.assessment.messages.acceptComplaintWithoutMoreScore').subscribe((text) => (this.acceptComplaintWithoutMoreScoreText = text));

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

    /**
     * The awarded, deducted and final points of all feedback, with the automatic tests capped at the exercise's points as
     * the server does, shown in the editor's title bar. A plain method, not a computed: feedback is edited in place, which a
     * computed would not notice.
     */
    assessmentScore(): AssessmentScore {
        const maxPoints = getTotalMaxPoints(this.exercise());
        // The exercise may not be loaded yet; capping against 0 points would wrongly show a score of 0 until it is
        const cap = maxPoints > 0 ? maxPoints : Number.POSITIVE_INFINITY;
        return this.structuredGradingCriterionService.computeAssessmentScore(this.allAssessmentFeedbacks(), cap, true);
    }

    /** Adds a general feedback from the plus button of the panel header. */
    addGeneralFeedback(): void {
        this.unreferencedFeedbackList()?.addUnreferencedFeedback();
    }

    /**
     * Whether the private tutor note has text, marked on its tab. A plain method, not a computed: the note is edited in place
     * on the result, which a computed would not notice.
     */
    hasTutorNote(): boolean {
        return !!this.manualResult()?.assessmentNote?.note;
    }

    /**
     * Keeps the internal note on the result, which save and submit send along. The note sits in the panel beside the build
     * output, so the page shows it itself instead of the assessment layout.
     */
    onAssessmentNoteChange(assessmentNote: AssessmentNote): void {
        const result = this.manualResult();
        if (result) {
            result.assessmentNote = assessmentNote;
        }
    }

    /**
     * On init set up the route param subscription.
     * Will load the participation according to participation id with the latest result and result details.
     */
    ngOnInit(): void {
        void this.initializeCodeEditorTutorAssessmentContainerComponent();
    }

    private async initializeCodeEditorTutorAssessmentContainerComponent(): Promise<void> {
        // Used to check if the assessor is the current user
        void this.accountService.identity().then((user) => {
            this.userId = user!.id!;
        });
        this.route.queryParamMap.subscribe((queryParams) => {
            this.isTestRun.set(queryParams.get('testRun') === 'true');
            // The URL decides the round, and an unusable value means the first one; see parseCorrectionRound for why
            // Number() alone will not do. This round is sent to the server when the submission is locked, so `NaN` from
            // a hand-edited URL used to leave the tutor on an empty editor. Only remembered here, not shown yet; see
            // correctionRoundFromUrl.
            this.correctionRoundFromUrl = parseCorrectionRound(queryParams.get('correction-round'));
        });
        this.paramSub = this.route.params.subscribe((params) => {
            this.loadingParticipation.set(true);
            this.participationCouldNotBeFetched.set(false);
            // Angular reuses this component for param-only navigations (e.g. to the next submission), so both fatal
            // error states have to be cleared here — otherwise the panel of the previous submission hides the new one.
            this.assessmentNotPossibleYet.set(undefined);
            // The previous submission stays loaded until the next one arrives, so a suggestion response arriving in
            // between would otherwise still pass as current. Invalidate it as soon as the navigation starts.
            this.feedbackSuggestionsRequestGeneration++;
            this.assessmentLoadGeneration++;
            this.loadingFeedbackSuggestions.set(false);
            this.resultNotFound.set(false);

            this.courseId = Number(params['courseId']);
            this.exerciseId = Number(params['exerciseId']);
            const examId = params['examId'];
            if (examId) {
                this.examId = Number(examId);
                this.exerciseGroupId = Number(params['exerciseGroupId']);
            }

            this.exerciseDashboardLink.set(getExerciseDashboardLink(this.courseId, this.exerciseId, this.examId, this.isTestRun()));

            const submissionId = params['submissionId'];
            // Taken from the URL once per load, so that the round the submission is locked with is also the round its
            // results are indexed by, even when the parameter has changed since the last load.
            this.correctionRound.set(this.correctionRoundFromUrl);
            const submissionObservable = submissionId === 'new' ? this.loadRandomSubmission(this.exerciseId) : this.loadSubmission(Number(submissionId));
            submissionObservable
                .pipe(
                    tap({
                        next: async (submission?: ProgrammingSubmission) => {
                            await this.onSubmissionReceived(submissionId, submission);
                        },
                        complete: () => this.loadingParticipation.set(false),
                    }),
                    catchError((error: HttpErrorResponse) => {
                        this.handleErrorResponse(error);
                        // Stop the chain: without a participation the steps below cannot run anyway, and letting the
                        // error reach the subscriber would additionally report it as an uncaught exception — the very
                        // error report the explicit handling avoids.
                        return EMPTY;
                    }),
                    // The following is needed for highlighting changed code lines
                    // Without a submission there is no exercise to load the template for: the next one was not found, or it holds no result
                    filter(() => !!this.submission()),
                    switchMap(() => this.programmingExerciseService.findWithTemplateAndSolutionParticipation(this.exercise().id!, false, true)),
                    tap((response) => {
                        const programmingExercise = response.body!;
                        this.templateParticipation = programmingExercise.templateParticipation!;
                        this.exercise().gradingCriteria = programmingExercise.gradingCriteria;
                        this.isAtLeastEditor.set(!!this.exercise().isAtLeastEditor);
                    }),
                    switchMap(() => {
                        // Get all files with content from template repository
                        this.domainService.setDomain([DomainType.PARTICIPATION, this.templateParticipation]);
                        const observable = this.repositoryFileService.getFilesWithContent();
                        // Set back to student participation
                        this.domainService.setDomain([DomainType.PARTICIPATION, this.participation()]);
                        this.localRepositoryLink.set(
                            getLocalRepositoryLink(this.courseId, this.exerciseId, RepositoryType.USER, this.participation().id!, this.exerciseGroupId, this.examId),
                        );
                        return observable;
                    }),
                    tap((templateFilesObj) => {
                        if (templateFilesObj) {
                            this.templateFileSession = templateFilesObj;
                        }
                    }),
                )
                .subscribe();
        });
    }

    /**
     * If a subscription exists for paramSub, unsubscribe, and mark pending feedback suggestion requests as stale
     */
    ngOnDestroy() {
        if (this.paramSub) {
            this.paramSub.unsubscribe();
        }
        // A request still pending after the assessor left must not show its error on the next page.
        this.feedbackSuggestionsRequestGeneration++;
        this.assessmentLoadGeneration++;
    }

    private async onSubmissionReceived(submissionId: string, submission?: ProgrammingSubmission) {
        if (!submission) {
            // there are no unassessed submissions
            this.submission.set(submission);
            return;
        }
        if (!getLatestSubmissionResult(submission)) {
            // Reading the result below would throw and leave a half-initialised page: the notes box next to an empty editor and no complaint form.
            this.loadingInitialSubmission.set(false);
            this.submission.set(undefined);
            // the reused component must not keep showing the complaint and the result of the previous submission
            this.complaint.set(undefined!);
            this.manualResult.set(undefined);
            this.resultNotFound.set(true);
            return;
        }

        // validate feedback here already so that overrides are possible for assessment note changes
        // without touching the feedbacks
        const loadGeneration = this.assessmentLoadGeneration;
        await this.handleReceivedSubmission(submission).then(() => this.validateFeedback());
        if (submissionId === 'new' && loadGeneration === this.assessmentLoadGeneration) {
            // Update the url with the new id, without reloading the page, to make the history consistent
            // Build the path through the router. Artemis uses path-based routing, so window.location.hash is empty and
            // using it here rewrites the address to the application root once the submission has loaded.
            const newUrl = this.router
                .createUrlTree(
                    getLinkToSubmissionAssessment(
                        ExerciseType.PROGRAMMING,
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
        }
    }

    @HostListener('window:beforeunload', ['$event'])
    handleBeforeUnload(event: BeforeUnloadEvent) {
        if (this.hasPendingChanges && this.submission() !== undefined) {
            // Required to trigger the native prompt in modern browsers
            event.preventDefault();
        }
    }

    private loadRandomSubmission(exerciseId: number): Observable<ProgrammingSubmission | undefined> {
        return this.programmingSubmissionService.getSubmissionWithoutAssessment(exerciseId, true, this.correctionRound());
    }

    private loadSubmission(submissionId: number): Observable<ProgrammingSubmission> {
        return this.programmingSubmissionService.lockAndGetProgrammingSubmissionParticipation(submissionId, this.correctionRound());
    }

    private async handleReceivedSubmission(submission: ProgrammingSubmission): Promise<void> {
        this.loadingInitialSubmission.set(false);
        // Reset for the new submission so a stale automatic-feedback banner from the previous one doesn't linger.
        this.hasAcceptedFeedbackSuggestions.set(false);
        // Reset so a still-pending request for the previous submission can't leave this one's banner spinning
        // forever if this submission doesn't need suggestions and never starts its own request.
        this.loadingFeedbackSuggestions.set(false);

        // Set domain to correctly fetch data
        this.domainService.setDomain([DomainType.PARTICIPATION, submission.participation!]);
        this.submission.set(submission);
        const manualResult = getLatestSubmissionResult(submission);
        if (!manualResult?.submission) {
            manualResult!.submission = submission;
        }
        this.manualResult.set(manualResult);
        const participation = submission.participation!;
        participation.submissions = [submission];
        this.participation.set(participation);
        const exercise = participation.exercise as ProgrammingExercise;
        this.exercise.set(exercise);
        /**
         * CARE: Setting access rights for exercises should not happen this way and is a workaround.
         *       The access rights should always be set when loading the exercise/course in the service!
         * Problem: For a reason, which I do not understand, the exercise is undefined when the exercise is loaded
         *       leading to {@link AccountService#setAccessRightsForExerciseAndReferencedCourse} skipping setting the
         *       access rights.
         *       This problem reoccurs in {@link FileUploadAssessmentComponent#initializePropertiesFromSubmission}
         */
        this.accountService.setAccessRightsForExercise(exercise);
        this.hasAssessmentDueDatePassed.set(!!exercise?.assessmentDueDate && dayjs(exercise.assessmentDueDate).isBefore(dayjs()));

        this.checkPermissions();
        this.handleFeedback();
        this.getComplaint();
        this.calculateTotalScore();
        // Only load suggestions for new assessments, they don't make sense later.
        // The assessment is new if it only contains automatic feedback.
        if (this.isEligibleForFeedbackSuggestions()) {
            // Another tab may have changed the AI Experience choice since this tab cached it; re-check right before
            // deciding whether to auto-fetch, so a stale "accepted" cache doesn't fire a request the server will reject.
            // The router can reuse this component for another submission while the refresh is pending; that
            // submission runs its own eligibility check, so this continuation must not fetch on its behalf.
            const manualResultAtStart = this.manualResult();
            await firstValueFrom(this.aiExperienceOptInService.refreshAiExperience());
            if (this.submission() === submission && this.manualResult() === manualResultAtStart && !this.requiresAiExperienceOptIn()) {
                await this.loadFeedbackSuggestions();
            }
        }
    }

    private handleErrorResponse(error: HttpErrorResponse): void {
        this.loadingInitialSubmission.set(false);
        const assessmentNotPossibleYet = getAssessmentNotPossibleYetState(error);
        if (assessmentNotPossibleYet) {
            // the panel below the header explains this permanently, so an additional toast would only repeat it
            this.assessmentNotPossibleYet.set(assessmentNotPossibleYet);
            this.alertService.closeAll();
            return;
        }
        this.participationCouldNotBeFetched.set(true);
        if (error?.error?.errorKey === 'lockedSubmissionsLimitReached') {
            this.lockLimitReached.set(true);
        } else if (error?.error) {
            this.onError(error?.error?.detail || 'Not Found');
        }
    }

    onOptInToAiFeedbackSuggestions(): void {
        // The router can reuse this component for another submission while the modal or the preference update is
        // pending; only fetch for the submission that showed the hint, and only while it is still unassessed.
        const submissionAtPrompt = this.submission();
        const manualResultAtPrompt = this.manualResult();
        this.aiExperienceOptInService.promptForAiUsage(() => {
            if (this.submission() !== submissionAtPrompt || this.manualResult() !== manualResultAtPrompt || !this.isEligibleForFeedbackSuggestions()) {
                return;
            }
            void this.loadFeedbackSuggestions();
        });
    }

    /** Suggestions only make sense for a new assessment, i.e. one that contains nothing but automatic feedback. */
    isEligibleForFeedbackSuggestions(): boolean {
        return (
            this.isFeedbackSuggestionsEnabled() &&
            (this.manualResult()?.feedbacks?.length ?? 0) === this.automaticFeedback().length &&
            this.referencedFeedback().length === 0 &&
            this.unreferencedFeedback().length === 0
        );
    }

    /**
     * Load the feedback suggestions for the current submission from Athena.
     */
    private async loadFeedbackSuggestions(): Promise<void> {
        // The component is reused across submissions on param-only navigation, so a response for an earlier
        // submission can arrive after the navigation to a later one has started. Only the latest request may
        // mutate the assessment, show an error, or clear the loading state.
        const requestGeneration = ++this.feedbackSuggestionsRequestGeneration;
        const isStale = () => requestGeneration !== this.feedbackSuggestionsRequestGeneration;
        // A save or submit that completes while the request is in flight replaces the manual result without starting a new
        // request, so the generation alone cannot tell that the suggestions would end up on a result they were not requested for.
        const requestedManualResult = this.manualResult();
        this.loadingFeedbackSuggestions.set(true);
        try {
            const feedbackSuggestions = (await firstValueFrom(this.athenaService.getProgrammingFeedbackSuggestions(this.exercise(), this.submission()!.id!))) ?? [];
            if (isStale() || this.manualResult() !== requestedManualResult) {
                return;
            }
            const allFeedback = [...this.referencedFeedback(), ...this.unreferencedFeedback()];
            const newSuggestions = feedbackSuggestions.filter((suggestion) =>
                allFeedback.every(
                    (feedback) =>
                        Feedback.stripSuggestionPrefix(feedback.text ?? '') !== Feedback.stripSuggestionPrefix(suggestion.text ?? '') ||
                        feedback.detailText !== suggestion.detailText ||
                        feedback.reference !== suggestion.reference,
                ),
            );
            // Feedback suggestions are automatically accepted: add them directly to the editable feedback list.
            if (newSuggestions.length > 0) {
                const manualResult = this.manualResult();
                if (manualResult) {
                    manualResult.feedbacks = [...(manualResult.feedbacks ?? []), ...newSuggestions];
                }
                this.hasAcceptedFeedbackSuggestions.set(true);
                // Auto-accepted suggestions are unsaved changes: warn on navigation away like any other edit.
                this.hasPendingChanges = true;
                this.handleFeedback();
                // Suggestions loaded from the opt-in hint arrive after the assessment was validated without them.
                this.validateFeedback();
            }
        } catch (error) {
            if (isStale()) {
                return;
            }
            if ((error as HttpErrorResponse)?.error?.errorKey === 'llmSelectionRequired') {
                // The assessor's AI Experience choice changed (e.g. in another tab) between this tab caching it and
                // this request; refresh so the opt-in hint reacts instead of leaving this silently failed.
                await firstValueFrom(this.aiExperienceOptInService.refreshAiExperience());
            } else {
                // Not onError(): that also clears the save/submit busy flags, which a pending save still relies on.
                this.alertService.error('artemisApp.programmingAssessment.loadFeedbackSuggestionsFailed');
            }
        } finally {
            if (!isStale()) {
                this.loadingFeedbackSuggestions.set(false);
            }
        }
    }

    /**
     * For a file, computes the diff between the template and the submission currently being viewed, then highlights changed or edited lines in the editor.
     * If the file did not exist in the template, all lines will be highlighted.
     * @param selectedFile The file that has been selected in the editor.
     */
    highlightChangedLines(selectedFile: string) {
        const codeEditorContainer = this.codeEditorContainer();
        if (selectedFile && codeEditorContainer?.selectedFile) {
            if (!this.templateFileSession[selectedFile]) {
                const lastLine = codeEditorContainer.getNumberOfLines() - 1;
                this.highlightLines(0, lastLine);
            } else {
                // Calculation of the diff, see: https://github.com/google/diff-match-patch/wiki/Line-or-Word-Diffs
                const diffArray = this.diffMatchPatch.diff_linesToChars(this.templateFileSession[selectedFile], codeEditorContainer.getText());
                const lineText1 = diffArray.chars1;
                const lineText2 = diffArray.chars2;
                const lineArray = diffArray.lineArray;
                const diffs = this.diffMatchPatch.diff_main(lineText1, lineText2, false);
                this.diffMatchPatch.diff_charsToLines(diffs, lineArray);

                // Setup counter to know on which range to highlight in the code editor
                let counter = 0;
                diffs.forEach((diffElement) => {
                    // No changes
                    if (diffElement[0] === 0) {
                        const lines = diffElement[1].split(/\r?\n/);
                        counter += lines.length - 1;
                    }
                    // Newly added
                    if (diffElement[0] === 1) {
                        const lines = diffElement[1].split(/\r?\n/).filter(Boolean);
                        const firstLineToHighlight = counter;
                        const lastLineToHighlight = counter + lines.length - 1;
                        this.highlightLines(firstLineToHighlight, lastLineToHighlight);
                        counter += lines.length;
                    }
                });
            }
        }
    }

    private highlightLines(firstLine: number, lastLine: number) {
        // We add 1 to make the lines 1-based.
        this.codeEditorContainer()!.highlightLines(firstLine + 1, lastLine + 1);
    }

    /**
     * Inline cards debounce their reports, so their last edit has to reach the result before it is sent.
     * @returns whether an edit was reported
     */
    private flushInlineFeedback(): boolean {
        return this.codeEditorContainer()?.flushInlineFeedback() ?? false;
    }

    /**
     * Reports the edits the inline cards still hold back. The header enabled Save or Submit without them, for example on
     * Ctrl+S right after typing, so the assessment is checked again when an edit arrives.
     * @param incompleteAllowed whether the assessment may be sent even if it is not valid
     * @returns whether the assessment may be sent
     */
    private flushInlineFeedbackBeforeSending(incompleteAllowed: boolean): boolean {
        if (!this.flushInlineFeedback() || incompleteAllowed || this.assessmentsAreValid()) {
            return true;
        }
        this.alertService.error('artemisApp.programmingAssessment.invalidAssessments');
        return false;
    }

    /**
     * Save the assessment
     */
    save(): void {
        // Like the Save button, an assessment note allows saving incomplete feedback.
        if (!this.flushInlineFeedbackBeforeSending(Result.hasNonEmptyAssessmentNote(this.manualResult()))) {
            return;
        }
        this.saveBusy.set(true);
        this.handleSaveOrSubmit(undefined, 'artemisApp.textAssessment.saveSuccessful');
    }

    /**
     * Submit the assessment
     */
    async submit(): Promise<void> {
        if (!this.flushInlineFeedbackBeforeSending(false)) {
            return;
        }
        this.submitBusy.set(true);
        this.handleSaveOrSubmit(true, 'artemisApp.textAssessment.submitSuccessful');
    }

    /**
     * Shared functionality for save and submit
     *
     * @param submit true if the user submits, undefined if the user saves
     * @param translationKey key for the alert to be shown on success
     */
    private handleSaveOrSubmit(submit: boolean | undefined, translationKey: string) {
        const requestResult = deepClone(this.manualResult()!);
        breakCircularResultBackReferences(requestResult);
        this.manualResultService.saveAssessment(this.participation().id!, requestResult, submit).subscribe({
            next: (response) => this.handleSaveOrSubmitSuccessWithAlert(response, translationKey),
            error: (error: HttpErrorResponse) => {
                if (!alertIfAssessmentNotPossibleYet(error, this.alertService, this.datePipe)) {
                    this.onError(`error.${error?.error?.errorKey}`);
                }
                this.saveBusy.set(false);
                this.submitBusy.set(false);
            },
        });
    }

    /**
     * Cancel the assessment
     */
    cancel(): void {
        this.cancelBusy.set(true);
        const confirmCancel = window.confirm(this.cancelConfirmationText);
        if (confirmCancel && this.exercise() && this.submission()) {
            this.manualResultService.cancelAssessment(this.submission()!.id!, this.manualResult()?.id).subscribe(() => this.navigateBack());
        }
        this.cancelBusy.set(false);
        this.hasPendingChanges = false;
    }

    /**
     * Go to next submission
     */
    nextSubmission() {
        this.loadingParticipation.set(true);
        this.submission.set(undefined);
        // The manual result stays in place until the lookup below navigates, so a suggestion response arriving in between
        // would otherwise still pass as current.
        this.feedbackSuggestionsRequestGeneration++;
        this.loadingFeedbackSuggestions.set(false);
        this.programmingSubmissionService.getSubmissionWithoutAssessment(this.exercise().id!, true, this.correctionRound()).subscribe({
            next: (response?: ProgrammingSubmission) => {
                this.loadingParticipation.set(false);

                // there are no unassessed submissions
                if (!response) {
                    this.submission.set(undefined);
                    this.manualResult.set(undefined);
                    this.isAssessor.set(false);
                    this.automaticFeedback.set([]);
                    this.hasAcceptedFeedbackSuggestions.set(false);
                    return;
                }

                // if override set, skip navigation
                const overrideNextSubmission = this.overrideNextSubmission();
                if (overrideNextSubmission) {
                    overrideNextSubmission(response.id!);
                    return;
                }

                const url = getLinkToSubmissionAssessment(
                    ExerciseType.PROGRAMMING,
                    this.courseId,
                    this.exerciseId,
                    response.participation?.id,
                    response.id!,
                    this.examId,
                    this.exerciseGroupId,
                    undefined,
                );
                // Merge rather than replace: a supplied queryParams object drops every other parameter, testRun among
                // them. The other three assessment editors were fixed this way in #13421, this one was missed.
                void this.router.navigate(url, { queryParams: { 'correction-round': this.correctionRound() }, queryParamsHandling: 'merge' });
            },
            error: (error: HttpErrorResponse) => {
                this.loadingParticipation.set(false);
                if (error.error && error.error.errorKey === 'lockedSubmissionsLimitReached') {
                    // the lock limit is reached
                    this.onError('artemisApp.submission.lockedSubmissionsLimitReached');
                } else if (!alertIfAssessmentNotPossibleYet(error, this.alertService, this.datePipe)) {
                    this.onError(error?.message);
                }
            },
        });
    }

    /**
     * Sends the current (updated) assessment to the server to update the original assessment after a complaint was accepted.
     * The corresponding complaint response is sent along with the updated assessment to prevent additional requests.
     *
     * @param assessmentAfterComplaint the response to the complaint that is sent to the server along with the assessment update along with onSuccess and onError callbacks
     */
    onUpdateAssessmentAfterComplaint(assessmentAfterComplaint: AssessmentAfterComplaint): void {
        this.flushInlineFeedback();
        this.validateFeedback();
        if (!this.assessmentsAreValid()) {
            this.alertService.error('artemisApp.programmingAssessment.invalidAssessments');
            assessmentAfterComplaint.onError();
            return;
        }
        if (!Feedback.haveCreditsInBounds([...this.referencedFeedback(), ...this.unreferencedFeedback()])) {
            this.alertService.error(FEEDBACK_CREDITS_OUT_OF_BOUNDS);
            assessmentAfterComplaint.onError();
            return;
        }
        if (!this.checkFeedbackChangeForAcceptedComplaint(assessmentAfterComplaint)) {
            assessmentAfterComplaint.onError();
            return;
        }

        // Reassemble the manual result's feedbacks from the editor state first, then snapshot them: getFeedbacksForUpdateAfterComplaint must
        // capture the freshly assembled feedback list, not the pre-edit one.
        this.setFeedbacksForManualResult();
        const feedbacks = this.complaintService.getFeedbacksForUpdateAfterComplaint(this.manualResult()!.feedbacks!);
        const complaintResponse = this.complaintService.getComplaintResponseForUpdateAfterComplaint(assessmentAfterComplaint.complaintResponse);

        this.manualResultService.updateAfterComplaint(feedbacks, complaintResponse, this.submission()!.id!, this.manualResult()!.assessmentNote?.note).subscribe({
            next: (result: Result) => {
                assessmentAfterComplaint.onSuccess();
                this.submission()!.results![0] = result;
                this.manualResult.set(result);
                this.alertService.closeAll();
                this.alertService.success('artemisApp.assessment.messages.updateAfterComplaintSuccessful');
            },
            error: (httpErrorResponse: HttpErrorResponse) => {
                assessmentAfterComplaint.onError();
                alertUpdateAfterComplaintFailure(this.alertService, httpErrorResponse, 'artemisApp.assessment.messages.updateAfterComplaintFailed');
            },
        });
    }

    /**
     * Navigates back to previous view
     */
    navigateBack() {
        assessmentNavigateBack(this.location, this.router, this.exercise(), this.isTestRun());
    }

    /**
     * Boolean which determines whether the user can override a result.
     * If no exercise is loaded, for example during loading between exercises, we return false.
     * Instructors can always override a result.
     * Tutors can override their own results within the assessment due date, if there is no complaint about their assessment.
     * They cannot override a result anymore, if there is a complaint. Another tutor must handle the complaint.
     * Kept as a getter (not computed) because the result also depends on the current time, which is not signal-tracked.
     */
    get canOverride(): boolean {
        const exercise = this.exercise();
        if (exercise) {
            if (exercise.isAtLeastInstructor) {
                // Instructors can override any assessment at any time.
                return true;
            }
            if (this.complaint() && this.isAssessor()) {
                // If there is a complaint, the original assessor cannot override the result anymore.
                return false;
            }
            let isBeforeAssessmentDueDate = true;
            // Add check as the assessmentDueDate must not be set for exercises
            if (exercise.assessmentDueDate) {
                isBeforeAssessmentDueDate = dayjs().isBefore(exercise.assessmentDueDate);
            }
            // tutors are allowed to override one of their assessments before the assessment due date.
            return this.isAssessor() && isBeforeAssessmentDueDate;
        }
        return false;
    }

    /**
     * Updates the referenced feedbacks, which are the inline feedbacks added directly in the code.
     * @param feedbacks Inline feedbacks directly in the code
     */
    onUpdateFeedback(feedbacks: Feedback[]) {
        // Filter out other feedback than manual feedback
        this.referencedFeedback.set(feedbacks.filter((feedbackElement) => feedbackElement.reference != undefined && feedbackElement.type === FeedbackType.MANUAL));
        // Re-derive automatic feedback from the same emitted array: editing an inline automatic/static-analysis
        // feedback retags it to MANUAL (see CodeEditorTutorAssessmentInlineFeedbackComponent.updateFeedback), and
        // without this it would remain in this signal's previous, now-stale value and be counted twice.
        this.automaticFeedback.set(feedbacks.filter((feedbackElement) => feedbackElement.type === FeedbackType.AUTOMATIC));
        this.validateFeedback();
        this.hasPendingChanges = true;
    }

    /**
     * Show an error as an alert in the top of the editor HTML.
     * Used by other components to display errors.
     * The error must already be provided translated by the emitting component.
     */
    onError(error: string) {
        this.alertService.error(error);
        this.saveBusy.set(false);
        this.cancelBusy.set(false);
        this.submitBusy.set(false);
        this.nextSubmissionBusy.set(false);
    }

    /**
     *  Validate the feedback of the assessment with the guarantee that it has changed.
     */
    validateUpdatedFeedback(updatedFeedbacks?: Feedback[]): void {
        if (updatedFeedbacks) {
            this.unreferencedFeedback.set(updatedFeedbacks);
        }
        this.validateFeedback();
        this.hasPendingChanges = true;
    }

    /**
     * Validate the feedback of the assessment
     */
    validateFeedback(): void {
        this.calculateTotalScore();
        if (this.exercise().allowComplaintsForAutomaticAssessments) {
            // We don't need manual feedback here
            this.assessmentsAreValid.set(true);
            return;
        }
        // Every manual feedback, inline or general, needs points and a description (or a grading instruction's text):
        // the title is only a heading and is filled with a default when left empty, so the description carries the comment.
        const manualFeedback = [...this.referencedFeedback(), ...this.unreferencedFeedback()];
        this.assessmentsAreValid.set(Feedback.haveCreditsAndComments(manualFeedback));
    }

    /** Set by the assessment layout when another user cancelled or took over the open assessment; the editor is read-only from then on. */
    readonly lockLost = signal(false);

    /**
     * Defines whether the inline feedback should be read only or not
     */
    readOnly() {
        return (
            this.lockLost() ||
            !isAllowedToModifyFeedback(this.isTestRun(), this.isAssessor(), this.hasAssessmentDueDatePassed(), this.manualResult(), this.complaint(), this.exercise())
        );
    }

    /** Inline cards are read-only while a save or submit is in flight, so no edit can be lost to the response. */
    readonly inlineFeedbackReadOnly = computed(() => this.readOnly() || this.saveBusy() || this.submitBusy());

    private handleSaveOrSubmitSuccessWithAlert(response: HttpResponse<Result>, translationKey: string): void {
        const result = response.body!;
        this.submission()!.results![0] = result;
        this.manualResult.set(result);
        this.alertService.closeAll();
        this.alertService.success(translationKey);
        this.saveBusy.set(false);
        this.submitBusy.set(false);
        this.checkPermissions();
        this.hasPendingChanges = false;
    }

    /**
     * Checks if there is a manual result and the user is the assessor. If there is no manual result, then the user is the assessor.
     * Checks if the user is at least instructor in course.
     */
    private checkPermissions() {
        const assessor = this.manualResult()?.assessor;
        if (assessor) {
            this.isAssessor.set(isAssessorOfResult(this.manualResult(), this.userId, this.exercise(), this.participation()));
        } else {
            this.isAssessor.set(true);
        }
    }

    private getComplaint(): void {
        const submission = this.submission();
        if (!submission) {
            return;
        }
        this.complaintService.findBySubmissionIdForAssessment(submission.id!).subscribe({
            next: (res) => {
                if (!res.body) {
                    return;
                }
                this.complaint.set(this.complaintService.convertComplaintFromServer(res.body, this.manualResult()));
            },
            error: (err: HttpErrorResponse) => {
                this.onError(err?.message);
            },
        });
    }

    private handleFeedback(): void {
        const feedbacks = this.manualResult()?.feedbacks ?? [];
        this.totalScoreBeforeAssessment = this.calculateTotalScoreOfFeedbacks(feedbacks);
        const automaticFeedback = feedbacks.filter((feedback) => feedback.type === FeedbackType.AUTOMATIC);
        this.automaticFeedback.set(automaticFeedback);
        // When manual result only contains automatic feedback elements (when assessing for the first time), no manual assessment was yet saved or submitted.
        if (feedbacks.length === automaticFeedback.length) {
            this.isFirstAssessment = true;
        }

        this.unreferencedFeedback.set(feedbacks.filter((feedbackElement) => feedbackElement.reference == undefined && feedbackElement.type === FeedbackType.MANUAL_UNREFERENCED));
        this.referencedFeedback.set(feedbacks.filter((feedbackElement) => feedbackElement.reference != undefined && feedbackElement.type === FeedbackType.MANUAL));
        this.onFeedbackLoaded.emit();
    }

    checkFeedbackChangeForAcceptedComplaint(assessmentAfterComplaint: AssessmentAfterComplaint) {
        if (!assessmentAfterComplaint.complaintResponse.complaint?.accepted) {
            return true;
        }
        const allNewFeedbacks = [...this.referencedFeedback(), ...this.unreferencedFeedback(), ...this.automaticFeedback()];
        const newTotalScore = this.calculateTotalScoreOfFeedbacks(allNewFeedbacks);
        if (this.totalScoreBeforeAssessment >= newTotalScore) {
            return window.confirm(this.acceptComplaintWithoutMoreScoreText);
        }
        return true;
    }

    private setFeedbacksForManualResult() {
        this.manualResult()!.feedbacks = [...this.referencedFeedback(), ...this.unreferencedFeedback(), ...this.automaticFeedback()];
    }

    private setAttributesForManualResult(totalScore: number) {
        this.setFeedbacksForManualResult();
        const manualResult = this.manualResult()!;
        // Manual result is always rated and has feedback
        manualResult.rated = true;
        this.isFirstAssessment = false;

        manualResult.score = (totalScore / this.exercise().maxPoints!) * 100;
        // Notify the preview while keeping the result shared with the editor's inline feedback.
        this.manualResult.set(manualResult);
    }

    private calculateTotalScore() {
        const feedbacks = [...this.referencedFeedback(), ...this.unreferencedFeedback(), ...this.automaticFeedback()];
        const totalScore = this.calculateTotalScoreOfFeedbacks(feedbacks);
        // Set attributes of manual result
        this.setAttributesForManualResult(totalScore);
    }

    private calculateTotalScoreOfFeedbacks(feedbacks: Feedback[]): number {
        // Shared with the score summary of the feedback list, so both can never disagree.
        return this.structuredGradingCriterionService.computeAssessmentScore(feedbacks, getTotalMaxPoints(this.exercise()), true).total;
    }
}
