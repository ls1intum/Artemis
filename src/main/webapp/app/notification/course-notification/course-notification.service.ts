import { OnDestroy, Service, inject } from '@angular/core';
import { faComments } from '@fortawesome/free-solid-svg-icons/faComments';
import { faPersonChalkboard } from '@fortawesome/free-solid-svg-icons/faPersonChalkboard';
import { faRectangleList } from '@fortawesome/free-solid-svg-icons/faRectangleList';
import { faRobot } from '@fortawesome/free-solid-svg-icons/faRobot';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { faWandMagicSparkles } from '@fortawesome/free-solid-svg-icons/faWandMagicSparkles';
import dayjs from 'dayjs/esm';
import { CourseNotification } from 'app/notification/shared/entities/course-notification/course-notification';
import { BehaviorSubject, Observable, Subscription, of, tap } from 'rxjs';
import { CourseNotificationInfo } from 'app/openapi/model/course-notification-info';
import { CourseNotificationPage } from 'app/openapi/model/course-notification-page';
import { CourseNotificationViewingStatus } from 'app/notification/shared/entities/course-notification/course-notification-viewing-status';
import { CourseNotificationChannel } from 'app/notification/shared/entities/course-notification/course-notification-channel';
import { CourseNotificationApi } from 'app/openapi/api/course-notification-api';
import { UserCourseNotificationStatusApi } from 'app/openapi/api/user-course-notification-status-api';
import { UserCourseNotificationStatusUpdateRequest } from 'app/openapi/model/user-course-notification-status-update-request';
import { AccountService } from 'app/core/auth/account.service';
import { deepClone } from 'app/foundation/util/deep-clone.util';

/**
 * Service for managing course notifications.
 * Handles fetching, storing, updating, and tracking notification data for courses.
 * Provides observables for notification counts and content.
 */
@Service()
export class CourseNotificationService implements OnDestroy {
    private api = inject(CourseNotificationApi);
    private statusApi = inject(UserCourseNotificationStatusApi);
    private readonly accountService = inject(AccountService);

    public static readonly NOTIFICATION_TYPE_ICON_MAP = {
        newPostNotification: faComments,
        newAnswerNotification: faComments,
        newMentionNotification: faComments,
        newAnnouncementNotification: faComments,
        newExerciseNotification: faRectangleList,
        exerciseOpenForPracticeNotification: faRectangleList,
        exerciseAssessedNotification: faRectangleList,
        exerciseUpdatedNotification: faRectangleList,
        quizExerciseStartedNotification: faRectangleList,
        attachmentChangedNotification: faRectangleList,
        newManualFeedbackRequestNotification: faRectangleList,
        channelDeletedNotification: faComments,
        addedToChannelNotification: faComments,
        removedFromChannelNotification: faComments,
        duplicateTestCaseNotification: faTriangleExclamation,
        newCpcPlagiarismCaseNotification: faRectangleList,
        newPlagiarismCaseNotification: faRectangleList,
        programmingBuildRunUpdateNotification: faRectangleList,
        programmingTestCasesChangedNotification: faRectangleList,
        plagiarismCaseVerdictNotification: faRectangleList,
        tutorialGroupAssignedNotification: faPersonChalkboard,
        tutorialGroupUnassignedNotification: faPersonChalkboard,
        registeredToTutorialGroupNotification: faPersonChalkboard,
        deregisteredFromTutorialGroupNotification: faPersonChalkboard,
        tutorialGroupDeletedNotification: faPersonChalkboard,
        tutorialGroupSessionCancelledNotification: faPersonChalkboard,
        tutorialGroupSessionReactivatedNotification: faPersonChalkboard,
        irisResponseNeedsReviewNotification: faComments,
        irisResponseNotification: faRobot,
        atlasCompetencyUpdateNotification: faWandMagicSparkles,
    };

