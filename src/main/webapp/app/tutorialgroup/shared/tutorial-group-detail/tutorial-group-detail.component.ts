import { TumAetUiTableDirective } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableEmptyLayoutActionsDirective, TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { Component, computed, inject, input, output, signal, viewChild } from '@angular/core';
import { NgClass } from '@angular/common';
import dayjs, { Dayjs } from 'dayjs/esm';
import { TutorialGroupDetailData } from 'app/tutorialgroup/shared/entities/tutorial-group.model';
import { ProfilePictureComponent } from 'app/shared-ui/profile-picture/profile-picture.component';
import { addPublicFilePrefix } from 'app/app.constants';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { CourseSidebarToggleButtonComponent } from 'app/course/shared/course-sidebar-toggle-button/course-sidebar-toggle-button.component';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faBuildingColumns } from '@fortawesome/free-solid-svg-icons/faBuildingColumns';
import { faCalendar } from '@fortawesome/free-solid-svg-icons/faCalendar';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faCircleExclamation } from '@fortawesome/free-solid-svg-icons/faCircleExclamation';
import { faCirclePlay } from '@fortawesome/free-solid-svg-icons/faCirclePlay';
import { faClock } from '@fortawesome/free-solid-svg-icons/faClock';
import { faFlag } from '@fortawesome/free-solid-svg-icons/faFlag';
import { faMapPin } from '@fortawesome/free-solid-svg-icons/faMapPin';
import { faPenToSquare } from '@fortawesome/free-solid-svg-icons/faPenToSquare';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { faQuestion } from '@fortawesome/free-solid-svg-icons/faQuestion';
import { faTag } from '@fortawesome/free-solid-svg-icons/faTag';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { faUsers } from '@fortawesome/free-solid-svg-icons/faUsers';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { TutorialGroupSession } from 'app/tutorialgroup/shared/entities/tutorial-group-session.model';
import { FormsModule } from '@angular/forms';
import { ChartSeriesEntry } from 'app/shared-ui/chart/chart-data.model';
import { singleSeriesChart } from 'app/shared-ui/chart/tum-aet-ui-chart-adapters';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDoughnutChartComponent, TumAetUiDoughnutChartConfig } from '@tumaet/ui-angular/chart';
import { TumAetUiSelectButtonComponent } from '@tumaet/ui-angular/select-button';
import { TranslateService } from '@ngx-translate/core';
import { TutorialGroupDetailSessionStatusIndicatorComponent } from 'app/tutorialgroup/shared/tutorial-group-detail-session-status-indicator/tutorial-group-detail-session-status-indicator.component';
import { Router, RouterLink } from '@angular/router';
import { OneToOneChatService } from 'app/communication/conversations/service/one-to-one-chat.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { getCurrentLocaleSignal } from 'app/foundation/util/global.utils';
import { LectureService } from 'app/lecture/manage/services/lecture.service';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { attendanceColor, attendancePercentageLabel, formatAverageAttendance } from 'app/tutorialgroup/shared/util/tutorial-group-utilization';
import {
    TutorialSessionCreateOrEditModalComponent,
    UpdateTutorialGroupSessionData,
} from 'app/tutorialgroup/manage/tutorial-group-session-create-or-edit-modal/tutorial-session-create-or-edit-modal.component';
import { TutorialSessionCancelModalComponent } from 'app/tutorialgroup/manage/tutorial-group-session-cancel-modal/tutorial-session-cancel-modal.component';
import { CreateOrUpdateTutorialGroupSessionRequest } from 'app/openapi/model/create-or-update-tutorial-group-session-request';

interface TutorialGroupDetailSession {
    id: number;
    date: string;
    time: string;
    location: string;
    isCancelled: boolean;
    isCancelledByFreePeriod: boolean;
    locationChanged: boolean;
    timeChanged: boolean;
    dateChanged: boolean;
    attendance?: string;
}

export interface ModifyTutorialGroupSessionEvent {
    courseId: number;
    tutorialGroupId: number;
    tutorialGroupSessionId: number;
}

export interface CancelTutorialGroupSessionEvent extends ModifyTutorialGroupSessionEvent {
    explanation?: string;
}

