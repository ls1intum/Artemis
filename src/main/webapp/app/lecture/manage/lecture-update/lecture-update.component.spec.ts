import { AttachmentVideoUnit } from 'app/lecture/shared/entities/lecture-unit/attachmentVideoUnit.model';
import { AttachmentVideoUnitService } from '../lecture-units/services/attachment-video-unit.service';
import { TumLiveSaveRecoveryComponent } from '../lecture-units/tum-live-upload/tum-live-save-recovery.component';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { FormsModule } from '@angular/forms';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { Lecture } from 'app/lecture/shared/entities/lecture.model';
import { LectureCreationMode, LectureUpdateComponent } from 'app/lecture/manage/lecture-update/lecture-update.component';
import { hasLectureUnsavedChangesGuard } from 'app/lecture/manage/hasLectureUnsavedChanges.guard';
import { Course, CourseInformationSharingConfiguration } from 'app/course/shared/entities/course.model';
import { LectureService } from 'app/lecture/manage/services/lecture.service';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import dayjs from 'dayjs/esm';
import { MockComponent, MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { Subject, of, throwError } from 'rxjs';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { CourseTitleBarService } from 'app/course/shared/services/course-title-bar.service';
import { MockRouterLinkDirective } from 'test/helpers/mocks/directive/mock-router-link.directive';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { DocumentationButtonComponent } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { LectureTitleChannelNameComponent } from 'app/lecture/manage/lecture-title-channel-name/lecture-title-channel-name.component';
import { MarkdownEditorMonacoComponent } from 'app/editor/markdown-editor/monaco/markdown-editor-monaco.component';
import { TimelineStatus } from 'app/shared-ui/timeline/timeline.component';
import { LectureTimelineComponent } from 'app/lecture/manage/lecture-period/lecture-timeline.component';
import { LectureUnitManagementComponent } from 'app/lecture/manage/lecture-units/management/lecture-unit-management.component';
import { LectureUpdateUnitsComponent } from 'app/lecture/manage/lecture-units/lecture-units.component';
import { UnitCreationCardComponent } from 'app/lecture/manage/lecture-units/unit-creation-card/unit-creation-card.component';
import { signal } from '@angular/core';
import { Location } from '@angular/common';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { FontAwesomeTestingModule } from '@fortawesome/angular-fontawesome/testing';
import { CalendarService } from 'app/calendar/shared/service/calendar.service';
import { PdfDropZoneComponent } from '../pdf-drop-zone/pdf-drop-zone.component';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { PDF_UPLOAD_CONFIRMATION_STATE_KEY, PdfUploadConfirmation } from 'app/lecture/manage/lecture-update/pdf-upload-confirmation.model';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';

const VALID_SCHEDULE: TimelineStatus = { valid: true, empty: false, invalidItems: [] };
const INVALID_SCHEDULE: TimelineStatus = {
    valid: false,
    empty: false,
    invalidItems: [
        {
            labelStringKey: 'artemisApp.lecture.endDate',
            reasonKey: 'artemisApp.exercise.form.timeline.strictOrder',
            dateName: 'artemisApp.lecture.endDate',
            elementId: 'datepicker-1',
        },
    ],
};

describe('LectureUpdateComponent', () => {
    let lectureService: LectureService;
    let lectureUpdateComponentFixture: ComponentFixture<LectureUpdateComponent>;
    let lectureUpdateComponent: LectureUpdateComponent;
    let router: Router;

    let pastLecture: Lecture;

    beforeEach(() => {
        // Mock scrollIntoView which is not available in the test environment
        HTMLElement.prototype.scrollIntoView = vi.fn();
        const yesterday = dayjs().subtract(1, 'day');

        pastLecture = new Lecture();
        pastLecture.id = 6;
        pastLecture.title = 'past lecture';
        pastLecture.endDate = yesterday;

        TestBed.configureTestingModule({
            imports: [
                FormsModule,
                FontAwesomeTestingModule,
                LectureUpdateComponent,
                MockComponent(LectureTitleChannelNameComponent),
                MockComponent(LectureUpdateUnitsComponent),
                MockComponent(LectureTimelineComponent),
                MockComponent(LectureUnitManagementComponent),
                MockComponent(MarkdownEditorMonacoComponent),
                MockComponent(DocumentationButtonComponent),
                MockPipe(ArtemisTranslatePipe),
                MockPipe(ArtemisDatePipe),
                MockDirective(MarkdownDirective),
                MockRouterLinkDirective,
                MockComponent(UnitCreationCardComponent),
                MockComponent(PdfDropZoneComponent),
            ],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: Router, useClass: MockRouter },
                { provide: AccountService, useClass: MockAccountService },
                provideHttpClient(),
                provideHttpClientTesting(),
                MockProvider(CalendarService),
                { provide: ProfileService, useClass: MockProfileService },
                { provide: WebsocketService, useClass: MockWebsocketService },
            ],
        });
    });

    afterEach(() => {
        // Destroy the fixture to prevent NG0953 warnings from outputs emitting after destruction
        if (lectureUpdateComponentFixture) {
            lectureUpdateComponentFixture.destroy();
        }
        vi.restoreAllMocks();
    });

    async function configureActiveRouteMockAndCompileComponents(parentData: any = { course: { id: 1 } }, navigationState: Record<string, unknown> = { existingLectures: [] }) {
        const activatedRouteMock = {
            parent: {
                data: of(parentData),
                paramMap: of(convertToParamMap({ courseId: '1' })),
                snapshot: {
                    paramMap: convertToParamMap({ courseId: '1' }),
                },
            },
            queryParams: of({}),
            snapshot: {
                paramMap: convertToParamMap({ courseId: '1' }),
            },
            data: of(parentData),
        };

        TestBed.overrideProvider(ActivatedRoute, { useValue: activatedRouteMock });

        await TestBed.compileComponents();

        router = TestBed.inject(Router);
        // The page reads the navigation while it is created and the history entry when it initializes.
        vi.spyOn(router, 'currentNavigation').mockReturnValue({
            extras: { state: navigationState },
        } as any);
        TestBed.inject(Location).replaceState('/', '', navigationState);

        lectureUpdateComponentFixture = TestBed.createComponent(LectureUpdateComponent);
        lectureUpdateComponent = lectureUpdateComponentFixture.componentInstance;

        lectureService = TestBed.inject(LectureService);
        TestBed.inject(ActivatedRoute);
    }

    /** A stand-in for the content section with the state the page reads; its content is saved unless a test says otherwise. */
    function unitSectionWith(state: { hasUnsavedContent?: () => boolean; isSavingContent?: () => boolean; flushBufferedEdits?: () => void } = {}) {
        return signal({
            isUnitConfigurationValid: () => true,
            hasUnsavedContent: state.hasUnsavedContent ?? (() => false),
            isSavingContent: state.isSavingContent ?? (() => false),
            flushBufferedEdits: state.flushBufferedEdits ?? vi.fn(),
            recordingWorkActive: () => false,
            isCreationFormOpen: () => false,
        } as any);
    }

    async function configureValidLectureUpdateForm() {
        await configureActiveRouteMockAndCompileComponents({ course: { id: 1 }, lecture: { id: 6, title: 'Test Lecture', channelName: 'test-lecture' } });
        lectureUpdateComponent.titleSection = signal({ isValid: () => true, invalidReasons: () => [] } as any);
        lectureUpdateComponent.unitSection = unitSectionWith();
        lectureUpdateComponentFixture.detectChanges();
        await lectureUpdateComponentFixture.whenStable();

        lectureUpdateComponent.scheduleStatus.set(VALID_SCHEDULE);
        lectureUpdateComponentFixture.detectChanges();
    }

    it.each(['new lecture', 'existing lecture', 'new lecture with a recording'])('includes buffered Markdown on Save (%s)', async (scenario) => {
        const isEdit = scenario === 'existing lecture';
        await configureActiveRouteMockAndCompileComponents({ course: { id: 1 }, lecture: isEdit ? { id: 6, title: 'Lecture' } : undefined });
        lectureUpdateComponentFixture.detectChanges();
        lectureUpdateComponent.isEditMode.set(isEdit);
        if (scenario === 'new lecture with a recording') {
            lectureUpdateComponent['recording'].set(new File(['video'], 'lecture.mp4', { type: 'video/mp4' }));
        }

        const editor: MarkdownEditorMonacoComponent = lectureUpdateComponentFixture.debugElement.query(By.directive(MarkdownEditorMonacoComponent)).componentInstance;
        const description = 'Description typed immediately before saving';
        vi.spyOn(editor, 'flushPendingTextChange').mockImplementation(() => editor.markdownChange.emit(description));
        const save = vi.spyOn(lectureService, isEdit ? 'update' : 'create').mockReturnValue(new Subject<Lecture>());

        lectureUpdateComponent.save();

        expect(save).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ description }));
    });

    it('should create lecture', async () => {
        await configureActiveRouteMockAndCompileComponents();
        lectureUpdateComponent.lecture.set({ title: 'test1', channelName: 'test1' } as Lecture);

        const createSpy = vi.spyOn(lectureService, 'create').mockReturnValue(
            of({
                id: 3,
                title: 'test1',
                course: {
                    id: 1,
                },
            } as Lecture),
        );
        const calendarService = TestBed.inject(CalendarService);
        const refreshSpy = vi.spyOn(calendarService, 'reloadEvents');

        lectureUpdateComponent.save();
        await lectureUpdateComponentFixture.whenStable();

        expect(createSpy).toHaveBeenCalledTimes(1);
        expect(createSpy).toHaveBeenCalledWith({ title: 'test1', channelName: 'test1' });
        expect(refreshSpy).toHaveBeenCalledTimes(1);
    });

    it('leaves the create route only after both saves and hands over the file outside browser history', async () => {
        await configureActiveRouteMockAndCompileComponents();
        const file = new File(['video'], 'lecture.mp4', { type: 'video/mp4' });
        lectureUpdateComponent['recording'].set(file);
        lectureUpdateComponent.courseId.set(1);
        const lecture = new Subject<Lecture>();
        const unit = new Subject<AttachmentVideoUnit>();
        const createLecture = vi.spyOn(lectureService, 'create').mockReturnValue(lecture);
        const createUnit = vi.spyOn(TestBed.inject(AttachmentVideoUnitService), 'create').mockReturnValue(unit);
        const navigate = vi.spyOn(router, 'navigateByUrl');

        lectureUpdateComponent.save();
        lectureUpdateComponent.save();
        expect(createLecture).toHaveBeenCalledOnce();
        expect(createUnit).not.toHaveBeenCalled();
        expect(navigate).not.toHaveBeenCalled();

        lecture.next({ id: 55, course: { id: 1 } } as Lecture);
        expect(createUnit).toHaveBeenCalledExactlyOnceWith(55, expect.objectContaining({ videoSource: undefined }));
        expect(TestBed.inject(Location).getState()).toMatchObject({ tumLiveRecordingSavePending: { courseId: 1, lectureId: 55 } });
        expect(navigate).not.toHaveBeenCalled();
        unit.next({ id: 90 });
        unit.complete();
        lecture.complete();

        expect(navigate).toHaveBeenCalledWith(expect.anything(), {
            replaceUrl: true,
            info: expect.objectContaining({ target: { courseId: 1, lectureId: 55, unitId: 90 }, file, fromCreate: true }),
            state: { lectureDetailsSavedAt: expect.any(String) },
        });
        expect((TestBed.inject(Location).getState() as Record<string, unknown>).tumLiveRecordingCheckpoint).toEqual({ courseId: 1, lectureId: 55, unitId: 90 });
        expect(TestBed.inject(Location).getState()).not.toHaveProperty('tumLiveRecordingSavePending');
    });

    it.each(['lecture', 'unit'])('ignores the late %s save after confirming leave', async (phase) => {
        await configureActiveRouteMockAndCompileComponents();
        lectureUpdateComponent['recording'].set(new File(['video'], 'lecture.mp4', { type: 'video/mp4' }));
        lectureUpdateComponent.courseId.set(1);
        const lecture = new Subject<Lecture>();
        const unit = new Subject<AttachmentVideoUnit>();
        vi.spyOn(lectureService, 'create').mockReturnValue(lecture);
        const createUnit = vi.spyOn(TestBed.inject(AttachmentVideoUnitService), 'create').mockReturnValue(unit);
        const navigate = vi.spyOn(router, 'navigateByUrl');

        lectureUpdateComponent.save();
        if (phase === 'unit') {
            lecture.next({ id: 55, course: { id: 1 } } as Lecture);
        }
        const confirmation = lectureUpdateComponentFixture.debugElement.injector.get(TumAetUiConfirmationService);
        lectureUpdateComponent.confirmLeave().subscribe();
        confirmation.request(undefined)!.accept();

        expect(lecture.observed).toBe(false);
        expect(unit.observed).toBe(false);
        lecture.next({ id: 55, course: { id: 1 } } as Lecture);
        unit.next({ id: 90 });
        expect(createUnit).toHaveBeenCalledTimes(phase === 'unit' ? 1 : 0);
        expect(navigate).not.toHaveBeenCalled();
    });

    it('keeps the recording save locked when the acknowledged lecture loses its unit response', async () => {
        await configureActiveRouteMockAndCompileComponents();
        lectureUpdateComponent['recording'].set(new File(['video'], 'lecture.mp4', { type: 'video/mp4' }));
        lectureUpdateComponent.courseId.set(1);
        const lectureCreate = vi.spyOn(lectureService, 'create').mockReturnValue(of({ id: 55 } as Lecture));
        const lectureUpdate = vi.spyOn(lectureService, 'update');
        const unitCreate = vi.spyOn(TestBed.inject(AttachmentVideoUnitService), 'create').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
        const navigate = vi.spyOn(router, 'navigateByUrl');

        lectureUpdateComponent.save();
        lectureUpdateComponent.save();
        expect(lectureCreate).toHaveBeenCalledOnce();
        expect(unitCreate).toHaveBeenCalledOnce();
        expect(lectureUpdateComponent['recordingRecovery']()).toEqual({ courseId: 1, lectureId: 55 });
        expect(navigate).not.toHaveBeenCalled();

        lectureUpdateComponent['recording'].set(undefined);
        lectureUpdateComponent.save();
        expect(lectureCreate).toHaveBeenCalledOnce();
        expect(unitCreate).toHaveBeenCalledOnce();
        expect(lectureUpdate).not.toHaveBeenCalled();
        expect(navigate).not.toHaveBeenCalled();
    });

    it.each([
        ['lecture', false],
        ['lecture', true],
        ['unit', false],
        ['unit', true],
    ])('restores recovery for the %s POST after reload (response failed: %s)', async (stage, responseFailed) => {
        await configureActiveRouteMockAndCompileComponents();
        vi.spyOn(router, 'url', 'get').mockReturnValue('/course-management/1/lectures/new');
        const lectureResponse = new Subject<Lecture>();
        const lectureCreate = vi.spyOn(lectureService, 'create').mockReturnValue(lectureResponse);
        const unitResponse = new Subject<AttachmentVideoUnit>();
        const createUnit = vi.spyOn(TestBed.inject(AttachmentVideoUnitService), 'create').mockReturnValue(unitResponse);
        const savedUnit = new AttachmentVideoUnit();
        savedUnit.id = 90;
        savedUnit.name = 'Recording';
        const read =
            stage === 'lecture'
                ? vi.spyOn(lectureService, 'findAllByCourseId').mockReturnValue(of([{ id: 55, title: 'Lecture' }]))
                : vi.spyOn(lectureService, 'findWithDetails').mockReturnValue(of({ id: 55, lectureUnits: [savedUnit] }));
        const navigate = vi.spyOn(router, 'navigateByUrl');
        lectureUpdateComponentFixture.detectChanges();

        const recording = new File(['video'], 'lecture.mp4', { type: 'video/mp4' });
        lectureUpdateComponent['recording'].set(recording);
        lectureUpdateComponent.save();
        expect(TestBed.inject(Location).getState()).toMatchObject({ tumLiveRecordingSavePending: { courseId: 1 } });
        if (stage === 'unit') {
            lectureResponse.next({ id: 55 } as Lecture);
        }
        if (responseFailed) {
            const response = stage === 'lecture' ? lectureResponse : unitResponse;
            response.error(new HttpErrorResponse({ status: 0 }));
        }

        lectureUpdateComponentFixture.destroy();
        lectureUpdateComponentFixture = TestBed.createComponent(LectureUpdateComponent);
        lectureUpdateComponent = lectureUpdateComponentFixture.componentInstance;
        lectureUpdateComponentFixture.detectChanges();

        expect(navigate).not.toHaveBeenCalled();
        expect(lectureUpdateComponent['recording']()).toBeUndefined();
        const recovery = lectureUpdateComponentFixture.debugElement.query(By.directive(TumLiveSaveRecoveryComponent));
        expect(recovery).not.toBeNull();
        recovery.query(By.css('button')).nativeElement.click();
        lectureUpdateComponentFixture.detectChanges();

        expect(read).toHaveBeenCalledExactlyOnceWith(stage === 'lecture' ? 1 : 55);
        expect((recovery.componentInstance as TumLiveSaveRecoveryComponent).entries()?.[0].navigation.target).toEqual({
            courseId: 1,
            lectureId: 55,
            unitId: stage === 'unit' ? 90 : undefined,
        });
        lectureUpdateComponent['recording'].set(recording);
        lectureUpdateComponent.save();
        lectureUpdateComponent['continueRecording']();
        expect(lectureCreate).toHaveBeenCalledOnce();
        expect(createUnit).toHaveBeenCalledTimes(stage === 'unit' ? 1 : 0);
        expect(navigate).not.toHaveBeenCalled();
    });

    it('clears the pending marker when the first lecture create is definitively rejected', async () => {
        await configureActiveRouteMockAndCompileComponents();
        lectureUpdateComponent.courseId.set(1);
        lectureUpdateComponent['recording'].set(new File(['video'], 'lecture.mp4', { type: 'video/mp4' }));
        const createLecture = vi
            .spyOn(lectureService, 'create')
            .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 403 })))
            .mockReturnValueOnce(of({ id: 55 } as Lecture));
        const createUnit = vi.spyOn(TestBed.inject(AttachmentVideoUnitService), 'create').mockReturnValue(of({ id: 90 }));

        lectureUpdateComponent.save();

        expect(TestBed.inject(Location).getState()).not.toHaveProperty('tumLiveRecordingSavePending');
        expect(createUnit).not.toHaveBeenCalled();

        lectureUpdateComponent.save();

        expect(createLecture).toHaveBeenCalledTimes(2);
        expect(createUnit).toHaveBeenCalledOnce();
    });

    it('keeps the saved lecture retryable when the recording unit create is definitively rejected', async () => {
        await configureActiveRouteMockAndCompileComponents();
        lectureUpdateComponent.courseId.set(1);
        lectureUpdateComponent['recording'].set(new File(['video'], 'lecture.mp4', { type: 'video/mp4' }));
        const createLecture = vi.spyOn(lectureService, 'create').mockReturnValue(of({ id: 55 } as Lecture));
        const createUnit = vi
            .spyOn(TestBed.inject(AttachmentVideoUnitService), 'create')
            .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 403 })))
            .mockReturnValueOnce(of({ id: 90 }));

        lectureUpdateComponent.save();

        expect((TestBed.inject(Location).getState() as Record<string, unknown>).tumLiveRecordingCheckpoint).toEqual({ courseId: 1, lectureId: 55 });
        expect(TestBed.inject(Location).getState()).not.toHaveProperty('tumLiveRecordingSavePending');
        expect(lectureUpdateComponent['recordingRecovery']()).toBeUndefined();

        lectureUpdateComponent.save();

        expect(createLecture).toHaveBeenCalledOnce();
        expect(createUnit).toHaveBeenCalledTimes(2);
    });

    it.each([false, true])('uses the already saved lecture when adding a recording after failed navigation (details edited: %s)', async (detailsEdited) => {
        await configureActiveRouteMockAndCompileComponents();
        lectureUpdateComponentFixture.detectChanges();
        lectureUpdateComponent.isEditMode.set(false);
        lectureUpdateComponent.lecture.set({ title: 'Lecture' } as Lecture);
        const savedLecture = { id: 55, course: { id: 1 } } as Lecture;
        const create = vi.spyOn(lectureService, 'create').mockReturnValue(of(savedLecture));
        const update = vi.spyOn(lectureService, 'update').mockReturnValue(of(savedLecture));
        vi.spyOn(router, 'navigate').mockResolvedValue(false);
        const navigateToEditor = vi.spyOn(router, 'navigateByUrl');
        const createUnit = vi.spyOn(TestBed.inject(AttachmentVideoUnitService), 'create').mockReturnValue(of({ id: 90 }));

        lectureUpdateComponent.save();
        await vi.waitFor(() => expect(lectureUpdateComponent.lecture().id).toBe(55));

        if (detailsEdited) {
            lectureUpdateComponent.onLectureChange({ id: 55, title: 'Renamed lecture' } as Lecture);
        }
        lectureUpdateComponent['recording'].set(new File(['video'], 'lecture.mp4', { type: 'video/mp4' }));
        lectureUpdateComponent.save();

        expect(create).toHaveBeenCalledOnce();
        expect(update).toHaveBeenCalledTimes(detailsEdited ? 1 : 0);
        expect(createUnit).toHaveBeenCalledExactlyOnceWith(55, expect.any(AttachmentVideoUnit));
        expect(navigateToEditor).toHaveBeenCalledOnce();
    });

    it('should edit a lecture', async () => {
        await configureActiveRouteMockAndCompileComponents({ course: { id: 1 }, lecture: { id: 6 } });
        const navigateSpy = vi.spyOn(router, 'navigate');

        await lectureUpdateComponentFixture.whenStable();
        lectureUpdateComponent.lecture.set({ id: 6, title: 'test1Updated', channelName: 'test1Updated' } as Lecture);

        const updateSpy = vi.spyOn(lectureService, 'update').mockReturnValue(
            of({
                id: 6,
                title: 'test1Updated',
                course: {
                    id: 1,
                },
            } as Lecture),
        );
        const calendarService = TestBed.inject(CalendarService);
        const refreshSpy = vi.spyOn(calendarService, 'reloadEvents');

        lectureUpdateComponent.save();
        await lectureUpdateComponentFixture.whenStable();

        // Saving the details keeps the editor open, so the content below can still be edited.
        expect(navigateSpy).not.toHaveBeenCalled();
        expect(lectureUpdateComponent.lastSavedAt()).toBeDefined();
        expect(lectureUpdateComponent.lectureOnInit.title).toBe('test1Updated');
        expect(lectureUpdateComponent.isChangeMadeToTitleOrPeriodSection()).toBe(false);
        expect(lectureUpdateComponent.shouldDisplayDismissWarning).toBe(true);

        expect(updateSpy).toHaveBeenCalledTimes(1);
        expect(updateSpy).toHaveBeenCalledWith(expect.objectContaining({ id: 6, title: 'test1Updated', channelName: 'test1Updated' }));
        expect(refreshSpy).toHaveBeenCalledTimes(1);
    });

    it('should open the editor of a created lecture in place of the creation page', async () => {
        await configureActiveRouteMockAndCompileComponents();
        lectureUpdateComponent.isEditMode.set(false);
        lectureUpdateComponent.lecture.set({ title: 'test1', channelName: 'lecture-test1' } as Lecture);
        const navigateSpy = vi.spyOn(router, 'navigate');
        vi.spyOn(lectureService, 'create').mockReturnValue(of({ id: 3, title: 'test1', course: { id: 1 } } as Lecture));

        lectureUpdateComponent.save();
        await lectureUpdateComponentFixture.whenStable();

        expect(navigateSpy).toHaveBeenCalledWith(['course-management', 1, 'lectures', 3, 'edit'], {
            replaceUrl: true,
            state: { lectureDetailsSavedAt: expect.any(String) },
        });
        // The editor of the new lecture takes over, so the creation page is left without asking.
        expect(lectureUpdateComponent.shouldDisplayDismissWarning).toBe(false);
    });

    it.each([
        ['cancels the navigation to its editor', () => Promise.resolve(false)],
        ['cannot load its editor', () => Promise.reject(new Error('The editor could not be loaded'))],
    ])('should keep the created lecture when the router %s, so saving again updates it', async (_, navigation) => {
        await configureActiveRouteMockAndCompileComponents();
        lectureUpdateComponentFixture.detectChanges();
        await lectureUpdateComponentFixture.whenStable();
        lectureUpdateComponent.isEditMode.set(false);
        lectureUpdateComponent.lecture.set({ title: 'test1', channelName: 'lecture-test1' } as Lecture);
        vi.spyOn(router, 'navigate').mockImplementation(navigation);
        const created = { id: 3, title: 'test1', course: { id: 1 } } as Lecture;
        const createSpy = vi.spyOn(lectureService, 'create').mockReturnValue(of(created));
        const updateSpy = vi.spyOn(lectureService, 'update').mockReturnValue(of(created));

        lectureUpdateComponent.save();

        await vi.waitFor(() => expect(lectureUpdateComponent.lecture().id).toBe(3));
        expect(lectureUpdateComponent.isChangeMadeToTitleOrPeriodSection()).toBe(false);
        expect(lectureUpdateComponent.shouldDisplayDismissWarning).toBe(true);
        lectureUpdateComponent.save();
        expect(createSpy).toHaveBeenCalledOnce();
        expect(updateSpy).toHaveBeenCalledWith(expect.objectContaining({ id: 3 }));
    });

    it('should keep its own lecture after saving and count what was typed meanwhile as unsaved', async () => {
        const course = { id: 1, courseInformationSharingConfiguration: CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING } as Course;
        await configureActiveRouteMockAndCompileComponents({ course, lecture: { id: 6, title: 'Old title', channelName: 'lecture-old-title', course } });
        lectureUpdateComponentFixture.detectChanges();
        const response = new Subject<Lecture>();
        vi.spyOn(lectureService, 'update').mockReturnValue(response);

        lectureUpdateComponent.onLectureChange({ id: 6, title: 'New title', channelName: 'lecture-new-title', course } as Lecture);
        lectureUpdateComponent.save();
        lectureUpdateComponent.onLectureChange({ id: 6, title: 'Newer title', channelName: 'lecture-newer-title', course } as Lecture);
        // The response describes the course only in part, without its communication settings.
        response.next({ id: 6, title: 'New title', channelName: 'lecture-new-title', course: { id: 1 } } as Lecture);

        expect(lectureUpdateComponent.lecture().course?.courseInformationSharingConfiguration).toBe(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
        expect(lectureUpdateComponent.lecture().title).toBe('Newer title');
        expect(lectureUpdateComponent.lectureOnInit.title).toBe('New title');
        expect(lectureUpdateComponent.changedSections()).toEqual(['artemisApp.exercise.form.sections.general']);
    });

    it('should offer the choice between a lecture and a series in the title bar only while creating', async () => {
        await configureValidLectureUpdateForm();
        const titleBar = TestBed.inject(CourseTitleBarService);
        expect(titleBar.actionsTemplate()).toBeUndefined();

        lectureUpdateComponent.isEditMode.set(false);
        lectureUpdateComponentFixture.detectChanges();
        expect(titleBar.actionsTemplate()).toBeDefined();

        lectureUpdateComponent.selectedCreateLectureOption.set(LectureCreationMode.SERIES);
        lectureUpdateComponentFixture.detectChanges();
        expect(titleBar.actionsTemplate()).toBeDefined();
        expect(lectureUpdateComponentFixture.nativeElement.querySelector('jhi-lecture-series-create')).not.toBeNull();
        expect(lectureUpdateComponentFixture.nativeElement.querySelector('jhi-lecture-edit-footer')).toBeNull();
    });

    it('should name the missing title in the footer and offer to create the lecture', async () => {
        await configureActiveRouteMockAndCompileComponents();
        vi.spyOn(router, 'url', 'get').mockReturnValue('/course-management/1/lectures/new');
        lectureUpdateComponentFixture.detectChanges();
        await lectureUpdateComponentFixture.whenStable();
        lectureUpdateComponentFixture.detectChanges();

        const page: HTMLElement = lectureUpdateComponentFixture.nativeElement;
        expect(page.querySelector('[data-testid="form-footer-hint"]')?.textContent).toContain('artemisApp.lecture.title');
        expect(page.querySelector('#save-entity')?.textContent).toContain('artemisApp.lecture.home.createLabel');
        expect(lectureUpdateComponent.formSections().map((section) => section.title)).toEqual([
            'artemisApp.exercise.form.sections.general',
            'artemisApp.exercise.form.sections.schedule',
        ]);
    });

    describe('reloading or closing the tab', () => {
        const unloadEvent = () => ({ preventDefault: vi.fn() }) as unknown as BeforeUnloadEvent;

        it('should ask the browser to confirm while details are unsaved or content is being saved', async () => {
            await configureValidLectureUpdateForm();
            const isSavingContent = signal(false);
            lectureUpdateComponent.unitSection = unitSectionWith({ isSavingContent });

            const quiet = unloadEvent();
            lectureUpdateComponent.onBeforeUnload(quiet);
            expect(quiet.preventDefault).not.toHaveBeenCalled();

            isSavingContent.set(true);
            const whileSaving = unloadEvent();
            lectureUpdateComponent.onBeforeUnload(whileSaving);
            expect(whileSaving.preventDefault).toHaveBeenCalledOnce();

            isSavingContent.set(false);
            lectureUpdateComponent.isChangeMadeToTitleOrPeriodSection.set(true);
            const withDetails = unloadEvent();
            lectureUpdateComponent.onBeforeUnload(withDetails);
            expect(withDetails.preventDefault).toHaveBeenCalledOnce();
        });

        it('should send text the markdown editor still holds before the browser decides, so a reload right after typing asks too', async () => {
            await configureValidLectureUpdateForm();
            const isSavingContent = signal(false);
            const flushBufferedEdits = vi.fn(() => isSavingContent.set(true));
            lectureUpdateComponent.unitSection = unitSectionWith({ isSavingContent, flushBufferedEdits });

            const event = unloadEvent();
            lectureUpdateComponent.onBeforeUnload(event);

            expect(flushBufferedEdits).toHaveBeenCalledOnce();
            expect(event.preventDefault).toHaveBeenCalledOnce();
        });

        it('should keep asking while the details of an existing lecture are saved, since the save does not cover content that could not be saved', async () => {
            await configureValidLectureUpdateForm();
            lectureUpdateComponent.unitSection = unitSectionWith({ hasUnsavedContent: () => true });
            vi.spyOn(lectureService, 'update').mockReturnValue(new Subject<Lecture>());
            lectureUpdateComponent.isChangeMadeToTitleOrPeriodSection.set(true);

            lectureUpdateComponent.save();

            expect(lectureUpdateComponent.isSaving()).toBe(true);
            expect(lectureUpdateComponent.shouldDisplayDismissWarning).toBe(true);
            const event = unloadEvent();
            lectureUpdateComponent.onBeforeUnload(event);
            expect(event.preventDefault).toHaveBeenCalledOnce();
            const confirmSpy = vi.spyOn(lectureUpdateComponent, 'confirmLeave').mockReturnValue(of(false));
            await hasLectureUnsavedChangesGuard(lectureUpdateComponent, undefined as any, undefined as any, undefined as any);
            expect(confirmSpy).toHaveBeenCalledOnce();
        });

        it('should not ask after the page decided to leave on purpose', async () => {
            await configureValidLectureUpdateForm();
            lectureUpdateComponent.isChangeMadeToTitleOrPeriodSection.set(true);
            lectureUpdateComponent.shouldDisplayDismissWarning = false;

            const event = unloadEvent();
            lectureUpdateComponent.onBeforeUnload(event);

            expect(event.preventDefault).not.toHaveBeenCalled();
        });
    });

    it('should not ask about the single lecture form while a series is created', async () => {
        await configureActiveRouteMockAndCompileComponents();
        lectureUpdateComponent.isEditMode.set(false);
        lectureUpdateComponent.isChangeMadeToTitleOrPeriodSection.set(true);
        expect(lectureUpdateComponent.hasUnsavedChanges()).toBe(true);

        lectureUpdateComponent.selectedCreateLectureOption.set(LectureCreationMode.SERIES);

        expect(lectureUpdateComponent.hasUnsavedChanges()).toBe(false);
    });

    it('should confirm in the editor of a created lecture when it was saved, once', async () => {
        await configureActiveRouteMockAndCompileComponents(
            { course: { id: 1 }, lecture: { id: 3, title: 'test1', course: { id: 1 } } },
            { lectureDetailsSavedAt: '2026-10-01T09:30:00.000Z', navigationId: 3 },
        );
        lectureUpdateComponentFixture.detectChanges();

        expect(lectureUpdateComponent.lastSavedAt()?.toISOString()).toBe('2026-10-01T09:30:00.000Z');
        // A reload or a later step back to this page must not show the time again.
        expect(TestBed.inject(Location).getState()).toEqual({ navigationId: 3 });
    });

    it('should close the editor of a created lecture to the lecture list, since going back could leave Artemis', async () => {
        await configureActiveRouteMockAndCompileComponents(
            { course: { id: 1 }, lecture: { id: 3, title: 'test1', course: { id: 1 } } },
            { lectureDetailsSavedAt: '2026-10-01T09:30:00.000Z' },
        );
        lectureUpdateComponentFixture.detectChanges();
        const navigateSpy = vi.spyOn(router, 'navigate');

        lectureUpdateComponent.previousState();

        expect(navigateSpy).toHaveBeenCalledWith(['course-management', '1', 'lectures']);
    });

    it('should ask again before leaving when saving failed', async () => {
        await configureActiveRouteMockAndCompileComponents({ course: { id: 1 }, lecture: { id: 6 } });
        lectureUpdateComponentFixture.detectChanges();
        vi.spyOn(lectureService, 'update').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));

        lectureUpdateComponent.save();
        await lectureUpdateComponentFixture.whenStable();

        expect(lectureUpdateComponent.isSaving()).toBe(false);
        expect(lectureUpdateComponent.shouldDisplayDismissWarning).toBe(true);
    });

    it('should mark the details as changed when the title component reports a change', async () => {
        await configureActiveRouteMockAndCompileComponents({ course: { id: 1 }, lecture: { id: 6, title: 'Old title' } });
        lectureUpdateComponentFixture.detectChanges();

        lectureUpdateComponent.onLectureChange({ id: 6, title: 'New title' } as Lecture);

        expect(lectureUpdateComponent.lecture().title).toBe('New title');
        expect(lectureUpdateComponent.isChangeMadeToTitleOrPeriodSection()).toBe(true);
        expect(lectureUpdateComponent.changedSections()).toEqual(['artemisApp.exercise.form.sections.general']);
    });

    it('should navigate to previous state', async () => {
        await configureActiveRouteMockAndCompileComponents({ course: { id: 1 }, lecture: { id: 6, title: '', course: { id: 1 } } });

        lectureUpdateComponent.ngOnInit();
        await lectureUpdateComponentFixture.whenStable();

        const navigateSpy = vi.spyOn(router, 'navigate');
        const previousState = vi.spyOn(lectureUpdateComponent, 'previousState');
        lectureUpdateComponent.previousState();

        expect(previousState).toHaveBeenCalledTimes(1);

        const expectedPath = ['course-management', '1', 'lectures', '6'];
        expect(navigateSpy).toHaveBeenCalledWith(expectedPath);
    });

    it('should leave at once without unsaved changes', async () => {
        await configureActiveRouteMockAndCompileComponents({ course: { id: 1 }, lecture: { id: 6, title: 'Old title', course: { id: 1 } } });
        lectureUpdateComponentFixture.detectChanges();
        const navigateSpy = vi.spyOn(router, 'navigate');
        const confirmationService = lectureUpdateComponentFixture.debugElement.injector.get(TumAetUiConfirmationService);

        lectureUpdateComponent.previousState();

        expect(confirmationService.request(undefined)).toBeUndefined();
        expect(navigateSpy).toHaveBeenCalledWith(['course-management', '1', 'lectures', '6']);
    });

    it('should ask before leaving unsaved changes, stay when the user keeps editing and leave without asking again on discard', async () => {
        await configureActiveRouteMockAndCompileComponents({ course: { id: 1 }, lecture: { id: 6, title: 'Old title', course: { id: 1 } } });
        lectureUpdateComponentFixture.detectChanges();
        const navigateSpy = vi.spyOn(router, 'navigate');
        const confirmationService = lectureUpdateComponentFixture.debugElement.injector.get(TumAetUiConfirmationService);
        lectureUpdateComponent.onLectureChange({ id: 6, title: 'New title', course: { id: 1 } } as Lecture);

        lectureUpdateComponent.previousState();
        confirmationService.request(undefined)?.reject?.();

        // Nothing navigated yet, so the history keeps the entry the user came from.
        expect(navigateSpy).not.toHaveBeenCalled();
        expect(lectureUpdateComponent.shouldDisplayDismissWarning).toBe(true);

        lectureUpdateComponent.previousState();
        confirmationService.request(undefined)?.accept();

        expect(lectureUpdateComponent.shouldDisplayDismissWarning).toBe(false);
        expect(navigateSpy).toHaveBeenCalledWith(['course-management', '1', 'lectures', '6']);
    });

    describe('Enter in the details', () => {
        function pressEnter(target: HTMLElement): KeyboardEvent {
            const event = new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true });
            target.dispatchEvent(event);
            return event;
        }

        function addField(type: string): HTMLInputElement {
            const field = document.createElement('input');
            field.type = type;
            lectureUpdateComponentFixture.nativeElement.querySelector('section').appendChild(field);
            return field;
        }

        it('should save changed details from a single-line field, as the form of the page did', async () => {
            await configureValidLectureUpdateForm();
            const saveSpy = vi.spyOn(lectureUpdateComponent, 'save').mockImplementation(() => {});
            const textField = addField('text');

            pressEnter(textField);
            expect(saveSpy).not.toHaveBeenCalled();

            lectureUpdateComponent.isChangeMadeToTitleOrPeriodSection.set(true);
            const event = pressEnter(textField);

            expect(saveSpy).toHaveBeenCalledOnce();
            expect(event.defaultPrevented).toBe(true);
        });

        it('should not save from a checkbox, from a field of the content, nor while saving is blocked', async () => {
            await configureValidLectureUpdateForm();
            const saveSpy = vi.spyOn(lectureUpdateComponent, 'save').mockImplementation(() => {});
            lectureUpdateComponent.isChangeMadeToTitleOrPeriodSection.set(true);

            pressEnter(addField('checkbox'));
            const contentField = document.createElement('input');
            contentField.type = 'text';
            lectureUpdateComponentFixture.nativeElement.querySelector('jhi-lecture-update-units').appendChild(contentField);
            pressEnter(contentField);
            lectureUpdateComponent.scheduleStatus.set(INVALID_SCHEDULE);
            pressEnter(addField('text'));

            expect(saveSpy).not.toHaveBeenCalled();
        });
    });

    it('should disable saving when the timeline is invalid', async () => {
        await configureValidLectureUpdateForm();

        lectureUpdateComponent.isChangeMadeToTitleOrPeriodSection.set(true);
        lectureUpdateComponentFixture.detectChanges();

        expect(lectureUpdateComponent.saveBlockedReasons()).toEqual([]);
        const saveButton = lectureUpdateComponentFixture.debugElement.query(By.css('#save-entity')).nativeElement as HTMLButtonElement;
        expect(saveButton.getAttribute('aria-disabled')).toBe('false');

        lectureUpdateComponent.scheduleStatus.set(INVALID_SCHEDULE);
        lectureUpdateComponentFixture.detectChanges();

        expect(saveButton.getAttribute('aria-disabled')).toBe('true');
        expect(lectureUpdateComponent.saveBlockedReasons().map((reason) => reason.field?.elementId)).toEqual(['datepicker-1']);
        const saveSpy = vi.spyOn(lectureUpdateComponent, 'save');
        saveButton.click();
        expect(saveSpy).not.toHaveBeenCalled();
    });

    it('should allow the description at the limit and block it one character over', async () => {
        await configureValidLectureUpdateForm();
        const editor: MarkdownEditorMonacoComponent = lectureUpdateComponentFixture.debugElement.query(By.directive(MarkdownEditorMonacoComponent)).componentInstance;
        const saveButton = lectureUpdateComponentFixture.debugElement.query(By.css('#save-entity')).nativeElement as HTMLButtonElement;

        editor.markdownChange.emit('a'.repeat(50_000));
        lectureUpdateComponentFixture.detectChanges();

        expect(lectureUpdateComponent.saveBlockedReasons()).toEqual([]);
        expect(saveButton.getAttribute('aria-disabled')).toBe('false');
        expect(lectureUpdateComponentFixture.debugElement.query(By.css('[data-testid="lecture-description-length-error"]'))).toBeNull();

        editor.markdownChange.emit('a'.repeat(50_001));
        lectureUpdateComponentFixture.detectChanges();

        expect(lectureUpdateComponent.saveBlockedReasons().map((reason) => reason.translateKey)).toEqual(['artemisApp.lecture.descriptionMaxLength']);
        expect(saveButton.getAttribute('aria-disabled')).toBe('true');
        expect(editor.ariaInvalid()).toBe(true);
        expect(lectureUpdateComponentFixture.debugElement.query(By.css('[data-testid="lecture-description-length-error"]'))).not.toBeNull();
        expect(lectureUpdateComponent.formSections()[0].valid).toBe(false);
    });

    it('should flush and reject a buffered description over the limit before sending it', async () => {
        await configureValidLectureUpdateForm();
        const editor: MarkdownEditorMonacoComponent = lectureUpdateComponentFixture.debugElement.query(By.directive(MarkdownEditorMonacoComponent)).componentInstance;
        vi.spyOn(editor, 'flushPendingTextChange').mockImplementation(() => editor.markdownChange.emit('a'.repeat(50_001)));
        const updateSpy = vi.spyOn(lectureService, 'update').mockReturnValue(new Subject<Lecture>());

        lectureUpdateComponent.save();

        expect(updateSpy).not.toHaveBeenCalled();
        expect(lectureUpdateComponent.saveBlockedReasons().map((reason) => reason.translateKey)).toEqual(['artemisApp.lecture.descriptionMaxLength']);
    });

    describe('isChangeMadeToTitleSection', () => {
        it('should detect changes made to the title section', async () => {
            await configureActiveRouteMockAndCompileComponents();
            lectureUpdateComponent.lecture.set({ title: 'new title', channelName: 'new channel', description: 'new description' } as Lecture);
            lectureUpdateComponent.lectureOnInit = { title: 'old title', channelName: 'old channel', description: 'old description' } as Lecture;
            expect(lectureUpdateComponent.isChangeMadeToTitleSection()).toBe(true);

            lectureUpdateComponent.lecture.set({
                title: lectureUpdateComponent.lectureOnInit.title,
                channelName: lectureUpdateComponent.lectureOnInit.channelName,
                description: lectureUpdateComponent.lectureOnInit.description,
            } as Lecture);
            expect(lectureUpdateComponent.isChangeMadeToTitleSection()).toBe(false);
        });

        it('should handle undefined from description properly', async () => {
            await configureActiveRouteMockAndCompileComponents();
            lectureUpdateComponent.lecture.set({ title: 'new title', channelName: 'new channel', description: 'new description' } as Lecture);
            lectureUpdateComponent.lectureOnInit = { title: 'old title', channelName: 'old channel', description: undefined } as Lecture;
            expect(lectureUpdateComponent.isChangeMadeToTitleSection()).toBe(true);

            lectureUpdateComponent.lecture.set({
                title: lectureUpdateComponent.lectureOnInit.title,
                channelName: lectureUpdateComponent.lectureOnInit.channelName,
                description: '',
            } as Lecture);
            expect(lectureUpdateComponent.isChangeMadeToTitleSection()).toBe(false);
        });
    });

    describe('isChangeMadeToPeriodSection', () => {
        it('should store the emitted status of the schedule and update the period change state when dates change', async () => {
            await configureActiveRouteMockAndCompileComponents();
            lectureUpdateComponentFixture.detectChanges();
            lectureUpdateComponent.lectureOnInit = { startDate: dayjs(), endDate: dayjs().add(1, 'day') } as Lecture;
            lectureUpdateComponent.lecture.set({ startDate: dayjs().add(2, 'days'), endDate: dayjs().add(3, 'days') } as Lecture);
            const timeline = lectureUpdateComponentFixture.debugElement.query(By.directive(LectureTimelineComponent)).componentInstance as LectureTimelineComponent;

            timeline.timelineStatusChange.emit(INVALID_SCHEDULE);
            timeline.datesChanged.emit();

            expect(lectureUpdateComponent.scheduleStatus()).toEqual(INVALID_SCHEDULE);
            expect(lectureUpdateComponent.isChangeMadeToTitleOrPeriodSection()).toBe(true);
            expect(lectureUpdateComponent.changedSections()).toEqual(['artemisApp.exercise.form.sections.schedule']);
        });

        it('should detect changes made to the period section', async () => {
            await configureActiveRouteMockAndCompileComponents();
            lectureUpdateComponent.lecture.set({ startDate: dayjs().add(2, 'day'), endDate: dayjs().add(3, 'day') } as Lecture);
            lectureUpdateComponent.lectureOnInit = { startDate: dayjs(), endDate: dayjs() } as Lecture;
            expect(lectureUpdateComponent.isChangeMadeToPeriodSection()).toBe(true);

            lectureUpdateComponent.lecture.set({
                startDate: lectureUpdateComponent.lectureOnInit.startDate,
                endDate: lectureUpdateComponent.lectureOnInit.endDate,
            } as Lecture);
            expect(lectureUpdateComponent.isChangeMadeToPeriodSection()).toBe(false);
        });

        it('should not consider resetting an undefined date as a change', async () => {
            await configureActiveRouteMockAndCompileComponents();
            lectureUpdateComponent.lecture.set({ startDate: dayjs().add(2, 'day'), endDate: dayjs().add(3, 'day') } as Lecture);
            lectureUpdateComponent.lectureOnInit = { startDate: undefined, endDate: undefined } as Lecture;
            expect(lectureUpdateComponent.isChangeMadeToPeriodSection()).toBe(true);

            lectureUpdateComponent.lecture.set({
                startDate: dayjs('undefined'),
                endDate: dayjs('undefined'),
            } as Lecture);
            expect(lectureUpdateComponent.isChangeMadeToPeriodSection()).toBe(false);
        });
    });

    describe('formSections', () => {
        it('should list the sections in edit mode', async () => {
            await configureActiveRouteMockAndCompileComponents();
            lectureUpdateComponent.isEditMode.set(true);
            lectureUpdateComponent.titleSection = signal({ isValid: () => true, invalidReasons: () => [] } as any);
            lectureUpdateComponent.scheduleStatus.set(VALID_SCHEDULE);
            lectureUpdateComponent.unitSection = signal({
                isUnitConfigurationValid: () => true,
            } as any);

            lectureUpdateComponent.updateFormSections();

            expect(lectureUpdateComponent.formSections()).toEqual([
                { title: 'artemisApp.exercise.form.sections.general', valid: true },
                { title: 'artemisApp.exercise.form.sections.schedule', valid: true, empty: false },
                { title: 'artemisApp.lecture.sections.units', valid: true },
            ]);
        });

        it('should list the sections in create mode', async () => {
            await configureActiveRouteMockAndCompileComponents();
            lectureUpdateComponent.isEditMode.set(false);
            lectureUpdateComponent.titleSection = signal({ isValid: () => false, invalidReasons: () => [] } as any);
            lectureUpdateComponent.scheduleStatus.set(VALID_SCHEDULE);

            lectureUpdateComponent.updateFormSections();

            expect(lectureUpdateComponent.formSections()).toEqual([
                { title: 'artemisApp.exercise.form.sections.general', valid: false },
                { title: 'artemisApp.exercise.form.sections.schedule', valid: true, empty: false },
            ]);
        });

        it('should handle invalid sections correctly', async () => {
            await configureActiveRouteMockAndCompileComponents();
            lectureUpdateComponent.isEditMode.set(true);
            lectureUpdateComponent.titleSection = signal({ isValid: () => false, invalidReasons: () => [] } as any);
            lectureUpdateComponent.scheduleStatus.set(INVALID_SCHEDULE);
            lectureUpdateComponent.unitSection = signal({
                isUnitConfigurationValid: () => false,
            } as any);

            lectureUpdateComponent.updateFormSections();

            expect(lectureUpdateComponent.formSections()).toEqual([
                { title: 'artemisApp.exercise.form.sections.general', valid: false },
                { title: 'artemisApp.exercise.form.sections.schedule', valid: false, empty: false },
                { title: 'artemisApp.lecture.sections.units', valid: false },
            ]);
        });
    });

    describe('leaving with unsaved changes', () => {
        async function requestDecision() {
            await configureActiveRouteMockAndCompileComponents({ course: { id: 1 }, lecture: { id: 6, title: 'Old title' } });
            lectureUpdateComponentFixture.detectChanges();
            lectureUpdateComponent.onLectureChange({ id: 6, title: 'New title' } as Lecture);
            const confirmationService = lectureUpdateComponentFixture.debugElement.injector.get(TumAetUiConfirmationService);

            const decisions: boolean[] = [];
            lectureUpdateComponent.confirmLeave().subscribe((decision) => decisions.push(decision));
            return { decisions, request: confirmationService.request(undefined) };
        }

        it('should close a dialog nobody waits for anymore', async () => {
            await configureActiveRouteMockAndCompileComponents({ course: { id: 1 }, lecture: { id: 6, title: 'Old title' } });
            lectureUpdateComponentFixture.detectChanges();
            lectureUpdateComponent.onLectureChange({ id: 6, title: 'New title' } as Lecture);
            const confirmationService = lectureUpdateComponentFixture.debugElement.injector.get(TumAetUiConfirmationService);

            const subscription = lectureUpdateComponent.confirmLeave().subscribe();
            expect(confirmationService.request(undefined)).toBeDefined();
            subscription.unsubscribe();

            expect(confirmationService.request(undefined)).toBeUndefined();
        });

        it('should name the changed sections and discard the changes on accept', async () => {
            const { decisions, request } = await requestDecision();

            expect(request?.message).toContain('artemisApp.lecture.dismissChangesModal.message');
            expect(request?.acceptLabel).toContain('entity.action.discardChanges');
            request?.accept();

            expect(decisions).toEqual([true]);
        });

        it('should keep editing on reject', async () => {
            const { decisions, request } = await requestDecision();

            request?.reject?.();

            expect(decisions).toEqual([false]);
        });

        it('should ask before content that could not be saved is left, and name the content', async () => {
            await configureActiveRouteMockAndCompileComponents({ course: { id: 1 }, lecture: { id: 6, title: 'Old title' } });
            const hasUnsavedContent = signal(false);
            lectureUpdateComponent.unitSection = unitSectionWith({ hasUnsavedContent });
            lectureUpdateComponentFixture.detectChanges();
            expect(lectureUpdateComponent.hasUnsavedChanges()).toBe(false);

            hasUnsavedContent.set(true);

            expect(lectureUpdateComponent.hasUnsavedChanges()).toBe(true);
            // Only the details count as changed, which Save saves; the content saves itself.
            expect(lectureUpdateComponent.changedSections()).toEqual([]);
            const instantSpy = vi.spyOn(TestBed.inject(TranslateService), 'instant');
            lectureUpdateComponent.confirmLeave().subscribe();
            expect(instantSpy).toHaveBeenCalledWith('artemisApp.lecture.dismissChangesModal.message', { sections: 'artemisApp.lecture.sections.units' });
            expect(instantSpy).not.toHaveBeenCalledWith('artemisApp.lecture.dismissChangesModal.stillSaving');
        });

        it('should say that content still being saved is saved anyway when changes are discarded', async () => {
            await configureValidLectureUpdateForm();
            lectureUpdateComponent.unitSection = unitSectionWith({ hasUnsavedContent: () => true, isSavingContent: () => true });
            const confirmationService = lectureUpdateComponentFixture.debugElement.injector.get(TumAetUiConfirmationService);

            lectureUpdateComponent.confirmLeave().subscribe();

            const request = confirmationService.request(undefined);
            expect(request?.header).toBe('artemisApp.lecture.dismissChangesModal.title');
            expect(request?.message).toContain('artemisApp.lecture.dismissChangesModal.stillSaving');
        });

        it('should not close a newer dialog when an older decision is no longer needed', async () => {
            await configureValidLectureUpdateForm();
            lectureUpdateComponent.isChangeMadeToTitleOrPeriodSection.set(true);
            const confirmationService = lectureUpdateComponentFixture.debugElement.injector.get(TumAetUiConfirmationService);
            const older = lectureUpdateComponent.confirmLeave().subscribe();
            const olderRequest = confirmationService.request(undefined);
            lectureUpdateComponent.confirmLeave().subscribe();
            const newerRequest = confirmationService.request(undefined);
            expect(newerRequest).not.toBe(olderRequest);

            // The router unsubscribes the guard of a navigation that a newer one superseded.
            older.unsubscribe();

            expect(confirmationService.request(undefined)).toBe(newerRequest);
        });
    });

    describe('leaving while content is still being saved', () => {
        async function setUp(state: { hasUnsavedContent?: () => boolean; isSavingContent?: () => boolean; flushBufferedEdits?: () => void }) {
            await configureValidLectureUpdateForm();
            lectureUpdateComponent.unitSection = unitSectionWith(state);
            return lectureUpdateComponentFixture.debugElement.injector.get(TumAetUiConfirmationService);
        }

        it('should send the edits the content still holds back before it decides', async () => {
            const isSavingContent = signal(false);
            const confirmationService = await setUp({ isSavingContent, flushBufferedEdits: () => isSavingContent.set(true) });

            lectureUpdateComponent.confirmLeave().subscribe();

            expect(confirmationService.request(undefined)?.header).toBe('artemisApp.lecture.leaveWhileSavingModal.title');
        });

        it('should keep the user on the page by default and leave only on purpose', async () => {
            const confirmationService = await setUp({ isSavingContent: () => true });
            const decisions: boolean[] = [];

            lectureUpdateComponent.confirmLeave().subscribe((decision) => decisions.push(decision));
            const request = confirmationService.request(undefined)!;
            // Escape and the close button reject, so they keep the user on the page, like the primary button.
            expect(request.rejectLabel).toBe('artemisApp.lecture.dismissChangesModal.keepEditing');
            expect(request.rejectSeverity).toBe('primary');
            expect(request.acceptLabel).toBe('artemisApp.lecture.leaveWhileSavingModal.leave');
            request.reject!();
            lectureUpdateComponent.confirmLeave().subscribe((decision) => decisions.push(decision));
            confirmationService.request(undefined)!.accept();

            expect(decisions).toEqual([false, true]);
        });

        it('should leave without asking once the content is saved', async () => {
            const confirmationService = await setUp({});
            const decisions: boolean[] = [];

            lectureUpdateComponent.confirmLeave().subscribe((decision) => decisions.push(decision));

            expect(decisions).toEqual([true]);
            expect(confirmationService.request(undefined)).toBeUndefined();
        });

        it('should go back once when Close is pressed again while the dialog is open', async () => {
            const confirmationService = await setUp({ isSavingContent: () => true });
            const leaveSpy = vi.spyOn(TestBed.inject(ArtemisNavigationUtilService), 'navigateBackWithOptional').mockImplementation(() => {});

            lectureUpdateComponent.previousState();
            lectureUpdateComponent.previousState();
            confirmationService.request(undefined)!.accept();

            expect(leaveSpy).toHaveBeenCalledOnce();
            expect(lectureUpdateComponent.shouldDisplayDismissWarning).toBe(false);
        });

        it('should close its dialog when the page is destroyed', async () => {
            const confirmationService = await setUp({ isSavingContent: () => true });

            lectureUpdateComponent.previousState();
            expect(confirmationService.request(undefined)).toBeDefined();
            lectureUpdateComponentFixture.destroy();

            expect(confirmationService.request(undefined)).toBeUndefined();
        });
    });

    describe('PDF upload confirmation', () => {
        const confirmation: PdfUploadConfirmation = { lectureCreated: true, fileNames: ['Introduction.pdf'], releaseDate: '2026-10-01T08:00:00.000Z' };

        it('should confirm the lecture created from a dropped PDF until it is dismissed', async () => {
            await configureActiveRouteMockAndCompileComponents(
                { course: { id: 1 }, lecture: { id: 6, title: 'Introduction' } },
                { [PDF_UPLOAD_CONFIRMATION_STATE_KEY]: confirmation },
            );
            lectureUpdateComponentFixture.detectChanges();

            expect(lectureUpdateComponent.pdfUploadConfirmationText()).toEqual(
                expect.objectContaining({
                    title: 'artemisApp.lecture.pdfUpload.createdTitle',
                    body: 'artemisApp.lecture.pdfUpload.createdSingle',
                    params: { title: 'Introduction', fileName: 'Introduction.pdf', count: 1 },
                    release: 'artemisApp.lecture.pdfUpload.releaseSingle',
                }),
            );
            expect(lectureUpdateComponentFixture.nativeElement.querySelector('[data-testid="pdf-upload-confirmation"]')).toBeTruthy();

            const location = TestBed.inject(Location);
            location.replaceState('/', '', { [PDF_UPLOAD_CONFIRMATION_STATE_KEY]: confirmation, navigationId: 2 });
            lectureUpdateComponent.dismissPdfUploadConfirmation();
            lectureUpdateComponentFixture.detectChanges();

            expect(lectureUpdateComponentFixture.nativeElement.querySelector('[data-testid="pdf-upload-confirmation"]')).toBeFalsy();
            // The dismiss button is gone, so the keyboard focus continues at the details.
            expect(document.activeElement?.id).toBe('artemisApp.exercise.form.sections.general');
            // Reloading the page must not confirm the upload a second time.
            expect(location.getState()).toEqual({ navigationId: 2 });
        });

        it('should word the confirmation for several files added to an existing lecture', async () => {
            const addedFiles: PdfUploadConfirmation = { lectureCreated: false, fileNames: ['a.pdf', 'b.pdf'] };
            await configureActiveRouteMockAndCompileComponents(
                { course: { id: 1 }, lecture: { id: 6, title: 'Introduction' } },
                { [PDF_UPLOAD_CONFIRMATION_STATE_KEY]: addedFiles },
            );
            lectureUpdateComponentFixture.detectChanges();

            expect(lectureUpdateComponent.pdfUploadConfirmationText()).toEqual(
                expect.objectContaining({ title: 'artemisApp.lecture.pdfUpload.addedTitle', body: 'artemisApp.lecture.pdfUpload.addedMultiple', release: undefined }),
            );
        });
    });
});