    public static readonly DISABLE_NOTIFICATION_CHANNEL_TYPES: Record<string, Array<CourseNotificationChannel>> = {
        newPostNotification: [CourseNotificationChannel.EMAIL],
        newAnswerNotification: [CourseNotificationChannel.EMAIL],
        newMentionNotification: [],
        newAnnouncementNotification: [],
        newExerciseNotification: [],
        exerciseOpenForPracticeNotification: [],
        exerciseAssessedNotification: [],
        exerciseUpdatedNotification: [CourseNotificationChannel.EMAIL],
        quizExerciseStartedNotification: [CourseNotificationChannel.EMAIL],
        attachmentChangedNotification: [CourseNotificationChannel.EMAIL],
        newManualFeedbackRequestNotification: [CourseNotificationChannel.EMAIL],
        channelDeletedNotification: [CourseNotificationChannel.EMAIL],
        addedToChannelNotification: [CourseNotificationChannel.EMAIL],
        removedFromChannelNotification: [CourseNotificationChannel.EMAIL],
        duplicateTestCaseNotification: [],
        newCpcPlagiarismCaseNotification: [],
        newPlagiarismCaseNotification: [],
        programmingBuildRunUpdateNotification: [CourseNotificationChannel.EMAIL],
        programmingTestCasesChangedNotification: [CourseNotificationChannel.EMAIL],
        plagiarismCaseVerdictNotification: [],
        tutorialGroupAssignedNotification: [],
        tutorialGroupUnassignedNotification: [],
        registeredToTutorialGroupNotification: [],
        deregisteredFromTutorialGroupNotification: [],
        tutorialGroupDeletedNotification: [],
        tutorialGroupSessionCancelledNotification: [],
        tutorialGroupSessionReactivatedNotification: [],
        // Server only supports the WEBAPP channel for this notification (see IrisResponseNeedsReviewNotification#getSupportedChannels).
        irisResponseNeedsReviewNotification: [CourseNotificationChannel.EMAIL, CourseNotificationChannel.PUSH],
        // Iris responses are delivered to the native app via push only; email and webapp are unsupported (see IrisResponseNotification.getSupportedChannels).
        irisResponseNotification: [CourseNotificationChannel.EMAIL, CourseNotificationChannel.WEBAPP],
        // Server only supports the EMAIL channel for this notification (see AtlasCompetencyUpdateNotification#getSupportedChannels).
        atlasCompetencyUpdateNotification: [CourseNotificationChannel.WEBAPP, CourseNotificationChannel.PUSH],
    };

    // Notification types that only concern course instructors; their setting cards are hidden from everyone else.
    public static readonly INSTRUCTOR_ONLY_NOTIFICATION_TYPES: ReadonlyArray<string> = ['atlasCompetencyUpdateNotification'];

    // Parameter keys that should be rendered as markdown
    public static readonly NOTIFICATION_MARKDOWN_PARAMETERS = ['postMarkdownContent', 'replyMarkdownContent'];

    // Parameter key of the message an editor wrote for students. It is plain text, so it is rendered literally and never
    // as markup, and a notification carrying it is shown with the `contentWithNotificationText` translation of its type.
    public static readonly NOTIFICATION_TEXT_PARAMETER = 'notificationText';

    public readonly pageSize = 10;

    private courseNotificationMap: Record<number, CourseNotification[]> = {};
    private courseNotificationPageMap: Record<number, boolean> = {};
    // Entries the server could not rebuild. They are not shown, but they take up a place on the pages of the server.
    private unreadableNotificationCountMap: Record<number, number> = {};
    private notificationSubject = new BehaviorSubject<Record<number, CourseNotification[]>>({});
    private courseNotificationCountMap: Record<number, number> = {};
    private notificationCountSubject = new BehaviorSubject<Record<number, number>>({});
    private cachedNotificationInfo: CourseNotificationInfo | null = null;

    public notificationCount$: Observable<Record<number, number>> = this.notificationCountSubject.asObservable();
    public notifications$: Observable<Record<number, CourseNotification[]>> = this.notificationSubject.asObservable();

    private stateGeneration = 0;
    private currentUserId?: number;
    private authenticationStateSubscription: Subscription;

    constructor() {
        this.notificationSubject.next(this.courseNotificationMap);
        this.notificationCountSubject.next(this.courseNotificationCountMap);
        this.currentUserId = this.accountService.userIdentity()?.id;
        this.authenticationStateSubscription = this.accountService.getAuthenticationState().subscribe((user) => {
            if (this.currentUserId !== user?.id) {
                this.currentUserId = user?.id;
                this.resetState();
            }
        });
    }

    ngOnDestroy(): void {
        this.authenticationStateSubscription?.unsubscribe();
    }

    /**
     * Clears all cached notifications, counts, page state, and the cached info response. Called on
     * logout / user change so the next user does not see the previous user's notifications. The
     * generation counter ensures that any pagination request still in flight at the time of reset
     * does not write its (now stale) results back into the cleared maps.
     */
    private resetState(): void {
        this.stateGeneration++;
        this.courseNotificationMap = {};
        this.courseNotificationPageMap = {};
        this.unreadableNotificationCountMap = {};
        this.courseNotificationCountMap = {};
        this.cachedNotificationInfo = null;
        this.notificationSubject.next(this.courseNotificationMap);
        this.notificationCountSubject.next(this.courseNotificationCountMap);
    }