export interface UpdateTutorialGroupSessionEvent {
    courseId: number;
    tutorialGroupId: number;
    tutorialGroupSessionId: number;
    updateTutorialGroupSessionRequest: CreateOrUpdateTutorialGroupSessionRequest;
}

export interface CreateTutorialGroupSessionEvent {
    courseId: number;
    tutorialGroupId: number;
    createTutorialGroupSessionRequest: CreateOrUpdateTutorialGroupSessionRequest;
}

export interface DeleteTutorialGroupEvent {
    courseId: number;
    tutorialGroupId: number;
}

type ListOption = 'all-sessions' | 'future-sessions';

/**
 * Access levels for the tutorial group detail component.
 *
 * The numeric values are intentionally ordered so they can be compared directly.
 * `STUDENT` is used for the student-facing detail view, where no management
 * actions are available. Higher levels progressively unlock management actions
 * such as accessing registrations, editing or deleting the group, and creating,
 * editing, cancelling, activating, or deleting sessions.
 */
export enum TutorialGroupDetailAccessLevel {
    STUDENT = 0,
    TUTOR_OF_OTHER_GROUP_OR_EDITOR_OR_INSTRUCTOR_OF_OTHER_COURSE = 1,
    TUTOR_OF_GROUP = 2,
    EDITOR_OF_GROUP = 3,
    INSTRUCTOR_OF_GROUP_OR_ADMIN = 4,
}

@Component({
    selector: 'jhi-tutorial-group-detail',
    imports: [
        TumAetUiTableDirective,
        TumAetUiTableEmptyLayoutActionsDirective,
        TumAetUiTableLayoutComponent,
        ProfilePictureComponent,
        FaIconComponent,
        TranslateDirective,
        FormsModule,
        TumAetUiButtonDirective,
        TumAetUiDoughnutChartComponent,
        TumAetUiSelectButtonComponent,
        TutorialGroupDetailSessionStatusIndicatorComponent,
        NgClass,
        RouterLink,
        TumAetUiConfirmDialogComponent,
        TutorialSessionCreateOrEditModalComponent,
        TutorialSessionCancelModalComponent,
        TumAetUiTooltipDirective,
        CourseSidebarToggleButtonComponent,
    ],
    providers: [TumAetUiConfirmationService],
    templateUrl: './tutorial-group-detail.component.html',
    styleUrl: './tutorial-group-detail.component.css',
})
export class TutorialGroupDetailComponent {
    private readonly currentTutorialLecture = inject(LectureService).currentTutorialLecture;
    private translateService = inject(TranslateService);
    private oneToOneChatService = inject(OneToOneChatService);
    private alertService = inject(AlertService);
    private confirmationService = inject(TumAetUiConfirmationService);
    private router = inject(Router);

    protected readonly faFlag = faFlag;
    protected readonly faUsers = faUsers;
    protected readonly faTag = faTag;
    protected readonly faCircleExclamation = faCircleExclamation;
    protected readonly faCalendar = faCalendar;
    protected readonly faClock = faClock;
    protected readonly faMapPin = faMapPin;
    protected readonly faBuildingColumns = faBuildingColumns;
    protected readonly faQuestion = faQuestion;
    protected readonly faCheck = faCheck;
    protected readonly faPenToSquare = faPenToSquare;
    protected readonly faPlus = faPlus;
    protected readonly faTrash = faTrash;
    protected readonly faBan = faBan;
    protected readonly faCirclePlay = faCirclePlay;
    protected readonly TutorialGroupDetailManagementAccessLevel = TutorialGroupDetailAccessLevel;

    private currentLocale = getCurrentLocaleSignal(this.translateService);
    // Both come from the server, which computes them once for the list and for this page.
    private attendancePercentage = computed<number | undefined>(() => this.tutorialGroup().attendancePercentage);
    private averageAttendance = computed<number | undefined>(() => this.tutorialGroup().averageAttendance);
    private sessionModal = viewChild.required<TutorialSessionCreateOrEditModalComponent>('sessionModal');
    private cancelSessionModal = viewChild.required<TutorialSessionCancelModalComponent>('cancelSessionModal');

