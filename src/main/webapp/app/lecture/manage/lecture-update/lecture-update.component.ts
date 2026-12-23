import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, ElementRef, OnInit, computed, effect, inject, signal, untracked, viewChild } from '@angular/core';
import { EMPTY, Observable, Subscription, catchError, finalize, of, switchMap, tap } from 'rxjs';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { TumLiveFilePickerComponent } from '../lecture-units/tum-live-upload/tum-live-file-picker.component';
import { RecordingRecoveryScope, TumLiveSaveRecoveryComponent } from '../lecture-units/tum-live-upload/tum-live-save-recovery.component';
import {
    RecordingNavigation,
    RecordingRedirect,
    RecordingTarget,
    confirmRecordingLeave,
    createOutcomeIsUnknown,
    injectRecordingAvailability,
    recordingNavigation,
    unknownCreateDetail,
} from '../lecture-units/tum-live-upload/tum-live-creation';
import { AttachmentVideoUnit } from 'app/lecture/shared/entities/lecture-unit/attachmentVideoUnit.model';
import { AttachmentVideoUnitService } from '../lecture-units/services/attachment-video-unit.service';
import { CdkScrollable } from '@angular/cdk/scrolling';
import { FormsModule } from '@angular/forms';
import { Location } from '@angular/common';
import { ActivatedRoute, Router } from '@angular/router';
import { faCircleCheck } from '@fortawesome/free-solid-svg-icons/faCircleCheck';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { captureException } from 'app/core/error-reporting/capture-exception';
import { FormulaAction } from 'app/editor/monaco-editor/model/actions/formula.action';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { getCurrentLocaleSignal, onError } from 'app/foundation/util/global.utils';
import dayjs, { Dayjs } from 'dayjs/esm';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { getTimelineInvalidReasons } from 'app/exercise/util/exercise-validation.util';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { FormSectionNavigationComponent } from 'app/shared-ui/form/form-section-navigation/form-section-navigation.component';
import { FormSectionStatus, formSectionKey } from 'app/shared-ui/form/form-section/form-section-status';
import { TimelineStatus } from 'app/shared-ui/timeline/timeline.component';
import { LectureTitleChannelNameComponent } from '../lecture-title-channel-name/lecture-title-channel-name.component';
import { LectureSeriesCreateComponent } from 'app/lecture/manage/lecture-series-create/lecture-series-create.component';
import { MarkdownEditorHeight, MarkdownEditorMonacoComponent } from 'app/editor/markdown-editor/monaco/markdown-editor-monaco.component';
import { LectureTimelineComponent } from 'app/lecture/manage/lecture-period/lecture-timeline.component';
import { LectureUpdateUnitsComponent } from 'app/lecture/manage/lecture-units/lecture-units.component';
import { DocumentationButtonComponent, DocumentationType } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { TranslateService } from '@ngx-translate/core';
import { CalendarService } from 'app/calendar/shared/service/calendar.service';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { LectureService } from '../services/lecture.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import { Lecture } from 'app/lecture/shared/entities/lecture.model';
import { LectureUnsavedChangesComponent } from 'app/lecture/manage/hasLectureUnsavedChanges.guard';
import { deepClone } from 'app/foundation/util/deep-clone.util';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationRequest, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiSelectButtonComponent } from '@tumaet/ui-angular/select-button';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { LectureEditFooterComponent } from 'app/lecture/manage/lecture-update/lecture-edit-footer/lecture-edit-footer.component';
import { PDF_UPLOAD_CONFIRMATION_STATE_KEY, PdfUploadConfirmation } from 'app/lecture/manage/lecture-update/pdf-upload-confirmation.model';
import { isSingleLineField } from 'app/lecture/manage/single-line-field.util';

/** Navigation state that carries the time a new lecture was saved to its editor, which the router creates anew for the edit route. */
const DETAILS_SAVED_AT_STATE_KEY = 'lectureDetailsSavedAt';

/** The sections of the page. The keys of their titles are also the ids of their headings. */
const GENERAL_SECTION = formSectionKey('general');
const SCHEDULE_SECTION = formSectionKey('schedule');
const RECORDING_SECTION = 'artemisApp.tumLiveUpload.optionalRecording';
const CONTENT_SECTION = 'artemisApp.lecture.sections.units';

export enum LectureCreationMode {
    SINGLE = 'single',
    SERIES = 'series',
}

interface CreateLectureOption {
    label: string;
    mode: LectureCreationMode;
}

