import {
    AfterViewInit,
    Component,
    ElementRef,
    EmbeddedViewRef,
    HostListener,
    OnDestroy,
    OnInit,
    TemplateRef,
    ViewContainerRef,
    afterRenderEffect,
    effect,
    inject,
    signal,
    viewChild,
    viewChildren,
} from '@angular/core';
import { ActivatedRoute, NavigationEnd, Router } from '@angular/router';
import { Observable, Subject, Subscription, firstValueFrom } from 'rxjs';
import { filter, takeUntil } from 'rxjs/operators';
import dayjs from 'dayjs/esm';

import { BarControlConfiguration, BarControlConfigurationProvider } from 'app/shared-ui/tab-bar/tab-bar';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { LtiService } from 'app/foundation/service/lti.service';
import { SidebarItem } from 'app/course/shared/course-sidebar/course-sidebar.component';
import {
    MODULE_FEATURE_ATHENA,
    MODULE_FEATURE_ATLAS,
    MODULE_FEATURE_HYPERION,
    MODULE_FEATURE_IRIS,
    MODULE_FEATURE_LECTURE,
    MODULE_FEATURE_LTI,
    MODULE_FEATURE_TUTORIALGROUP,
    PROFILE_LOCALCI,
} from 'app/app.constants';
import { FeatureToggle } from 'app/foundation/feature-toggle/feature-toggle.service';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { CourseStorageService } from 'app/course/manage/services/course-storage.service';
import { CourseConversationsService } from 'app/communication/service/course-conversations.service';
import { CourseAccessStorageService } from '../services/course-access-storage.service';
import { CourseSidebarService } from 'app/course/overview/services/course-sidebar.service';
import { Course, isCommunicationEnabled, isMessagingEnabled } from 'app/course/shared/entities/course.model';
import { toSignal } from '@angular/core/rxjs-interop';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { observeCourseBodyFill } from 'app/course/shared/course-base-container/course-body-fill.util';

/**
 * Type guard that checks whether a route-activated component provides a bar control configuration
 * (i.e. implements {@link BarControlConfigurationProvider}) so its controls can be rendered in the top bar.
 */
function providesBarControlConfiguration(componentRef: unknown): componentRef is BarControlConfigurationProvider {
    return typeof componentRef === 'object' && !!componentRef && 'controlConfiguration' in componentRef && !!(componentRef as BarControlConfigurationProvider).controlConfiguration;
}

/**
 * Base class that contains common functionality for course container components.
 * This abstract class is extended by CourseManagementContainerComponent and CourseOverviewComponent.
 */
@Component({
    template: '',
})
export abstract class BaseCourseContainerComponent implements OnInit, OnDestroy, AfterViewInit {
    protected courseManagementService = inject(CourseManagementService);
    protected courseStorageService = inject(CourseStorageService);
    protected route = inject(ActivatedRoute);
    protected courseConversationsService = inject(CourseConversationsService);
    protected router = inject(Router);
    protected courseAccessStorageService = inject(CourseAccessStorageService);
    protected profileService = inject(ProfileService);
    protected ltiService = inject(LtiService);
    protected courseSidebarService = inject(CourseSidebarService);
    protected localStorageService = inject(LocalStorageService);

    ngUnsubscribe = new Subject<void>();
    protected closeSidebarEventSubscription?: Subscription;
    protected openSidebarEventSubscription?: Subscription;
    protected subscription?: Subscription;
    protected ltiSubscription?: Subscription;
    protected loadCourseSubscription?: Subscription;

    courseId = signal<number>(0);
    course = signal<Course | undefined>(undefined);
    hasUnreadMessages = signal<boolean>(false);
    communicationRouteLoaded = signal<boolean>(false);

    atlasEnabled: boolean = false;
    lectureEnabled: boolean = false;
    irisEnabled: boolean = false;
    hyperionEnabled: boolean = false;
    athenaEnabled: boolean = false;
    ltiEnabled: boolean = false;
    tutorialGroupEnabled: boolean = false;
    localCIActive: boolean = false;
    isProduction: boolean = true;
    isTestServer: boolean = false;

    pageTitle = signal<string>('');
    isNavbarCollapsed = signal<boolean>(false);
    isSidebarCollapsed = signal<boolean>(false);
    isExamStarted = signal<boolean>(false);
    isShownViaLti = signal<boolean>(false);
    hasSidebar = signal<boolean>(false);

    private navigationEnd$ = this.router.events.pipe(filter((event) => event instanceof NavigationEnd));

    // Create a signal from the observable
    readonly navigationEnd = toSignal(this.navigationEnd$);

    sidebarItems = signal<SidebarItem[]>([]);
    conversationServiceInstantiated = signal<boolean>(false);
    checkedForUnreadMessages = signal<boolean>(false);

