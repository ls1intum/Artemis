import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { TumLiveUploadService } from './services/tum-live-upload.service';
import { TumLiveSaveRecoveryComponent } from './tum-live-upload/tum-live-save-recovery.component';
import { LectureService } from '../services/lecture.service';
import { Location } from '@angular/common';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Mock, MockInstance, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MockComponent, MockProvider } from 'ng-mocks';
import { AlertService } from 'app/foundation/service/alert.service';
import { ActivatedRoute, Router } from '@angular/router';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { Subject, of, throwError } from 'rxjs';
import dayjs from 'dayjs/esm';
import { HttpErrorResponse } from '@angular/common/http';
import { By } from '@angular/platform-browser';
import { Lecture } from 'app/lecture/shared/entities/lecture.model';
import { TextUnitApi } from 'app/openapi/api/text-unit-api';
import { OnlineUnitApi } from 'app/openapi/api/online-unit-api';
import type { TextUnit as GeneratedTextUnit } from 'app/openapi/model/text-unit';
import { AttachmentVideoUnitService } from 'app/lecture/manage/lecture-units/services/attachment-video-unit.service';
import { LectureUnitType } from 'app/lecture/shared/entities/lecture-unit/lectureUnit.model';
import { LectureUnitManagementComponent } from 'app/lecture/manage/lecture-units/management/lecture-unit-management.component';
import { TextUnitFormComponent, TextUnitFormData } from 'app/lecture/manage/lecture-units/text-unit-form/text-unit-form.component';
import { TextUnit } from 'app/lecture/shared/entities/lecture-unit/textUnit.model';
import { OnlineUnitFormComponent, OnlineUnitFormData } from 'app/lecture/manage/lecture-units/online-unit-form/online-unit-form.component';
import {
    AttachmentVideoUnitFormComponent,
    AttachmentVideoUnitFormData,
    ConfirmedContent,
} from 'app/lecture/manage/lecture-units/attachment-video-unit-form/attachment-video-unit-form.component';
import { OnlineUnit } from 'app/lecture/shared/entities/lecture-unit/onlineUnit.model';
import { Attachment, AttachmentType } from 'app/lecture/shared/entities/attachment.model';
import { AttachmentUpdateIntent, AttachmentVideoUnit } from 'app/lecture/shared/entities/lecture-unit/attachmentVideoUnit.model';
import { CreateExerciseUnitComponent } from 'app/lecture/manage/lecture-units/create-exercise-unit/create-exercise-unit.component';
import { AUTOSAVE_DELAY_MS, LectureUpdateUnitsComponent } from 'app/lecture/manage/lecture-units/lecture-units.component';
import { UnitFormChange } from 'app/lecture/manage/lecture-units/unit-form-change.model';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { CompetencyLectureUnitLink } from 'app/atlas/shared/entities/competency.model';
import { InteractiveSlidesUploadComponent } from 'app/lecture/manage/lecture-units/interactive-slides-upload/interactive-slides-upload.component';
import { UnitCreationCardComponent } from 'app/lecture/manage/lecture-units/unit-creation-card/unit-creation-card.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { PdfDropZoneComponent } from 'app/lecture/manage/pdf-drop-zone/pdf-drop-zone.component';
import { Component, DebugElement, ElementRef, NO_ERRORS_SCHEMA, Signal, TemplateRef, ViewContainerRef, computed, getDebugNode, input, output, signal } from '@angular/core';
import { ngMocks } from 'ng-mocks';

// Tell ng-mocks to skip auto-mocking PdfDropZoneComponent
ngMocks.globalKeep(PdfDropZoneComponent);

@Component({ selector: 'jhi-pdf-drop-zone', standalone: true, template: '' })
class PdfDropZoneStubComponent {
    disabled = input<boolean>(false);
    filesDropped = output<File[]>();
}

@Component({ selector: 'jhi-interactive-slides-upload', standalone: true, template: '' })
class InteractiveSlidesUploadStubComponent {
    lectureId = input.required<number>();
    unitId = input.required<number>();
}

@Component({ selector: 'jhi-text-unit-form', standalone: true, template: '' })
class TextUnitFormStubComponent {
    formData = input<TextUnitFormData>();
    isEditMode = input<boolean>(false);
    formSubmitted = output<TextUnitFormData>();
    autosave = input<boolean>(false);
    formChanged = output<UnitFormChange<TextUnitFormData>>();
    isFormValid = () => true;
}

@Component({ selector: 'jhi-online-unit-form', standalone: true, template: '' })
class OnlineUnitFormStubComponent {
    formData = input<OnlineUnitFormData>();
    courseId = input<number>();
    isEditMode = input<boolean>(false);
    formSubmitted = output<OnlineUnitFormData>();
    autosave = input<boolean>(false);
    formChanged = output<UnitFormChange<OnlineUnitFormData>>();
    isFormValid = () => true;
}

@Component({ selector: 'jhi-attachment-video-unit-form', standalone: true, template: '' })
class AttachmentVideoUnitFormStubComponent {
    formData = input<AttachmentVideoUnitFormData>();
    isEditMode = input<boolean>(false);
    hasCancelButton = input<boolean>(false);
    formSubmitted = output<AttachmentVideoUnitFormData>();
    autosave = input<boolean>(false);
    recordingAvailable = input(false);
    recordingSaveLocked = input(false);
    recordingSaving = input(false);
    recordingTransferActive = input(false);
    recordingPending = input(false);
    savingConfirmed = input<ConfirmedContent>();
    formChanged = output<UnitFormChange<AttachmentVideoUnitFormData>>();
    fileUploadRequested = output<AttachmentVideoUnitFormData>();
    videoSourceSaveRequested = output<AttachmentVideoUnitFormData>();
    isFormValid = () => true;
}

