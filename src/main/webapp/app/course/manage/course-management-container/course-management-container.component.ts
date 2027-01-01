import { AfterViewInit, Component, DestroyRef, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { CdkScrollable } from '@angular/cdk/scrolling';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NavigationEnd, RouterOutlet } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { Observable, Subject, of } from 'rxjs';
import { catchError, distinctUntilChanged, filter, map, startWith } from 'rxjs/operators';
import { NgClass, NgTemplateOutlet } from '@angular/common';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { AccountService } from 'app/core/auth/account.service';
import { findResolvedManagementCourse } from 'app/course/manage/services/course-management-resolve.service';

import { faChartBar } from '@fortawesome/free-solid-svg-icons/faChartBar';
import { faChevronLeft } from '@fortawesome/free-solid-svg-icons/faChevronLeft';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { faCircleNotch } from '@fortawesome/free-solid-svg-icons/faCircleNotch';
import { faClipboard } from '@fortawesome/free-solid-svg-icons/faClipboard';
import { faEye } from '@fortawesome/free-solid-svg-icons/faEye';
import { faFlag } from '@fortawesome/free-solid-svg-icons/faFlag';
import { faListAlt } from '@fortawesome/free-solid-svg-icons/faListAlt';
import { faQuestion } from '@fortawesome/free-solid-svg-icons/faQuestion';
import { faSync } from '@fortawesome/free-solid-svg-icons/faSync';
import { faTable } from '@fortawesome/free-solid-svg-icons/faTable';
import { faTableCells } from '@fortawesome/free-solid-svg-icons/faTableCells';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { faUndo } from '@fortawesome/free-solid-svg-icons/faUndo';
import { faWrench } from '@fortawesome/free-solid-svg-icons/faWrench';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { CourseExamArchiveButtonComponent } from 'app/shared-ui/components/buttons/course-exam-archive-button/course-exam-archive-button.component';
import { CourseSidebarComponent, SidebarItem } from 'app/course/shared/course-sidebar/course-sidebar.component';
import { EventManager } from 'app/foundation/service/event-manager.service';
import { BaseCourseContainerComponent } from 'app/course/shared/course-base-container/course-base-container.component';
import { CourseSidebarItemService } from 'app/course/shared/services/sidebar-item.service';
import { CourseTitleBarComponent } from 'app/course/shared/course-title-bar/course-title-bar.component';
import { HasAnyAuthorityDirective } from 'app/foundation/auth/has-any-authority.directive';
import { ActionType, EntitySummaryCategory } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { lostBonusWarning, summaryCategories } from 'app/shared-ui/delete-dialog/entity-summary.util';
import { CourseConversationsService } from 'app/communication/service/course-conversations.service';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { CourseAdminService } from 'app/course/manage/services/course-admin.service';
import { ButtonSize } from 'app/shared-ui/components/buttons/button/button.component';
import { SidebarView, isPageTitleView, isSidebarView } from 'app/course/shared/sidebar-view.interface';
import { Course, isCommunicationEnabled } from 'app/course/shared/entities/course.model';
import { CourseSummaryDTO } from 'app/course/shared/entities/course-summary.model';
import { CourseOperationProgressDTO, CourseOperationStatus, CourseOperationType } from 'app/course/shared/entities/course-operation-progress.model';
import { CourseOperationProgressComponent } from 'app/course/manage/course-operation-progress/course-operation-progress.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { toSignal } from '@angular/core/rxjs-interop';
import { IS_AT_LEAST_ADMIN } from 'app/foundation/constants/authority.constants';
import { Subscription } from 'rxjs';
import { convertDateFromServer } from 'app/foundation/util/date.utils';
import { AutoOrchestrationNotificationService } from 'app/atlas/shared/services/auto-orchestration-notification.service';
import { MODULE_FEATURE_ATLASLLM } from 'app/app.constants';

