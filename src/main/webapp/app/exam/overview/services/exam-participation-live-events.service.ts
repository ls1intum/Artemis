import { HttpErrorResponse } from '@angular/common/http';
import { Service, inject } from '@angular/core';
import { ConnectionState, WebsocketService } from 'app/foundation/service/websocket.service';
import { ExamParticipationService } from 'app/exam/overview/services/exam-participation.service';
import { isRealExam, practiceExamSupervisedSessionEndDate } from 'app/exam/overview/exam.utils';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import dayjs from 'dayjs/esm';
import { BehaviorSubject, EMPTY, Observable, Subject, Subscription, distinct, filter, finalize, map, of, retry, tap, throwError } from 'rxjs';
import { convertDateFromServer, convertDateStringFromServer } from 'app/foundation/util/date.utils';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { StudentExamApi } from 'app/openapi/api/student-exam-api';
import type { StudentExamGetExamLiveEvents200ResponseInner } from 'app/openapi/model/student-exam-get-exam-live-events200response-inner';
import { User } from 'app/account/user/user.model';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { parseJson } from 'app/foundation/util/json.util';

const EVENT_ACKNOWLEDGEMENT_LOCAL_STORAGE_KEY = 'examLastAcknowledgedEvent';

type UnixAcknowledgeTimestamps = { system: number; user: number };
export type AcknowledgeTimestamps = { system?: dayjs.Dayjs; user?: dayjs.Dayjs };
type StudentExamAcknowledgedEvents = { lastChange: number; acknowledgedEvents: { [eventId: string]: UnixAcknowledgeTimestamps } };

export enum ExamLiveEventType {
    EXAM_WIDE_ANNOUNCEMENT = 'examWideAnnouncement',
    WORKING_TIME_UPDATE = 'workingTimeUpdate',
    EXAM_ATTENDANCE_CHECK = 'examAttendanceCheck',
    PROBLEM_STATEMENT_UPDATE = 'problemStatementUpdate',
}

export type ExamLiveEvent = {
    id: number;
    createdDate: dayjs.Dayjs;
    eventType: ExamLiveEventType;
    acknowledgeTimestamps?: AcknowledgeTimestamps;
    user?: User;
};

export type ExamWideAnnouncementEvent = ExamLiveEvent & {
    text: string;
};

export type ExamAttendanceCheckEvent = ExamLiveEvent & {
    text: string;
};

export type WorkingTimeUpdateEvent = ExamLiveEvent & {
    oldWorkingTime: number;
    newWorkingTime: number;
    courseWide: boolean;
    // The exam's current start and end date, sent with every working time update so a conducting student can refresh
    // the pre-start countdown and the start-based content visibility when the schedule changes. Optional because an
    // exam without dates has none to send; a conducting student's exam always carries them.
    newStartDate?: dayjs.Dayjs;
    newEndDate?: dayjs.Dayjs;
};

export type ProblemStatementUpdateEvent = ExamLiveEvent & {
    text: string;
    problemStatement: string;
    exerciseId: number;
    exerciseName: string;
};

/**
 * Root-level singleton service that manages real-time delivery of exam live events
 * (announcements, working time changes, problem statement updates, attendance checks)
 * to students participating in an exam.
 *
 * Event delivery uses a two-channel strategy:
 *   1. WebSocket (primary) — events are pushed in real time via two STOMP topics:
 *        - /topic/exam-participation/studentExam/{id}/events  (student-specific events)
 *        - /topic/exam-participation/exam/{id}/events          (exam-wide announcements)
 *   2. REST fallback (secondary) — GET /api/exam/.../student-exams/live-events fetches
 *      all persisted events from the database, used to backfill events that may have been
 *      missed during initial page load or WebSocket disconnection.
 *
 * Deduplication happens at two levels:
 *   - receiveExamLiveEvent() checks the in-memory events array to skip already-known events.
 *   - The distinct() operator on observer pipes ensures each subscriber processes an event
 *     at most once, even when replayEvents() re-emits all events through the subjects.
 *
 * Acknowledgement state is persisted to localStorage so the UI can distinguish between
 * events the system has already auto-processed and events the user has explicitly dismissed.
 */
@Service()
export class ExamParticipationLiveEventsService {
    private websocketService = inject(WebsocketService);
    private examParticipationService = inject(ExamParticipationService);
    private localStorageService = inject(LocalStorageService);
    private studentExamApi = inject(StudentExamApi);
    private serverDateService = inject(ArtemisServerDateService);

    private courseId?: number;
    private examId?: number;
    private studentExamId?: number;
    private studentExam?: StudentExam;
    private historyRequestVersion = 0;
    private activeHistoryRequestVersion?: number;
    // Undefined until this attempt's history confirms its deadline. Null means the server reports no writing attempt.
    private historyDeadline?: dayjs.Dayjs | null;
    private latestWorkingTimeChange?: WorkingTimeUpdateEvent;
    private latestWorkingTimePromptId?: number;
    private latestTimerUpdate?: WorkingTimeUpdateEvent;
    private timerUpdateApplies = false;
    private pendingTimerReconciliation?: { snapshotDeadline: dayjs.Dayjs; applyConfirmed: (event?: WorkingTimeUpdateEvent) => void };
    private applyingSystemEvent = false;
    private lastAcknowledgedEventStatus?: StudentExamAcknowledgedEvents;