/** The translation keys and values of the confirmation shown after PDFs were dropped on the lecture list. */
interface PdfUploadConfirmationText {
    title: string;
    body: string;
    params: Record<string, string | number>;
    release?: string;
    releaseDate?: Dayjs;
}

@Component({
    selector: 'jhi-lecture-update',
    templateUrl: './lecture-update.component.html',
    // Enter is handled on the host: the sections it saves are no controls themselves, so they take no key handlers.
    host: { '(window:beforeunload)': 'onBeforeUnload($event)', '(keydown.enter)': 'onEnterInDetails($event)' },
    imports: [
        TumAetUiButtonDirective,
        CdkScrollable,
        FormsModule,
        FormSectionComponent,
        FormSectionNavigationComponent,
        HelpIconComponent,
        TranslateDirective,
        DocumentationButtonComponent,
        LectureTitleChannelNameComponent,
        MarkdownEditorMonacoComponent,
        LectureTimelineComponent,
        LectureUpdateUnitsComponent,
        ArtemisTranslatePipe,
        LectureSeriesCreateComponent,
        CourseTitleBarTitleDirective,
        CourseTitleBarActionsDirective,
        TumAetUiCheckboxComponent,
        TumAetUiConfirmDialogComponent,
        TumAetUiMessageComponent,
        TumAetUiSelectButtonComponent,
        ArtemisDatePipe,
        LectureEditFooterComponent,
        TumLiveFilePickerComponent,
        TumLiveSaveRecoveryComponent,
    ],
    providers: [TumAetUiConfirmationService],
})
export class LectureUpdateComponent implements OnInit, LectureUnsavedChangesComponent {
    private readonly alertService = inject(AlertService);
    private readonly lectureService = inject(LectureService);
    private readonly activatedRoute = inject(ActivatedRoute);
    private readonly navigationUtilService = inject(ArtemisNavigationUtilService);
    private readonly calendarService = inject(CalendarService);
    private readonly translateService = inject(TranslateService);
    private readonly router = inject(Router);
    private readonly confirmationService = inject(TumAetUiConfirmationService);
    private readonly location = inject(Location);
    private readonly destroyRef = inject(DestroyRef);
    private readonly attachmentVideoUnits = inject(AttachmentVideoUnitService);
    private readonly recordingRedirect = new RecordingRedirect();

    /**
     * Read while the router creates the page: without zone.js, ngOnInit runs at the first change detection, after the navigation has ended.
     * It keeps the objects the previous page handed over, whereas the browser history only holds structured clones of them.
     */
    private readonly navigationState = this.router.currentNavigation()?.extras.state;
    private readonly navigationInfo = this.router.currentNavigation()?.extras.info;

    protected readonly documentationType: DocumentationType = 'Lecture';
    protected readonly faCircleCheck = faCircleCheck;
    protected readonly MarkdownEditorHeight = MarkdownEditorHeight;
    protected readonly DESCRIPTION_MAX_LENGTH = 50_000;
    protected readonly GENERAL_SECTION = GENERAL_SECTION;
    protected readonly SCHEDULE_SECTION = SCHEDULE_SECTION;
    protected readonly RECORDING_SECTION = RECORDING_SECTION;
    protected readonly CONTENT_SECTION = CONTENT_SECTION;

    private currentLocale = getCurrentLocaleSignal(this.translateService);