    /**
     * Retrieves notification configuration information.
     *
     * @returns Observable with notification information
     */
    public getInfo(): Observable<CourseNotificationInfo> {
        if (this.cachedNotificationInfo) {
            return of(this.cachedNotificationInfo);
        }

        const generation = this.stateGeneration;
        // Otherwise, fetch from server and cache the result
        return this.api.getCourseNotificationInfo().pipe(
            tap((response) => {
                if (this.stateGeneration !== generation) return;
                if (response) {
                    this.cachedNotificationInfo = response;
                }
            }),
        );
    }

    /**
     * Fetches the next page of notifications for a course.
     * Updates the internal notification state and notifies subscribers.
     *
     * @param courseId - The ID of the course
     * @returns Boolean indicating if more pages are available
     */
    public getNextNotificationPage(courseId: number): boolean {
        if (this.courseNotificationPageMap[courseId]) {
            // We return false here in case we reached the final page, so that components can react accordingly.
            this.notifyNotificationSubscribers();
            return false;
        }

        if (!this.courseNotificationMap[courseId]) {
            this.courseNotificationMap[courseId] = [];
        }

        const page = Math.floor((this.courseNotificationMap[courseId].length + (this.unreadableNotificationCountMap[courseId] ?? 0)) / this.pageSize);
        const generation = this.stateGeneration;
        this.api.getCourseNotifications(courseId, page, this.pageSize).subscribe((pageResponse) => {
            if (this.stateGeneration !== generation) return;
            if (!pageResponse) {
                this.courseNotificationPageMap[courseId] = true;
                this.notifyNotificationSubscribers();
                return;
            }
            const response = this.convertPageFromServer(pageResponse);
            if (!response.content) {
                this.courseNotificationPageMap[courseId] = true;
                this.notifyNotificationSubscribers();
                return;
            }
            this.courseNotificationPageMap[courseId] = page + 1 >= response.totalPages;
            for (const notification of response.content) {
                this.addNotificationIfNotDuplicate(courseId, notification, false);
            }
            // Not a sum over the responses: after a notification was dismissed, the same page can be fetched again.
            const loadedEntryCount = page * this.pageSize + pageResponse.content!.length;
            this.unreadableNotificationCountMap[courseId] = loadedEntryCount - this.courseNotificationMap[courseId].length;
            this.notifyNotificationSubscribers();
        });

        return true;
    }

    /**
     * Updates the status of multiple notifications on the server.
     *
     * @param courseId - The ID of the course
     * @param notificationIds - Array of notification IDs to update
     * @param statusType - The new status to set
     */
    public setNotificationStatus(courseId: number, notificationIds: number[], statusType: CourseNotificationViewingStatus): void {
        const wireStatus: Record<CourseNotificationViewingStatus, UserCourseNotificationStatusUpdateRequest['statusType']> = {
            [CourseNotificationViewingStatus.UNSEEN]: 'UNSEEN',
            [CourseNotificationViewingStatus.SEEN]: 'SEEN',
            [CourseNotificationViewingStatus.ARCHIVED]: 'ARCHIVED',
        };
        this.statusApi.updateNotificationStatus(courseId, { notificationIds, statusType: wireStatus[statusType] }).subscribe();
    }

    /**
     * Marks notifications as seen on the server because the overview displayed them, not because the user acted on them.
     * Kept apart from {@link setNotificationStatus} so that the server's feature usage report can count the user's own
     * actions on notifications separately from this automatic update.
     *
     * @param courseId - The ID of the course
     * @param notificationIds - The IDs of the displayed notifications
     */
    public markDisplayedNotificationsAsSeen(courseId: number, notificationIds: number[]): void {
        this.statusApi.markDisplayedNotificationsAsSeen(courseId, { notificationIds }).subscribe();
    }

    /**
     * Archives all notifications for a course on the server.
     *
     * @param courseId - The ID of the course
     */
    public archiveAll(courseId: number): void {
        this.statusApi.archiveAll(courseId).subscribe();
    }