    tutorialGroup = input.required<TutorialGroupDetailData>();
    courseId = input.required<number>();
    /**
     * The current tutorial lecture of this course, which the tutorial groups page of a student determines. The link goes to the page of a student, also
     * from course management, and a tutorial lecture of another course that the user visited before is not shown.
     */
    protected readonly currentTutorialLectureId = computed(() => (this.currentTutorialLecture?.courseId === this.courseId() ? this.currentTutorialLecture.lectureId : undefined));
    isMessagingEnabled = input.required<boolean>();
    loggedInUserAccessLevel = input.required<TutorialGroupDetailAccessLevel>();
    readonly isSidebarCollapsed = input(false);
    readonly toggleSidebar = output<void>();
    userIsNotTutor = computed(() => this.loggedInUserAccessLevel() !== TutorialGroupDetailAccessLevel.TUTOR_OF_GROUP);
    tutorChatLink = computed(() => this.computeTutorChatLink());
    groupChannelLink = computed(() => this.computeGroupChannelLink());
    onDeleteGroup = output<DeleteTutorialGroupEvent>();
    nextSession = computed<TutorialGroupDetailSession | undefined>(() => this.computeNextSessionDataUsing());
    teachingAssistantImageUrl = computed(() => addPublicFilePrefix(this.tutorialGroup().tutorImageUrl));
    tutorialGroupLanguage = computed<string | undefined>(() => this.tutorialGroup().language);
    tutorialGroupCapacity = computed<string>(() => String(this.tutorialGroup().capacity ?? '-'));
    tutorialGroupMode = computed<string>(() => (this.tutorialGroup().isOnline ? 'artemisApp.generic.online' : 'artemisApp.generic.offline'));
    tutorialGroupCampus = computed<string>(() => this.tutorialGroup().campus ?? '-');
    attendanceChartLabel = computed<string | undefined>(() => this.computeAttendanceChartLabel());
    pieChartData = computed<ChartSeriesEntry[]>(() => this.computePieChartData());
    /** The raw slice colors (CSS variable references), index-aligned with {@link pieChartData}. */
    pieChartColors = computed<string[]>(() => this.computePieChartColors());
    readonly chartData = computed(() => singleSeriesChart(this.pieChartData(), this.pieChartColors()));
    // the chart is rendered edge-to-edge inside its fixed-size container, hence no padding
    readonly chartConfig: TumAetUiDoughnutChartConfig = { arcWidth: 0.3, legend: false, padding: 0 };
    sessionListOptions = computed(() => this.computeSessionListOptions());
    selectedSessionListOption = signal<ListOption>('all-sessions');
    tutorialGroupSessions = computed<TutorialGroupDetailSession[]>(() => this.computeSessionsToDisplay());
    editSessionButtonTooltipLabel = computed(() => this.computeEditSessionButtonTooltipLabel());
    cancelSessionButtonTooltipLabel = computed(() => this.computeCancelSessionButtonTooltipLabel());
    activateSessionButtonTooltipLabel = computed(() => this.computeActivateSessionButtonTooltipLabel());
    deleteSessionButtonTooltipLabel = computed(() => this.computeDeleteSessionButtonTooltipLabel());
    onDeleteSession = output<ModifyTutorialGroupSessionEvent>();
    onCancelSession = output<CancelTutorialGroupSessionEvent>();
    onUpdateSession = output<UpdateTutorialGroupSessionEvent>();
    onCreateSession = output<CreateTutorialGroupSessionEvent>();
    onActivateSession = output<ModifyTutorialGroupSessionEvent>();

    createTutorChat() {
        const courseId = this.courseId();
        const tutorLogin = this.tutorialGroup().tutorLogin;
        if (courseId) {
            this.oneToOneChatService.create(courseId, tutorLogin).subscribe({
                next: (chat) => {
                    const chatId = chat.id;
                    if (chatId) {
                        void this.router.navigate(['/courses', courseId, 'communication'], { queryParams: { conversationId: chatId } });
                    } else {
                        this.alertService.addErrorAlert('artemisApp.pages.tutorialGroupDetail.networkError.createOneToOneChat');
                    }
                },
                error: () => {
                    this.alertService.addErrorAlert('artemisApp.pages.tutorialGroupDetail.networkError.createOneToOneChat');
                },
            });
        }
    }