@Component({
    selector: 'jhi-course-management-container',
    templateUrl: './course-management-container.component.html',
    styleUrls: ['../../shared/course-base-container/course-base-container.component.css', 'course-management-container.component.css'],
    providers: [CourseConversationsService],
    imports: [
        CdkScrollable,
        NgClass,
        RouterOutlet,
        NgTemplateOutlet,
        CourseSidebarComponent,
        CourseExamArchiveButtonComponent,
        CourseTitleBarComponent,
        DeleteButtonDirective,
        HasAnyAuthorityDirective,
        FaIconComponent,
        CourseOperationProgressComponent,
        ArtemisTranslatePipe,
    ],
})
export class CourseManagementContainerComponent extends BaseCourseContainerComponent implements OnInit, OnDestroy, AfterViewInit {
    private readonly destroyRef = inject(DestroyRef);
    private readonly eventManager = inject(EventManager);
    private readonly featureToggleService = inject(FeatureToggleService);
    private readonly sidebarItemService = inject(CourseSidebarItemService);
    private readonly courseAdminService = inject(CourseAdminService);
    private readonly websocketService = inject(WebsocketService);
    private readonly accountService = inject(AccountService);
    private readonly autoOrchestrationNotificationService = inject(AutoOrchestrationNotificationService);

    private autoOrchestrationCourseId?: number;
    private autoOrchestrationActive = false;

    protected readonly faTimes = faTimes;
    protected readonly faEye = faEye;
    protected readonly faWrench = faWrench;
    protected readonly faTable = faTable;
    protected readonly faFlag = faFlag;
    protected readonly faListAlt = faListAlt;
    protected readonly faChartBar = faChartBar;
    protected readonly faClipboard = faClipboard;
    protected readonly faSync = faSync;
    protected readonly faCircleNotch = faCircleNotch;
    protected readonly faChevronRight = faChevronRight;
    protected readonly faChevronLeft = faChevronLeft;
    protected readonly faQuestion = faQuestion;
    protected readonly faTrash = faTrash;
    protected readonly faUndo = faUndo;

    protected readonly ButtonSize = ButtonSize;
    protected readonly ActionType = ActionType;
    protected readonly IS_AT_LEAST_ADMIN = IS_AT_LEAST_ADMIN;

    // Keep progressSubscription as it needs manual management due to dynamic re-subscription
    private progressSubscription?: Subscription;
    // Keep courseSub as it needs manual management due to dynamic re-subscription on course change
    private courseSub?: Subscription;
    // Keep eventSubscriber as EventManager.subscribe() returns Subscription, not Observable
    private eventSubscriber?: Subscription;

    operationProgress = signal<CourseOperationProgressDTO | undefined>(undefined);
    // The course whose completed deletion was already announced to the course lists
    private announcedDeletionOfCourseId?: number;

    private learningPathsActive = signal(false);
    gocastEnabled = false;
    private presentationAssessmentsActive = signal(false);
    private smartQuizzesActive = signal(false);
    isSettingsPage = signal(false);

    // Stream of finalized URLs (after redirects), seeded with the current URL for reloads
    private readonly finalizedUrl$ = this.router.events.pipe(
        filter((routerEvent): routerEvent is NavigationEnd => routerEvent instanceof NavigationEnd),
        map((navigationEndEvent) => navigationEndEvent.urlAfterRedirects ?? navigationEndEvent.url),
        startWith(this.router.url),
        distinctUntilChanged(),
    );

    readonly removePadding = toSignal(this.finalizedUrl$.pipe(map((currentUrl) => currentUrl.includes('test-runs') && currentUrl.includes('conduction'))), {
        initialValue: this.router.url.includes('test-runs') && this.router.url.includes('conduction'),
    });
    readonly hasTransparentCourseBody = toSignal(this.finalizedUrl$.pipe(map(() => this.activeRouteHasData('transparentCourseBody'))), {
        initialValue: this.activeRouteHasData('transparentCourseBody'),
    });

    private activeRouteHasData(dataKey: string): boolean {
        let activeRoute = this.route.snapshot;
        while (activeRoute.firstChild) {
            activeRoute = activeRoute.firstChild;
        }
        return activeRoute.data?.[dataKey] === true;
    }

    // we cannot use signals here because the child component doesn't expect it
    dialogErrorSource = new Subject<string>();
    dialogError$ = this.dialogErrorSource.asObservable();

    activatedComponentReference = signal<SidebarView | undefined>(undefined);

    override ngOnInit() {
        void this.initializeCourseManagementContainerComponent();
    }

