import { OnDestroy, Service, inject } from '@angular/core';
import { HttpClient, HttpParams, HttpResponse } from '@angular/common/http';
import { BehaviorSubject, EMPTY, Observable, Subject, Subscription, from, merge, of, timer } from 'rxjs';
import { catchError, distinctUntilChanged, filter, map, reduce, switchMap, tap } from 'rxjs/operators';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { createRequestOption } from 'app/foundation/util/request.util';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import { SelectedBuildRun, SelectedBuildRunStatus } from 'app/programming/shared/services/programming-build-run.service';
import { getAllResultsOfAllSubmissions, getLatestSubmissionResult, setLatestSubmissionResult } from 'app/exercise/shared/entities/submission/submission.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { findLatestResult } from 'app/foundation/util/utils';
import { ProgrammingExerciseParticipationService } from 'app/programming/manage/services/programming-exercise-participation.service';
import { ParticipationService } from 'app/exercise/participation/participation.service';
import { SubmissionProcessingDTO } from 'app/programming/shared/entities/submission-processing-dto';
import dayjs from 'dayjs/esm';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { PROFILE_LOCALCI } from 'app/app.constants';
import { deepClone } from 'app/foundation/util/deep-clone.util';
import { AccountService } from 'app/core/auth/account.service';
import { SubmissionType } from 'app/exercise/shared/entities/submission/submission-type.model';

export enum ProgrammingSubmissionState {
    // The last submission of participation has a result.
    HAS_NO_PENDING_SUBMISSION = 'HAS_NO_PENDING_SUBMISSION',
    // The submission was created on the server, we assume that the build is running within an expected time frame.
    IS_BUILDING_PENDING_SUBMISSION = 'IS_BUILDING_PENDING_SUBMISSION',
    // A failed submission is a pending submission that has not received a result within an expected time frame.
    HAS_FAILED_SUBMISSION = 'HAS_FAILED_SUBMISSION',
    // The submission is queued and will be built soon.
    IS_QUEUED = 'IS_QUEUED',
}

export type ProgrammingSubmissionStateObj = {
    participationId: number;
    submissionState: ProgrammingSubmissionState;
    submission?: ProgrammingSubmission;
    buildTimingInfo?: BuildTimingInfo;
};

export type BuildTimingInfo = {
    estimatedCompletionDate?: dayjs.Dayjs;
    buildStartDate?: dayjs.Dayjs;
};

export type ExerciseSubmissionState = { [participationId: number]: ProgrammingSubmissionStateObj };

/**
 * The latest pending submission of a single participation, as returned by the exercise-wide latest-pending-submissions
 * endpoint. There is one entry per student participation; {@code submission} is undefined when the participation has no
 * pending submission. The submission only carries the minimal fields the client needs (id, commit hash, submission date).
 */
export type PendingProgrammingSubmission = { participationId: number; submission?: ProgrammingSubmission };

type ProgrammingSubmissionError = { error: string; participationId: number };

/**
 * Type guard for checking if the submission received through the websocket is an error object.
 * @param toBeDetermined either a ProgrammingSubmission or a ProgrammingSubmissionError.
 */
const checkIfSubmissionIsError = (toBeDetermined: ProgrammingSubmission | ProgrammingSubmissionError): toBeDetermined is ProgrammingSubmissionError => {
    return !!(toBeDetermined as ProgrammingSubmissionError).error;
};

export interface IProgrammingSubmissionService {
    getLatestPendingSubmissionByParticipationId: (participationId: number, exercise: Exercise, personal: boolean) => Observable<ProgrammingSubmissionStateObj>;
    getSubmissionStateOfExercise: (exercise: Exercise) => Observable<ExerciseSubmissionState>;
    getResultEtaInMs: () => Observable<number>;
    triggerBuild: (participationId: number) => Observable<object>;
    triggerInstructorBuildForAllParticipationsOfExercise: (exerciseId: number) => Observable<void>;
    triggerInstructorBuildForParticipationsOfExercise: (exerciseId: number, participationIds: number[]) => Observable<SelectedBuildRun>;
    getSelectedBuildRunStatus: (exerciseId: number, runId: string) => Observable<SelectedBuildRunStatus>;
    unsubscribeAllWebsocketTopics: (exercise: Exercise) => void;
    unsubscribeForLatestSubmissionOfParticipation: (participationId: number) => void;
}

@Service()
export class ProgrammingSubmissionService implements IProgrammingSubmissionService, OnDestroy {
    private websocketService = inject(WebsocketService);
    private http = inject(HttpClient);
    private participationWebsocketService = inject(ParticipationWebsocketService);
    private participationService = inject(ProgrammingExerciseParticipationService);
    private profileService = inject(ProfileService);
    private readonly accountService = inject(AccountService);

    public SUBMISSION_RESOURCE_URL = 'api/programming/programming-submissions/';
    public PROGRAMMING_EXERCISE_RESOURCE_URL = 'api/programming/programming-exercises/';
    // Default value: 2 minutes.
    private DEFAULT_EXPECTED_RESULT_ETA = 2 * 60 * 1000;
    // Default value: 60 seconds.
    private DEFAULT_EXPECTED_QUEUE_ESTIMATE = 60 * 1000;
    private SUBMISSION_TEMPLATE_TOPIC = '/topic/exercise/%exerciseId%/newSubmissions';

    private SUBMISSION_PROCESSING_TEMPLATE_TOPIC = '/topic/exercise/%exerciseId%/submissionProcessing';

    private resultSubscriptions: { [participationId: number]: Subscription } = {};
    // participationId -> topic
    private submissionTopicsSubscribed = new Map<number, string>();
    private submissionTopicSubscriptions = new Map<string, Subscription>();
    // participationId -> topic
    private submissionProcessingTopicsSubscribed = new Map<number, string>();
    private submissionProcessingTopicSubscriptions = new Map<string, Subscription>();

    // participationId -> exerciseId
    private participationIdToExerciseId = new Map<number, number>();

    // undefined describes the case when there is not a pending submission, undefined is used for the setup process and will not be emitted to subscribers.
    private submissionSubjects: { [participationId: number]: BehaviorSubject<ProgrammingSubmissionStateObj | undefined> } = {};
    // exerciseId -> ExerciseSubmissionState
    private exerciseBuildStateSubjects = new Map<number, BehaviorSubject<ExerciseSubmissionState | undefined>>();
    // participationId -> Subject
    private resultTimerSubjects = new Map<number, Subject<undefined>>();
    private resultTimerSubscriptions: { [participationId: number]: Subscription } = {};
    private resultEtaSubject = new BehaviorSubject<number>(this.DEFAULT_EXPECTED_RESULT_ETA);

    private queueEstimateTimerSubscriptions: { [participationId: number]: Subscription } = {};

    private exerciseBuildStateValue: { [exerciseId: number]: ExerciseSubmissionState } = {};
    private currentExpectedResultETA = this.DEFAULT_EXPECTED_RESULT_ETA;
    private currentExpectedQueueEstimate = this.DEFAULT_EXPECTED_QUEUE_ESTIMATE;

    private startedProcessingCache: Map<string, BuildTimingInfo> = new Map<string, BuildTimingInfo>();
    isLocalCIEnabled = true;

    private currentUserId?: number;
    private authenticationStateSubscription: Subscription;