    confirmTutorialGroupDeletion(_event: Event) {
        this.confirmationService.confirm({
            message: this.translateService.instant('artemisApp.pages.tutorialGroupDetail.confirmationDialog.deleteGroup.message'),
            header: this.translateService.instant('artemisApp.pages.tutorialGroupDetail.confirmationDialog.deleteGroup.header'),
            rejectLabel: this.translateService.instant('entity.action.cancel'),
            acceptLabel: this.translateService.instant('entity.action.delete'),
            acceptSeverity: 'danger',
            accept: () => {
                this.deleteTutorialGroup();
            },
        });
    }

    confirmSessionDeletion(_event: Event, sessionId: number) {
        this.confirmationService.confirm({
            message: this.translateService.instant('artemisApp.pages.tutorialGroupDetail.confirmationDialog.deleteSession.message'),
            header: this.translateService.instant('artemisApp.pages.tutorialGroupDetail.confirmationDialog.deleteSession.header'),
            rejectLabel: this.translateService.instant('entity.action.cancel'),
            acceptLabel: this.translateService.instant('entity.action.delete'),
            acceptSeverity: 'danger',
            accept: () => {
                this.deleteTutorialGroupSession(sessionId);
            },
        });
    }

    openSessionModal(sessionId?: number) {
        if (sessionId) {
            const session = this.tutorialGroup().sessions.find((session) => session.id == sessionId);
            if (session) {
                this.sessionModal().open(session);
            }
        } else {
            this.sessionModal().open();
        }
    }

    /** Cancelling an upcoming session notifies the registered students, so it asks first. A past session is cancelled directly. */
    confirmSessionCancellation(sessionId: number) {
        if (this.isUpcoming(sessionId)) {
            this.cancelSessionModal().open(sessionId);
        } else {
            this.cancelTutorialGroupSession(sessionId);
        }
    }

    /** Reactivating an upcoming session notifies the registered students, so it asks first. A past session is reactivated directly. */
    confirmSessionActivation(sessionId: number) {
        if (!this.isUpcoming(sessionId)) {
            this.activateTutorialGroupSession(sessionId);
            return;
        }
        const translationBase = 'artemisApp.pages.tutorialGroupDetail.confirmationDialog.activateSession';
        this.confirmationService.confirm({
            message: this.translateService.instant(`${translationBase}.message`),
            header: this.translateService.instant(`${translationBase}.header`),
            rejectLabel: this.translateService.instant('entity.action.cancel'),
            acceptLabel: this.translateService.instant(`${translationBase}.acceptButtonLabel`),
            acceptSeverity: 'success',
            accept: () => {
                this.activateTutorialGroupSession(sessionId);
            },
        });
    }

    private isUpcoming(sessionId: number): boolean {
        return this.tutorialGroup().sessions.some((session) => session.id === sessionId && session.end.isAfter(dayjs()));
    }

    cancelTutorialGroupSession(sessionId: number, explanation?: string) {
        const courseId = this.courseId();
        if (!courseId) return;
        const tutorialGroupId = this.tutorialGroup().id;
        this.onCancelSession.emit({
            courseId: courseId,
            tutorialGroupId: tutorialGroupId,
            tutorialGroupSessionId: sessionId,
            explanation: explanation,
        });
    }

    activateTutorialGroupSession(sessionId: number) {
        const courseId = this.courseId();
        if (!courseId) return;
        const tutorialGroupId = this.tutorialGroup().id;
        this.onActivateSession.emit({
            courseId: courseId,
            tutorialGroupId: tutorialGroupId,
            tutorialGroupSessionId: sessionId,
        });
    }