    titleSection = viewChild(LectureTitleChannelNameComponent);
    unitSection = viewChild(LectureUpdateUnitsComponent);
    private readonly descriptionEditor = viewChild(MarkdownEditorMonacoComponent);
    private readonly detailsSection = viewChild<unknown, ElementRef<HTMLElement>>('detailsSection', { read: ElementRef });
    private readonly scheduleSection = viewChild<unknown, ElementRef<HTMLElement>>('scheduleSection', { read: ElementRef });
    courseId = signal<number | undefined>(undefined);
    lecture = signal<Lecture>(new Lecture());
    lectureOnInit!: Lecture; // set in ngOnInit() (and re-cloned on save success)
    existingLectures = signal<Lecture[]>([]);
    isEditMode = signal<boolean>(false);
    readonly isSaving = signal<boolean>(undefined!);
    readonly formSections = signal<FormSectionStatus[]>([]);
    domainActionsDescription = [new FormulaAction()];
    readonly isChangeMadeToTitleOrPeriodSection = signal(false);
    /** Translation keys of the sections whose unsaved changes the footer names. */
    readonly changedSections = signal<string[]>([]);
    /** Translation keys of the sections whose changes leaving the page would discard: the details, and content that could not be saved. */
    protected readonly unsavedSections = computed(() =>
        this.unitSection()?.hasUnsavedContent() || this.recording() ? [...this.changedSections(), CONTENT_SECTION] : this.changedSections(),
    );
    /** What leaving the page would discard: the single-lecture form is not shown while a series is created. */
    readonly hasUnsavedChanges = computed(
        () => !this.isLectureSeriesCreationMode() && (this.isChangeMadeToTitleOrPeriodSection() || !!this.unitSection()?.hasUnsavedContent() || !!this.recording()),
    );
    /** When the lecture details were last saved on this page, for the footer's confirmation. */
    readonly lastSavedAt = signal<dayjs.Dayjs | undefined>(undefined);
    /** Set when the lecture list opened this page after PDFs were dropped on it; cleared when the user dismisses it. */
    readonly pdfUploadConfirmation = signal<PdfUploadConfirmation | undefined>(undefined);
    readonly pdfUploadConfirmationText = computed(() => this.computePdfUploadConfirmationText());
    readonly scheduleStatus = signal<TimelineStatus>({ valid: true, empty: true, invalidItems: [] });
    private readonly descriptionLength = signal(0);
    protected readonly isDescriptionTooLong = computed(() => this.descriptionLength() > this.DESCRIPTION_MAX_LENGTH);
    /** Why the lecture details cannot be saved, in the order of the page. Empty when they can. */
    readonly saveBlockedReasons = computed<ValidationReason[]>(() => this.computeSaveBlockedReasons());
    /** The lecture as last sent to the server, which becomes the saved state when the server accepts it. */
    private sentLecture?: Lecture;
    /** Set when this editor replaced the creation page, which may have been the first page of the browser tab. */
    private openedAfterCreation = false;
    /** The decision about leaving that Close or Cancel of the footer waits for; a newer attempt or leaving the page ends it. */
    private leaveAttempt?: Subscription;
    shouldDisplayDismissWarning = true;
    createLectureOptions = computed(() => this.computeCreateLectureOptions());
    selectedCreateLectureOption = signal<LectureCreationMode>(LectureCreationMode.SINGLE);
    isLectureSeriesCreationMode = computed(() => !this.isEditMode() && this.selectedCreateLectureOption() === LectureCreationMode.SERIES);
    isTutorialLecture = signal(false);
    protected readonly titleKey = computed(() => {
        if (this.isEditMode()) {
            return 'artemisApp.lecture.home.editLabel';
        }
        return this.isLectureSeriesCreationMode() ? 'artemisApp.lecture.createSeries.createLabel' : 'artemisApp.lecture.home.createLabel';
    });

    protected readonly recording = signal<File | undefined>(undefined);
    protected readonly recordingInvalid = signal(false);
    protected readonly recordingSaving = signal(false);
    protected readonly recordingRecovery = signal<RecordingRecoveryScope | undefined>(undefined);
    protected readonly savedRecording = signal<RecordingTarget | undefined>(undefined);
    protected readonly recordingAvailable = injectRecordingAvailability(computed(() => (this.isEditMode() || this.isLectureSeriesCreationMode() ? undefined : this.courseId())));
    protected readonly recordingNeedsReselection = signal(false);
    protected readonly showsRecordingSection = computed(() => !this.isEditMode() && (this.recordingAvailable() || !!this.recording() || !!this.savedRecording()));
    protected readonly saveLabel = computed(() => {
        if (this.recording() && !this.isEditMode()) {
            return 'artemisApp.tumLiveUpload.saveAndUpload';
        }
        // The creation page stays open when the editor of the new lecture could not be opened. It saves that lecture then.
        return this.lecture().id === undefined ? 'artemisApp.lecture.home.createLabel' : 'entity.action.save';
    });
    private readonly openRecording = signal<RecordingNavigation | undefined>(undefined);
    private recordingRequest?: Subscription;
    private createdRecordingUnit?: AttachmentVideoUnit;

    constructor() {
        this.destroyRef.onDestroy(() => this.leaveAttempt?.unsubscribe());
        effect(() => {
            const unitSection = this.unitSection();
            const info = this.openRecording();
            if (unitSection && info) {
                untracked(() => {
                    this.openRecording.set(undefined);
                    const file = info.takeFile();
                    this.recordingNeedsReselection.set(!file);
                    unitSection.openRecordingUnit(info.target.unitId, file, info.unit);
                });
            }
        });

        // Not a computed: the navigation comes before the fields in the page, so it would read their validity before they have their inputs.
        effect(() => this.updateFormSections());

        // Reviewed for the effect()-debt cleanup (P2.2) and intentionally kept as an effect(): it writes the
        // isTutorialLecture toggle into the (non-signal) lecture entity in place, a side effect that a computed()
        // cannot perform, so the value is present on the object that save() later sends, and refreshes the derived
        // "changes made" flag.
        effect(() => {
            this.lecture().isTutorialLecture = this.isTutorialLecture();
            this.updateIsChangesMadeToTitleOrPeriodSection();
        });
    }