    constructor() {
        this.isLocalCIEnabled = this.profileService.isProfileActive(PROFILE_LOCALCI);
        this.currentUserId = this.accountService.userIdentity()?.id;
        this.authenticationStateSubscription = this.accountService.getAuthenticationState().subscribe((user) => {
            if (this.currentUserId !== user?.id) {
                this.currentUserId = user?.id;
                this.resetState();
            }
        });
    }

    ngOnDestroy(): void {
        this.tearDownAllSubscriptions();
        this.authenticationStateSubscription?.unsubscribe();
    }

    /**
     * Tears down every websocket subscription and timer this service holds. Used both on
     * service destruction and on logout / user change to prevent the next user from inheriting
     * the previous user's live submission/build streams.
     */
    private tearDownAllSubscriptions(): void {
        Object.values(this.resultSubscriptions).forEach((sub) => sub.unsubscribe());
        Object.values(this.resultTimerSubscriptions).forEach((sub) => sub.unsubscribe());
        Object.values(this.queueEstimateTimerSubscriptions).forEach((sub) => sub.unsubscribe());
        this.submissionTopicSubscriptions.forEach((subscription) => subscription.unsubscribe());
        this.submissionProcessingTopicSubscriptions.forEach((subscription) => subscription.unsubscribe());
    }

    /**
     * Clears all cached submission state on logout / user change so the next user starts from
     * a clean slate. Existing per-participation subjects are completed so any lingering
     * subscribers unwind cleanly instead of being silently disconnected.
     */
    private resetState(): void {
        this.tearDownAllSubscriptions();
        this.resultSubscriptions = {};
        this.resultTimerSubscriptions = {};
        this.queueEstimateTimerSubscriptions = {};
        this.submissionTopicSubscriptions.clear();
        this.submissionProcessingTopicSubscriptions.clear();
        this.submissionTopicsSubscribed.clear();
        this.submissionProcessingTopicsSubscribed.clear();
        this.participationIdToExerciseId.clear();
        this.resultTimerSubjects.forEach((subject) => subject.complete());
        this.resultTimerSubjects.clear();
        Object.values(this.submissionSubjects).forEach((subject) => subject.complete());
        this.submissionSubjects = {};
        this.exerciseBuildStateSubjects.forEach((subject) => subject.complete());
        this.exerciseBuildStateSubjects.clear();
        this.exerciseBuildStateValue = {};
        this.startedProcessingCache.clear();
        this.currentExpectedResultETA = this.DEFAULT_EXPECTED_RESULT_ETA;
        this.currentExpectedQueueEstimate = this.DEFAULT_EXPECTED_QUEUE_ESTIMATE;
        this.resultEtaSubject.next(this.DEFAULT_EXPECTED_RESULT_ETA);
    }

    get exerciseBuildState() {
        return this.exerciseBuildStateValue;
    }

    set exerciseBuildState(exerciseBuildState: { [exerciseId: number]: ExerciseSubmissionState }) {
        this.exerciseBuildStateValue = exerciseBuildState;
        this.updateResultEta();
    }

    /**
     * Stores the submission state of one exercise, then refreshes the result ETA.
     *
     * Assigning the entry keeps the outer map's identity — nothing observes it by reference, and copying it would
     * duplicate every accumulated submission graph. The price is that this bypasses the {@link exerciseBuildState}
     * setter, which is what recomputes the ETA, so it has to be recomputed here. Every direct write to the map goes
     * through this method so the two cannot drift apart again.
     */
    private storeExerciseSubmissionState(exerciseId: number, exerciseSubmissionState: ExerciseSubmissionState): void {
        this.exerciseBuildStateValue[exerciseId] = exerciseSubmissionState;
        this.updateResultEta();
    }

    /**
     * Based on the number of building submissions, calculate the result eta.
     *
     */
    private updateResultEta() {
        const buildingSubmissionCount = Object.values(this.exerciseBuildStateValue).reduce((acc, exerciseSubmissionState) => {
            const buildingSubmissionsOfExercise = exerciseSubmissionState
                ? Object.values(exerciseSubmissionState).filter(({ submissionState }) => submissionState === ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION).length
                : 0;
            return acc + buildingSubmissionsOfExercise;
        }, 0);

        // For every 100 submissions, we increase the expected time by 1 minute.
        this.currentExpectedResultETA = this.DEFAULT_EXPECTED_RESULT_ETA + Math.floor(buildingSubmissionCount / 100) * 1000 * 60;
        this.resultEtaSubject?.next(this.currentExpectedResultETA);
    }

    /**
     * Fetch the latest pending submission for a participation, which means:
     * - Submission is the newest one (by submissionDate)
     * - Submission does not have a result (yet)
     * - Running submissions remain pending even when they exceed the fallback result wait
     *
     * This method is private on purpose as subscribers should not try to load initial data!
     * A separate initial fetch is not necessary as this service takes care of it and provides a BehaviorSubject.
     *
     * @param participationId
     */
    private fetchLatestPendingSubmissionByParticipationId(participationId: number): Observable<ProgrammingSubmission | undefined> {
        return this.http.get<ProgrammingSubmission>('api/programming/programming-exercise-participations/' + participationId + '/latest-pending-submission');
    }

    /**
     * Fetch the latest pending submission for all participations of a given exercise.
     * Returns an empty map if the api request fails.
     *
     * The server returns one entry per student participation ({@link PendingProgrammingSubmission}); the entry's
     * submission is undefined when the participation currently has no pending submission. We keep an entry (with an
     * undefined submission) for every participation so the downstream setup still primes the per-participation
     * build-state cache and websocket subscriptions.
     *
     * This method is private on purpose as subscribers should not try to load initial data!
     * A separate initial fetch is not necessary as this service takes care of it and provides a BehaviorSubject.
     *
     * @param exerciseId of programming exercise.
     */
    private fetchLatestPendingSubmissionsByExerciseId(exerciseId: number): Observable<{ [participationId: number]: ProgrammingSubmission | undefined }> {
        return this.http.get<PendingProgrammingSubmission[]>(`api/programming/programming-exercises/${exerciseId}/latest-pending-submissions`).pipe(
            map((entries) => {
                const submissionsByParticipationId: { [participationId: number]: ProgrammingSubmission | undefined } = {};
                for (const entry of entries) {
                    submissionsByParticipationId[entry.participationId] = entry.submission;
                }
                return submissionsByParticipationId;
            }),
            catchError(() => of({})),
        );
    }

    public fetchQueueReleaseDateEstimationByParticipationId(participationId: number): Observable<dayjs.Dayjs | undefined> {
        return this.http.get<dayjs.Dayjs>('api/localci/queued-jobs/queue-duration-estimation', { params: { participationId } }).pipe(catchError(() => of(undefined)));
    }

    /**
     * Start a timer after which the timer subject will notify the corresponding subject.
     * Side effect: Timer will also emit an alert when the time runs out as it means here that no result came for a submission.
     *
     * @param participationId
     * @param time
     */
    private startResultWaitingTimer(participationId: number, time = this.currentExpectedResultETA) {
        this.resetResultWaitingTimer(participationId);
        this.resultTimerSubscriptions[participationId] = timer(time)
            .pipe(
                tap(() => {
                    const resultTimerSubject = this.resultTimerSubjects.get(participationId);
                    if (resultTimerSubject) {
                        resultTimerSubject.next(undefined);
                    }
                }),
            )
            .subscribe();
    }

    private resetResultWaitingTimer(participationId: number) {
        if (this.resultTimerSubscriptions[participationId]) {
            this.resultTimerSubscriptions[participationId].unsubscribe();
        }
    }

