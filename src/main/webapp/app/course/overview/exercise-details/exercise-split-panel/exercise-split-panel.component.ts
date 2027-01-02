import { LecturePlaybackService } from 'app/lecture/shared/playback/lecture-playback.service';
import { Component, computed, effect, inject, input, model, output, signal, untracked } from '@angular/core';
import { ActivatedRoute, ChildrenOutletContexts, Router, RouterLink, RouterOutlet } from '@angular/router';
import { Exercise, ExerciseType, getIcon } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { participationChildRouteSegments } from 'app/course/overview/exercise-details/participation-child-route';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { faComment } from '@fortawesome/free-solid-svg-icons/faComment';
import { faGear } from '@fortawesome/free-solid-svg-icons/faGear';
import { faGraduationCap } from '@fortawesome/free-solid-svg-icons/faGraduationCap';
import { ProblemStatementComponent } from 'app/course/overview/exercise-details/problem-statement/problem-statement.component';
import { ExerciseSubmission, isExerciseSubmission } from 'app/exercise/shared/exercise-submission.interface';
import { LiveQuizParticipationStatus, QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { QuizSubmission } from 'app/quiz/shared/entities/quiz-submission.model';
import { QuizParticipationBase } from 'app/quiz/overview/participation/quiz-participation.base';
import { ParticipationMode } from 'app/exercise/exercise-headers/participation-mode-toggle/participation-mode-toggle.component';
import { isCommunicationEnabled, isMessagingEnabled } from 'app/course/shared/entities/course.model';
import { PanelDirective, ResizablePanelsComponent } from 'app/shared-ui/components/resizable-panels/resizable-panels.component';
import { ExerciseHeadersInformationComponent } from 'app/exercise/exercise-headers/exercise-headers-information/exercise-headers-information.component';
import { SubmissionPolicy } from 'app/exercise/shared/entities/submission/submission-policy.model';
import { ChatServiceMode, IrisChatService } from 'app/iris/overview/services/iris-chat.service';
import { IrisBaseChatbotComponent } from 'app/iris/overview/base-chatbot/iris-base-chatbot.component';
import { IrisLogoComponent, IrisLogoSize } from 'app/iris/overview/iris-logo/iris-logo.component';
import { IrisPanelNotificationsDirective } from 'app/iris/overview/iris-panel-notifications/iris-panel-notifications.directive';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ResetRepoButtonComponent } from 'app/course/overview/exercise-details/reset-repo-button/reset-repo-button.component';
import { ComplaintsStudentViewComponent } from 'app/assessment/overview/complaints-for-students/complaints-student-view.component';
import { RatingComponent } from 'app/exercise/rating/rating.component';
import { ProgrammingExerciseExampleSolutionRepoDownloadComponent } from 'app/programming/shared/actions/example-solution-repo-download/programming-exercise-example-solution-repo-download.component';
import { CompetencyContributionComponent } from 'app/atlas/shared/competency-contribution/competency-contribution.component';
import { LtiInitializerComponent } from 'app/course/overview/exercise-details/lti-initializer/lti-initializer.component';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiPanelComponent } from '@tumaet/ui-angular/panel';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { PlagiarismVerdict } from 'app/plagiarism/shared/entities/PlagiarismVerdict';
import { PlagiarismCaseInfo } from 'app/plagiarism/shared/entities/PlagiarismCaseInfo';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { ExampleSolutionInfo } from 'app/exercise/services/exercise.service';
import { DiscussionSectionComponent } from 'app/communication/shared/discussion-section/discussion-section.component';
import { ModelingEditorComponent } from 'app/modeling/shared/modeling-editor/modeling-editor.component';
import { AccountService } from 'app/core/auth/account.service';
import { TeamPracticeHintComponent } from 'app/course/overview/exercise-details/team-practice-hint/team-practice-hint.component';
import { LLMSelectionDecision } from 'app/account/user/shared/dto/updateLLMSelectionDecision.dto';
import { ComprehensionCheckPanelComponent } from 'app/metis/overview/comprehension-check-panel/comprehension-check-panel.component';