    /** The STOMP topic paths currently subscribed to (one student-specific, one exam-wide). */
    private currentWebsocketChannels?: string[];

    /** RxJS subscriptions to the WebSocket observables — kept so we can unsubscribe on cleanup. */
    private currentWebsocketReceiveSubscriptions?: Subscription[];

    /** Handle for the delayed fetchPreviousExamEvents() call, so it can be cancelled on cleanup. */
    private fetchEventsTimeoutHandle?: ReturnType<typeof setTimeout>;

    /**
     * In-memory store of all known events for the current student exam.
     * Populated by both WebSocket messages and the REST fallback fetch.
     * Used as the source of truth for replay and for the allEventsSubject emission.
     */
    private events: ExamLiveEvent[] = [];

    /**
     * Emits individual events that the UI should handle programmatically (e.g., updating the
     * working time display or refreshing a problem statement). Subscribers use
     * observeNewEventsAsUser() or observeNewEventsAsSystem() which pipe through this subject.
     */
    private newUserEventSubject = new Subject<ExamLiveEvent>();

    /**
     * Emits individual events for system-level processing (e.g., auto-acknowledging a working
     * time update). Separate from newUserEventSubject because system and user acknowledgements
     * track independently — the system can mark an event as processed while the user dialog
     * remains open.
     */
    private newSystemEventSubject = new Subject<ExamLiveEvent>();

    /**
     * BehaviorSubject that always holds the complete current list of events.
     * Used by the events overlay to render the full event history.
     */
    private allEventsSubject = new BehaviorSubject<ExamLiveEvent[]>([]);

    constructor() {
        this.clearOldAcknowledgement();

        // Backfill after every successful STOMP connection. The first connection can become
        // ready after the initial REST snapshot, so events created in that interval also need
        // recovery. RxStomp reinstalls watched subscriptions before publishing its OPEN state.
        // Keep the active-exam guard so leaving an exam stops these history requests.
        // While the delayed initial fetch is still pending it runs after this connection and already covers it,
        // so skipping here avoids a second request that would also bypass the load spreading of that delay.
        this.websocketService.connectionState.subscribe((connectionState: ConnectionState) => {
            if (connectionState.connected && this.studentExamId && !this.fetchEventsTimeoutHandle) {
                this.fetchPreviousExamEvents();
            }
        });

        // React to student exam changes.
        // ExamParticipationService emits on this subject whenever a student exam is loaded
        // (e.g., from getOwnStudentExam or loadStudentExamWithExercisesForConduction).
        // We use the student exam ID to detect whether this is a genuinely new exam or just
        // a re-emission of the same one (which happens on the conduction reload after clicking
        // "Start Exam") — in the latter case we skip re-initialization.
        this.examParticipationService.currentlyLoadedStudentExam.subscribe((studentExam) => {
            // The participation timer synchronously republishes its local copy when it applies an event. Only a
            // freshly loaded attempt or a confirmed submission supersedes the server snapshot used for prompts.
            if (this.applyingSystemEvent) {
                return;
            }
            this.studentExam = studentExam;
            const supersedesPendingHistory = this.activeHistoryRequestVersion === this.historyRequestVersion;
            const promptId = this.latestWorkingTimePromptId;
            const hasUnacknowledgedPrompt = promptId !== undefined && !this.lastAcknowledgedEventStatus?.acknowledgedEvents[promptId]?.user;
            this.historyRequestVersion++;
            this.pendingTimerReconciliation = undefined;
            this.historyDeadline = undefined;
            this.latestWorkingTimeChange = undefined;
            this.latestWorkingTimePromptId = undefined;
            // The UI now has the freshly loaded timer. A replay must not reinstall an earlier event over it.
            this.timerUpdateApplies = false;
            if (studentExam?.id === this.studentExamId) {
                // The exam bar replaces the cover. Recheck a pending prompt or timer change against this attempt before replaying it.
                const update = this.latestTimerUpdate;
                if (
                    studentExam?.started &&
                    !studentExam.submitted &&
                    (supersedesPendingHistory ||
                        hasUnacknowledgedPrompt ||
                        (update && update.newWorkingTime !== studentExam.workingTime && !this.lastAcknowledgedEventStatus?.acknowledgedEvents[update.id]?.system)) &&
                    !this.fetchEventsTimeoutHandle
                ) {
                    this.fetchPreviousExamEvents();
                }
                return;
            }

            // A different student exam was loaded — tear down everything from the previous exam
            // and start fresh. This includes unsubscribing from old WebSocket channels,
            // cancelling any pending REST fetch, and clearing the in-memory event list.
            this.lastAcknowledgedEventStatus = undefined;
            this.unsubscribeFromExamLiveEvents();
            if (this.fetchEventsTimeoutHandle) {
                clearTimeout(this.fetchEventsTimeoutHandle);
                this.fetchEventsTimeoutHandle = undefined;
            }
            this.events = [];
            this.allEventsSubject.next(this.events);
            this.latestTimerUpdate = undefined;

            // Live events are only enabled for real student exams, not for instructor test runs.
            // Test runs are short-lived instructor-only dry runs where live event delivery is
            // not needed (the instructor is both sender and receiver).
            if (studentExam && !studentExam.testRun) {
                this.studentExamId = studentExam.id;
                this.examId = studentExam.exam?.id;
                this.courseId = studentExam.exam?.course?.id;

                if (!this.studentExamId || !this.examId || !this.courseId) {
                    throw new Error('ExamParticipationLiveEventsService: Received invalid values for student exam id, exam id or course id');
                }

                // Restore previously acknowledged events from localStorage so we don't
                // re-show events the user has already dismissed in a prior page load.
                this.lastAcknowledgedEventStatus = this.getLastAcknowledgedEventOfStudentExam();

                // Step 1: Subscribe to the WebSocket topics immediately.
                // RxStomp registers the watched topics as soon as STOMP is connected.
                // Previously, both the subscription and the REST fetch were
                // delayed by 5 seconds, which created a window where events were silently lost.
                this.subscribeToExamLiveEvents();

                // Step 2: After a short delay, fetch all historical events from the REST endpoint.
                // This catches any events that were created before the WebSocket subscription
                // became active (e.g., an announcement made seconds before the student loaded
                // the page). The 2-second delay is intentional: it spreads the HTTP requests
                // across time when hundreds of students start the exam simultaneously, reducing
                // peak load on the server. If the first STOMP connection is still pending when this fetch runs,
                // the connection handler above backfills once that connection is ready.
                this.fetchEventsTimeoutHandle = setTimeout(() => {
                    this.fetchEventsTimeoutHandle = undefined;
                    this.fetchPreviousExamEvents();
                }, 2000);
            } else {
                // Prevent reconnects from fetching history after leaving the exam or entering a test run.
                this.studentExamId = undefined;
                this.examId = undefined;
                this.courseId = undefined;
                this.studentExam = undefined;
            }
        });
    }