    ngOnInit() {
        this.isSaving.set(false);
        this.activatedRoute.data.subscribe((data) => {
            // Create a new lecture to use unless we fetch an existing lecture
            const lecture = data['lecture'] as Lecture;
            const newLecture = lecture ?? new Lecture();
            const course = data['course'];
            if (course) {
                newLecture.course = course;
            }
            this.lecture.set(newLecture);
            this.descriptionLength.set(newLecture.description?.length ?? 0);
            if (lecture) {
                this.isTutorialLecture.set(lecture.isTutorialLecture ?? false);
            }
        });

        const paramMap = this.activatedRoute.parent!.snapshot.paramMap;
        this.courseId.set(Number(paramMap.get('courseId')));

        this.isEditMode.set(!this.router.url.endsWith('/new'));
        this.lectureOnInit = deepClone(this.lecture());

        this.existingLectures.set((this.navigationState?.['existingLectures'] ?? []) as Lecture[]);
        const detailsSavedAt = this.navigationState?.[DETAILS_SAVED_AT_STATE_KEY];
        if (typeof detailsSavedAt === 'string') {
            this.lastSavedAt.set(dayjs(detailsSavedAt));
            this.openedAfterCreation = true;
            // The router restores the state of a history entry on reload and on back or forward, where the time would be stale.
            const { [DETAILS_SAVED_AT_STATE_KEY]: _savedAt, ...remainingState } = this.historyState();
            this.location.replaceState(this.location.path(), '', remainingState);
        }
        // Read from the history entry rather than the navigation, so the confirmation stays after a reload until it is dismissed.
        this.pdfUploadConfirmation.set(this.historyState()[PDF_UPLOAD_CONFIRMATION_STATE_KEY] as PdfUploadConfirmation | undefined);
        if (this.isEditMode()) {
            const recording = recordingNavigation(this.navigationInfo, this.courseId(), this.lecture().id);
            this.openedAfterCreation ||= recording?.fromCreate ?? false;
            this.openRecording.set(recording);
        } else {
            const recovery = this.recordingRedirect.recoverPendingSave(this.courseId()!);
            if (recovery) {
                if (recovery.lectureId !== undefined) {
                    this.keepCreatedLecture(recovery.lectureId);
                    this.savedRecording.set({ courseId: recovery.courseId, lectureId: recovery.lectureId });
                }
                this.recordingRecovery.set(recovery);
                return;
            }
            const checkpoint = this.recordingRedirect.recover(this.courseId()!);
            if (checkpoint) {
                this.keepCreatedLecture(checkpoint.lectureId);
                this.savedRecording.set(checkpoint);
                this.recordingNeedsReselection.set(true);
                this.continueRecording();
            }
        }
    }

    /**
     * Hides the confirmation and takes it out of the browser history entry, so reloading the page does not confirm the upload a second time.
     */
    dismissPdfUploadConfirmation(): void {
        this.pdfUploadConfirmation.set(undefined);
        const { [PDF_UPLOAD_CONFIRMATION_STATE_KEY]: _dismissed, ...remainingState } = this.historyState();
        this.location.replaceState(this.location.path(), '', remainingState);
        // The focused dismiss button is gone, so the keyboard focus continues at the first section.
        document.getElementById(GENERAL_SECTION)?.focus({ preventScroll: true });
    }

    private historyState(): Record<string, unknown> {
        return (this.location.getState() ?? {}) as Record<string, unknown>;
    }

    updateFormSections(): void {
        const sections: FormSectionStatus[] = [
            { title: GENERAL_SECTION, valid: (this.titleSection()?.isValid() ?? false) && !this.isDescriptionTooLong() },
            { title: SCHEDULE_SECTION, valid: this.scheduleStatus().valid, empty: this.scheduleStatus().empty },
        ];
        if (this.showsRecordingSection()) {
            sections.push({ title: RECORDING_SECTION, valid: !this.recordingInvalid(), empty: !this.recording() });
        }
        if (this.isEditMode()) {
            sections.push({ title: CONTENT_SECTION, valid: Boolean(this.unitSection()?.isUnitConfigurationValid()) });
        }
        this.formSections.set(sections);
    }