@Component({
    selector: 'jhi-exercise-split-panel',
    templateUrl: './exercise-split-panel.component.html',
    imports: [
        RouterOutlet,
        RouterLink,
        ResizablePanelsComponent,
        PanelDirective,
        IrisPanelNotificationsDirective,
        ExerciseHeadersInformationComponent,
        ProblemStatementComponent,
        IrisBaseChatbotComponent,
        IrisLogoComponent,
        TranslateDirective,
        ResetRepoButtonComponent,
        ComplaintsStudentViewComponent,
        RatingComponent,
        ModelingEditorComponent,
        ProgrammingExerciseExampleSolutionRepoDownloadComponent,
        CompetencyContributionComponent,
        LtiInitializerComponent,
        TumAetUiTooltipDirective,
        TumAetUiButtonDirective,
        ArtemisTranslatePipe,
        DiscussionSectionComponent,
        TumAetUiPanelComponent,
        TeamPracticeHintComponent,
        ComprehensionCheckPanelComponent,
    ],
})
export class ExerciseSplitPanelComponent {
    protected readonly playback = inject(LecturePlaybackService, { optional: true });
    private readonly chatService = inject(IrisChatService);
    private readonly accountService = inject(AccountService);
    private readonly router = inject(Router);
    private readonly route = inject(ActivatedRoute);
    private readonly childrenOutletContexts = inject(ChildrenOutletContexts);
    // Tracks whether a quiz batch is started / the quiz has ended, from the server-provided exercise data.
    // Updated via effect (safe for required inputs) rather than computed (would throw NG0950 during early init).
    private readonly _quizBatchStarted = signal(false);
    private readonly _quizEnded = signal(false);
    private readonly _quizHasStarted = signal(false);
    private readonly _quizComponent = signal<QuizParticipationBase | undefined>(undefined);
    /** The routed participation component, so `canSubmit` can ask a read-only surface to withdraw the Submit action. */
    private readonly _submissionComponent = signal<ExerciseSubmission | undefined>(undefined);
    private quizStartedSubscription: { unsubscribe(): void } | undefined;
    private quizSubmittedSubscription: { unsubscribe(): void } | undefined;
    private liveQuizStatusSubscription: { unsubscribe(): void } | undefined;
    private quizPracticeParticipationSubscription: { unsubscribe(): void } | undefined;
    private liveQuizResultSubscription: { unsubscribe(): void } | undefined;

    readonly quizSubmitted = output<QuizSubmission>();
    readonly quizPracticeParticipationChanged = output<StudentParticipation>();
    readonly liveQuizResultParticipation = output<StudentParticipation>();
    readonly liveQuizStatusChange = output<LiveQuizParticipationStatus | undefined>();

    readonly quizSubmitDisabled = computed(() => this._quizComponent()?.isSubmitDisabled() ?? false);
    // Exposes the active quiz component's mode as a reactive signal so parent templates
    // can guard against stale submit-disabled state during the live→practice transition.
    readonly quizComponentMode = computed(() => this._quizComponent()?.mode());
    // The attempt state is cached per UI tick, so pair it with the mode the component reports right now.
    readonly quizPracticeAttemptFinished = computed(() => this.quizComponentMode() === 'practice' && (this._quizComponent()?.practiceAttemptFinished() ?? false));
    readonly quizPracticeInProgress = computed(() => this.exercise().type === ExerciseType.QUIZ && this.participationMode() === 'practice' && !this.quizPracticeAttemptFinished());
    readonly quizSubmitTitle = computed(() => this._quizComponent()?.submitTitleKey() ?? 'entity.action.submit');
    readonly quizLiveHeaderInfo = computed(() => this._quizComponent()?.liveHeaderInfo());

    protected readonly IrisLogoSize = IrisLogoSize;
    protected readonly faGear = faGear;
    protected readonly faComment = faComment;
    protected readonly faGraduationCap = faGraduationCap;
    protected readonly faCircleInfo = faCircleInfo;
    protected readonly getIcon = getIcon;
    protected readonly ExerciseType = ExerciseType;
    protected readonly AssessmentType = AssessmentType;
    protected readonly PlagiarismVerdict = PlagiarismVerdict;