    /**
     * Stops handling live events of the current student exam, e.g. when the student leaves the exam. Without this, the reconnection
     * handler above would keep fetching the events of an exam that is no longer displayed on every websocket reconnect.
     * Loading a student exam again initializes the service anew.
     */
    public reset() {
        this.pendingTimerReconciliation = undefined;
        this.lastAcknowledgedEventStatus = undefined;
        this.unsubscribeFromExamLiveEvents();
        if (this.fetchEventsTimeoutHandle) {
            clearTimeout(this.fetchEventsTimeoutHandle);
            this.fetchEventsTimeoutHandle = undefined;
        }
        this.events = [];
        this.studentExamId = undefined;
        this.examId = undefined;
        this.courseId = undefined;
        this.studentExam = undefined;
        this.allEventsSubject.next([]);
    }

    /** Resolves a timing change delivered while the conduction request was in flight. */
    public reconcileWorkingTime(studentExamId: number, snapshotDeadline: dayjs.Dayjs, applyConfirmed: (event?: WorkingTimeUpdateEvent) => void): void {
        if (studentExamId !== this.studentExamId) {
            return;
        }
        this.pendingTimerReconciliation = { snapshotDeadline, applyConfirmed };
        if (this.fetchEventsTimeoutHandle) {
            clearTimeout(this.fetchEventsTimeoutHandle);
            this.fetchEventsTimeoutHandle = undefined;
        }
        this.fetchPreviousExamEvents();
    }

    /**
     * Marks an event as acknowledged, either by the system (automatic processing) or by the user
     * (explicit dismissal in the UI). The acknowledgement is persisted to localStorage so it
     * survives page reloads. Two independent timestamps are tracked per event:
     *   - system: set when the event was auto-processed (e.g., working time updated in the timer)
     *   - user: set when the user explicitly dismissed the event notification
     *
     * @param event  the event to acknowledge
     * @param byUser true if the user explicitly dismissed it, false if the system auto-processed it
     */
    public acknowledgeEvent(event: ExamLiveEvent, byUser: boolean) {
        if (!this.lastAcknowledgedEventStatus) {
            this.lastAcknowledgedEventStatus = {
                lastChange: -1,
                acknowledgedEvents: {},
            };
        }

        const nowUnix = dayjs().unix();
        const eventAcknowledgement = this.lastAcknowledgedEventStatus.acknowledgedEvents[String(event.id)] || { system: 0, user: 0 };

        if (byUser) {
            eventAcknowledgement.user = nowUnix;
        } else {
            eventAcknowledgement.system = nowUnix;
        }

        this.lastAcknowledgedEventStatus.acknowledgedEvents[String(event.id)] = eventAcknowledgement;
        this.lastAcknowledgedEventStatus.lastChange = nowUnix;

        // Update the in-memory timestamp on the event object so UI components can react immediately
        this.setEventAcknowledgeTimestamps(event);

        // Persist to localStorage so acknowledgements survive page reloads
        this.storeLastAcknowledgedEventsOfStudentExam();
    }