    private startQueueEstimateTimer(participationId: number, exerciseId: number, submission: ProgrammingSubmission, time = this.currentExpectedQueueEstimate) {
        this.resetQueueEstimateTimer(participationId);
        this.queueEstimateTimerSubscriptions[participationId] = timer(time).subscribe(() => {
            const remainingTime = this.getExpectedRemainingTimeForBuild(submission);
            if (remainingTime > 0) {
                this.emitBuildingSubmission(participationId, exerciseId, submission);
                this.startResultWaitingTimer(participationId, remainingTime);
            } else {
                this.emitFailedSubmission(participationId, exerciseId);
            }
            this.resetQueueEstimateTimer(participationId);
        });
    }

    private resetQueueEstimateTimer(participationId: number) {
        this.queueEstimateTimerSubscriptions[participationId]?.unsubscribe();
    }

    /**
     * Set up a submission subscription for the latest pending submission if not yet existing.
     *
     * @param participationId that is connected to the submission.
     * @param exerciseId that is connected to the participation.
     * @param personal whether the current user is a participant in the participation.
     * @param mayWatchTopic whether the server would send the submissions on the topic to the user; if not, the topic is not opened.
     */
    private setupWebsocketSubscriptionForLatestPendingSubmission(participationId: number, exerciseId: number, personal: boolean, mayWatchTopic: boolean): void {
        if (!this.submissionTopicsSubscribed.get(participationId)) {
            let newSubmissionTopic: string;
            if (personal) {
                newSubmissionTopic = '/user/topic/newSubmissions';
            } else {
                newSubmissionTopic = this.SUBMISSION_TEMPLATE_TOPIC.replace('%exerciseId%', exerciseId.toString());
            }

            this.resultTimerSubjects.set(participationId, new Subject<undefined>());
            this.participationIdToExerciseId.set(participationId, exerciseId);

            // Only subscribe if not subscription to same topic exists (e.g. from different participation)
            if (mayWatchTopic && !this.submissionTopicSubscriptions.has(newSubmissionTopic)) {
                const subscription = this.websocketService
                    .subscribe<ProgrammingSubmission | ProgrammingSubmissionError>(newSubmissionTopic)
                    .pipe(
                        tap((submission: ProgrammingSubmission | ProgrammingSubmissionError) => {
                            if (checkIfSubmissionIsError(submission)) {
                                const programmingSubmissionError = submission;
                                // Resolve the exercise id through the mapping instead of the callback-captured exerciseId:
                                // the shared /user/topic/newSubmissions subscription can carry errors for other participations
                                // (different exercises), and the mapping is gone once a participation has been cleaned up.
                                const errorExerciseId = this.participationIdToExerciseId.get(programmingSubmissionError.participationId);
                                if (errorExerciseId === undefined) {
                                    return;
                                }
                                this.emitFailedSubmission(programmingSubmissionError.participationId, errorExerciseId);
                                return;
                            }
                            const programmingSubmission = submission;
                            const submissionParticipationId = programmingSubmission.participation!.id!;
                            if (!this.participationIdToExerciseId.has(submissionParticipationId)) {
                                return;
                            }
                            let buildTimingInfo: BuildTimingInfo | undefined = undefined;

                            if (this.isLocalCIEnabled) {
                                const isSubmissionQueued = this.handleQueuedProgrammingSubmissions(programmingSubmission, submissionParticipationId);
                                if (isSubmissionQueued) {
                                    return;
                                }

                                buildTimingInfo = this.startedProcessingCache.get(programmingSubmission.commitHash!);
                                this.removeSubmissionFromProcessingCache(programmingSubmission.commitHash!);
                            }

                            this.emitBuildingSubmission(submissionParticipationId, this.participationIdToExerciseId.get(submissionParticipationId)!, submission, buildTimingInfo);
                            this.startResultWaitingTimer(
                                submissionParticipationId,
                                this.isLocalCIEnabled ? this.getExpectedRemainingTimeForBuild(programmingSubmission, buildTimingInfo) : undefined,
                            );
                        }),
                    )
                    .subscribe();
                this.submissionTopicSubscriptions.set(newSubmissionTopic, subscription);
            }
            this.submissionTopicsSubscribed.set(participationId, newSubmissionTopic);
        }
    }

    private handleQueuedProgrammingSubmissions(programmingSubmission: ProgrammingSubmission, submissionParticipationId: number) {
        let isSubmissionQueued = false;
        if (!programmingSubmission.isProcessing && !this.didSubmissionStartProcessing(programmingSubmission.commitHash!)) {
            const queueRemainingTime = this.getExpectedRemainingTimeForQueue(programmingSubmission);
            if (queueRemainingTime > 0) {
                this.emitQueuedSubmission(submissionParticipationId, this.participationIdToExerciseId.get(submissionParticipationId)!, programmingSubmission);
                this.startQueueEstimateTimer(
                    submissionParticipationId,
                    this.participationIdToExerciseId.get(submissionParticipationId)!,
                    programmingSubmission,
                    queueRemainingTime,
                );
                isSubmissionQueued = true;
            }
        }
        return isSubmissionQueued;
    }

    private setupWebsocketSubscriptionForSubmissionProcessing(participationId: number, exerciseId: number, personal: boolean, mayWatchTopic: boolean): void {
        if (!this.submissionProcessingTopicsSubscribed.get(participationId)) {
            let newSubmissionTopic: string;
            if (personal) {
                newSubmissionTopic = '/user/topic/submissionProcessing';
            } else {
                newSubmissionTopic = this.SUBMISSION_PROCESSING_TEMPLATE_TOPIC.replace('%exerciseId%', exerciseId.toString());
            }

            // Only subscribe if not subscription to same topic exists (e.g. from different participation)
            if (mayWatchTopic && !this.submissionProcessingTopicSubscriptions.has(newSubmissionTopic)) {
                const subscription = this.websocketService
                    .subscribe<SubmissionProcessingDTO>(newSubmissionTopic)
                    .pipe(
                        tap((submissionProcessing: SubmissionProcessingDTO) => {
                            const submissionParticipationId = submissionProcessing.participationId!;
                            if (!this.participationIdToExerciseId.has(submissionParticipationId)) {
                                return;
                            }
                            const exerciseId = this.participationIdToExerciseId.get(submissionParticipationId)!;

                            if (!this.isNewestSubmission(submissionProcessing, exerciseId, submissionParticipationId)) {
                                return;
                            }

                            const programmingSubmission = this.getSubmissionByCommitHash(submissionProcessing);
                            // It is possible that the submission started processing before it got saved to the database and the message was sent to the client.
                            // In this case, we cache that the submission started processing and do not emit the building state.
                            // When the submission message arrives, we check if the submission is already in the cache.
                            if (!programmingSubmission) {
                                this.startedProcessingCache.set(submissionProcessing.commitHash!, {
                                    estimatedCompletionDate: submissionProcessing.estimatedCompletionDate,
                                    buildStartDate: submissionProcessing.buildStartDate,
                                });
                                return;
                            }
                            programmingSubmission.isProcessing = true;

                            const buildTimingInfo = {
                                estimatedCompletionDate: submissionProcessing.estimatedCompletionDate,
                                buildStartDate: submissionProcessing.buildStartDate,
                            };
                            this.removeSubmissionFromProcessingCache(programmingSubmission.commitHash!);
                            this.resetQueueEstimateTimer(submissionParticipationId);
                            this.emitBuildingSubmission(submissionParticipationId, exerciseId, programmingSubmission, buildTimingInfo);

                            this.startResultWaitingTimer(submissionParticipationId, this.getExpectedRemainingTimeForBuild(programmingSubmission, buildTimingInfo));
                        }),
                    )
                    .subscribe();
                this.submissionProcessingTopicSubscriptions.set(newSubmissionTopic, subscription);
            }
            this.submissionProcessingTopicsSubscribed.set(participationId, newSubmissionTopic);
        }
    }