    readonly exercise = input.required<Exercise>();
    readonly learningPathMode = input(false);
    readonly studentParticipation = input<StudentParticipation>();
    readonly irisEnabled = input<boolean>(false);
    /** Whether the exercise runs a Metis comprehension check; the panel itself handles a student who opted out of AI. */
    readonly metisEnabled = input<boolean>(false);
    readonly courseId = input.required<number>();
    readonly gradedStudentParticipation = input<StudentParticipation>();
    /** The practice participation of the student, which tells the details whether practice can still be started. */
    readonly practiceParticipation = input<StudentParticipation>();
    readonly plagiarismCaseInfo = input<PlagiarismCaseInfo>();
    readonly latestRatedResult = input<Result>();
    /** The result selected in the history dropdown, shared with the information boxes of the title bar. */
    readonly displayedResult = model<Result | undefined>(undefined);
    /** The assessment the rating is for, which is not rated itself for a late submission. */
    readonly latestTutorAssessment = input<Result>();
    readonly resultWithComplaint = input<Result>();
    readonly allowComplaintsForAutomaticAssessments = input<boolean>(false);
    readonly exampleSolutionInfo = input<ExampleSolutionInfo>();
    readonly participationMode = input<ParticipationMode>('graded');
    readonly submissionPolicy = input<SubmissionPolicy>();
    readonly athenaEnabled = input<boolean>(false);
    readonly quizLiveStatus = input<LiveQuizParticipationStatus>();
    /** Whether the title bar is showing the status and due date pills, in which case the details leave them out. */
    readonly titleBarShowsPills = input<boolean>(false);
    /**
     * Keeps the side panels collapsed while it is true, for example while a quiz runs, and opens them when it ends. The student
     * can still open them by hand. A manual collapse or expand of the right panel of this split panel, also before the quiz
     * starts, ends the automatic behaviour for this instance: a student's own choice is never overridden, so the panels then
     * neither collapse for the quiz nor open again afterwards.
     */
    readonly collapseSidePanels = input<boolean>(false);

    /**
     * Stable key describing the sub-route this panel should navigate to. It deliberately captures only the route
     * *identity* (exercise type/id, participation id, mode, quiz child, online-editor flag) — never the exercise/participation
     * object references. An incoming result replaces the participation object while keeping its id; without this key
     * the navigation effect would re-run on every such change and re-issue router.navigate mid-transition, re-creating
     * the whole code-editor subtree in a loop (flooding the server, see PR #12976). Returns undefined while no
     * navigable target exists yet.
     */
    private readonly navigationTargetKey = computed(() => {
        if (this.awaitingQuizStart()) {
            return undefined;
        }
        const exercise = this.exercise();
        if (!exercise?.id) {
            return undefined;
        }
        const participationId = this.studentParticipation()?.id;
        let quizChild: string | undefined;
        if (exercise.type === ExerciseType.QUIZ && this.router.lastSuccessfulNavigation()) {
            // The panel still holds the previous quiz while the next exercise loads.
            const routedId = this.route.snapshot.paramMap.get('exerciseId');
            if (routedId !== null && Number(routedId) !== exercise.id) {
                return undefined;
            }
            // Opening the same quiz's bare link detaches the child but reuses this panel.
            quizChild = this.route.firstChild?.snapshot.url[0]?.path;
        }
        return [exercise.type, exercise.id, participationId ?? '', this.participationMode(), quizChild ?? '', (exercise as ProgrammingExercise).allowOnlineEditor ?? ''].join('|');
    });

    readonly showDiscussion = computed(() => {
        const course = this.exercise().course;
        return !!course && (isCommunicationEnabled(course) || isMessagingEnabled(course));
    });

    private static getChatMode(type: ExerciseType): ChatServiceMode | undefined {
        switch (type) {
            case ExerciseType.PROGRAMMING:
                return ChatServiceMode.PROGRAMMING_EXERCISE;
            case ExerciseType.TEXT:
                return ChatServiceMode.TEXT_EXERCISE;
            default:
                return undefined;
        }
    }

    readonly showIris = computed(() => {
        const exercise = this.exercise();
        return this.irisEnabled() && !!ExerciseSplitPanelComponent.getChatMode(exercise.type!) && !exercise.exerciseGroup;
    });

    readonly irisPanelStartsCollapsed = computed(
        () => this.accountService.userIdentity()?.selectedLLMUsage === LLMSelectionDecision.NO_AI && this.showIris() && !this.showEditorPanel(),
    );

    /** The comprehension check exists for programming course exercises only; exam exercises never get one. */
    readonly showMetis = computed(() => this.metisEnabled() && this.exercise().type === ExerciseType.PROGRAMMING && !this.exercise().exerciseGroup);