    protected controlsEmbeddedView?: EmbeddedViewRef<unknown>;
    controls = signal<TemplateRef<unknown> | undefined>(undefined);
    public controlConfiguration = signal<BarControlConfiguration | undefined>(undefined);
    protected controlsSubscription?: Subscription;
    protected vcSubscription?: Subscription;

    readonly controlsViewContainer = viewChild('controlsViewContainer', { read: ViewContainerRef });
    readonly controlsViewContainerAsList = viewChildren<ViewContainerRef>('controlsViewContainer');
    readonly courseBody = viewChild<ElementRef<HTMLElement>>('courseBodyContainer');

    protected readonly FeatureToggle = FeatureToggle;

    constructor() {
        // The container sits inside @if blocks, so it can be recreated; the cleanup disconnects the previous observer.
        afterRenderEffect((onCleanup) => {
            const courseBody = this.courseBody()?.nativeElement;
            if (courseBody) {
                onCleanup(observeCourseBodyFill(courseBody));
            }
        });

        effect(() => {
            const navEvent = this.navigationEnd();

            if (navEvent) {
                this.handleNavigationEndActions();
            }
        });

        effect(() => {
            const updatedCourse = this.course();
            const communicationRouteLoaded = this.communicationRouteLoaded();
            if (isCommunicationEnabled(updatedCourse) && communicationRouteLoaded) {
                this.setupConversationService();
            } else if (!isCommunicationEnabled(updatedCourse) && this.conversationServiceInstantiated()) {
                this.disableConversationService();
            }
        });

        effect(() => {
            const courseId = this.course()?.id;
            if (courseId) {
                this.courseStorageService.setCurrentCourse(courseId);
            }
        });
    }

    ngOnInit() {
        void this.initializeBaseCourseContainerComponent();
    }

