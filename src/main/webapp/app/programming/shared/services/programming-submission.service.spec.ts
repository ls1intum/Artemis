import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import dayjs from 'dayjs/esm';
import { BehaviorSubject, Subject, distinctUntilChanged, lastValueFrom, of, throwError } from 'rxjs';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { ParticipationType } from 'app/exercise/shared/entities/participation/participation.model';
import { User } from 'app/account/user/user.model';
import { range as _range } from 'lodash-es';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import {
    BuildTimingInfo,
    ExerciseSubmissionState,
    ProgrammingSubmissionService,
    ProgrammingSubmissionState,
    ProgrammingSubmissionStateObj,
} from 'app/programming/shared/services/programming-submission.service';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import { Submission } from 'app/exercise/shared/entities/submission/submission.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { MockParticipationWebsocketService } from 'test/helpers/mocks/service/mock-participation-websocket.service';
import { ProgrammingExerciseParticipationService } from 'app/programming/manage/services/programming-exercise-participation.service';
import { MockProgrammingExerciseParticipationService } from 'test/helpers/mocks/service/mock-programming-exercise-participation.service';
import { HttpClient, provideHttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { SubmissionProcessingDTO } from 'app/programming/shared/entities/submission-processing-dto';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';

type SpyInstance = ReturnType<typeof vi.spyOn>;

/**
 * Typed view onto the private/internal fields of {@link ProgrammingSubmissionService} that the
 * tests exercise. Centralising these reach-ins in one declaration replaces dozens of `@ts-ignore`
 * lines and gives editor autocomplete on the asserted shapes. The fields mirror the service's
 * private state — if any of them are renamed in the service, TypeScript will surface the mismatch
 * here rather than via runtime test failures with no compiler help.
 */
type SubmissionServicePrivates = {
    submissionSubjects: { [participationId: number]: BehaviorSubject<ProgrammingSubmissionStateObj | undefined> };
    exerciseBuildStateValue: { [exerciseId: number]: ExerciseSubmissionState };
    exerciseBuildStateSubjects: Map<number, BehaviorSubject<ExerciseSubmissionState | undefined>>;
    resultTimerSubjects: Map<number, Subject<undefined>>;
    startedProcessingCache: Map<string, BuildTimingInfo>;
    participationIdToExerciseId: Map<number, number>;
    submissionTopicsSubscribed: Map<number, string>;
    DEFAULT_EXPECTED_RESULT_ETA: number;
    currentExpectedQueueEstimate: number;
    currentExpectedResultETA: number;
    getExpectedRemainingTimeForBuild: (submission: ProgrammingSubmission) => number;
    getExpectedRemainingTimeForQueue: (submission: ProgrammingSubmission) => number;
    fetchLatestPendingSubmissionByParticipationId: (participationId: number) => unknown;
    setupWebsocketSubscriptionForLatestPendingSubmission: (participationId: number, exerciseId: number, personal: boolean) => unknown;
    subscribeForNewResult: (participationId: number, exercise: ProgrammingExercise, personal: boolean) => unknown;
    fetchLatestPendingSubmissionsByExerciseId: (exerciseId: number) => unknown;
};

const priv = (service: ProgrammingSubmissionService): SubmissionServicePrivates => service as unknown as SubmissionServicePrivates;

/**
 * Converts an internal {participationId -> submission} map into the list shape the latest-pending-submissions endpoint
 * returns (one entry per participation, submission undefined when there is no pending submission).
 */
const toPendingSubmissionList = (state: { [participationId: number]: ProgrammingSubmission | undefined }): { participationId: number; submission?: ProgrammingSubmission }[] =>
    Object.entries(state).map(([participationId, submission]) => ({ participationId: parseInt(participationId, 10), submission }));

describe('ProgrammingSubmissionService', () => {
    let websocketService: WebsocketService;
    let httpService: HttpClient;
    let participationWebsocketService: ParticipationWebsocketService;
    let participationService: ProgrammingExerciseParticipationService;
    let submissionService: ProgrammingSubmissionService;

    let httpMock: HttpTestingController;
    let httpGetStub: SpyInstance;
    let wsSubscribeStub: SpyInstance;
    let participationWsLatestResultStub: SpyInstance;
    let getLatestResultStub: SpyInstance;
    let notifyAllResultSubscribersStub: SpyInstance;

    let wsSubmissionSubject: Subject<Submission | undefined>;
    let wsSubmissionProcessingSubject: Subject<SubmissionProcessingDTO | undefined>;
    let wsLatestResultSubject: Subject<Result | undefined>;

    const participationId = 1;
    const exerciseId = 10;
    const exercise = { id: exerciseId } as ProgrammingExercise;
    const submissionTopic = `/user/topic/newSubmissions`;
    const submissionProcessingTopic = `/user/topic/submissionProcessing`;
    let currentSubmission: Submission;
    let currentSubmission2: Submission;
    let currentProgrammingSubmission: ProgrammingSubmission;
    let currentProgrammingSubmissionOld: ProgrammingSubmission;
    let result: Result;
    let result2: Result;
    let buildTimingInfoEmpty: BuildTimingInfo;
    let buildTimingInfo: BuildTimingInfo;
    let mockSubmissionProcessingDTO: SubmissionProcessingDTO;
    let mockSubmissionProcessingDTOOld: SubmissionProcessingDTO;

    beforeEach(async () => {
        currentSubmission = { id: 11, submissionDate: dayjs().subtract(20, 'seconds'), participation: { id: participationId } } as any;
        currentSubmission2 = { id: 12, submissionDate: dayjs().subtract(20, 'seconds'), participation: { id: participationId } } as any;
        result = { id: 31, submission: currentSubmission } as any;
        result2 = { id: 32, submission: currentSubmission2 } as any;
        buildTimingInfoEmpty = { buildStartDate: undefined, estimatedCompletionDate: undefined };
        buildTimingInfo = { buildStartDate: dayjs().subtract(10, 'seconds'), estimatedCompletionDate: dayjs().add(10, 'seconds') };
        currentProgrammingSubmission = { id: 12, submissionDate: dayjs().subtract(20, 'seconds'), participation: { id: participationId }, commitHash: 'abc123' } as any;
        currentProgrammingSubmissionOld = { id: 11, submissionDate: dayjs().subtract(40, 'seconds'), participation: { id: participationId }, commitHash: 'abc123Old' } as any;
        mockSubmissionProcessingDTO = {
            exerciseId: exerciseId,
            participationId: participationId,
            commitHash: 'abc123',
            estimatedCompletionDate: buildTimingInfo.estimatedCompletionDate,
            buildStartDate: buildTimingInfo.buildStartDate,
            submissionDate: dayjs().subtract(20, 'seconds'),
        };
        mockSubmissionProcessingDTOOld = {
            ...mockSubmissionProcessingDTO,
            commitHash: 'abc123Old',
            submissionDate: dayjs().subtract(40, 'seconds'),
        };

        await TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: WebsocketService, useClass: MockWebsocketService },
                { provide: ParticipationWebsocketService, useClass: MockParticipationWebsocketService },
                { provide: ProgrammingExerciseParticipationService, useClass: MockProgrammingExerciseParticipationService },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: AccountService, useClass: MockAccountService },
            ],
        }).compileComponents();

        submissionService = TestBed.inject(ProgrammingSubmissionService);
        websocketService = TestBed.inject(WebsocketService);
        httpService = TestBed.inject(HttpClient);
        participationWebsocketService = TestBed.inject(ParticipationWebsocketService);
        participationService = TestBed.inject(ProgrammingExerciseParticipationService);

        httpMock = TestBed.inject(HttpTestingController);
        httpGetStub = vi.spyOn(httpService, 'get');
        wsSubmissionSubject = new Subject<Submission | undefined>();
        wsSubmissionProcessingSubject = new Subject<SubmissionProcessingDTO | undefined>();
        wsSubscribeStub = vi.spyOn(websocketService, 'subscribe').mockImplementation((topic: string) => {
            if (topic === submissionTopic) {
                return wsSubmissionSubject.asObservable();
            } else if (topic === submissionProcessingTopic) {
                return wsSubmissionProcessingSubject.asObservable();
            }
            return new Subject();
        });
        wsLatestResultSubject = new Subject<Result | undefined>();
        participationWsLatestResultStub = vi.spyOn(participationWebsocketService, 'subscribeForLatestResultOfParticipation').mockReturnValue(wsLatestResultSubject as any);
        getLatestResultStub = vi.spyOn(participationService, 'getLatestResultWithFeedback');
        notifyAllResultSubscribersStub = vi.spyOn(participationWebsocketService, 'notifyAllResultSubscribers');
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should return cached subject as Observable for provided participation if exists', () => {
        const cachedSubject = new BehaviorSubject<ProgrammingSubmissionStateObj | undefined>(undefined);
        const fetchLatestPendingSubmissionSpy = vi.spyOn(priv(submissionService), 'fetchLatestPendingSubmissionByParticipationId');
        const setupWebsocketSubscriptionSpy = vi.spyOn(priv(submissionService), 'setupWebsocketSubscriptionForLatestPendingSubmission');
        const subscribeForNewResultSpy = vi.spyOn(priv(submissionService), 'subscribeForNewResult');
        priv(submissionService).submissionSubjects = { [participationId]: cachedSubject };

        submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true);
        expect(fetchLatestPendingSubmissionSpy).not.toHaveBeenCalled();
        expect(setupWebsocketSubscriptionSpy).not.toHaveBeenCalled();
        expect(subscribeForNewResultSpy).not.toHaveBeenCalled();
    });

    it('should query httpService endpoint and setup the websocket subscriptions if no subject is cached for the provided participation', () => {
        httpGetStub.mockReturnValue(of(currentSubmission));
        let submission;
        submissionService.isLocalCIEnabled = false;
        submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((sub) => (submission = sub));
        expect(submission).toEqual({
            submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION,
            submission: currentSubmission,
            participationId,
            buildTimingInfo: buildTimingInfoEmpty,
        });
        expect(wsSubscribeStub).toHaveBeenCalledOnce();
        expect(wsSubscribeStub).toHaveBeenCalledWith(submissionTopic);
        expect(participationWsLatestResultStub).toHaveBeenCalledOnce();
        expect(participationWsLatestResultStub).toHaveBeenCalledWith(participationId, true, exercise);
    });

    it('should query httpService endpoint and setup the websocket subscriptions if no subject is cached for the provided participation with localCI profile', () => {
        httpGetStub.mockReturnValue(of(currentSubmission));
        let submission;
        submissionService.isLocalCIEnabled = true;
        submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((sub) => (submission = sub));
        expect(submission).toEqual({
            submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION,
            submission: currentSubmission,
            participationId,
            buildTimingInfo: buildTimingInfoEmpty,
        });
        expect(wsSubscribeStub).toHaveBeenCalledTimes(2);
        expect(wsSubscribeStub).toHaveBeenNthCalledWith(1, submissionTopic);
        expect(wsSubscribeStub).toHaveBeenNthCalledWith(2, submissionProcessingTopic);
        expect(participationWsLatestResultStub).toHaveBeenCalledOnce();
        expect(participationWsLatestResultStub).toHaveBeenCalledWith(participationId, true, exercise);
    });

    it('should emit undefined when a new result comes in for the given participation to signal that the building process is over', () => {
        const returnedSubmissions: Array<ProgrammingSubmissionStateObj | undefined> = [];
        httpGetStub.mockReturnValue(of(currentSubmission));
        submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((s) => returnedSubmissions.push(s));
        expect(returnedSubmissions).toEqual([
            { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentSubmission, participationId, buildTimingInfo: buildTimingInfoEmpty },
        ]);
        // Result comes in for submission.
        result.submission = currentSubmission;
        wsLatestResultSubject.next(result);
        expect(returnedSubmissions).toEqual([
            { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentSubmission, participationId, buildTimingInfo: buildTimingInfoEmpty },
            { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
        ]);
    });

    it('should NOT emit undefined when a new result comes that does not belong to the currentSubmission', () => {
        const returnedSubmissions: Array<ProgrammingSubmissionStateObj | undefined> = [];
        httpGetStub.mockReturnValue(of(currentSubmission));
        submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((s) => returnedSubmissions.push(s));
        expect(returnedSubmissions).toEqual([
            { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentSubmission, participationId, buildTimingInfo: buildTimingInfoEmpty },
        ]);
        // Result comes in for submission.
        result.submission = currentSubmission2;
        wsLatestResultSubject.next(result);
        expect(returnedSubmissions).toEqual([
            { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentSubmission, participationId, buildTimingInfo: buildTimingInfoEmpty },
        ]);
    });

    it('should emit the newest submission when it was received through the websocket connection', () => {
        const returnedSubmissions: Array<ProgrammingSubmissionStateObj | undefined> = [];
        // No latest pending submission found.
        httpGetStub.mockReturnValue(of(undefined));
        submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((s) => returnedSubmissions.push(s));
        expect(returnedSubmissions).toEqual([{ submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId }]);
        // New submission comes in.
        wsSubmissionSubject.next(currentSubmission2);
        expect(returnedSubmissions).toEqual([
            { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
            { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentSubmission2, participationId },
        ]);
        // Result comes in for submission.
        result.submission = currentSubmission2;
        wsLatestResultSubject.next(result);
        expect(returnedSubmissions).toEqual([
            { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
            { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentSubmission2, participationId },
            { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
        ]);
    });

    it('should resolve the exercise id from the mapping for websocket submission errors and ignore errors for cleaned-up participations', () => {
        const exerciseIdA = 10;
        const exerciseIdB = 20;
        const participationIdA = participationId; // 1
        const participationIdB = 2;
        const emissionsA: Array<ProgrammingSubmissionStateObj | undefined> = [];
        const emissionsB: Array<ProgrammingSubmissionStateObj | undefined> = [];
        httpGetStub.mockReturnValue(of(undefined));

        // Both participations share the personal /user/topic/newSubmissions subscription. The subscription is created
        // for participation A, so its callback closure captures exerciseIdA.
        submissionService.getLatestPendingSubmissionByParticipationId(participationIdA, { id: exerciseIdA } as ProgrammingExercise, true).subscribe((s) => emissionsA.push(s));
        submissionService.getLatestPendingSubmissionByParticipationId(participationIdB, { id: exerciseIdB } as ProgrammingExercise, true).subscribe((s) => emissionsB.push(s));
        expect(wsSubscribeStub).toHaveBeenCalledWith(submissionTopic);

        // An error for participation B must be attributed to exerciseIdB (resolved via the mapping), not the
        // callback-captured exerciseIdA.
        wsSubmissionSubject.next({ error: 'build failed', participationId: participationIdB } as any);
        expect(emissionsB.at(-1)).toEqual({ submissionState: ProgrammingSubmissionState.HAS_FAILED_SUBMISSION, submission: undefined, participationId: participationIdB });
        expect(priv(submissionService).exerciseBuildStateValue[exerciseIdB]?.[participationIdB]?.submissionState).toBe(ProgrammingSubmissionState.HAS_FAILED_SUBMISSION);
        expect(priv(submissionService).exerciseBuildStateValue[exerciseIdA]?.[participationIdB]).toBeUndefined();

        // Participation B is cleaned up (mapping removed) while the shared subscription stays alive for participation A.
        // A late error for the removed participation must be ignored instead of recreating its build state.
        const emissionsBeforeStaleEvent = emissionsB.length;
        priv(submissionService).participationIdToExerciseId.delete(participationIdB);
        wsSubmissionSubject.next({ error: 'late build failed', participationId: participationIdB } as any);
        expect(emissionsB).toHaveLength(emissionsBeforeStaleEvent);
    });

    it('records the participation -> exercise mapping synchronously, before the latest-pending-submission GET resolves', () => {
        // A GET that stays in flight for the duration of this test: the mapping must already be set regardless, so the
        // shared-topic guard (participationIdToExerciseId.has(...)) accepts events that arrive during the GET window.
        httpGetStub.mockReturnValue(new Subject<ProgrammingSubmission | undefined>().asObservable());

        submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe();

        expect(priv(submissionService).participationIdToExerciseId.get(participationId)).toBe(exerciseId);
    });

    it('delivers a building event that arrives while the participation latest-pending-submission GET is still in flight', () => {
        // Regression test for the flaky course-overview sidebar: a build triggered right after (re)subscribing pushes its
        // building event on the already-open shared /user/topic/newSubmissions topic before this participation's own
        // GET resolves (and thus before setupWebsocketSubscription would have set the mapping). The eager mapping makes
        // the guard accept it; without it the event is silently dropped and the building indicator never renders.
        submissionService.isLocalCIEnabled = false;
        const participationIdA = participationId; // 1 — opens the shared topic subscription with a resolved GET
        const participationIdB = 2;
        const exerciseIdB = 20;

        httpGetStub.mockReturnValueOnce(of(undefined));
        submissionService.getLatestPendingSubmissionByParticipationId(participationIdA, exercise, true).subscribe();
        expect(wsSubscribeStub).toHaveBeenCalledWith(submissionTopic);

        // Participation B subscribes, but its GET never resolves within this test (the in-flight window).
        httpGetStub.mockReturnValue(new Subject<ProgrammingSubmission | undefined>().asObservable());
        const emissionsB: Array<ProgrammingSubmissionStateObj | undefined> = [];
        submissionService.getLatestPendingSubmissionByParticipationId(participationIdB, { id: exerciseIdB } as ProgrammingExercise, true).subscribe((s) => emissionsB.push(s));

        const buildingSubmissionForB = { id: 99, submissionDate: dayjs(), participation: { id: participationIdB } } as any;
        wsSubmissionSubject.next(buildingSubmissionForB);

        expect(emissionsB.at(-1)).toEqual(
            expect.objectContaining({ submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, participationId: participationIdB }),
        );
    });

    it('does not let a stale latest-pending-submission GET clobber a live building state set by a websocket event', () => {
        // Regression test for the flaky course-overview sidebar (second mechanism): the initial latest-pending-submission
        // GET is a point-in-time snapshot. Under load it can resolve AFTER the build's submission event has already moved
        // the participation into a live building state. The GET's "no pending submission" result must not emit
        // HAS_NO_PENDING_SUBMISSION over the live building state — under coalesced zoneless change detection that flip
        // would mean the building indicator never paints.
        submissionService.isLocalCIEnabled = false;
        const participationIdA = participationId; // 1 — opens the shared topic subscription with a resolved GET
        const participationIdB = 2;
        const exerciseIdB = 20;

        httpGetStub.mockReturnValueOnce(of(undefined));
        submissionService.getLatestPendingSubmissionByParticipationId(participationIdA, exercise, true).subscribe();

        // Participation B subscribes; its latest-pending GET stays in flight (the under-load window).
        const deferredGetB = new Subject<ProgrammingSubmission | undefined>();
        httpGetStub.mockReturnValue(deferredGetB.asObservable());
        const emissionsB: Array<ProgrammingSubmissionStateObj | undefined> = [];
        submissionService.getLatestPendingSubmissionByParticipationId(participationIdB, { id: exerciseIdB } as ProgrammingExercise, true).subscribe((s) => emissionsB.push(s));

        // A build for B arrives on the shared topic -> live building state.
        wsSubmissionSubject.next({ id: 99, submissionDate: dayjs(), participation: { id: participationIdB } } as any);
        expect(emissionsB.at(-1)).toEqual(expect.objectContaining({ submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION }));

        // Now B's stale GET resolves with no pending submission. It must NOT clobber the live building state.
        const countBefore = emissionsB.length;
        deferredGetB.next(undefined);
        deferredGetB.complete();
        expect(emissionsB.slice(countBefore).some((s) => s?.submissionState === ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION)).toBe(false);
        expect(emissionsB.at(-1)).toEqual(expect.objectContaining({ submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION }));
    });

    it('should emit the failed submission state when the result waiting timer runs out AND accept a late result', async () => {
        vi.useFakeTimers();
        try {
            // Set the timer to 10ms for testing purposes.
            priv(submissionService).DEFAULT_EXPECTED_RESULT_ETA = 10;
            const returnedSubmissions: Array<ProgrammingSubmissionStateObj | undefined> = [];
            httpGetStub.mockReturnValue(of(undefined));
            submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((s) => returnedSubmissions.push(s));
            // We simulate that the latest result from the server does not belong the pending submission
            getLatestResultStub = getLatestResultStub.mockReturnValue(of(result));

            expect(returnedSubmissions).toEqual([{ submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId }]);
            wsSubmissionSubject.next(currentSubmission2);
            expect(returnedSubmissions).toEqual([
                { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
                { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentSubmission2, participationId },
            ]);

            await vi.advanceTimersByTimeAsync(10);

            // Expect the fallback mechanism to kick in after the timeout
            expect(getLatestResultStub).toHaveBeenCalledOnce();
            expect(getLatestResultStub).toHaveBeenCalledWith(participationId);

            // HAS_FAILED_SUBMISSION is expected as the result provided by getLatestResult does not match the pending submission
            expect(returnedSubmissions).toEqual([
                { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
                { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentSubmission2, participationId },
                { submissionState: ProgrammingSubmissionState.HAS_FAILED_SUBMISSION, submission: currentSubmission2, participationId },
            ]);

            // Now the result for the submission in - should be accepted even though technically too late!
            wsLatestResultSubject.next(result2);
            expect(returnedSubmissions).toEqual([
                { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
                { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentSubmission2, participationId },
                { submissionState: ProgrammingSubmissionState.HAS_FAILED_SUBMISSION, submission: currentSubmission2, participationId },
                { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
            ]);
        } finally {
            vi.useRealTimers();
        }
    });

    it('should emit has no pending submission if the fallback mechanism fetches the right result from the server', async () => {
        vi.useFakeTimers();
        try {
            // Set the timer to 10ms for testing purposes.
            priv(submissionService).DEFAULT_EXPECTED_RESULT_ETA = 10;
            const returnedSubmissions: Array<ProgrammingSubmissionStateObj | undefined> = [];
            httpGetStub.mockReturnValue(of(undefined));
            submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((s) => returnedSubmissions.push(s));
            // We simulate that the latest result from the server matches the pending submission
            getLatestResultStub = getLatestResultStub.mockReturnValue(of(result));

            expect(returnedSubmissions).toEqual([{ submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId }]);
            wsSubmissionSubject.next(currentSubmission);
            expect(returnedSubmissions).toEqual([
                { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
                { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentSubmission, participationId },
            ]);

            await vi.advanceTimersByTimeAsync(10);

            // Expect the fallback mechanism to kick in after the timeout
            expect(getLatestResultStub).toHaveBeenCalledOnce();
            expect(getLatestResultStub).toHaveBeenCalledWith(participationId);
            expect(notifyAllResultSubscribersStub).toHaveBeenCalledOnce();
            expect(notifyAllResultSubscribersStub).toHaveBeenCalledWith({ ...result });
            wsLatestResultSubject.next(result);

            // HAS_NO_PENDING_SUBMISSION is expected as the result provided by getLatestResult matches the pending submission
            expect(returnedSubmissions).toEqual([
                { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
                { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentSubmission, participationId },
                { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
            ]);

            // If the "real" websocket connection triggers now for some reason, the submission state should not change
            wsLatestResultSubject.next(result);
            expect(returnedSubmissions).toEqual([
                { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
                { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentSubmission, participationId },
                { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
            ]);
        } finally {
            vi.useRealTimers();
        }
    });

    it('should fetch the latest pending submissions for all participations of an exercise if preloadLatestPendingSubmissionsForExercise is called', () => {
        const exerciseId = 3;
        const exercise = { id: exerciseId } as ProgrammingExercise;
        const participation1 = { id: 2 } as StudentParticipation;
        const participation2 = { id: 3 } as StudentParticipation;
        // This participation will not be cached.
        const participation3 = { id: 4 } as StudentParticipation;
        let submissionState, submission;

        const pendingSubmissions = [
            { participationId: participation1.id!, submission: currentSubmission },
            { participationId: participation2.id!, submission: currentSubmission2 },
        ];

        const fetchLatestPendingSubmissionSpy = vi.spyOn(priv(submissionService), 'fetchLatestPendingSubmissionByParticipationId');

        // This load the submissions for participation 1 and 2, but not for 3.
        lastValueFrom(submissionService.getSubmissionStateOfExercise(exercise));
        const request = httpMock.expectOne('api/programming/programming-exercises/3/latest-pending-submissions');

        // When retrieving the status of participation 1 we should wait until a result of the exercise request is present
        submissionService.getLatestPendingSubmissionByParticipationId(participation1.id!, exercise, true).subscribe(({ submissionState: state, submission: sub }) => {
            submissionState = state;
            submission = sub;
        });
        expect(fetchLatestPendingSubmissionSpy).not.toHaveBeenCalled();

        request.flush(pendingSubmissions);
        expect(submissionState).toBe(ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION);
        expect(submission).toEqual(currentSubmission);

        // Fetching the latest pending submission again should not trigger a rest call for a cached submission.
        submissionService.getLatestPendingSubmissionByParticipationId(participation1.id!, exercise, true).subscribe(({ submissionState: state, submission: sub }) => {
            submissionState = state;
            submission = sub;
        });
        expect(fetchLatestPendingSubmissionSpy).not.toHaveBeenCalled();
        expect(submissionState).toBe(ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION);
        expect(submission).toEqual(currentSubmission);

        // Fetching the latest pending submission should trigger a rest call if the submission is not cached.
        submissionService.getLatestPendingSubmissionByParticipationId(participation3.id!, exercise, true).subscribe();
        expect(fetchLatestPendingSubmissionSpy).toHaveBeenCalledOnce();
        expect(fetchLatestPendingSubmissionSpy).toHaveBeenCalledWith(participation3.id);
    });

    it('should not throw an error on getSubmissionStateOfExercise if state is an empty object', () => {
        const exerciseId = 10;
        const submissionState: ExerciseSubmissionState = {};
        const fetchLatestPendingSubmissionsByExerciseIdSpy = vi.spyOn(priv(submissionService), 'fetchLatestPendingSubmissionsByExerciseId');
        httpGetStub.mockReturnValue(of([]));

        let receivedSubmissionState: ExerciseSubmissionState = {};
        submissionService.getSubmissionStateOfExercise(exercise).subscribe((state) => (receivedSubmissionState = state));
        expect(fetchLatestPendingSubmissionsByExerciseIdSpy).toHaveBeenCalledOnce();
        expect(fetchLatestPendingSubmissionsByExerciseIdSpy).toHaveBeenCalledWith(exerciseId);
        expect(receivedSubmissionState).toEqual(submissionState);
        expect(httpGetStub).toHaveBeenCalledOnce();
        expect(httpGetStub).toHaveBeenCalledWith(`api/programming/programming-exercises/${exerciseId}/latest-pending-submissions`);
    });

    it('should correctly return the submission state based on the servers response', () => {
        const exerciseId = 10;
        const submissionState = { 1: { id: 11, submissionDate: dayjs().subtract(2, 'hours') } as ProgrammingSubmission, 2: undefined };
        const expectedSubmissionState = {
            1: { submissionState: ProgrammingSubmissionState.HAS_FAILED_SUBMISSION, submission: submissionState['1'], participationId: 1 },
            2: { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId: 2 },
        };
        const fetchLatestPendingSubmissionsByExerciseIdSpy = vi.spyOn(priv(submissionService), 'fetchLatestPendingSubmissionsByExerciseId');
        httpGetStub.mockReturnValue(of(toPendingSubmissionList(submissionState)));

        let receivedSubmissionState: ExerciseSubmissionState = {};
        submissionService.getSubmissionStateOfExercise(exercise).subscribe((state) => (receivedSubmissionState = state));
        expect(fetchLatestPendingSubmissionsByExerciseIdSpy).toHaveBeenCalledOnce();
        expect(fetchLatestPendingSubmissionsByExerciseIdSpy).toHaveBeenCalledWith(exerciseId);
        expect(receivedSubmissionState).toEqual(expectedSubmissionState);
        expect(httpGetStub).toHaveBeenCalledOnce();
        expect(httpGetStub).toHaveBeenCalledWith(`api/programming/programming-exercises/${exerciseId}/latest-pending-submissions`);
    });

    it('should recalculate the result eta based on the number of open submissions', () => {
        const exerciseId = 10;
        // Simulate 340 participations with one pending submission each.
        const submissionState = _range(340).reduce<Record<string, ProgrammingSubmission>>(
            (acc, n) => ({ ...acc, [n]: { submissionDate: dayjs().subtract(1, 'minutes') } as ProgrammingSubmission }),
            {},
        );
        const expectedSubmissionState = Object.entries(submissionState).reduce(
            (acc, [participationID, submission]: [string, ProgrammingSubmission]) => ({
                ...acc,
                [participationID]: { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission, participationId: parseInt(participationID, 10) },
            }),
            {},
        );
        const fetchLatestPendingSubmissionsByExerciseIdSpy = vi.spyOn(priv(submissionService), 'fetchLatestPendingSubmissionsByExerciseId');
        httpGetStub.mockReturnValue(of(toPendingSubmissionList(submissionState)));

        let receivedSubmissionState: ExerciseSubmissionState = {};
        submissionService.getSubmissionStateOfExercise(exercise).subscribe((state) => (receivedSubmissionState = state));
        expect(fetchLatestPendingSubmissionsByExerciseIdSpy).toHaveBeenCalledOnce();
        expect(fetchLatestPendingSubmissionsByExerciseIdSpy).toHaveBeenCalledWith(exerciseId);
        expect(receivedSubmissionState).toEqual(expectedSubmissionState);
        expect(httpGetStub).toHaveBeenCalledOnce();
        expect(httpGetStub).toHaveBeenCalledWith(`api/programming/programming-exercises/${exerciseId}/latest-pending-submissions`);

        let resultEta = -1;
        submissionService.getResultEtaInMs().subscribe((eta) => (resultEta = eta));

        // With 340 submissions, the eta should now have increased.
        expect(resultEta).toBe(2000 * 60 + 3 * 1000 * 60);
    });

    it('should only unsubscribe if no other participations use the topic', () => {
        httpGetStub.mockReturnValue(of(currentSubmission));
        submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true);
        submissionService.getLatestPendingSubmissionByParticipationId(2, exercise, true);

        // Should not unsubscribe as participation 2 still uses the same topic
        submissionService.unsubscribeForLatestSubmissionOfParticipation(participationId);
        const submissionTopicSubscriptions = (submissionService as any).submissionTopicSubscriptions as Map<string, any>;
        expect(submissionTopicSubscriptions.has(submissionTopic)).toBe(true);

        // Should now unsubscribe as last participation for topic was unsubscribed
        submissionService.unsubscribeForLatestSubmissionOfParticipation(2);
        expect(submissionTopicSubscriptions.has(submissionTopic)).toBe(false);
    });

    it('should keep the shared submission state alive while another component still observes it', () => {
        httpGetStub.mockReturnValue(of(currentSubmission));
        // Two components (e.g. the exercise header and the embedded code editor) observe the same participation
        const observable = submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true);
        const firstComponent = observable.subscribe();
        const secondComponent = submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe();

        // One component is destroyed: it releases its own subscription first, then asks the service to clean up
        firstComponent.unsubscribe();
        submissionService.unsubscribeForLatestSubmissionOfParticipation(participationId);

        // The shared subject and the websocket topic must survive for the remaining component
        const submissionTopicSubscriptions = (submissionService as any).submissionTopicSubscriptions as Map<string, any>;
        expect((submissionService as any).submissionSubjects[participationId]).toBeDefined();
        expect(submissionTopicSubscriptions.has(submissionTopic)).toBe(true);

        // Once the last component is gone, the cleanup proceeds
        secondComponent.unsubscribe();
        submissionService.unsubscribeForLatestSubmissionOfParticipation(participationId);
        expect((submissionService as any).submissionSubjects[participationId]).toBeUndefined();
        expect(submissionTopicSubscriptions.has(submissionTopic)).toBe(false);
    });

    it('should release the per-participation result subscriptions and timers once the participation is no longer observed', () => {
        const inner = submissionService as any;
        // Result-side state that is set up alongside the submission subscription (subscribeForNewResult / timers).
        inner.submissionSubjects = { [participationId]: new BehaviorSubject<ProgrammingSubmissionStateObj | undefined>(undefined) };
        const resultSub = of(0).subscribe();
        const resultUnsubscribeSpy = vi.spyOn(resultSub, 'unsubscribe');
        inner.resultSubscriptions = { [participationId]: resultSub };
        inner.resultTimerSubscriptions = { [participationId]: of(0).subscribe() };
        inner.queueEstimateTimerSubscriptions = { [participationId]: of(0).subscribe() };
        inner.participationIdToExerciseId.set(participationId, 10);

        // No component observes the submission subject, so cleanup proceeds and must release the result-side state too.
        submissionService.unsubscribeForLatestSubmissionOfParticipation(participationId);

        expect(resultUnsubscribeSpy).toHaveBeenCalled();
        expect(inner.resultSubscriptions[participationId]).toBeUndefined();
        expect(inner.resultTimerSubscriptions[participationId]).toBeUndefined();
        expect(inner.queueEstimateTimerSubscriptions[participationId]).toBeUndefined();
        expect(inner.participationIdToExerciseId.has(participationId)).toBe(false);
    });

    it('should only unsubscribe if no other participations use the topic with localci', () => {
        submissionService.isLocalCIEnabled = true;
        httpGetStub.mockReturnValue(of(currentSubmission));
        submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true);
        submissionService.getLatestPendingSubmissionByParticipationId(2, exercise, true);

        // Should not unsubscribe as participation 2 still uses the same topic
        submissionService.unsubscribeForLatestSubmissionOfParticipation(participationId);
        const submissionTopicSubscriptions = (submissionService as any).submissionTopicSubscriptions as Map<string, any>;
        const processingTopicSubscriptions = (submissionService as any).submissionProcessingTopicSubscriptions as Map<string, any>;
        expect(submissionTopicSubscriptions.has(submissionTopic)).toBe(true);
        expect(processingTopicSubscriptions.has(submissionProcessingTopic)).toBe(true);

        // Should now unsubscribe as last participation for topic was unsubscribed
        submissionService.unsubscribeForLatestSubmissionOfParticipation(2);
        expect(submissionTopicSubscriptions.has(submissionTopic)).toBe(false);
        expect(processingTopicSubscriptions.has(submissionProcessingTopic)).toBe(false);
    });

    it('should emit the newest submission when it was received through the websocket connection with localci', () => {
        submissionService.isLocalCIEnabled = true;
        const returnedSubmissions: Array<ProgrammingSubmissionStateObj | undefined> = [];
        // No latest pending submission found.
        httpGetStub.mockReturnValue(of(undefined));
        submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((s) => returnedSubmissions.push(s));
        expect(returnedSubmissions).toEqual([{ submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId }]);
        // New submission comes in.
        wsSubmissionSubject.next(currentProgrammingSubmission);
        expect(returnedSubmissions).toEqual([
            { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
            { submissionState: ProgrammingSubmissionState.IS_QUEUED, submission: currentProgrammingSubmission, participationId },
        ]);
        // Submission is now building.
        wsSubmissionProcessingSubject.next(mockSubmissionProcessingDTO);
        expect(returnedSubmissions).toEqual([
            { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
            { submissionState: ProgrammingSubmissionState.IS_QUEUED, submission: currentProgrammingSubmission, participationId },
            { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentProgrammingSubmission, participationId, buildTimingInfo },
        ]);
        // Result comes in for submission.
        result.submission = currentProgrammingSubmission;
        wsLatestResultSubject.next(result);
        expect(returnedSubmissions).toEqual([
            { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
            { submissionState: ProgrammingSubmissionState.IS_QUEUED, submission: currentProgrammingSubmission, participationId },
            { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentProgrammingSubmission, participationId, buildTimingInfo },
            { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
        ]);
    });

    it('should handle when submission processing event before submission event', () => {
        submissionService.isLocalCIEnabled = true;
        const returnedSubmissions: Array<ProgrammingSubmissionStateObj | undefined> = [];
        // No latest pending submission found.
        httpGetStub.mockReturnValue(of(undefined));
        submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((s) => returnedSubmissions.push(s));
        expect(returnedSubmissions).toEqual([{ submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId }]);
        // Submission is now building.
        wsSubmissionProcessingSubject.next(mockSubmissionProcessingDTO);
        expect(returnedSubmissions).toEqual([{ submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId }]);
        // New submission comes in.
        wsSubmissionSubject.next(currentProgrammingSubmission);
        expect(returnedSubmissions).toEqual([
            { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
            { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentProgrammingSubmission, participationId, buildTimingInfo },
        ]);
        // Result comes in for submission.
        result.submission = currentProgrammingSubmission;
        wsLatestResultSubject.next(result);
        expect(returnedSubmissions).toEqual([
            { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
            { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentProgrammingSubmission, participationId, buildTimingInfo },
            { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
        ]);
    });

    it('should not update to building if old submission', () => {
        submissionService.isLocalCIEnabled = true;
        const returnedSubmissions: Array<ProgrammingSubmissionStateObj | undefined> = [];
        // No latest pending submission found.
        httpGetStub.mockReturnValue(of(undefined));
        submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((s) => returnedSubmissions.push(s));
        expect(returnedSubmissions).toEqual([{ submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId }]);
        // New submission comes in.
        wsSubmissionSubject.next(currentProgrammingSubmissionOld);
        wsSubmissionSubject.next(currentProgrammingSubmission);
        expect(returnedSubmissions).toEqual([
            { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
            { submissionState: ProgrammingSubmissionState.IS_QUEUED, submission: currentProgrammingSubmissionOld, participationId },
            { submissionState: ProgrammingSubmissionState.IS_QUEUED, submission: currentProgrammingSubmission, participationId },
        ]);
        // old submission is now building.
        wsSubmissionProcessingSubject.next(mockSubmissionProcessingDTOOld);
        expect(returnedSubmissions).toEqual([
            { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
            { submissionState: ProgrammingSubmissionState.IS_QUEUED, submission: currentProgrammingSubmissionOld, participationId },
            { submissionState: ProgrammingSubmissionState.IS_QUEUED, submission: currentProgrammingSubmission, participationId },
        ]);
        // new submission is now building.
        wsSubmissionProcessingSubject.next(mockSubmissionProcessingDTO);
        expect(returnedSubmissions).toEqual([
            { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
            { submissionState: ProgrammingSubmissionState.IS_QUEUED, submission: currentProgrammingSubmissionOld, participationId },
            { submissionState: ProgrammingSubmissionState.IS_QUEUED, submission: currentProgrammingSubmission, participationId },
            {
                submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION,
                submission: currentProgrammingSubmission,
                participationId,
                buildTimingInfo: buildTimingInfo,
            },
        ]);
    });

    it('should change to building when queue timer ends', async () => {
        vi.useFakeTimers();
        try {
            priv(submissionService).currentExpectedQueueEstimate = 1000;
            submissionService.isLocalCIEnabled = true;
            const returnedSubmissions: Array<ProgrammingSubmissionStateObj | undefined> = [];
            // No latest pending submission found.
            httpGetStub.mockReturnValue(of(undefined));
            submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((s) => returnedSubmissions.push(s));
            expect(returnedSubmissions).toEqual([{ submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId }]);
            // New submission comes in.
            currentProgrammingSubmission.submissionDate = dayjs();
            wsSubmissionSubject.next(currentProgrammingSubmission);
            expect(returnedSubmissions).toEqual([
                { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
                { submissionState: ProgrammingSubmissionState.IS_QUEUED, submission: currentProgrammingSubmission, participationId },
            ]);

            await vi.advanceTimersByTimeAsync(1000);

            expect(returnedSubmissions).toEqual([
                { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
                { submissionState: ProgrammingSubmissionState.IS_QUEUED, submission: currentProgrammingSubmission, participationId },
                { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentProgrammingSubmission, participationId },
            ]);

            wsSubmissionProcessingSubject.next(mockSubmissionProcessingDTO);
            expect(returnedSubmissions).toEqual([
                { submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION, submission: undefined, participationId },
                { submissionState: ProgrammingSubmissionState.IS_QUEUED, submission: currentProgrammingSubmission, participationId },
                { submissionState: ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION, submission: currentProgrammingSubmission, participationId },
            ]);
        } finally {
            vi.useRealTimers();
        }
    });

    describe('long-running local CI builds', () => {
        let states: ProgrammingSubmissionStateObj[];
        let pending: ProgrammingSubmission;
        let processing: SubmissionProcessingDTO;

        beforeEach(() => {
            vi.useFakeTimers();
            vi.setSystemTime(new Date('2026-09-20T12:00:00Z'));
            submissionService.isLocalCIEnabled = true;
            states = [];
            pending = {
                id: 12,
                commitHash: 'long-build',
                participation: { id: participationId },
                submissionDate: dayjs().subtract(90, 'seconds'),
                isProcessing: true,
                buildStartDate: dayjs(),
                estimatedCompletionDate: dayjs().add(240, 'seconds'),
            };
            processing = { ...pending, participationId, exerciseId };
            getLatestResultStub.mockReturnValue(of(undefined));
        });

        afterEach(() => {
            submissionService.ngOnDestroy();
            vi.useRealTimers();
        });

        it.each(['submission first', 'processing first', 'page reload'])('waits for a 240-second build (%s)', async (arrivalOrder) => {
            httpGetStub.mockReturnValue(of(arrivalOrder === 'page reload' ? pending : undefined));
            submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((state) => states.push(state));
            const submitted = { ...pending, isProcessing: false, buildStartDate: undefined, estimatedCompletionDate: undefined };
            if (arrivalOrder === 'submission first') {
                wsSubmissionSubject.next(submitted);
                wsSubmissionProcessingSubject.next(processing);
            } else if (arrivalOrder === 'processing first') {
                wsSubmissionProcessingSubject.next(processing);
                wsSubmissionSubject.next(submitted);
            }

            await vi.advanceTimersByTimeAsync(200_000);

            expect(states.at(-1)?.submissionState).toBe(ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION);
            expect(states.some((state) => state.submissionState === ProgrammingSubmissionState.HAS_FAILED_SUBMISSION)).toBe(false);
            expect(getLatestResultStub).not.toHaveBeenCalled();
            wsLatestResultSubject.next({ id: 31, submission: pending });
            expect(states.at(-1)?.submissionState).toBe(ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION);
        });

        it('checks active processing for an old submission loaded through the exercise overview', async () => {
            const minimalSubmission: ProgrammingSubmission = {
                id: pending.id,
                commitHash: pending.commitHash,
                submissionDate: dayjs().subtract(180, 'seconds'),
            };
            httpGetStub.mockReturnValueOnce(of([{ participationId, submission: minimalSubmission }])).mockReturnValue(of(pending));
            const exerciseStates: ExerciseSubmissionState[] = [];
            submissionService.getSubmissionStateOfExercise(exercise).subscribe((state) => exerciseStates.push(state));

            await vi.advanceTimersByTimeAsync(200_000);

            expect(exerciseStates.at(-1)?.[participationId].submissionState).toBe(ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION);
            expect(exerciseStates.some((state) => state[participationId]?.submissionState === ProgrammingSubmissionState.HAS_FAILED_SUBMISSION)).toBe(false);
            expect(getLatestResultStub).toHaveBeenCalledOnce();
        });

        it('keeps waiting while the server confirms a build has exceeded its estimate', async () => {
            pending.submissionDate = dayjs().subtract(180, 'seconds');
            pending.buildStartDate = dayjs().subtract(150, 'seconds');
            pending.estimatedCompletionDate = dayjs().subtract(30, 'seconds');
            httpGetStub.mockReturnValue(of(pending));
            submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((state) => states.push(state));

            expect(states.at(-1)?.submissionState).toBe(ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION);
            await vi.advanceTimersByTimeAsync(120_001);
            expect(getLatestResultStub).toHaveBeenCalledOnce();
            expect(states.at(-1)?.submissionState).toBe(ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION);

            // Once the server no longer reports an active build, a missing result must still be detected.
            httpGetStub.mockReturnValue(of({ ...pending, isProcessing: false }));
            await vi.advanceTimersByTimeAsync(120_000);
            expect(getLatestResultStub).toHaveBeenCalledTimes(2);
            expect(states.at(-1)?.submissionState).toBe(ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION);
            await vi.advanceTimersByTimeAsync(120_000);
            expect(getLatestResultStub).toHaveBeenCalledTimes(3);
            expect(states.at(-1)?.submissionState).toBe(ProgrammingSubmissionState.HAS_FAILED_SUBMISSION);
        });

        it.each(['poll', 'websocket', 'missing'])('waits for result persistence after processing ends (%s)', async (resultArrival) => {
            pending.estimatedCompletionDate = dayjs().add(30, 'seconds');
            httpGetStub.mockReturnValueOnce(of(pending)).mockReturnValue(of({ ...pending, isProcessing: false }));
            notifyAllResultSubscribersStub.mockImplementation((receivedResult: Result) => wsLatestResultSubject.next(receivedResult));
            submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((state) => states.push(state));

            await vi.advanceTimersByTimeAsync(120_000);

            expect(getLatestResultStub).toHaveBeenCalledOnce();
            expect(states.at(-1)?.submissionState).toBe(ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION);
            const delayedResult = { id: 31, submission: pending };
            if (resultArrival === 'poll') {
                getLatestResultStub.mockReturnValue(of(delayedResult));
            } else if (resultArrival === 'websocket') {
                wsLatestResultSubject.next(delayedResult);
            }

            await vi.advanceTimersByTimeAsync(119_999);
            expect(states.some((state) => state.submissionState === ProgrammingSubmissionState.HAS_FAILED_SUBMISSION)).toBe(false);
            await vi.advanceTimersByTimeAsync(1);

            expect(states.at(-1)?.submissionState).toBe(
                resultArrival === 'missing' ? ProgrammingSubmissionState.HAS_FAILED_SUBMISSION : ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION,
            );
            if (resultArrival === 'poll') {
                expect(notifyAllResultSubscribersStub).toHaveBeenCalledExactlyOnceWith(delayedResult);
            }
            await vi.advanceTimersByTimeAsync(120_000);
            expect(getLatestResultStub).toHaveBeenCalledTimes(resultArrival === 'websocket' ? 1 : 2);
        });

        it.each(['pending request', 'grace interval', 'final result request'])('ignores stale checks when the same submission restarts during the %s', async (restartDuring) => {
            pending.estimatedCompletionDate = dayjs().add(30, 'seconds');
            const delayedPending = new Subject<ProgrammingSubmission>();
            const delayedResult = new Subject<Result | undefined>();
            httpGetStub.mockReturnValueOnce(of(pending)).mockReturnValue(delayedPending);
            getLatestResultStub.mockReturnValueOnce(of(undefined)).mockReturnValueOnce(delayedResult).mockReturnValue(of(undefined));
            submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((state) => states.push(state));
            await vi.advanceTimersByTimeAsync(120_000);

            if (restartDuring !== 'pending request') {
                delayedPending.next({ ...pending, isProcessing: false });
                delayedPending.complete();
            }
            if (restartDuring === 'final result request') {
                await vi.advanceTimersByTimeAsync(120_000);
            }

            const restartedProcessing = { ...processing, buildStartDate: dayjs(), estimatedCompletionDate: dayjs().add(300, 'seconds') };
            wsSubmissionProcessingSubject.next(restartedProcessing);
            httpGetStub.mockReturnValue(of({ ...pending, ...restartedProcessing }));
            if (restartDuring === 'pending request') {
                delayedPending.next({ ...pending, isProcessing: false });
                delayedPending.complete();
            } else if (restartDuring === 'final result request') {
                delayedResult.next(undefined);
                delayedResult.complete();
            }

            await vi.advanceTimersByTimeAsync(120_001);

            expect(states.at(-1)?.submissionState).toBe(ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION);
            expect(states.some((state) => state.submissionState === ProgrammingSubmissionState.HAS_FAILED_SUBMISSION)).toBe(false);
            expect(getLatestResultStub).toHaveBeenCalledTimes(restartDuring === 'final result request' ? 2 : 1);
            wsLatestResultSubject.next({ id: 31, submission: pending });
            expect(states.at(-1)?.submissionState).toBe(ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION);
        });

        it.each(['result', 'pending submission'])('retries an inconclusive %s request without failing the build', async (failedRequest) => {
            pending.estimatedCompletionDate = dayjs().add(30, 'seconds');
            httpGetStub.mockReturnValue(of(pending));
            submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((state) => states.push(state));
            const failedRequestStub = failedRequest === 'result' ? getLatestResultStub : httpGetStub;
            failedRequestStub.mockReturnValueOnce(throwError(() => new Error('Temporary connection failure')));

            await vi.advanceTimersByTimeAsync(120_001);

            expect(states.at(-1)?.submissionState).toBe(ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION);
            expect(states.some((state) => state.submissionState === ProgrammingSubmissionState.HAS_FAILED_SUBMISSION)).toBe(false);
            expect(getLatestResultStub).toHaveBeenCalledOnce();

            await vi.advanceTimersByTimeAsync(120_000);

            expect(getLatestResultStub).toHaveBeenCalledTimes(2);
            expect(states.at(-1)?.submissionState).toBe(ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION);

            // A successful response confirming no active submission still terminates the wait.
            httpGetStub.mockReturnValue(of(undefined));
            await vi.advanceTimersByTimeAsync(120_000);
            expect(states.at(-1)?.submissionState).toBe(ProgrammingSubmissionState.IS_BUILDING_PENDING_SUBMISSION);
            await vi.advanceTimersByTimeAsync(120_000);
            expect(states.at(-1)?.submissionState).toBe(ProgrammingSubmissionState.HAS_FAILED_SUBMISSION);
        });

        it.each(['success', 'error'])('does not overwrite a result that arrives while the active-build check is in flight (%s)', async (response) => {
            pending.submissionDate = dayjs();
            pending.estimatedCompletionDate = dayjs().add(30, 'seconds');
            const delayedPending = new Subject<ProgrammingSubmission>();
            httpGetStub.mockReturnValueOnce(of(pending)).mockReturnValue(delayedPending);
            submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe((state) => states.push(state));
            await vi.advanceTimersByTimeAsync(120_001);

            wsLatestResultSubject.next({ id: 31, submission: pending });
            if (response === 'success') {
                delayedPending.next(pending);
                delayedPending.complete();
            } else {
                delayedPending.error(new Error('Temporary connection failure'));
            }
            await vi.advanceTimersByTimeAsync(120_000);

            expect(states.at(-1)?.submissionState).toBe(ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION);
            expect(states.some((state) => state.submissionState === ProgrammingSubmissionState.HAS_FAILED_SUBMISSION)).toBe(false);
            expect(getLatestResultStub).toHaveBeenCalledOnce();
        });
    });

    describe('getExpectedRemainingTimeForBuild / getExpectedRemainingTimeForQueue', () => {
        afterEach(() => {
            vi.useRealTimers();
        });

        it('subtracts the elapsed time since submission from the result ETA, preserving millisecond precision', () => {
            vi.useFakeTimers();
            vi.setSystemTime(new Date('2026-07-02T12:00:00.000Z'));
            priv(submissionService).currentExpectedResultETA = 120_000;
            // 29_500 ms elapsed → 120_000 - 29_500 = 90_500 (the previous Date.parse-based impl truncated the .500 → 90_000)
            const submission = { submissionDate: dayjs('2026-07-02T11:59:30.500Z') } as ProgrammingSubmission;
            expect(priv(submissionService).getExpectedRemainingTimeForBuild(submission)).toBe(90_500);
        });

        it('subtracts the elapsed time since submission from the queue estimate', () => {
            vi.useFakeTimers();
            vi.setSystemTime(new Date('2026-07-02T12:00:00.000Z'));
            priv(submissionService).currentExpectedQueueEstimate = 60_000;
            const submission = { submissionDate: dayjs('2026-07-02T11:59:45.000Z') } as ProgrammingSubmission;
            expect(priv(submissionService).getExpectedRemainingTimeForQueue(submission)).toBe(45_000);
        });

        it('treats a missing submissionDate as now, returning the full ETA/estimate rather than NaN', () => {
            vi.useFakeTimers();
            vi.setSystemTime(new Date('2026-07-02T12:00:00.000Z'));
            priv(submissionService).currentExpectedResultETA = 120_000;
            priv(submissionService).currentExpectedQueueEstimate = 60_000;
            const submission = { submissionDate: undefined } as ProgrammingSubmission;
            expect(priv(submissionService).getExpectedRemainingTimeForBuild(submission)).toBe(120_000);
            expect(priv(submissionService).getExpectedRemainingTimeForQueue(submission)).toBe(60_000);
        });
    });

    describe('authentication state changes', () => {
        let authState: BehaviorSubject<User | undefined>;
        let scoped: ProgrammingSubmissionService;

        beforeEach(() => {
            authState = new BehaviorSubject<User | undefined>({ id: 99 } as User);
            const customAccountService = new MockAccountService();
            customAccountService.userIdentity.set({ id: 99 } as User);
            customAccountService.getAuthenticationState = () => authState.asObservable().pipe(distinctUntilChanged());

            TestBed.resetTestingModule();
            TestBed.configureTestingModule({
                providers: [
                    provideHttpClient(),
                    provideHttpClientTesting(),
                    { provide: WebsocketService, useClass: MockWebsocketService },
                    { provide: ParticipationWebsocketService, useClass: MockParticipationWebsocketService },
                    { provide: ProgrammingExerciseParticipationService, useClass: MockProgrammingExerciseParticipationService },
                    { provide: ProfileService, useClass: MockProfileService },
                    { provide: AccountService, useValue: customAccountService },
                ],
            });
            scoped = TestBed.inject(ProgrammingSubmissionService);
        });

        it('should clear cached submission state and tear down subscriptions on logout', () => {
            const subject = new BehaviorSubject<ProgrammingSubmissionStateObj | undefined>(undefined);
            const exerciseBuildSubject = new BehaviorSubject<ExerciseSubmissionState | undefined>(undefined);
            const resultTimerSubject = new Subject<undefined>();
            const inner = priv(scoped);
            inner.submissionSubjects = { 1: subject };
            inner.exerciseBuildStateValue = { 10: { 1: {} as ProgrammingSubmissionStateObj } };
            inner.exerciseBuildStateSubjects.set(10, exerciseBuildSubject);
            inner.resultTimerSubjects.set(1, resultTimerSubject);
            inner.startedProcessingCache.set('hash', { buildStartDate: undefined, estimatedCompletionDate: undefined });
            inner.participationIdToExerciseId.set(1, 10);
            inner.submissionTopicsSubscribed.set(1, '/topic/foo');

            let completed = false;
            subject.subscribe({ complete: () => (completed = true) });
            let exerciseBuildCompleted = false;
            exerciseBuildSubject.subscribe({ complete: () => (exerciseBuildCompleted = true) });
            let resultTimerCompleted = false;
            resultTimerSubject.subscribe({ complete: () => (resultTimerCompleted = true) });

            authState.next(undefined);

            expect(inner.submissionSubjects).toEqual({});
            expect(inner.exerciseBuildStateValue).toEqual({});
            expect(inner.exerciseBuildStateSubjects.size).toBe(0);
            expect(inner.resultTimerSubjects.size).toBe(0);
            expect(inner.startedProcessingCache.size).toBe(0);
            expect(inner.participationIdToExerciseId.size).toBe(0);
            expect(inner.submissionTopicsSubscribed.size).toBe(0);
            expect(completed).toBe(true);
            expect(exerciseBuildCompleted).toBe(true);
            expect(resultTimerCompleted).toBe(true);
        });

        it('should clear cached submission state when a different user logs in', () => {
            const inner = priv(scoped);
            inner.submissionSubjects = { 1: new BehaviorSubject<ProgrammingSubmissionStateObj | undefined>(undefined) };
            inner.exerciseBuildStateValue = { 10: { 1: {} as ProgrammingSubmissionStateObj } };

            authState.next({ id: 42 } as User);

            expect(inner.submissionSubjects).toEqual({});
            expect(inner.exerciseBuildStateValue).toEqual({});
        });

        it('should not clear submission state when the same user re-emits', () => {
            const subject = new BehaviorSubject<ProgrammingSubmissionStateObj | undefined>(undefined);
            const inner = priv(scoped);
            inner.submissionSubjects = { 1: subject };

            authState.next({ id: 99 } as User);

            expect(inner.submissionSubjects).toEqual({ 1: subject });
        });
    });
    it('initializes cached student build state without replacing existing subscribers', () => {
        const exercise = new ProgrammingExercise(undefined, undefined);
        exercise.id = 7;
        const latest: ProgrammingSubmission = { id: 9, results: [{ id: 10, submission: { id: 9 } }] };
        exercise.studentParticipations = [{ id: 8, type: ParticipationType.PROGRAMMING, submissions: [{ id: 3 }, latest] }];
        const empty = new ProgrammingExercise(undefined, undefined);
        empty.id = 11;
        const missingSubmissions = new ProgrammingExercise(undefined, undefined);
        missingSubmissions.studentParticipations = [{ id: 12 }];
        submissionService.initializeCacheForStudent(undefined);
        submissionService.initializeCacheForStudent([new TextExercise(undefined, undefined), empty, missingSubmissions, exercise]);
        const received: (ProgrammingSubmissionStateObj | undefined)[] = [];
        const subject = priv(submissionService).submissionSubjects[8];
        const subscription = subject.subscribe((state) => received.push(state));
        expect(received.at(-1)).toMatchObject({ participationId: 8, submissionState: ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION });
        submissionService.initializeCacheForStudent([exercise]);
        expect(received).toHaveLength(1);
        submissionService.initializeCacheForStudent([exercise], true);
        expect(priv(submissionService).submissionSubjects[8]).toBe(subject);
        expect(received.at(-2)).toBeUndefined();
        expect(received.at(-1)?.submissionState).toBe(ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION);
        subscription.unsubscribe();
        submissionService.unsubscribeAllWebsocketTopics(exercise);
    });

    it('loads assessed submissions with round filters and detaches returned records', () => {
        const payload = [{ id: 9, participation: { id: 8, initializationDate: '2026-01-01T10:00:00Z' }, results: [{ id: 10, score: 80 }] }];
        submissionService.getSubmissions(7, { submittedOnly: true, assessedByTutor: true }, 1).subscribe((response) => {
            expect(response.body).toEqual(payload);
            expect(response.body).not.toBe(payload);
            expect(response.body?.[0]).not.toBe(payload[0]);
            expect(response.body?.[0].results?.[0].score).toBe(80);
        });
        const request = httpMock.expectOne((r) => r.url === 'api/programming/exercises/7/programming-submissions');
        expect(request.request.params.get('submittedOnly')).toBe('true');
        expect(request.request.params.get('assessedByTutor')).toBe('true');
        expect(request.request.params.get('correction-round')).toBe('1');
        request.flush(payload);
        httpMock.verify();
    });

    it('releases websocket listeners and cached exercise state when the page is destroyed', () => {
        const exercise = new ProgrammingExercise(undefined, undefined);
        exercise.id = exerciseId;
        httpGetStub.mockReturnValue(of(undefined));
        const subscription = submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, true).subscribe();
        expect(wsSubmissionSubject.observed).toBe(true);
        submissionService.unsubscribeAllWebsocketTopics(exercise);
        expect(wsSubmissionSubject.observed).toBe(false);
        expect(wsSubmissionProcessingSubject.observed).toBe(false);
        expect(priv(submissionService).submissionSubjects).toEqual({});
        expect(priv(submissionService).exerciseBuildStateSubjects.has(exerciseId)).toBe(false);
        subscription.unsubscribe();
    });

    describe('topics of an exercise', () => {
        const exerciseSubmissionTopic = `/topic/exercise/${exerciseId}/newSubmissions`;
        const exerciseSubmissionProcessingTopic = `/topic/exercise/${exerciseId}/submissionProcessing`;

        beforeEach(() => {
            submissionService.isLocalCIEnabled = true;
        });

        it('should open the submission topics of the exercise and pass the exercise on for its results', () => {
            httpGetStub.mockReturnValue(of(undefined));

            const subscription = submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, false).subscribe();

            expect(wsSubscribeStub).toHaveBeenCalledWith(exerciseSubmissionTopic);
            expect(wsSubscribeStub).toHaveBeenCalledWith(exerciseSubmissionProcessingTopic);
            expect(participationWsLatestResultStub).toHaveBeenCalledWith(participationId, false, exercise);
            subscription.unsubscribe();
        });

        it('should not open the submission topics of an exercise whose submissions the server would not send to the user', () => {
            const accessSpy = vi.spyOn(TestBed.inject(AccountService), 'mayReceiveAllSubmissionsOfExercise').mockReturnValue(false);
            httpGetStub.mockReturnValue(of(undefined));
            const states: ProgrammingSubmissionStateObj[] = [];

            const subscription = submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, false).subscribe((state) => states.push(state));

            expect(accessSpy).toHaveBeenCalledWith(exercise);
            expect(wsSubscribeStub).not.toHaveBeenCalledWith(exerciseSubmissionTopic);
            expect(wsSubscribeStub).not.toHaveBeenCalledWith(exerciseSubmissionProcessingTopic);
            // the state loaded over REST is still delivered
            expect(states.at(-1)?.submissionState).toBe(ProgrammingSubmissionState.HAS_NO_PENDING_SUBMISSION);
            subscription.unsubscribe();
            submissionService.unsubscribeForLatestSubmissionOfParticipation(participationId);
        });

        it('should keep a participation of an exercise whose state a page loaded when one component showing it is released', () => {
            const inner = submissionService as any;
            httpGetStub.mockReturnValue(
                of([
                    { participationId, submission: undefined },
                    { participationId: 2, submission: undefined },
                ]),
            );
            // the participations page loads the state of every participation of the exercise
            const page = submissionService.getSubmissionStateOfExercise(exercise).subscribe();
            // the trigger-build button of a table row observes one of them and is released when the table shows another page
            submissionService.getLatestPendingSubmissionByParticipationId(participationId, exercise, false).subscribe().unsubscribe();
            submissionService.unsubscribeForLatestSubmissionOfParticipation(participationId);

            expect(inner.submissionSubjects[participationId]).toBeDefined();
            expect(inner.participationIdToExerciseId.get(participationId)).toBe(exerciseId);
            expect(inner.submissionTopicSubscriptions.has(exerciseSubmissionTopic)).toBe(true);
            expect(inner.submissionProcessingTopicSubscriptions.has(exerciseSubmissionProcessingTopic)).toBe(true);

            // leaving the page releases the state and the topics of the exercise
            page.unsubscribe();
            submissionService.unsubscribeAllWebsocketTopics(exercise);
            expect(inner.submissionSubjects[participationId]).toBeUndefined();
            expect(inner.submissionTopicSubscriptions.size).toBe(0);
        });

        it('should not open the submission topics for the state of an exercise whose submissions the server would not send to the user', () => {
            vi.spyOn(TestBed.inject(AccountService), 'mayReceiveAllSubmissionsOfExercise').mockReturnValue(false);
            httpGetStub.mockReturnValue(of([{ participationId, submission: undefined }]));

            const subscription = submissionService.getSubmissionStateOfExercise(exercise).subscribe();

            expect(wsSubscribeStub).not.toHaveBeenCalledWith(exerciseSubmissionTopic);
            expect(wsSubscribeStub).not.toHaveBeenCalledWith(exerciseSubmissionProcessingTopic);
            subscription.unsubscribe();
        });
    });
});