    /**
     * Clears all notifications for a course from the local state.
     * Updates count and notifies subscribers.
     *
     * @param courseId - The ID of the course
     */
    public archiveAllInMap(courseId: number): void {
        this.courseNotificationMap[courseId] = [];
        this.unreadableNotificationCountMap[courseId] = 0;
        this.updateNotificationCountMap(courseId, 0);
        this.notifyNotificationSubscribers();
    }

    /**
     * Updates the status of multiple notifications in the local state.
     *
     * @param courseId - The ID of the course
     * @param notificationIds - Array of notification IDs to update
     * @param statusType - The new status to set
     */
    public setNotificationStatusInMap(courseId: number, notificationIds: number[], statusType: CourseNotificationViewingStatus) {
        // This will set the notifications to seen in the user interface.
        for (let i = 0; i < this.courseNotificationMap[courseId].length; i++) {
            if (notificationIds.includes(this.courseNotificationMap[courseId][i].notificationId!)) {
                this.courseNotificationMap[courseId][i].status = statusType;
            }
        }

        this.notifyNotificationSubscribers();
    }

    /**
     * Adds a new notification to the local state.
     * Initializes course notification array if needed.
     *
     * @param courseId - The ID of the course
     * @param notification - The notification to add
     */
    public addNotification(courseId: number, notification: CourseNotification) {
        if (!this.courseNotificationMap[courseId]) {
            this.courseNotificationMap[courseId] = [];
        }
        const duplicate = this.addNotificationIfNotDuplicate(courseId, notification, true);

        if (!duplicate) {
            this.notifyNotificationSubscribers();
            this.incrementNotificationCount(courseId);
        }
    }

    /**
     * Removes a notification from the local state.
     * Updates count and notifies subscribers if found.
     *
     * @param courseId - The ID of the course
     * @param notification - The notification to remove
     */
    public removeNotificationFromMap(courseId: number, notification: CourseNotification) {
        if (!this.courseNotificationMap[courseId]) {
            return;
        }

        const index = this.courseNotificationMap[courseId].findIndex((existingNotification) => {
            return existingNotification.notificationId === notification.notificationId;
        });

        if (index != -1) {
            this.courseNotificationMap[courseId].splice(index, 1);
            this.notifyNotificationSubscribers();
            this.decreaseNotificationCountBy(courseId, 1);
        }
    }

    /**
     * Sets the notification count for a course.
     * Only updates if the count has changed.
     *
     * @param courseId - The ID of the course
     * @param count - The new notification count
     */
    public updateNotificationCountMap(courseId: number, count: number) {
        if (this.courseNotificationCountMap[courseId] === count) {
            return;
        }

        this.courseNotificationCountMap[courseId] = count;
        this.notifyCountSubscribers();
    }

    /**
     * Increments the notification count for a course by 1.
     * Initializes count if not already set.
     *
     * @param courseId - The ID of the course
     */
    public incrementNotificationCount(courseId: number) {
        if (this.courseNotificationCountMap[courseId] === undefined) {
            this.courseNotificationCountMap[courseId] = 0;
        }

        this.courseNotificationCountMap[courseId] = this.courseNotificationCountMap[courseId] + 1;
        this.notifyCountSubscribers();
    }

    /**
     * Decreases the notification count for a course.
     *
     * @param courseId - The ID of the course
     * @param count - The amount to decrease by
     */
    public decreaseNotificationCountBy(courseId: number, count: number) {
        if (this.courseNotificationCountMap[courseId] === undefined) {
            return;
        }

        this.courseNotificationCountMap[courseId] = this.courseNotificationCountMap[courseId] - count;
        this.notifyCountSubscribers();
    }

    /**
     * Notifies subscribers of changes to notification counts.
     * Creates a new object to ensure change detection.
     */
    private notifyCountSubscribers(): void {
        this.notificationCountSubject.next(deepClone(this.courseNotificationCountMap));
    }

    /**
     * Creates an Observable for the notification count of a specific course.
     *
     * @param courseId - The ID of the course
     * @returns Observable that emits the notification count for the course
     */
    public getNotificationCountForCourse$(courseId: number): Observable<number> {
        return new Observable<number>((observer) => {
            const subscription = this.notificationCount$.subscribe((map) => {
                observer.next(map[courseId] || 0);
            });

            return () => subscription.unsubscribe();
        });
    }