    private isNewestSubmission(newSubmission: SubmissionProcessingDTO, exerciseId: number, participationId: number): boolean {
        const currentSubmission = this.exerciseBuildState[exerciseId]?.[participationId]?.submission;

        if (!currentSubmission?.submissionDate) return true;
        if (!newSubmission?.submissionDate) return false;

        return dayjs(newSubmission.submissionDate).isSameOrAfter(dayjs(currentSubmission.submissionDate));
    }

    private getSubmissionByCommitHash(submissionProcessing: SubmissionProcessingDTO): ProgrammingSubmission | undefined {
        if (submissionProcessing.exerciseId && submissionProcessing.participationId && submissionProcessing.commitHash) {
            const submission = this.exerciseBuildState[submissionProcessing.exerciseId]?.[submissionProcessing.participationId]?.submission;
            if (submission && submission.commitHash === submissionProcessing.commitHash) {
                return submission;
            }
        }
        return undefined;
    }

    /**
     * Waits for a new result to come in while a pending submission exists.
     * Rechecks local CI processing when the timer expires, and stops once a result arrives or the build is no longer active.
     *
     * @param participationId that is connected to the result.
     * @param exercise that is connected to the participation.
     * @param personal whether the current user is a participant in the participation.
     */
    private subscribeForNewResult(participationId: number, exercise: Exercise, personal: boolean) {
        if (this.resultSubscriptions[participationId]) {
            return;
        }
        const exerciseId = exercise.id!;
        const resultObservable = this.participationWebsocketService.subscribeForLatestResultOfParticipation(participationId, personal, exercise).pipe(
            // Make sure that the incoming result belongs the latest submission!
            filter((result: Result | undefined) => this.isResultOfLatestSubmission(result, exerciseId, participationId)),
            distinctUntilChanged(),
            tap(() => {
                // This is the normal case - the last pending submission received a result, so we emit undefined as the message that there is not a pending submission anymore.
                this.emitNoPendingSubmission(participationId, exerciseId);
            }),
        );

        // Estimates are not build deadlines. A local CI build may legitimately outlive both the estimate and
        // the fallback wait; consult the server's processing state before declaring its result missing.
        const timerObservable = this.resultTimerSubjects.get(participationId)!.pipe(switchMap(() => this.checkForMissingResult(participationId, exerciseId)));

        this.resultSubscriptions[participationId] = merge(timerObservable, resultObservable)
            .pipe(
                filter(() => !!this.exerciseBuildState[exerciseId][participationId]),
                tap(() => {
                    // A result or a terminal fallback clears the timers. An active-build recheck keeps its renewed timer running.
                    this.resetQueueEstimateTimer(participationId);
                    this.resetResultWaitingTimer(participationId);
                }),
            )
            .subscribe();
    }

    private checkForMissingResult(participationId: number, exerciseId: number): Observable<undefined> {
        const submissionId = this.exerciseBuildState[exerciseId]?.[participationId]?.submission?.id;
        if (submissionId === undefined) {
            return EMPTY;
        }
        // Each renewed build wait has a new timer, even when the submission ID stays the same.
        const waitingTimer = this.resultTimerSubscriptions[participationId];
        const isStillWaiting = () => {
            const current = this.exerciseBuildState[exerciseId]?.[participationId];
            return (
                this.resultTimerSubscriptions[participationId] === waitingTimer &&
                current?.submission?.id === submissionId &&
                current?.submissionState === ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION
            );
        };
        return this.participationService.getLatestResultWithFeedback(participationId).pipe(
            filter(isStillWaiting),
            switchMap((result) => {
                if (this.isResultOfLatestSubmission(result, exerciseId, participationId)) {
                    this.participationWebsocketService.notifyAllResultSubscribers(result);
                    return of(undefined);
                }
                if (!this.isLocalCIEnabled) {
                    this.emitFailedSubmission(participationId, exerciseId);
                    return of(undefined);
                }
                return this.fetchLatestPendingSubmissionByParticipationId(participationId).pipe(
                    filter(isStillWaiting),
                    switchMap((submission) => {
                        if (submission && submission.id === submissionId && submission.isProcessing) {
                            const buildTimingInfo = { buildStartDate: submission.buildStartDate, estimatedCompletionDate: submission.estimatedCompletionDate };
                            this.emitBuildingSubmission(participationId, exerciseId, submission, buildTimingInfo);
                            this.startResultWaitingTimer(participationId, this.getExpectedRemainingTimeForBuild(submission));
                            // Do not let the terminal-state handler cancel the renewed timer.
                            return EMPTY;
                        }
                        // Processing ends before the queued result is persisted. Allow one fallback interval for that handoff.
                        return timer(this.currentExpectedResultETA).pipe(
                            filter(isStillWaiting),
                            switchMap(() => this.participationService.getLatestResultWithFeedback(participationId)),
                            filter(isStillWaiting),
                            tap((finalResult) => {
                                if (this.isResultOfLatestSubmission(finalResult, exerciseId, participationId)) {
                                    this.participationWebsocketService.notifyAllResultSubscribers(finalResult);
                                } else {
                                    this.emitFailedSubmission(participationId, exerciseId);
                                }
                            }),
                            map(() => undefined),
                        );
                    }),
                );
            }),
            catchError(() => {
                if (isStillWaiting()) {
                    // A failed request cannot confirm a missing result. Keep the build pending and retry later.
                    this.startResultWaitingTimer(participationId);
                }
                return EMPTY;
            }),
        );
    }

    private isResultOfLatestSubmission(result: Result | undefined, exerciseId: number, participationId: number): result is Result {
        if (!result || !result.submission) {
            return false;
        }
        const { submission } = this.exerciseBuildState[exerciseId][participationId];
        return !!submission && result.submission.id === submission.id;
    }

    private emitNoPendingSubmission(participationId: number, exerciseId: number) {
        const newSubmissionState = { participationId, submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined };
        this.notifySubscribers(participationId, exerciseId, newSubmissionState);
    }

    private emitBuildingSubmission(participationId: number, exerciseId: number, submission: ProgrammingSubmission, buildTimingInfo?: BuildTimingInfo) {
        const newSubmissionState = {
            participationId,
            submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION,
            submission,
            buildTimingInfo,
        };
        this.notifySubscribers(participationId, exerciseId, newSubmissionState);
    }

    private emitQueuedSubmission(participationId: number, exerciseId: number, submission: ProgrammingSubmission) {
        const newSubmissionState = { participationId, submissionState: ProgrammingSubmissionState.IS_QUEUED, submission };
        this.notifySubscribers(participationId, exerciseId, newSubmissionState);
    }

    private emitFailedSubmission(participationId: number, exerciseId: number) {
        const submissionStateObj = this.exerciseBuildState[exerciseId] && this.exerciseBuildState[exerciseId][participationId];
        const newSubmissionState = {
            participationId,
            submissionState: ProgrammingSubmissionState.HAS_FAILED_SUBMISSION,
            submission: submissionStateObj ? submissionStateObj.submission : undefined,
        };
        this.notifySubscribers(participationId, exerciseId, newSubmissionState);
    }