    private async initializeCourseManagementContainerComponent(): Promise<void> {
        this.gocastEnabled = this.profileService.isGocastEnabled();
        this.finalizedUrl$
            .pipe(
                map(() => Number(this.route.snapshot.firstChild?.params['courseId'])),
                filter((id) => id > 0),
                distinctUntilChanged(),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe((id) => this.handleCourseIdChange(id));
        this.checkIfSettingsPage();

        this.featureToggleService
            .getFeatureToggleActive(FeatureToggle.LearningPaths)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe((isActive) => {
                this.learningPathsActive.set(isActive);
            });

        this.featureToggleService
            .getFeatureToggleActive(FeatureToggle.PresentationAssessments)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe((isActive) => {
                this.presentationAssessmentsActive.set(isActive);
                this.sidebarItems.set(this.getSidebarItems());
            });

        this.featureToggleService
            .getFeatureToggleActive(FeatureToggle.SmartQuizzes)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe((isActive) => {
                this.smartQuizzesActive.set(isActive);
                this.sidebarItems.set(this.getSidebarItems());
            });

        this.featureToggleService
            .getFeatureToggleActive(FeatureToggle.AtlasAgent)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe((isActive) => {
                // The runtime toggle alone is not enough. Auto orchestration runs only where AtlasLLM is configured,
                // and without it nothing ever publishes to the topic, so subscribing would open a channel that stays
                // silent forever.
                this.autoOrchestrationActive = isActive && this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATLASLLM);
                const currentCourseId = this.courseId();
                if (this.autoOrchestrationActive && currentCourseId !== undefined) {
                    this.subscribeToAutoOrchestrationNotifications(currentCourseId);
                } else if (!this.autoOrchestrationActive && this.autoOrchestrationCourseId !== undefined) {
                    this.autoOrchestrationNotificationService.unsubscribeFromCourse(this.autoOrchestrationCourseId);
                    this.autoOrchestrationCourseId = undefined;
                }
            });

        await super.initializeBaseCourseContainerComponent();

        // Subscribe to course modifications and reload the course after a change.
        this.eventSubscriber = this.eventManager.subscribe('courseModification', () => {
            this.refreshCourse(false);
        });
    }

    protected override handleNavigationEndActions(): void {
        this.checkIfSettingsPage();
    }

    private checkIfSettingsPage() {
        const currentUrl = this.router.url;
        const isSettingsPage = currentUrl.endsWith(`/course-management/${this.courseId()}/settings`);
        this.isSettingsPage.set(isSettingsPage);
    }

    handleCourseIdChange(courseId: number): void {
        const previousCourseId = this.courseId();
        this.courseId.set(courseId);
        // The base container loads the initial course. An in-place course switch needs its own load.
        if (previousCourseId && previousCourseId !== courseId) {
            this.refreshCourse(true);
        }
        this.subscribeToOperationProgress(courseId);
        this.subscribeToAutoOrchestrationNotifications(courseId);
    }

    private subscribeToAutoOrchestrationNotifications(courseId: number) {
        if (!this.autoOrchestrationActive) {
            return;
        }
        if (this.autoOrchestrationCourseId === courseId) {
            return;
        }
        if (this.autoOrchestrationCourseId !== undefined) {
            this.autoOrchestrationNotificationService.unsubscribeFromCourse(this.autoOrchestrationCourseId);
        }
        this.autoOrchestrationNotificationService.subscribeToCourse(courseId);
        this.autoOrchestrationCourseId = courseId;
    }

    private subscribeToOperationProgress(courseId: number) {
        // Unsubscribe from previous subscription if any
        this.progressSubscription?.unsubscribe();

        const topic = `/topic/courses/${courseId}/operation-progress`;
        this.progressSubscription = this.websocketService.subscribe<CourseOperationProgressDTO>(topic).subscribe((progress) => {
            if (progress.startedAt) {
                progress.startedAt = convertDateFromServer(progress.startedAt);
            }
            this.operationProgress.set(progress);
            this.announceCompletedDeletion(courseId, progress);
        });
        this.recoverRunningDeletion(courseId);
    }

    /**
     * The course is deleted in the background, so the course lists are told about it when the server reports the end of the
     * deletion, not when the request was accepted. This is announced once per course, however many progress messages arrive.
     */
    private announceCompletedDeletion(courseId: number, progress: CourseOperationProgressDTO): void {
        if (progress.operationType !== CourseOperationType.DELETE || progress.status !== CourseOperationStatus.COMPLETED || this.announcedDeletionOfCourseId === courseId) {
            return;
        }
        this.announcedDeletionOfCourseId = courseId;
        this.eventManager.broadcast({
            name: 'courseListModification',
            content: 'artemisApp.course.deleted',
        });
    }

