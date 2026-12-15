import { Component, OnDestroy, OnInit, computed, effect, inject, input, linkedSignal, signal, untracked } from '@angular/core';
import { Subscription, filter, firstValueFrom, skip } from 'rxjs';
import { TumAetUiButtonComponent, TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';
import { faPenSquare } from '@fortawesome/free-solid-svg-icons/faPenSquare';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MODULE_FEATURE_ATHENA } from 'app/app.constants';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { TranslateService } from '@ngx-translate/core';

import { isExamExercise } from 'app/foundation/util/utils';
import { ExerciseDetailsType, ExerciseService } from 'app/exercise/services/exercise.service';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { ParticipationService } from 'app/exercise/participation/participation.service';
import { AccountService } from 'app/core/auth/account.service';
import { UserService } from 'app/account/user/shared/user.service';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { CourseExerciseService } from 'app/exercise/course-exercises/course-exercise.service';
import { Submission, getAllResultsOfAllSubmissions } from 'app/exercise/shared/entities/submission/submission.model';
import { LLMSelectionModalService } from 'app/logos/llm-selection-popup.service';
import { LLMSelectionDecision, LLM_MODAL_DISMISSED, isAcceptedLLMSelection } from 'app/account/user/shared/dto/updateLLMSelectionDecision.dto';
import { isAthenaAIResult } from 'app/exercise/result/result.utils';
import dayjs from 'dayjs/esm';
import { deepClone } from 'app/foundation/util/deep-clone.util';

/** The error key with which the server refuses a feedback request because the course does not offer them. */
const FEEDBACK_REQUESTS_NOT_ENABLED_ERROR_KEY = 'feedbackRequest.notEnabled';

// Mirrors the server-side default for `artemis.athena.allowed-feedback-requests`
export const DEFAULT_ATHENA_FEEDBACK_REQUEST_LIMIT = 10;

export function countSuccessfulAthenaFeedbackRequests(participation?: StudentParticipation): number {
    return (
        getAllResultsOfAllSubmissions(participation?.submissions)?.filter((result) => result.assessmentType === AssessmentType.AUTOMATIC_ATHENA && result.successful === true)
            .length ?? 0
    );
}

function isPendingAthenaFeedbackResult(result: Result | undefined): boolean {
    return !!result && isAthenaAIResult(result) && result.successful === undefined && (!result.completionDate || dayjs().isSameOrBefore(result.completionDate));
}

@Component({
    selector: 'jhi-request-feedback-button',
    imports: [TumAetUiButtonComponent, TumAetUiButtonDirective, FontAwesomeModule, ArtemisTranslatePipe, TranslateDirective],
    templateUrl: './request-feedback-button.component.html',
})
export class RequestFeedbackButtonComponent implements OnInit, OnDestroy {
    private readonly profileService = inject(ProfileService);
    private readonly alertService = inject(AlertService);
    private readonly courseExerciseService = inject(CourseExerciseService);
    private readonly translateService = inject(TranslateService);
    private readonly exerciseService = inject(ExerciseService);
    private readonly participationService = inject(ParticipationService);
    private readonly accountService = inject(AccountService);
    private readonly userService = inject(UserService);
    private readonly participationWebsocketService = inject(ParticipationWebsocketService);
    private readonly llmModalService = inject(LLMSelectionModalService);

    protected readonly faPenSquare = faPenSquare;

