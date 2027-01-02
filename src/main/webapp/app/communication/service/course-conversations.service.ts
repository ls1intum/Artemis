import { Injectable, OnDestroy, inject } from '@angular/core';
import { EMPTY, Observable, ReplaySubject, Subject, Subscription, catchError, defer, filter, finalize, map, merge, of, switchMap, takeWhile, tap, throwError, timer } from 'rxjs';
import { HttpErrorResponse } from '@angular/common/http';
import { ConversationService } from 'app/communication/conversations/service/conversation.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { AccountService } from 'app/core/auth/account.service';
import { ConversationWebsocketDTO } from 'app/communication/shared/entities/conversation/conversation-websocket-dto.model';
import { CommunicationCrudAction, CommunicationWebsocketChannelPrefix, RouteComponents } from 'app/communication/communication.util';
import { ConversationDTO } from 'app/communication/shared/entities/conversation/conversation.model';
import { AlertService, AlertType } from 'app/foundation/service/alert.service';
import { ChannelService } from 'app/communication/conversations/service/channel.service';
import { toConversationDTO } from 'app/communication/conversations/service/conversation-dto-mapper';
import { ChannelApi } from 'app/openapi/api/channel-api';
import { ConversationApi } from 'app/openapi/api/conversation-api';
import { onError } from 'app/foundation/util/global.utils';
import { Course } from 'app/course/shared/entities/course.model';
import { ChannelDTO } from 'app/communication/shared/entities/conversation/channel.model';
import { GroupChatService } from 'app/communication/conversations/service/group-chat.service';
import dayjs from 'dayjs/esm';
import { Params } from '@angular/router';
import { PostBroadcastDTO } from 'app/communication/shared/entities/post-broadcast-dto.model';
import { OneToOneChatService } from 'app/communication/conversations/service/one-to-one-chat.service';
import { cloneWith, hydrate } from 'app/foundation/util/deep-clone.util';

/** A superseded snapshot is cancellation, never evidence that a conversation is absent. */
class SupersededUnreadSnapshot extends Error {}

/** Identifies the manual-unread boundary when a read starts. */
export interface ConversationReadRequest {
    readonly unreadRevision: number;
}

/**
 * Holds the conversations the current user is a member of in one course, the active conversation and the unread and
 * code of conduct state, and keeps them current over the conversation membership websocket topic.
 * <p>
 * NOTE: NOT INJECTED IN THE ROOT MODULE. Components provide their own instance, mainly the course overview and course
 * management pages, where it lives as long as the course is open.
 */
@Injectable()
export class CourseConversationsService implements OnDestroy {
    private groupChatService = inject(GroupChatService);
    private oneToOneChatService = inject(OneToOneChatService);
    private channelApi = inject(ChannelApi);
    private channelService = inject(ChannelService);
    private conversationApi = inject(ConversationApi);
    private conversationService = inject(ConversationService);
    private websocketService = inject(WebsocketService);
    private accountService = inject(AccountService);
    private alertService = inject(AlertService);

    // Stores the conversation of the course where the current user is a member
    private conversationsOfUser: ConversationDTO[] = [];
    /**
     * Whether the conversations of the user have been loaded at least once. Until then an empty cache means "not known
     * yet" rather than "the user is in no conversation", and the two lead to opposite behaviour.
     */
    private conversationsLoaded = false;
    /** Latest selection waiting for an authoritative list, including navigation during setup and newly created chats. */
    private requestedConversationId: number | undefined = undefined;
    _conversationsOfUser$: ReplaySubject<ConversationDTO[]> = new ReplaySubject<ConversationDTO[]>(1);
    // Stores the currently selected conversation
    private activeConversation: ConversationDTO | undefined = undefined;
    _activeConversation$: ReplaySubject<ConversationDTO | undefined> = new ReplaySubject<ConversationDTO | undefined>(1);
    private isCodeOfConductAccepted = false;
    _isCodeOfConductAccepted$: ReplaySubject<boolean> = new ReplaySubject<boolean>(1);
    private isCodeOfConductPresented = false;
    _isCodeOfConductPresented$: ReplaySubject<boolean> = new ReplaySubject<boolean>(1);
    private hasUnreadMessages = false;
    _hasUnreadMessages$: Subject<boolean> = new ReplaySubject<boolean>(1);
    private isMarkedAsUnread = false;
    private isConversationViewOpen = false;
    // All unread mutations invalidate in-flight list snapshots. Counts and timestamps come from the server;
    // no request-specific contributions are added to or subtracted from a refreshed count.
    private unreadStateVersion = 0;
    // Badge checks also expire on arrivals and newer badge/list results, without starving list snapshots under traffic.
    private unreadBadgeVersion = 0;
    private acceptedUnreadSnapshotVersion = 0;
    private readonly acceptedUnreadSnapshots$ = new Subject<void>();
    private manualUnreadRevisions = new Map<number, number>();
    private unreadRefresh?: Subscription;
    private unreadRefreshRequested = false;
    private unreadRefreshRetryAvailable = true;
    // Stores the course for which the service is set up -> should not change during the lifetime of the service
    private _course: Course | undefined = undefined;
    // Stores if the service is currently loading data
    private isLoading = false;
    _isLoading$: ReplaySubject<boolean> = new ReplaySubject<boolean>(1);