    isChangeMadeToTitleSection() {
        return (
            this.lecture().title !== this.lectureOnInit.title ||
            this.lecture().channelName !== this.lectureOnInit.channelName ||
            (this.lecture().description ?? '') !== (this.lectureOnInit.description ?? '') ||
            (this.lecture().isTutorialLecture ?? false) !== (this.lectureOnInit.isTutorialLecture ?? false)
        );
    }

    isChangeMadeToPeriodSection() {
        const { startDate, endDate } = this.lecture();
        const { startDate: startDateOnInit, endDate: endDateOnInit } = this.lectureOnInit;

        // A missing and an invalid date both mean "no date". Comparing instants avoids dayjs(undefined), which is "now" and differs between two calls.
        const instant = (date: Dayjs | undefined) => (date && dayjs(date).isValid() ? dayjs(date).valueOf() : undefined);

        return instant(startDate) !== instant(startDateOnInit) || instant(endDate) !== instant(endDateOnInit);
    }

    protected updateIsChangesMadeToTitleOrPeriodSection() {
        const changedSections: string[] = [];
        if (this.isChangeMadeToTitleSection()) {
            changedSections.push(GENERAL_SECTION);
        }
        if (this.isChangeMadeToPeriodSection()) {
            changedSections.push(SCHEDULE_SECTION);
        }
        this.changedSections.set(changedSections);
        this.isChangeMadeToTitleOrPeriodSection.set(changedSections.length > 0);
    }

    protected onDescriptionChange(description: string): void {
        this.descriptionLength.set(description.length);
        this.updateIsChangesMadeToTitleOrPeriodSection();
    }

    /**
     * Asks the browser to confirm a reload or closing the tab while something would be lost: unsaved lecture details, content that could
     * not be saved, or content that is still being saved. The unsaved changes guard covers navigation within Artemis.
     * @param event the beforeunload event
     */
    onBeforeUnload(event: BeforeUnloadEvent): void {
        if (!this.shouldDisplayDismissWarning) {
            return;
        }
        // Text typed just before, which the markdown editor still holds back, counts as content that is being saved.
        this.unitSection()?.flushBufferedEdits();
        if (this.recordingSaving() || this.hasUnsavedChanges() || !!this.unitSection()?.isSavingContent()) {
            event.preventDefault();
        }
    }

    /**
     * Decides whether the editor can be left now. Text the content still holds back is sent first. Then the user is asked when leaving would
     * discard changes, or while content is still being saved, which would be lost if its save fails after leaving.
     * Emits once: true when the page may be left, false when the user keeps editing.
     */
    confirmLeave(nextUrl?: string): Observable<boolean> {
        if (this.recordingRedirect.allows(nextUrl)) {
            return of(true);
        }
        if (this.recordingSaving()) {
            return confirmRecordingLeave(this.confirmationService, this.translateService, 'saving').pipe(
                tap((leave) => {
                    if (leave && this.recordingSaving()) {
                        this.markRecordingSaveUnknown();
                        this.recordingRequest?.unsubscribe();
                    }
                }),
            );
        }
        const units = this.unitSection();
        units?.flushBufferedEdits();
        if (units?.recordingWorkActive()) {
            return units.confirmLeavingRecording().pipe(switchMap((leave) => (leave ? this.confirmLeave(nextUrl) : of(false))));
        }
        if (this.hasUnsavedChanges()) {
            return this.confirmDiscardChanges();
        }
        if (this.unitSection()?.isSavingContent()) {
            return this.confirmLeaveWhileSaving();
        }
        return of(true);
    }

    /**
     * Asks whether to discard the unsaved changes of the lecture details and content, naming the sections that hold them.
     * Emits once: true when the user discards the changes, false when they keep editing or close the dialog.
     */
    private confirmDiscardChanges(): Observable<boolean> {
        const sections = this.unsavedSections()
            .map((section) => this.translateService.instant(section))
            .join(', ');
        let message = this.translateService.instant('artemisApp.lecture.dismissChangesModal.message', { sections });
        if (this.unitSection()?.isSavingContent()) {
            message += ' ' + this.translateService.instant('artemisApp.lecture.dismissChangesModal.stillSaving');
        }
        return this.decide({
            header: this.translateService.instant('artemisApp.lecture.dismissChangesModal.title'),
            message,
            acceptLabel: this.translateService.instant('entity.action.discardChanges'),
            acceptSeverity: 'danger',
        });
    }