    readonly showCodeEditor = computed(() => {
        const exercise = this.exercise();
        return exercise.type === ExerciseType.PROGRAMMING && (exercise as ProgrammingExercise).allowOnlineEditor;
    });

    // The learning path embeds the details outside the exercises route, which owns the editor outlets.
    readonly learningPathLink = computed(() => {
        if (!this.learningPathMode()) return undefined;
        const exercise = this.exercise();
        const participation = this.studentParticipation();
        if (exercise.type === ExerciseType.QUIZ) {
            const mode = this.participationMode() === 'practice' ? 'practice' : 'live';
            const attempt = mode === 'practice' && participation?.testRun && participation.id ? [participation.id] : [];
            return ['/courses', this.courseId(), 'exercises', 'quiz-exercises', exercise.id, mode, ...attempt];
        }
        const segments = participation && participationChildRouteSegments(exercise, participation);
        return segments ? ['/courses', this.courseId(), 'exercises', ...segments] : undefined;
    });

    // The usual bare exercise link immediately opens the live quiz, which may start a timed participation.
    // Entering from the previous lecture unit must first stop at the exercise details.
    protected readonly openedQuiz = signal<number | undefined>(undefined);
    protected readonly awaitingQuizStart = computed(() => {
        const exercise = this.exercise();
        // Bare and child quiz URLs reuse this component. Re-evaluate the child after every successful navigation.
        const hasChild = this.router.lastSuccessfulNavigation() && !!this.route.firstChild;
        return (
            exercise.type === ExerciseType.QUIZ &&
            !!exercise.id &&
            (this.playback?.current()?.exerciseId === exercise.id || this.route.snapshot?.queryParamMap.get('lecturePlayback') === 'true') &&
            this.openedQuiz() !== exercise.id &&
            !hasChild
        );
    });

    readonly showEditorPanel = computed(() => {
        if (this.awaitingQuizStart()) return false;
        if (this.learningPathMode()) return false;
        const type = this.exercise().type;
        if (type === ExerciseType.QUIZ) return true;
        if (!this.studentParticipation()) return false;
        if (type === ExerciseType.PROGRAMMING) {
            return (this.exercise() as ProgrammingExercise).allowOnlineEditor ?? false;
        }
        return true;
    });

    readonly editorLabelKey = computed(() => {
        switch (this.exercise().type) {
            case ExerciseType.PROGRAMMING:
                return 'artemisApp.courseOverview.exerciseDetails.codeEditor';
            case ExerciseType.TEXT:
                return 'artemisApp.courseOverview.exerciseDetails.textEditor';
            case ExerciseType.MODELING:
                return 'artemisApp.courseOverview.exerciseDetails.modelingEditor';
            case ExerciseType.FILE_UPLOAD:
                return 'artemisApp.courseOverview.exerciseDetails.fileUploadEditor';
            case ExerciseType.QUIZ:
                return 'artemisApp.courseOverview.exerciseDetails.quizEditor';
            default:
                return 'artemisApp.courseOverview.exerciseDetails.codeEditor';
        }
    });

    readonly usesRouterOutlet = computed(() => {
        const type = this.exercise().type;
        return type === ExerciseType.TEXT || type === ExerciseType.MODELING || type === ExerciseType.FILE_UPLOAD || type === ExerciseType.QUIZ || this.showCodeEditor();
    });

    private readonly detailsOfferAssessmentResponses = computed(() => {
        const type = this.exercise().type;
        if (type === ExerciseType.MODELING) {
            return this.participationMode() === 'graded';
        }
        return type === ExerciseType.PROGRAMMING || type === ExerciseType.TEXT || type === ExerciseType.FILE_UPLOAD;
    });

    readonly showComplaintView = computed(() => {
        const result = this.resultToComplainAbout();
        return (
            this.detailsOfferAssessmentResponses() &&
            !!this.gradedStudentParticipation() &&
            !!result &&
            (result.assessmentType === AssessmentType.MANUAL || result.assessmentType === AssessmentType.SEMI_AUTOMATIC || this.allowComplaintsForAutomaticAssessments())
        );
    });

    /** Only fall back to the latest assessment when the editor has no result of its own. */
    private readonly submissionResult = computed(() => this._submissionComponent()?.displayedResult?.());