    private subscribedConversationMembershipTopic?: string;
    private activeConversationSubscription?: Subscription;
    private conversationMembershipSubscription?: Subscription;

    private userId!: number; // set in constructor from accountService.getAuthenticationState()
    private _courseId!: number; // set in setUpConversationService() before any read

    private _isServiceSetup$: ReplaySubject<boolean> = new ReplaySubject<boolean>(1);

    constructor() {
        this.activeConversationSubscription = this.accountService
            .getAuthenticationState()
            .pipe(
                switchMap((user) => {
                    if (!user) {
                        return EMPTY;
                    }
                    this.userId = user.id!;
                    const conversationTopic = `/topic/user/${this.userId}/notifications/conversations`;
                    return this.websocketService.subscribe<PostBroadcastDTO>(conversationTopic);
                }),
            )
            .subscribe((postDTO) => {
                if (postDTO.action === CommunicationCrudAction.CREATE && postDTO.post?.author?.id !== this.userId) {
                    this.handleNewMessage(postDTO.post?.conversation?.id);
                }
            });
    }

    ngOnDestroy(): void {
        this.cleanupSubscriptions();
    }

    /** Cancel owned work without letting a finalizer rearm reconciliation after teardown. */
    private cleanupSubscriptions() {
        this.unreadRefreshRequested = false;
        this.unreadRefresh?.unsubscribe();
        this.unreadRefresh = undefined;
        if (this.subscribedConversationMembershipTopic) {
            this.conversationMembershipSubscription?.unsubscribe();
            this.subscribedConversationMembershipTopic = undefined;
        }

        if (this.activeConversationSubscription) {
            this.activeConversationSubscription.unsubscribe();
            this.activeConversationSubscription = undefined;
        }
    }

    get conversationsOfUser$(): Observable<ConversationDTO[]> {
        return this._conversationsOfUser$.asObservable();
    }

    /**
     * Looks up one of the user's conversations in the cache, without a request. Views that show posts outside of a selected
     * conversation (e.g. the course-wide search) use it to learn what the user may do in the conversation of a post.
     *
     * @param conversationId the id of the conversation
     * @return the cached conversation, or undefined if the user has no such conversation
     */
    getCachedConversation(conversationId: number): ConversationDTO | undefined {
        return this.conversationsOfUser.find((conversation) => conversation.id === conversationId);
    }
    get activeConversation$(): Observable<ConversationDTO | undefined> {
        return this._activeConversation$.asObservable();
    }
    get isCodeOfConductAccepted$(): Observable<boolean> {
        return this._isCodeOfConductAccepted$.asObservable();
    }
    get isCodeOfConductPresented$(): Observable<boolean> {
        return this._isCodeOfConductPresented$.asObservable();
    }
    get hasUnreadMessages$(): Observable<boolean> {
        return this._hasUnreadMessages$.asObservable();
    }

    get isServiceSetup$(): Observable<boolean> {
        return this._isServiceSetup$.asObservable();
    }

    get course(): Course | undefined {
        return this._course;
    }

    get isLoading$(): Observable<boolean> {
        return this._isLoading$.asObservable();
    }

