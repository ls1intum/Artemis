import { Component, DestroyRef, ElementRef, Injector, OnInit, afterNextRender, computed, inject, input, linkedSignal, signal, viewChild } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { RecordingRecoveryScope, TumLiveSaveRecoveryComponent } from './tum-live-upload/tum-live-save-recovery.component';
import { RecordingRedirect, confirmRecordingLeave, createOutcomeIsUnknown, injectRecordingAvailability, unknownCreateDetail } from './tum-live-upload/tum-live-creation';
import { TumLiveUploadComponent } from 'app/lecture/manage/lecture-units/tum-live-upload/tum-live-upload.component';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { NgTemplateOutlet } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faFileArrowUp } from '@fortawesome/free-solid-svg-icons/faFileArrowUp';
import { faScissors } from '@fortawesome/free-solid-svg-icons/faScissors';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { Lecture } from 'app/lecture/shared/entities/lecture.model';
import { TextUnit } from 'app/lecture/shared/entities/lecture-unit/textUnit.model';
import { OnlineUnit } from 'app/lecture/shared/entities/lecture-unit/onlineUnit.model';
import { AttachmentUpdateIntent, AttachmentVideoUnit } from 'app/lecture/shared/entities/lecture-unit/attachmentVideoUnit.model';
import { TextUnitFormComponent, TextUnitFormData } from 'app/lecture/manage/lecture-units/text-unit-form/text-unit-form.component';
import { OnlineUnitFormComponent, OnlineUnitFormData } from 'app/lecture/manage/lecture-units/online-unit-form/online-unit-form.component';
import {
    AttachmentVideoUnitFormComponent,
    AttachmentVideoUnitFormData,
    ConfirmedContent,
} from 'app/lecture/manage/lecture-units/attachment-video-unit-form/attachment-video-unit-form.component';
import { LectureUnit, LectureUnitType } from 'app/lecture/shared/entities/lecture-unit/lectureUnit.model';
import { onError } from 'app/foundation/util/global.utils';
import { Attachment, AttachmentType } from 'app/lecture/shared/entities/attachment.model';
import { cloneWith, deepClone } from 'app/foundation/util/deep-clone.util';
import { LectureUnitManagementComponent } from 'app/lecture/manage/lecture-units/management/lecture-unit-management.component';
import { TextUnitApi } from 'app/openapi/api/text-unit-api';
import { OnlineUnitApi } from 'app/openapi/api/online-unit-api';
import { toLectureUnitRequest } from 'app/lecture/shared/util/generated-lecture.util';
import { AlertService } from 'app/foundation/service/alert.service';
import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { AttachmentVideoUnitService, withFileName } from 'app/lecture/manage/lecture-units/services/attachment-video-unit.service';
import dayjs from 'dayjs/esm';
import { ActivatedRoute, Params, Router } from '@angular/router';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { UnitCreationCardComponent } from 'app/lecture/manage/lecture-units/unit-creation-card/unit-creation-card.component';
import { CreateExerciseUnitComponent } from 'app/lecture/manage/lecture-units/create-exercise-unit/create-exercise-unit.component';
import { finalize, map } from 'rxjs/operators';
import { Observable, Subscription, defer, of, tap } from 'rxjs';
import { PdfDropZoneComponent } from '../pdf-drop-zone/pdf-drop-zone.component';
import { CompetencyLectureUnitLink } from 'app/atlas/shared/entities/competency.model';
import { UnitFormChange } from 'app/lecture/manage/lecture-units/unit-form-change.model';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { isSingleLineField } from 'app/lecture/manage/single-line-field.util';

/** How long typing has to pause before an item that is edited in place is saved. */
export const AUTOSAVE_DELAY_MS = 1500;

/** The state of saving the item that is edited in place, which its form shows. */
export type UnitAutosaveState =
    | { kind: 'idle' }
    /** A change waits for the pause after typing, or its request runs. */
    | { kind: 'saving' }
    | { kind: 'saved'; at: dayjs.Dayjs }
    /** The form cannot be saved as it is; the change is kept until the form is corrected. */
    | { kind: 'invalid' }
    /** The server did not take the change; it is kept for a retry. */
    | { kind: 'failed'; reason?: string };

/** A file or video link the user confirmed, which a later change of the details never replaces and the form takes over once it is saved. */
interface ConfirmedUnitSave {
    confirmed: ConfirmedContent;
    /** The form when the user confirmed; its file or video link is sent, with the details that are newest when the request starts. */
    data: AttachmentVideoUnitFormData;
}

interface PendingUnitSave {
    /** The details of the item the request sends, compared with what was sent last, so an unchanged state sends nothing. */
    key: string;
    request: () => Observable<LectureUnit>;
    confirmed?: ConfirmedUnitSave;
}

/** A confirmed save that failed; it is sent again only on Retry or Done, not with every later change. */
interface HeldUnitSave {
    save: ConfirmedUnitSave;
    reason?: string;
}

/** The save requests of an item edited in place show their failure in the item, not in an alert. */
const AUTOSAVE_REQUEST_CONTEXT = () => new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true);

@Component({
    selector: 'jhi-lecture-update-units',
    templateUrl: './lecture-units.component.html',
    styleUrl: './lecture-units.component.css',
    // Enter is handled on the host: the form of the item that is edited in place is no control itself, so it takes no key handlers.
    host: { '(keydown.enter)': 'onEditorEnter($event)' },
    imports: [
        TranslateDirective,
        LectureUnitManagementComponent,
        UnitCreationCardComponent,
        TextUnitFormComponent,
        OnlineUnitFormComponent,
        AttachmentVideoUnitFormComponent,
        TumLiveUploadComponent,
        TumLiveSaveRecoveryComponent,
        CreateExerciseUnitComponent,
        PdfDropZoneComponent,
        NgTemplateOutlet,
        FormsModule,
        FaIconComponent,
        TumAetUiButtonDirective,
        TumAetUiFormFieldComponent,
        TumAetUiMessageComponent,
        TumAetUiSelectComponent,
        ArtemisTranslatePipe,
        ArtemisDatePipe,
    ],
})
export class LectureUpdateUnitsComponent implements OnInit {
    protected activatedRoute = inject(ActivatedRoute);
    protected alertService = inject(AlertService);
    protected textUnitApi = inject(TextUnitApi);
    protected onlineUnitApi = inject(OnlineUnitApi);
    protected attachmentVideoUnitService = inject(AttachmentVideoUnitService);
    private readonly router = inject(Router);
    private readonly destroyRef = inject(DestroyRef);
    private readonly injector = inject(Injector);
    private readonly confirmation = inject(TumAetUiConfirmationService);
    private readonly translate = inject(TranslateService);
    private readonly recordingRedirect = new RecordingRedirect();

    protected readonly faScissors = faScissors;
    protected readonly faSpinner = faSpinner;
    protected readonly faCheck = faCheck;
    protected readonly faTriangleExclamation = faTriangleExclamation;
    protected readonly faFileArrowUp = faFileArrowUp;

    lecture = input.required<Lecture>();

    unitManagementComponent = viewChild(LectureUnitManagementComponent);
    editFormContainer = viewChild<ElementRef<HTMLElement>>('editFormContainer');
    private readonly inPlaceEditor = viewChild<ElementRef<HTMLElement>>('inPlaceEditor');
    private readonly otherPdfInput = viewChild<ElementRef<HTMLInputElement>>('otherPdfInput');

