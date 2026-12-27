import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CourseNotificationPopupOverlayComponent } from 'app/notification/course-notification/course-notification-popup-overlay/course-notification-popup-overlay.component';
import { CourseNotificationWebsocketService } from 'app/notification/course-notification/course-notification-websocket.service';
import { CourseNotificationService } from 'app/notification/course-notification/course-notification.service';
import { CourseNotification } from 'app/notification/shared/entities/course-notification/course-notification';
import { CourseNotificationViewingStatus } from 'app/notification/shared/entities/course-notification/course-notification-viewing-status';
import { BehaviorSubject, Subject } from 'rxjs';
import dayjs from 'dayjs/esm';
import { By } from '@angular/platform-browser';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, NavigationEnd, ParamMap, Router, convertToParamMap } from '@angular/router';
import { CourseNotificationComponent } from 'app/notification/course-notification/course-notification/course-notification.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { MockComponent } from 'ng-mocks';
import { of } from 'rxjs';
import { ConversationSelectionState } from 'app/communication/shared/course-conversations/course-conversation-selection.state';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { AccountService } from 'app/core/auth/account.service';
import { User } from 'app/account/user/user.model';

describe('CourseNotificationPopupOverlayComponent', () => {
    let component: CourseNotificationPopupOverlayComponent;
    let fixture: ComponentFixture<CourseNotificationPopupOverlayComponent>;
    let courseNotificationWebsocketService: CourseNotificationWebsocketService;
    let courseNotificationService: CourseNotificationService;
    let conversationSelectionState: ConversationSelectionState;
    let websocketNotificationSubject: Subject<CourseNotification>;
    let mockRoute: any;
    let componentAsAny: any;
    let routerEvents: Subject<NavigationEnd>;
    let authenticationState: BehaviorSubject<User | undefined>;
    type RouteNode = { outlet?: string; routeConfig?: { path: string }; paramMap: ParamMap; children: RouteNode[] };
    let mockRouter: { events: Subject<NavigationEnd>; routerState: { snapshot: { root: RouteNode } } };

    function navigate(courseId?: number) {
        const params = courseId === undefined ? {} : { courseId: String(courseId) };
        mockRoute.firstChild.firstChild.snapshot.paramMap = convertToParamMap(params);
        // A deeper primary route exercises management routes, not just the old fixed-depth student route.
        mockRouter.routerState.snapshot.root = {
            paramMap: convertToParamMap({}),
            children: [{ outlet: 'primary', paramMap: convertToParamMap({}), children: [{ outlet: 'primary', paramMap: convertToParamMap(params), children: [] }] }],
        };
        routerEvents.next(new NavigationEnd(1, courseId ? `/courses/${courseId}` : '/', courseId ? `/courses/${courseId}` : '/'));
        fixture?.changeDetectorRef.detectChanges();
    }

    function setPrimaryRoute(paths: readonly string[], notify = true) {
        let children: RouteNode[] = [];
        for (const path of [...paths].reverse()) {
            children = [{ outlet: 'primary', routeConfig: { path }, paramMap: convertToParamMap(path === ':courseId' ? { courseId: '101' } : {}), children }];
        }
        mockRouter.routerState.snapshot.root = { paramMap: convertToParamMap({}), children };
        if (notify) {
            routerEvents.next(new NavigationEnd(1, '/current-route', '/current-route'));
            fixture.detectChanges();
        }
    }

    const createMockNotification = (id: number, courseId: number, channelId: number | undefined): CourseNotification => {
        return CourseNotification.fromServer({
            notificationId: id,
            courseId,
            notificationType: 'newPostNotification',
            category: 'COMMUNICATION',
            status: 'UNSEEN',
            creationDate: dayjs().toISOString(),
            courseTitle: 'Test Course',
            courseIconUrl: 'test-icon-url',
            payload: { channelId, authorIsBot: false },
            relativeWebAppUrl: '/',
        });
    };

    const createMockAnswerNotification = (id: number, courseId: number, channelId: number, postId: number): CourseNotification => {
        return CourseNotification.fromServer({
            notificationId: id,
            courseId,
            notificationType: 'newAnswerNotification',
            category: 'COMMUNICATION',
            status: 'UNSEEN',
            creationDate: dayjs().toISOString(),
            courseTitle: 'Test Course',
            courseIconUrl: 'test-icon-url',
            payload: { channelId, postId, replyIsBot: false },
            relativeWebAppUrl: '/',
        });
    };

    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    beforeEach(async () => {
        vi.useFakeTimers();
        websocketNotificationSubject = new Subject<CourseNotification>();

        conversationSelectionState = new ConversationSelectionState();

        courseNotificationWebsocketService = {
            websocketNotification$: websocketNotificationSubject.asObservable(),
        } as unknown as CourseNotificationWebsocketService;

        courseNotificationService = {
            setNotificationStatus: vi.fn(),
            setNotificationStatusInMap: vi.fn(),
            decreaseNotificationCountBy: vi.fn(),
            getIconFromType: vi.fn().mockReturnValue(faTimes),
            getDateTranslationKey: vi.fn().mockReturnValue('artemisApp.courseNotification.temporal.now'),
            getDateTranslationParams: vi.fn().mockReturnValue({}),
        } as unknown as CourseNotificationService;

        mockRoute = {
            data: of({ course: { id: 1 } }),
            firstChild: {
                firstChild: {
                    snapshot: {
                        paramMap: convertToParamMap({
                            courseId: '101',
                        }),
                    },
                },
            },
            snapshot: {
                queryParamMap: convertToParamMap({
                    conversationId: '20',
                }),
            },
        };
        authenticationState = new BehaviorSubject<User | undefined>({ id: 1, login: 'user-a' } as User);
        routerEvents = new Subject<NavigationEnd>();
        mockRouter = {
            events: routerEvents,
            routerState: {
                snapshot: {
                    root: {
                        paramMap: convertToParamMap({}),
                        children: [{ outlet: 'primary', paramMap: convertToParamMap({ courseId: '101' }), children: [] }],
                    },
                },
            },
        };

        await TestBed.configureTestingModule({
            imports: [CommonModule, FaIconComponent, CourseNotificationPopupOverlayComponent],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: CourseNotificationWebsocketService, useValue: courseNotificationWebsocketService },
                { provide: CourseNotificationService, useValue: courseNotificationService },
                { provide: ActivatedRoute, useValue: mockRoute },
                { provide: Router, useValue: mockRouter },
                { provide: ConversationSelectionState, useValue: conversationSelectionState },
                { provide: AccountService, useValue: { getAuthenticationState: () => authenticationState.asObservable() } },
            ],
        }).overrideComponent(CourseNotificationPopupOverlayComponent, {
            remove: { imports: [CourseNotificationComponent] },
            add: { imports: [MockComponent(CourseNotificationComponent)] },
        });

        fixture = TestBed.createComponent(CourseNotificationPopupOverlayComponent);
        component = fixture.componentInstance;
        fixture.detectChanges();
        componentAsAny = component as any;
    });

    it.each([
        ['student', ['courses', ':courseId', 'communication']],
        ['management', ['course-management', ':courseId', '', 'communication']],
    ] as const)('moves queued popups above the composer on the %s communication route without marking them seen', (_, paths) => {
        websocketNotificationSubject.next(createMockNotification(1, 101, 30));
        websocketNotificationSubject.next(createMockNotification(2, 101, 40));
        fixture.detectChanges();
        const overlay = fixture.nativeElement.firstElementChild as HTMLElement;
        const cards = Array.from(overlay.querySelectorAll('jhi-course-notification'));

        setPrimaryRoute(paths);
        expect(overlay.classList.contains('is-communication')).toBe(true);
        const toggle = overlay.querySelector<HTMLButtonElement>('[data-testid="notification-popup-toggle"]')!;
        toggle.click();
        fixture.detectChanges();
        expect(toggle.getAttribute('aria-expanded')).toBe('true');
        // A top-anchored expanded stack must flow downwards, without the old upward height/offset arithmetic.
        expect(overlay.style.height).toBe('');
        expect(cards.map((card) => card.parentElement!.parentElement!.style.bottom)).toEqual(['', '']);
        expect(Array.from(overlay.querySelectorAll('jhi-course-notification'))).toEqual(cards);

        setPrimaryRoute(['courses', ':courseId', 'exercises']);
        expect(overlay.classList.contains('is-communication')).toBe(false);
        expect(overlay.style.height).not.toBe('');
        expect(cards.every((card) => card.parentElement!.parentElement!.style.bottom !== '')).toBe(true);
        expect(Array.from(overlay.querySelectorAll('jhi-course-notification'))).toEqual(cards);
        expect(courseNotificationService.setNotificationStatus).not.toHaveBeenCalled();
        expect(courseNotificationService.setNotificationStatusInMap).not.toHaveBeenCalled();
        expect(courseNotificationService.decreaseNotificationCountBy).not.toHaveBeenCalled();
    });

    it('uses communication placement on initial load and delivers another conversation notification unread', () => {
        fixture.destroy();
        setPrimaryRoute(['courses', ':courseId', 'communication'], false);
        fixture = TestBed.createComponent(CourseNotificationPopupOverlayComponent);
        component = fixture.componentInstance;
        fixture.detectChanges();
        websocketNotificationSubject.next(createMockNotification(1, 101, 30));
        fixture.detectChanges();

        const overlay = fixture.nativeElement.firstElementChild as HTMLElement;
        expect(overlay.classList.contains('is-communication')).toBe(true);
        const rendered = fixture.debugElement.queryAll(By.directive(CourseNotificationComponent));
        expect(rendered.map((element) => element.componentInstance.courseNotification().notificationId)).toEqual([1]);
        expect(courseNotificationService.setNotificationStatus).not.toHaveBeenCalled();
        expect(courseNotificationService.setNotificationStatusInMap).not.toHaveBeenCalled();
        expect(courseNotificationService.decreaseNotificationCountBy).not.toHaveBeenCalled();
    });

    it('ignores communication in a secondary outlet when the primary route is another course page', () => {
        setPrimaryRoute(['courses', ':courseId', 'exercises'], false);
        mockRouter.routerState.snapshot.root.children.unshift({
            outlet: 'sidebar',
            routeConfig: { path: 'communication' },
            paramMap: convertToParamMap({}),
            children: [],
        });
        routerEvents.next(new NavigationEnd(1, '/courses/101/exercises', '/courses/101/exercises'));
        websocketNotificationSubject.next(createMockNotification(1, 101, 30));
        fixture.detectChanges();

        const overlay = fixture.nativeElement.firstElementChild as HTMLElement;
        expect(overlay.classList.contains('is-communication')).toBe(false);
        expect(fixture.debugElement.queryAll(By.directive(CourseNotificationComponent))).toHaveLength(1);
    });

    it('renders only the active course without marking other courses seen', () => {
        navigate(102);
        websocketNotificationSubject.next(createMockNotification(1, 101, 0));
        websocketNotificationSubject.next(createMockNotification(2, 102, 0));
        fixture.changeDetectorRef.detectChanges();
        const rendered = fixture.debugElement.queryAll(By.directive(CourseNotificationComponent));
        expect(rendered.map((element) => element.componentInstance.courseNotification().courseId)).toEqual([102]);
        expect(courseNotificationService.setNotificationStatus).not.toHaveBeenCalled();
        expect(courseNotificationService.setNotificationStatusInMap).not.toHaveBeenCalled();
        expect(courseNotificationService.decreaseNotificationCountBy).not.toHaveBeenCalled();
    });

    it('prunes queued popups on course navigation without losing unread history', () => {
        websocketNotificationSubject.next(createMockNotification(1, 101, 0));
        fixture.changeDetectorRef.detectChanges();
        expect(fixture.debugElement.queryAll(By.directive(CourseNotificationComponent))).toHaveLength(1);
        componentAsAny.isExpanded.set(true);
        navigate(102);
        expect(fixture.debugElement.queryAll(By.directive(CourseNotificationComponent))).toHaveLength(0);
        expect(componentAsAny.isExpanded()).toBe(false);
        navigate(101);
        expect(fixture.debugElement.queryAll(By.directive(CourseNotificationComponent))).toHaveLength(0);
        expect(courseNotificationService.setNotificationStatus).not.toHaveBeenCalled();
        expect(courseNotificationService.setNotificationStatusInMap).not.toHaveBeenCalled();
        expect(courseNotificationService.decreaseNotificationCountBy).not.toHaveBeenCalled();
    });

    it.each([
        ['logs out', undefined],
        ['is replaced by another user', { id: 2, login: 'user-b' } as User],
    ])('drops queued popups and their timers without marking them seen when the user %s', (_, nextUser) => {
        websocketNotificationSubject.next(createMockNotification(1, 101, 0));
        websocketNotificationSubject.next(createMockNotification(2, 101, 0));
        componentAsAny.isExpanded.set(true);
        fixture.changeDetectorRef.detectChanges();
        expect(fixture.debugElement.queryAll(By.directive(CourseNotificationComponent))).toHaveLength(2);
        const removeSpy = vi.spyOn(component, 'removeNotification');

        authenticationState.next(nextUser);
        fixture.changeDetectorRef.detectChanges();

        expect(fixture.debugElement.queryAll(By.directive(CourseNotificationComponent))).toHaveLength(0);
        expect(componentAsAny.isExpanded()).toBe(false);
        vi.advanceTimersByTime(componentAsAny.popupTimeInMilliseconds);
        expect(removeSpy).not.toHaveBeenCalled();
        expect(courseNotificationService.setNotificationStatus).not.toHaveBeenCalled();
        expect(courseNotificationService.setNotificationStatusInMap).not.toHaveBeenCalled();
        expect(courseNotificationService.decreaseNotificationCountBy).not.toHaveBeenCalled();
    });

    it('keeps queued popups when the same user identity is re-emitted', () => {
        websocketNotificationSubject.next(createMockNotification(1, 101, 0));
        authenticationState.next({ id: 1, login: 'user-a' } as User);
        fixture.changeDetectorRef.detectChanges();
        expect(fixture.debugElement.queryAll(By.directive(CourseNotificationComponent))).toHaveLength(1);
    });

    it('retains global popup delivery on non-course pages', () => {
        navigate();
        websocketNotificationSubject.next(createMockNotification(1, 101, 0));
        websocketNotificationSubject.next(createMockNotification(2, 102, 0));
        fixture.changeDetectorRef.detectChanges();
        expect(fixture.debugElement.queryAll(By.directive(CourseNotificationComponent))).toHaveLength(2);
    });

    it('should expose a separate expand/collapse button outside notification controls', () => {
        component['notifications'].set([createMockNotification(1, 101, 0), createMockNotification(2, 102, 0)]);
        fixture.detectChanges();
        const overlay = fixture.nativeElement.firstElementChild as HTMLElement;
        const toggle = overlay.querySelector('[data-testid="notification-popup-toggle"]') as HTMLButtonElement;
        const notification = overlay.querySelector('jhi-course-notification') as HTMLElement;
        const clear = overlay.querySelector('.notification-popup-clear') as HTMLButtonElement;
        expect(overlay.hasAttribute('role')).toBe(false);
        expect(overlay.tabIndex).toBe(-1);
        expect(notification.closest('button, [role="button"]')).toBeNull();
        expect(toggle).not.toBeNull();
        expect(toggle.type).toBe('button');
        expect(toggle.getAttribute('aria-expanded')).toBe('false');
        expect(toggle.tabIndex).toBe(0);
        expect(clear.tabIndex).toBe(-1);
        toggle.focus();
        expect(document.activeElement).toBe(toggle);

        const childEvent = new KeyboardEvent('keydown', { key: ' ', bubbles: true, cancelable: true });
        notification.dispatchEvent(childEvent);
        expect(childEvent.defaultPrevented).toBe(false);
        expect(component['isExpanded']()).toBe(false);

        toggle.click();
        fixture.detectChanges();
        expect(component['isExpanded']()).toBe(true);
        expect(toggle.getAttribute('aria-expanded')).toBe('true');
        expect(clear.tabIndex).toBe(0);
        expect(overlay.querySelector('[data-testid="notification-popup-toggle"]')).toBe(toggle);
        expect(document.activeElement).toBe(toggle);
        toggle.click();
        vi.advanceTimersByTime(0);
        fixture.detectChanges();
        expect(component['isExpanded']()).toBe(false);
        expect(overlay.querySelector('[data-testid="notification-popup-toggle"]')).toBe(toggle);
        expect(document.activeElement).toBe(toggle);
        expect(clear.tabIndex).toBe(-1);

        component['notifications'].set([createMockNotification(1, 101, 0)]);
        fixture.detectChanges();
        expect(toggle.tabIndex).toBe(-1);
        expect(clear.tabIndex).toBe(-1);
    });

    it.each(['button', 'a', 'div'])('should not expand when a descendant %s closes a notification', (tagName) => {
        const closingNotification = createMockNotification(1, 101, 0);
        component['notifications'].set([closingNotification, createMockNotification(2, 101, 0), createMockNotification(3, 101, 0)]);
        fixture.detectChanges();
        const notification = fixture.nativeElement.querySelector('jhi-course-notification') as HTMLElement;
        const close = document.createElement(tagName);
        if (tagName === 'div') {
            close.setAttribute('role', 'button');
        }
        close.addEventListener('click', () => component.closeClicked(closingNotification));
        notification.appendChild(close);
        close.click();
        expect(component['notifications']()).toHaveLength(2);
        expect(component['isExpanded']()).toBe(false);
    });

    it('should add notification when websocket emits one', () => {
        const mockNotification = createMockNotification(1, 101, 0);

        websocketNotificationSubject.next(mockNotification);
        fixture.changeDetectorRef.detectChanges();

        expect(componentAsAny.notifications()).toHaveLength(1);
        expect(componentAsAny.notifications()[0]).toBe(mockNotification);

        vi.clearAllTimers();
    });

    it('should not add notification when conversation is open', () => {
        const mockNotification = createMockNotification(1, 101, 20);

        websocketNotificationSubject.next(mockNotification);
        fixture.changeDetectorRef.detectChanges();

        expect(componentAsAny.notifications()).toHaveLength(0);

        vi.clearAllTimers();
    });

    it('should add reply notification when thread is not open', () => {
        const mockNotification = createMockAnswerNotification(1, 101, 20, 50);

        websocketNotificationSubject.next(mockNotification);
        fixture.changeDetectorRef.detectChanges();

        expect(componentAsAny.notifications()).toHaveLength(1);

        vi.clearAllTimers();
    });

    it('should not add reply notification when thread is open', () => {
        const mockNotification = createMockAnswerNotification(1, 101, 20, 50);

        conversationSelectionState.setOpenPostId(50);

        websocketNotificationSubject.next(mockNotification);
        fixture.changeDetectorRef.detectChanges();

        expect(componentAsAny.notifications()).toHaveLength(0);

        vi.clearAllTimers();
    });

    it('should set isExpanded to false when removing the last notification', () => {
        const mockNotification = createMockNotification(1, 101, 0);
        componentAsAny.notifications.set([mockNotification]);
        componentAsAny.isExpanded.set(true);
        fixture.changeDetectorRef.detectChanges();

        component.removeNotification(1);

        expect(componentAsAny.isExpanded()).toBe(false);
    });

    it('should handle closeClicked correctly', () => {
        const mockNotification = createMockNotification(1, 101, 0);
        componentAsAny.notifications.set([mockNotification]);
        fixture.changeDetectorRef.detectChanges();

        component.closeClicked(mockNotification);

        expect(courseNotificationService.setNotificationStatus).toHaveBeenCalledOnce();
        expect(courseNotificationService.setNotificationStatus).toHaveBeenCalledWith(101, [1], CourseNotificationViewingStatus.SEEN);

        expect(courseNotificationService.setNotificationStatusInMap).toHaveBeenCalledOnce();
        expect(courseNotificationService.setNotificationStatusInMap).toHaveBeenCalledWith(101, [1], CourseNotificationViewingStatus.SEEN);

        expect(courseNotificationService.decreaseNotificationCountBy).toHaveBeenCalledOnce();
        expect(courseNotificationService.decreaseNotificationCountBy).toHaveBeenCalledWith(101, 1);

        expect(componentAsAny.notifications()).toHaveLength(0);
    });

    it('should set isExpanded to true when overlayClicked and notifications.length > 1', () => {
        const mockNotification1 = createMockNotification(1, 101, 0);
        const mockNotification2 = createMockNotification(2, 102, 0);
        componentAsAny.notifications.set([mockNotification1, mockNotification2]);
        componentAsAny.isExpanded.set(false);
        fixture.changeDetectorRef.detectChanges();

        component.overlayClicked();

        expect(componentAsAny.isExpanded()).toBe(true);
    });

    it('should not change isExpanded when overlayClicked and notifications.length <= 1', () => {
        const mockNotification = createMockNotification(1, 101, 0);
        componentAsAny.notifications.set([mockNotification]);
        componentAsAny.isExpanded.set(false);
        fixture.changeDetectorRef.detectChanges();

        component.overlayClicked();

        expect(componentAsAny.isExpanded()).toBe(false);
    });

    it('should set isExpanded to false when collapseOverlayClicked', () => {
        componentAsAny.isExpanded.set(true);
        fixture.changeDetectorRef.detectChanges();

        component.collapseOverlayClicked();
        vi.advanceTimersByTime(0);

        expect(componentAsAny.isExpanded()).toBe(false);
    });

    it('should do nothing when collapseOverlayClicked and isExpanded is false', () => {
        componentAsAny.isExpanded.set(false);
        fixture.changeDetectorRef.detectChanges();

        component.collapseOverlayClicked();
        vi.advanceTimersByTime(0);

        expect(componentAsAny.isExpanded()).toBe(false);
    });

    it('stops receiving popups after destruction', () => {
        fixture.destroy();
        websocketNotificationSubject.next(createMockNotification(1, 101, 0));
        expect(componentAsAny.notifications()).toEqual([]);
        expect(courseNotificationService.setNotificationStatus).not.toHaveBeenCalled();
    });

    it('should display notifications in the template', () => {
        const mockNotification = createMockNotification(1, 101, 0);
        componentAsAny.notifications.set([mockNotification]);

        fixture.changeDetectorRef.detectChanges();

        const notificationElements = fixture.debugElement.queryAll(By.css('.course-notification-popup-overlay-notification'));
        expect(notificationElements).toHaveLength(1);
    });

    it('should add d-none class when no notifications are present', () => {
        componentAsAny.notifications.set([]);

        fixture.changeDetectorRef.detectChanges();

        const overlayElement = fixture.debugElement.query(By.css('.course-notification-popup-overlay'));
        expect(overlayElement.nativeElement.classList).toContain('hidden');
    });

    it('should add is-expanded class when isExpanded is true', () => {
        const mockNotification = createMockNotification(1, 101, 0);
        componentAsAny.notifications.set([mockNotification]);
        componentAsAny.isExpanded.set(true);

        fixture.changeDetectorRef.detectChanges();

        const overlayElement = fixture.debugElement.query(By.css('.course-notification-popup-overlay'));
        expect(overlayElement.nativeElement.classList).toContain('is-expanded');
    });

    it('should trigger overlayClicked when clicking the overlay', () => {
        const mockNotification1 = createMockNotification(1, 101, 0);
        const mockNotification2 = createMockNotification(2, 102, 0);
        componentAsAny.notifications.set([mockNotification1, mockNotification2]);
        fixture.changeDetectorRef.detectChanges();
        const overlayClickedSpy = vi.spyOn(component, 'overlayClicked');
        const overlayElement = fixture.debugElement.query(By.css('.course-notification-popup-overlay'));

        overlayElement.nativeElement.click();

        expect(overlayClickedSpy).toHaveBeenCalledOnce();
    });

    it('should trigger collapseOverlayClicked when clicking the collapse button', () => {
        const mockNotification = createMockNotification(1, 101, 0);
        componentAsAny.notifications.set([mockNotification]);
        componentAsAny.isExpanded.set(true);
        fixture.changeDetectorRef.detectChanges();
        const collapseOverlayClickedSpy = vi.spyOn(component, 'collapseOverlayClicked');
        const collapseButton = fixture.debugElement.query(By.css('[data-testid="notification-popup-toggle"]'));

        collapseButton.nativeElement.click();

        expect(collapseOverlayClickedSpy).toHaveBeenCalledOnce();
    });

    it('should clear all notifications when clearAllNotifications is called', () => {
        const mockNotification1 = createMockNotification(1, 101, 0);
        const mockNotification2 = createMockNotification(2, 102, 0);
        componentAsAny.notifications.set([mockNotification1, mockNotification2]);
        componentAsAny.isExpanded.set(true);
        fixture.changeDetectorRef.detectChanges();

        component.clearAllNotifications();
        vi.advanceTimersByTime(0); // Process the setTimeout

        expect(componentAsAny.notifications()).toHaveLength(0);
        expect(componentAsAny.isExpanded()).toBe(false);
    });

    it('should do nothing when clearAllNotifications is called and isExpanded is false', () => {
        const mockNotification = createMockNotification(1, 101, 0);
        componentAsAny.notifications.set([mockNotification]);
        componentAsAny.isExpanded.set(false);
        fixture.changeDetectorRef.detectChanges();

        const setNotificationStatusSpy = vi.spyOn(courseNotificationService, 'setNotificationStatus');
        const setNotificationStatusInMapSpy = vi.spyOn(courseNotificationService, 'setNotificationStatusInMap');
        const decreaseNotificationCountBySpy = vi.spyOn(courseNotificationService, 'decreaseNotificationCountBy');

        component.clearAllNotifications();

        expect(setNotificationStatusSpy).not.toHaveBeenCalled();
        expect(setNotificationStatusInMapSpy).not.toHaveBeenCalled();
        expect(decreaseNotificationCountBySpy).not.toHaveBeenCalled();
        expect(componentAsAny.notifications()).toHaveLength(1);
    });

    it('should mark all notifications as seen on server when clearAllNotifications is called', () => {
        const mockNotification1 = createMockNotification(1, 101, 0);
        const mockNotification2 = createMockNotification(2, 101, 0);
        const mockNotification3 = createMockNotification(3, 102, 0);
        componentAsAny.notifications.set([mockNotification1, mockNotification2, mockNotification3]);
        componentAsAny.isExpanded.set(true);
        fixture.changeDetectorRef.detectChanges();

        component.clearAllNotifications();
        vi.advanceTimersByTime(0);

        expect(courseNotificationService.setNotificationStatus).toHaveBeenCalledWith(101, [1, 2], CourseNotificationViewingStatus.SEEN);
        expect(courseNotificationService.setNotificationStatusInMap).toHaveBeenCalledWith(101, [1, 2], CourseNotificationViewingStatus.SEEN);
        expect(courseNotificationService.decreaseNotificationCountBy).toHaveBeenCalledWith(101, 2);

        expect(courseNotificationService.setNotificationStatus).toHaveBeenCalledWith(102, [3], CourseNotificationViewingStatus.SEEN);
        expect(courseNotificationService.setNotificationStatusInMap).toHaveBeenCalledWith(102, [3], CourseNotificationViewingStatus.SEEN);
        expect(courseNotificationService.decreaseNotificationCountBy).toHaveBeenCalledWith(102, 1);
    });
});