    /** Select a cached conversation immediately, or retain the latest intent until a fresh server list establishes membership. */
    public setActiveConversation(conversationIdentifier: ConversationDTO | number | undefined) {
        this.requestedConversationId = undefined;
        let cachedConversation: ConversationDTO | undefined = undefined;
        let conversationId: number | undefined = undefined;
        if (conversationIdentifier) {
            const parameterJustId = typeof conversationIdentifier === 'number';
            conversationId = parameterJustId ? conversationIdentifier : conversationIdentifier.id;
            cachedConversation = this.conversationsOfUser.find((conversationInCache) => conversationInCache.id === conversationId);
        }
        const needsFreshOpening = cachedConversation && this.activeConversation?.id !== conversationId && this.acceptedUnreadSnapshotVersion !== this.unreadStateVersion;
        if (conversationIdentifier && (!cachedConversation || needsFreshOpening)) {
            // Earlier lists cannot establish membership for this newer selection intent.
            this.unreadStateVersion++;
            if (!this.conversationsLoaded) {
                // Not a membership problem: the cache simply has nothing to look in yet. Remember what was asked for
                // and activate it when the list arrives. Warning about membership here would be wrong too, because
                // whether the user is a member is not known until the conversations are in.
                this.requestedConversationId = conversationId;
                return;
            }
            // The conversation can be missing because it was created after the conversations were loaded: nobody is told about a new
            // course-wide channel, although every user of the course may open it. Ask the server again before concluding that the user
            // is not a member. Otherwise following the notification about such a channel only shows the warning.
            this.requestedConversationId = conversationId;
            this.forceRefresh().subscribe({
                // Failed or superseded snapshots retain the intent for the next successful reconciliation.
                error: () => {},
            });
            // Keep whatever is currently open instead of closing it. Replacing it with nothing empties the view, and the
            // active conversation subscriber reacts to that by removing the conversationId from the URL, so a reload can
            // no longer restore the conversation either. Clearing on purpose stays possible by passing undefined.
            return;
        }
        // Query-only changes (e.g. opening a thread) do not select a new conversation or clear a manual unread mark.
        if (cachedConversation && this.activeConversation?.id === conversationId) {
            return;
        }
        this.requestedConversationId = undefined;
        this.selectConversation(cachedConversation);
        this._activeConversation$.next(this.activeConversation);
        this.isCodeOfConductPresented = false;
        this._isCodeOfConductPresented$.next(this.isCodeOfConductPresented);
    }

    /** Keeps the selected DTO and its view-local unread protection together for navigation, creation and clearing. */
    private selectConversation(conversation: ConversationDTO | undefined) {
        if (conversation && this.activeConversation?.id === conversation.id) {
            return;
        }
        this.isMarkedAsUnread = false;
        this.activeConversation = conversation;
    }

    /** Resolve the latest pending selection only from an accepted snapshot; newer user selections clear the intent. */
    private activateRequestedConversation() {
        if (this.requestedConversationId === undefined) return;
        const requested = this.requestedConversationId;
        this.requestedConversationId = undefined;
        const conversation = this.conversationsOfUser.find((cached) => cached.id === requested);
        if (conversation) {
            this.setActiveConversation(conversation);
        } else {
            this.alertService.addAlert({ type: AlertType.WARNING, message: 'artemisApp.communication.channel.notAMember' });
        }
    }

    public disableConversationService() {
        this._isServiceSetup$.next(false);
        this.cleanupSubscriptions();
    }

    /**
     * Set the course conversation component to the contents of the code of conduct.
     */
    public setCodeOfConduct() {
        this.requestedConversationId = undefined;
        this.selectConversation(undefined);
        this._activeConversation$.next(this.activeConversation);
        this.isCodeOfConductPresented = true;
        this._isCodeOfConductPresented$.next(this.isCodeOfConductPresented);
    }

    /** Apply an explicit unread boundary and invalidate older reads so their later outcomes cannot erase it. */
    public updateConversationUnreadState(conversationId: number | undefined, lastReadDate: dayjs.Dayjs | undefined, unreadMessagesCount: number | undefined) {
        this.unreadStateVersion++;
        if (conversationId !== undefined) {
            this.manualUnreadRevisions.set(conversationId, (this.manualUnreadRevisions.get(conversationId) ?? 0) + 1);
        }
        if (this.activeConversation && this.activeConversation?.id === conversationId) {
            this.activeConversation.lastReadDate = lastReadDate;
            this.activeConversation.unreadMessagesCount = unreadMessagesCount;
            this.activeConversation.hasUnreadMessage = (unreadMessagesCount ?? 0) > 0;
            this.isMarkedAsUnread = true;
        }
        const indexOfConversationToUpdate = this.conversationsOfUser.findIndex((conversation) => conversation.id === conversationId);
        if (indexOfConversationToUpdate !== -1) {
            this.conversationsOfUser[indexOfConversationToUpdate].lastReadDate = lastReadDate;
            this.conversationsOfUser[indexOfConversationToUpdate].unreadMessagesCount = unreadMessagesCount;
            this.conversationsOfUser[indexOfConversationToUpdate].hasUnreadMessage = (unreadMessagesCount ?? 0) > 0;
            this._conversationsOfUser$.next(this.conversationsOfUser);
        }
        this.hasUnreadMessagesCheck();
    }