    protected async initializeBaseCourseContainerComponent(): Promise<void> {
        this.openSidebarEventSubscription = this.courseSidebarService.openSidebar$.subscribe(() => {
            this.isSidebarCollapsed.set(true);
        });

        this.closeSidebarEventSubscription = this.courseSidebarService.closeSidebar$.subscribe(() => {
            this.isSidebarCollapsed.set(false);
        });

        this.isProduction = this.profileService.isProduction();
        this.isTestServer = this.profileService.isTestServer();
        this.atlasEnabled = this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATLAS);
        this.lectureEnabled = this.profileService.isModuleFeatureActive(MODULE_FEATURE_LECTURE);
        this.irisEnabled = this.profileService.isModuleFeatureActive(MODULE_FEATURE_IRIS);
        this.hyperionEnabled = this.profileService.isModuleFeatureActive(MODULE_FEATURE_HYPERION);
        this.athenaEnabled = this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATHENA);
        this.ltiEnabled = this.profileService.isModuleFeatureActive(MODULE_FEATURE_LTI);
        this.tutorialGroupEnabled = this.profileService.isModuleFeatureActive(MODULE_FEATURE_TUTORIALGROUP);
        this.localCIActive = this.profileService.isProfileActive(PROFILE_LOCALCI);

        this.getCollapseStateFromStorage();
        const storedCourse = this.courseStorageService.getCourse(this.courseId());

        this.course.set(storedCourse);

        // Notify the course access storage service that the course has been accessed
        if (storedCourse && this.isCourseActive(storedCourse)) {
            this.courseAccessStorageService.onCourseAccessed(
                this.courseId(),
                CourseAccessStorageService.STORAGE_KEY,
                CourseAccessStorageService.MAX_DISPLAYED_RECENTLY_ACCESSED_COURSES_OVERVIEW,
            );
        }

        await firstValueFrom(this.loadCourse());

        this.ltiSubscription = this.ltiService.isShownViaLti$.subscribe((isShownViaLti: boolean) => {
            this.isShownViaLti.set(isShownViaLti);
        });
    }

    abstract handleCourseIdChange(courseId: number): void;

    protected handleNavigationEndActions(): void {}

    protected abstract getSidebarItems(): SidebarItem[];

    protected abstract getHasSidebar(): boolean;

    protected abstract handleComponentActivation(componentRef: unknown): void;

    abstract handleToggleSidebar(): void;

    abstract loadCourse(): Observable<void>;

    ngAfterViewInit() {
        if (this.controlsViewContainer()) {
            this.tryRenderControls();
        }
        // Note: With signal-based viewChildren, we don't need to subscribe to changes.
        // The controls rendering is handled in onSubRouteActivate via the controlsSubscription.
    }

    ngOnDestroy() {
        this.controlsSubscription?.unsubscribe();
        this.vcSubscription?.unsubscribe();
        this.subscription?.unsubscribe();
        this.closeSidebarEventSubscription?.unsubscribe();
        this.openSidebarEventSubscription?.unsubscribe();
        this.ltiSubscription?.unsubscribe();
        this.loadCourseSubscription?.unsubscribe();
        this.courseStorageService.clearCurrentCourse();
        this.ngUnsubscribe.next();
        this.ngUnsubscribe.complete();
    }

    private disableConversationService() {
        this.conversationServiceInstantiated.set(false);
        this.courseConversationsService.disableConversationService();
    }

    /**
     * Accepts a component reference of the subcomponent rendered based on the current route.
     * If it provides a controlsConfiguration, we try to render the controls component
     */
    onSubRouteActivate(componentRef: unknown) {
        this.getPageTitle();
        const urlSegments = this.router.url.split('?')[0].split('/');
        this.communicationRouteLoaded.set(urlSegments.length > 3 && urlSegments[3] === 'communication');

        this.hasSidebar.set(this.getHasSidebar());
        if (providesBarControlConfiguration(componentRef)) {
            const provider = componentRef;
            this.controlConfiguration.set(provider.controlConfiguration);

            this.controlsSubscription = provider.controlConfiguration?.subject?.subscribe(async (controls: TemplateRef<unknown>) => {
                this.controls.set(controls);
                this.tryRenderControls();
                await firstValueFrom(provider.controlsRendered);
                this.tryRenderControls();
            });
        }

        this.handleComponentActivation(componentRef);
    }

    /**
     * Removes the controls component from the DOM and cancels the listener for controls changes.
     */
    onSubRouteDeactivate() {
        this.removeCurrentControlsView();
        this.controls.set(undefined);
        this.controlConfiguration.set(undefined);
        this.controlsSubscription?.unsubscribe();
    }

    private removeCurrentControlsView() {
        this.controlsEmbeddedView?.detach();
        this.controlsEmbeddedView?.destroy();
    }

    /**
     * Mounts the controls as specified by the currently mounted sub-route component to the ng-container in the top bar
     */
    tryRenderControls() {
        const controlsViewContainer = this.controlsViewContainer();
        if (this.controlConfiguration() && this.controls() && controlsViewContainer) {
            this.removeCurrentControlsView();
            this.controlsEmbeddedView = controlsViewContainer.createEmbeddedView(this.controls()!);
        }
    }

    setupConversationService() {
        const currentCourse = this.course();
        if (!currentCourse || (!isMessagingEnabled(currentCourse) && !isCommunicationEnabled(currentCourse))) {
            return;
        }
        if (!this.conversationServiceInstantiated() && this.communicationRouteLoaded()) {
            this.courseConversationsService
                .setUpConversationService(currentCourse)
                .pipe(takeUntil(this.ngUnsubscribe))
                .subscribe({
                    complete: () => {
                        this.conversationServiceInstantiated.set(true);
                        // service is fully set up, now we can subscribe to the respective observables
                        this.subscribeToHasUnreadMessages();
                    },
                    error: () => {
                        // Leave the service marked as not instantiated so that a later attempt sets it up again. The error
                        // itself has already been shown to the user by the service.
                    },
                });
        } else if (!this.checkedForUnreadMessages() && isMessagingEnabled(currentCourse)) {
            this.courseConversationsService.checkForUnreadMessages(currentCourse);
            this.subscribeToHasUnreadMessages();
            this.checkedForUnreadMessages.set(true);
        }
    }

    protected subscribeToHasUnreadMessages() {
        this.courseConversationsService.hasUnreadMessages$.pipe(takeUntil(this.ngUnsubscribe)).subscribe((hasUnreadMessages: boolean) => {
            this.hasUnreadMessages.set(hasUnreadMessages ?? false);
        });
    }

    @HostListener('window:keydown.Control.Shift.b', ['$event'])
    onKeyDownControlShiftB(event: Event) {
        event.preventDefault();
        this.toggleSidebar();
    }

    toggleSidebar() {
        this.handleToggleSidebar();
    }

    getPageTitle(): void {
        let activeRoute = this.route.snapshot;
        while (activeRoute.firstChild) {
            activeRoute = activeRoute.firstChild;
        }

        const routePageTitle: string = activeRoute.data?.pageTitle;

        if (routePageTitle) {
            this.pageTitle.set(routePageTitle);
        } else {
            this.pageTitle.set('');
        }
    }

    @HostListener('window:keydown.Control.m', ['$event'])
    onKeyDownControlM(event: Event) {
        event.preventDefault();
        this.toggleCollapseState();
    }

    getCollapseStateFromStorage() {
        const storedCollapseState: boolean | undefined = this.localStorageService.retrieve<boolean>('navbar.collapseState');
        if (storedCollapseState !== undefined) this.isNavbarCollapsed.set(storedCollapseState);
    }

    toggleCollapseState() {
        this.isNavbarCollapsed.update((value) => !value);
        this.localStorageService.store<boolean>('navbar.collapseState', this.isNavbarCollapsed());
    }

    /**
     * A course is active if the end date is after the current date or
     * end date is not set at all
     */
    isCourseActive(course: Course): boolean {
        return course.endDate ? dayjs(course.endDate).isAfter(dayjs()) : true;
    }
}