    readonly athenaEnabled = signal(false);
    /**
     * Whether the course offers AI feedback requests. The course is only loaded with the page, so a later change is noticed when the
     * server refuses a request because of it.
     */
    readonly requestFeedbackEnabled = linkedSignal(() => !!this.exercise().id && (this.exercise().course?.athenaFormativeFeedbackEnabled ?? false));
    readonly isExamExercise = signal<boolean>(undefined!);
    participation?: StudentParticipation;
    readonly hasUserAcceptedLLMUsage = signal(false);
    /** A deliberate No AI choice, as opposed to no choice yet: the prompt then offers to change the selection instead of making one. */
    readonly hasChosenNoAi = computed(() => this.accountService.userIdentity()?.selectedLLMUsage === LLMSelectionDecision.NO_AI);
    readonly aiExperienceActionKey = computed(() => (this.hasChosenNoAi() ? 'artemisApp.exerciseActions.changeAiExperience' : 'artemisApp.exerciseActions.chooseAiExperience'));
    currentFeedbackRequestCount = signal(0);
    readonly feedbackRequestLimit = DEFAULT_ATHENA_FEEDBACK_REQUEST_LIMIT;
    readonly isFeedbackLimitReached = computed(() => this.currentFeedbackRequestCount() >= this.feedbackRequestLimit);
    private readonly isFeedbackRequestPending = signal(false);
    readonly isFeedbackRequestBlocked = computed(() => !this.isSubmitted() || this.isFeedbackGenerationInProgress() || this.isFeedbackLimitReached());
    /**
     * Choosing an AI Experience needs no submission, so this prompt is never disabled; the feedback request that may
     * follow the choice re-checks the submission, a pending request and the limit itself.
     */
    readonly showOptInPrompt = computed(() => this.showAiExperiencePrompt() && !this.hasUserAcceptedLLMUsage());
    readonly buttonIdPrefix = computed(() => (this.showOptInPrompt() ? 'enable-ai-feedback-' : 'request-feedback-'));
    readonly buttonLabelKey = computed(() => (this.showOptInPrompt() ? this.aiExperienceActionKey() : 'artemisApp.exerciseActions.requestAutomaticFeedback'));

    isSubmitted = input<boolean>();
    pendingChanges = input<boolean>(false);
    hasAthenaResultForLatestSubmission = input<boolean>(false);
    readonly isFeedbackGenerationInProgress = this.isFeedbackRequestPending.asReadonly();
    smallButtons = input<boolean>(false);
    exercise = input.required<Exercise>();
    readonly participationId = input<number>();
    /**
     * Whether a user without an AI-enabled AI Experience gets the dedicated prompt (a Choose/Change AI Experience button).
     * Off by default, so every user sees the plain "Request AI feedback" button, whose click still opens the AI Experience
     * selection first if needed; the exercise header and its post-submission popover opt in.
     */
    readonly showAiExperiencePrompt = input<boolean>(false);
    /** Renders the action as a `tumaet-ui-button` instead of a native button with the `tumAetUiButton` directive. */
    readonly asTumAetUiButton = input<boolean>(false);
    /** Keeps the button's text label visible on narrow viewports instead of collapsing to icon-only. */
    readonly alwaysShowLabel = input<boolean>(false);

    private athenaResultUpdateListener?: Subscription;
    private acceptSubscription?: Subscription;
    private exerciseDetailsSubscription?: Subscription;
    private feedbackRequestTimeout?: ReturnType<typeof setTimeout>;
    private hasLoadedParticipationContext = false;
    private loadedExerciseId?: number;
    private loadedParticipationId?: number;

    constructor() {
        effect(() => {
            const exerciseId = this.exercise().id;
            const participationId = this.participationId();
            untracked(() => {
                if (
                    this.hasLoadedParticipationContext &&
                    (exerciseId !== this.loadedExerciseId || participationId !== this.loadedParticipationId) &&
                    exerciseId &&
                    !isExamExercise(this.exercise())
                ) {
                    this.updateParticipation();
                }
            });
        });
    }