    /**
     * Reject stale snapshots, with at most three foreground attempts. Exhaustion cancels the caller and queues
     * reconciliation instead of accepting obsolete counts or keeping the caller loading indefinitely.
     */
    private currentUnreadSnapshot<T>(request: () => Observable<T>, attemptsLeft = 3): Observable<T> {
        return defer(() => {
            const version = this.unreadStateVersion;
            return request().pipe(
                switchMap((response) => {
                    if (version === this.unreadStateVersion) return of(response);
                    if (attemptsLeft > 1) return this.currentUnreadSnapshot(request, attemptsLeft - 1);
                    this.refreshUnreadState();
                    return throwError(() => new SupersededUnreadSnapshot());
                }),
            );
        });
    }

    /** A list GET covers earlier refresh intents; changes during it remain queued for another snapshot. */
    private loadConversations(attempts = 3): Observable<ConversationDTO[]> {
        return this.currentUnreadSnapshot(() => {
            this.unreadRefreshRequested = false;
            return this.conversationService.getConversationsOfUser(this._courseId);
        }, attempts).pipe(
            tap(() => {
                this.unreadRefreshRetryAvailable = true;
            }),
        );
    }

    /** Refresh server metadata while retaining the last known cache and selection on failure or cancellation. */
    public forceRefresh(notifyActiveConversationSubscribers = true, notifyConversationsSubscribers = true): Observable<never> {
        return this.refreshConversations(notifyActiveConversationSubscribers, notifyConversationsSubscribers);
    }

    /**
     * New views wait for accepted metadata before replaying the retained selection. Cancellation waits for background
     * recovery; an HTTP failure reports false while keeping the gate subscribed for a later successful retry.
     *
     * @param requestedConversationId the conversation in the URL. If it is not cached, e.g. a chat that was just created on the tutorial
     *        group page, the view waits for a new list. Otherwise it would show the retained selection and write it to the URL instead.
     */
    public prepareConversationView(requestedConversationId?: number): Observable<boolean> {
        return defer(() => {
            if (!this.conversationsLoaded) return of(false);
            if (requestedConversationId && !this.getCachedConversation(requestedConversationId)) this.unreadStateVersion++;
            if (this.acceptedUnreadSnapshotVersion === this.unreadStateVersion) return of(true);
            let resolved = false;
            return merge(
                this.acceptedUnreadSnapshots$.pipe(
                    filter(() => this.acceptedUnreadSnapshotVersion === this.unreadStateVersion),
                    map(() => true),
                ),
                this.forceRefresh(false).pipe(catchError((error: HttpErrorResponse | SupersededUnreadSnapshot) => (error instanceof SupersededUnreadSnapshot ? EMPTY : of(false)))),
            ).pipe(
                tap((ready) => (resolved = ready)),
                takeWhile((ready) => !ready, true),
                finalize(() => {
                    if (!resolved) this.refreshUnreadState();
                }),
            );
        });
    }

    /** Background reconciliation uses one attempt so every subsequent GET passes through the batching window. */
    private refreshConversations(notifyActiveConversationSubscribers: boolean, notifyConversationsSubscribers: boolean, attempts = 3): Observable<never> {
        if (!this._course) {
            throw new Error('Course is not set. The service does not seem to be initialized.');
        }
        this.setIsLoading(true);
        return this.loadConversations(attempts).pipe(
            catchError((res: HttpErrorResponse | SupersededUnreadSnapshot) => {
                if (!(res instanceof SupersededUnreadSnapshot)) onError(this.alertService, res);
                this.setIsLoading(false);
                // Do not continue into the mapping below with an empty list. Treating a failed request as "the user has no
                // conversations" would drop the cached conversations, reset the active conversation and, through the
                // active conversation subscriber, strip the conversationId from the URL. A reload could then not restore
                // the conversation any more, because the identifier it needs is gone. Keep the last known state instead.
                // The error is passed on rather than swallowed, so that subscribers acting in their completion handler
                // do not mistake a failed refresh for an up to date list.
                return throwError(() => res);
            }),
            map((conversations: ConversationDTO[]) => {
                const snapshotVersion = this.unreadStateVersion;
                this.conversationsOfUser = conversations;
                this.conversationsLoaded = true;

                // we check if the active conversation still is part of the conversations of the user, otherwise we reset it
                if (this.activeConversation) {
                    const cachedActiveConversation = this.conversationsOfUser.find((conversationInCache) => conversationInCache.id === this.activeConversation?.id);
                    if (!cachedActiveConversation) {
                        this.selectConversation(undefined);
                    } else {
                        // Keep the message view's DTO identity across all refreshes: its opening divider stays fixed, and a later
                        // manual unread mark must still update the object held by that view.
                        hydrate(this.activeConversation, cachedActiveConversation);
                    }
                }
                this.acceptedUnreadSnapshotVersion = snapshotVersion;
                this.hasUnreadMessagesCheck();
                if (notifyConversationsSubscribers) {
                    this._conversationsOfUser$.next(this.conversationsOfUser);
                }
                this.activateRequestedConversation();
                if (notifyActiveConversationSubscribers) {
                    this._activeConversation$.next(this.activeConversation);
                }
                this.setIsLoading(false);
                this.acceptedUnreadSnapshots$.next();
                return;
            }),
            finalize(() => {
                this.setIsLoading(false);
            }),
            // refresh complete
            switchMap(() => EMPTY),
        );
    }

