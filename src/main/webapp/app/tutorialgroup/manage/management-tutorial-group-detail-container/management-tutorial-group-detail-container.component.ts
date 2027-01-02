import { Component, DestroyRef, computed, effect, inject, signal } from '@angular/core';
import { catchError, map, of } from 'rxjs';
import { AlertService } from 'app/foundation/service/alert.service';
import { ActivatedRoute } from '@angular/router';
import { Router } from '@angular/router';
import { Course } from 'app/course/shared/entities/course.model';
import {
    CancelTutorialGroupSessionEvent,
    CreateTutorialGroupSessionEvent,
    DeleteTutorialGroupEvent,
    ModifyTutorialGroupSessionEvent,
    TutorialGroupDetailAccessLevel,
    TutorialGroupDetailComponent,
    UpdateTutorialGroupSessionEvent,
} from 'app/tutorialgroup/shared/tutorial-group-detail/tutorial-group-detail.component';
import { TutorialGroupSessionApi } from 'app/openapi/api/tutorial-group-session-api';
import { TutorialGroupApi } from 'app/openapi/api/tutorial-group-api';
import { LoadingIndicatorOverlayComponent } from 'app/shared-ui/loading-indicator-overlay/loading-indicator-overlay.component';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { getRouteData } from 'app/foundation/route/getRouteData';
import { TutorialGroupCourseAndGroupService } from 'app/tutorialgroup/shared/service/tutorial-group-course-and-group.service';
import { AccountService } from 'app/core/auth/account.service';
import { getNumericPathVariableSignal } from 'app/foundation/route/getPathVariable';
import { isMessagingEnabled } from 'app/course/shared/entities/course.model';
import { TutorialGroupSession } from 'app/tutorialgroup/shared/entities/tutorial-group-session.model';
import { TutorialGroupSession as RawTutorialGroupSession } from 'app/openapi/model/tutorial-group-session';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

@Component({
    selector: 'jhi-management-tutorial-group-detail-container',
    templateUrl: './management-tutorial-group-detail-container.component.html',
    imports: [TutorialGroupDetailComponent, LoadingIndicatorOverlayComponent],
})
export class ManagementTutorialGroupDetailContainerComponent {
    private destroyRef = inject(DestroyRef);
    private router = inject(Router);
    private route = inject(ActivatedRoute);
    private tutorialGroupCourseAndGroupService = inject(TutorialGroupCourseAndGroupService);
    private tutorialGroupSessionApiService = inject(TutorialGroupSessionApi);
    private tutorialGroupApiService = inject(TutorialGroupApi);
    private alertService = inject(AlertService);
    private accountService = inject(AccountService);
    private tutorialGroupId = getNumericPathVariableSignal(this.route, 'tutorialGroupId');
    private isActionLoading = signal(false);
    private course = this.tutorialGroupCourseAndGroupService.course;

    isLoading = computed(() => this.tutorialGroupCourseAndGroupService.isTutorialGroupLoading() || this.isActionLoading());
    tutorialGroup = this.tutorialGroupCourseAndGroupService.tutorialGroup;
    courseId = getNumericPathVariableSignal(this.route, 'courseId');
    isMessagingEnabled = computed(() => isMessagingEnabled(this.course()));
    loggedInUserTutorialGroupDetailAccessLevel = computed(() => this.computeLoggedInUserTutorialGroupDetailAccessLevel());

    constructor() {
        const course = getRouteData<Course>(this.route, 'course');
        this.tutorialGroupCourseAndGroupService.course.set(course);

        effect(() => {
            const courseId = this.courseId();
            const tutorialGroupId = this.tutorialGroupId();
            if (courseId && tutorialGroupId) {
                this.tutorialGroupCourseAndGroupService.fetchTutorialGroup(courseId, tutorialGroupId);
            }
        });
    }

    deleteSession(deletionEvent: ModifyTutorialGroupSessionEvent) {
        const { courseId, tutorialGroupId, tutorialGroupSessionId } = deletionEvent;
        this.isActionLoading.set(true);
        this.tutorialGroupSessionApiService
            .deleteSession(courseId, tutorialGroupId, tutorialGroupSessionId)
            .pipe(
                map(() => true),
                catchError((_) => {
                    this.isActionLoading.set(false);
                    this.alertService.addErrorAlert('artemisApp.pages.tutorialGroupDetail.networkError.deleteSession');
                    return of(false);
                }),
            )
            .subscribe((success) => {
                this.isActionLoading.set(false);
                const tutorialGroup = this.tutorialGroup();
                if (!success || !tutorialGroup) {
                    return;
                }
                this.tutorialGroup.set(cloneWith(tutorialGroup, { sessions: tutorialGroup.sessions.filter((session) => session.id !== tutorialGroupSessionId) }));
                this.tutorialGroupCourseAndGroupService.refreshAttendanceFigures(courseId, tutorialGroupId);
            });
    }