    /**
     * Notifies both the exercise and participation specific subscribers about a new SubmissionState.
     *
     * @param participationId id of ProgrammingExerciseStudentParticipation
     * @param exerciseId id of ProgrammingExercise
     * @param newSubmissionState to inform subscribers about.
     */
    private notifySubscribers(participationId: number, exerciseId: number, newSubmissionState: ProgrammingSubmissionStateObj) {
        // Inform participation subscribers.
        const submissionSubject = this.submissionSubjects[participationId];
        if (submissionSubject) {
            submissionSubject.next(newSubmissionState);
        }
        // Inform exercise subscribers.
        const updatedBuildState = deepClone(this.exerciseBuildState);
        const updatedExerciseState = deepClone(updatedBuildState[exerciseId] ?? {});
        updatedExerciseState[participationId] = newSubmissionState;
        updatedBuildState[exerciseId] = updatedExerciseState;
        this.exerciseBuildState = updatedBuildState;
        const exerciseBuildStateSubject = this.exerciseBuildStateSubjects.get(exerciseId);
        if (exerciseBuildStateSubject) {
            exerciseBuildStateSubject.next(this.exerciseBuildState[exerciseId]);
        }
    }

    /**
     * Check how much time is still left for the build.
     *
     * @param submission for which to check the passed build time.
     * @param buildTimingInfo timing received separately through the processing websocket.
     * @return the expected rest time to wait for the build.
     */
    private getExpectedRemainingTimeForBuild(submission: ProgrammingSubmission, buildTimingInfo?: BuildTimingInfo): number {
        if (this.isLocalCIEnabled && (submission.isProcessing || buildTimingInfo?.buildStartDate)) {
            const estimatedCompletionDate = buildTimingInfo?.estimatedCompletionDate ?? submission.estimatedCompletionDate;
            const remainingEstimate = estimatedCompletionDate ? dayjs(estimatedCompletionDate).valueOf() - Date.now() : 0;
            // A confirmed running build gets a fresh fallback interval even when its estimate has elapsed.
            // Its queue wait must not consume the time allowed for execution.
            return Math.max(this.currentExpectedResultETA, remainingEstimate);
        }
        return this.currentExpectedResultETA - (Date.now() - dayjs(submission.submissionDate).valueOf());
    }

    private getExpectedRemainingTimeForQueue(submission: ProgrammingSubmission): number {
        return this.currentExpectedQueueEstimate - (Date.now() - dayjs(submission.submissionDate).valueOf());
    }

    /**
     * Initialize the cache from outside the service.
     *
     * The service expects that:
     * - Each exercise does only have one student participation for the given student.
     *
     * If the expectations are violated, the service might not work as intended anymore!
     *
     * @param exercises
     * @param forceCacheOverride if true it will clear the current value in the cache for each participation of the exercises.
     */
    public initializeCacheForStudent(exercises?: Exercise[], forceCacheOverride = false) {
        if (!exercises) {
            return;
        }
        exercises
            .filter((exercise) => {
                // We only process programming exercises in this service.
                if (exercise.type !== ExerciseType.PROGRAMMING) {
                    return false;
                }
                // We can't process exercises without participations.
                if (!exercise.studentParticipations || !exercise.studentParticipations.length) {
                    return false;
                }
                // If we already have a value cached for the participation we don't override it.
                if (!forceCacheOverride && !!this.submissionSubjects[exercise.studentParticipations[0].id!]) {
                    return false;
                }
                // Without submissions, we can't determine if the latest submission is pending.
                return !!exercise.studentParticipations[0].submissions && !!exercise.studentParticipations[0].submissions.length;
            })
            .forEach((exercise) => {
                const participation = exercise.studentParticipations![0] as ProgrammingExerciseStudentParticipation;
                const latestSubmission = participation.submissions!.reduce(
                    (current, next) => (current.id! > next.id! ? current : next),
                    participation.submissions![0],
                ) as ProgrammingSubmission;
                const latestResult = findLatestResult(getAllResultsOfAllSubmissions(participation.submissions));
                const isPendingSubmission = !!latestSubmission && (!latestResult || (latestResult.submission && latestResult.submission.id !== latestSubmission.id));

                const participationId = participation.id!;
                // The following needs to be done to clear the cache if exists and to prepare the subject for the later notification of the subscribers.
                // Previously, the subject was recreated here to clear its cached value.
                // This caused existing subscribers to never receive further updates.
                // We now keep the same BehaviorSubject instance and "clear" it by emitting `undefined`,
                // ensuring all subscribers stay subscribed.
                this.setOrResetSubmissionSubject(participationId);
                this.processPendingSubmission(isPendingSubmission ? latestSubmission : undefined, participation.id!, exercise, true).subscribe();
            });
    }

    /**
     * Subscribe for the latest pending submission for the given participation.
     * A latest pending submission is characterized by the following properties:
     * - Submission is the newest one (by submissionDate)
     * - Submission does not have a result (yet)
     * - Running submissions remain pending even when they exceed the fallback result wait
     *
     * Will emit:
     * - A submission if a last pending submission exists.
     * - An undefined value when there is not a pending submission.
     * - An undefined value when no result arrived in time for the submission.
     *
     * This method will execute a REST call to the server so that the subscriber will always receive the latest information from the server.
     *
     * @param participationId id of the ProgrammingExerciseStudentParticipation
     * @param exercise the ProgrammingExercise of the participation, which decides whether a user who is not a participant may watch its topics
     * @param personal whether the current user is a participant in the participation.
     * @param forceCacheOverride whether the cache should definitely be overridden, default is false
     * @param fetchPending whether the latest pending submission should be fetched from the server
     */
    public getLatestPendingSubmissionByParticipationId(participationId: number, exercise: Exercise, personal: boolean, forceCacheOverride = false, fetchPending = true) {
        const exerciseId = exercise.id!;
        // Record the participation -> exercise mapping eagerly and synchronously, the moment a subscriber expresses
        // interest in this participation. The shared websocket handlers (/user/topic/newSubmissions and
        // /user/topic/submissionProcessing) gate on participationIdToExerciseId.has(...) to drop events for
        // participations the client no longer tracks. The mapping was previously only set inside
        // setupWebsocketSubscriptionForLatestPendingSubmission, which runs AFTER the per-participation
        // latest-pending-submission GET resolves. While that GET is in flight, a build triggered right after
        // (re)subscribing pushes its "building" event on the already-open shared topic (opened by another
        // participation's card) before the mapping exists, so the guard silently drops it — the course-overview
        // sidebar card then never shows the building indicator (a flaky, timing-dependent miss). Setting it here closes
        // that window and also restores the mapping on the cached-subject fast path below, which a prior
        // navigate-away cleanup (unsubscribeForLatestSubmissionOfParticipation) may have deleted.
        this.participationIdToExerciseId.set(participationId, exerciseId);
        const subject = this.submissionSubjects[participationId];
        if (!forceCacheOverride && subject) {
            return subject.asObservable().pipe(filter((stateObj) => stateObj !== undefined));
        }
        // If all submission states for the exercise are currently loaded, don't send a new rest request.
        // Instead, wait for the exercise request to finish and return this result
        const exercisePreloadingSubject = this.exerciseBuildStateSubjects.get(exerciseId);
        if (exercisePreloadingSubject) {
            return exercisePreloadingSubject.asObservable().pipe(
                // remove initial undefined state
                filter((states) => !!states),
                switchMap((exerciseStates) => {
                    const participationState = exerciseStates?.[participationId];
                    if (participationState) {
                        return of(participationState);
                    }
                    // Load the submission manually if it was not part of the exercise state
                    return this.loadLatestPendingSubmissionByParticipationId(participationId, exercise, personal, fetchPending);
                }),
            );
        }
        return this.loadLatestPendingSubmissionByParticipationId(participationId, exercise, personal, fetchPending);
    }