    public createOneToOneChat = (loginOfChatPartner: string): Observable<never> => this.onConversationCreation(this.oneToOneChatService.create(this._courseId, loginOfChatPartner));
    public createOneToOneChatWithId = (userId: number): Observable<never> => this.onConversationCreation(this.oneToOneChatService.createWithId(this._courseId, userId));
    public createChannel = (channel: ChannelDTO) => this.onConversationCreation(this.channelService.create(this._courseId, channel));
    public createGroupChat = (loginsOfChatPartners: string[]) => this.onConversationCreation(this.groupChatService.create(this._courseId, loginsOfChatPartners));
    /** Defer selection until metadata is accepted so the displayed conversation and automatic-read ownership change together. */
    private onConversationCreation = (creation$: Observable<ConversationDTO>): Observable<never> => {
        return creation$.pipe(
            tap((conversation) => {
                this.unreadStateVersion++;
                this.requestedConversationId = conversation.id;
            }),
            catchError((res: HttpErrorResponse) => {
                if (!res.error?.skipAlert) {
                    return of(null);
                }

                onError(this.alertService, res);
                if (res.error && res.error.title) {
                    this.alertService.addErrorAlert(res.error.title, res.error.message, res.error.params);
                } else {
                    onError(this.alertService, res);
                }
                this.setIsLoading(false);
                return of(null);
            }),
            switchMap(() => {
                return this.forceRefresh();
            }),
        );
    };

    public createGroupConversation(loginsOfChatPartners: string[]): Observable<ConversationDTO> {
        return this.groupChatService.create(this._courseId, loginsOfChatPartners);
    }

    public createDirectConversation(loginsOfChatPartners: string): Observable<ConversationDTO> {
        return this.oneToOneChatService.create(this._courseId, loginsOfChatPartners);
    }

    /** Initialize one course cache, resolve pending navigation and then attach its membership subscription. */
    public setUpConversationService = (course: Course): Observable<never> => {
        this._courseId = course.id!;
        this._course = course;
        return this.loadConversations().pipe(
            catchError((res: HttpErrorResponse | SupersededUnreadSnapshot) => {
                if (!(res instanceof SupersededUnreadSnapshot)) onError(this.alertService, res);
                this.setIsLoading(false);
                this._isServiceSetup$.next(false);
                // Stop here instead of running the setup below with an empty list, which would announce the service as
                // ready while no conversation is known. Every conversation opened from the URL would then be reported
                // as one the user is not a member of, and the view would stay empty. The error is passed on so that the
                // caller does not record the service as instantiated and can set it up again later.
                return throwError(() => res);
            }),
            map((conversations: ConversationDTO[]) => {
                const snapshotVersion = this.unreadStateVersion;
                this.conversationsOfUser = conversations;
                this.conversationsLoaded = true;
                this.hasUnreadMessagesCheck();
                this._conversationsOfUser$.next(this.conversationsOfUser);
                this.selectConversation(undefined);
                this.acceptedUnreadSnapshotVersion = snapshotVersion;
                // After the reset, so the conversation the url asked for survives it. This is the reload case: the
                // query parameters were read while this request was still in flight.
                this.activateRequestedConversation();
                this._activeConversation$.next(this.activeConversation);
                this.subscribeToConversationMembershipTopic(course.id!, this.userId);
                this.setIsLoading(false);
                this._isServiceSetup$.next(true);
                this.acceptedUnreadSnapshots$.next();
                if (this.unreadRefreshRequested) this.refreshUnreadState();
                return;
            }),
            finalize(() => {
                this.setIsLoading(false);
            }),
            // service is ready to use and cached values can be received via the respective replay subjects
            switchMap(() => EMPTY),
        );
    };