    /**
     * Subscribes to both WebSocket topics for the current student exam:
     *   - Student-specific channel: receives working time updates, problem statement changes,
     *     and attendance checks targeted at this particular student exam.
     *   - Exam-wide channel: receives announcements broadcast to all students in the exam.
     *
     * Each incoming message is routed through receiveExamLiveEvent() for deduplication and
     * distribution to the event subjects.
     */
    private subscribeToExamLiveEvents() {
        this.currentWebsocketChannels = [`/topic/exam-participation/studentExam/${this.studentExamId}/events`, `/topic/exam-participation/exam/${this.examId}/events`];
        this.currentWebsocketReceiveSubscriptions = this.currentWebsocketChannels.map((channel) => {
            return this.websocketService.subscribe<ExamLiveEvent>(channel).subscribe((event: ExamLiveEvent) => this.receiveExamLiveEvent(event));
        });
    }

    /**
     * Processes a single incoming exam live event (from WebSocket).
     * Deduplicates against the in-memory events array by event ID, converts the server
     * date format, and pushes the event to both the system and user subjects so that
     * all active observers (working time handler, problem statement handler, event overlay)
     * are notified.
     */
    private receiveExamLiveEvent(event: ExamLiveEvent) {
        // Skip if we already have this event (e.g., from a prior REST fetch or duplicate WS delivery)
        if (this.events.some((e) => e.id === event.id)) {
            return;
        }

        this.convertEventDatesFromServer(event);
        if (event.eventType === ExamLiveEventType.WORKING_TIME_UPDATE) {
            const update = event as WorkingTimeUpdateEvent;
            const wasWriting = this.isWritingWindowOpen(this.latestWorkingTimeChange) && (!this.studentExam?.ended || !!this.latestWorkingTimeChange);
            const mightReopen = !wasWriting && this.isWritingWindowOpen(update);
            if (!this.latestTimerUpdate || update.id > this.latestTimerUpdate.id) {
                this.latestTimerUpdate = update;
                this.timerUpdateApplies = !mightReopen;
            }
            if (!this.latestWorkingTimeChange || update.id > this.latestWorkingTimeChange.id) {
                if (wasWriting) {
                    if (!this.isScheduleOnlyWorkingTimeUpdate(update)) {
                        this.latestWorkingTimePromptId = update.id;
                    } else if (this.latestWorkingTimeChange?.newWorkingTime !== update.newWorkingTime) {
                        this.latestWorkingTimePromptId = undefined;
                    }
                    this.latestWorkingTimeChange = update;
                } else if (mightReopen && !this.fetchEventsTimeoutHandle) {
                    // Only a change that might reopen an expired attempt needs verification against the persisted deadline.
                    // The delayed initial history request already performs this check when it is still pending.
                    this.fetchPreviousExamEvents();
                }
            }
        }
        event.user = this.studentExam?.user;

        // Add to the front of the array (newest first) and notify all observers
        this.events.unshift(event);
        this.deliverEvent(event);
        this.allEventsSubject.next(this.events);
    }

    /**
     * Converts the server date format on an incoming event. Besides {@link ExamLiveEvent.createdDate}, working time
     * update events also carry the exam's new start and end date, which the pre-start countdown and content visibility
     * depend on, so those are converted here too.
     */
    private convertEventDatesFromServer(event: ExamLiveEvent): void {
        event.createdDate = convertDateFromServer(event.createdDate)!;
        if (event.eventType === ExamLiveEventType.WORKING_TIME_UPDATE) {
            const workingTimeEvent = event as WorkingTimeUpdateEvent;
            // The dates are optional (see the type); convert them only when present and keep undefined otherwise.
            workingTimeEvent.newStartDate = convertDateFromServer(workingTimeEvent.newStartDate);
            workingTimeEvent.newEndDate = convertDateFromServer(workingTimeEvent.newEndDate);
        }
    }

    /**
     * Converts an event of the REST response into the event the client works with, with dayjs dates. An event of an unknown
     * type is skipped: a newer server can send a type that this client does not know yet.
     */
    private toExamLiveEvent(event: StudentExamGetExamLiveEvents200ResponseInner): ExamLiveEvent[] {
        const { id, createdDate, eventType, ...fields } = event;
        const type = Object.values(ExamLiveEventType).find((known) => known === eventType);
        if (type === undefined) {
            return [];
        }
        const converted = hydrate({ id, createdDate: dayjs(createdDate), eventType: type }, fields);
        if ('newStartDate' in event) {
            // The dates are optional (see WorkingTimeUpdateEvent); convert them only when present and keep undefined otherwise.
            return [hydrate(converted, { newStartDate: convertDateStringFromServer(event.newStartDate), newEndDate: convertDateStringFromServer(event.newEndDate) })];
        }
        return [converted];
    }

    /**
     * Tears down WebSocket subscriptions for the current student exam.
     * Called when switching to a different student exam or during cleanup.
     */
    private unsubscribeFromExamLiveEvents() {
        this.currentWebsocketReceiveSubscriptions?.forEach((subscription) => subscription.unsubscribe());
        this.currentWebsocketReceiveSubscriptions = undefined;

        this.currentWebsocketChannels = undefined;
    }