    private loadLatestPendingSubmissionByParticipationId(participationId: number, exercise: Exercise, personal: boolean, fetchPending: boolean) {
        // The setup process is difficult, because it should not happen that multiple subscribers trigger the setup process at the same time.
        // There the subject is returned before the REST call is made, but will emit its result as soon as it returns.
        this.submissionSubjects[participationId] = new BehaviorSubject<ProgrammingSubmissionStateObj | undefined>(undefined);
        if (fetchPending) {
            this.fetchLatestPendingSubmissionByParticipationId(participationId)
                .pipe(
                    catchError(() => of(undefined)),
                    switchMap((submission) => this.processPendingSubmission(submission, participationId, exercise, personal)),
                )
                .subscribe();
        } else {
            // only process, but do not try to fetchPending the latest one, e.g. because it was already downloaded shortly before (example: exam start)
            this.processPendingSubmission(undefined, participationId, exercise, personal).subscribe();
        }
        // We just remove the initial undefined from the pipe as it is only used to make the setup process easier.
        return this.submissionSubjects[participationId].asObservable().pipe(filter((stateObj) => stateObj !== undefined));
    }

    /**
     * Will retrieve and cache all pending submissions for all student participations of given exercise.
     * After calling this method, subscribers for single pending submissions will be able to use the cached submissions so that we don't execute a GET request to the server
     * for every participation.
     *
     * Will emit once at the end so the subscriber knows that the loading & setup process is done.
     * If the user is not an instructor, this method will not be able to retrieve any pending submission.
     *
     * This method will execute a REST call to the server so that the subscriber will always receive the latest information from the server.
     *
     * @param exercise programming exercise for which to retrieve all pending submissions.
     */
    public getSubmissionStateOfExercise(exercise: Exercise): Observable<ExerciseSubmissionState> {
        const exerciseId = exercise.id!;
        // We need to check if the submissions for the given exercise are already being fetched, otherwise the call would be done multiple times.
        const preloadingSubject = this.exerciseBuildStateSubjects.get(exerciseId);
        if (preloadingSubject) {
            return preloadingSubject.asObservable().pipe(filter((val) => val !== undefined));
        }
        this.exerciseBuildStateSubjects.set(exerciseId, new BehaviorSubject<ExerciseSubmissionState | undefined>(undefined));
        this.fetchLatestPendingSubmissionsByExerciseId(exerciseId)
            .pipe(
                map(Object.entries),
                map(this.mapParticipationIdToNumber),
                switchMap((submissions: Array<[number, ProgrammingSubmission | undefined]>) => {
                    if (!submissions.length) {
                        // No pending submissions: emit nothing so the downstream reduce emits its `{}` seed
                        // (an empty ExerciseSubmissionState). EMPTY completes without a value and keeps the
                        // switchMap's output typed as Observable<ProgrammingSubmissionStateObj>.
                        return EMPTY;
                    }
                    return from(submissions).pipe(
                        switchMap(([participationId, submission]): Observable<ProgrammingSubmissionStateObj> => {
                            this.submissionSubjects[participationId] = new BehaviorSubject<ProgrammingSubmissionStateObj | undefined>(undefined);
                            return this.processPendingSubmission(submission, participationId, exercise, false);
                        }),
                    );
                }),
                reduce(this.mapToExerciseBuildState, {}),
                catchError(() => of({})),
            )
            .subscribe((exerciseBuildState: ExerciseSubmissionState) => {
                this.storeExerciseSubmissionState(exerciseId, exerciseBuildState);
                this.exerciseBuildStateSubjects.get(exerciseId)?.next(exerciseBuildState);
            });
        return this.exerciseBuildStateSubjects
            .get(exerciseId)!
            .asObservable()
            .pipe(filter((val) => val !== undefined));
    }

    getResultEtaInMs() {
        return this.resultEtaSubject.asObservable().pipe(distinctUntilChanged());
    }

    public triggerBuild(participationId: number, submissionType = SubmissionType.MANUAL): Observable<object> {
        return this.http.post<object>(`api/programming/participations/${participationId}/trigger-build?submissionType=${submissionType}`, {});
    }

    public triggerInstructorBuild(exerciseId: number, participationId: number, baseRepository: boolean): Observable<object> {
        const command = baseRepository ? 'trigger-editor-build' : 'trigger-instructor-build';
        return this.http.post<object>(`${this.PROGRAMMING_EXERCISE_RESOURCE_URL}${exerciseId}/participations/${participationId}/${command}`, {});
    }

    public triggerFailedBuild(participationId: number, lastGraded: boolean) {
        const params = new HttpParams().set('lastGraded', lastGraded.toString());
        return this.http.post(`api/programming/participations/${participationId}/trigger-failed-build`, {}, { params, observe: 'response' });
    }

    public triggerInstructorBuildForAllParticipationsOfExercise(exerciseId: number) {
        return this.http.post<void>(this.PROGRAMMING_EXERCISE_RESOURCE_URL + exerciseId + '/trigger-instructor-build-all', {});
    }

    public triggerInstructorBuildForParticipationsOfExercise(exerciseId: number, participationIds: number[]) {
        return this.http.post<SelectedBuildRun>(this.PROGRAMMING_EXERCISE_RESOURCE_URL + exerciseId + '/trigger-instructor-build', participationIds);
    }

    /**
     * Ask the server whether a run that queues the builds of selected participations has ended, for a client that may have missed the message that announces it.
     *
     * @param exerciseId the programming exercise the run belongs to
     * @param runId the run, as returned by the request that started it
     */
    public getSelectedBuildRunStatus(exerciseId: number, runId: string) {
        return this.http.get<SelectedBuildRunStatus>(this.PROGRAMMING_EXERCISE_RESOURCE_URL + exerciseId + '/selected-build-runs/' + encodeURIComponent(runId));
    }

    /**
     * Get the count of submission state type for exercise.
     *
     * @param exerciseId ProgrammingExercise
     * @param state ProgrammingSubmissionState
     */
    public getSubmissionCountByType(exerciseId: number, state: ProgrammingSubmissionState) {
        const exerciseBuildState = this.exerciseBuildState[exerciseId];
        return Object.entries(exerciseBuildState)
            .filter(([, buildState]) => {
                const { submissionState } = buildState;
                return submissionState === state;
            })
            .map(([participationId]) => parseInt(participationId, 10));
    }