    textUnitForm = viewChild(TextUnitFormComponent);
    onlineUnitForm = viewChild(OnlineUnitFormComponent);
    attachmentVideoUnitForm = viewChild(AttachmentVideoUnitFormComponent);
    private readonly exerciseUnitForm = viewChild(CreateExerciseUnitComponent);
    isUnitConfigurationValid = computed(() => {
        // The form of a new item is no mistake of the user while it is still empty.
        if (this.isCreationFormOpen() && !this.hasUnsavedNewItem()) {
            return true;
        }
        return (
            (this.textUnitForm()?.isFormValid() || !this.isTextUnitFormOpen()) &&
            (this.onlineUnitForm()?.isFormValid() || !this.isOnlineUnitFormOpen()) &&
            (this.attachmentVideoUnitForm()?.isFormValid() || !this.isAttachmentVideoUnitFormOpen())
        );
    });

    /** Whether the open form belongs to an existing item, which is edited in place, rather than to a new one. */
    isEditingLectureUnit = signal(false);
    isTextUnitFormOpen = signal<boolean>(false);
    isExerciseUnitFormOpen = signal<boolean>(false);
    isOnlineUnitFormOpen = signal<boolean>(false);
    isAttachmentVideoUnitFormOpen = signal<boolean>(false);
    isUploadingPdfs = signal<boolean>(false);
    protected readonly upload = viewChild(TumLiveUploadComponent);
    protected readonly recordingSaving = signal(false);
    protected readonly recordingRecovery = signal<RecordingRecoveryScope | undefined>(undefined);
    protected readonly initialRecording = signal<File | undefined>(undefined);
    protected readonly recordingAvailable = injectRecordingAvailability(
        computed(() => (this.isAttachmentVideoUnitFormOpen() && !this.isEditingLectureUnit() ? this.lecture().course?.id : undefined)),
    );
    private recordingRequest?: Subscription;

    readonly recordingWorkActive = computed(() => this.recordingSaving() || !!this.upload()?.transferring());

    confirmLeavingRecording(): Observable<boolean> {
        const current = this.upload();
        if (!this.recordingWorkActive()) {
            return of(true);
        }
        const phase = this.recordingSaving() ? 'saving' : current?.transferProgress() === 100 ? 'sent' : 'sending';
        return confirmRecordingLeave(this.confirmation, this.translate, phase).pipe(
            tap((leave) => {
                if (leave) {
                    if (this.recordingSaving()) {
                        this.markRecordingSaveUnknown();
                        this.recordingRequest?.unsubscribe();
                    }
                    if (current?.transferring()) {
                        current.cancel();
                    }
                }
            }),
        );
    }