    /**
     * Fetches all persisted events for the current student exam from the REST endpoint
     * (GET /api/exam/courses/{courseId}/exams/{examId}/student-exams/live-events).
     *
     * The server query returns both exam-wide events (studentExamId IS NULL) and
     * student-specific events (studentExamId = this student's exam), covering all four
     * event types: announcements, working time updates, problem statement updates,
     * and attendance checks.
     *
     * IMPORTANT: This method merges fetched events into the existing in-memory array
     * rather than replacing it. This is critical because WebSocket events may have arrived
     * between the moment the HTTP request was sent and the moment the response came back.
     * A naive overwrite (this.events = fetchedEvents) would silently discard those
     * WebSocket-delivered events, causing intermittent event loss.
     *
     * After merging, all events are replayed through the system and user subjects so that
     * observers can process any events they missed (e.g., if a subscriber was created after
     * the WebSocket message was already emitted).
     */
    private fetchPreviousExamEvents() {
        // Capture the current student exam ID at request time so we can discard the response
        // if the user has since navigated to a different exam (prevents stale event contamination).
        const requestStudentExamId = this.studentExamId;
        const { courseId, examId } = this;
        if (requestStudentExamId === undefined || courseId === undefined || examId === undefined) {
            return;
        }
        const version = ++this.historyRequestVersion;
        this.activeHistoryRequestVersion = version;
        this.studentExamApi
            .getExamLiveEvents(courseId, examId, requestStudentExamId)
            .pipe(
                retry({
                    count: 1,
                    delay: (error: HttpErrorResponse) => {
                        if (version !== this.historyRequestVersion || requestStudentExamId !== this.studentExamId) {
                            return EMPTY;
                        }
                        return error.status === 0 || error.status >= 500 ? of(null) : throwError(() => error);
                    },
                }),
                finalize(() => {
                    if (this.activeHistoryRequestVersion === version) {
                        this.activeHistoryRequestVersion = undefined;
                    }
                }),
            )
            .subscribe((response) => {
                // Practice exams have multiple attempts. Verify the response identity before delivering any of its events.
                const responseStudentExamId = response.headers.get('X-Artemis-Student-Exam-Id');
                if (this.studentExamId !== requestStudentExamId || (responseStudentExamId !== null && responseStudentExamId !== String(requestStudentExamId))) {
                    return;
                }
                const fetchedEvents = (response.body ?? []).flatMap((event) => this.toExamLiveEvent(event));
                // The history endpoint orders events by descending ID.
                const latest = fetchedEvents.find((event): event is WorkingTimeUpdateEvent => event.eventType === ExamLiveEventType.WORKING_TIME_UPDATE);
                if (version === this.historyRequestVersion) {
                    if (responseStudentExamId !== null) {
                        const deadline = response.headers.get('X-Artemis-Individual-End');
                        this.historyDeadline = deadline ? dayjs(deadline) : null;
                        if (!this.historyDeadline || !this.latestWorkingTimeChange || (latest && latest.id >= this.latestWorkingTimeChange.id)) {
                            this.latestWorkingTimeChange = latest && this.historyDeadline && this.historyConfirmsUpdate(latest, this.historyDeadline) ? latest : undefined;
                            this.latestWorkingTimePromptId = this.findWorkingTimePromptId(fetchedEvents, this.latestWorkingTimeChange?.newWorkingTime);
                        }
                    } else if (this.historyDeadline === undefined && !this.latestWorkingTimeChange) {
                        // Older servers omit the deadline. Only use history that agrees with the loaded attempt and has not been overtaken by a socket event.
                        const matchesAttempt = latest && !this.studentExam?.ended && latest.newWorkingTime === this.studentExam?.workingTime;
                        this.latestWorkingTimePromptId =
                            matchesAttempt && (!this.latestTimerUpdate || latest.id >= this.latestTimerUpdate.id)
                                ? this.findWorkingTimePromptId(fetchedEvents, latest.newWorkingTime)
                                : undefined;
                    }
                    if (latest) {
                        this.reconcileTimerUpdate(latest, responseStudentExamId === null ? undefined : this.historyDeadline);
                    }
                }

                // Build a set of IDs already present in the in-memory array (from WebSocket delivery)
                // and only add events from the REST response that we don't already have.
                const existingIds = new Set(this.events.map((e) => e.id));
                const newEvents = fetchedEvents.filter((e) => !existingIds.has(e.id));
                this.events = [...this.events, ...newEvents];
                // Sort newest-first for consistent display order, since WebSocket events (unshifted)
                // and REST events (appended) may interleave in unpredictable order.
                this.events.sort((a, b) => b.createdDate.valueOf() - a.createdDate.valueOf());

                // Replay all events through both subjects. Observers that have already seen an event
                // (via prior WebSocket delivery) will ignore the duplicate thanks to the distinct()
                // operator in their pipe. Observers that were created after the initial WebSocket
                // emission (e.g., the working time subscriber set up during exam initialization)
                // will now receive and process the event for the first time.
                this.replayEvents();

                if (version === this.historyRequestVersion && this.pendingTimerReconciliation) {
                    const { snapshotDeadline, applyConfirmed } = this.pendingTimerReconciliation;
                    this.pendingTimerReconciliation = undefined;
                    // A newer socket update already drives the countdown. Only settle this conflict using history
                    // which includes that update and an authoritative deadline for this attempt.
                    if (responseStudentExamId !== null && this.historyDeadline && (!this.latestTimerUpdate || (latest && latest.id >= this.latestTimerUpdate.id))) {
                        if (latest && this.timerUpdateApplies) {
                            applyConfirmed(latest);
                        } else if (snapshotDeadline.isSame(this.historyDeadline)) {
                            applyConfirmed();
                        }
                    }
                }
                this.allEventsSubject.next(this.events);
            });
    }