    /**
     * Cache a retrieved pending submission and set up the websocket connections and timer.
     *
     * @param submissionToBeProcessed to cache and use for the websocket subscriptions
     * @param participationId that serves as an identifier for caching the submission.
     * @param exercise of the given participationId.
     * @param personal whether the current user is a participant in the participation.
     */
    private processPendingSubmission(
        submissionToBeProcessed: ProgrammingSubmission | undefined,
        participationId: number,
        exercise: Exercise,
        personal: boolean,
    ): Observable<ProgrammingSubmissionStateObj> {
        const exerciseId = exercise.id!;
        return of(submissionToBeProcessed).pipe(
            // When a new submission comes in, make sure that a subscription is set up for new incoming submissions.
            // The new submission would then override the current latest pending submission.
            tap(() => {
                // The server silently drops a subscription to the topics of an exercise that the user may not receive, and the client repeats it on every reconnect.
                const mayWatchTopics = personal || this.accountService.mayReceiveAllSubmissionsOfExercise(exercise);
                this.setupWebsocketSubscriptionForLatestPendingSubmission(participationId, exerciseId, personal, mayWatchTopics);
                if (this.isLocalCIEnabled) {
                    this.setupWebsocketSubscriptionForSubmissionProcessing(participationId, exerciseId, personal, mayWatchTopics);
                }
            }),
            // Find out in what state the latest submission is (pending / failed). If the submission is pending, start the result timer.
            map((submission: ProgrammingSubmission | undefined) => {
                if (submission) {
                    if (this.isLocalCIEnabled && submission.isProcessing === false && !this.didSubmissionStartProcessing(submission.commitHash!)) {
                        const queueRemainingTime = this.getExpectedRemainingTimeForQueue(submission);
                        if (queueRemainingTime > 0) {
                            this.emitQueuedSubmission(participationId, exerciseId, submission);
                            this.startQueueEstimateTimer(participationId, exerciseId, submission, queueRemainingTime);
                            return { participationId, submission: submissionToBeProcessed, submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION };
                        }
                    } else {
                        const buildTimingInfo = this.startedProcessingCache.get(submission.commitHash!) ?? {
                            estimatedCompletionDate: submission.estimatedCompletionDate,
                            buildStartDate: submission.buildStartDate,
                        };
                        this.removeSubmissionFromProcessingCache(submission.commitHash!);
                        const remainingTime = this.getExpectedRemainingTimeForBuild(submission, buildTimingInfo);
                        // The exercise-wide endpoint omits processing metadata. Recheck an expired submission
                        // before reporting failure, since its build may still be running.
                        if (remainingTime > 0 || (this.isLocalCIEnabled && submission.isProcessing === undefined)) {
                            this.emitBuildingSubmission(participationId, exerciseId, submission, buildTimingInfo);
                            this.startResultWaitingTimer(participationId, Math.max(0, remainingTime));
                            return { participationId, submission: submissionToBeProcessed, submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION };
                        }
                    }
                    // The server sends the latest submission without a result - so it could be that the result is too old. In this case the error is shown directly.
                    this.emitFailedSubmission(participationId, exerciseId);
                    return { participationId, submission: submissionToBeProcessed, submissionState: ProgrammingSubmissionState.HAS_FAILED_SUBMISSION };
                }
                // The initial latest-pending-submission GET returned no pending submission. This GET is a point-in-time
                // snapshot taken when the subscription was (re)created; under load it can resolve AFTER a build's
                // submission event has already arrived on the websocket and moved this participation into a live
                // building/queued state. Emitting HAS_NO_PENDING_SUBMISSION here would clobber that live state, and
                // under coalesced zoneless change detection the building indicator would then never paint (e.g. the
                // course-overview sidebar card flickers straight back to the result). Only emit "no pending" when we are
                // not already tracking a live building/queued state for this participation.
                const liveState = this.exerciseBuildState[exerciseId]?.[participationId];
                if (
                    liveState &&
                    (liveState.submissionState === ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION || liveState.submissionState === ProgrammingSubmissionState.IS_QUEUED)
                ) {
                    return liveState;
                }
                this.emitNoPendingSubmission(participationId, exerciseId);
                return { participationId, submission: undefined, submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION };
            }),
            // Now update the exercise build state object and start the build and result subscription regardless of the submission state.
            tap((submissionStateObj: ProgrammingSubmissionStateObj) => {
                const exerciseSubmissionState = this.withSubmissionState(this.exerciseBuildState[exerciseId] ?? {}, participationId, submissionStateObj);
                this.storeExerciseSubmissionState(exerciseId, exerciseSubmissionState);
                this.subscribeForNewResult(participationId, exercise, personal);
            }),
        );
    }

    private mapParticipationIdToNumber(submissions: Array<[string, ProgrammingSubmission | undefined]>): Array<[number, ProgrammingSubmission | undefined]> {
        return submissions.map(([participationId, submission]): [number, ProgrammingSubmission | undefined] => [parseInt(participationId, 10), submission]);
    }

    private mapToExerciseBuildState(exerciseSubmissionState: ExerciseSubmissionState, programmingSubmissionState: ProgrammingSubmissionStateObj) {
        if (!Object.keys(programmingSubmissionState).length) {
            return {};
        }
        const { participationId, submission, submissionState } = programmingSubmissionState;
        // Assign into the accumulator instead of copying it. `reduce` creates the seed fresh per subscription and
        // publishes nothing until the source completes, so the accumulator is not observable here — whereas copying
        // it once per participation is quadratic, and with `cloneWith` it deep-cloned every submission graph
        // accumulated so far (the spec alone drives 340 participations).
        exerciseSubmissionState[participationId] = { participationId, submissionState, submission };
        return exerciseSubmissionState;
    }

    /**
     * Returns a new record holding `previous`' entries plus the updated entry for `participationId`.
     *
     * Shallow on purpose. The per-exercise state is handed to subscribers, which compare it by reference under
     * zoneless change detection, so it has to be a fresh object — but the entries themselves must stay the very
     * submission objects the rest of the application holds, and deep-cloning the whole accumulated state on every
     * pending submission would be quadratic in the number of participations.
     */
    private withSubmissionState(previous: ExerciseSubmissionState, participationId: number, submissionStateObj: ProgrammingSubmissionStateObj): ExerciseSubmissionState {
        const updated: ExerciseSubmissionState = {};
        for (const existingParticipationId of Object.keys(previous)) {
            updated[Number(existingParticipationId)] = previous[Number(existingParticipationId)];
        }
        updated[participationId] = submissionStateObj;
        return updated;
    }

    private didSubmissionStartProcessing(commitHash: string): boolean {
        return !!this.startedProcessingCache.get(commitHash);
    }

    private removeSubmissionFromProcessingCache(commitHash: string): void {
        if (this.startedProcessingCache.has(commitHash)) {
            this.startedProcessingCache.delete(commitHash);
        }
    }

    /**
     * Returns programming submissions for exercise from the server
     * @param exerciseId the id of the exercise
     * @param req request parameters
     * @param correctionRound for which to get the Submissions
     */
    getSubmissions(exerciseId: number, req: { submittedOnly?: boolean; assessedByTutor?: boolean }, correctionRound = 0): Observable<HttpResponse<ProgrammingSubmission[]>> {
        const url = `api/programming/exercises/${exerciseId}/programming-submissions`;
        let params = createRequestOption(req);
        if (correctionRound !== 0) {
            params = params.set('correction-round', correctionRound.toString());
        }

        return this.http
            .get<ProgrammingSubmission[]>(url, {
                params,
                observe: 'response',
            })
            .pipe(map((res: HttpResponse<ProgrammingSubmission[]>) => ProgrammingSubmissionService.convertArrayResponse(res)));
    }