    /** Opens the exact unit created by the new lecture form, or the picker after a recovery without a unit yet. */
    openRecordingUnit(unitId?: number, file?: File, savedUnit?: AttachmentVideoUnit): void {
        if (unitId === undefined) {
            this.openCreationForm(LectureUnitType.ATTACHMENT_VIDEO);
            return;
        }
        const unit = savedUnit?.id === unitId ? of(savedUnit) : this.attachmentVideoUnitService.findById(unitId, this.lecture().id!);
        unit.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
            next: (unit) => this.openEditor(unit, file),
            error: (error: HttpErrorResponse) => onError(this.alertService, error),
        });
    }

    private markRecordingSaveUnknown(error?: unknown): void {
        const lecture = this.lecture();
        this.recordingRecovery.set({ courseId: lecture.course!.id!, lectureId: lecture.id!, detail: unknownCreateDetail(error) });
    }
    /** How many items the creation form sends right now; the form can be submitted again while a request runs. */
    private readonly creatingUnits = signal(0);
    readonly isCreatingUnit = computed(() => this.creatingUnits() > 0);

    /** The content of the lecture as the list shows it. */
    readonly lectureUnits = signal<LectureUnit[]>([]);
    /** The content items that hold a PDF, which Artemis can split into one item per section. */
    readonly pdfUnits = computed(() =>
        this.lectureUnits().filter(
            (unit): unit is AttachmentVideoUnit =>
                unit.type === LectureUnitType.ATTACHMENT_VIDEO && !!(unit as AttachmentVideoUnit).attachment?.link?.toLowerCase().endsWith('.pdf'),
        ),
    );
    /** The PDF to split: the only one when there is one, the chosen one while it still exists. */
    readonly selectedSplitUnitId = linkedSignal<AttachmentVideoUnit[], number | undefined>({
        source: this.pdfUnits,
        computation: (units, previous) => {
            if (previous?.value !== undefined && units.some((unit) => unit.id === previous.value)) {
                return previous.value;
            }
            return units.length === 1 ? units[0].id : undefined;
        },
    });
    readonly selectedSplitUnit = computed(() => this.pdfUnits().find((unit) => unit.id === this.selectedSplitUnitId()));
    readonly isPreparingSplit = signal(false);

    textUnitFormData = signal<TextUnitFormData | undefined>(undefined);
    onlineUnitFormData = signal<OnlineUnitFormData | undefined>(undefined);
    attachmentVideoUnitFormData = signal<AttachmentVideoUnitFormData | undefined>(undefined);

    /** The item that is edited in place; its form sits right below it in the list and saves itself. */
    readonly editingUnit = signal<LectureUnit | undefined>(undefined);
    readonly editingUnitId = computed(() => this.editingUnit()?.id);
    /** The newest change of the details, which replaces an older one that was not sent yet. */
    private readonly pendingDetails = signal<PendingUnitSave | undefined>(undefined);
    /** Confirmed files and video links in the order they were confirmed; they are sent before the details. */
    private readonly pendingConfirmed = signal<ConfirmedUnitSave[]>([]);
    private readonly heldConfirmed = signal<HeldUnitSave[]>([]);
    /** The save that runs and its item; a save of an item that was deleted meanwhile does not count for the item opened next. */
    private readonly inFlight = signal<{ unitId?: number; confirmed?: ConfirmedContent } | undefined>(undefined);
    private readonly isSaveInFlight = computed(() => this.inFlight()?.unitId !== undefined && this.inFlight()?.unitId === this.editingUnitId());
    /** The confirmed file or video link whose request runs, which the form can no longer take back. */
    readonly savingConfirmed = computed(() => (this.isSaveInFlight() ? this.inFlight()?.confirmed : undefined));
    /** Whether the form reported last that it cannot be saved as it is. */
    private readonly isFormInvalid = signal(false);
    /** Set when Done, opening another item or adding one waited for a new video link that the user did not confirm or discard. */
    private readonly isCloseBlocked = signal(false);
    readonly showsUnconfirmedContentHint = computed(() => this.isCloseBlocked() && !!this.attachmentVideoUnitForm()?.hasUnconfirmedContent());
    /** A failed save of the details, which the next change or Retry sends again. */
    private readonly saveFailure = signal<{ reason?: string } | undefined>(undefined);
    private readonly lastSavedAt = signal<dayjs.Dayjs | undefined>(undefined);
    readonly autosaveState = computed<UnitAutosaveState>(() => {
        const failure = this.saveFailure() ?? this.heldConfirmed()[0];
        if (failure) {
            return { kind: 'failed', reason: failure.reason };
        }
        if (this.isSaving()) {
            return { kind: 'saving' };
        }
        if (this.isFormInvalid()) {
            return { kind: 'invalid' };
        }
        const savedAt = this.lastSavedAt();
        return savedAt ? { kind: 'saved', at: savedAt } : { kind: 'idle' };
    });
    /** Whether a save of the item runs or waits. */
    readonly isSaving = computed(() => this.isSaveInFlight() || !!this.pendingDetails() || this.pendingConfirmed().length > 0);
    /** Whether the form of a new item is open, which the user saves with a button of its own. */
    readonly isCreationFormOpen = computed(() => this.isAnyUnitFormOpen() && !this.isEditingLectureUnit());
    /** Whether the form of a new item holds input that was neither added yet nor is being sent. */
    private readonly hasUnsavedNewItem = computed(
        () =>
            this.isCreationFormOpen() &&
            !this.isCreatingUnit() &&
            [this.textUnitForm(), this.onlineUnitForm(), this.attachmentVideoUnitForm(), this.exerciseUnitForm()].some((form) => form?.hasInput()),
    );
    /**
     * Whether leaving the page now would lose content: a new item that was not added yet, or a change of the item that is edited in place,
     * such as one that failed, a form that cannot be saved, or a new video link that was not confirmed. The user has to decide about it.
     */
    readonly hasUnsavedContent = computed(
        () =>
            this.hasUnsavedNewItem() ||
            !!this.saveFailure() ||
            this.heldConfirmed().length > 0 ||
            this.isFormInvalid() ||
            (this.isEditingLectureUnit() && !!this.attachmentVideoUnitForm()?.hasUnconfirmedContent()),
    );
    /**
     * Whether content is still being saved: a save of the item that is edited in place waits or runs, PDFs dropped on the page are uploaded,
     * or a creation form sends a new item. A change held for Retry after a failure does not count; {@link hasUnsavedContent} covers it.
     * This includes a file that waits behind a change of the details that failed, since Retry sends both. Both can be true at once, such as
     * a failed file upload while a change of the details is sent.
     */
    readonly isSavingContent = computed(
        () =>
            this.isSaveInFlight() ||
            ((this.pendingConfirmed().length > 0 || !!this.pendingDetails()) && !this.saveFailure()) ||
            this.isUploadingPdfs() ||
            this.isCreatingUnit() ||
            this.recordingWorkActive(),
    );
    /** Set once the page is left; a save that fails afterwards is reported in an alert, because the item is gone. */
    private isDestroyed = false;
    /** The details the server has. */
    private lastSavedKey?: string;
    /** The details sent last, which the server has or is about to have. */
    private lastRequestedKey?: string;
    /** The details whose save failed last; they wait for Retry instead of being sent again when the user leaves a field or the page. */
    private failedDetailsKey?: string;
    /** The newest details of the file item that can be saved, which a confirmed file or video link is sent with. */
    private latestAttachmentDetails?: AttachmentVideoUnitFormData;
    private autosaveTimer?: ReturnType<typeof setTimeout>;
    /** The query parameters of the link to this page: `createUnit` names the kind of a new item, `editUnit` the id of an item to edit. */
    private requestedForm?: Params;

    /** Runs once the item is saved, such as closing its form after Done. */
    private afterAutosave?: () => void;

    constructor() {
        // A change that waits for the pause after typing is sent when the user leaves the page; the save completes on its own.
        this.destroyRef.onDestroy(() => {
            this.isDestroyed = true;
            if (!this.saveFailure() && this.isSaving()) {
                this.flushAutosave();
            }
            this.clearAutosaveTimer();
        });
    }

    ngOnInit() {
        this.requestedForm = this.activatedRoute.snapshot.queryParams;
        const { id: lectureId, course } = this.lecture();
        if (course?.id !== undefined && lectureId !== undefined) {
            const recovery = this.recordingRedirect.recoverPendingSave(course.id, lectureId);
            if (recovery) {
                this.recordingRecovery.set(recovery);
                this.openCreationForm(LectureUnitType.ATTACHMENT_VIDEO);
            }
        }
    }

    /**
     * Takes over the content as the list shows it. When the item that is edited in place was deleted, its form closes.
     * @param lectureUnits the content of the lecture
     */
    onLectureUnitsChange(lectureUnits: LectureUnit[]): void {
        const editingUnitId = this.editingUnitId();
        // An item that was just added may not be in the list yet; only an item that left the list was deleted.
        const wasListed = editingUnitId !== undefined && this.lectureUnits().some((unit) => unit.id === editingUnitId);
        this.lectureUnits.set(lectureUnits);
        if (wasListed && !lectureUnits.some((unit) => unit.id === editingUnitId)) {
            this.closeEditor();
        }
        this.openRequestedForm();
    }

    /** Opens the form the link to this page asks for, once the list is loaded, so the form keeps its place on the page. */
    private openRequestedForm(): void {
        if (!this.requestedForm || !this.unitManagementComponent()?.lecture()) {
            return;
        }
        const { createUnit, editUnit } = this.requestedForm;
        this.requestedForm = undefined;
        const unitToEdit = this.lectureUnits().find((unit) => unit.id === Number(editUnit));
        if (unitToEdit) {
            this.startEditLectureUnit(unitToEdit);
        } else if (createUnit) {
            this.onCreateLectureUnit(createUnit);
            // The form starts at the top of the page, since the list of exercises grows once it is loaded.
            setTimeout(() => this.editFormContainer()?.nativeElement.scrollIntoView({ behavior: 'smooth', block: 'start' }), 100);
        }
    }

    /**
     * Opens the form of a new item of the given kind. An item that is edited in place is saved and closed first, and input of another new
     * item is only discarded when the user agrees.
     * @param type the kind of item to create
     */
    onCreateLectureUnit(type: LectureUnitType) {
        if (this.recordingSaving()) {
            return;
        }
        if (this.editingUnit()) {
            this.saveAndCloseEditor(() => this.openCreationForm(type));
            return;
        }
        const isAlreadyOpen = {
            [LectureUnitType.TEXT]: this.isTextUnitFormOpen(),
            [LectureUnitType.EXERCISE]: this.isExerciseUnitFormOpen(),
            [LectureUnitType.ONLINE]: this.isOnlineUnitFormOpen(),
            [LectureUnitType.ATTACHMENT_VIDEO]: this.isAttachmentVideoUnitFormOpen(),
        };
        if (!isAlreadyOpen[type]) {
            this.afterDiscardingNewItem(() => this.openCreationForm(type));
        }
    }

    /** Runs the action that closes the form of a new item; when the form holds input, the user is asked first. */
    private afterDiscardingNewItem(action: () => void): void {
        if (this.isCreationFormOpen()) {
            this.textUnitForm()?.flushPendingEdits();
        }
        if (!this.hasUnsavedNewItem()) {
            action();
            return;
        }
        this.confirmation.confirm({
            header: this.translate.instant('artemisApp.lecture.discardNewItemModal.title'),
            message: this.translate.instant('artemisApp.lecture.discardNewItemModal.message'),
            icon: faTriangleExclamation,
            acceptLabel: this.translate.instant('artemisApp.lecture.discardNewItemModal.discard'),
            acceptSeverity: 'danger',
            rejectLabel: this.translate.instant('artemisApp.lecture.dismissChangesModal.keepEditing'),
            accept: action,
        });
    }

    private openCreationForm(type: LectureUnitType) {
        this.onCloseLectureUnitForms();
        switch (type) {
            case LectureUnitType.TEXT:
                this.isTextUnitFormOpen.set(true);
                break;
            case LectureUnitType.EXERCISE:
                this.isExerciseUnitFormOpen.set(true);
                break;
            case LectureUnitType.ONLINE:
                this.isOnlineUnitFormOpen.set(true);
                break;
            case LectureUnitType.ATTACHMENT_VIDEO:
                this.isAttachmentVideoUnitFormOpen.set(true);
                break;
        }
    }

    isAnyUnitFormOpen = computed(() => {
        return this.isTextUnitFormOpen() || this.isOnlineUnitFormOpen() || this.isAttachmentVideoUnitFormOpen() || this.isExerciseUnitFormOpen();
    });

    onCloseLectureUnitForms() {
        if (this.recordingSaving()) {
            return;
        }
        this.initialRecording.set(undefined);
        this.isTextUnitFormOpen.set(false);
        this.isOnlineUnitFormOpen.set(false);
        this.isAttachmentVideoUnitFormOpen.set(false);
        this.isExerciseUnitFormOpen.set(false);
        this.isEditingLectureUnit.set(false);
    }

    createTextUnit(formData: TextUnitFormData) {
        if (!formData?.name) {
            return;
        }
        const textUnit = new TextUnit();
        textUnit.name = formData.name;
        textUnit.releaseDate = formData.releaseDate;
        textUnit.content = formData.content;
        textUnit.competencyLinks = formData.competencyLinks;

        this.trackCreation(this.textUnitApi.createTextUnit(this.lecture().id!, toLectureUnitRequest(textUnit))).subscribe({
            next: () => this.onUnitCreated(),
            error: (res: HttpErrorResponse) => onError(this.alertService, res),
        });
    }

    createOnlineUnit(formData: OnlineUnitFormData) {
        if (!formData?.name || !formData?.source) {
            return;
        }
        const onlineUnit = new OnlineUnit();
        onlineUnit.name = formData.name || undefined;
        onlineUnit.releaseDate = formData.releaseDate || undefined;
        onlineUnit.description = formData.description || undefined;
        onlineUnit.source = formData.source || undefined;
        onlineUnit.competencyLinks = formData.competencyLinks || undefined;

        this.trackCreation(this.onlineUnitApi.createOnlineUnit(this.lecture().id!, toLectureUnitRequest(onlineUnit))).subscribe({
            next: () => this.onUnitCreated(),
            error: (res: HttpErrorResponse) => onError(this.alertService, res),
        });
    }

    createAttachmentVideoUnit(attachmentVideoUnitFormData: AttachmentVideoUnitFormData): void {
        const { description, name, releaseDate, videoSource, competencyLinks } = attachmentVideoUnitFormData.formProperties;
        const { file, fileName } = attachmentVideoUnitFormData.fileProperties;
        const recording = attachmentVideoUnitFormData.recording;
        const lecture = this.lecture();
        const courseId = lecture.course?.id;
        // A unit may start without a file and a video, so its video can be uploaded to TUM.Live once it exists.
        if (!name || this.recordingSaving() || this.recordingRecovery() || (recording && courseId === undefined)) {
            return;
        }

        const attachmentVideoUnit = new AttachmentVideoUnit();
        attachmentVideoUnit.name = name;
        attachmentVideoUnit.releaseDate = releaseDate || undefined;
        attachmentVideoUnit.description = description || undefined;
        attachmentVideoUnit.videoSource = recording ? undefined : videoSource || undefined;
        attachmentVideoUnit.competencyLinks = competencyLinks;

        const upload = !!file && !!fileName && file.size > 0;
        const lectureId = lecture.id!;
        if (recording) {
            this.recordingRedirect.checkpointPendingSave({ courseId: courseId!, lectureId });
            this.recordingSaving.set(true);
        }
        const request = this.attachmentVideoUnitService.create(
            lectureId,
            attachmentVideoUnit,
            upload ? this.attachmentForUpload(new Attachment(), name, releaseDate) : undefined,
            upload ? withFileName(file, fileName) : undefined,
        );
        const creation = this.trackCreation(request);
        // A regular PDF or link save continues after the editor closes. A recording create owns a browser file and ends with its editor.
        const subscription = (recording ? creation.pipe(takeUntilDestroyed(this.destroyRef)) : creation)
            .pipe(
                finalize(() => {
                    if (recording) {
                        this.recordingSaving.set(false);
                    }
                }),
            )
            .subscribe({
                next: (created) => {
                    if (!recording) {
                        this.onUnitCreated();
                        return;
                    }
                    this.recordingSaving.set(false);
                    if (created.id === undefined) {
                        this.markRecordingSaveUnknown();
                        return;
                    }
                    this.recordingRedirect.checkpoint();
                    this.openEditor(created, recording);
                    this.unitManagementComponent()?.loadData();
                },
                error: (res: HttpErrorResponse | Error) => {
                    if (recording) {
                        if (createOutcomeIsUnknown(res)) {
                            this.markRecordingSaveUnknown(res);
                            return;
                        }
                        this.recordingRedirect.checkpoint();
                    }
                    if (res instanceof Error) {
                        this.alertService.error(res.message);
                    } else if (res.error?.params === 'file' && res.error?.title) {
                        this.alertService.error(res.error.title);
                    } else {
                        onError(this.alertService, res);
                    }
                },
            });
        if (recording) {
            this.recordingRequest = subscription;
        }
    }

    /** Counts the request of a new item as content that is still being saved until it completes or fails, also after its form closed. */
    protected readonly trackCreation = <T>(request: Observable<T>): Observable<T> => {
        return defer(() => {
            this.creatingUnits.update((count) => count + 1);
            return request.pipe(finalize(() => this.creatingUnits.update((count) => count - 1)));
        });
    };

    private onUnitCreated(): void {
        // A request that completes after the user opened an item keeps that item open.
        if (!this.isEditingLectureUnit()) {
            this.onCloseLectureUnitForms();
        }
        this.unitManagementComponent()?.loadData();
    }

    /** Called when all selected exercises were linked; the list is reloaded by {@link trackExerciseCreation}, also after the form closed. */
    onExerciseUnitCreated() {
        if (!this.isEditingLectureUnit()) {
            this.onCloseLectureUnitForms();
        }
    }

    /** Follows the create requests of the exercise form and reloads the list once they completed, also when the form was closed before. */
    protected readonly trackExerciseCreation = <T>(request: Observable<T>): Observable<T> =>
        this.trackCreation(request).pipe(finalize(() => this.unitManagementComponent()?.loadData()));

    /**
     * Scrolls to the edit form container
     */
    private scrollToEditForm(): void {
        const container = this.editFormContainer();
        if (container?.nativeElement) {
            container.nativeElement.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
        }
    }

    /**
     * Opens an item in place, right below it in the list. An item that is edited already is saved and closed first, so only one is open.
     * @param lectureUnit the item to edit
     */
    startEditLectureUnit(lectureUnit: LectureUnit) {
        if (this.recordingSaving()) {
            return;
        }
        const editingUnit = this.editingUnit();
        if (editingUnit?.id !== undefined && editingUnit.id === lectureUnit.id) {
            return;
        }
        if (editingUnit) {
            this.saveAndCloseEditor(() => this.openEditor(lectureUnit));
            return;
        }
        this.afterDiscardingNewItem(() => this.openEditor(lectureUnit));
    }

    private openEditor(lectureUnit: LectureUnit, recording?: File) {
        // Work on a copy, so the list shows the item as it was saved until a save succeeds.
        const unit = deepClone(lectureUnit);
        unit.lecture = new Lecture();
        unit.lecture.id = this.lecture().id;
        unit.lecture.course = this.lecture().course;

        this.onCloseLectureUnitForms();
        this.resetAutosave();
        this.editingUnit.set(unit);
        this.initialRecording.set(recording);
        this.isEditingLectureUnit.set(true);
        this.isTextUnitFormOpen.set(unit.type === LectureUnitType.TEXT);
        this.isExerciseUnitFormOpen.set(unit.type === LectureUnitType.EXERCISE);
        this.isOnlineUnitFormOpen.set(unit.type === LectureUnitType.ONLINE);
        this.isAttachmentVideoUnitFormOpen.set(unit.type === LectureUnitType.ATTACHMENT_VIDEO);

        switch (unit.type) {
            case LectureUnitType.TEXT: {
                const textUnit = unit as TextUnit;
                this.textUnitFormData.set({ name: textUnit.name, releaseDate: textUnit.releaseDate, content: textUnit.content, competencyLinks: textUnit.competencyLinks });
                this.lastSavedKey = this.textUnitSaveKey(this.textUnitFormData()!);
                this.lastRequestedKey = this.lastSavedKey;
                break;
            }
            case LectureUnitType.ONLINE: {
                const onlineUnit = unit as OnlineUnit;
                this.onlineUnitFormData.set({
                    name: onlineUnit.name,
                    description: onlineUnit.description,
                    releaseDate: onlineUnit.releaseDate,
                    source: onlineUnit.source,
                    competencyLinks: onlineUnit.competencyLinks,
                });
                this.lastSavedKey = this.onlineUnitSaveKey(this.onlineUnitFormData()!);
                this.lastRequestedKey = this.lastSavedKey;
                break;
            }
            case LectureUnitType.ATTACHMENT_VIDEO: {
                this.attachmentVideoUnitFormData.set(this.toAttachmentVideoUnitFormData(unit));
                this.latestAttachmentDetails = this.attachmentVideoUnitFormData();
                this.lastSavedKey = this.attachmentVideoUnitSaveKey(this.attachmentVideoUnitFormData()!);
                this.lastRequestedKey = this.lastSavedKey;
                break;
            }
        }

        // A recording handed to the uploader puts focus on its own progress. Otherwise continue typing in the editor's first field.
        if (!recording) {
            setTimeout(() => {
                if (this.editingUnitId() === unit.id) {
                    this.scrollToEditForm();
                    this.editFormContainer()?.nativeElement.querySelector<HTMLElement>('input:not([type="file"]), textarea')?.focus({ preventScroll: true });
                }
            }, 100);
        }
    }

    private toAttachmentVideoUnitFormData(unit: AttachmentVideoUnit): AttachmentVideoUnitFormData {
        return {
            formProperties: {
                name: unit.name,
                description: unit.description,
                releaseDate: unit.releaseDate,
                version: unit.attachment?.version,
                videoSource: unit.videoSource,
                competencyLinks: unit.competencyLinks,
            },
            fileProperties: {
                fileName: unit.attachment?.link,
            },
        };
    }

    /**
     * Saves the item that is edited in place at once and closes its form, as its Done button does. A form that cannot be saved
     * stays open with its message, so nothing typed is lost.
     * @param then runs after the form closed, such as opening the next item
     */
    saveAndCloseEditor(then?: () => void): void {
        if (this.upload()?.transferring()) {
            this.confirmLeavingRecording()
                .pipe(takeUntilDestroyed(this.destroyRef))
                .subscribe((leave) => {
                    if (leave) {
                        this.saveAndCloseEditor(then);
                    }
                });
            return;
        }
        const unitId = this.editingUnitId();
        const close = () => {
            this.closeEditor();
            if (then) {
                then();
            } else {
                this.focusEditButtonOf(unitId);
            }
        };
        // The markdown editor reports typing only after a short pause, which closing the form would cut off.
        this.textUnitForm()?.flushPendingEdits();
        if (this.isFormInvalid()) {
            return;
        }
        // A new video link is saved only on confirmation, so closing would drop it without asking; the rest is saved already.
        if (this.attachmentVideoUnitForm()?.hasUnconfirmedContent()) {
            this.isCloseBlocked.set(true);
            this.flushAutosave();
            return;
        }
        // Done is a retry of a file or confirmed link that failed.
        this.requeueHeldSaves();
        if (this.isSaving()) {
            // A video link typed while the confirmed one is saved keeps the form open once that save completes.
            this.afterAutosave = () => {
                if (this.attachmentVideoUnitForm()?.hasUnconfirmedContent()) {
                    this.isCloseBlocked.set(true);
                } else {
                    close();
                }
            };
            this.flushAutosave();
            return;
        }
        close();
    }

    /** Closes the item without the change that cannot be saved or failed to save; everything saved before stays. */
    discardUnsavedChange(): void {
        if (this.upload()?.transferring()) {
            this.confirmLeavingRecording()
                .pipe(takeUntilDestroyed(this.destroyRef))
                .subscribe((leave) => {
                    if (leave) {
                        this.discardUnsavedChange();
                    }
                });
            return;
        }
        const unitId = this.editingUnitId();
        this.closeEditor();
        this.focusEditButtonOf(unitId);
    }

    /** The form and the Done button of the item are gone once it closes, so the keyboard focus continues at its Edit button. */
    private focusEditButtonOf(unitId: number | undefined): void {
        if (unitId !== undefined) {
            afterNextRender(() => this.unitManagementComponent()?.focusEditButton(unitId), { injector: this.injector });
        }
    }

    private closeEditor(): void {
        this.resetAutosave();
        this.editingUnit.set(undefined);
        this.onCloseLectureUnitForms();
    }

    /** Forgets everything about saving the previous item; a request of it that still runs only updates the list when it completes. */
    private resetAutosave(): void {
        this.clearAutosaveTimer();
        this.pendingDetails.set(undefined);
        this.pendingConfirmed.set([]);
        this.heldConfirmed.set([]);
        this.isFormInvalid.set(false);
        this.isCloseBlocked.set(false);
        this.saveFailure.set(undefined);
        this.lastSavedAt.set(undefined);
        this.afterAutosave = undefined;
        this.latestAttachmentDetails = undefined;
    }

    onTextUnitChanged(change: UnitFormChange<TextUnitFormData>): void {
        this.queueDetails(change, { key: this.textUnitSaveKey(change.data), request: () => this.saveTextUnit(change.data) });
    }

    onOnlineUnitChanged(change: UnitFormChange<OnlineUnitFormData>): void {
        this.queueDetails(change, { key: this.onlineUnitSaveKey(change.data), request: () => this.saveOnlineUnit(change.data) });
    }

    onAttachmentVideoUnitChanged(change: UnitFormChange<AttachmentVideoUnitFormData>): void {
        if (change.valid) {
            this.latestAttachmentDetails = change.data;
        }
        this.queueDetails(change, {
            key: this.attachmentVideoUnitSaveKey(change.data),
            request: () => this.saveAttachmentVideoUnit(change.data, { withFile: false, withVideoSource: false }),
        });
    }

    /** Saves the file the user chose as the next version of the item, and notifies students if they asked for it. */
    onAttachmentFileUploadRequested(data: AttachmentVideoUnitFormData): void {
        this.queueConfirmed({ confirmed: 'file', data });
    }

    /** Saves the video link the user confirmed. */
    onVideoSourceSaveRequested(data: AttachmentVideoUnitFormData): void {
        this.queueConfirmed({ confirmed: 'videoSource', data });
    }

    /** Takes back a confirmed file or video link that waits or failed, because the user kept the current one or chose another. */
    onConfirmedContentWithdrawn(content: ConfirmedContent): void {
        this.pendingConfirmed.update((waiting) => waiting.filter((save) => save.confirmed !== content));
        this.heldConfirmed.update((held) => held.filter((failed) => failed.save.confirmed !== content));
    }

    /** Saves a waiting change as soon as the user leaves a field of the form, instead of after the pause. */
    onEditorFocusOut(): void {
        this.textUnitForm()?.flushPendingEdits();
        // A change whose save failed waits for Retry, so leaving its field, or the page, does not send it again unnoticed.
        if (!this.isFailedChangeWaiting()) {
            this.flushAutosave();
        }
    }

    /** Whether the change that waits is the one whose save failed, which only Retry sends again. */
    private isFailedChangeWaiting(): boolean {
        return !!this.saveFailure() && this.pendingDetails()?.key === this.failedDetailsKey;
    }

    /**
     * Before the page decides whether it can be left: reports text that the markdown editor still holds back and sends a change that waits for
     * the pause. A failed save is not sent again here, so leaving asks about it instead of retrying it silently.
     */
    flushBufferedEdits(): void {
        this.textUnitForm()?.flushPendingEdits();
        if (!this.saveFailure() && !this.heldConfirmed().length) {
            this.flushAutosave();
        }
    }

    /**
     * Enter in a single-line field saves a waiting change at once. The form of an item edited in place has no submit button, so the
     * browser does not submit it on Enter.
     * @param event the keydown event
     */
    onEditorEnter(event: Event): void {
        const inEditor = !!this.inPlaceEditor()?.nativeElement.contains(event.target as Node);
        if (inEditor && isSingleLineField(event.target) && !event.defaultPrevented) {
            this.onEditorFocusOut();
        }
    }

    /** Sends the change again after a failed save, including a confirmed file or link. */
    retryAutosave(): void {
        this.requeueHeldSaves();
        this.flushAutosave();
    }

    private requeueHeldSaves(): void {
        const held = this.heldConfirmed();
        if (held.length) {
            this.heldConfirmed.set([]);
            this.pendingConfirmed.update((waiting) => [...held.map((failed) => failed.save), ...waiting]);
        }
    }

    private queueDetails(change: UnitFormChange<unknown>, pending: PendingUnitSave): void {
        if (!this.editingUnit()) {
            return;
        }
        this.clearAutosaveTimer();
        this.isFormInvalid.set(!change.valid);
        // A change back to the details sent last needs no request. A confirmed save that waits sends the newest details anyway.
        if (!change.valid || pending.key === this.lastRequestedKey) {
            // An invalid form waits until it is corrected; a change back to what is sent needs no request, even while that request runs.
            this.pendingDetails.set(undefined);
            // No change of the details is left to retry.
            this.saveFailure.set(undefined);
            return;
        }
        this.pendingDetails.set(pending);
        if (this.isFailedChangeWaiting()) {
            // The form reported the change that failed again, such as text the markdown editor held back; it still waits for Retry.
            return;
        }
        if (change.immediate) {
            this.flushAutosave();
        } else {
            this.autosaveTimer = setTimeout(() => this.flushAutosave(), AUTOSAVE_DELAY_MS);
        }
    }

    private queueConfirmed(pending: ConfirmedUnitSave): void {
        if (!this.editingUnit()) {
            return;
        }
        // A file is uploaded as soon as it is chosen, also while the details cannot be saved; it is then sent with the newest valid details.
        if (!this.isFormInvalid()) {
            this.latestAttachmentDetails = pending.data;
        }
        // A newer confirmation of the same kind replaces one that waits or failed; a change of the details never does.
        this.heldConfirmed.update((held) => held.filter((failed) => failed.save.confirmed !== pending.confirmed));
        this.pendingConfirmed.update((waiting) => [...waiting.filter((save) => save.confirmed !== pending.confirmed), pending]);
        this.flushAutosave();
    }

    /** Sends the next waiting save, or runs what waits for the item to be saved when nothing is left. */
    private flushAutosave(): void {
        this.clearAutosaveTimer();
        // One save runs at a time; what waits is sent when it completes.
        if (this.isSaveInFlight()) {
            return;
        }
        const pending = this.takeNextSave();
        if (!pending) {
            const afterAutosave = this.afterAutosave;
            this.afterAutosave = undefined;
            // A form that became invalid meanwhile stays open, so the change is not dropped without asking.
            if (!this.isFormInvalid()) {
                afterAutosave?.();
            }
            return;
        }
        const unitId = this.editingUnitId();
        this.lastRequestedKey = pending.key;
        this.inFlight.set({ unitId, confirmed: pending.confirmed?.confirmed });
        this.saveFailure.set(undefined);
        const requestDone = () => {
            if (this.inFlight()?.unitId === unitId) {
                this.inFlight.set(undefined);
            }
        };
        const videoSourceEpoch = this.videoSourceEpoch;
        // Not tied to the page: a save that already runs completes even when the user leaves.
        pending.request().subscribe({
            next: (sentUnit) => {
                requestDone();
                // A TUM.Live video attached while the save ran is newer than the link the save sent; the next save must send it, not the old one.
                const editing = this.editingUnit() as AttachmentVideoUnit;
                const attachedMeanwhile = videoSourceEpoch !== this.videoSourceEpoch && editing?.id === sentUnit.id;
                const savedUnit = attachedMeanwhile && editing ? cloneWith(sentUnit as AttachmentVideoUnit, { videoSource: editing.videoSource }) : sentUnit;
                this.unitManagementComponent()?.replaceLectureUnit(deepClone(savedUnit));
                if (this.editingUnitId() === unitId) {
                    // Read before this save is taken over; the unit is still the edited one, as checked above.
                    const linkBefore = editing?.videoSource;
                    this.lastSavedKey = pending.key;
                    this.editingUnit.set(savedUnit);
                    this.takeOverSavedContent(pending, savedUnit, linkBefore, (sentUnit as AttachmentVideoUnit).videoSource);
                    this.lastSavedAt.set(dayjs());
                }
                // Also after the form closed because its item was deleted, so the saves of an item opened meanwhile are sent.
                this.flushAutosave();
            },
            error: (error: HttpErrorResponse) => {
                requestDone();
                if (this.isDestroyed) {
                    // Nobody sees the item anymore, and the request skipped the global alert.
                    this.alertService.error('artemisApp.lecture.unitEditor.failedAfterLeaving');
                    return;
                }
                if (this.editingUnitId() !== unitId) {
                    this.flushAutosave();
                    return;
                }
                this.lastRequestedKey = this.lastSavedKey;
                this.afterAutosave = undefined;
                this.keepForRetry(pending, error?.error?.title);
                if (pending.confirmed) {
                    // Only the file or link waits for Retry; a change of the details that waited behind it is still sent.
                    this.flushAutosave();
                }
            },
        });
    }

    /** Confirmed files and video links go first, then the newest details unless a confirmed save sent them already. */
    private takeNextSave(): PendingUnitSave | undefined {
        const [confirmed, ...laterConfirmed] = this.pendingConfirmed();
        if (confirmed) {
            this.pendingConfirmed.set(laterConfirmed);
            return this.confirmedRequest(confirmed);
        }
        const details = this.pendingDetails();
        this.pendingDetails.set(undefined);
        return details && details.key !== this.lastRequestedKey ? details : undefined;
    }

    /**
     * Keeps a failed save for Retry, unless a newer one of its kind waits or the form cannot be saved anymore. A confirmed file or link is
     * held until Retry or Save, so later changes do not send it again and again.
     */
    private keepForRetry(pending: PendingUnitSave, reason: string | undefined): void {
        const confirmed = pending.confirmed;
        if (confirmed) {
            if (!this.pendingConfirmed().some((save) => save.confirmed === confirmed.confirmed)) {
                this.heldConfirmed.update((held) => [...held.filter((failed) => failed.save.confirmed !== confirmed.confirmed), { save: confirmed, reason }]);
            }
            return;
        }
        if (!this.pendingDetails() && !this.isFormInvalid()) {
            this.pendingDetails.set(pending);
        }
        if (this.pendingDetails()) {
            this.saveFailure.set({ reason });
            this.failedDetailsKey = pending.key;
        }
    }

    /**
     * Shows the video link of a video uploaded to TUM.Live, which Artemis set on the edited unit, as its saved link.
     * @param unitId the unit
     */
    /** Counts the TUM.Live videos attached to the edited unit, so the response of a save that ran meanwhile does not bring back the old link. */
    private videoSourceEpoch = 0;

    onTumLiveVideoAttached(unitId: number): void {
        this.attachmentVideoUnitService.findById(unitId, this.lecture().id!).subscribe({
            next: (response: AttachmentVideoUnit) => {
                const editingUnit = this.editingUnit();
                // Another unit may be open by now; its form must not get this unit's video.
                if (!editingUnit || editingUnit.id !== unitId) {
                    return;
                }
                const videoSource = response.videoSource;
                this.videoSourceEpoch++;
                // The saved model too, since the details' autosave sends the video link from it.
                this.editingUnit.set(cloneWith(editingUnit as AttachmentVideoUnit, { videoSource }));
                this.attachmentVideoUnitForm()?.applyServerVideoSource(videoSource);
                // The list shows the new video, and deleting the unit now asks about it.
                this.unitManagementComponent()?.loadData();
            },
            error: (error: HttpErrorResponse) => onError(this.alertService, error),
        });
    }

    private takeOverSavedContent(pending: PendingUnitSave, savedUnit: AttachmentVideoUnit, linkBefore: string | undefined, linkSaved: string | undefined): void {
        const form = this.attachmentVideoUnitForm();
        if (pending.confirmed?.confirmed !== 'videoSource' && (savedUnit.videoSource || undefined) !== (linkBefore || undefined)) {
            // Another editor changed the link meanwhile, which the response of this save shows: the form shows it too, and keeps a link the user entered.
            form?.applyServerVideoSource(savedUnit.videoSource);
        }
        if (pending.confirmed?.confirmed === 'file') {
            form?.takeOverSavedFile(savedUnit.attachment?.link, savedUnit.attachment?.version, pending.confirmed.data.fileProperties.file);
        } else if (pending.confirmed?.confirmed === 'videoSource') {
            form?.takeOverSavedVideoSource(savedUnit.videoSource);
            // Compared with the link the server saved, not with a TUM.Live video attached after it, which replaced the saved link.
            if ((linkSaved || undefined) !== (pending.confirmed.data.formProperties.videoSource || undefined)) {
                // The link was changed meanwhile, so the server kept that one. The entered link stays in the field as a change of it, to be saved again.
                this.alertService.warning('artemisApp.lecture.unitEditor.videoSourceChangedMeanwhile');
            }
        }
    }

    /**
     * Builds the request of a confirmed file or video link when it starts, with the newest details that can be saved. So a retry does not
     * send the details of the time of the confirmation, which would undo a change that was saved meanwhile.
     */
    private confirmedRequest(confirmed: ConfirmedUnitSave): PendingUnitSave {
        const details = (this.latestAttachmentDetails ?? confirmed.data).formProperties;
        const data: AttachmentVideoUnitFormData = {
            formProperties: {
                name: details.name,
                description: details.description,
                releaseDate: details.releaseDate,
                competencyLinks: details.competencyLinks,
                videoSource: confirmed.data.formProperties.videoSource,
            },
            fileProperties: confirmed.data.fileProperties,
        };
        const withFile = confirmed.confirmed === 'file';
        return {
            key: this.attachmentVideoUnitSaveKey(data),
            request: () => this.saveAttachmentVideoUnit(data, { withFile, withVideoSource: !withFile }),
            confirmed,
        };
    }

    private clearAutosaveTimer(): void {
        if (this.autosaveTimer !== undefined) {
            clearTimeout(this.autosaveTimer);
            this.autosaveTimer = undefined;
        }
    }

    private saveTextUnit(data: TextUnitFormData): Observable<LectureUnit> {
        const textUnit = deepClone(this.editingUnit() as TextUnit);
        textUnit.name = data.name;
        textUnit.releaseDate = data.releaseDate;
        textUnit.content = data.content;
        textUnit.competencyLinks = this.competencyLinksToSend(data.competencyLinks);
        return this.textUnitApi.updateTextUnit(this.lecture().id!, toLectureUnitRequest(textUnit), { context: AUTOSAVE_REQUEST_CONTEXT() }).pipe(map(() => textUnit));
    }

    private saveOnlineUnit(data: OnlineUnitFormData): Observable<LectureUnit> {
        const onlineUnit = deepClone(this.editingUnit() as OnlineUnit);
        onlineUnit.name = data.name || undefined;
        onlineUnit.description = data.description || undefined;
        onlineUnit.releaseDate = data.releaseDate || undefined;
        onlineUnit.source = data.source || undefined;
        onlineUnit.competencyLinks = this.competencyLinksToSend(data.competencyLinks);
        return this.onlineUnitApi.updateOnlineUnit(this.lecture().id!, toLectureUnitRequest(onlineUnit), { context: AUTOSAVE_REQUEST_CONTEXT() }).pipe(map(() => onlineUnit));
    }

    /**
     * Saves the item's details. A new file and a new video link are only sent when the user confirmed them, because Artemis then
     * processes the content again; otherwise the item keeps its file and link.
     */
    private saveAttachmentVideoUnit(data: AttachmentVideoUnitFormData, options: { withFile: boolean; withVideoSource: boolean }): Observable<LectureUnit> {
        const savedUnit = this.editingUnit() as AttachmentVideoUnit;
        const attachmentVideoUnit = deepClone(savedUnit);
        const attachment = attachmentVideoUnit.attachment;
        const { name, description, releaseDate, videoSource, competencyLinks } = data.formProperties;
        const { file, fileName, notifyStudents } = data.fileProperties;
        const withUpload = options.withFile && !!file && !!fileName && file.size > 0;

        // breaking the connection to prevent errors in deserialization. will be reconnected on the server side
        attachmentVideoUnit.attachment = undefined;
        attachmentVideoUnit.name = name;
        attachmentVideoUnit.description = description || undefined;
        attachmentVideoUnit.releaseDate = releaseDate || undefined;
        attachmentVideoUnit.competencyLinks = this.competencyLinksToSend(competencyLinks);
        attachmentVideoUnit.videoSource = options.withVideoSource ? videoSource || undefined : savedUnit.videoSource;
        // An empty loaded link is sent as '': without the field the server compares with the link the unit has now.
        attachmentVideoUnit.loadedVideoSource = savedUnit.videoSource ?? '';
        attachmentVideoUnit.attachmentUpdateIntent = withUpload ? AttachmentUpdateIntent.FILE_UPLOAD : AttachmentUpdateIntent.NO_FILE_CHANGE;

        const attachmentToUpdate = withUpload ? (attachment ? deepClone(attachment) : new Attachment()) : undefined;
        if (attachmentToUpdate) {
            attachmentToUpdate.attachmentVideoUnit = undefined;
        }
        // The server notifies students whenever a notification text is sent; an empty one notifies them without a message of the editor.
        const notificationText = withUpload && notifyStudents ? '' : undefined;

        return this.attachmentVideoUnitService
            .update(
                this.lecture().id!,
                attachmentVideoUnit.id!,
                attachmentVideoUnit,
                {
                    attachment: attachmentToUpdate && this.attachmentForUpload(attachmentToUpdate, name, releaseDate),
                    file: withUpload ? withFileName(file, fileName) : undefined,
                    notificationText,
                },
                AUTOSAVE_REQUEST_CONTEXT(),
            )
            .pipe(
                map((updated) => {
                    // The response has the new version and link of an uploaded file, and the unit's video link: the server keeps the link if it was changed
                    // meanwhile, by another editor or a TUM.Live upload, so the link the request sent may not be the saved one.
                    attachmentVideoUnit.attachment = updated.attachment ?? attachment;
                    attachmentVideoUnit.videoSource = updated.videoSource || undefined;
                    return attachmentVideoUnit;
                }),
            );
    }

    /**
     * The competency selection reports no links once the last one is removed, but the server reads missing links as "unchanged". So an item
     * that had links sends an empty list, and one without links sends none.
     */
    private competencyLinksToSend(links: CompetencyLectureUnitLink[] | undefined): CompetencyLectureUnitLink[] | undefined {
        return links ?? (this.editingUnit()?.competencyLinks?.length ? [] : undefined);
    }

    private attachmentForUpload(attachment: Attachment, name: string | undefined, releaseDate: dayjs.Dayjs | undefined): Attachment {
        attachment.name = name;
        attachment.releaseDate = releaseDate;
        attachment.attachmentType = AttachmentType.FILE;
        attachment.version = 1;
        attachment.uploadDate = dayjs();
        return attachment;
    }

    private textUnitSaveKey(data: TextUnitFormData): string {
        return JSON.stringify([data.name ?? '', data.content ?? '', this.dateKey(data.releaseDate), this.competencyKey(data.competencyLinks)]);
    }

    private onlineUnitSaveKey(data: OnlineUnitFormData): string {
        return JSON.stringify([data.name ?? '', data.description ?? '', data.source ?? '', this.dateKey(data.releaseDate), this.competencyKey(data.competencyLinks)]);
    }

    private attachmentVideoUnitSaveKey(data: AttachmentVideoUnitFormData): string {
        const { name, description, releaseDate, competencyLinks } = data.formProperties;
        return JSON.stringify([name ?? '', description ?? '', this.dateKey(releaseDate), this.competencyKey(competencyLinks)]);
    }

    private dateKey(date: dayjs.Dayjs | undefined): number | undefined {
        return date && dayjs(date).isValid() ? dayjs(date).valueOf() : undefined;
    }

    private competencyKey(links: CompetencyLectureUnitLink[] | undefined): string | undefined {
        return links
            ? links
                  .map((link) => `${link.competency?.id}:${link.weight}`)
                  .sort((a, b) => a.localeCompare(b))
                  .join(',')
            : undefined;
    }

    /**
     * Opens the page that splits the selected PDF into one content item per section. The page works on a copy of the file and offers
     * instructors to remove the PDF item afterwards, which it selects by default; unsaved changes to the lecture details are left to
     * the unsaved changes guard of this page.
     */
    splitSelectedPdf(): void {
        const unit = this.selectedSplitUnit();
        const courseId = this.lecture().course?.id;
        if (!unit?.id || !courseId || !this.lecture().id) {
            return;
        }
        this.isPreparingSplit.set(true);
        this.attachmentVideoUnitService
            .getAttachmentFile(courseId, unit.id)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (blob) => {
                    this.isPreparingSplit.set(false);
                    // The split only accepts file names that end in a lowercase .pdf.
                    this.openSplitPage(new File([blob], `${unit.name || 'lecture'}.pdf`, { type: 'application/pdf' }), unit);
                },
                error: (error: HttpErrorResponse) => {
                    this.isPreparingSplit.set(false);
                    onError(this.alertService, error);
                },
            });
    }

    /** Opens the file dialog for a PDF that is not content of the lecture yet. */
    chooseOtherPdf(): void {
        const input = this.otherPdfInput()?.nativeElement;
        if (input) {
            input.value = '';
            input.click();
        }
    }

    onOtherPdfChosen(input: HTMLInputElement): void {
        const file = input.files?.[0];
        if (!file) {
            return;
        }
        // The file dialog also offers all files.
        if (!file.name.toLowerCase().endsWith('.pdf')) {
            this.alertService.error('artemisApp.attachment.pdfPreview.invalidFileType');
            return;
        }
        // The split only accepts file names that end in a lowercase .pdf.
        const name = file.name.replace(/\.pdf$/i, '');
        this.openSplitPage(new File([file], `${name}.pdf`, { type: 'application/pdf' }));
    }

    private openSplitPage(file: File, sourceUnit?: AttachmentVideoUnit): void {
        const courseId = this.lecture().course?.id;
        const lectureId = this.lecture().id;
        void this.router.navigate(['course-management', courseId, 'lectures', lectureId, 'unit-management', 'attachment-video-units', 'process'], {
            state: {
                file,
                fileName: file.name,
                returnToEditor: true,
                // Deleting a content item needs an instructor, so only they are offered to remove the PDF item after the split.
                sourceUnit: sourceUnit && this.lecture().isAtLeastInstructor ? { id: sourceUnit.id, name: sourceUnit.name } : undefined,
            },
        });
    }

    /**
     * Handles PDF files dropped on the drop zone
     * Creates attachment units for each file with name from filename and release date 15 min in future
     * Opens the edit form for the last created unit
     */
    onPdfFilesDropped(files: File[]): void {
        if (files.length === 0 || !this.lecture().id) {
            return;
        }

        this.isUploadingPdfs.set(true);
        this.attachmentVideoUnitService.createAttachmentVideoUnitsFromFiles(this.lecture().id!, files).subscribe({
            next: (lastCreatedUnit) => {
                this.isUploadingPdfs.set(false);
                this.alertService.success('artemisApp.lecture.pdfUpload.success');
                this.unitManagementComponent()?.loadData();
                // Open edit form for the last created unit
                if (lastCreatedUnit) {
                    this.startEditLectureUnit(lastCreatedUnit);
                }
            },
            error: (error: HttpErrorResponse) => {
                this.isUploadingPdfs.set(false);
                onError(this.alertService, error);
            },
        });
    }
}