    /** Asks whether to leave while content is still being saved. Keeping the user on the page is the default, also when they close the dialog. */
    private confirmLeaveWhileSaving(): Observable<boolean> {
        return this.decide({
            header: this.translateService.instant('artemisApp.lecture.leaveWhileSavingModal.title'),
            message: this.translateService.instant('artemisApp.lecture.leaveWhileSavingModal.message'),
            acceptLabel: this.translateService.instant('artemisApp.lecture.leaveWhileSavingModal.leave'),
            acceptSeverity: 'secondary',
            rejectSeverity: 'primary',
        });
    }

    /**
     * Shows a decision about leaving. Emits once: true when the user leaves, false when they keep editing, press Escape or close the dialog.
     * @param request the texts and styles of the dialog; Keep editing is always the button that stays
     */
    private decide(request: Pick<TumAetUiConfirmationRequest, 'header' | 'message' | 'acceptLabel' | 'acceptSeverity' | 'rejectSeverity'>): Observable<boolean> {
        return new Observable<boolean>((subscriber) => {
            const decide = (leave: boolean) => {
                subscriber.next(leave);
                subscriber.complete();
            };
            const ownRequest: TumAetUiConfirmationRequest = {
                header: request.header,
                message: request.message,
                icon: faTriangleExclamation,
                acceptLabel: request.acceptLabel,
                acceptSeverity: request.acceptSeverity,
                rejectLabel: this.translateService.instant('artemisApp.lecture.dismissChangesModal.keepEditing'),
                rejectSeverity: request.rejectSeverity,
                accept: () => decide(true),
                reject: () => decide(false),
            };
            this.confirmationService.confirm(ownRequest);
            // A navigation that is superseded before the user decides unsubscribes; its dialog closes, but not a newer one that replaced it.
            return () => {
                if (this.confirmationService.request(undefined) === ownRequest) {
                    this.confirmationService.close(undefined);
                }
            };
        });
    }

    /**
     * Leaves the editor, equivalent to pressing the back button of the browser: back to where the user came from, else to the lecture's detail page
     * when it exists, else to the lecture list. Unsaved changes and content that is still being saved are not dropped silently; the user is asked first.
     */
    previousState() {
        // Ask before navigating: a back navigation that the unsaved changes guard cancels would leave the editor in the history entry it left.
        this.leaveAttempt?.unsubscribe();
        this.leaveAttempt = this.confirmLeave().subscribe((leave) => {
            if (leave) {
                this.shouldDisplayDismissWarning = false;
                this.leave();
            }
        });
    }

    private leave(): void {
        const lectureListUrl = ['course-management', this.lecture().course!.id!.toString(), 'lectures'];
        if (this.openedAfterCreation) {
            // Going back could leave Artemis: the creation page this editor replaced may have opened the browser tab.
            void this.router.navigate(lectureListUrl);
            return;
        }
        this.navigationUtilService.navigateBackWithOptional(lectureListUrl, this.lecture().id?.toString());
    }

    /**
     * Enter in a single-line field of the General section or the schedule saves the details, as the form of the page did.
     * @param event the keydown event
     */
    onEnterInDetails(event: Event): void {
        const inDetails = [this.detailsSection(), this.scheduleSection()].some((section) => section?.nativeElement.contains(event.target as Node));
        if (!inDetails || !isSingleLineField(event.target) || event.defaultPrevented) {
            return;
        }
        if (!this.isChangeMadeToTitleOrPeriodSection() || this.saveBlockedReasons().length || this.isSaving()) {
            return;
        }
        event.preventDefault();
        this.save();
    }

    /**
     * Save the changes on a lecture
     * This function is called by pressing save after creating or editing a lecture
     */
    save() {
        if (this.isSaving() || this.recordingRecovery()) {
            return;
        }
        this.descriptionEditor()?.flushPendingTextChange();
        if (this.isDescriptionTooLong()) {
            return;
        }
        const recording = this.recording();
        if (!this.isEditMode() && (recording || this.savedRecording())) {
            if (recording && !this.isLectureSeriesCreationMode() && !this.recordingInvalid()) {
                this.saveLectureWithRecording(recording);
            }
            return;
        }
        // A new lecture leaves this page for its editor once it is saved, which must not ask. An existing lecture stays on this page, so leaving it while
        // its details are saved still asks about what the save does not cover, such as content that could not be saved.
        if (!this.isEditMode()) {
            this.shouldDisplayDismissWarning = false;
        }
        this.isSaving.set(true);
        this.sentLecture = deepClone(this.lecture());
        if (this.lecture().id !== undefined) {
            this.subscribeToSaveResponse(this.lectureService.update(this.lecture()));
        } else {
            // Newly created lectures must have a channel name, which cannot be undefined
            this.subscribeToSaveResponse(this.lectureService.create(this.lecture()));
        }
    }