    /**
     * Re-emits every event in the in-memory array through both the system and user subjects.
     * This is used after fetching historical events and when a new observer subscribes
     * (triggered via setTimeout in observeNewEventsAsSystem/AsUser).
     *
     * Callers rely on the distinct(event => event.id) operator in the observer pipes to
     * prevent double-processing — replaying is safe even if the observer has already seen
     * some of these events.
     */
    private replayEvents() {
        this.events.forEach((event) => this.deliverEvent(event));
    }

    private deliverEvent(event: ExamLiveEvent) {
        this.applyingSystemEvent = true;
        try {
            this.newSystemEventSubject.next(event);
        } finally {
            this.applyingSystemEvent = false;
        }
        this.newUserEventSubject.next(event);
    }

    /**
     * Persists the current acknowledgement state for this student exam to localStorage.
     * The storage format is a JSON map keyed by studentExamId, allowing acknowledgement
     * tracking for multiple exams on the same browser.
     */
    private storeLastAcknowledgedEventsOfStudentExam() {
        const examLastAcknowledgedEvents = this.loadAcknowledgedEventsMapFromLocalStorage();
        examLastAcknowledgedEvents[String(this.studentExamId!)] = this.lastAcknowledgedEventStatus!;
        this.localStorageService.store(EVENT_ACKNOWLEDGEMENT_LOCAL_STORAGE_KEY, JSON.stringify(examLastAcknowledgedEvents));
    }

    /**
     * Loads the full acknowledgement map from localStorage. Returns an empty object
     * if nothing is stored yet. The map is keyed by studentExamId (as a string).
     */
    private loadAcknowledgedEventsMapFromLocalStorage(): { [studentExamId: string]: StudentExamAcknowledgedEvents } {
        const fromStorage = this.localStorageService.retrieve<string>(EVENT_ACKNOWLEDGEMENT_LOCAL_STORAGE_KEY);
        return fromStorage ? parseJson<{ [studentExamId: string]: StudentExamAcknowledgedEvents }>(fromStorage) : {};
    }

    /**
     * Returns the stored acknowledgement state for the current student exam, or undefined
     * if no acknowledgements have been recorded yet (first visit).
     */
    private getLastAcknowledgedEventOfStudentExam(): StudentExamAcknowledgedEvents | undefined {
        const examLastAcknowledgedEventMap = this.loadAcknowledgedEventsMapFromLocalStorage();
        return examLastAcknowledgedEventMap[this.studentExamId!];
    }

    /**
     * Housekeeping: removes acknowledgement entries older than 24 hours from localStorage.
     * This prevents unbounded growth of the stored JSON over time. Called once in the
     * constructor (on service initialization).
     */
    private clearOldAcknowledgement() {
        const examLastAcknowledgedEvent = this.loadAcknowledgedEventsMapFromLocalStorage();
        const yesterday = dayjs().subtract(1, 'day').unix();
        for (const studentExamId in examLastAcknowledgedEvent) {
            if (examLastAcknowledgedEvent[studentExamId].lastChange < yesterday) {
                delete examLastAcknowledgedEvent[studentExamId];
            }
        }
        this.localStorageService.store(EVENT_ACKNOWLEDGEMENT_LOCAL_STORAGE_KEY, JSON.stringify(examLastAcknowledgedEvent));
    }