    readonly assessmentToRate = computed(() => {
        // A programming result can be automatic even if an earlier submission was assessed by a tutor.
        const result = this.exercise().type === ExerciseType.PROGRAMMING ? this.latestRatedResult() : (this.submissionResult() ?? this.latestTutorAssessment());
        if (!result?.completionDate) {
            return undefined;
        }
        return result.assessmentType === AssessmentType.MANUAL || result.assessmentType === AssessmentType.SEMI_AUTOMATIC ? result : undefined;
    });

    /** An unrated assessment needs the exercise’s explicit opt-in for complaints. */
    readonly resultToComplainAbout = computed(() => {
        if (!this.submissionResult()) {
            return this.resultWithComplaint() ?? this.latestRatedResult();
        }
        const assessment = this.assessmentToRate();
        return assessment?.rated || this.exercise().allowComplaintsForAutomaticAssessments ? assessment : undefined;
    });

    readonly showRating = computed(() => this.detailsOfferAssessmentResponses() && !!this.gradedStudentParticipation() && !!this.assessmentToRate());

    constructor() {
        // Keep _quizBatchStarted / _quizEnded in sync with the exercise input.
        // Effects (unlike computed signals) do not throw NG0950 when reading required inputs,
        // so this is safe even during the initial evaluation before inputs are fully bound.
        effect(() => {
            const exercise = this.exercise();
            const isQuiz = exercise.type === ExerciseType.QUIZ;
            this._quizBatchStarted.set(isQuiz ? ((exercise as QuizExercise).quizBatches?.some((b) => b.started) ?? false) : false);
            this._quizEnded.set(isQuiz ? ((exercise as QuizExercise).quizEnded ?? false) : false);
        });
        effect(() => {
            const exercise = this.exercise();
            const mode = ExerciseSplitPanelComponent.getChatMode(exercise.type!);
            if (this.showIris() && exercise.id && mode) {
                const exerciseId = exercise.id;
                // Use untracked to avoid re-running this effect when chatService state changes
                untracked(() => this.chatService.openChat(mode, exerciseId));
            }
        });
        effect(() => {
            // Depend ONLY on the stable target identity, so object-reference churn (e.g. an incoming result that
            // replaces the participation object but keeps its id) does not re-run this navigation. The imperative
            // navigation runs untracked so it cannot add the exercise/participation objects as dependencies — that
            // combination prevents the navigate-thrash loop that re-created the code-editor subtree (see PR #12976).
            if (this.learningPathMode() || !this.navigationTargetKey()) return;
            untracked(() => {
                const participation = this.studentParticipation();
                const exercise = this.exercise();
                const mode = this.participationMode();
                if (!exercise.id) return;

                const type = exercise.type;
                if (type === ExerciseType.QUIZ) {
                    const currentSegment = this.route.firstChild?.snapshot.url[0]?.path;
                    // The bare exercise URL is only an entry point. Keeping it in history makes Back reopen it and
                    // immediately redirect to the quiz again. A switch from an active mode remains a user navigation.
                    const replaceUrl = currentSegment === undefined;
                    if (mode === 'practice') {
                        // Already on a practice route — either viewing a result or a fresh attempt is in progress.
                        // Do not re-navigate, so an in-progress attempt is never disrupted.
                        if (currentSegment === 'practice') {
                            return;
                        }
                        // Entering practice from another mode: show the latest practice result if a practice attempt exists,
                        // otherwise start the first attempt. Gate on testRun so we never navigate with a graded participation id.
                        const practiceParticipationId = participation?.testRun ? participation.id : undefined;
                        if (practiceParticipationId) {
                            void this.router.navigate(['quiz-exercises', exercise.id, 'practice', practiceParticipationId], { relativeTo: this.route.parent, replaceUrl });
                        } else {
                            void this.router.navigate(['quiz-exercises', exercise.id, 'practice'], { relativeTo: this.route.parent, replaceUrl });
                        }
                    } else if (currentSegment !== 'live') {
                        void this.router.navigate(['quiz-exercises', exercise.id, 'live'], { relativeTo: this.route.parent, replaceUrl });
                    }
                    return;
                }
                if (!participation?.id) return;
                const currentParticipationId = this.route.firstChild?.snapshot.paramMap.get('participationId');
                if (currentParticipationId === String(participation.id)) return;
                const segments = participationChildRouteSegments(exercise, participation);
                if (segments) {
                    void this.router.navigate(segments, { relativeTo: this.route.parent });
                }
            });
        });
    }