    cancelSession(cancellationEvent: CancelTutorialGroupSessionEvent) {
        this.isActionLoading.set(true);
        const courseId = cancellationEvent.courseId;
        const tutorialGroupId = cancellationEvent.tutorialGroupId;
        const tutorialGroupSessionId = cancellationEvent.tutorialGroupSessionId;
        this.tutorialGroupSessionApiService
            .cancelSession(courseId, tutorialGroupId, tutorialGroupSessionId, cancellationEvent.explanation)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: () => {
                    this.tutorialGroupCourseAndGroupService.toggleCancellationStatusOfSession(tutorialGroupSessionId);
                    this.tutorialGroupCourseAndGroupService.refreshAttendanceFigures(courseId, tutorialGroupId);
                    this.isActionLoading.set(false);
                },
                error: () => {
                    this.alertService.addErrorAlert('artemisApp.pages.tutorialGroupDetail.networkError.cancelSession');
                    this.isActionLoading.set(false);
                },
            });
    }

    activateSession(cancellationEvent: ModifyTutorialGroupSessionEvent) {
        this.isActionLoading.set(true);
        const courseId = cancellationEvent.courseId;
        const tutorialGroupId = cancellationEvent.tutorialGroupId;
        const tutorialGroupSessionId = cancellationEvent.tutorialGroupSessionId;
        this.tutorialGroupSessionApiService
            .activateSession(courseId, tutorialGroupId, tutorialGroupSessionId)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: () => {
                    this.tutorialGroupCourseAndGroupService.toggleCancellationStatusOfSession(tutorialGroupSessionId);
                    this.tutorialGroupCourseAndGroupService.refreshAttendanceFigures(courseId, tutorialGroupId);
                    this.isActionLoading.set(false);
                },
                error: () => {
                    this.alertService.addErrorAlert('artemisApp.pages.tutorialGroupDetail.networkError.activateSession');
                    this.isActionLoading.set(false);
                },
            });
    }

    updateSession(updateEvent: UpdateTutorialGroupSessionEvent) {
        this.isActionLoading.set(true);
        const courseId = updateEvent.courseId;
        const tutorialGroupId = updateEvent.tutorialGroupId;
        const tutorialGroupSessionId = updateEvent.tutorialGroupSessionId;
        const updateTutorialGroupSessionRequest = updateEvent.updateTutorialGroupSessionRequest;
        this.tutorialGroupSessionApiService
            .updateSession(courseId, tutorialGroupId, tutorialGroupSessionId, updateTutorialGroupSessionRequest)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (rawSession: RawTutorialGroupSession) => {
                    const newSession = new TutorialGroupSession(rawSession);
                    this.tutorialGroupCourseAndGroupService.insertSession(newSession);
                    this.tutorialGroupCourseAndGroupService.refreshAttendanceFigures(courseId, tutorialGroupId);
                    this.isActionLoading.set(false);
                },
                error: () => {
                    this.alertService.addErrorAlert('artemisApp.pages.tutorialGroupDetail.networkError.updateSession');
                    this.isActionLoading.set(false);
                },
            });
    }

    createSession(createEvent: CreateTutorialGroupSessionEvent) {
        this.isActionLoading.set(true);
        const courseId = createEvent.courseId;
        const tutorialGroupId = createEvent.tutorialGroupId;
        const createTutorialGroupSessionRequest = createEvent.createTutorialGroupSessionRequest;
        this.tutorialGroupSessionApiService
            .createSession(courseId, tutorialGroupId, createTutorialGroupSessionRequest)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (rawSession: RawTutorialGroupSession) => {
                    const newSession = new TutorialGroupSession(rawSession);
                    this.tutorialGroupCourseAndGroupService.insertSession(newSession);
                    this.tutorialGroupCourseAndGroupService.refreshAttendanceFigures(courseId, tutorialGroupId);
                    this.isActionLoading.set(false);
                },
                error: () => {
                    this.alertService.addErrorAlert('artemisApp.pages.tutorialGroupDetail.networkError.createSession');
                    this.isActionLoading.set(false);
                },
            });
    }

    deleteGroup(deletionEvent: DeleteTutorialGroupEvent) {
        const { courseId, tutorialGroupId } = deletionEvent;
        this.isActionLoading.set(true);
        this.tutorialGroupApiService
            .deleteTutorialGroup(courseId, tutorialGroupId)
            .pipe(
                map(() => true),
                catchError((_) => {
                    this.isActionLoading.set(false);
                    this.alertService.addErrorAlert('artemisApp.pages.tutorialGroupDetail.networkError.deleteGroup');
                    return of(false);
                }),
            )
            .subscribe((success) => {
                if (!success) {
                    return;
                }
                void this.router.navigate(['../'], { relativeTo: this.route });
                this.isActionLoading.set(false);
            });
    }

    private computeLoggedInUserTutorialGroupDetailAccessLevel(): TutorialGroupDetailAccessLevel | undefined {
        const course = this.course();
        if (!course) return undefined;
        if (this.accountService.isAtLeastInstructorInCourse(course)) {
            return TutorialGroupDetailAccessLevel.INSTRUCTOR_OF_GROUP_OR_ADMIN;
        }
        if (this.accountService.isAtLeastEditorInCourse(course)) {
            return TutorialGroupDetailAccessLevel.EDITOR_OF_GROUP;
        }
        const tutorialGroup = this.tutorialGroup();
        if (tutorialGroup && tutorialGroup.tutorLogin === this.accountService.userIdentity()?.login) {
            return TutorialGroupDetailAccessLevel.TUTOR_OF_GROUP;
        }
        return TutorialGroupDetailAccessLevel.TUTOR_OF_OTHER_GROUP_OR_EDITOR_OR_INSTRUCTOR_OF_OTHER_COURSE;
    }
}