    ngOnInit() {
        this.athenaEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATHENA));
        this.isExamExercise.set(isExamExercise(this.exercise()));
        if (this.isExamExercise() || !this.exercise().id) {
            return;
        }
        this.updateParticipation();
        this.setUserAcceptedLLMUsage();
    }
    ngOnDestroy(): void {
        this.athenaResultUpdateListener?.unsubscribe();
        this.acceptSubscription?.unsubscribe();
        this.exerciseDetailsSubscription?.unsubscribe();
        clearTimeout(this.feedbackRequestTimeout);
    }

    private updateParticipation() {
        const exerciseId = this.exercise().id;
        if (exerciseId) {
            const participationId = this.participationId();
            this.loadedExerciseId = exerciseId;
            this.loadedParticipationId = participationId;
            this.hasLoadedParticipationContext = true;
            this.exerciseDetailsSubscription?.unsubscribe();
            this.athenaResultUpdateListener?.unsubscribe();
            this.athenaResultUpdateListener = undefined;
            this.participation = undefined;
            this.currentFeedbackRequestCount.set(0);
            this.syncFeedbackRequestPendingState(undefined);

            this.exerciseDetailsSubscription = this.exerciseService.getExerciseDetails(exerciseId).subscribe({
                next: (exerciseResponse: HttpResponse<ExerciseDetailsType>) => {
                    const participations = exerciseResponse.body!.exercise.studentParticipations ?? [];
                    this.participation = this.selectParticipation(participations, participationId);
                    if (this.participation) {
                        this.currentFeedbackRequestCount.set(countSuccessfulAthenaFeedbackRequests(this.participation));
                        const pendingAthenaResult = getAllResultsOfAllSubmissions(this.participation.submissions).find(isPendingAthenaFeedbackResult);
                        this.syncFeedbackRequestPendingState(pendingAthenaResult);
                        this.subscribeToResultUpdates();
                    }
                },
                error: (error: HttpErrorResponse) => {
                    this.alertService.error(`artemisApp.${error.error.entityName}.errors.${error.error.errorKey}`);
                },
            });
        }
    }

    private selectParticipation(participations: StudentParticipation[], participationId: number | undefined): StudentParticipation | undefined {
        if (participationId !== undefined) {
            return participations.find((participation) => participation.id === participationId);
        }
        const practiceParticipation = this.participationService.getSpecificStudentParticipation(participations, true);
        const gradedParticipation = this.participationService.getSpecificStudentParticipation(participations, false);
        return practiceParticipation ?? gradedParticipation;
    }

    setUserAcceptedLLMUsage(): void {
        const selection = this.accountService.userIdentity()?.selectedLLMUsage;
        this.hasUserAcceptedLLMUsage.set(isAcceptedLLMSelection(selection));
    }

    async showLLMSelectionModal(): Promise<void> {
        // The router can reuse this component for another exercise while the modal is open; pin the exercise and
        // participation the student opened it for, so accepting cannot request feedback for a different one.
        const exerciseIdAtPrompt = this.exercise().id;
        const participationIdAtPrompt = this.participationId();
        const choice = await this.llmModalService.open(this.accountService.userIdentity()?.selectedLLMUsage);

        switch (choice) {
            case LLMSelectionDecision.CLOUD_AI:
                this.acceptLLMUsage(LLMSelectionDecision.CLOUD_AI, exerciseIdAtPrompt, participationIdAtPrompt);
                break;
            case LLMSelectionDecision.LOCAL_AI:
                this.acceptLLMUsage(LLMSelectionDecision.LOCAL_AI, exerciseIdAtPrompt, participationIdAtPrompt);
                break;
            case LLMSelectionDecision.NO_AI:
                // Store that the user actively declined AI usage
                this.acceptLLMUsage(LLMSelectionDecision.NO_AI, exerciseIdAtPrompt, participationIdAtPrompt);
                break;
            case LLM_MODAL_DISMISSED:
                break;
        }
    }

    acceptLLMUsage(decision: LLMSelectionDecision, exerciseIdAtPrompt = this.exercise().id, participationIdAtPrompt = this.participationId()) {
        this.acceptSubscription?.unsubscribe();

        this.acceptSubscription = this.userService.updateLLMSelectionDecision(decision).subscribe(() => {
            const hasAccepted = isAcceptedLLMSelection(decision);

            this.hasUserAcceptedLLMUsage.set(hasAccepted);
            this.accountService.setUserLLMSelectionDecision(decision);

            // requestFeedback() re-fetches the participation: the click that opened the modal also closes the
            // surrounding popover, destroying this component and possibly canceling its initial participation load.
            // The choice itself is saved regardless, but feedback is only requested for the exercise the modal was opened for.
            const isSameExercise = this.exercise().id === exerciseIdAtPrompt && this.participationId() === participationIdAtPrompt;
            if (hasAccepted && isSameExercise && this.isSubmitted()) {
                this.requestFeedback();
            }
        });
    }

    async requestAIFeedback(): Promise<void> {
        if (this.isFeedbackLimitReached() && !this.showOptInPrompt()) {
            return;
        }
        // Another tab may have changed the AI Experience choice since this tab cached it (or since this component was
        // created); re-check right before an actual request goes out, so a No AI choice made elsewhere is still honored.
        // The router can reuse this component for another exercise while the refresh is pending; pin the clicked
        // exercise and participation so the continuation cannot send a request for one the student never clicked.
        const exerciseIdAtClick = this.exercise().id;
        const participationIdAtClick = this.participationId();
        try {
            await firstValueFrom(this.accountService.refreshSelectedLLMUsage());
        } catch {
            // Falling back to the cached choice could send a request although No AI was chosen in another tab.
            this.alertService.error('artemisApp.exercise.aiExperienceRefreshFailed');
            return;
        }
        if (this.exercise().id !== exerciseIdAtClick || this.participationId() !== participationIdAtClick) {
            return;
        }
        this.setUserAcceptedLLMUsage();
        if (!this.hasUserAcceptedLLMUsage()) {
            await this.showLLMSelectionModal();
            return;
        }
        this.requestFeedback();
    }

    private subscribeToResultUpdates() {
        if (!this.participation?.id) {
            return;
        }

        // Subscribe to result updates for this participation
        this.athenaResultUpdateListener?.unsubscribe();
        this.athenaResultUpdateListener = this.participationWebsocketService
            .subscribeForLatestResultOfParticipation(this.participation.id, true)
            .pipe(
                skip(1), // Skip initial value
                filter((result): result is Result => !!result),
                filter((result) => result.assessmentType === AssessmentType.AUTOMATIC_ATHENA),
            )
            .subscribe(this.handleAthenaAssessment.bind(this));
    }

    private handleAthenaAssessment(result: Result) {
        if (result.completionDate && result.successful) {
            this.currentFeedbackRequestCount.update((count) => count + 1);
        }
        this.syncFeedbackRequestPendingState(result);
    }

    private syncFeedbackRequestPendingState(result: Result | undefined): void {
        clearTimeout(this.feedbackRequestTimeout);
        const isPending = isPendingAthenaFeedbackResult(result);
        this.isFeedbackRequestPending.set(isPending);
        if (isPending && result?.completionDate) {
            const timeout = Math.max(0, dayjs(result.completionDate).diff(dayjs(), 'milliseconds'));
            this.feedbackRequestTimeout = setTimeout(() => this.isFeedbackRequestPending.set(false), timeout);
        }
    }

    requestFeedback() {
        // The router can reuse this component for another exercise while the details are refetched; pin the
        // exercise and participation, and drop the request if the inputs changed, so the request never mixes
        // one exercise's ID with another's participation.
        const exerciseId = this.exercise().id!;
        const participationId = this.participationId();
        this.exerciseService.getExerciseDetails(exerciseId).subscribe({
            next: (exerciseResponse: HttpResponse<ExerciseDetailsType>) => {
                if (this.exercise().id !== exerciseId || this.participationId() !== participationId) {
                    return;
                }
                const participations = exerciseResponse.body!.exercise.studentParticipations ?? [];
                const participation = this.selectParticipation(participations, participationId);
                if (this.isFeedbackRequestBlockedForParticipation(participation) || !this.assureConditionsSatisfied(participation)) {
                    return;
                }
                this.processFeedbackRequest(exerciseId, participation);
            },
            error: (error: HttpErrorResponse) => {
                this.alertService.error(`artemisApp.${error.error.entityName}.errors.${error.error.errorKey}`);
            },
        });
    }

    // Same pending-request/request-limit checks as isFeedbackRequestBlocked(), but derived from the given
    // participation directly rather than from this component's own (possibly stale, see acceptLLMUsage()) signals.
    private isFeedbackRequestBlockedForParticipation(participation?: StudentParticipation): boolean {
        const hasPendingAthenaResult = getAllResultsOfAllSubmissions(participation?.submissions).some(isPendingAthenaFeedbackResult);
        return hasPendingAthenaResult || countSuccessfulAthenaFeedbackRequests(participation) >= this.feedbackRequestLimit;
    }

    private processFeedbackRequest(exerciseId: number, participation: StudentParticipation | undefined) {
        const exercise = this.exercise();
        this.courseExerciseService.requestFeedback(exerciseId, participation!.id!).subscribe({
            next: (updatedParticipation) => {
                if (exercise.type === ExerciseType.TEXT || exercise.type === ExerciseType.MODELING) {
                    const merged = this.mergeFeedbackRequestParticipation(updatedParticipation, exercise);
                    if (this.exercise().id === exerciseId && (this.participationId() === undefined || this.participationId() === merged.id)) {
                        this.participation = merged;
                        this.currentFeedbackRequestCount.set(countSuccessfulAthenaFeedbackRequests(merged));
                        this.syncFeedbackRequestPendingState(getAllResultsOfAllSubmissions(merged.submissions).find(isPendingAthenaFeedbackResult));
                    }
                    // HTTP carries the durable reservation even when its initial websocket notification was lost.
                    this.participationWebsocketService.addParticipation(merged, exercise);
                } else if (this.participationId() === undefined || this.participationId() === participation?.id) {
                    this.isFeedbackRequestPending.set(true);
                }
                this.alertService.success('artemisApp.exercise.feedbackRequestSent');
            },
            error: (error: HttpErrorResponse) => {
                const isSameExercise = this.exercise().id === exerciseId && (this.participationId() === undefined || this.participationId() === participation?.id);
                if (isSameExercise && error.error?.errorKey === FEEDBACK_REQUESTS_NOT_ENABLED_ERROR_KEY) {
                    // The course turned feedback requests off after the page loaded; a late refusal must not hide another exercise's button.
                    this.requestFeedbackEnabled.set(false);
                }
                // Most rejections already show the server's alert; only those that skip it need one here.
                if (!this.alertService.showsHttpErrorAlert(error)) {
                    this.alertService.error(`artemisApp.exercise.${error.error?.errorKey}`);
                }
            },
        });
    }

    private mergeFeedbackRequestParticipation(received: StudentParticipation, exercise: Exercise): StudentParticipation {
        const cached = this.participationWebsocketService.getParticipationsForExercise(exercise.id!)?.find((participation) => participation.id === received.id);
        const current = this.participation;
        const merged = deepClone(cached ?? (current && current.id === received.id ? current : received));
        merged.submissions ??= [];
        for (const incomingSubmission of received.submissions ?? []) {
            let submission: Submission | undefined = merged.submissions.find((existing) => existing.id === incomingSubmission.id);
            if (!submission) {
                submission = deepClone(incomingSubmission);
                merged.submissions.push(submission);
                continue;
            }
            // Merge result state only; an older response must not replace work saved after the request began.
            submission.results ??= [];
            for (const incomingResult of incomingSubmission.results ?? []) {
                const index = submission.results.findIndex((existing) => incomingResult.id !== undefined && existing.id === incomingResult.id);
                if (index !== -1 && submission.results[index].successful !== undefined) {
                    // A completion notification can precede the HTTP response for its pending reservation.
                    continue;
                }
                if (index === -1) {
                    submission.results.push(deepClone(incomingResult));
                } else {
                    submission.results[index] = deepClone(incomingResult);
                }
            }
        }
        for (const submission of merged.submissions) {
            submission.participation = merged;
            submission.results?.forEach((result) => (result.submission = submission));
        }
        return merged;
    }

    /**
     * Checks if the conditions for requesting automatic non-graded feedback are satisfied.
     * The student can request automatic non-graded feedback under the following conditions:
     * 1. They have a participation with a submission.
     * 2. There is no already pending feedback request.
     * @returns {boolean} `true` if all conditions are satisfied, otherwise `false`.
     */
    assureConditionsSatisfied(participation = this.participation): boolean {
        if (!participation?.id) {
            return false;
        }
        if (this.exercise().type === ExerciseType.PROGRAMMING) {
            // Athena feedback requests for programming exercises require manual assessment to be enabled
            return this.exercise().assessmentType === AssessmentType.SEMI_AUTOMATIC;
        }
        return this.assureTextModelingConditions();
    }

    /**
     * Special conditions for text exercises.
     * Not more than 1 request per submission.
     * No request with pending changes (these would be overwritten after participation update)
     */
    assureTextModelingConditions(): boolean {
        if (this.hasAthenaResultForLatestSubmission()) {
            const submitFirstWarning = this.translateService.instant('artemisApp.exercise.submissionAlreadyHasAthenaResult');
            this.alertService.warning(submitFirstWarning);
            return false;
        }
        if (this.pendingChanges()) {
            const pendingChangesMessage = this.translateService.instant('artemisApp.exercise.feedbackRequestPendingChanges');
            this.alertService.warning(pendingChangesMessage);
            return false;
        }
        return true;
    }
}