    readonly canSubmit = computed(() => {
        if (this.learningPathMode()) return false;
        const studentParticipation = this.studentParticipation();
        const quizBatchStarted = this._quizBatchStarted();
        const quizHasStarted = this._quizHasStarted();

        // Practice mode on an ended quiz: submittable even before a participation exists.
        // Checked before the guard below, which would short-circuit to false without one.
        if (this.participationMode() === 'practice' && this._quizEnded()) {
            return !this.awaitingQuizStart();
        }

        // Guard: prevents accessing exercise() before inputs are bound (NG0950).
        // During early init all three are falsy; the effect will update _quizBatchStarted
        // once exercise is set, causing this computed to re-evaluate.
        if (!studentParticipation && !quizBatchStarted && !quizHasStarted) {
            return false;
        }

        const type = this.exercise().type;
        if (type === ExerciseType.QUIZ) {
            // Quiz manages participation internally; check if a batch is started or the student triggered start
            return !this.awaitingQuizStart() && (quizBatchStarted || quizHasStarted);
        }
        if (!studentParticipation) return false;
        const canSubmitExercise = this._submissionComponent()?.canSubmitExercise;
        if (canSubmitExercise && !canSubmitExercise()) {
            return false;
        }
        if (type === ExerciseType.PROGRAMMING) {
            return (this.exercise() as ProgrammingExercise).allowOnlineEditor ?? false;
        }
        return type === ExerciseType.TEXT || type === ExerciseType.MODELING || type === ExerciseType.FILE_UPLOAD;
    });

    submitExercise(): void {
        const outlet = this.childrenOutletContexts.getContext('primary')?.outlet;
        // `outlet.component` throws when the outlet is not activated, so the guard order matters.
        if (!outlet?.isActivated) {
            return;
        }
        const component = outlet.component;
        if (isExerciseSubmission(component)) {
            // The participation component owns saving state and reports submission errors.
            void component.submitExercise();
        }
    }

    restartPractice(): boolean {
        const quizComponent = this._quizComponent();
        if (!quizComponent || quizComponent.mode() !== 'practice') {
            return false;
        }
        const params = this.route.firstChild?.snapshot.paramMap;
        if (params?.get('participationId') || params?.get('submissionId')) {
            // The URL still names the attempt that was opened, so restart on the bare route, which re-creates the
            // quiz component — it starts the fresh attempt itself, free of the previous result.
            void this.router.navigate(['quiz-exercises', this.exercise().id, 'practice'], { relativeTo: this.route.parent });
            return true;
        }
        quizComponent.restartPractice();
        return true;
    }

    onOutletActivate(component: unknown): void {
        if (isExerciseSubmission(component)) {
            this._submissionComponent.set(component);
        }
        if (component instanceof QuizParticipationBase) {
            this._quizComponent.set(component);
            this.quizStartedSubscription = component.quizStartedEvent.subscribe(() => {
                this._quizHasStarted.set(true);
            });
            this.quizSubmittedSubscription = component.quizSubmittedEvent.subscribe((submission: QuizSubmission) => {
                this.quizSubmitted.emit(submission);
            });
            this.liveQuizStatusSubscription = component.liveQuizStatusChange.subscribe((status: LiveQuizParticipationStatus | undefined) => {
                this.liveQuizStatusChange.emit(status);
            });
            this.quizPracticeParticipationSubscription = component.practiceParticipationChanged.subscribe((participation: StudentParticipation) => {
                this.quizPracticeParticipationChanged.emit(participation);
            });
            this.liveQuizResultSubscription = component.liveQuizResultParticipation.subscribe((participation: StudentParticipation) => {
                this.liveQuizResultParticipation.emit(participation);
            });
        }
    }

    onOutletDeactivate(): void {
        this._submissionComponent.set(undefined);
        this._quizComponent.set(undefined);
        this.quizStartedSubscription?.unsubscribe();
        this.quizStartedSubscription = undefined;
        this.quizSubmittedSubscription?.unsubscribe();
        this.quizSubmittedSubscription = undefined;
        this.liveQuizStatusSubscription?.unsubscribe();
        this.liveQuizStatusSubscription = undefined;
        this.quizPracticeParticipationSubscription?.unsubscribe();
        this.quizPracticeParticipationSubscription = undefined;
        this.liveQuizResultSubscription?.unsubscribe();
        this.liveQuizResultSubscription = undefined;
        this._quizHasStarted.set(false);
    }
}