    updateTutorialGroupSession(updateTutorialGroupSessionData: UpdateTutorialGroupSessionData) {
        const courseId = this.courseId();
        if (!courseId) return;
        const tutorialGroupId = this.tutorialGroup().id;
        const updateTutorialGroupSessionEvent: UpdateTutorialGroupSessionEvent = {
            courseId: courseId,
            tutorialGroupId: tutorialGroupId,
            tutorialGroupSessionId: updateTutorialGroupSessionData.tutorialGroupSessionId,
            updateTutorialGroupSessionRequest: updateTutorialGroupSessionData.updateTutorialGroupSessionRequest,
        };
        this.onUpdateSession.emit(updateTutorialGroupSessionEvent);
    }

    createTutorialGroupSession(createTutorialGroupSessionRequest: CreateOrUpdateTutorialGroupSessionRequest) {
        const courseId = this.courseId();
        if (!courseId) return;
        const tutorialGroupId = this.tutorialGroup().id;
        const createTutorialGroupSessionEvent: CreateTutorialGroupSessionEvent = {
            courseId: courseId,
            tutorialGroupId: tutorialGroupId,
            createTutorialGroupSessionRequest: createTutorialGroupSessionRequest,
        };
        this.onCreateSession.emit(createTutorialGroupSessionEvent);
    }

    private deleteTutorialGroupSession(sessionId: number) {
        const courseId = this.courseId();
        if (!courseId) return;
        const tutorialGroupId = this.tutorialGroup().id;
        this.onDeleteSession.emit({
            courseId: courseId,
            tutorialGroupId: tutorialGroupId,
            tutorialGroupSessionId: sessionId,
        });
    }

    private deleteTutorialGroup() {
        const courseId = this.courseId();
        const tutorialGroupId = this.tutorialGroup().id;
        if (courseId) {
            this.onDeleteGroup.emit({
                courseId,
                tutorialGroupId,
            });
        }
    }

    private computeSessionsToDisplay(): TutorialGroupDetailSession[] {
        this.currentLocale();
        const selectedListOption = this.selectedSessionListOption();
        const tutorialGroup = this.tutorialGroup();
        const sessions = tutorialGroup.sessions;
        const capacity = tutorialGroup.capacity;
        const now = dayjs();
        return sessions
            .filter((session) => {
                if (selectedListOption === 'all-sessions') return true;
                return session.start.isSameOrAfter(now);
            })
            .sort((first, second) => first.start.diff(second.start))
            .map((session) => this.computeSessionDataFrom(session, capacity));
    }

    private computeAttendanceChartLabel(): string | undefined {
        const attendancePercentage = this.attendancePercentage();
        if (attendancePercentage !== undefined) {
            return attendancePercentageLabel(attendancePercentage);
        }
        // Without a capacity there is no percentage, but sessions may still carry attendance: show the average headcount instead of hiding the chart.
        const averageAttendance = this.averageAttendance();
        if (averageAttendance !== undefined) {
            return `Ø ${formatAverageAttendance(averageAttendance, this.currentLocale())}`;
        }
        return undefined;
    }

    private computePieChartData(): ChartSeriesEntry[] {
        const attendancePercentage = this.attendancePercentage();
        if (!attendancePercentage) {
            return [{ name: this.translateService.instant('artemisApp.pages.tutorialGroupDetail.pieChartCategoryLabel.notAttended'), value: 100 }];
        }
        // The attendance can exceed the capacity, the chart cannot show more than the whole.
        const attendedValue = Math.min(attendancePercentage, 100);
        const notAttendedValue = 100 - attendedValue;
        return [
            { name: this.translateService.instant('artemisApp.pages.tutorialGroupDetail.pieChartCategoryLabel.attended'), value: attendedValue },
            { name: this.translateService.instant('artemisApp.pages.tutorialGroupDetail.pieChartCategoryLabel.notAttended'), value: notAttendedValue },
        ];
    }

    private computePieChartColors(): string[] {
        const attendancePercentage = this.attendancePercentage();
        const emptyColor = 'var(--border-color)';
        return attendancePercentage === undefined ? [emptyColor] : [attendanceColor(attendancePercentage), emptyColor];
    }

    private computeTutorChatLink() {
        const courseId = this.courseId();
        const tutorChatId = this.tutorialGroup().tutorChatId;
        if (!courseId || !tutorChatId) return undefined;
        return {
            routerLink: ['/courses', courseId, 'communication'],
            queryParameters: { conversationId: tutorChatId },
        };
    }