    /**
     * Returns an observable that emits events intended for system-level processing (e.g.,
     * ExamParticipationComponent subscribes to WORKING_TIME_UPDATE events to update the
     * exam timer, and to PROBLEM_STATEMENT_UPDATE events to refresh exercise content).
     *
     * The pipe applies three stages:
     *   1. filter — drops events that have already been system-acknowledged (from localStorage)
     *      and events whose type doesn't match the requested eventTypes filter.
     *   2. tap — attaches the stored acknowledgement timestamps to the event object so
     *      downstream consumers can inspect when it was last processed.
     *   3. distinct — ensures each event ID is emitted at most once through this pipe,
     *      even when replayEvents() re-emits all events. This is distinct() (not
     *      distinctUntilChanged), so it maintains a permanent set of seen IDs for the
     *      lifetime of the subscription. Each call to observeNewEventsAsSystem() creates
     *      a fresh pipe with a fresh distinct set.
     *
     * After creating the observable, a microtask-deferred replayEvents() is scheduled.
     * This ensures that events already in memory (from a prior WebSocket delivery or
     * REST fetch) are immediately delivered to the new subscriber.
     *
     * @param eventTypes optional filter — if provided, only events of these types are emitted
     */
    public observeNewEventsAsSystem(eventTypes: ExamLiveEventType[] = []): Observable<ExamLiveEvent> {
        const observable = this.newSystemEventSubject.asObservable().pipe(
            filter(
                (event: ExamLiveEvent) =>
                    !this.lastAcknowledgedEventStatus?.acknowledgedEvents[String(event.id)]?.system && (eventTypes.length === 0 || eventTypes.includes(event.eventType)),
            ),
            // Replaying history after a socket update must not roll the timer back to an earlier duration or schedule.
            filter((event) => event.eventType !== ExamLiveEventType.WORKING_TIME_UPDATE || (this.timerUpdateApplies && event.id === this.latestTimerUpdate?.id)),
            tap((event: ExamLiveEvent) => this.setEventAcknowledgeTimestamps(event)),
            distinct((event) => event.id),
        );
        // Schedule a replay after the current call stack completes (via setTimeout/macrotask)
        // so the caller can subscribe to the returned observable before events start flowing.
        // Without this, events already in memory would not reach a subscriber that was just created.
        setTimeout(() => this.replayEvents());
        return observable;
    }

    /**
     * A working time update whose working time did not actually change only carries a schedule (start/end date)
     * update for the system countdown handler. It must not be surfaced to the user as a "working time changed"
     * notification, so it is filtered out of the user-facing observers below.
     */
    private isScheduleOnlyWorkingTimeUpdate(event: ExamLiveEvent): boolean {
        return event.eventType === ExamLiveEventType.WORKING_TIME_UPDATE && (event as WorkingTimeUpdateEvent).oldWorkingTime === (event as WorkingTimeUpdateEvent).newWorkingTime;
    }

    private findWorkingTimePromptId(events: ExamLiveEvent[], workingTime: number | undefined): number | undefined {
        // History is newest first. Schedule-only updates can confirm the timer but never need acknowledgment.
        const change = events.find(
            (event): event is WorkingTimeUpdateEvent => event.eventType === ExamLiveEventType.WORKING_TIME_UPDATE && !this.isScheduleOnlyWorkingTimeUpdate(event),
        );
        return change && change.newWorkingTime === workingTime ? change.id : undefined;
    }

    private reconcileTimerUpdate(latest: WorkingTimeUpdateEvent, deadline: dayjs.Dayjs | null | undefined): void {
        // A legacy response cannot settle a disagreement between a retained event and the loaded timer.
        if (deadline === undefined && this.latestTimerUpdate && !this.timerUpdateApplies && latest.newWorkingTime !== this.studentExam?.workingTime) {
            return;
        }
        if (!this.latestTimerUpdate || latest.id >= this.latestTimerUpdate.id) {
            this.latestTimerUpdate = latest;
            // Pre-start attempts and older servers have no deadline header, but their schedule still drives the cover.
            this.timerUpdateApplies = deadline
                ? this.historyConfirmsUpdate(latest, deadline)
                : deadline === undefined || (!this.studentExam?.started && !this.studentExam?.submitted);
        } else if (!this.timerUpdateApplies && deadline && this.isScheduleOnlyWorkingTimeUpdate(this.latestTimerUpdate)) {
            // A newer socket schedule can arrive in flight without changing the duration or deadline that history confirms.
            this.timerUpdateApplies = this.historyConfirmsUpdate(latest, deadline) && this.historyConfirmsUpdate(this.latestTimerUpdate, deadline);
        }
    }

    private historyConfirmsUpdate(update: WorkingTimeUpdateEvent, deadline: dayjs.Dayjs): boolean {
        const start = this.individualStart(update);
        if (!start?.add(update.newWorkingTime, 'seconds').isSame(deadline)) {
            return false;
        }
        // Socket events can arrive after the server snapshots history but before its response reaches the browser.
        return !this.events.some((event) => {
            if (event.id <= update.id || event.eventType !== ExamLiveEventType.WORKING_TIME_UPDATE) {
                return false;
            }
            const newer = event as WorkingTimeUpdateEvent;
            return !this.isScheduleOnlyWorkingTimeUpdate(newer) || newer.newWorkingTime !== update.newWorkingTime || (!!newer.newStartDate && !newer.newStartDate.isSame(start));
        });
    }

    private individualStart(update?: WorkingTimeUpdateEvent): dayjs.Dayjs | undefined {
        const studentExam = this.studentExam;
        const exam = studentExam?.exam;
        if (!exam) {
            return undefined;
        }
        const sessionEnd = practiceExamSupervisedSessionEndDate(exam);
        const sharedStart = isRealExam(exam) || (sessionEnd && studentExam.startedDate?.isBefore(sessionEnd));
        return sharedStart ? (update?.newStartDate ?? exam.startDate) : studentExam.startedDate;
    }