describe('LectureUpdateUnitsComponent', () => {
    let wizardUnitComponentFixture: ComponentFixture<LectureUpdateUnitsComponent>;
    let wizardUnitComponent: LectureUpdateUnitsComponent;
    let attachmentVideoUnitService: AttachmentVideoUnitService;
    let unitManagementComponentMock: Pick<LectureUnitManagementComponent, 'loadData' | 'replaceLectureUnit' | 'focusEditButton' | 'lecture'>;

    const mockUnitManagementComponent = () => {
        unitManagementComponentMock = {
            loadData: vi.fn(),
            replaceLectureUnit: vi.fn(),
            focusEditButton: vi.fn(),
            lecture: signal<Lecture | undefined>(undefined),
        };

        wizardUnitComponent.unitManagementComponent = signal(unitManagementComponentMock as LectureUnitManagementComponent).asReadonly() as Signal<
            LectureUnitManagementComponent | undefined
        >;
    };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [
                LectureUpdateUnitsComponent,
                MockComponent(UnitCreationCardComponent),
                MockComponent(CreateExerciseUnitComponent),
                MockComponent(LectureUnitManagementComponent),
                PdfDropZoneStubComponent,
            ],
            schemas: [NO_ERRORS_SCHEMA],
            providers: [
                TumAetUiConfirmationService,
                { provide: AccountService, useClass: MockAccountService },
                MockProvider(TumLiveUploadService, { getState: () => of({ connected: false }), isAvailable: () => of(false) }),
                MockProvider(AlertService),
                MockProvider(TextUnitApi),
                MockProvider(OnlineUnitApi),
                MockProvider(AttachmentVideoUnitService),
                MockProvider(LectureService),
                MockProvider(LectureUnitManagementComponent),
                { provide: Router, useClass: MockRouter },
                {
                    provide: ActivatedRoute,
                    useValue: {
                        paramMap: of(new Map()),
                        snapshot: { paramMap: { get: () => null }, queryParams: {} },
                        parent: {
                            snapshot: { paramMap: { get: () => null } },
                            parent: {
                                paramMap: of(new Map([['lectureId', '1']])),
                                snapshot: { paramMap: { get: (key: string) => (key === 'lectureId' ? '1' : null) } },
                                parent: {
                                    paramMap: of(new Map([['courseId', '1']])),
                                    snapshot: { paramMap: { get: (key: string) => (key === 'courseId' ? '1' : null) } },
                                },
                            },
                        },
                    },
                },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        })
            .overrideComponent(LectureUpdateUnitsComponent, {
                remove: {
                    imports: [
                        LectureUnitManagementComponent,
                        PdfDropZoneComponent,
                        TextUnitFormComponent,
                        OnlineUnitFormComponent,
                        AttachmentVideoUnitFormComponent,
                        InteractiveSlidesUploadComponent,
                    ],
                },
                add: {
                    imports: [
                        MockComponent(LectureUnitManagementComponent),
                        PdfDropZoneStubComponent,
                        TextUnitFormStubComponent,
                        OnlineUnitFormStubComponent,
                        AttachmentVideoUnitFormStubComponent,
                        InteractiveSlidesUploadStubComponent,
                    ],
                },
            })
            .compileComponents();

        wizardUnitComponentFixture = TestBed.createComponent(LectureUpdateUnitsComponent);
        wizardUnitComponent = wizardUnitComponentFixture.componentInstance;

        const lecture = new Lecture();
        lecture.id = 1;
        wizardUnitComponentFixture.componentRef.setInput('lecture', lecture);

        attachmentVideoUnitService = TestBed.inject(AttachmentVideoUnitService);
        wizardUnitComponent.editFormContainer = computed(() => ({ nativeElement: { scrollIntoView: vi.fn(), querySelector: vi.fn() } }) as unknown as ElementRef) as Signal<
            ElementRef | undefined
        >;
        mockUnitManagementComponent();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        wizardUnitComponentFixture.detectChanges();
        expect(wizardUnitComponent).not.toBeNull();
    });

    it('should open online form when clicked', async () => {
        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();
        const unitCreationCard: UnitCreationCardComponent = wizardUnitComponentFixture.debugElement.query(By.directive(UnitCreationCardComponent)).componentInstance;

        unitCreationCard.onUnitCreationCardClicked.emit(LectureUnitType.ONLINE);
        await wizardUnitComponentFixture.whenStable();

        expect(wizardUnitComponent.isOnlineUnitFormOpen()).toBe(true);
    });

    it('should open attachment form when clicked', async () => {
        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();
        const unitCreationCard: UnitCreationCardComponent = wizardUnitComponentFixture.debugElement.query(By.directive(UnitCreationCardComponent)).componentInstance;

        unitCreationCard.onUnitCreationCardClicked.emit(LectureUnitType.ATTACHMENT_VIDEO);
        await wizardUnitComponentFixture.whenStable();

        expect(wizardUnitComponent.isAttachmentVideoUnitFormOpen()).toBe(true);
    });

    it('should open text form when clicked', async () => {
        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();
        const unitCreationCard: UnitCreationCardComponent = wizardUnitComponentFixture.debugElement.query(By.directive(UnitCreationCardComponent)).componentInstance;

        unitCreationCard.onUnitCreationCardClicked.emit(LectureUnitType.TEXT);
        await wizardUnitComponentFixture.whenStable();

        expect(wizardUnitComponent.isTextUnitFormOpen()).toBe(true);
    });

    it('should open exercise form when clicked', async () => {
        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();
        const unitCreationCard: UnitCreationCardComponent = wizardUnitComponentFixture.debugElement.query(By.directive(UnitCreationCardComponent)).componentInstance;

        unitCreationCard.onUnitCreationCardClicked.emit(LectureUnitType.EXERCISE);
        await wizardUnitComponentFixture.whenStable();

        expect(wizardUnitComponent.isExerciseUnitFormOpen()).toBe(true);
    });

    it('should close all forms when clicked', async () => {
        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        wizardUnitComponent.onCloseLectureUnitForms();
        await wizardUnitComponentFixture.whenStable();

        expect(wizardUnitComponent.isOnlineUnitFormOpen()).toBe(false);
        expect(wizardUnitComponent.isTextUnitFormOpen()).toBe(false);
        expect(wizardUnitComponent.isExerciseUnitFormOpen()).toBe(false);
        expect(wizardUnitComponent.isAttachmentVideoUnitFormOpen()).toBe(false);
    });

    it('should send POST request upon text form submission and update units', async () => {
        const textUnitApi = TestBed.inject(TextUnitApi);

        const formData: TextUnitFormData = {
            name: 'Test',
            releaseDate: dayjs().year(2010).month(3).date(5),
            content: 'Lorem Ipsum',
            competencyLinks: [new CompetencyLectureUnitLink({ id: 1, masteryThreshold: 0, optional: false, taxonomy: undefined, title: 'Test' }, undefined, 1)],
        };

        const createStub = vi.spyOn(textUnitApi, 'createTextUnit').mockReturnValue(of({ id: 1, name: formData.name, content: formData.content, type: 'text' }));

        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        const updateSpy = vi.spyOn(unitManagementComponentMock, 'loadData');

        wizardUnitComponent.isTextUnitFormOpen.set(true);
        wizardUnitComponent.createTextUnit(formData);
        await wizardUnitComponentFixture.whenStable();

        const [lectureIdCallArgument, textUnitCallArgument] = createStub.mock.calls[0];

        expect(textUnitCallArgument.name).toEqual(formData.name);
        expect(textUnitCallArgument.content).toEqual(formData.content);
        expect(textUnitCallArgument.releaseDate).toEqual(formData.releaseDate!.toISOString());
        expect(textUnitCallArgument.competencyLinks).toEqual([{ competency: { id: 1, title: 'Test' }, weight: 1 }]);
        expect(lectureIdCallArgument).toBe(1);

        expect(createStub).toHaveBeenCalledTimes(1);
        expect(updateSpy).toHaveBeenCalledTimes(1);

        updateSpy.mockRestore();
    });

    it('should not send POST request upon empty text form submission', async () => {
        const textUnitApi = TestBed.inject(TextUnitApi);

        const formData: TextUnitFormData = {};

        const createStub = vi.spyOn(textUnitApi, 'createTextUnit');

        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        wizardUnitComponent.isTextUnitFormOpen.set(true);
        wizardUnitComponent.createTextUnit(formData);
        await wizardUnitComponentFixture.whenStable();

        expect(createStub).not.toHaveBeenCalled();
    });

    it('should show alert upon unsuccessful text form submission', async () => {
        const textUnitApi = TestBed.inject(TextUnitApi);
        const alertService = TestBed.inject(AlertService);

        const formData: TextUnitFormData = {
            name: 'Test',
            releaseDate: dayjs().year(2010).month(3).date(5),
            content: 'Lorem Ipsum',
        };

        const createStub = vi.spyOn(textUnitApi, 'createTextUnit').mockReturnValue(throwError(() => ({ status: 404 })));
        const alertStub = vi.spyOn(alertService, 'error');

        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        wizardUnitComponent.isTextUnitFormOpen.set(true);
        wizardUnitComponent.createTextUnit(formData);
        await wizardUnitComponentFixture.whenStable();

        expect(createStub).toHaveBeenCalledTimes(1);
        expect(alertStub).toHaveBeenCalledTimes(1);
    });

    it('should show alert upon unsuccessful online form submission', async () => {
        const onlineUnitApi = TestBed.inject(OnlineUnitApi);
        const alertService = TestBed.inject(AlertService);

        const formData: OnlineUnitFormData = {
            name: 'Test',
            releaseDate: dayjs().year(2010).month(3).date(5),
            description: 'Lorem Ipsum',
            source: 'https://www.example.com',
        };

        const createStub = vi.spyOn(onlineUnitApi, 'createOnlineUnit').mockReturnValue(throwError(() => ({ status: 404 })));
        const alertStub = vi.spyOn(alertService, 'error');

        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        wizardUnitComponent.isOnlineUnitFormOpen.set(true);
        wizardUnitComponent.createOnlineUnit(formData);
        await wizardUnitComponentFixture.whenStable();

        expect(createStub).toHaveBeenCalledTimes(1);
        expect(alertStub).toHaveBeenCalledTimes(1);
    });

    it('should send POST request upon online form submission and update units', async () => {
        const onlineUnitApi = TestBed.inject(OnlineUnitApi);

        const formDate: OnlineUnitFormData = {
            name: 'Test',
            releaseDate: dayjs().year(2010).month(3).date(5),
            description: 'Lorem Ipsum',
            source: 'https://www.example.com',
            competencyLinks: [new CompetencyLectureUnitLink({ id: 1, masteryThreshold: 0, optional: false, taxonomy: undefined, title: 'Test' }, undefined, 1)],
        };

        const createStub = vi.spyOn(onlineUnitApi, 'createOnlineUnit').mockReturnValue(of({ type: 'online' }));

        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        const updateSpy = vi.spyOn(unitManagementComponentMock, 'loadData');

        wizardUnitComponent.isOnlineUnitFormOpen.set(true);
        wizardUnitComponent.createOnlineUnit(formDate);
        await wizardUnitComponentFixture.whenStable();

        const [lectureIdCallArgument, onlineUnitCallArgument] = createStub.mock.calls[0];

        expect(onlineUnitCallArgument.name).toEqual(formDate.name);
        expect(onlineUnitCallArgument.description).toEqual(formDate.description);
        expect(onlineUnitCallArgument.releaseDate).toEqual(formDate.releaseDate!.toISOString());
        expect(onlineUnitCallArgument.source).toEqual(formDate.source);
        expect(onlineUnitCallArgument.competencyLinks).toEqual([{ competency: { id: 1, title: 'Test' }, weight: 1 }]);
        expect(lectureIdCallArgument).toBe(1);

        expect(createStub).toHaveBeenCalledTimes(1);
        expect(updateSpy).toHaveBeenCalledTimes(1);

        updateSpy.mockRestore();
    });

    it('should not send POST request upon empty online form submission', async () => {
        const onlineUnitApi = TestBed.inject(OnlineUnitApi);

        const formData: OnlineUnitFormData = {};

        const createStub = vi.spyOn(onlineUnitApi, 'createOnlineUnit');

        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        wizardUnitComponent.isOnlineUnitFormOpen.set(true);
        wizardUnitComponent.createOnlineUnit(formData);
        await wizardUnitComponentFixture.whenStable();

        expect(createStub).not.toHaveBeenCalled();
    });

    it('should send POST request upon attachment form submission and update units', async () => {
        const attachmentVideoUnitService = TestBed.inject(AttachmentVideoUnitService);

        const fakeFile = new File(['content'], 'Test-File.pdf', { type: 'application/pdf' });

        const attachmentVideoUnitFormData: AttachmentVideoUnitFormData = {
            formProperties: {
                name: 'test',
                description: 'lorem ipsum',
                releaseDate: dayjs().year(2010).month(3).date(5),
                version: 2,
                updateNotificationText: 'lorem ipsum',
                competencyLinks: [new CompetencyLectureUnitLink({ id: 1, masteryThreshold: 0, optional: false, taxonomy: undefined, title: 'Test' }, undefined, 1)],
            },
            fileProperties: {
                file: fakeFile,
                fileName: 'lorem ipsum',
            },
        };

        const examplePath = '/path/to/file';

        const attachment = new Attachment();
        attachment.version = 1;
        attachment.attachmentType = AttachmentType.FILE;
        attachment.releaseDate = attachmentVideoUnitFormData.formProperties.releaseDate;
        attachment.name = attachmentVideoUnitFormData.formProperties.name;
        attachment.link = examplePath;

        const attachmentVideoUnit = new AttachmentVideoUnit();
        attachmentVideoUnit.description = attachmentVideoUnitFormData.formProperties.description;
        attachmentVideoUnit.attachment = attachment;

        const createAttachmentVideoUnitStub = vi.spyOn(attachmentVideoUnitService, 'create').mockReturnValue(of(attachmentVideoUnit));

        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        const updateSpy = vi.spyOn(unitManagementComponentMock, 'loadData');

        wizardUnitComponent.isAttachmentVideoUnitFormOpen.set(true);
        wizardUnitComponent.createAttachmentVideoUnit(attachmentVideoUnitFormData);
        await wizardUnitComponentFixture.whenStable();

        const lectureIdCallArgument: number = createAttachmentVideoUnitStub.mock.calls[0][0];

        expect(lectureIdCallArgument).toBe(1);
        const [, sentUnit, sentAttachment, sentFile] = createAttachmentVideoUnitStub.mock.calls[0];
        expect(sentUnit.description).toBe('lorem ipsum');
        expect(sentAttachment!.name).toBe('test');
        expect(sentFile!.name).toBe('lorem ipsum');
        expect(updateSpy).toHaveBeenCalledTimes(1);

        updateSpy.mockRestore();
    });

    it('should show alert upon unsuccessful attachment form submission', async () => {
        const attachmentVideoUnitService = TestBed.inject(AttachmentVideoUnitService);
        const alertService = TestBed.inject(AlertService);

        const fakeFile = new File(['content'], 'Test-File.pdf', { type: 'application/pdf' });

        const attachmentVideoUnitFormData: AttachmentVideoUnitFormData = {
            formProperties: {
                name: 'test',
                description: 'lorem ipsum',
                releaseDate: dayjs().year(2010).month(3).date(5),
                version: 2,
                updateNotificationText: 'lorem ipsum',
            },
            fileProperties: {
                file: fakeFile,
                fileName: 'lorem ipsum',
            },
        };

        const examplePath = '/path/to/file';

        const attachment = new Attachment();
        attachment.version = 1;
        attachment.attachmentType = AttachmentType.FILE;
        attachment.releaseDate = attachmentVideoUnitFormData.formProperties.releaseDate;
        attachment.name = attachmentVideoUnitFormData.formProperties.name;
        attachment.link = examplePath;

        const attachmentVideoUnit = new AttachmentVideoUnit();
        attachmentVideoUnit.description = attachmentVideoUnitFormData.formProperties.description;
        attachmentVideoUnit.attachment = attachment;

        const createAttachmentVideoUnitStub = vi.spyOn(attachmentVideoUnitService, 'create').mockReturnValue(throwError(() => ({ status: 404 })));
        const alertStub = vi.spyOn(alertService, 'error');

        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        wizardUnitComponent.isAttachmentVideoUnitFormOpen.set(true);
        wizardUnitComponent.createAttachmentVideoUnit(attachmentVideoUnitFormData);
        await wizardUnitComponentFixture.whenStable();

        expect(createAttachmentVideoUnitStub).toHaveBeenCalledTimes(1);
        expect(alertStub).toHaveBeenCalledTimes(1);
    });

    it('should show alert upon unsuccessful attachment form submission with error information', async () => {
        const attachmentVideoUnitService = TestBed.inject(AttachmentVideoUnitService);
        const alertService = TestBed.inject(AlertService);

        const fakeFile = new File(['content'], 'Test-File.pdf', { type: 'application/pdf' });

        const attachmentVideoUnitFormData: AttachmentVideoUnitFormData = {
            formProperties: {
                name: 'test',
                description: 'lorem ipsum',
                releaseDate: dayjs().year(2010).month(3).date(5),
                version: 2,
                updateNotificationText: 'lorem ipsum',
            },
            fileProperties: {
                file: fakeFile,
                fileName: 'lorem ipsum',
            },
        };

        const examplePath = '/path/to/file';

        const attachment = new Attachment();
        attachment.version = 1;
        attachment.attachmentType = AttachmentType.FILE;
        attachment.releaseDate = attachmentVideoUnitFormData.formProperties.releaseDate;
        attachment.name = attachmentVideoUnitFormData.formProperties.name;
        attachment.link = examplePath;

        const attachmentVideoUnit = new AttachmentVideoUnit();
        attachmentVideoUnit.description = attachmentVideoUnitFormData.formProperties.description;
        attachmentVideoUnit.attachment = attachment;

        const createAttachmentVideoUnitStub = vi
            .spyOn(attachmentVideoUnitService, 'create')
            .mockReturnValue(throwError(() => ({ status: 404, error: { params: 'file', title: 'Test Title' } })));
        const alertStub = vi.spyOn(alertService, 'error');

        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        wizardUnitComponent.isAttachmentVideoUnitFormOpen.set(true);
        wizardUnitComponent.createAttachmentVideoUnit(attachmentVideoUnitFormData);
        await wizardUnitComponentFixture.whenStable();

        expect(createAttachmentVideoUnitStub).toHaveBeenCalledTimes(1);
        expect(alertStub).toHaveBeenCalledTimes(1);
    });

    it('should not send POST request upon empty attachment form submission', async () => {
        const attachmentVideoUnitService = TestBed.inject(AttachmentVideoUnitService);

        const formData: AttachmentVideoUnitFormData = {
            formProperties: {},
            fileProperties: {},
        };

        const createStub = vi.spyOn(attachmentVideoUnitService, 'create');

        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        wizardUnitComponent.isAttachmentVideoUnitFormOpen.set(true);
        wizardUnitComponent.createAttachmentVideoUnit(formData);
        await wizardUnitComponentFixture.whenStable();

        expect(createStub).not.toHaveBeenCalled();
    });

    it('should create an attachment video unit with only a name, so its video can be uploaded to TUM.Live afterwards', async () => {
        const attachmentVideoUnitService = TestBed.inject(AttachmentVideoUnitService);
        const createStub = vi.spyOn(attachmentVideoUnitService, 'create').mockReturnValue(of(new AttachmentVideoUnit()));

        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        wizardUnitComponent.isAttachmentVideoUnitFormOpen.set(true);
        wizardUnitComponent.createAttachmentVideoUnit({ formProperties: { name: 'Recording' }, fileProperties: {} });
        await wizardUnitComponentFixture.whenStable();

        expect(createStub).toHaveBeenCalledTimes(1);
        const [, sentUnit, sentAttachment, sentFile] = createStub.mock.calls[0];
        expect(sentUnit).toMatchObject({ name: 'Recording' });
        expect(sentAttachment).toBeUndefined();
        expect(sentFile).toBeUndefined();
    });

    it('hands the MP4 to the newly created inline editor and leaves focus to the uploader', () => {
        vi.useFakeTimers();
        try {
            wizardUnitComponentFixture.componentRef.setInput('lecture', { id: 1, course: { id: 7 } });
            wizardUnitComponentFixture.detectChanges();
            wizardUnitComponent.onCreateLectureUnit(LectureUnitType.ATTACHMENT_VIDEO);
            const release = new Subject<AttachmentVideoUnit>();
            const create = vi.spyOn(attachmentVideoUnitService, 'create').mockReturnValue(release);
            const editor = document.createElement('div');
            const input = editor.appendChild(document.createElement('input'));
            const focus = vi.spyOn(input, 'focus');
            wizardUnitComponent.editFormContainer = computed(() => new ElementRef(editor));
            const recording = new File(['mp4'], 'recording.mp4', { type: 'video/mp4' });
            const slides = new File(['%PDF'], 'slides.pdf', { type: 'application/pdf' });
            const data = { formProperties: { name: 'Recording' }, fileProperties: { file: slides, fileName: slides.name }, recording };

            wizardUnitComponent.createAttachmentVideoUnit(data);
            wizardUnitComponent.createAttachmentVideoUnit(data);
            expect(create).toHaveBeenCalledOnce();
            expect(create).toHaveBeenCalledWith(1, expect.objectContaining({ name: 'Recording' }), expect.any(Attachment), slides);
            expect(wizardUnitComponent['initialRecording']()).toBeUndefined();

            release.next({ id: 42, type: LectureUnitType.ATTACHMENT_VIDEO });
            release.complete();
            vi.advanceTimersByTime(100);
            expect(wizardUnitComponent['editingUnitId']()).toBe(42);
            expect(wizardUnitComponent['initialRecording']()).toBe(recording);
            expect(focus).not.toHaveBeenCalled();
        } finally {
            vi.useRealTimers();
        }
    });

    it('leaves a normal inline PDF create running after the editor is destroyed', () => {
        const request = new Subject<AttachmentVideoUnit>();
        vi.spyOn(attachmentVideoUnitService, 'create').mockReturnValue(request);
        wizardUnitComponentFixture.detectChanges();
        const file = new File(['%PDF'], 'slides.pdf', { type: 'application/pdf' });
        wizardUnitComponent.createAttachmentVideoUnit({ formProperties: { name: 'Slides' }, fileProperties: { file, fileName: file.name } });

        wizardUnitComponentFixture.destroy();
        expect(request.observed).toBe(true);
        request.next(new AttachmentVideoUnit());
        request.complete();

        expect(wizardUnitComponent.isSavingContent()).toBe(false);
    });

    it('keeps the open attachment draft when the creation card is clicked again', () => {
        wizardUnitComponent.onCreateLectureUnit(LectureUnitType.ATTACHMENT_VIDEO);
        const close = vi.spyOn(wizardUnitComponent, 'onCloseLectureUnitForms');

        wizardUnitComponent.onCreateLectureUnit(LectureUnitType.ATTACHMENT_VIDEO);

        expect(close).not.toHaveBeenCalled();
        expect(wizardUnitComponent.isAttachmentVideoUnitFormOpen()).toBe(true);
    });

    it('keeps an unknown inline save locked when the creation form is closed and reopened', () => {
        wizardUnitComponentFixture.componentRef.setInput('lecture', { id: 1, course: { id: 7 } });
        wizardUnitComponentFixture.detectChanges();
        wizardUnitComponent.onCreateLectureUnit(LectureUnitType.ATTACHMENT_VIDEO);
        const create = vi.spyOn(attachmentVideoUnitService, 'create').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
        const recording = new File(['mp4'], 'recording.mp4', { type: 'video/mp4' });
        const data = { formProperties: { name: 'Recording' }, fileProperties: {}, recording };

        wizardUnitComponent.createAttachmentVideoUnit(data);
        wizardUnitComponent.onCloseLectureUnitForms();
        wizardUnitComponent.onCreateLectureUnit(LectureUnitType.ATTACHMENT_VIDEO);
        wizardUnitComponent.createAttachmentVideoUnit(data);

        expect(create).toHaveBeenCalledOnce();
        expect(wizardUnitComponent['recordingRecovery']()).toEqual({ courseId: 7, lectureId: 1 });
        expect(wizardUnitComponent.isEditingLectureUnit()).toBe(false);
        expect(wizardUnitComponent['initialRecording']()).toBeUndefined();
    });

    it.each([false, true])('recovers an inline recording unit after reload (response failed: %s)', (responseFailed) => {
        const lecture = { id: 1, course: { id: 7 } };
        const location = TestBed.inject(Location);
        const response = new Subject<AttachmentVideoUnit>();
        const create = vi.spyOn(attachmentVideoUnitService, 'create').mockImplementation(() => {
            expect(location.getState()).toMatchObject({ tumLiveRecordingSavePending: { courseId: 7, lectureId: 1 } });
            return response;
        });
        const savedUnit = new AttachmentVideoUnit();
        savedUnit.id = 42;
        const read = vi.spyOn(TestBed.inject(LectureService), 'findWithDetails').mockReturnValue(of({ id: 1, lectureUnits: [savedUnit] }));
        wizardUnitComponentFixture.componentRef.setInput('lecture', lecture);
        wizardUnitComponentFixture.detectChanges();
        wizardUnitComponent.onCreateLectureUnit(LectureUnitType.ATTACHMENT_VIDEO);
        const recording = new File(['mp4'], 'recording.mp4', { type: 'video/mp4' });
        const data = { formProperties: { name: 'Recording' }, fileProperties: {}, recording };
        wizardUnitComponent.createAttachmentVideoUnit(data);
        if (responseFailed) {
            response.error(new HttpErrorResponse({ status: 0 }));
        }
        wizardUnitComponentFixture.destroy();
        wizardUnitComponentFixture = TestBed.createComponent(LectureUpdateUnitsComponent);
        wizardUnitComponent = wizardUnitComponentFixture.componentInstance;
        wizardUnitComponentFixture.componentRef.setInput('lecture', lecture);
        wizardUnitComponentFixture.detectChanges();

        const recovery = wizardUnitComponentFixture.debugElement.query(By.directive(TumLiveSaveRecoveryComponent));
        const form = wizardUnitComponentFixture.debugElement.query(By.directive(AttachmentVideoUnitFormStubComponent)).componentInstance;
        expect(form.recordingSaveLocked()).toBe(true);
        recovery.query(By.css('button')).nativeElement.click();
        wizardUnitComponentFixture.detectChanges();
        wizardUnitComponent.createAttachmentVideoUnit(data);

        expect(read).toHaveBeenCalledExactlyOnceWith(1);
        expect((recovery.componentInstance as TumLiveSaveRecoveryComponent).entries()?.[0].navigation.target).toEqual({ courseId: 7, lectureId: 1, unitId: 42 });
        expect(create).toHaveBeenCalledOnce();
        expect(wizardUnitComponent.isEditingLectureUnit()).toBe(false);
        expect(wizardUnitComponent['initialRecording']()).toBeUndefined();
    });

    it('clears the pending marker when the inline recording unit create is definitively rejected', () => {
        wizardUnitComponentFixture.componentRef.setInput('lecture', { id: 1, course: { id: 7 } });
        wizardUnitComponentFixture.detectChanges();
        wizardUnitComponent.onCreateLectureUnit(LectureUnitType.ATTACHMENT_VIDEO);
        const create = vi
            .spyOn(attachmentVideoUnitService, 'create')
            .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 403 })))
            .mockReturnValueOnce(of({ id: 42, type: LectureUnitType.ATTACHMENT_VIDEO }));
        const recording = new File(['mp4'], 'recording.mp4', { type: 'video/mp4' });
        const data = { formProperties: { name: 'Recording' }, fileProperties: {}, recording };

        wizardUnitComponent.createAttachmentVideoUnit(data);

        expect(TestBed.inject(Location).getState()).not.toHaveProperty('tumLiveRecordingSavePending');
        expect(wizardUnitComponent['recordingRecovery']()).toBeUndefined();

        wizardUnitComponent.createAttachmentVideoUnit(data);

        expect(create).toHaveBeenCalledTimes(2);
    });

    it('should close the exercise form once its items are created and reload the list when their requests completed', async () => {
        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();
        const updateSpy = vi.spyOn(unitManagementComponentMock, 'loadData');
        wizardUnitComponent.onCreateLectureUnit(LectureUnitType.EXERCISE);
        wizardUnitComponentFixture.detectChanges();
        const exerciseForm: CreateExerciseUnitComponent = wizardUnitComponentFixture.debugElement.query(By.directive(CreateExerciseUnitComponent)).componentInstance;
        const request = new Subject<void>();
        exerciseForm.trackRequest()(request).subscribe();

        // The form reports the items before its requests are counted as done, as its finalize runs first.
        wizardUnitComponent.onExerciseUnitCreated();
        request.complete();

        expect(wizardUnitComponent.isExerciseUnitFormOpen()).toBe(false);
        expect(updateSpy).toHaveBeenCalledOnce();
        updateSpy.mockRestore();
    });

    it('should be in edit mode when clicked', async () => {
        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        wizardUnitComponent.startEditLectureUnit(new TextUnit());
        await wizardUnitComponentFixture.whenStable();

        expect(wizardUnitComponent.isEditingLectureUnit()).toBe(true);
    });

    it('should open edit online form when clicked', async () => {
        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        wizardUnitComponent.startEditLectureUnit(new OnlineUnit());
        await wizardUnitComponentFixture.whenStable();

        expect(wizardUnitComponent.isOnlineUnitFormOpen()).toBe(true);
    });

    it('should open edit attachment form when clicked', async () => {
        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        const attachment = new Attachment();
        attachment.version = 1;
        attachment.attachmentType = AttachmentType.FILE;
        attachment.releaseDate = dayjs().year(2010).month(3).date(5);
        attachment.name = 'test';
        attachment.link = '/path/to/file';

        const attachmentVideoUnit = new AttachmentVideoUnit();
        attachmentVideoUnit.attachment = attachment;

        wizardUnitComponent.startEditLectureUnit(attachmentVideoUnit);
        await wizardUnitComponentFixture.whenStable();

        expect(wizardUnitComponent.isAttachmentVideoUnitFormOpen()).toBe(true);
    });

    it('lets the inline editor manage the interactive slides of the unit it edits', async () => {
        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();
        const unit = new AttachmentVideoUnit();
        unit.id = 42;
        unit.name = 'Slides';

        wizardUnitComponent.startEditLectureUnit(unit);
        await wizardUnitComponentFixture.whenStable();
        // The editor is rendered by the list of units in place of the unit, which is a mock here
        const management = ngMocks.find(wizardUnitComponentFixture.debugElement, LectureUnitManagementComponent);
        const template = ngMocks.input(management, 'editorTemplate') as TemplateRef<unknown>;
        const editor = wizardUnitComponentFixture.debugElement.injector.get(ViewContainerRef).createEmbeddedView(template);
        editor.detectChanges();

        const editorElement = getDebugNode(editor.rootNodes[0]) as DebugElement;
        const manager = editorElement.query(By.directive(InteractiveSlidesUploadStubComponent)).componentInstance as InteractiveSlidesUploadStubComponent;
        expect(manager.lectureId()).toBe(1);
        expect(manager.unitId()).toBe(42);
    });

    it('does not offer the interactive slides while an attachment unit is created', async () => {
        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        wizardUnitComponent.onCreateLectureUnit(LectureUnitType.ATTACHMENT_VIDEO);
        await wizardUnitComponentFixture.whenStable();
        wizardUnitComponentFixture.detectChanges();

        expect(wizardUnitComponentFixture.debugElement.query(By.directive(InteractiveSlidesUploadStubComponent))).toBeNull();
    });

    it('should open edit text form when clicked', async () => {
        wizardUnitComponentFixture.detectChanges();
        await wizardUnitComponentFixture.whenStable();

        wizardUnitComponent.startEditLectureUnit(new TextUnit());
        await wizardUnitComponentFixture.whenStable();

        expect(wizardUnitComponent.isTextUnitFormOpen()).toBe(true);
    });

    it('should open the form of a new item that the link asks for, once the list is loaded', () => {
        TestBed.inject(ActivatedRoute).snapshot.queryParams = { createUnit: LectureUnitType.EXERCISE };
        wizardUnitComponentFixture.detectChanges();

        wizardUnitComponent.onLectureUnitsChange([]);
        expect(wizardUnitComponent.isExerciseUnitFormOpen()).toBe(false);

        unitManagementComponentMock.lecture.set(new Lecture());
        wizardUnitComponent.onLectureUnitsChange([]);
        expect(wizardUnitComponent.isExerciseUnitFormOpen()).toBe(true);

        // Later changes of the list do not open it again.
        wizardUnitComponent.onCloseLectureUnitForms();
        wizardUnitComponent.onLectureUnitsChange([]);
        expect(wizardUnitComponent.isExerciseUnitFormOpen()).toBe(false);
    });

    it('should open the item that the link asks for', () => {
        TestBed.inject(ActivatedRoute).snapshot.queryParams = { editUnit: '7' };
        unitManagementComponentMock.lecture.set(new Lecture());
        wizardUnitComponentFixture.detectChanges();
        const textUnit = new TextUnit();
        textUnit.id = 7;

        wizardUnitComponent.onLectureUnitsChange([textUnit]);

        expect(wizardUnitComponent['editingUnitId']()).toBe(7);
        expect(wizardUnitComponent.isTextUnitFormOpen()).toBe(true);
    });

    it('takes an attached TUM.Live video into the edited unit, its form and the list, but not into another unit', () => {
        mockUnitManagementComponent();
        const unit = new AttachmentVideoUnit();
        unit.id = 4;
        wizardUnitComponent.editingUnit.set(unit);
        const response = new Subject<AttachmentVideoUnit>();
        vi.spyOn(attachmentVideoUnitService, 'findById').mockReturnValue(response);
        const form = { applyServerVideoSource: vi.fn() };
        wizardUnitComponent.attachmentVideoUnitForm = signal(form as unknown as AttachmentVideoUnitFormComponent).asReadonly() as Signal<
            AttachmentVideoUnitFormComponent | undefined
        >;

        wizardUnitComponent.onTumLiveVideoAttached(4);
        response.next({ ...unit, videoSource: 'https://tum.live/w/algo/55' } as AttachmentVideoUnit);

        expect((wizardUnitComponent.editingUnit() as AttachmentVideoUnit).videoSource).toBe('https://tum.live/w/algo/55');
        expect(form.applyServerVideoSource).toHaveBeenCalledWith('https://tum.live/w/algo/55');
        expect(unitManagementComponentMock.loadData).toHaveBeenCalledOnce();

        const other = new AttachmentVideoUnit();
        other.id = 5;
        wizardUnitComponent.onTumLiveVideoAttached(4);
        wizardUnitComponent.editingUnit.set(other);
        response.next({ ...unit, videoSource: 'https://tum.live/w/algo/56' } as AttachmentVideoUnit);

        expect((wizardUnitComponent.editingUnit() as AttachmentVideoUnit).videoSource).toBeUndefined();
        expect(form.applyServerVideoSource).toHaveBeenCalledOnce();
    });

    it('keeps an attached TUM.Live video when the response of a save that ran meanwhile arrives', () => {
        mockUnitManagementComponent();
        const unit = new AttachmentVideoUnit();
        unit.id = 4;
        unit.name = 'Unit';
        wizardUnitComponent.editingUnit.set(unit);
        const save = new Subject<AttachmentVideoUnit>();
        const sent = new AttachmentVideoUnit();
        sent.id = 4;
        sent.name = 'Renamed';
        // A save of the details is running.
        const runningSave = { key: 'k', request: () => save } as never;
        wizardUnitComponent['pendingDetails'].set(runningSave);
        wizardUnitComponent['flushAutosave']();
        vi.spyOn(attachmentVideoUnitService, 'findById').mockReturnValue(of({ ...unit, videoSource: 'https://tum.live/w/algo/55' } as AttachmentVideoUnit));

        wizardUnitComponent.onTumLiveVideoAttached(4);
        save.next(sent);

        expect((wizardUnitComponent.editingUnit() as AttachmentVideoUnit).name).toBe('Renamed');
        expect((wizardUnitComponent.editingUnit() as AttachmentVideoUnit).videoSource).toBe('https://tum.live/w/algo/55');
    });

    describe('PDF drop zone', () => {
        beforeEach(() => {
            // The service is mocked; the drop zone uses its real loop over the files, which calls the mocked single-file creation.
            vi.spyOn(attachmentVideoUnitService, 'createAttachmentVideoUnitsFromFiles').mockImplementation((lectureId, files) =>
                AttachmentVideoUnitService.prototype.createAttachmentVideoUnitsFromFiles.call(attachmentVideoUnitService, lectureId, files),
            );
        });
        it('should create attachment units from dropped PDF files', async () => {
            const alertService = TestBed.inject(AlertService);

            const createdUnit = new AttachmentVideoUnit();
            createdUnit.id = 42;
            createdUnit.name = 'Test File';

            const createSpy = vi.spyOn(attachmentVideoUnitService, 'createAttachmentVideoUnitFromFile').mockReturnValue(of(createdUnit));
            const successSpy = vi.spyOn(alertService, 'success');

            wizardUnitComponentFixture.detectChanges();
            await wizardUnitComponentFixture.whenStable();

            const loadDataSpy = vi.spyOn(unitManagementComponentMock, 'loadData');

            const pdfFile = new File(['content'], 'Test_File.pdf', { type: 'application/pdf' });
            wizardUnitComponent.onPdfFilesDropped([pdfFile]);
            await wizardUnitComponentFixture.whenStable();

            expect(createSpy).toHaveBeenCalledTimes(1);
            expect(successSpy).toHaveBeenCalledWith('artemisApp.lecture.pdfUpload.success');
            expect(loadDataSpy).toHaveBeenCalledTimes(1);

            loadDataSpy.mockRestore();
        });

        it('should call service with correct lecture id and file', async () => {
            const createdUnit = new AttachmentVideoUnit();
            createdUnit.id = 1;

            const createSpy = vi.spyOn(attachmentVideoUnitService, 'createAttachmentVideoUnitFromFile').mockReturnValue(of(createdUnit));

            wizardUnitComponentFixture.detectChanges();
            await wizardUnitComponentFixture.whenStable();

            const pdfFile = new File(['content'], 'Chapter_01_Introduction.pdf', { type: 'application/pdf' });
            wizardUnitComponent.onPdfFilesDropped([pdfFile]);
            await wizardUnitComponentFixture.whenStable();

            expect(createSpy).toHaveBeenCalledWith(wizardUnitComponent.lecture().id, pdfFile);
        });

        it('should handle multiple PDF files sequentially', async () => {
            const alertService = TestBed.inject(AlertService);

            let callCount = 0;
            const createSpy = vi.spyOn(attachmentVideoUnitService, 'createAttachmentVideoUnitFromFile').mockImplementation(() => {
                callCount++;
                const unit = new AttachmentVideoUnit();
                unit.id = callCount;
                return of(unit);
            });
            const successSpy = vi.spyOn(alertService, 'success');

            wizardUnitComponentFixture.detectChanges();
            await wizardUnitComponentFixture.whenStable();

            const pdfFiles = [
                new File(['content1'], 'file1.pdf', { type: 'application/pdf' }),
                new File(['content2'], 'file2.pdf', { type: 'application/pdf' }),
                new File(['content3'], 'file3.pdf', { type: 'application/pdf' }),
            ];

            wizardUnitComponent.onPdfFilesDropped(pdfFiles);
            await wizardUnitComponentFixture.whenStable();

            expect(createSpy).toHaveBeenCalledTimes(3);
            expect(successSpy).toHaveBeenCalledTimes(1);
        });

        it('should open edit form for last created unit after upload', async () => {
            const createdUnit = new AttachmentVideoUnit();
            createdUnit.id = 99;
            createdUnit.name = 'Created Unit';

            vi.spyOn(attachmentVideoUnitService, 'createAttachmentVideoUnitFromFile').mockReturnValue(of(createdUnit));

            wizardUnitComponentFixture.detectChanges();
            await wizardUnitComponentFixture.whenStable();

            const startEditSpy = vi.spyOn(wizardUnitComponent, 'startEditLectureUnit');

            const pdfFile = new File(['content'], 'test.pdf', { type: 'application/pdf' });
            wizardUnitComponent.onPdfFilesDropped([pdfFile]);
            await wizardUnitComponentFixture.whenStable();

            expect(startEditSpy).toHaveBeenCalledWith(createdUnit);
        });

        it('should show error alert on upload failure', async () => {
            const alertService = TestBed.inject(AlertService);

            vi.spyOn(attachmentVideoUnitService, 'createAttachmentVideoUnitFromFile').mockReturnValue(throwError(() => ({ status: 400 })));
            const errorSpy = vi.spyOn(alertService, 'error');

            wizardUnitComponentFixture.detectChanges();
            await wizardUnitComponentFixture.whenStable();

            const pdfFile = new File(['content'], 'test.pdf', { type: 'application/pdf' });
            wizardUnitComponent.onPdfFilesDropped([pdfFile]);
            await wizardUnitComponentFixture.whenStable();

            expect(errorSpy).toHaveBeenCalled();
            expect(wizardUnitComponent.isUploadingPdfs()).toBe(false);
        });

        it('should not process if no files are provided', async () => {
            const createSpy = vi.spyOn(attachmentVideoUnitService, 'createAttachmentVideoUnitFromFile');

            wizardUnitComponentFixture.detectChanges();
            await wizardUnitComponentFixture.whenStable();

            wizardUnitComponent.onPdfFilesDropped([]);
            await wizardUnitComponentFixture.whenStable();

            expect(createSpy).not.toHaveBeenCalled();
        });

        it('should not process if lecture has no id', async () => {
            const createSpy = vi.spyOn(attachmentVideoUnitService, 'createAttachmentVideoUnitFromFile');

            const lectureWithNoId = new Lecture();
            lectureWithNoId.id = undefined;
            wizardUnitComponentFixture.componentRef.setInput('lecture', lectureWithNoId);
            wizardUnitComponentFixture.detectChanges();
            await wizardUnitComponentFixture.whenStable();

            const pdfFile = new File(['content'], 'test.pdf', { type: 'application/pdf' });
            wizardUnitComponent.onPdfFilesDropped([pdfFile]);
            await wizardUnitComponentFixture.whenStable();

            expect(createSpy).not.toHaveBeenCalled();
        });

        it('should set isUploadingPdfs during upload', async () => {
            const createdUnit = new AttachmentVideoUnit();
            createdUnit.id = 1;

            vi.spyOn(attachmentVideoUnitService, 'createAttachmentVideoUnitFromFile').mockReturnValue(of(createdUnit));

            wizardUnitComponentFixture.detectChanges();
            await wizardUnitComponentFixture.whenStable();

            expect(wizardUnitComponent.isUploadingPdfs()).toBe(false);

            const pdfFile = new File(['content'], 'test.pdf', { type: 'application/pdf' });
            wizardUnitComponent.onPdfFilesDropped([pdfFile]);

            // After completion
            await wizardUnitComponentFixture.whenStable();
            expect(wizardUnitComponent.isUploadingPdfs()).toBe(false);
        });
        it('should count PDFs that are uploaded as content that is still being saved', () => {
            const upload = new Subject<AttachmentVideoUnit>();
            vi.spyOn(attachmentVideoUnitService, 'createAttachmentVideoUnitFromFile').mockReturnValue(upload);
            wizardUnitComponentFixture.detectChanges();

            wizardUnitComponent.onPdfFilesDropped([new File(['content'], 'test.pdf', { type: 'application/pdf' })]);
            expect(wizardUnitComponent.isSavingContent()).toBe(true);

            upload.error(new HttpErrorResponse({ status: 500 }));
            expect(wizardUnitComponent.isSavingContent()).toBe(false);
        });
    });

    describe('creating an item', () => {
        it('should count new items as content that is still being saved until every request completed or failed', () => {
            const textUnitApi = TestBed.inject(TextUnitApi);
            const first = new Subject<GeneratedTextUnit>();
            const second = new Subject<GeneratedTextUnit>();
            vi.spyOn(textUnitApi, 'createTextUnit').mockReturnValueOnce(first).mockReturnValueOnce(second);
            wizardUnitComponentFixture.detectChanges();

            wizardUnitComponent.createTextUnit({ name: 'Reading' });
            wizardUnitComponent.createTextUnit({ name: 'Reading' });
            expect(wizardUnitComponent.isCreatingUnit()).toBe(true);
            expect(wizardUnitComponent.isSavingContent()).toBe(true);

            first.next({ type: 'text' });
            first.complete();
            expect(wizardUnitComponent.isCreatingUnit()).toBe(true);

            second.error(new HttpErrorResponse({ status: 400 }));
            expect(wizardUnitComponent.isCreatingUnit()).toBe(false);
            expect(wizardUnitComponent.isSavingContent()).toBe(false);
        });

        it('should count a new file item as content that is still being saved while it is uploaded', () => {
            const upload = new Subject<AttachmentVideoUnit>();
            vi.spyOn(attachmentVideoUnitService, 'create').mockReturnValue(upload);
            wizardUnitComponentFixture.detectChanges();

            wizardUnitComponent.createAttachmentVideoUnit({
                formProperties: { name: 'Slides' },
                fileProperties: { file: new File(['%PDF'], 'slides.pdf', { type: 'application/pdf' }), fileName: 'slides.pdf' },
            });
            expect(wizardUnitComponent.isSavingContent()).toBe(true);

            upload.next(new AttachmentVideoUnit());
            upload.complete();
            expect(wizardUnitComponent.isSavingContent()).toBe(false);
        });
    });
    describe('splitting a lecture PDF', () => {
        function pdfUnit(id: number, name: string, link = `attachments/${name}.pdf`): AttachmentVideoUnit {
            const unit = new AttachmentVideoUnit();
            unit.id = id;
            unit.name = name;
            unit.type = LectureUnitType.ATTACHMENT_VIDEO;
            unit.attachment = { link } as Attachment;
            return unit;
        }

        function textUnitNamed(name: string): TextUnit {
            const unit = new TextUnit();
            unit.id = 50;
            unit.name = name;
            unit.type = LectureUnitType.TEXT;
            return unit;
        }

        beforeEach(() => {
            const lecture = new Lecture();
            lecture.id = 1;
            lecture.course = { id: 7 } as Lecture['course'];
            wizardUnitComponentFixture.componentRef.setInput('lecture', lecture);
        });

        it('should offer the PDF items of the lecture and preselect the only one', () => {
            const slides = pdfUnit(3, 'Slides', 'attachments/Slides.PDF');
            wizardUnitComponent.lectureUnits.set([textUnitNamed('Reading'), pdfUnit(4, 'Sheet', 'attachments/sheet.zip'), slides]);

            expect(wizardUnitComponent.pdfUnits()).toEqual([slides]);
            expect(wizardUnitComponent.selectedSplitUnit()).toBe(slides);
        });

        it('should keep the chosen PDF while it exists and let the user choose among several', () => {
            const first = pdfUnit(3, 'Part 1');
            const second = pdfUnit(4, 'Part 2');
            wizardUnitComponent.lectureUnits.set([first, second]);
            expect(wizardUnitComponent.selectedSplitUnitId()).toBeUndefined();

            wizardUnitComponent.selectedSplitUnitId.set(4);
            wizardUnitComponent.lectureUnits.set([first, second, pdfUnit(5, 'Part 3')]);
            expect(wizardUnitComponent.selectedSplitUnit()).toBe(second);

            wizardUnitComponent.lectureUnits.set([first]);
            expect(wizardUnitComponent.selectedSplitUnit()).toBe(first);
        });

        it('should say how to add a PDF when the lecture has none', () => {
            wizardUnitComponent.lectureUnits.set([textUnitNamed('Reading')]);
            wizardUnitComponentFixture.detectChanges();

            expect(wizardUnitComponentFixture.nativeElement.querySelector('[data-testid="lecture-split-pdf-none"]')).not.toBeNull();
            expect(wizardUnitComponentFixture.nativeElement.querySelector('[data-testid="lecture-split-pdf-start"]')).toBeNull();
        });

        it('should open the split page with a copy of the selected PDF', async () => {
            const router = TestBed.inject(Router);
            const navigateSpy = vi.spyOn(router, 'navigate');
            const getFileSpy = vi.spyOn(attachmentVideoUnitService, 'getAttachmentFile').mockReturnValue(of(new Blob(['%PDF'], { type: 'application/pdf' })));
            wizardUnitComponent.lectureUnits.set([pdfUnit(3, 'Introduction')]);

            wizardUnitComponent.splitSelectedPdf();
            await wizardUnitComponentFixture.whenStable();

            expect(getFileSpy).toHaveBeenCalledExactlyOnceWith(7, 3);
            const [commands, extras] = navigateSpy.mock.calls[0];
            expect(commands).toEqual(['course-management', 7, 'lectures', 1, 'unit-management', 'attachment-video-units', 'process']);
            const state = extras?.state as { file: File; fileName: string; sourceUnit?: unknown; returnToEditor: boolean };
            expect(state.file.name).toBe('Introduction.pdf');
            expect(state.file.type).toBe('application/pdf');
            expect(state.fileName).toBe('Introduction.pdf');
            expect(state.returnToEditor).toBe(true);
            // Only instructors may delete content, so only they are offered to remove the PDF item after the split.
            expect(state.sourceUnit).toBeUndefined();
            expect(wizardUnitComponent.isPreparingSplit()).toBe(false);
        });

        it('should let an instructor remove the PDF item after the split', async () => {
            const lecture = new Lecture();
            lecture.id = 1;
            lecture.course = { id: 7 } as Lecture['course'];
            lecture.isAtLeastInstructor = true;
            wizardUnitComponentFixture.componentRef.setInput('lecture', lecture);
            const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate');
            vi.spyOn(attachmentVideoUnitService, 'getAttachmentFile').mockReturnValue(of(new Blob(['%PDF'], { type: 'application/pdf' })));
            wizardUnitComponent.lectureUnits.set([pdfUnit(3, 'Introduction')]);

            wizardUnitComponent.splitSelectedPdf();
            await wizardUnitComponentFixture.whenStable();

            expect(navigateSpy.mock.calls[0][1]?.state).toMatchObject({ sourceUnit: { id: 3, name: 'Introduction' }, returnToEditor: true });
        });

        it('should open the split page with another PDF the user chooses', () => {
            const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate');
            wizardUnitComponentFixture.detectChanges();
            const input: HTMLInputElement = wizardUnitComponentFixture.nativeElement.querySelector('[data-testid="lecture-split-other-pdf-input"]');
            const pickerSpy = vi.spyOn(input, 'click').mockImplementation(() => {});

            wizardUnitComponentFixture.nativeElement.querySelector('[data-testid="lecture-split-other-pdf"]').click();
            expect(pickerSpy).toHaveBeenCalledOnce();

            Object.defineProperty(input, 'files', { value: [new File(['%PDF'], 'Week 2.PDF', { type: 'application/pdf' })] });
            input.dispatchEvent(new Event('change'));

            const [commands, extras] = navigateSpy.mock.calls[0];
            expect(commands).toEqual(['course-management', 7, 'lectures', 1, 'unit-management', 'attachment-video-units', 'process']);
            const state = extras?.state as { file: File; fileName: string; sourceUnit?: unknown; returnToEditor: boolean };
            // The split only accepts file names that end in a lowercase .pdf.
            expect(state.file.name).toBe('Week 2.pdf');
            expect(state.sourceUnit).toBeUndefined();
            expect(state.returnToEditor).toBe(true);
        });

        it('should stay on the page and report it when the PDF cannot be loaded', async () => {
            const router = TestBed.inject(Router);
            const navigateSpy = vi.spyOn(router, 'navigate');
            vi.spyOn(attachmentVideoUnitService, 'getAttachmentFile').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
            const alertService = TestBed.inject(AlertService);
            const errorSpy = vi.spyOn(alertService, 'error');
            wizardUnitComponent.lectureUnits.set([pdfUnit(3, 'Introduction')]);

            wizardUnitComponent.splitSelectedPdf();
            await wizardUnitComponentFixture.whenStable();

            expect(navigateSpy).not.toHaveBeenCalled();
            expect(errorSpy).toHaveBeenCalled();
            expect(wizardUnitComponent.isPreparingSplit()).toBe(false);
        });
    });

    describe('a new item that was not added yet', () => {
        let hasInput: ReturnType<typeof signal<boolean>>;
        let flushPendingEdits: Mock;
        const request = () => TestBed.inject(TumAetUiConfirmationService).request(undefined);

        beforeEach(() => {
            hasInput = signal(false) as ReturnType<typeof signal<boolean>>;
            flushPendingEdits = vi.fn();
            wizardUnitComponent.textUnitForm = computed(() =>
                wizardUnitComponent.isTextUnitFormOpen() ? ({ hasInput, flushPendingEdits, isFormValid: () => false } as unknown as TextUnitFormComponent) : undefined,
            );
            wizardUnitComponent.onCreateLectureUnit(LectureUnitType.TEXT);
        });

        it('should count as unsaved content, and as invalid, only once it holds input', () => {
            expect(wizardUnitComponent.isCreationFormOpen()).toBe(true);
            expect(wizardUnitComponent.hasUnsavedContent()).toBe(false);
            expect(wizardUnitComponent.isUnitConfigurationValid()).toBe(true);

            hasInput.set(true);

            expect(wizardUnitComponent.hasUnsavedContent()).toBe(true);
            expect(wizardUnitComponent.isUnitConfigurationValid()).toBe(false);
        });

        it('should not count as unsaved content while it is being sent, but again when that failed', () => {
            hasInput.set(true);
            const response = new Subject<GeneratedTextUnit>();
            vi.spyOn(TestBed.inject(TextUnitApi), 'createTextUnit').mockReturnValue(response as never);

            wizardUnitComponent.createTextUnit({ name: 'Reading' });
            expect(wizardUnitComponent.hasUnsavedContent()).toBe(false);
            expect(wizardUnitComponent.isSavingContent()).toBe(true);

            response.error(new HttpErrorResponse({ status: 500 }));
            expect(wizardUnitComponent.hasUnsavedContent()).toBe(true);
        });

        it('should be replaced by another new item without asking while it is empty', () => {
            wizardUnitComponent.onCreateLectureUnit(LectureUnitType.ONLINE);

            expect(request()).toBeUndefined();
            expect(wizardUnitComponent.isOnlineUnitFormOpen()).toBe(true);
            expect(wizardUnitComponent.isTextUnitFormOpen()).toBe(false);
        });

        it.each(['another new item', 'an existing item'])('should be discarded for %s only when the user agrees', (target) => {
            hasInput.set(true);
            const open = () =>
                target === 'another new item' ? wizardUnitComponent.onCreateLectureUnit(LectureUnitType.ONLINE) : wizardUnitComponent.startEditLectureUnit(existingItem);
            const existingItem = new OnlineUnit();
            existingItem.id = 4;

            open();
            expect(flushPendingEdits).toHaveBeenCalled();
            expect(wizardUnitComponent.isTextUnitFormOpen()).toBe(true);
            request()!.reject?.();
            expect(wizardUnitComponent.isTextUnitFormOpen()).toBe(true);

            open();
            request()!.accept?.();
            expect(wizardUnitComponent.isTextUnitFormOpen()).toBe(false);
            expect(wizardUnitComponent.isOnlineUnitFormOpen()).toBe(true);
            expect(wizardUnitComponent.isEditingLectureUnit()).toBe(target === 'an existing item');
        });

        it('should stay as it is when its kind is chosen again', () => {
            hasInput.set(true);

            wizardUnitComponent.onCreateLectureUnit(LectureUnitType.TEXT);

            expect(request()).toBeUndefined();
            expect(wizardUnitComponent.isTextUnitFormOpen()).toBe(true);
        });
    });

    describe('editing an item in place', () => {
        let textUnitApi: TextUnitApi;

        const competencyLink = () => new CompetencyLectureUnitLink({ id: 1, masteryThreshold: 0, optional: false, taxonomy: undefined, title: 'Testing' }, undefined, 1);

        function savedTextUnit(id: number, name: string): TextUnit {
            const unit = new TextUnit();
            unit.id = id;
            unit.name = name;
            unit.content = 'Content';
            return unit;
        }

        function savedOnlineUnit(): OnlineUnit {
            const unit = new OnlineUnit();
            unit.id = 4;
            unit.name = 'Artemis';
            unit.source = 'https://artemis.tum.de';
            return unit;
        }

        function textChange(name: string, immediate = false, valid = true): UnitFormChange<TextUnitFormData> {
            return { data: { name, content: 'Content' }, immediate, valid };
        }

        const savedResponse = () => of<GeneratedTextUnit>({ type: 'text' });

        beforeEach(() => {
            vi.useFakeTimers();
            textUnitApi = TestBed.inject(TextUnitApi);
            wizardUnitComponentFixture.detectChanges();
        });

        afterEach(() => {
            vi.useRealTimers();
        });

        it('should open the form of the item with its data, including its competencies', () => {
            const unit = savedTextUnit(3, 'Reading');
            unit.competencyLinks = [competencyLink()];

            wizardUnitComponent.startEditLectureUnit(unit);

            expect(wizardUnitComponent.editingUnitId()).toBe(3);
            expect(wizardUnitComponent.isEditingLectureUnit()).toBe(true);
            expect(wizardUnitComponent.isTextUnitFormOpen()).toBe(true);
            expect(wizardUnitComponent.textUnitFormData()).toEqual({ name: 'Reading', releaseDate: undefined, content: 'Content', competencyLinks: unit.competencyLinks });
            expect(wizardUnitComponent.autosaveState()).toEqual({ kind: 'idle' });
        });

        it('should save typed text after the pause, without an alert, and show when it was saved', () => {
            const updateSpy = vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValue(savedResponse());
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));

            wizardUnitComponent.onTextUnitChanged(textChange('Reading list'));
            expect(wizardUnitComponent.autosaveState().kind).toBe('saving');
            vi.advanceTimersByTime(AUTOSAVE_DELAY_MS - 1);
            expect(updateSpy).not.toHaveBeenCalled();

            vi.advanceTimersByTime(1);
            expect(updateSpy).toHaveBeenCalledOnce();
            const [lectureId, sentUnit, options] = updateSpy.mock.calls[0];
            expect(sentUnit.id).toBe(3);
            expect(sentUnit.name).toBe('Reading list');
            expect(lectureId).toBe(1);
            expect(options?.context?.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
            expect(wizardUnitComponent.autosaveState().kind).toBe('saved');
            expect(unitManagementComponentMock.replaceLectureUnit).toHaveBeenCalledWith(expect.objectContaining({ id: 3, name: 'Reading list' }));
            expect(unitManagementComponentMock.loadData).not.toHaveBeenCalled();
            expect(wizardUnitComponent.hasUnsavedContent()).toBe(false);
        });

        it('should save a choice at once and send nothing for a change that restores the saved state', () => {
            const updateSpy = vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValue(savedResponse());
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));

            wizardUnitComponent.onTextUnitChanged(textChange('Reading', true));
            expect(updateSpy).not.toHaveBeenCalled();
            expect(wizardUnitComponent.autosaveState()).toEqual({ kind: 'idle' });

            wizardUnitComponent.onTextUnitChanged(textChange('Reading list', true));
            expect(updateSpy).toHaveBeenCalledOnce();

            wizardUnitComponent.onTextUnitChanged(textChange('Reading list', true));
            expect(updateSpy).toHaveBeenCalledOnce();
            expect(wizardUnitComponent.autosaveState().kind).toBe('saved');
        });

        it('should send one save at a time and the newest change once it completes', () => {
            const firstResponse = new Subject<GeneratedTextUnit>();
            const updateSpy = vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValueOnce(firstResponse).mockReturnValue(savedResponse());
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));

            wizardUnitComponent.onTextUnitChanged(textChange('Reading l', true));
            wizardUnitComponent.onTextUnitChanged(textChange('Reading list', true));
            expect(updateSpy).toHaveBeenCalledOnce();
            expect(wizardUnitComponent.hasUnsavedContent()).toBe(false);

            firstResponse.next({ type: 'text' });
            firstResponse.complete();

            expect(updateSpy).toHaveBeenCalledTimes(2);
            expect(updateSpy.mock.calls[1][1].name).toBe('Reading list');
            expect(wizardUnitComponent.autosaveState().kind).toBe('saved');
        });

        it('should keep a failed change, say so in the item instead of an alert, and send it again on retry', () => {
            const alertSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
            const updateSpy = vi
                .spyOn(textUnitApi, 'updateTextUnit')
                .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 400, error: { title: 'The name is too long' } })))
                .mockReturnValue(savedResponse());
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));

            wizardUnitComponent.onTextUnitChanged(textChange('Reading list', true));
            expect(wizardUnitComponent.autosaveState()).toEqual({ kind: 'failed', reason: 'The name is too long' });
            expect(wizardUnitComponent.hasUnsavedContent()).toBe(true);
            expect(alertSpy).not.toHaveBeenCalled();

            wizardUnitComponent.retryAutosave();
            expect(updateSpy).toHaveBeenCalledTimes(2);
            expect(updateSpy.mock.calls[1][1].name).toBe('Reading list');
            expect(wizardUnitComponent.autosaveState().kind).toBe('saved');
            expect(wizardUnitComponent.hasUnsavedContent()).toBe(false);
        });

        it('should show a form that became invalid while a save ran', () => {
            const response = new Subject<GeneratedTextUnit>();
            vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValueOnce(response);
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));

            wizardUnitComponent.onTextUnitChanged(textChange('Reading list', true));
            wizardUnitComponent.onTextUnitChanged(textChange('', false, false));
            response.next({ type: 'text' });
            response.complete();

            expect(wizardUnitComponent.autosaveState().kind).toBe('invalid');
            expect(wizardUnitComponent.hasUnsavedContent()).toBe(true);
        });

        it('should send the saved state again when the user returns to it while another state is being saved', () => {
            const response = new Subject<GeneratedTextUnit>();
            const updateSpy = vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValueOnce(response).mockReturnValue(savedResponse());
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));

            wizardUnitComponent.onTextUnitChanged(textChange('Reading list', true));
            wizardUnitComponent.onTextUnitChanged(textChange('Reading', true));
            response.next({ type: 'text' });
            response.complete();

            expect(updateSpy).toHaveBeenCalledTimes(2);
            expect(updateSpy.mock.calls[1][1].name).toBe('Reading');
            expect(wizardUnitComponent.autosaveState().kind).toBe('saved');
        });

        it('should send an empty list when the last competency is removed, because missing links mean unchanged', () => {
            const updateSpy = vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValue(savedResponse());
            const unit = savedTextUnit(3, 'Reading');
            unit.competencyLinks = [competencyLink()];
            wizardUnitComponent.startEditLectureUnit(unit);

            wizardUnitComponent.onTextUnitChanged({ data: { name: 'Reading', content: 'Content', competencyLinks: undefined }, immediate: true, valid: true });

            expect(updateSpy.mock.calls[0][1].competencyLinks).toEqual([]);
        });

        it('should send no links for an item that has none', () => {
            const updateSpy = vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValue(savedResponse());
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));

            wizardUnitComponent.onTextUnitChanged(textChange('Reading list', true));

            expect(updateSpy.mock.calls[0][1].competencyLinks).toBeUndefined();
        });

        it('should report a save that fails after the page was left in an alert', () => {
            const response = new Subject<GeneratedTextUnit>();
            vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValueOnce(response);
            const alertSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
            wizardUnitComponent.onTextUnitChanged(textChange('Reading list', true));

            wizardUnitComponentFixture.destroy();
            response.error(new HttpErrorResponse({ status: 500 }));

            expect(alertSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.lecture.unitEditor.failedAfterLeaving');
        });

        it('should keep the form open when it becomes invalid while Done waits for a save', () => {
            const response = new Subject<GeneratedTextUnit>();
            vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValueOnce(response);
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
            wizardUnitComponent.onTextUnitChanged(textChange('Reading list', true));

            wizardUnitComponent.saveAndCloseEditor();
            wizardUnitComponent.onTextUnitChanged(textChange('', false, false));
            response.next({ type: 'text' });
            response.complete();

            expect(wizardUnitComponent.editingUnitId()).toBe(3);
            expect(wizardUnitComponent.autosaveState().kind).toBe('invalid');
        });

        it('should let the user discard a change that cannot be saved', () => {
            const updateSpy = vi.spyOn(textUnitApi, 'updateTextUnit');
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
            wizardUnitComponent.onTextUnitChanged(textChange('', false, false));

            wizardUnitComponent.discardUnsavedChange();

            expect(wizardUnitComponent.editingUnitId()).toBeUndefined();
            expect(wizardUnitComponent.hasUnsavedContent()).toBe(false);
            expect(updateSpy).not.toHaveBeenCalled();
        });

        it('should let the user discard a change that failed to save, and continue at the Edit button of the item', () => {
            vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
            wizardUnitComponent.onTextUnitChanged(textChange('Reading list', true));
            expect(wizardUnitComponent.autosaveState().kind).toBe('failed');

            wizardUnitComponent.discardUnsavedChange();
            TestBed.tick();

            expect(wizardUnitComponent.editingUnitId()).toBeUndefined();
            expect(wizardUnitComponent.hasUnsavedContent()).toBe(false);
            expect(unitManagementComponentMock.focusEditButton).toHaveBeenCalledExactlyOnceWith(3);
        });

        it('should continue in the first field of an item that opens', () => {
            const firstField = { focus: vi.fn() };
            wizardUnitComponent.editFormContainer = computed(
                () => ({ nativeElement: { scrollIntoView: vi.fn(), querySelector: vi.fn(() => firstField) } }) as unknown as ElementRef,
            ) as Signal<ElementRef | undefined>;

            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
            vi.advanceTimersByTime(100);

            expect(firstField.focus).toHaveBeenCalledExactlyOnceWith({ preventScroll: true });
        });

        it('should save a waiting change at once on Enter in a single-line field of the item, but not on Enter in its markdown editor', () => {
            const updateSpy = vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValue(savedResponse());
            const editor = document.createElement('div');
            const nameField = document.createElement('input');
            nameField.type = 'text';
            const markdownField = document.createElement('textarea');
            editor.append(nameField, markdownField);
            (wizardUnitComponent as unknown as { inPlaceEditor: Signal<ElementRef<HTMLElement>> }).inPlaceEditor = signal(new ElementRef(editor)).asReadonly();
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
            wizardUnitComponent.onTextUnitChanged(textChange('Reading list'));
            const enterIn = (target: HTMLElement) => wizardUnitComponent.onEditorEnter({ target, defaultPrevented: false } as unknown as Event);

            enterIn(markdownField);
            const outsideField = document.createElement('input');
            outsideField.type = 'text';
            enterIn(outsideField);
            expect(updateSpy).not.toHaveBeenCalled();

            enterIn(nameField);
            expect(updateSpy).toHaveBeenCalledOnce();
            expect(wizardUnitComponent.editingUnitId()).toBe(3);
        });

        it('should report text the markdown editor has not reported yet before saving and closing', () => {
            const flushPendingEdits = vi.fn();
            wizardUnitComponent.textUnitForm = signal({ flushPendingEdits } as unknown as TextUnitFormComponent).asReadonly() as Signal<TextUnitFormComponent | undefined>;
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));

            wizardUnitComponent.onEditorFocusOut();
            wizardUnitComponent.saveAndCloseEditor();

            expect(flushPendingEdits).toHaveBeenCalledTimes(2);
        });

        it('should keep an item open that the user opened while a new item was created', () => {
            const created = new Subject<GeneratedTextUnit>();
            vi.spyOn(textUnitApi, 'createTextUnit').mockReturnValue(created);
            wizardUnitComponent.onCreateLectureUnit(LectureUnitType.TEXT);
            wizardUnitComponent.createTextUnit({ name: 'New reading' });

            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
            created.next({ type: 'text' });
            created.complete();

            expect(wizardUnitComponent.isEditingLectureUnit()).toBe(true);
            expect(wizardUnitComponent.editingUnitId()).toBe(3);
        });

        it('should not count the running save of a deleted item for the item opened next', () => {
            const response = new Subject<GeneratedTextUnit>();
            vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValueOnce(response);
            wizardUnitComponent.onLectureUnitsChange([savedTextUnit(3, 'Reading'), savedOnlineUnit()]);
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
            wizardUnitComponent.onTextUnitChanged(textChange('Reading list', true));

            wizardUnitComponent.onLectureUnitsChange([savedOnlineUnit()]);
            wizardUnitComponent.startEditLectureUnit(savedOnlineUnit());

            expect(wizardUnitComponent.editingUnitId()).toBe(4);
            expect(wizardUnitComponent.autosaveState()).toEqual({ kind: 'idle' });
            response.next({ type: 'text' });
            response.complete();
            expect(wizardUnitComponent.editingUnitId()).toBe(4);
        });

        it('should keep the form of an item that is not in the list yet', () => {
            wizardUnitComponent.onLectureUnitsChange([savedOnlineUnit()]);
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Uploaded just now'));

            wizardUnitComponent.onLectureUnitsChange([savedOnlineUnit()]);

            expect(wizardUnitComponent.editingUnitId()).toBe(3);
        });

        it('should not save a form that cannot be saved and keep it open on Done', () => {
            const updateSpy = vi.spyOn(textUnitApi, 'updateTextUnit');
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));

            wizardUnitComponent.onTextUnitChanged(textChange('', false, false));
            vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
            wizardUnitComponent.saveAndCloseEditor();

            expect(updateSpy).not.toHaveBeenCalled();
            expect(wizardUnitComponent.autosaveState().kind).toBe('invalid');
            expect(wizardUnitComponent.hasUnsavedContent()).toBe(true);
            expect(wizardUnitComponent.editingUnitId()).toBe(3);
        });

        it('should save at once and close the form on Done', () => {
            const updateSpy = vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValue(savedResponse());
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
            wizardUnitComponent.onTextUnitChanged(textChange('Reading list'));

            wizardUnitComponent.saveAndCloseEditor();
            TestBed.tick();

            expect(updateSpy).toHaveBeenCalledOnce();
            expect(wizardUnitComponent.editingUnitId()).toBeUndefined();
            expect(wizardUnitComponent.isTextUnitFormOpen()).toBe(false);
            // The Save button is gone with the form, so the keyboard focus continues at the Edit button of the item.
            expect(unitManagementComponentMock.focusEditButton).toHaveBeenCalledExactlyOnceWith(3);
            vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
            expect(updateSpy).toHaveBeenCalledOnce();
        });

        it('should save and close the open item before opening another one', () => {
            const updateSpy = vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValue(savedResponse());
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
            wizardUnitComponent.onTextUnitChanged(textChange('Reading list'));

            wizardUnitComponent.startEditLectureUnit(savedOnlineUnit());

            expect(updateSpy).toHaveBeenCalledOnce();
            expect(updateSpy.mock.calls[0][1].name).toBe('Reading list');
            expect(wizardUnitComponent.editingUnitId()).toBe(4);
            expect(wizardUnitComponent.isOnlineUnitFormOpen()).toBe(true);
            expect(wizardUnitComponent.isTextUnitFormOpen()).toBe(false);
            expect(wizardUnitComponent.autosaveState()).toEqual({ kind: 'idle' });
        });

        it('should save and close the open item before a new item is added', () => {
            const updateSpy = vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValue(savedResponse());
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
            wizardUnitComponent.onTextUnitChanged(textChange('Reading list'));

            wizardUnitComponent.onCreateLectureUnit(LectureUnitType.ONLINE);

            expect(updateSpy).toHaveBeenCalledOnce();
            expect(wizardUnitComponent.editingUnitId()).toBeUndefined();
            expect(wizardUnitComponent.isEditingLectureUnit()).toBe(false);
            expect(wizardUnitComponent.isOnlineUnitFormOpen()).toBe(true);
        });

        it('should close the form when its item is deleted', () => {
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));

            wizardUnitComponent.onLectureUnitsChange([savedTextUnit(3, 'Reading')]);
            expect(wizardUnitComponent.editingUnitId()).toBe(3);

            wizardUnitComponent.onLectureUnitsChange([]);
            expect(wizardUnitComponent.editingUnitId()).toBeUndefined();
            expect(wizardUnitComponent.isTextUnitFormOpen()).toBe(false);
            expect(wizardUnitComponent.lectureUnits()).toEqual([]);
        });

        it('should save a waiting change as soon as the user leaves a field', () => {
            const updateSpy = vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValue(savedResponse());
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
            wizardUnitComponent.onTextUnitChanged(textChange('Reading list'));

            wizardUnitComponent.onEditorFocusOut();

            expect(updateSpy).toHaveBeenCalledOnce();
        });

        it('should send a waiting change when the page is left', () => {
            const updateSpy = vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValue(savedResponse());
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
            wizardUnitComponent.onTextUnitChanged(textChange('Reading list'));

            wizardUnitComponentFixture.destroy();

            expect(updateSpy).toHaveBeenCalledOnce();
            expect(updateSpy.mock.calls[0][1].name).toBe('Reading list');
        });

        it('should save an online resource without an alert', () => {
            const updateSpy = vi.spyOn(TestBed.inject(OnlineUnitApi), 'updateOnlineUnit').mockReturnValue(of({ type: 'online' }));
            wizardUnitComponent.startEditLectureUnit(savedOnlineUnit());

            wizardUnitComponent.onOnlineUnitChanged({ data: { name: 'Artemis', source: 'https://artemis.tum.de', description: 'Start here' }, immediate: false, valid: true });
            vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

            expect(updateSpy).toHaveBeenCalledOnce();
            const [, sentUnit, options] = updateSpy.mock.calls[0];
            expect(sentUnit.description).toBe('Start here');
            expect(sentUnit.source).toBe('https://artemis.tum.de');
            expect(options?.context?.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
        });

        describe('content that is still being saved', () => {
            it('should count a change while it waits for the pause and while it is sent, but not once it is saved', () => {
                const response = new Subject<GeneratedTextUnit>();
                vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValueOnce(response);
                wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
                expect(wizardUnitComponent.isSavingContent()).toBe(false);

                wizardUnitComponent.onTextUnitChanged(textChange('Reading list'));
                expect(wizardUnitComponent.isSavingContent()).toBe(true);
                expect(wizardUnitComponent.hasUnsavedContent()).toBe(false);

                vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);
                expect(wizardUnitComponent.isSavingContent()).toBe(true);

                response.next({ type: 'text' });
                response.complete();
                expect(wizardUnitComponent.isSavingContent()).toBe(false);
                expect(wizardUnitComponent.hasUnsavedContent()).toBe(false);
            });

            it('should count a failed change as unsaved, not as being saved, until it is sent again', () => {
                const retry = new Subject<GeneratedTextUnit>();
                vi.spyOn(textUnitApi, 'updateTextUnit')
                    .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 400, error: { title: 'The name is too long' } })))
                    .mockReturnValueOnce(retry);
                wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));

                wizardUnitComponent.onTextUnitChanged(textChange('Reading list', true));
                expect(wizardUnitComponent.hasUnsavedContent()).toBe(true);
                expect(wizardUnitComponent.isSavingContent()).toBe(false);

                wizardUnitComponent.retryAutosave();
                expect(wizardUnitComponent.isSavingContent()).toBe(true);
            });

            it('should send a change that waits for the pause and report text of the markdown editor before leaving is decided', () => {
                const flushPendingEdits = vi.fn();
                wizardUnitComponent.textUnitForm = signal({ flushPendingEdits } as unknown as TextUnitFormComponent).asReadonly() as Signal<TextUnitFormComponent | undefined>;
                const updateSpy = vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValue(savedResponse());
                wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));

                wizardUnitComponent.onTextUnitChanged(textChange('Reading list'));
                wizardUnitComponent.flushBufferedEdits();

                expect(flushPendingEdits).toHaveBeenCalledOnce();
                expect(updateSpy).toHaveBeenCalledOnce();
                expect(wizardUnitComponent.isSavingContent()).toBe(false);
            });

            it('should not send a failed change again before leaving is decided', () => {
                const updateSpy = vi.spyOn(textUnitApi, 'updateTextUnit').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
                wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
                wizardUnitComponent.onTextUnitChanged(textChange('Reading list', true));

                wizardUnitComponent.flushBufferedEdits();

                expect(updateSpy).toHaveBeenCalledOnce();
                expect(wizardUnitComponent.hasUnsavedContent()).toBe(true);
            });
        });

        it('should count exercise items that are being created as content that is still being saved, and show them, also after their form closed', () => {
            const loadDataSpy = vi.spyOn(unitManagementComponentMock, 'loadData');
            wizardUnitComponent.onCreateLectureUnit(LectureUnitType.EXERCISE);
            wizardUnitComponentFixture.detectChanges();
            const exerciseForm: CreateExerciseUnitComponent = wizardUnitComponentFixture.debugElement.query(By.directive(CreateExerciseUnitComponent)).componentInstance;
            const request = new Subject<void>();

            exerciseForm.trackRequest()(request).subscribe();
            expect(wizardUnitComponent.isSavingContent()).toBe(true);
            wizardUnitComponent.onCloseLectureUnitForms();
            wizardUnitComponentFixture.detectChanges();
            expect(wizardUnitComponent.isSavingContent()).toBe(true);

            expect(loadDataSpy).not.toHaveBeenCalled();
            request.complete();
            expect(wizardUnitComponent.isSavingContent()).toBe(false);
            // The form is gone, so the list is reloaded by the page that followed the requests.
            expect(loadDataSpy).toHaveBeenCalledOnce();
        });

        it('should not send a failed change again when the user leaves its field, but on Retry', () => {
            const updateSpy = vi
                .spyOn(textUnitApi, 'updateTextUnit')
                .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503, error: { title: 'Service unavailable' } })))
                .mockReturnValue(savedResponse());
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
            wizardUnitComponent.onTextUnitChanged(textChange('Reading list', true));
            expect(updateSpy).toHaveBeenCalledOnce();

            // Leaving the name field comes before the click that leaves the page; the form may report the same text again.
            wizardUnitComponent.onEditorFocusOut();
            wizardUnitComponent.onTextUnitChanged(textChange('Reading list'));
            vi.advanceTimersByTime(AUTOSAVE_DELAY_MS);

            expect(updateSpy).toHaveBeenCalledOnce();
            expect(wizardUnitComponent.hasUnsavedContent()).toBe(true);
            expect(wizardUnitComponent.isSavingContent()).toBe(false);

            wizardUnitComponent.retryAutosave();
            expect(updateSpy).toHaveBeenCalledTimes(2);
            expect(updateSpy.mock.calls[1][1].name).toBe('Reading list');
        });

        it('should send a newer change after a failed save when the user leaves its field', () => {
            const updateSpy = vi
                .spyOn(textUnitApi, 'updateTextUnit')
                .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503, error: { title: 'Service unavailable' } })))
                .mockReturnValue(savedResponse());
            wizardUnitComponent.startEditLectureUnit(savedTextUnit(3, 'Reading'));
            wizardUnitComponent.onTextUnitChanged(textChange('Reading list', true));

            wizardUnitComponent.onTextUnitChanged(textChange('Reading list for week 2'));
            wizardUnitComponent.onEditorFocusOut();

            expect(updateSpy).toHaveBeenCalledTimes(2);
            expect(updateSpy.mock.calls[1][1].name).toBe('Reading list for week 2');
        });

        describe('file and video items', () => {
            let updateSpy: MockInstance<AttachmentVideoUnitService['update']>;
            let formMock: { takeOverSavedFile: Mock; takeOverSavedVideoSource: Mock; applyServerVideoSource: Mock; hasUnconfirmedContent: Mock };

            function savedFileUnit(): AttachmentVideoUnit {
                const unit = new AttachmentVideoUnit();
                unit.id = 5;
                unit.name = 'Slides';
                unit.videoSource = 'https://live.rbg.tum.de/w/old';
                unit.attachment = { id: 8, link: 'attachments/slides.pdf', version: 1 } as Attachment;
                return unit;
            }

            function fileFormData(formProperties: AttachmentVideoUnitFormData['formProperties'], file?: File): AttachmentVideoUnitFormData {
                return {
                    formProperties: { name: 'Slides', videoSource: 'https://live.rbg.tum.de/w/old', ...formProperties },
                    fileProperties: { file, fileName: file?.name ?? 'attachments/slides.pdf' },
                };
            }

            /** The server's answer: the saved unit, with the video link it has after the save. */
            function savedResponse(videoSource: string | undefined = 'https://live.rbg.tum.de/w/old') {
                const responseUnit = new AttachmentVideoUnit();
                responseUnit.attachment = { id: 8, link: 'attachments/slides-v2.pdf', version: 2 } as Attachment;
                responseUnit.videoSource = videoSource;
                return of(responseUnit);
            }

            beforeEach(() => {
                updateSpy = vi.spyOn(attachmentVideoUnitService, 'update').mockReturnValue(savedResponse());
                formMock = { takeOverSavedFile: vi.fn(), takeOverSavedVideoSource: vi.fn(), applyServerVideoSource: vi.fn(), hasUnconfirmedContent: vi.fn(() => false) };
                wizardUnitComponent.attachmentVideoUnitForm = signal(formMock as unknown as AttachmentVideoUnitFormComponent).asReadonly() as Signal<
                    AttachmentVideoUnitFormComponent | undefined
                >;
                wizardUnitComponent.startEditLectureUnit(savedFileUnit());
            });

            it('should save the details but neither a new file nor a video URL that were not confirmed', async () => {
                const newFile = new File(['%PDF'], 'slides-v2.pdf', { type: 'application/pdf' });
                const data = fileFormData({ description: 'Week 1', videoSource: 'https://live.rbg.tum.de/w/new', updateNotificationText: 'New slides' }, newFile);

                wizardUnitComponent.onAttachmentVideoUnitChanged({ data, immediate: true, valid: true });

                expect(updateSpy).toHaveBeenCalledOnce();
                const [lectureId, unitId, sentUnit, sentUpdate, context] = updateSpy.mock.calls[0];
                expect([lectureId, unitId]).toEqual([1, 5]);
                expect(sentUpdate!.file).toBeUndefined();
                expect(sentUpdate!.notificationText).toBeUndefined();
                expect(context?.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
                expect(sentUnit).toMatchObject({
                    description: 'Week 1',
                    videoSource: 'https://live.rbg.tum.de/w/old',
                    attachmentUpdateIntent: AttachmentUpdateIntent.NO_FILE_CHANGE,
                });
                expect(formMock.takeOverSavedFile).not.toHaveBeenCalled();
                expect(formMock.takeOverSavedVideoSource).not.toHaveBeenCalled();
            });

            it('should upload a confirmed file as the next version and notify students when asked', async () => {
                const newFile = new File(['%PDF'], 'slides-v2.pdf', { type: 'application/pdf' });
                const data = fileFormData({}, newFile);
                data.fileProperties.notifyStudents = true;

                wizardUnitComponent.onAttachmentFileUploadRequested(data);

                expect(updateSpy).toHaveBeenCalledOnce();
                const [, , sentUnit, sentUpdate] = updateSpy.mock.calls[0];
                expect(sentUpdate!.file).toBeInstanceOf(File);
                // The server notifies whenever the parameter is present; it does not use the text.
                expect(sentUpdate!.notificationText).toBe('');
                expect(sentUnit).toMatchObject({ attachmentUpdateIntent: AttachmentUpdateIntent.FILE_UPLOAD });
                expect(formMock.takeOverSavedFile).toHaveBeenCalledExactlyOnceWith('attachments/slides-v2.pdf', 2, newFile);
                expect(unitManagementComponentMock.replaceLectureUnit).toHaveBeenCalledWith(
                    expect.objectContaining({ id: 5, attachment: expect.objectContaining({ version: 2 }) }),
                );
                expect(wizardUnitComponent.autosaveState().kind).toBe('saved');
            });

            it('should keep a confirmed upload that waits behind another save when the details change', async () => {
                const firstResponse = new Subject<AttachmentVideoUnit>();
                const responseUnit = new AttachmentVideoUnit();
                responseUnit.attachment = { id: 8, link: 'attachments/slides-v2.pdf', version: 2 } as Attachment;
                updateSpy.mockReset();
                updateSpy.mockReturnValueOnce(firstResponse).mockReturnValue(of(responseUnit));
                const newFile = new File(['%PDF'], 'slides-v2.pdf', { type: 'application/pdf' });

                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ description: 'Week 1' }), immediate: true, valid: true });
                wizardUnitComponent.onAttachmentFileUploadRequested(fileFormData({ description: 'Week 1' }, newFile));
                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ description: 'Week 1 and 2' }, newFile), immediate: false, valid: true });
                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ name: '' }, newFile), immediate: false, valid: false });
                expect(updateSpy).toHaveBeenCalledOnce();

                firstResponse.next(new AttachmentVideoUnit());
                firstResponse.complete();

                expect(updateSpy).toHaveBeenCalledTimes(2);
                expect(updateSpy.mock.calls[1][3]!.file).toBeInstanceOf(File);
                expect(updateSpy.mock.calls[1][2]).toMatchObject({ attachmentUpdateIntent: AttachmentUpdateIntent.FILE_UPLOAD });
                expect(formMock.takeOverSavedFile).toHaveBeenCalledExactlyOnceWith('attachments/slides-v2.pdf', 2, newFile);
                expect(updateSpy.mock.calls[1][3]!.notificationText).toBeUndefined();
                // The form cannot be saved anymore, so the item says so instead of "saved".
                expect(wizardUnitComponent.autosaveState().kind).toBe('invalid');
            });

            it('should keep a confirmed video URL that waits behind another save when the details change', async () => {
                const firstResponse = new Subject<AttachmentVideoUnit>();
                const newSource = 'https://live.rbg.tum.de/w/new';
                updateSpy.mockReturnValueOnce(firstResponse).mockReturnValueOnce(savedResponse(newSource));

                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ description: 'Week 1' }), immediate: true, valid: true });
                wizardUnitComponent.onVideoSourceSaveRequested(fileFormData({ description: 'Week 1', videoSource: newSource }));
                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ description: 'Week 1', videoSource: newSource }), immediate: true, valid: true });
                firstResponse.next(Object.assign(new AttachmentVideoUnit(), { videoSource: 'https://live.rbg.tum.de/w/old' }));
                firstResponse.complete();

                expect(updateSpy).toHaveBeenCalledTimes(2);
                expect(updateSpy.mock.calls[1][2]).toMatchObject({ videoSource: newSource });
                expect(formMock.takeOverSavedVideoSource).toHaveBeenCalledExactlyOnceWith(newSource);
                expect(wizardUnitComponent.autosaveState().kind).toBe('saved');
            });

            it('should send a failed upload again only on Retry, not with later changes', async () => {
                const responseUnit = new AttachmentVideoUnit();
                responseUnit.attachment = { id: 8, link: 'attachments/slides-v2.pdf', version: 2 } as Attachment;
                updateSpy.mockReset();
                updateSpy.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 400, error: { title: 'The file is too big' } }))).mockReturnValue(of(responseUnit));
                const newFile = new File(['%PDF'], 'slides-v2.pdf', { type: 'application/pdf' });

                wizardUnitComponent.onAttachmentFileUploadRequested(fileFormData({}, newFile));
                expect(wizardUnitComponent.autosaveState()).toEqual({ kind: 'failed', reason: 'The file is too big' });
                expect(wizardUnitComponent.hasUnsavedContent()).toBe(true);

                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ description: 'Week 1' }, newFile), immediate: true, valid: true });
                wizardUnitComponent.onEditorFocusOut();
                expect(updateSpy).toHaveBeenCalledTimes(2);
                expect(updateSpy.mock.calls[1][3]!.file).toBeUndefined();
                expect(wizardUnitComponent.autosaveState().kind).toBe('failed');

                wizardUnitComponent.retryAutosave();
                expect(updateSpy).toHaveBeenCalledTimes(3);
                expect(updateSpy.mock.calls[2][3]!.file).toBeInstanceOf(File);
                expect(wizardUnitComponent.autosaveState().kind).toBe('saved');
                expect(wizardUnitComponent.hasUnsavedContent()).toBe(false);
            });

            it('should not send a failed upload once the user keeps the current file', () => {
                updateSpy.mockReset();
                updateSpy.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));

                wizardUnitComponent.onAttachmentFileUploadRequested(fileFormData({}, new File(['%PDF'], 'slides-v2.pdf', { type: 'application/pdf' })));
                wizardUnitComponent.onConfirmedContentWithdrawn('file');
                wizardUnitComponent.retryAutosave();
                wizardUnitComponent.saveAndCloseEditor();

                expect(updateSpy).toHaveBeenCalledOnce();
                expect(wizardUnitComponent.editingUnitId()).toBeUndefined();
            });

            it('should send a confirmed upload that waits with the newest details, also when they return to what runs', async () => {
                const running = new Subject<AttachmentVideoUnit>();
                updateSpy.mockReturnValueOnce(running);
                const newFile = new File(['%PDF'], 'slides-v2.pdf', { type: 'application/pdf' });

                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ description: 'B' }), immediate: true, valid: true });
                wizardUnitComponent.onAttachmentFileUploadRequested(fileFormData({ description: 'C' }, newFile));
                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ description: 'B' }, newFile), immediate: true, valid: true });
                running.next(new AttachmentVideoUnit());
                running.complete();

                // The upload carries the details, so they need no request of their own.
                expect(updateSpy).toHaveBeenCalledTimes(2);
                expect(updateSpy.mock.calls[1][3]!.file).toBeInstanceOf(File);
                expect(updateSpy.mock.calls[1][2]).toMatchObject({ description: 'B' });
                expect(wizardUnitComponent.autosaveState().kind).toBe('saved');
            });

            it('should send a retried upload with the details saved meanwhile, not with those of the confirmation', async () => {
                const responseUnit = new AttachmentVideoUnit();
                responseUnit.attachment = { id: 8, link: 'attachments/slides-v2.pdf', version: 2 } as Attachment;
                updateSpy.mockReset();
                updateSpy.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 }))).mockReturnValue(of(responseUnit));
                const newFile = new File(['%PDF'], 'slides-v2.pdf', { type: 'application/pdf' });

                wizardUnitComponent.onAttachmentFileUploadRequested(fileFormData({ description: 'Week 1' }, newFile));
                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ description: 'Week 1 and 2' }, newFile), immediate: true, valid: true });
                expect(updateSpy).toHaveBeenCalledTimes(2);

                wizardUnitComponent.retryAutosave();

                expect(updateSpy).toHaveBeenCalledTimes(3);
                expect(updateSpy.mock.calls[2][3]!.file).toBeInstanceOf(File);
                expect(updateSpy.mock.calls[2][2]).toMatchObject({
                    description: 'Week 1 and 2',
                    attachmentUpdateIntent: AttachmentUpdateIntent.FILE_UPLOAD,
                });
            });

            it('should still save a change of the details that waited behind an upload that failed', async () => {
                const running = new Subject<AttachmentVideoUnit>();
                updateSpy.mockReset();
                updateSpy
                    .mockReturnValueOnce(running)
                    .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 400, error: { title: 'The file is too big' } })))
                    .mockReturnValue(of(new AttachmentVideoUnit()));
                const newFile = new File(['%PDF'], 'slides-v2.pdf', { type: 'application/pdf' });

                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ description: 'Week 1' }), immediate: true, valid: true });
                wizardUnitComponent.onAttachmentFileUploadRequested(fileFormData({ description: 'Week 1' }, newFile));
                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ description: 'Week 1 and 2' }, newFile), immediate: true, valid: true });
                running.next(new AttachmentVideoUnit());
                running.complete();

                expect(updateSpy).toHaveBeenCalledTimes(3);
                expect(updateSpy.mock.calls[2][3]!.file).toBeUndefined();
                expect(updateSpy.mock.calls[2][2]).toMatchObject({ description: 'Week 1 and 2' });
                // Only the file waits for Retry.
                expect(wizardUnitComponent.autosaveState()).toEqual({ kind: 'failed', reason: 'The file is too big' });
                expect(wizardUnitComponent.isSaving()).toBe(false);
            });

            it('should tell the form which confirmed file is being sent, which cannot be taken back anymore', () => {
                const running = new Subject<AttachmentVideoUnit>();
                updateSpy.mockReturnValueOnce(running);

                wizardUnitComponent.onAttachmentFileUploadRequested(fileFormData({}, new File(['%PDF'], 'slides-v2.pdf', { type: 'application/pdf' })));
                expect(wizardUnitComponent.savingConfirmed()).toBe('file');

                running.next(new AttachmentVideoUnit());
                running.complete();
                expect(wizardUnitComponent.savingConfirmed()).toBeUndefined();
            });

            it('should keep the item open with a hint while a new video URL was neither confirmed nor discarded', () => {
                formMock.hasUnconfirmedContent.mockReturnValue(true);
                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ description: 'Week 1' }), immediate: false, valid: true });

                wizardUnitComponent.saveAndCloseEditor();
                wizardUnitComponent.onCreateLectureUnit(LectureUnitType.TEXT);

                expect(wizardUnitComponent.editingUnitId()).toBe(5);
                expect(wizardUnitComponent.isTextUnitFormOpen()).toBe(false);
                expect(wizardUnitComponent.showsUnconfirmedContentHint()).toBe(true);
                // What can be saved is saved anyway.
                expect(updateSpy).toHaveBeenCalledOnce();
            });

            it('should hold a file that waits behind a change of the details that failed for Retry, not count it as being saved', () => {
                const running = new Subject<AttachmentVideoUnit>();
                updateSpy.mockReset();
                updateSpy.mockReturnValueOnce(running).mockReturnValue(of(savedFileUnit()));
                const newFile = new File(['%PDF'], 'slides-v2.pdf', { type: 'application/pdf' });

                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ description: 'Week 1' }), immediate: true, valid: true });
                wizardUnitComponent.onAttachmentFileUploadRequested(fileFormData({ description: 'Week 1' }, newFile));
                running.error(new HttpErrorResponse({ status: 400, error: { title: 'The description is too long' } }));

                expect(updateSpy).toHaveBeenCalledOnce();
                expect(wizardUnitComponent.hasUnsavedContent()).toBe(true);
                // Leaving does not claim that the file is still being saved.
                expect(wizardUnitComponent.isSavingContent()).toBe(false);

                wizardUnitComponent.retryAutosave();
                expect(updateSpy.mock.calls[1][3]!.file).toBeInstanceOf(File);
            });

            it('should keep the item open on Done when another video URL was typed while the confirmed one was saved', () => {
                const running = new Subject<AttachmentVideoUnit>();
                updateSpy.mockReset();
                updateSpy.mockReturnValue(running);
                wizardUnitComponent.onVideoSourceSaveRequested(fileFormData({ videoSource: 'https://live.rbg.tum.de/w/first' }));

                wizardUnitComponent.saveAndCloseEditor();
                expect(wizardUnitComponent.editingUnitId()).toBe(5);
                formMock.hasUnconfirmedContent.mockReturnValue(true);
                const savedUnit = savedFileUnit();
                savedUnit.videoSource = 'https://live.rbg.tum.de/w/first';
                running.next(savedUnit);
                running.complete();

                expect(formMock.takeOverSavedVideoSource).toHaveBeenCalledExactlyOnceWith('https://live.rbg.tum.de/w/first');
                expect(wizardUnitComponent.editingUnitId()).toBe(5);
                expect(wizardUnitComponent.showsUnconfirmedContentHint()).toBe(true);
            });

            it('should ask before a new video URL that was not confirmed is left', () => {
                formMock.hasUnconfirmedContent.mockReturnValue(true);
                wizardUnitComponent.startEditLectureUnit(savedFileUnit());

                expect(wizardUnitComponent.hasUnsavedContent()).toBe(true);
            });

            it('should not upload an empty file', async () => {
                wizardUnitComponent.onAttachmentFileUploadRequested(fileFormData({}, new File([], 'empty.pdf', { type: 'application/pdf' })));

                expect(updateSpy.mock.calls[0][3]!.file).toBeUndefined();
                expect(updateSpy.mock.calls[0][2]).toMatchObject({ attachmentUpdateIntent: AttachmentUpdateIntent.NO_FILE_CHANGE });
            });

            it('should save a confirmed video URL and let the form take it over', async () => {
                updateSpy.mockReturnValueOnce(savedResponse('https://live.rbg.tum.de/w/new'));
                wizardUnitComponent.onVideoSourceSaveRequested(fileFormData({ videoSource: 'https://live.rbg.tum.de/w/new' }));

                expect(updateSpy.mock.calls[0][3]!.file).toBeUndefined();
                expect(updateSpy.mock.calls[0][2]).toMatchObject({
                    videoSource: 'https://live.rbg.tum.de/w/new',
                    attachmentUpdateIntent: AttachmentUpdateIntent.NO_FILE_CHANGE,
                });
                expect(formMock.takeOverSavedVideoSource).toHaveBeenCalledExactlyOnceWith('https://live.rbg.tum.de/w/new');
                expect(formMock.takeOverSavedFile).not.toHaveBeenCalled();
            });
            it('should keep a video URL the server did not save because another editor changed the link, and save the next one against that link', async () => {
                const warningSpy = vi.spyOn(TestBed.inject(AlertService), 'warning');
                // Another editor saved .../other after this form was loaded with .../old, so the server keeps .../other.
                updateSpy.mockReturnValueOnce(savedResponse('https://live.rbg.tum.de/w/other'));

                wizardUnitComponent.onVideoSourceSaveRequested(fileFormData({ videoSource: 'https://live.rbg.tum.de/w/new' }));

                expect(formMock.takeOverSavedVideoSource).toHaveBeenCalledExactlyOnceWith('https://live.rbg.tum.de/w/other');
                expect(warningSpy).toHaveBeenCalledWith('artemisApp.lecture.unitEditor.videoSourceChangedMeanwhile');
                expect((wizardUnitComponent.editingUnit() as AttachmentVideoUnit).videoSource).toBe('https://live.rbg.tum.de/w/other');

                updateSpy.mockReturnValueOnce(savedResponse('https://live.rbg.tum.de/w/new'));
                wizardUnitComponent.onVideoSourceSaveRequested(fileFormData({ videoSource: 'https://live.rbg.tum.de/w/new' }));

                expect(updateSpy.mock.calls[1][2]).toMatchObject({
                    videoSource: 'https://live.rbg.tum.de/w/new',
                    loadedVideoSource: 'https://live.rbg.tum.de/w/other',
                });
            });

            it('should show a video URL another editor saved when a change of the details is saved, and send the next link against it', async () => {
                // Another editor saved .../other; this editor's name change comes back with it.
                updateSpy.mockReturnValueOnce(savedResponse('https://live.rbg.tum.de/w/other'));

                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ name: 'Slides week 1' }), immediate: true, valid: true });

                expect(formMock.applyServerVideoSource).toHaveBeenCalledExactlyOnceWith('https://live.rbg.tum.de/w/other');

                updateSpy.mockReturnValueOnce(savedResponse('https://live.rbg.tum.de/w/new'));
                wizardUnitComponent.onVideoSourceSaveRequested(fileFormData({ name: 'Slides week 1', videoSource: 'https://live.rbg.tum.de/w/new' }));

                expect(updateSpy.mock.calls[1][2]).toMatchObject({ loadedVideoSource: 'https://live.rbg.tum.de/w/other' });
                expect(formMock.applyServerVideoSource).toHaveBeenCalledOnce();
            });

            it('should count a failed upload and a running change of the details at once', () => {
                const running = new Subject<AttachmentVideoUnit>();
                const detailsSave = new Subject<AttachmentVideoUnit>();
                updateSpy.mockReset();
                updateSpy
                    .mockReturnValueOnce(running)
                    .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 400, error: { title: 'The file is too big' } })))
                    .mockReturnValueOnce(detailsSave);
                const newFile = new File(['%PDF'], 'slides-v2.pdf', { type: 'application/pdf' });

                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ description: 'Week 1' }), immediate: true, valid: true });
                wizardUnitComponent.onAttachmentFileUploadRequested(fileFormData({ description: 'Week 1' }, newFile));
                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ description: 'Week 1 and 2' }, newFile), immediate: true, valid: true });
                running.next(new AttachmentVideoUnit());
                running.complete();

                expect(updateSpy).toHaveBeenCalledTimes(3);
                expect(wizardUnitComponent.hasUnsavedContent()).toBe(true);
                expect(wizardUnitComponent.isSavingContent()).toBe(true);

                detailsSave.next(new AttachmentVideoUnit());
                detailsSave.complete();
                expect(wizardUnitComponent.hasUnsavedContent()).toBe(true);
                expect(wizardUnitComponent.isSavingContent()).toBe(false);
            });

            it('should upload a file chosen while the details cannot be saved with the details saved last', async () => {
                const newFile = new File(['%PDF'], 'slides-v2.pdf', { type: 'application/pdf' });

                wizardUnitComponent.onAttachmentVideoUnitChanged({ data: fileFormData({ name: '' }), immediate: true, valid: false });
                wizardUnitComponent.onAttachmentFileUploadRequested(fileFormData({ name: '' }, newFile));

                expect(updateSpy).toHaveBeenCalledOnce();
                expect(updateSpy.mock.calls[0][3]!.file).toBeInstanceOf(File);
                expect(updateSpy.mock.calls[0][2]).toMatchObject({
                    name: 'Slides',
                    attachmentUpdateIntent: AttachmentUpdateIntent.FILE_UPLOAD,
                });
            });
        });
    });
});