    /** Update the course badge only if neither unread mutations nor newer badge/list state superseded the check. */
    checkForUnreadMessages = (course: Course) => {
        if (!course?.id) {
            return;
        }

        const badgeVersion = ++this.unreadBadgeVersion;
        this.currentUnreadSnapshot(() => this.conversationApi.hasUnreadMessages(course.id!)).subscribe({
            next: (hasNewMessages) => {
                if (badgeVersion !== this.unreadBadgeVersion) return;
                if (hasNewMessages !== this.hasUnreadMessages) {
                    this.hasUnreadMessages = hasNewMessages;
                    this._hasUnreadMessages$.next(this.hasUnreadMessages);
                }
            },
            error: (errorResponse: HttpErrorResponse | SupersededUnreadSnapshot) => {
                if (!(errorResponse instanceof SupersededUnreadSnapshot)) onError(this.alertService, errorResponse);
            },
        });
    };

    acceptCodeOfConduct(course: Course) {
        if (!course?.id) {
            return;
        }

        this.conversationApi.acceptCodeOfConduct(course.id).subscribe({
            next: () => {
                this.isCodeOfConductAccepted = true;
                this._isCodeOfConductAccepted$.next(true);
            },
            error: (errorResponse: HttpErrorResponse) => {
                onError(this.alertService, errorResponse);
            },
        });
    }

    checkIsCodeOfConductAccepted(course: Course) {
        if (!course?.id) {
            return;
        }

        this.conversationApi.isCodeOfConductAccepted(course.id).subscribe({
            next: (isAccepted) => {
                this.isCodeOfConductAccepted = isAccepted;
                this._isCodeOfConductAccepted$.next(this.isCodeOfConductAccepted);
            },
            error: (errorResponse: HttpErrorResponse) => {
                onError(this.alertService, errorResponse);
            },
        });
    }

    /** Derive the course badge from unmuted conversation counts, including unread thread replies. */
    private hasUnreadMessagesCheck = (): void => {
        this.unreadBadgeVersion++;
        const hasNewMessages = this.conversationsOfUser.some((conversation) => {
            return conversation?.unreadMessagesCount && conversation.unreadMessagesCount > 0 && !conversation.isMuted;
        });
        if (hasNewMessages !== this.hasUnreadMessages) {
            this.hasUnreadMessages = hasNewMessages;
            this._hasUnreadMessages$.next(this.hasUnreadMessages);
        }
        if (hasNewMessages) {
            this.conversationsOfUser.forEach((conversation) => (conversation.hasUnreadMessage = (conversation.unreadMessagesCount ?? 0) > 0));
        }
    };

    private setIsLoading(value: boolean) {
        this.isLoading = value;
        this._isLoading$.next(this.isLoading);
    }

    /**
     * Via this Topic, users are informed about changes to which conversations they are a part of
     *
     * Users will be notified via this topic about the following events:
     * - OneToOneChats: When the creator of the one to one chat starts the conversation by sending the first message
     * - Channels/GroupChats: When the user is added to the channel or group chat (channel or group chat shows up when user is added)
     */
    private getConversationMembershipTopic(courseId: number, userId: number) {
        const courseTopicName = '/user' + CommunicationWebsocketChannelPrefix + 'courses/' + courseId;
        return courseTopicName + '/conversations/user/' + userId;
    }

    private subscribeToConversationMembershipTopic(courseId: number, userId: number) {
        // already subscribed to the topic -> nothing to do
        if (this.subscribedConversationMembershipTopic) {
            return;
        }

        const conversationMembershipTopic = this.getConversationMembershipTopic(courseId, userId);
        this.subscribedConversationMembershipTopic = conversationMembershipTopic;

        this.conversationMembershipSubscription = this.websocketService
            .subscribe<ConversationWebsocketDTO>(conversationMembershipTopic)
            .subscribe((websocketDTO: ConversationWebsocketDTO) => {
                this.onConversationMembershipMessageReceived(websocketDTO);
            });
    }

    /**
     * Tells the service whether the conversation view is shown. The service belongs to the whole course, so it outlives the view and keeps the
     * selected conversation for the way back to it, e.g. while the user is on the exercises tab of the course.
     *
     * @param isOpen whether the conversation view is shown
     */
    public setConversationViewOpen(isOpen: boolean) {
        // Reopening reads the retained selection again; query-only updates within the open view keep an explicit unread mark.
        if (isOpen && !this.isConversationViewOpen) {
            this.isMarkedAsUnread = false;
        }
        this.isConversationViewOpen = isOpen;
    }

