import { ComponentFixture, TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import { EntityTitleService, EntityType } from 'app/core/navbar/entity-title.service';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MockComponent, MockDirective } from 'ng-mocks';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { AlertService } from 'app/foundation/service/alert.service';
import { TutorialGroupApi } from 'app/openapi/api/tutorial-group-api';
import { TutorialEditContainerComponent } from 'app/tutorialgroup/manage/tutorial-edit-container/tutorial-edit-container.component';
import { TutorialCreateOrEditComponent, UpdateTutorialGroupEvent } from 'app/tutorialgroup/manage/tutorial-create-or-edit/tutorial-create-or-edit.component';
import { TutorialGroupTutorsService } from 'app/tutorialgroup/manage/service/tutorial-group-tutors.service';
import { TutorialGroupDetailData, TutorialGroupTutor } from 'app/tutorialgroup/shared/entities/tutorial-group.model';
import { TutorialGroupCourseAndGroupService } from 'app/tutorialgroup/shared/service/tutorial-group-course-and-group.service';
import { LoadingIndicatorOverlayComponent } from 'app/shared-ui/loading-indicator-overlay/loading-indicator-overlay.component';
import { LoadingIndicatorOverlayStubComponent } from 'test/helpers/stubs/tutorialgroup/loading-indicator-overlay-stub.component';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { mockedActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route-query-param-map';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { TutorialGroupSchedule } from 'app/openapi/model/tutorial-group-schedule';

describe('TutorialEditContainerComponent', () => {
    let fixture: ComponentFixture<TutorialEditContainerComponent>;
    let component: TutorialEditContainerComponent;

    let tutorialGroupApiService: {
        updateTutorialGroup: ReturnType<typeof vi.fn>;
        getTutorialGroupSchedule: ReturnType<typeof vi.fn>;
    };
    let tutorialGroupCourseAndGroupService: {
        tutorialGroup: ReturnType<typeof signal<TutorialGroupDetailData | undefined>>;
        isTutorialGroupLoading: ReturnType<typeof signal<boolean>>;
        fetchTutorialGroup: ReturnType<typeof vi.fn>;
    };
    let tutorialGroupTutorsService: {
        tutors: ReturnType<typeof signal<TutorialGroupTutor[]>>;
        isLoading: ReturnType<typeof signal<boolean>>;
        loadTutors: ReturnType<typeof vi.fn>;
    };
    let alertService: MockAlertService;
    let activatedRoute: ActivatedRoute;
    const entityTitleService = { setTitle: vi.fn() };

    beforeEach(async () => {
        tutorialGroupApiService = {
            updateTutorialGroup: vi.fn(),
            getTutorialGroupSchedule: vi.fn(),
        };
        tutorialGroupCourseAndGroupService = {
            tutorialGroup: signal<TutorialGroupDetailData | undefined>(undefined),
            isTutorialGroupLoading: signal(false),
            fetchTutorialGroup: vi.fn(),
        };
        tutorialGroupTutorsService = {
            tutors: signal<TutorialGroupTutor[]>([]),
            isLoading: signal(false),
            loadTutors: vi.fn(),
        };
        alertService = new MockAlertService();
        vi.spyOn(alertService, 'addErrorAlert');

        await TestBed.configureTestingModule({
            imports: [TutorialEditContainerComponent],
            providers: [
                mockedActivatedRoute({ tutorialGroupId: '17' }, {}, {}, { courseId: '2' }),
                { provide: Router, useClass: MockRouter },
                { provide: EntityTitleService, useValue: entityTitleService },
                { provide: TutorialGroupApi, useValue: tutorialGroupApiService },
                { provide: TutorialGroupCourseAndGroupService, useValue: tutorialGroupCourseAndGroupService },
                { provide: TutorialGroupTutorsService, useValue: tutorialGroupTutorsService },
                { provide: AlertService, useValue: alertService },
            ],
        })
            .overrideComponent(TutorialEditContainerComponent, {
                remove: { imports: [TutorialCreateOrEditComponent, LoadingIndicatorOverlayComponent, TranslateDirective] },
                add: { imports: [MockComponent(TutorialCreateOrEditComponent), LoadingIndicatorOverlayStubComponent, MockDirective(TranslateDirective)] },
            })
            .compileComponents();

        activatedRoute = TestBed.inject(ActivatedRoute);
        activatedRoute.snapshot = { paramMap: convertToParamMap({ tutorialGroupId: '17' }) } as ActivatedRoute['snapshot'];
        if (activatedRoute.parent) {
            activatedRoute.parent.snapshot = { paramMap: convertToParamMap({ courseId: '2' }) } as ActivatedRoute['snapshot'];
        }
    });

    afterEach(() => {
        vi.clearAllMocks();
        vi.restoreAllMocks();
    });

    function createTutorialGroup(): TutorialGroupDetailData {
        return new TutorialGroupDetailData({
            id: 17,
            title: 'TG 1',
            language: 'English',
            isOnline: false,
            sessions: [],
            tutorName: 'Grace Hopper',
            tutorLogin: 'grace',
            tutorId: 12,
            tutorImageUrl: undefined,
            capacity: 15,
            campus: 'Garching',
            additionalInformation: 'Bring laptop',
            groupChannelId: undefined,
            tutorChatId: undefined,
        });
    }

    function createSchedule(): TutorialGroupSchedule {
        return {
            firstSessionStart: '2026-04-20T10:15:00',
            firstSessionEnd: '2026-04-20T11:45:00',
            repetitionFrequency: 2,
            tutorialPeriodEnd: '2026-07-20',
            location: 'Room 101',
        };
    }

    function createUpdateEvent(): UpdateTutorialGroupEvent {
        return {
            courseId: 2,
            tutorialGroupId: 17,
            updateTutorialGroupDTO: {
                title: 'Updated TG 1',
                tutorId: 12,
                language: 'English',
                isOnline: false,
                campus: 'Garching',
                capacity: 20,
                additionalInformation: 'Bring worksheet',
            },
        };
    }

    function createComponent() {
        fixture = TestBed.createComponent(TutorialEditContainerComponent);
        component = fixture.componentInstance;
        fixture.detectChanges();
    }

    it('should load tutors, fetch the tutorial group when missing, and load the schedule on init', () => {
        const schedule$ = new Subject<TutorialGroupSchedule>();
        const schedule = createSchedule();
        tutorialGroupApiService.getTutorialGroupSchedule.mockReturnValue(schedule$.asObservable());

        createComponent();

        expect(tutorialGroupTutorsService.loadTutors).toHaveBeenCalledOnce();
        expect(tutorialGroupTutorsService.loadTutors).toHaveBeenCalledWith(2);
        expect(tutorialGroupCourseAndGroupService.fetchTutorialGroup).toHaveBeenCalledOnce();
        expect(tutorialGroupCourseAndGroupService.fetchTutorialGroup).toHaveBeenCalledWith(2, 17);
        expect(tutorialGroupApiService.getTutorialGroupSchedule).toHaveBeenCalledOnce();
        expect(tutorialGroupApiService.getTutorialGroupSchedule).toHaveBeenCalledWith(2, 17);
        expect(component.isScheduleLoading()).toBe(true);

        schedule$.next(schedule);
        schedule$.complete();

        expect(component.schedule()).toEqual(schedule);
        expect(component.isScheduleLoading()).toBe(false);
    });

    it('should show the form for a group without a schedule', () => {
        tutorialGroupCourseAndGroupService.tutorialGroup.set(createTutorialGroup());
        tutorialGroupApiService.getTutorialGroupSchedule.mockReturnValue(of(null));

        createComponent();

        expect(component.schedule()).toBeUndefined();
        expect(component.isScheduleLoading()).toBe(false);
        expect(fixture.nativeElement.querySelector('jhi-tutorial-edit')).not.toBeNull();
    });

    it('should not refetch the tutorial group on init when it is already available', () => {
        tutorialGroupCourseAndGroupService.tutorialGroup.set(createTutorialGroup());
        tutorialGroupApiService.getTutorialGroupSchedule.mockReturnValue(of(createSchedule()));

        createComponent();

        expect(tutorialGroupTutorsService.loadTutors).toHaveBeenCalledWith(2);
        expect(tutorialGroupCourseAndGroupService.fetchTutorialGroup).not.toHaveBeenCalled();
        expect(tutorialGroupApiService.getTutorialGroupSchedule).toHaveBeenCalledWith(2, 17);
        expect(component.schedule()).toEqual(createSchedule());
    });

    it('loads the requested group instead of reusing a different cached group', () => {
        const cached = createTutorialGroup();
        cached.id = 18;
        tutorialGroupCourseAndGroupService.tutorialGroup.set(cached);
        tutorialGroupApiService.getTutorialGroupSchedule.mockReturnValue(of(createSchedule()));

        createComponent();

        expect(tutorialGroupCourseAndGroupService.fetchTutorialGroup).toHaveBeenCalledWith(2, 17);
        expect(component.tutorialGroup()).toBeUndefined();
    });

    it('should show the form only once the group is loaded, because it would create a group otherwise', () => {
        tutorialGroupApiService.getTutorialGroupSchedule.mockReturnValue(of(createSchedule()));
        createComponent();
        const form = () => fixture.nativeElement.querySelector('jhi-tutorial-edit');
        expect(form()).toBeNull();

        tutorialGroupCourseAndGroupService.tutorialGroup.set(createTutorialGroup());
        fixture.detectChanges();

        expect(form()).not.toBeNull();
    });

    it('cancels a previous schedule request when the route switches groups', () => {
        const first = new Subject<TutorialGroupSchedule>();
        const second = new Subject<TutorialGroupSchedule>();
        tutorialGroupApiService.getTutorialGroupSchedule.mockReturnValueOnce(first).mockReturnValueOnce(second);
        createComponent();
        const params = activatedRoute.paramMap as BehaviorSubject<ReturnType<typeof convertToParamMap>>;
        params.next(convertToParamMap({ tutorialGroupId: '18' }));
        fixture.detectChanges();
        const latest = createSchedule();
        latest.location = 'Second group';
        second.next(latest);
        first.next(createSchedule());

        expect(component.schedule()?.location).toBe('Second group');
    });

    it('should not show the form without the schedule of the group, because saving would delete the schedule', () => {
        const schedule$ = new Subject<TutorialGroupSchedule>();
        tutorialGroupApiService.getTutorialGroupSchedule.mockReturnValue(schedule$);
        tutorialGroupCourseAndGroupService.tutorialGroup.set(createTutorialGroup());
        createComponent();
        const form = () => fixture.nativeElement.querySelector('jhi-tutorial-edit');
        expect(form()).toBeNull();

        schedule$.error(new Error('network error'));
        fixture.detectChanges();

        expect(form()).toBeNull();
    });

    it('should show the form of a group that has no schedule', () => {
        tutorialGroupApiService.getTutorialGroupSchedule.mockReturnValue(of(undefined));
        tutorialGroupCourseAndGroupService.tutorialGroup.set(createTutorialGroup());
        createComponent();

        expect(fixture.nativeElement.querySelector('jhi-tutorial-edit')).not.toBeNull();
    });

    it('should show an error alert when loading the schedule fails on init', () => {
        const schedule$ = new Subject<TutorialGroupSchedule>();
        tutorialGroupApiService.getTutorialGroupSchedule.mockReturnValue(schedule$.asObservable());

        createComponent();

        expect(component.isScheduleLoading()).toBe(true);

        schedule$.error(new Error('network error'));

        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[role="alert"]')).not.toBeNull();
        expect(component.schedule()).toBeUndefined();
        expect(component.isScheduleLoading()).toBe(false);
    });

    it('retries a failed schedule read before allowing the group to be edited', () => {
        tutorialGroupCourseAndGroupService.tutorialGroup.set(createTutorialGroup());
        tutorialGroupApiService.getTutorialGroupSchedule.mockReturnValueOnce(throwError(() => new Error('offline'))).mockReturnValueOnce(of(createSchedule()));
        createComponent();
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('jhi-tutorial-edit')).toBeNull();
        fixture.nativeElement.querySelector('[data-testid="tutorial-schedule-retry"]').click();
        fixture.detectChanges();
        fixture.detectChanges();

        expect(tutorialGroupApiService.getTutorialGroupSchedule).toHaveBeenCalledTimes(2);
        expect(component.schedule()).toEqual(createSchedule());
        expect(fixture.nativeElement.querySelector('jhi-tutorial-edit')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="tutorial-schedule-retry"]')).toBeNull();
    });

    it('should update the tutorial group, refresh it, and return to the tutorial groups overview on success', async () => {
        const update$ = new Subject<void>();
        const updateEvent = createUpdateEvent();
        const router = TestBed.inject(Router);

        tutorialGroupApiService.updateTutorialGroup.mockReturnValue(update$.asObservable());
        tutorialGroupApiService.getTutorialGroupSchedule.mockReturnValue(of(createSchedule()));

        createComponent();
        tutorialGroupCourseAndGroupService.fetchTutorialGroup.mockClear();

        component.updateTutorialGroup(updateEvent);

        expect(tutorialGroupApiService.updateTutorialGroup).toHaveBeenCalledOnce();
        expect(tutorialGroupApiService.updateTutorialGroup).toHaveBeenCalledWith(2, 17, updateEvent.updateTutorialGroupDTO);
        expect(tutorialGroupCourseAndGroupService.isTutorialGroupLoading()).toBe(true);

        update$.next();
        update$.complete();
        await fixture.whenStable();

        expect(tutorialGroupCourseAndGroupService.isTutorialGroupLoading()).toBe(false);
        expect(tutorialGroupCourseAndGroupService.fetchTutorialGroup).toHaveBeenCalledOnce();
        expect(tutorialGroupCourseAndGroupService.fetchTutorialGroup).toHaveBeenCalledWith(2, 17);
        expect(router.navigate).toHaveBeenCalledWith(['/course-management', 2, 'tutorial-groups']);
        expect(entityTitleService.setTitle).toHaveBeenCalledWith(EntityType.TUTORIAL_GROUP, [17], 'Updated TG 1');
        expect(alertService.addErrorAlert).not.toHaveBeenCalled();
    });

    it('should show an error alert and stop loading when updating the tutorial group fails', () => {
        const update$ = new Subject<void>();
        const updateEvent = createUpdateEvent();
        const router = TestBed.inject(Router);

        tutorialGroupApiService.updateTutorialGroup.mockReturnValue(update$.asObservable());
        tutorialGroupApiService.getTutorialGroupSchedule.mockReturnValue(of(createSchedule()));

        createComponent();
        tutorialGroupCourseAndGroupService.fetchTutorialGroup.mockClear();

        component.updateTutorialGroup(updateEvent);

        expect(tutorialGroupCourseAndGroupService.isTutorialGroupLoading()).toBe(true);

        update$.error(new Error('network error'));

        expect(alertService.addErrorAlert).toHaveBeenCalledWith('artemisApp.pages.createOrEditTutorialGroup.networkError.updateGroup');
        expect(tutorialGroupCourseAndGroupService.isTutorialGroupLoading()).toBe(false);
        expect(tutorialGroupCourseAndGroupService.fetchTutorialGroup).not.toHaveBeenCalled();
        expect(router.navigate).not.toHaveBeenCalled();
    });

    it('should show an error alert when loading the schedule fails immediately', () => {
        tutorialGroupApiService.getTutorialGroupSchedule.mockReturnValue(throwError(() => new Error('network error')));

        createComponent();

        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[role="alert"]')).not.toBeNull();
        expect(component.isScheduleLoading()).toBe(false);
    });
});