    private saveLectureWithRecording(file: File): void {
        const checkpoint = this.savedRecording();
        if (checkpoint?.unitId !== undefined) {
            this.continueRecording();
            return;
        }

        this.shouldDisplayDismissWarning = true;
        this.isSaving.set(true);
        this.recordingSaving.set(true);
        const courseId = this.courseId()!;
        const lecture = this.lecture();
        const lectureId = checkpoint?.lectureId ?? lecture.id;
        let saveLecture = of(lecture);
        if (lectureId === undefined) {
            this.recordingRedirect.checkpointPendingSave({ courseId });
            saveLecture = this.lectureService.create(lecture);
        } else if (!checkpoint && this.isChangeMadeToTitleOrPeriodSection()) {
            saveLecture = this.lectureService.update(lecture).pipe(
                catchError((error: HttpErrorResponse) => {
                    this.onSaveError(error);
                    return EMPTY;
                }),
            );
        }
        this.recordingRequest = saveLecture
            .pipe(
                switchMap((saved) => {
                    const id = lectureId ?? saved.id;
                    if (id === undefined) {
                        throw new Error('Lecture creation returned no ID');
                    }
                    if (!checkpoint) {
                        this.keepCreatedLecture(id);
                        this.lastSavedAt.set(dayjs());
                        this.savedRecording.set({ courseId, lectureId: id });
                        this.calendarService.reloadEvents();
                    }
                    // Record the unresolved save before sending it. A reload can abort the response without aborting the server write.
                    this.recordingRedirect.checkpointPendingSave({ courseId, lectureId: id });
                    const unit = new AttachmentVideoUnit();
                    unit.name = this.translateService.instant('artemisApp.tumLiveUpload.recordingName');
                    return this.attachmentVideoUnits.create(id, unit);
                }),
                takeUntilDestroyed(this.destroyRef),
                finalize(() => {
                    this.recordingSaving.set(false);
                    this.isSaving.set(false);
                }),
            )
            .subscribe({
                next: (unit) => {
                    if (unit.id === undefined) {
                        this.markRecordingSaveUnknown();
                        return;
                    }
                    const target = { courseId, lectureId: this.savedRecording()!.lectureId, unitId: unit.id };
                    this.savedRecording.set(target);
                    this.createdRecordingUnit = unit;
                    this.recordingRedirect.checkpoint(target);
                    this.continueRecording(file);
                },
                error: (error: unknown) => {
                    if (createOutcomeIsUnknown(error)) {
                        this.markRecordingSaveUnknown(error);
                    } else if (error instanceof HttpErrorResponse) {
                        this.recordingRedirect.checkpoint(this.savedRecording());
                        this.onSaveError(error);
                    }
                },
            });
    }

    private markRecordingSaveUnknown(error?: unknown): void {
        this.recordingRecovery.set({ courseId: this.courseId()!, lectureId: this.savedRecording()?.lectureId, detail: unknownCreateDetail(error) });
    }

    protected continueRecording(file = this.recording()): void {
        const target = this.savedRecording();
        if (target && !this.recordingRecovery()) {
            const savedAt = this.lastSavedAt();
            void this.recordingRedirect.open(target, false, file, this.createdRecordingUnit, savedAt ? { [DETAILS_SAVED_AT_STATE_KEY]: savedAt.toISOString() } : undefined);
        }
    }

    /**
     * @callback callback after saving a lecture, handles appropriate action in case of error
     * @param result The saved lecture
     */
    protected subscribeToSaveResponse(result: Observable<Lecture>) {
        result.subscribe({
            next: (lecture: Lecture) => this.onSaveSuccess(lecture),
            error: (error: HttpErrorResponse) => this.onSaveError(error),
        });
    }