    /**
     * Whether an explicit unread mark currently determines this conversation's read boundary.
     * @param conversationId the conversation shown by the message view
     * @returns whether its current timestamp should replace the opening boundary
     */
    public isConversationMarkedAsUnread(conversationId: number | undefined): boolean {
        return conversationId !== undefined && this.activeConversation?.id === conversationId && this.isMarkedAsUnread;
    }

    /** Capture the manual boundary before a PATCH or before the messages GET that such a PATCH follows. */
    public messagesRequested(conversationId: number): ConversationReadRequest {
        this.unreadStateVersion++;
        return { unreadRevision: this.manualUnreadRevisions.get(conversationId) ?? 0 };
    }

    /** The request that marks the conversation as read after its messages were loaded has finished. */
    public messagesLoaded(conversationId: number, request: ConversationReadRequest) {
        this.readCompleted(conversationId, request);
    }

    /** Invalidate older snapshots and queue reconciliation unless a newer explicit unread boundary protects this conversation. */
    private readCompleted(conversationId: number, request: ConversationReadRequest) {
        this.unreadStateVersion++;
        // An older read outcome must not undo a later explicit mark, including after navigation.
        if (!this.isMarkedAsUnreadSince(conversationId, request)) {
            this.refreshUnreadState();
        }
    }

    /**
     * Whether the user marked a message of the conversation as unread after the request was captured.
     * @param conversationId the conversation that was loaded or read
     * @param request the boundary captured by messagesRequested
     */
    public isMarkedAsUnreadSince(conversationId: number, request: ConversationReadRequest): boolean {
        return request.unreadRevision !== (this.manualUnreadRevisions.get(conversationId) ?? 0);
    }

    /**
     * Batch read completions in a fixed one-second window, with only one timer or GET active. Traffic cannot
     * postpone the window; changes during a GET queue another window. Transient HTTP failures get one retry
     * through the same window; only an accepted snapshot restores that retry budget.
     */
    private refreshUnreadState() {
        this.unreadRefreshRequested = true;
        if (!this.conversationsLoaded || (this.unreadRefresh && !this.unreadRefresh.closed)) return;
        this.unreadRefresh = timer(1000)
            .pipe(
                switchMap(() => (this.unreadRefreshRequested ? this.refreshConversations(false, true, 1) : EMPTY)),
                catchError((error: HttpErrorResponse | SupersededUnreadSnapshot) => {
                    if (error instanceof HttpErrorResponse && (error.status === 0 || (error.status >= 500 && error.status < 600)) && this.unreadRefreshRetryAvailable) {
                        this.unreadRefreshRetryAvailable = false;
                        this.unreadRefreshRequested = true;
                    }
                    return EMPTY;
                }),
                finalize(() => {
                    this.unreadRefresh = undefined;
                    if (this.unreadRefreshRequested) this.refreshUnreadState();
                }),
            )
            .subscribe();
    }

    /** Marks a live arrival read only while its conversation is visible and has no explicit unread mark. */
    private readNewMessage(conversationId: number | undefined) {
        if (!this.isReadingConversation(conversationId) || this.isMarkedAsUnread) {
            return;
        }
        const request = this.messagesRequested(conversationId!);
        this.conversationApi.markAsRead(this._courseId, conversationId!).subscribe({
            next: () => this.readCompleted(conversationId!, request),
            // A rejected read leaves the server count intact. Fetch it rather than inventing a contribution.
            error: () => this.readCompleted(conversationId!, request),
        });
    }

    // The selected conversation only counts as read while the view that shows it is open.
    /** A retained selection counts as being read only while its conversation view is mounted. */
    private isReadingConversation(conversationId: number | undefined): boolean {
        return this.isConversationViewOpen && conversationId !== undefined && conversationId === this.activeConversation?.id;
    }

    private onConversationMembershipMessageReceived(websocketDTO: ConversationWebsocketDTO) {
        const conversationDTO = toConversationDTO(websocketDTO.conversation);
        const action = websocketDTO.action;

        switch (action) {
            case CommunicationCrudAction.CREATE:
                this.handleCreateConversation(conversationDTO);
                break;
            case CommunicationCrudAction.UPDATE:
                this.handleUpdateConversation(conversationDTO);
                break;
            case CommunicationCrudAction.DELETE:
                this.handleDeleteConversation(conversationDTO);
                break;
            case CommunicationCrudAction.NEW_MESSAGE:
                this.handleNewMessage(conversationDTO.id);
                break;
        }
        this._conversationsOfUser$.next(this.conversationsOfUser);
    }

