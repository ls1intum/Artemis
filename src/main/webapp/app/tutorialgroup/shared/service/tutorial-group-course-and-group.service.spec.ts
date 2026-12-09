import { TestBed } from '@angular/core/testing';
import { HttpResponse } from '@angular/common/http';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import { signal } from '@angular/core';
import { AccountService } from 'app/core/auth/account.service';
import { User } from 'app/account/user/user.model';
import { EntityTitleService, EntityType } from 'app/core/navbar/entity-title.service';
import { Course } from 'app/course/shared/entities/course.model';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { TutorialGroupApi } from 'app/openapi/api/tutorial-group-api';
import { AlertService } from 'app/foundation/service/alert.service';
import { TutorialGroupCourseAndGroupService } from './tutorial-group-course-and-group.service';
import { TutorialGroupDetailData as RawTutorialGroupDetailData } from 'app/openapi/model/tutorial-group-detail-data';
import { TutorialGroupSession as RawTutorialGroupSession } from 'app/openapi/model/tutorial-group-session';
import { TutorialGroupSession } from 'app/tutorialgroup/shared/entities/tutorial-group-session.model';
import { TutorialGroupDetailData } from 'app/tutorialgroup/shared/entities/tutorial-group.model';

describe('TutorialGroupCourseAndGroupService', () => {
    let service: TutorialGroupCourseAndGroupService;
    let authenticationState: BehaviorSubject<User | undefined>;
    const entityTitleService = { setTitle: vi.fn() };

    let tutorialGroupApiService: { getTutorialGroup: ReturnType<typeof vi.fn> };
    let courseManagementService: { find: ReturnType<typeof vi.fn> };
    let alertService: { addErrorAlert: ReturnType<typeof vi.fn> };

    beforeEach(() => {
        authenticationState = new BehaviorSubject<User | undefined>({ id: 1, internal: true });
        tutorialGroupApiService = {
            getTutorialGroup: vi.fn(),
        };
        courseManagementService = {
            find: vi.fn(),
        };
        alertService = {
            addErrorAlert: vi.fn(),
        };

        TestBed.configureTestingModule({
            providers: [
                TutorialGroupCourseAndGroupService,
                {
                    provide: AccountService,
                    useValue: { userIdentity: signal<User | undefined>({ id: 1, internal: true }), getAuthenticationState: () => authenticationState.asObservable() },
                },
                { provide: EntityTitleService, useValue: entityTitleService },
                { provide: TutorialGroupApi, useValue: tutorialGroupApiService },
                { provide: CourseManagementService, useValue: courseManagementService },
                { provide: AlertService, useValue: alertService },
            ],
        });

        service = TestBed.inject(TutorialGroupCourseAndGroupService);
    });

    afterEach(() => {
        vi.clearAllMocks();
        vi.restoreAllMocks();
    });

    function createRawTutorialGroupSession(id: number, start: string, end: string, isCancelled: boolean): RawTutorialGroupSession {
        return {
            id,
            start,
            end,
            location: 'Room 101',
            isCancelled,
            isCancelledByFreePeriod: false,
            locationChanged: false,
            timeChanged: false,
            dateChanged: false,
            attendanceCount: undefined,
        };
    }

    function createTutorialGroupDetailData(sessions: RawTutorialGroupSession[]): RawTutorialGroupDetailData {
        return {
            id: 17,
            title: 'TG Tue 13',
            language: 'Polish',
            isOnline: false,
            sessions,
            tutorName: 'Grace Hopper',
            tutorLogin: 'grace',
            tutorId: 12,
            tutorImageUrl: undefined,
            capacity: undefined,
            campus: undefined,
            additionalInformation: undefined,
            groupChannelId: undefined,
            tutorChatId: undefined,
        };
    }

    it('should update the cancellation status of the matching session', () => {
        const firstSession = createRawTutorialGroupSession(1, '2026-04-20T10:15:00.000Z', '2026-04-20T11:45:00.000Z', false);
        const secondSession = createRawTutorialGroupSession(2, '2026-04-21T10:15:00.000Z', '2026-04-21T11:45:00.000Z', true);
        const tutorialGroup = new TutorialGroupDetailData(createTutorialGroupDetailData([firstSession, secondSession]));
        service.tutorialGroup.set(tutorialGroup);

        service.toggleCancellationStatusOfSession(1);

        expect(service.tutorialGroup()?.sessions[0].isCancelled).toBe(true);
        expect(service.tutorialGroup()?.sessions[1].isCancelled).toBe(true);
    });

    it('should guard toggleCancellationStatusOfSession when no tutorial group is loaded', () => {
        expect(service.tutorialGroup()).toBeUndefined();

        service.toggleCancellationStatusOfSession(1);

        expect(service.tutorialGroup()).toBeUndefined();
    });

    it('should insert a new session at the correct chronological index', () => {
        const firstSession = createRawTutorialGroupSession(1, '2026-04-20T10:15:00.000Z', '2026-04-20T11:45:00.000Z', false);
        const thirdSession = createRawTutorialGroupSession(3, '2026-04-22T10:15:00.000Z', '2026-04-22T11:45:00.000Z', false);
        const insertedSession = new TutorialGroupSession(createRawTutorialGroupSession(2, '2026-04-21T10:15:00.000Z', '2026-04-21T11:45:00.000Z', false));
        const tutorialGroup = new TutorialGroupDetailData(createTutorialGroupDetailData([firstSession, thirdSession]));
        service.tutorialGroup.set(tutorialGroup);

        service.insertSession(insertedSession);

        expect(service.tutorialGroup()?.sessions.map((session) => session.id)).toEqual([1, 2, 3]);
        expect(service.tutorialGroup()?.sessions[1]).toBe(insertedSession);
    });

    it('should guard insertSession when no tutorial group is loaded', () => {
        expect(service.tutorialGroup()).toBeUndefined();

        service.insertSession(new TutorialGroupSession(createRawTutorialGroupSession(1, '2026-04-20T10:15:00.000Z', '2026-04-20T11:45:00.000Z', false)));

        expect(service.tutorialGroup()).toBeUndefined();
    });

    it('should replace the matching session and keep sessions ordered by start time', () => {
        const firstSession = createRawTutorialGroupSession(1, '2026-04-20T10:15:00.000Z', '2026-04-20T11:45:00.000Z', false);
        const secondSession = createRawTutorialGroupSession(2, '2026-04-21T10:15:00.000Z', '2026-04-21T11:45:00.000Z', false);
        const thirdSession = createRawTutorialGroupSession(3, '2026-04-22T10:15:00.000Z', '2026-04-22T11:45:00.000Z', false);
        const updatedSecondSession = new TutorialGroupSession(createRawTutorialGroupSession(2, '2026-04-23T10:15:00.000Z', '2026-04-23T11:45:00.000Z', true));
        const tutorialGroup = new TutorialGroupDetailData(createTutorialGroupDetailData([firstSession, secondSession, thirdSession]));
        service.tutorialGroup.set(tutorialGroup);

        service.insertSession(updatedSecondSession);

        expect(service.tutorialGroup()?.sessions.map((session) => session.id)).toEqual([1, 3, 2]);
        expect(service.tutorialGroup()?.sessions).toHaveLength(3);
        expect(service.tutorialGroup()?.sessions[2]).toBe(updatedSecondSession);
        expect(service.tutorialGroup()?.sessions.find((session) => session.id === 2)?.isCancelled).toBe(true);
    });

    it('should fetch tutorial group on success and clear loading state', () => {
        const session = createRawTutorialGroupSession(1, '2026-04-20T10:15:00.000Z', '2026-04-20T11:45:00.000Z', false);
        const tutorialGroup = createTutorialGroupDetailData([session]);
        tutorialGroupApiService.getTutorialGroup.mockReturnValue(of(tutorialGroup));

        service.fetchTutorialGroup(2, 17);

        expect(tutorialGroupApiService.getTutorialGroup).toHaveBeenCalledWith(2, 17);
        expect(service.tutorialGroup()).toEqual(new TutorialGroupDetailData(tutorialGroup));
        expect(entityTitleService.setTitle).toHaveBeenCalledWith(EntityType.TUTORIAL_GROUP, [17], tutorialGroup.title);
        expect(service.isTutorialGroupLoading()).toBe(false);
    });

    it('should refresh only the attendance figures after a session changed and keep the local sessions', () => {
        const session = createRawTutorialGroupSession(1, '2026-04-20T10:15:00.000Z', '2026-04-20T11:45:00.000Z', false);
        tutorialGroupApiService.getTutorialGroup.mockReturnValue(of(createTutorialGroupDetailData([session])));
        service.fetchTutorialGroup(2, 17);
        service.toggleCancellationStatusOfSession(1);
        tutorialGroupApiService.getTutorialGroup.mockReturnValue(of({ ...createTutorialGroupDetailData([session]), averageAttendance: 9.5, attendancePercentage: 48 }));

        service.refreshAttendanceFigures(2, 17);

        expect(tutorialGroupApiService.getTutorialGroup).toHaveBeenLastCalledWith(2, 17);
        expect(service.tutorialGroup()?.averageAttendance).toBe(9.5);
        expect(service.tutorialGroup()?.attendancePercentage).toBe(48);
        expect(service.tutorialGroup()?.sessions[0].isCancelled).toBe(true);
        expect(service.isTutorialGroupLoading()).toBe(false);
    });

    it('should drop the figures when the server no longer reports an attendance', () => {
        const session = createRawTutorialGroupSession(1, '2026-04-20T10:15:00.000Z', '2026-04-20T11:45:00.000Z', false);
        tutorialGroupApiService.getTutorialGroup.mockReturnValue(of({ ...createTutorialGroupDetailData([session]), averageAttendance: 9.5, attendancePercentage: 48 }));
        service.fetchTutorialGroup(2, 17);
        tutorialGroupApiService.getTutorialGroup.mockReturnValue(of(createTutorialGroupDetailData([session])));

        service.refreshAttendanceFigures(2, 17);

        expect(service.tutorialGroup()?.averageAttendance).toBeUndefined();
        expect(service.tutorialGroup()?.attendancePercentage).toBeUndefined();
    });

    it('should ignore the refreshed figures of a group that is no longer shown', () => {
        const session = createRawTutorialGroupSession(1, '2026-04-20T10:15:00.000Z', '2026-04-20T11:45:00.000Z', false);
        tutorialGroupApiService.getTutorialGroup.mockReturnValue(of(createTutorialGroupDetailData([session])));
        service.fetchTutorialGroup(2, 17);
        tutorialGroupApiService.getTutorialGroup.mockReturnValue(of({ ...createTutorialGroupDetailData([session]), id: 99, attendancePercentage: 48 }));

        service.refreshAttendanceFigures(2, 99);

        expect(service.tutorialGroup()?.attendancePercentage).toBeUndefined();
    });

    it('should not let a superseded attendance refresh replace the figures of a later one', () => {
        const session = createRawTutorialGroupSession(1, '2026-04-20T10:15:00.000Z', '2026-04-20T11:45:00.000Z', false);
        tutorialGroupApiService.getTutorialGroup.mockReturnValue(of(createTutorialGroupDetailData([session])));
        service.fetchTutorialGroup(2, 17);
        const cancellationRefresh = new Subject<RawTutorialGroupDetailData>();
        tutorialGroupApiService.getTutorialGroup.mockReturnValueOnce(cancellationRefresh);
        tutorialGroupApiService.getTutorialGroup.mockReturnValueOnce(of({ ...createTutorialGroupDetailData([session]), attendancePercentage: 62 }));

        // a session is cancelled and activated again, and the answer to the first refresh arrives last
        service.refreshAttendanceFigures(2, 17);
        service.refreshAttendanceFigures(2, 17);
        cancellationRefresh.next({ ...createTutorialGroupDetailData([session]), attendancePercentage: 47 });

        expect(service.tutorialGroup()?.attendancePercentage).toBe(62);
    });

    it('should cancel a pending attendance refresh when the group is fetched again', () => {
        const session = createRawTutorialGroupSession(1, '2026-04-20T10:15:00.000Z', '2026-04-20T11:45:00.000Z', false);
        tutorialGroupApiService.getTutorialGroup.mockReturnValue(of({ ...createTutorialGroupDetailData([session]), attendancePercentage: 62 }));
        service.fetchTutorialGroup(2, 17);
        const pendingRefresh = new Subject<RawTutorialGroupDetailData>();
        tutorialGroupApiService.getTutorialGroup.mockReturnValueOnce(pendingRefresh);
        service.refreshAttendanceFigures(2, 17);

        tutorialGroupApiService.getTutorialGroup.mockReturnValue(of({ ...createTutorialGroupDetailData([session]), attendancePercentage: 55 }));
        service.fetchTutorialGroup(2, 17);
        pendingRefresh.next({ ...createTutorialGroupDetailData([session]), attendancePercentage: 47 });

        expect(service.tutorialGroup()?.attendancePercentage).toBe(55);
    });

    it('should show an error alert and keep the figures if refreshing them fails', () => {
        const session = createRawTutorialGroupSession(1, '2026-04-20T10:15:00.000Z', '2026-04-20T11:45:00.000Z', false);
        tutorialGroupApiService.getTutorialGroup.mockReturnValue(of({ ...createTutorialGroupDetailData([session]), attendancePercentage: 48 }));
        service.fetchTutorialGroup(2, 17);
        tutorialGroupApiService.getTutorialGroup.mockReturnValue(throwError(() => new Error('network error')));

        service.refreshAttendanceFigures(2, 17);

        expect(alertService.addErrorAlert).toHaveBeenCalledWith('artemisApp.services.tutorialGroupCourseAndGroupService.networkError.fetchGroup');
        expect(service.tutorialGroup()?.attendancePercentage).toBe(48);
    });

    it('clears a previous group and prevents an older response from replacing the requested group', () => {
        const first = new Subject<RawTutorialGroupDetailData>();
        const second = new Subject<RawTutorialGroupDetailData>();
        const oldGroup = createTutorialGroupDetailData([]);
        const newGroup = { ...oldGroup, id: 18, title: 'TG 18' };
        service.tutorialGroup.set(new TutorialGroupDetailData(oldGroup));
        tutorialGroupApiService.getTutorialGroup.mockReturnValueOnce(first).mockReturnValueOnce(second);
        service.fetchTutorialGroup(2, 17);
        service.fetchTutorialGroup(2, 18);
        expect(service.tutorialGroup()).toBeUndefined();
        second.next(newGroup);
        first.next(oldGroup);
        expect(service.tutorialGroup()?.id).toBe(18);
        expect(entityTitleService.setTitle).toHaveBeenLastCalledWith(EntityType.TUTORIAL_GROUP, [18], 'TG 18');
    });

    it('cancels pending group and course responses when the user changes', () => {
        const groupResponse = new Subject<RawTutorialGroupDetailData>();
        const courseResponse = new Subject<HttpResponse<Course>>();
        tutorialGroupApiService.getTutorialGroup.mockReturnValue(groupResponse);
        courseManagementService.find.mockReturnValue(courseResponse);
        service.fetchTutorialGroup(2, 17);
        service.fetchCourse(2);

        authenticationState.next({ id: 2, internal: true });
        groupResponse.next(createTutorialGroupDetailData([]));
        courseResponse.next(new HttpResponse({ body: new Course() }));

        expect(service.tutorialGroup()).toBeUndefined();
        expect(service.course()).toBeUndefined();
        expect(service.isTutorialGroupLoading()).toBe(false);
        expect(service.isCourseLoading()).toBe(false);
        expect(entityTitleService.setTitle).not.toHaveBeenCalled();
    });

    it('clears cached group and course on logout but preserves them for the same user', () => {
        const group = new TutorialGroupDetailData(createTutorialGroupDetailData([]));
        const course = new Course();
        service.tutorialGroup.set(group);
        service.course.set(course);

        authenticationState.next({ id: 1, internal: true, login: 'updated-login' });
        expect(service.tutorialGroup()).toBe(group);
        expect(service.course()).toBe(course);

        authenticationState.next(undefined);
        expect(service.tutorialGroup()).toBeUndefined();
        expect(service.course()).toBeUndefined();
    });

    it('should show error alert if fetching tutorial group fails and clear loading state', () => {
        tutorialGroupApiService.getTutorialGroup.mockReturnValue(throwError(() => new Error('network error')));

        service.fetchTutorialGroup(2, 17);

        expect(tutorialGroupApiService.getTutorialGroup).toHaveBeenCalledWith(2, 17);
        expect(alertService.addErrorAlert).toHaveBeenCalledWith('artemisApp.services.tutorialGroupCourseAndGroupService.networkError.fetchGroup');
        expect(service.tutorialGroup()).toBeUndefined();
        expect(service.isTutorialGroupLoading()).toBe(false);
    });

    it('should fetch course on success and clear loading state', () => {
        const course = new Course();
        course.id = 2;
        courseManagementService.find.mockReturnValue(of(new HttpResponse({ body: course })));

        service.fetchCourse(2);

        expect(courseManagementService.find).toHaveBeenCalledWith(2);
        expect(service.course()).toBe(course);
        expect(service.isCourseLoading()).toBe(false);
    });

    it('should show error alert if fetched course response body is empty and clear loading state', () => {
        courseManagementService.find.mockReturnValue(of(new HttpResponse({ body: null })));

        service.fetchCourse(2);

        expect(courseManagementService.find).toHaveBeenCalledWith(2);
        expect(alertService.addErrorAlert).toHaveBeenCalledWith('artemisApp.services.tutorialGroupCourseAndGroupService.networkError.fetchCourse');
        expect(service.course()).toBeUndefined();
        expect(service.isCourseLoading()).toBe(false);
    });

    it('should show error alert if fetching course fails and clear loading state', () => {
        courseManagementService.find.mockReturnValue(throwError(() => new Error('network error')));

        service.fetchCourse(2);

        expect(courseManagementService.find).toHaveBeenCalledWith(2);
        expect(alertService.addErrorAlert).toHaveBeenCalledWith('artemisApp.services.tutorialGroupCourseAndGroupService.networkError.fetchCourse');
        expect(service.course()).toBeUndefined();
        expect(service.isCourseLoading()).toBe(false);
    });
});