    /**
     * Action on successful lecture creation or edit
     */
    protected onSaveSuccess(lecture: Lecture) {
        this.isSaving.set(false);

        if (!lecture.course?.id) {
            captureException('Lecture has no course id: ' + lecture.id);
            return;
        }

        if (this.isEditMode()) {
            // Saving keeps the editor open: the content below is edited on this page too, and Close leaves it. The response describes the
            // lecture only in part (its course lacks the communication settings, for example), so the page keeps its own lecture and takes
            // what it sent as the saved state; whatever was typed while the request ran stays unsaved.
            this.lectureOnInit = this.sentLecture ?? deepClone(this.lecture());
            this.lastSavedAt.set(dayjs());
            this.updateIsChangesMadeToTitleOrPeriodSection();
        } else {
            // A saved lecture can hold content, which is added in its editor. The router creates that editor anew for the edit route, so the
            // creation page is left without asking. Replacing it in the history lets the browser's back button skip the now empty form.
            void this.router
                .navigate(['course-management', lecture.course.id, 'lectures', lecture.id, 'edit'], {
                    replaceUrl: true,
                    state: { [DETAILS_SAVED_AT_STATE_KEY]: dayjs().toISOString() },
                })
                .then(
                    (navigated) => {
                        if (!navigated) {
                            this.keepCreatedLecture(lecture.id!);
                        }
                    },
                    () => this.keepCreatedLecture(lecture.id!),
                );
        }

        this.calendarService.reloadEvents();
    }

    /**
     * Stays on the creation page when its editor could not be opened. The lecture exists now, so a second Save updates it instead of creating another one.
     * @param lectureId the id of the created lecture
     */
    private keepCreatedLecture(lectureId: number): void {
        const createdLecture = deepClone(this.lecture());
        createdLecture.id = lectureId;
        this.lecture.set(createdLecture);
        this.lectureOnInit = deepClone(createdLecture);
        this.updateIsChangesMadeToTitleOrPeriodSection();
        this.shouldDisplayDismissWarning = true;
    }

    /**
     * Action on unsuccessful lecture creation or edit
     * @param errorRes the errorRes handed to the alert service
     */
    protected onSaveError(errorRes: HttpErrorResponse) {
        this.isSaving.set(false);
        // The changes were not saved, so leaving the page has to ask again.
        this.shouldDisplayDismissWarning = true;

        if (errorRes.error && errorRes.error.title) {
            this.alertService.addErrorAlert(errorRes.error.title, errorRes.error.message, errorRes.error.params);
        } else {
            onError(this.alertService, errorRes);
        }
    }

    onLectureChange(updatedLecture: Lecture): void {
        this.lecture.set(updatedLecture);
        this.updateIsChangesMadeToTitleOrPeriodSection();
    }

    private computeSaveBlockedReasons(): ValidationReason[] {
        const reasons: ValidationReason[] = [...(this.titleSection()?.invalidReasons() ?? [])];
        if (this.isDescriptionTooLong()) {
            reasons.push({
                translateKey: 'artemisApp.lecture.descriptionMaxLength',
                translateValues: { max: this.DESCRIPTION_MAX_LENGTH },
                field: { labelKey: 'artemisApp.lecture.description', elementId: 'field_description' },
            });
        }
        reasons.push(...getTimelineInvalidReasons(this.scheduleStatus()));
        if (this.recordingInvalid()) {
            reasons.push({ translateKey: 'artemisApp.tumLiveUpload.invalidMp4', translateValues: {} });
        }
        if (this.recordingRecovery()) {
            reasons.push({ translateKey: 'artemisApp.tumLiveUpload.unknownSave', translateValues: {} });
        }
        return reasons;
    }

    private computePdfUploadConfirmationText(): PdfUploadConfirmationText | undefined {
        const confirmation = this.pdfUploadConfirmation();
        if (!confirmation) {
            return undefined;
        }
        const single = confirmation.fileNames.length === 1;
        const kind = confirmation.lectureCreated ? 'created' : 'added';
        return {
            title: `artemisApp.lecture.pdfUpload.${kind}Title`,
            body: `artemisApp.lecture.pdfUpload.${kind}${single ? 'Single' : 'Multiple'}`,
            params: { title: this.lecture().title ?? '', fileName: confirmation.fileNames[0] ?? '', count: confirmation.fileNames.length },
            release: confirmation.releaseDate ? `artemisApp.lecture.pdfUpload.${single ? 'releaseSingle' : 'releaseMultiple'}` : undefined,
            releaseDate: confirmation.releaseDate ? dayjs(confirmation.releaseDate) : undefined,
        };
    }

    private computeCreateLectureOptions(): CreateLectureOption[] {
        this.currentLocale();
        return [
            { label: this.translateService.instant('artemisApp.lecture.creationMode.singleLectureLabel'), mode: LectureCreationMode.SINGLE },
            { label: this.translateService.instant('artemisApp.lecture.creationMode.lectureSeriesLabel'), mode: LectureCreationMode.SERIES },
        ];
    }
}