    private computeGroupChannelLink() {
        const courseId = this.courseId();
        const groupChannelId = this.tutorialGroup().groupChannelId;
        if (!courseId || !groupChannelId) return undefined;
        return {
            routerLink: ['/courses', courseId, 'communication'],
            queryParameters: { conversationId: groupChannelId },
        };
    }

    private computeSessionListOptions() {
        this.currentLocale();
        const allSessionsLabelKey = 'artemisApp.pages.tutorialGroupDetail.sessionListOptionLabel.allSessions';
        const futureSessionsLabelKey = 'artemisApp.pages.tutorialGroupDetail.sessionListOptionLabel.futureSessions';
        return [
            { label: this.translateService.instant(allSessionsLabelKey), value: 'all-sessions' as const },
            { label: this.translateService.instant(futureSessionsLabelKey), value: 'future-sessions' as const },
        ];
    }

    private computeNextSessionDataUsing(): TutorialGroupDetailSession | undefined {
        const tutorialGroup = this.tutorialGroup();
        const sessions = tutorialGroup.sessions;
        const capacity = tutorialGroup.capacity;
        if (sessions && sessions.length > 0) {
            const now = dayjs();
            const upcoming = sessions.filter((session) => dayjs(session.start).isAfter(now)).sort((first, second) => dayjs(first.start).diff(dayjs(second.start)));
            if (upcoming.length > 0) {
                const nextSession = upcoming[0];
                return this.computeSessionDataFrom(nextSession, capacity);
            }
            return undefined;
        }
        return undefined;
    }

    private computeSessionDataFrom(session: TutorialGroupSession, capacity: number | undefined): TutorialGroupDetailSession {
        const id = session.id;
        const weekdayStringKey = this.computeWeekdayStringKeyUsing(session.start);
        const weekday = this.translateService.instant(weekdayStringKey);
        const date = weekday + ', ' + session.start.format('DD.MM.YYYY');
        const time = session.start.format('HH:mm') + '-' + session.end.format('HH:mm');
        const location = session.location;
        const isCancelled = session.isCancelled;
        const isCancelledByFreePeriod = session.isCancelledByFreePeriod;
        const locationChanged = session.locationChanged;
        const timeChanged = session.timeChanged;
        const dateChanged = session.dateChanged;
        let attendance: string | undefined = undefined;
        if (session.attendance !== undefined) {
            if (capacity !== undefined) {
                attendance = session.attendance + ' / ' + capacity;
            } else {
                attendance = session.attendance.toString();
            }
        }
        return { id, date, time, location, isCancelled, isCancelledByFreePeriod, locationChanged, timeChanged, dateChanged, attendance };
    }

    private computeWeekdayStringKeyUsing(sessionStart: Dayjs): string {
        const weekDayIndex = sessionStart.isoWeekday();
        const keys = [
            'global.weekdays.monday',
            'global.weekdays.tuesday',
            'global.weekdays.wednesday',
            'global.weekdays.thursday',
            'global.weekdays.friday',
            'global.weekdays.saturday',
            'global.weekdays.sunday',
        ];
        return keys[weekDayIndex - 1];
    }

    private computeEditSessionButtonTooltipLabel(): string {
        this.currentLocale();
        return this.translateService.instant('artemisApp.pages.tutorialGroupDetail.sessionTableActionTooltipLabel.edit');
    }

    private computeCancelSessionButtonTooltipLabel(): string {
        this.currentLocale();
        return this.translateService.instant('artemisApp.pages.tutorialGroupDetail.sessionTableActionTooltipLabel.cancel');
    }

    private computeActivateSessionButtonTooltipLabel(): string {
        this.currentLocale();
        return this.translateService.instant('artemisApp.pages.tutorialGroupDetail.sessionTableActionTooltipLabel.activate');
    }

    private computeDeleteSessionButtonTooltipLabel(): string {
        this.currentLocale();
        return this.translateService.instant('artemisApp.pages.tutorialGroupDetail.sessionTableActionTooltipLabel.delete');
    }
}