    private isWritingWindowOpen(update?: WorkingTimeUpdateEvent, eventDate?: dayjs.Dayjs): boolean {
        const start = this.individualStart(update);
        const workingTime = update?.newWorkingTime ?? this.studentExam?.workingTime;
        if (!this.studentExam?.started || this.studentExam.submitted || this.historyDeadline === null || !start || workingTime === undefined) {
            return false;
        }
        // Practice check-in can start the personal timer up to five minutes before the cover releases the exercises.
        const scheduledStart = update?.newStartDate ?? this.studentExam.exam?.startDate;
        const writingStart = scheduledStart?.isAfter(start) ? scheduledStart : start;
        const now = this.serverDateService.now();
        return (
            !eventDate?.isBefore(writingStart) &&
            !now.isBefore(writingStart) &&
            now.isBefore(start.add(workingTime, 'seconds')) &&
            (!!update || !this.historyDeadline || now.isBefore(this.historyDeadline))
        );
    }

    /**
     * Returns an observable that emits events intended for user-facing notification
     * (e.g., the exam live events overlay that shows announcements and attendance checks).
     *
     * Similar to observeNewEventsAsSystem() but with an additional filter:
     *   - Problem statement updates created before the exam start date are suppressed,
     *     because instructors may update problem statements during the preparation phase
     *     and students should not see stale pre-exam notifications.
     *   - Working time changes need acknowledgment only during the student’s own attempt. Real changes remain in history.
     *   - Schedule-only working time updates (working time unchanged) are suppressed; they only drive the countdown.
     *
     * @param eventTypes    optional filter for specific event types
     * @param examStartDate the exam's official start date, used to suppress pre-exam events. Pass a getter (e.g. a
     *                      signal) rather than a snapshot so that a live schedule change (postponed start) is honoured:
     *                      the filter reads the current start date at emission time.
     */
    public observeNewEventsAsUser(eventTypes: ExamLiveEventType[] = [], examStartDate: dayjs.Dayjs | (() => dayjs.Dayjs | undefined)): Observable<ExamLiveEvent> {
        const resolveExamStartDate = () => (typeof examStartDate === 'function' ? examStartDate() : examStartDate);
        const observable = this.newUserEventSubject.asObservable().pipe(
            filter(
                (event: ExamLiveEvent) =>
                    !this.lastAcknowledgedEventStatus?.acknowledgedEvents[String(event.id)]?.user &&
                    (eventTypes.length === 0 || eventTypes.includes(event.eventType)) &&
                    // Suppress problem statement updates that were created before the exam started, as these reflect
                    // instructor preparation, not live exam changes. Resolved per emission so a postponed start keeps a
                    // problem statement update created between the old and new start hidden until the new start.
                    !(event.eventType === ExamLiveEventType.PROBLEM_STATEMENT_UPDATE && event.createdDate.isBefore(resolveExamStartDate())) &&
                    // Suppress schedule-only working time updates (working time unchanged); they only drive the countdown
                    !this.isScheduleOnlyWorkingTimeUpdate(event) &&
                    // Reloading a reopened attempt must not turn a superseded change back into a prompt.
                    (event.eventType !== ExamLiveEventType.WORKING_TIME_UPDATE ||
                        (event.id === this.latestWorkingTimePromptId && this.isWritingWindowOpen(this.latestWorkingTimeChange, event.createdDate))),
            ),
            tap((event: ExamLiveEvent) => this.setEventAcknowledgeTimestamps(event)),
            distinct((event) => event.id),
        );
        setTimeout(() => this.replayEvents());
        return observable;
    }

    /**
     * Returns an observable that emits the complete list of events whenever the list changes.
     * Unlike the system/user observers above, this emits arrays (not individual events) and
     * does not use distinct() — it always delivers the latest snapshot. Used by the events
     * overlay component to render the full event history.
     *
     * @param eventTypes optional filter — if provided, only events of these types are included
     */
    public observeAllEvents(eventTypes: ExamLiveEventType[] = []): Observable<ExamLiveEvent[]> {
        return this.allEventsSubject.asObservable().pipe(
            map((events: ExamLiveEvent[]) =>
                // Also drop schedule-only working time updates so the history overlay does not show a no-op "working time changed" entry.
                events.filter((event) => (eventTypes.length === 0 || eventTypes.includes(event.eventType)) && !this.isScheduleOnlyWorkingTimeUpdate(event)),
            ),
            tap((events: ExamLiveEvent[]) => events.forEach((event) => this.setEventAcknowledgeTimestamps(event))),
        );
    }

    /**
     * Hydrates the acknowledgeTimestamps field on an event object from the localStorage-backed
     * acknowledgement state. This allows UI components to check whether an event has been
     * acknowledged without directly querying localStorage.
     */
    private setEventAcknowledgeTimestamps(event: ExamLiveEvent) {
        const unixTimestamps = this.lastAcknowledgedEventStatus?.acknowledgedEvents[String(event.id)];
        if (!unixTimestamps) {
            return;
        }
        event.acknowledgeTimestamps = {
            system: unixTimestamps.system > 0 ? dayjs.unix(unixTimestamps.system) : undefined,
            user: unixTimestamps.user > 0 ? dayjs.unix(unixTimestamps.user) : undefined,
        };
    }
}