    /**
     * Notifies subscribers of changes to notifications.
     * Creates a new object to ensure change detection.
     */
    private notifyNotificationSubscribers(): void {
        // A new outer record so subscribers see a changed reference, with the per-course arrays carried over as they
        // are: consumers render the notifications with `track` by identity, so those objects must stay the same
        // instances across emissions.
        const notificationsByCourse: Record<number, CourseNotification[]> = {};
        for (const courseId of Object.keys(this.courseNotificationMap)) {
            notificationsByCourse[Number(courseId)] = this.courseNotificationMap[Number(courseId)];
        }
        this.notificationSubject.next(notificationsByCourse);
    }

    /**
     * Creates an Observable for the notifications of a specific course.
     *
     * @param courseId - The ID of the course
     * @returns Observable that emits the notifications for the course
     */
    public getNotificationsForCourse$(courseId: number): Observable<CourseNotification[]> {
        return new Observable<CourseNotification[]>((observer) => {
            const subscription = this.notifications$.subscribe((map) => {
                observer.next(map[courseId] || []);
            });

            return () => subscription.unsubscribe();
        });
    }

    /**
     * Gets the icon for a notification type.
     * Falls back to a default icon if type is not recognized.
     *
     * @param type - The notification type
     * @returns The icon for the notification type
     */
    public getIconFromType(type: string | undefined) {
        if (type === undefined || !CourseNotificationService.NOTIFICATION_TYPE_ICON_MAP.hasOwnProperty(type)) {
            return faComments;
        }

        return CourseNotificationService.NOTIFICATION_TYPE_ICON_MAP[type as keyof typeof CourseNotificationService.NOTIFICATION_TYPE_ICON_MAP];
    }

    /**
     * Determines the translation key for a notification's timestamp.
     * Returns different keys based on how recent the notification is.
     *
     * @param notification - The notification
     * @returns The translation key for the notification's timestamp
     */
    public getDateTranslationKey(notification: CourseNotification): string {
        const now = dayjs();
        const date = notification.creationDate!;
        const diffMinutes = now.diff(date, 'minute');
        const diffHours = now.diff(date, 'hour');
        const isToday = now.format('YYYY-MM-DD') === date.format('YYYY-MM-DD');
        const isYesterday = now.subtract(1, 'day').format('YYYY-MM-DD') === date.format('YYYY-MM-DD');
        const isSameWeek = now.startOf('week').isBefore(date) && now.endOf('week').isAfter(date);

        let key: string;

        if (diffMinutes <= 5) {
            key = 'now';
        } else if (diffMinutes > 5 && diffHours < 2) {
            key = 'oneHourAgo';
        } else if (diffHours >= 2 && diffHours < 9) {
            key = 'hoursAgo';
        } else if (isToday) {
            key = 'today';
        } else if (isYesterday) {
            key = 'yesterday';
        } else if (isSameWeek) {
            key = 'thisWeek';
        } else {
            key = 'date';
        }

        return `artemisApp.courseNotification.temporal.${key}`;
    }

    /**
     * Gets the parameters for a notification's timestamp translation.
     * Includes various time formats based on the notification date.
     *
     * @param notification - The notification
     * @returns Parameters for translating the notification's timestamp
     */
    public getDateTranslationParams(notification: CourseNotification): Record<string, string | number> {
        const now = dayjs();
        const date = notification.creationDate!;
        const diffHours = Math.round(now.diff(date, 'hour', true));

        return {
            hours: diffHours,
            hour: date.format('HH'),
            minute: date.format('mm'),
            day: date.format('dddd').toLowerCase(),
            date: date.format('DD.MM.YYYY'),
        };
    }

    /**
     * Adds a notification to the course map if it doesn't already exist.
     *
     * @param courseId - The ID of the course
     * @param notification - The notification to add
     * @param prepend - Whether to add the notification to the beginning of the array
     */
    private addNotificationIfNotDuplicate(courseId: number, notification: CourseNotification, prepend: boolean): boolean {
        let notificationDuplicate = false;

        for (const existingNotification of this.courseNotificationMap[courseId]) {
            if (existingNotification.notificationId === notification.notificationId) {
                notificationDuplicate = true;
                break;
            }
        }

        if (!notificationDuplicate) {
            if (prepend) {
                this.courseNotificationMap[courseId].unshift(notification);
            } else {
                this.courseNotificationMap[courseId].push(notification);
            }
        }

        return notificationDuplicate;
    }

    /** Converts the page and leaves out the entries that the server could not rebuild, which it sends as null. */
    private convertPageFromServer(page: CourseNotificationPage) {
        const content = page.content?.filter((notification) => notification !== null).map((notification) => CourseNotification.fromServer(notification));
        return { content, totalPages: page.totalPages };
    }
}