    /**
     * Returns next programming submission without assessment from the server
     * @param exerciseId the id of the exercise
     * @param lock
     * @param correctionRound for which to get the Submissions
     * @return submission is empty if none are available
     */
    getSubmissionWithoutAssessment(exerciseId: number, lock = false, correctionRound = 0): Observable<ProgrammingSubmission | undefined> {
        const url = `api/programming/exercises/${exerciseId}/programming-submission-without-assessment`;
        let params = new HttpParams();
        if (correctionRound !== 0) {
            params = params.set('correction-round', correctionRound.toString());
        }
        return lock
            ? this.http.post<ProgrammingSubmission | undefined>(`${url}/lock`, undefined, { params })
            : this.http.get<ProgrammingSubmission | undefined>(url, { params });
    }

    /**
     * Locks the submission of the participation for the user
     * @param submissionId
     * @param correctionRound
     */
    lockAndGetProgrammingSubmissionParticipation(submissionId: number, correctionRound = 0): Observable<ProgrammingSubmission> {
        let params = new HttpParams();
        if (correctionRound > 0) {
            params = params.set('correction-round', correctionRound.toString());
        }
        return this.http.post<ProgrammingSubmission>(`api/programming/programming-submissions/${submissionId}/lock`, undefined, { params });
    }

    private static convertArrayResponse(res: HttpResponse<ProgrammingSubmission[]>): HttpResponse<ProgrammingSubmission[]> {
        const submissions = res.body!;
        const convertedSubmissions: ProgrammingSubmission[] = [];
        for (const submission of submissions) {
            this.convertItemWithLatestSubmissionResultFromServer(submission);
            convertedSubmissions.push(deepClone(submission));
        }
        return res.clone({ body: convertedSubmissions });
    }

    private static convertItemWithLatestSubmissionResultFromServer(programmingSubmission: ProgrammingSubmission): ProgrammingSubmission {
        const convertedProgrammingSubmission = deepClone(programmingSubmission);
        setLatestSubmissionResult(convertedProgrammingSubmission, getLatestSubmissionResult(convertedProgrammingSubmission));
        convertedProgrammingSubmission.participation = ParticipationService.convertParticipationDatesFromServer(programmingSubmission.participation);
        return convertedProgrammingSubmission;
    }

    /**
     * Creates the BehaviorSubject for the given participation or resets its cached value.
     * Clearing the cache by creating a new Subject leaves older subscribers hanging. They will never receive an update anymore.
     * A better approach is to keep the old subject and just emit the new value once processed and "clear" the cache by emitting undefined first.
     * @param participationId id of the observable participation
     */
    private setOrResetSubmissionSubject(participationId: number): void {
        if (!this.submissionSubjects[participationId]) {
            // First-time initialization: create the subject
            this.submissionSubjects[participationId] = new BehaviorSubject<ProgrammingSubmissionStateObj | undefined>(undefined);
        } else {
            // Reset cached value without breaking existing subscribers
            this.submissionSubjects[participationId].next(undefined);
        }
    }

    /**
     * unsubscribe from all websocket topics so that these are not kept after leaving a page who has subscribed before
     * @param exercise
     */
    public unsubscribeAllWebsocketTopics(exercise: Exercise) {
        // TODO: we only should unsubscribe for submissions that belong to the given exerciseId
        Object.values(this.resultSubscriptions).forEach((sub) => sub.unsubscribe());
        this.resultSubscriptions = {};
        Object.values(this.resultTimerSubscriptions).forEach((sub) => sub.unsubscribe());
        this.resultTimerSubscriptions = {};
        Object.values(this.queueEstimateTimerSubscriptions).forEach((sub) => sub.unsubscribe());
        this.queueEstimateTimerSubscriptions = {};
        this.submissionTopicSubscriptions.forEach((subscription) => subscription.unsubscribe());
        this.submissionTopicSubscriptions.clear();
        this.submissionTopicsSubscribed.forEach((_, participationId) => this.participationWebsocketService.unsubscribeForLatestResultOfParticipation(participationId, exercise));
        this.submissionTopicsSubscribed.clear();
        this.submissionProcessingTopicSubscriptions.forEach((subscription) => subscription.unsubscribe());
        this.submissionProcessingTopicSubscriptions.clear();
        this.submissionProcessingTopicsSubscribed.clear();
        this.submissionSubjects = {};
        this.exerciseBuildStateSubjects.delete(exercise.id!);
    }

    /**
     * Unsubscribe from the submission.
     *
     * Callers must release their own subscription to the submission state observable before calling this
     * method — the shared state is only torn down once no observers remain.
     *
     * @param participationId
     */
    public unsubscribeForLatestSubmissionOfParticipation(participationId: number) {
        // Multiple components can display the same participation at once (e.g. the exercise header and the
        // embedded code editor). While any of them is still subscribed to the shared subject, the websocket
        // registration and the subject must stay alive — deleting them here would leave the remaining
        // components with an orphaned subject that no longer receives any submission state updates.
        if (this.submissionSubjects[participationId]?.observed) {
            return;
        }
        // A page that loaded the state of every participation of the exercise (getSubmissionStateOfExercise) keeps that state, and the topics of the exercise,
        // until it releases them with unsubscribeAllWebsocketTopics. A component showing one of these participations, e.g. a row of a paged table, must not
        // release it: coming back to it would find only the stale state of the exercise, and once every row was left, the exercise topics would be closed.
        const exerciseId = this.participationIdToExerciseId.get(participationId);
        if (exerciseId !== undefined && this.exerciseBuildStateSubjects.has(exerciseId)) {
            return;
        }
        // The participation is no longer observed, so also release the result-side subscriptions and timers that were
        // set up alongside the submission subscription (subscribeForNewResult / startResultWaitingTimer /
        // startQueueEstimateTimer). These were previously only cleared on logout (resetState), so they accumulated for
        // every distinct participation a user visited within a session — a memory leak on navigate-away-and-back.
        this.resultSubscriptions[participationId]?.unsubscribe();
        delete this.resultSubscriptions[participationId];
        this.resetResultWaitingTimer(participationId);
        delete this.resultTimerSubscriptions[participationId];
        this.resetQueueEstimateTimer(participationId);
        delete this.queueEstimateTimerSubscriptions[participationId];
        this.participationIdToExerciseId.delete(participationId);
        const submissionTopic = this.submissionTopicsSubscribed.get(participationId);
        if (submissionTopic) {
            this.submissionTopicsSubscribed.delete(participationId);
            this.resultTimerSubjects.delete(participationId);
            delete this.submissionSubjects[participationId];

            const openSubscriptionsForTopic = [...this.submissionTopicsSubscribed.values()].filter((topic: string) => topic === submissionTopic).length;
            // Only unsubscribe if no other participations are using this topic
            if (openSubscriptionsForTopic === 0) {
                this.submissionTopicSubscriptions.get(submissionTopic)?.unsubscribe();
                this.submissionTopicSubscriptions.delete(submissionTopic);
            }
        }
        const submissionProcessingTopic = this.submissionProcessingTopicsSubscribed.get(participationId);
        if (submissionProcessingTopic) {
            this.submissionProcessingTopicsSubscribed.delete(participationId);

            const openSubscriptionsForTopic = [...this.submissionProcessingTopicsSubscribed.values()].filter((topic: string) => topic === submissionProcessingTopic).length;
            // Only unsubscribe if no other participations are using this topic
            const isParcitipationUsingTopic = openSubscriptionsForTopic !== 0;
            if (!isParcitipationUsingTopic) {
                this.submissionProcessingTopicSubscriptions.get(submissionProcessingTopic)?.unsubscribe();
                this.submissionProcessingTopicSubscriptions.delete(submissionProcessingTopic);
            }
        }
    }
}