    private handleCreateConversation(createdConversation: ConversationDTO) {
        this.handleUpdateOrCreate(createdConversation);
    }

    private handleUpdateConversation(updatedConversation: ConversationDTO) {
        this.handleUpdateOrCreate(updatedConversation);
    }

    private handleUpdateOrCreate(updatedOrNewConversation: ConversationDTO) {
        this.unreadStateVersion++;
        const conversationsCopy = [...this.conversationsOfUser];
        const indexOfCachedConversation = conversationsCopy.findIndex((cachedConversation) => cachedConversation.id === updatedOrNewConversation.id);
        if (indexOfCachedConversation === -1) {
            // conversation is not yet cached -> add it
            conversationsCopy.push(updatedOrNewConversation);
        } else {
            // Membership frames have no read-state version and can arrive after a newer list or read.
            // Apply display metadata immediately, but reconcile unread state with an authoritative list.
            const cachedConversation = conversationsCopy[indexOfCachedConversation];
            const incomingMessageDate = updatedOrNewConversation.lastMessageDate;
            // The first message makes an empty direct chat visible immediately; delayed frames cannot move it backwards.
            const lastMessageDate =
                incomingMessageDate && (!cachedConversation.lastMessageDate || incomingMessageDate.isAfter(cachedConversation.lastMessageDate))
                    ? incomingMessageDate
                    : cachedConversation.lastMessageDate;
            conversationsCopy[indexOfCachedConversation] = cloneWith(updatedOrNewConversation, {
                lastReadDate: cachedConversation.lastReadDate,
                lastMessageDate,
                unreadMessagesCount: cachedConversation.unreadMessagesCount,
                hasUnreadMessage: cachedConversation.hasUnreadMessage,
            });
        }
        this.conversationsOfUser = conversationsCopy;
        this.hasUnreadMessagesCheck();
        this.refreshUnreadState();

        // Do not emit a new active selection when membership changes. Silent reconciliation retains its DTO identity
        // so metadata updates do not interrupt the message draft or reset the message view.
    }

    private handleDeleteConversation(deletedConversation: ConversationDTO) {
        this.unreadStateVersion++;
        const conversationsCopy = [...this.conversationsOfUser];
        const indexOfCachedConversation = conversationsCopy.findIndex((cachedConversation) => cachedConversation.id === deletedConversation.id);
        if (indexOfCachedConversation !== -1) {
            // conversation is cached -> remove it
            conversationsCopy.splice(indexOfCachedConversation, 1);
        }
        this.conversationsOfUser = conversationsCopy;
        this.hasUnreadMessagesCheck();

        if (this.activeConversation?.id === deletedConversation.id) {
            this.selectConversation(undefined);
            this._activeConversation$.next(this.activeConversation);
        }
    }

    /** Reconcile arrivals without counting a delayed or duplicate notification twice. */
    handleNewMessage(conversationId: number | undefined) {
        if (!this.conversationsLoaded) {
            this.refreshUnreadState();
            return;
        }
        if (!this.conversationsOfUser.some((conversation) => conversation.id === conversationId)) return;
        this.unreadBadgeVersion++;
        if (this.isReadingConversation(conversationId) && !this.isMarkedAsUnread) {
            this.readNewMessage(conversationId);
            return;
        }
        // Replies can carry the parent's older top-level timestamp, or none while its update is pending.
        // Neither timestamp nor delivery order proves whether a snapshot already includes this arrival.
        // Queue another snapshot without rejecting the current one, so counts advance even while messages keep arriving.
        this.refreshUnreadState();
    }

    static getQueryParamsForConversation(conversationId: number): Params {
        const params: Params = {};
        params.conversationId = conversationId;
        return params;
    }

    static getLinkForConversation(courseId: number): RouteComponents {
        return ['/courses', courseId, 'communication'];
    }

    /** Reconcile after bulk reads on either outcome; a rejected request must not clear unread counts locally. */
    markAllChannelsAsRead(course: Course | undefined) {
        if (!course?.id) {
            return of();
        }

        this.unreadStateVersion++;
        return this.channelApi.markAllChannelsOfCourseAsRead(course.id).pipe(
            tap(() => {
                this.unreadStateVersion++;
                this.refreshUnreadState();
            }),
            catchError((errorResponse: HttpErrorResponse) => {
                onError(this.alertService, errorResponse);
                this.unreadStateVersion++;
                return this.forceRefresh(false).pipe(catchError(() => EMPTY));
            }),
        );
    }
}