    /**
     * Shows the progress of a course deletion that is already running when the page is loaded, e.g. after a reload during the deletion.
     * The status endpoint is only open to administrators, who are the only ones who can delete a course. Nothing is shown, and no error
     * is reported, when there is no running deletion or the status cannot be read.
     */
    private recoverRunningDeletion(courseId: number): void {
        if (!this.accountService.hasAdministratorAccess()) {
            return;
        }
        this.courseAdminService
            .getOperationProgress(courseId)
            .pipe(
                catchError(() => of(undefined)),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe((response) => {
                const progress = response?.body;
                if (
                    progress?.operationType === CourseOperationType.DELETE &&
                    progress.status === CourseOperationStatus.IN_PROGRESS &&
                    courseId === this.courseId() &&
                    !this.operationProgress()
                ) {
                    this.operationProgress.set(progress);
                }
            });
    }

    closeProgress() {
        const progress = this.operationProgress();
        this.operationProgress.set(undefined);
        if (progress?.operationType === CourseOperationType.DELETE) {
            void this.router.navigate(['/courses']);
        }
    }

    private refreshCourse(useResolvedCourse: boolean): void {
        this.courseSub?.unsubscribe();
        this.courseSub = this.loadCourse(useResolvedCourse).subscribe();
    }

    loadCourse(useResolvedCourse = true): Observable<void> {
        const id = this.courseId();
        const resolved = useResolvedCourse ? findResolvedManagementCourse(this.route.snapshot.firstChild, id) : undefined;
        const course$ = resolved ? of(resolved) : this.courseManagementService.findForManagement(id).pipe(map((res) => res.body));
        return course$.pipe(
            map((course) => {
                if (course && id === this.courseId()) {
                    this.storeCourseIfAbsent(course);
                    this.course.set(course);
                    this.sidebarItems.set(this.getSidebarItems());
                }
            }),
        );
    }

    private storeCourseIfAbsent(course: Course): void {
        if (course.id && !this.courseStorageService.getCourse(course.id)) {
            this.courseStorageService.updateCourse(course);
        }
    }

    protected getHasSidebar(): boolean {
        let activeRoute = this.route.snapshot;
        while (activeRoute.firstChild) {
            activeRoute = activeRoute.firstChild;
            if (activeRoute.data?.hasSidebar) {
                return true;
            }
        }
        return this.communicationRouteLoaded();
    }

    protected handleComponentActivation(componentRef: unknown): void {
        const sidebarView = isSidebarView(componentRef) ? componentRef : undefined;
        this.activatedComponentReference.set(sidebarView);
        if (sidebarView) {
            this.isSidebarCollapsed.set(sidebarView.isCollapsed());
        }
        if (isPageTitleView(componentRef)) {
            // Show the page title inside the conversations sidebar header, mirroring the student overview.
            componentRef.setPageTitle(this.pageTitle());
        }
        // if we don't scroll to the top, the page will be scrolled to the last position which is not expected by the user
        if (this.courseBody()) {
            this.courseBody()!.nativeElement.scrollTop = 0;
        }
    }

    handleToggleSidebar(): void {
        const ref = this.activatedComponentReference();
        if (!ref) {
            return;
        }
        ref.toggleSidebar();
        this.isSidebarCollapsed.set(ref.isCollapsed());
    }

    override getSidebarItems(): SidebarItem[] {
        const sidebarItems: SidebarItem[] = [];
        const currentCourse = this.course();

        if (!currentCourse) {
            return [];
        }
        const courseId = this.courseId();
        const isInstructor = currentCourse.isAtLeastInstructor;
        const isEditor = currentCourse.isAtLeastEditor;

        // 1. Overview
        sidebarItems.push({
            routerLink: courseId ? `${courseId}` : '',
            icon: faTableCells,
            title: 'Overview',
            translation: 'artemisApp.course.overview',
            hidden: false,
            isPrefix: true,
        });

        // 2–7. Content items (same order as Explore Artemis cards)
        sidebarItems.push(this.sidebarItemService.getExercisesItem(courseId));
        if (this.lectureEnabled && isEditor) {
            sidebarItems.push(this.sidebarItemService.getLecturesItem(courseId));
        }
        if (currentCourse.isAtLeastTutor && this.presentationAssessmentsActive() && currentCourse.presentationAssessmentsEnabled) {
            sidebarItems.push(this.sidebarItemService.getPresentationAssessmentsItem(courseId));
        }
        sidebarItems.push(...this.addTutorialGroupsItem(currentCourse, isInstructor));
        sidebarItems.push(this.sidebarItemService.getExamsItem(courseId));
        if (this.atlasEnabled && isEditor) {
            sidebarItems.push(this.sidebarItemService.getCompetenciesManagementItem(courseId));
        }
        sidebarItems.push(this.sidebarItemService.getFaqManagementItem(courseId));

        // 8+. Other management items
        if (this.atlasEnabled && this.hyperionEnabled && isEditor && this.smartQuizzesActive()) {
            sidebarItems.push(this.sidebarItemService.getQuizQuestionPoolItem(courseId));
        }
        sidebarItems.push(...this.addCommunicationItem(currentCourse));
        if (isInstructor) {
            sidebarItems.push(...this.getIrisSettingsItem(), ...this.getAthenaSettingsItem());
        }
        sidebarItems.push(this.sidebarItemService.getAssessmentDashboardItem(courseId));
        if (this.atlasEnabled && isEditor && this.learningPathsActive()) {
            sidebarItems.push(this.sidebarItemService.getLearningPathManagementItem(courseId));
        }
        if (isInstructor) {
            sidebarItems.push(this.sidebarItemService.getScoresItem(courseId));
        }
        sidebarItems.push(this.sidebarItemService.getStatisticsItem(courseId));
        if (isInstructor) {
            if (this.localCIActive) {
                sidebarItems.push(this.sidebarItemService.getBuildQueueItem(courseId));
            }
            if (this.gocastEnabled) {
                sidebarItems.push(this.sidebarItemService.getGocastBindingItem(courseId));
            }
            if (this.ltiEnabled && currentCourse.onlineCourse) {
                sidebarItems.push(this.sidebarItemService.getLtiConfigurationItem(courseId));
            }
            sidebarItems.push(this.sidebarItemService.getCourseSettingsItem(courseId));
        } else if (currentCourse.isAtLeastTutor) {
            // Only instructors can edit the course. Tutors and editors can still manage their own notifications.
            sidebarItems.push(this.sidebarItemService.getNotificationSettingsItem(courseId));
        }

        return sidebarItems;
    }

    private addTutorialGroupsItem(currentCourse: Course, isInstructor = false) {
        const tutorialGroupsItem: SidebarItem[] = [];
        if (this.tutorialGroupEnabled && (currentCourse.tutorialGroupsConfiguration || isInstructor)) {
            tutorialGroupsItem.push(this.sidebarItemService.getTutorialGroupsItem(this.courseId()));
        }
        return tutorialGroupsItem;
    }

    private addCommunicationItem(currentCourse: Course) {
        const communicationItem: SidebarItem[] = [];
        if (currentCourse.isAtLeastInstructor || isCommunicationEnabled(currentCourse)) {
            communicationItem.push(this.sidebarItemService.getCommunicationsItem(this.courseId()));
        }
        return communicationItem;
    }

    private getIrisSettingsItem() {
        const irisItems: SidebarItem[] = [];
        if (this.irisEnabled) {
            irisItems.push(this.sidebarItemService.getIrisSettingsItem(this.courseId()));
        }
        return irisItems;
    }

    private getAthenaSettingsItem() {
        const athenaItems: SidebarItem[] = [];
        if (this.athenaEnabled) {
            athenaItems.push(this.sidebarItemService.getAthenaSettingsItem(this.courseId()));
        }
        return athenaItems;
    }

    override ngOnDestroy() {
        super.ngOnDestroy();
        this.courseSub?.unsubscribe();
        this.progressSubscription?.unsubscribe();
        this.eventSubscriber?.unsubscribe();
        if (this.autoOrchestrationCourseId !== undefined) {
            this.autoOrchestrationNotificationService.unsubscribeFromCourse(this.autoOrchestrationCourseId);
            this.autoOrchestrationCourseId = undefined;
        }
    }

    fetchCourseDeletionSummary(): Observable<EntitySummaryCategory[]> {
        const courseId = this.course()?.id;
        if (!courseId) {
            return of([]);
        }

        return this.courseAdminService
            .getCourseSummary(courseId)
            .pipe(
                map((response) =>
                    response.body ? summaryCategories([lostBonusWarning(response.body.examsLosingBonus), ...this.buildDeletionSummaryCategories(response.body)]) : [],
                ),
            );
    }

    private buildDeletionSummaryCategories(summary: CourseSummaryDTO): EntitySummaryCategory[] {
        const categories: EntitySummaryCategory[] = [];
        const prefix = 'artemisApp.course.delete.summary';

        // Users
        categories.push({
            titleKey: `${prefix}.category.users`,
            items: [
                { labelKey: `${prefix}.numberOfStudents`, value: summary.numberOfStudents },
                { labelKey: `${prefix}.numberOfTutors`, value: summary.numberOfTutors },
                { labelKey: `${prefix}.numberOfEditors`, value: summary.numberOfEditors },
                { labelKey: `${prefix}.numberOfInstructors`, value: summary.numberOfInstructors },
            ],
        });

        // Course Structure (delete-only: these are permanently deleted)
        categories.push({
            titleKey: `${prefix}.category.courseStructure`,
            items: [
                { labelKey: `${prefix}.numberOfExams`, value: summary.numberOfExams },
                { labelKey: `${prefix}.numberOfLectures`, value: summary.numberOfLectures },
                { labelKey: `${prefix}.numberOfCompetencies`, value: summary.numberOfCompetencies },
                { labelKey: `${prefix}.numberOfFaqs`, value: summary.numberOfFaqs },
                { labelKey: `${prefix}.numberOfTutorialGroups`, value: summary.numberOfTutorialGroups },
            ],
        });

        // Exercises (delete-only: breakdown by type)
        categories.push({
            titleKey: `${prefix}.category.exercises`,
            items: [
                { labelKey: `${prefix}.numberOfProgrammingExercises`, value: summary.numberOfProgrammingExercises },
                { labelKey: `${prefix}.numberOfTextExercises`, value: summary.numberOfTextExercises },
                { labelKey: `${prefix}.numberOfModelingExercises`, value: summary.numberOfModelingExercises },
                { labelKey: `${prefix}.numberOfQuizExercises`, value: summary.numberOfQuizExercises },
                { labelKey: `${prefix}.numberOfFileUploadExercises`, value: summary.numberOfFileUploadExercises },
            ],
        });

        // Student Work
        categories.push({
            titleKey: `${prefix}.category.studentWork`,
            items: [
                { labelKey: `${prefix}.numberOfParticipations`, value: summary.numberOfParticipations },
                { labelKey: `${prefix}.numberOfSubmissions`, value: summary.numberOfSubmissions },
                { labelKey: `${prefix}.numberOfResults`, value: summary.numberOfResults },
            ],
        });

        // Communication
        categories.push({
            titleKey: `${prefix}.category.communication`,
            items: [
                { labelKey: `${prefix}.numberOfConversations`, value: summary.numberOfConversations },
                { labelKey: `${prefix}.numberOfPosts`, value: summary.numberOfPosts },
                { labelKey: `${prefix}.numberOfReplies`, value: summary.numberOfAnswerPosts },
            ],
        });

        // Learning Data
        categories.push({
            titleKey: `${prefix}.category.learningData`,
            items: [
                { labelKey: `${prefix}.numberOfCompetencyProgress`, value: summary.numberOfCompetencyProgress },
                { labelKey: `${prefix}.numberOfLearnerProfiles`, value: summary.numberOfLearnerProfiles },
            ],
        });

        // AI Data
        categories.push({
            titleKey: `${prefix}.category.aiData`,
            items: [
                { labelKey: `${prefix}.numberOfIrisChatSessions`, value: summary.numberOfIrisChatSessions },
                { labelKey: `${prefix}.numberOfLLMTraces`, value: summary.numberOfLLMTraces },
            ],
        });

        // Infrastructure
        categories.push({
            titleKey: `${prefix}.category.infrastructure`,
            items: [{ labelKey: `${prefix}.numberOfBuilds`, value: summary.numberOfBuilds }],
        });

        return categories;
    }

    /**
     * Deletes the course
     * @param courseId id the course that will be deleted
     */
    deleteCourse(courseId: number) {
        this.courseAdminService.delete(courseId).subscribe({
            next: () => {
                // The server accepted the deletion and runs it in the background. This only ends the confirmation dialog: the progress
                // overlay shows the live progress, the course lists are told when the deletion is completed (see announceCompletedDeletion),
                // and the user is taken to the courses when the overlay is closed.
                this.dialogErrorSource.next('');
            },
            error: (error: HttpErrorResponse) => this.dialogErrorSource.next(error.message),
        });
    }

    fetchCourseResetSummary(): Observable<EntitySummaryCategory[]> {
        const courseId = this.course()?.id;
        if (!courseId) {
            return of([]);
        }

        return this.courseAdminService
            .getCourseSummary(courseId)
            .pipe(
                map((response) => (response.body ? summaryCategories([lostBonusWarning(response.body.examsLosingBonus), ...this.buildResetSummaryCategories(response.body)]) : [])),
            );
    }

    private buildResetSummaryCategories(summary: CourseSummaryDTO): EntitySummaryCategory[] {
        const prefix = 'artemisApp.course.reset.summary';

        return [
            // Users (to be removed - instructors stay)
            {
                titleKey: `${prefix}.category.users`,
                items: [
                    { labelKey: `${prefix}.numberOfStudents`, value: summary.numberOfStudents },
                    { labelKey: `${prefix}.numberOfTutors`, value: summary.numberOfTutors },
                    { labelKey: `${prefix}.numberOfEditors`, value: summary.numberOfEditors },
                ],
            },
            // Student Work (reset-only: participations, submissions, and results)
            {
                titleKey: `${prefix}.category.studentWork`,
                items: [
                    { labelKey: `${prefix}.numberOfParticipations`, value: summary.numberOfParticipations },
                    { labelKey: `${prefix}.numberOfSubmissions`, value: summary.numberOfSubmissions },
                    { labelKey: `${prefix}.numberOfResults`, value: summary.numberOfResults },
                ],
            },
            // Communication
            {
                titleKey: `${prefix}.category.communication`,
                items: [
                    { labelKey: `${prefix}.numberOfConversations`, value: summary.numberOfConversations },
                    { labelKey: `${prefix}.numberOfPosts`, value: summary.numberOfPosts },
                    { labelKey: `${prefix}.numberOfReplies`, value: summary.numberOfAnswerPosts },
                ],
            },
            // Learning Data
            {
                titleKey: `${prefix}.category.learningData`,
                items: [
                    { labelKey: `${prefix}.numberOfCompetencyProgress`, value: summary.numberOfCompetencyProgress },
                    { labelKey: `${prefix}.numberOfLearnerProfiles`, value: summary.numberOfLearnerProfiles },
                ],
            },
            // AI Data
            {
                titleKey: `${prefix}.category.aiData`,
                items: [
                    { labelKey: `${prefix}.numberOfIrisChatSessions`, value: summary.numberOfIrisChatSessions },
                    { labelKey: `${prefix}.numberOfLLMTraces`, value: summary.numberOfLLMTraces },
                ],
            },
            // Infrastructure
            {
                titleKey: `${prefix}.category.infrastructure`,
                items: [{ labelKey: `${prefix}.numberOfBuilds`, value: summary.numberOfBuilds }],
            },
            // Items to Reset (reset-only: structure preserved but data cleared)
            {
                titleKey: `${prefix}.category.itemsToReset`,
                items: [
                    { labelKey: `${prefix}.numberOfExercises`, value: summary.numberOfExercises },
                    { labelKey: `${prefix}.numberOfExams`, value: summary.numberOfExams },
                ],
            },
        ];
    }

    /**
     * Resets the course by removing all student data while preserving the course structure
     * @param courseId id of the course that will be reset
     */
    resetCourse(courseId: number) {
        this.courseAdminService.reset(courseId).subscribe({
            next: () => {
                this.eventManager.broadcast({
                    name: 'courseModification',
                    content: 'artemisApp.course.reset',
                });
                this.dialogErrorSource.next('');
            },
            error: (error: HttpErrorResponse) => this.dialogErrorSource.next(error.message),
        });
    }
}
