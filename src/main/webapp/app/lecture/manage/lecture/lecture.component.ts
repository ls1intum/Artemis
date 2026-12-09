import dayjs from 'dayjs/esm';
import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { concatMap, map, toArray } from 'rxjs/operators';
import { TumLiveUploadService } from 'app/lecture/manage/lecture-units/services/tum-live-upload.service';
import { LectureService } from '../services/lecture.service';
import { LectureApi } from 'app/openapi/api/lecture-api';
import { Lecture } from 'app/lecture/shared/entities/lecture.model';
import { Course } from 'app/course/shared/entities/course.model';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { onError } from 'app/foundation/util/global.utils';
import { AlertService } from 'app/foundation/service/alert.service';
import { faChalkboardTeacher } from '@fortawesome/free-solid-svg-icons/faChalkboardTeacher';
import { faFileImport } from '@fortawesome/free-solid-svg-icons/faFileImport';
import { faFilter } from '@fortawesome/free-solid-svg-icons/faFilter';
import { faPencilAlt } from '@fortawesome/free-solid-svg-icons/faPencilAlt';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { faPuzzlePiece } from '@fortawesome/free-solid-svg-icons/faPuzzlePiece';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { LectureImportComponent } from 'app/lecture/manage/lecture-import/lecture-import.component';
import { Subject, from } from 'rxjs';
import { DocumentationType } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { SortService } from 'app/foundation/service/sort.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { DocumentationButtonComponent } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { CourseTitleBarTitleComponent } from 'app/course/shared/course-title-bar-title/course-title-bar-title.component';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { PreparationPdfSelection } from '../pdf-upload-target-dialog/preparation-pdf-selection';
import { PdfDropZoneComponent } from '../pdf-drop-zone/pdf-drop-zone.component';
import { PdfUploadTarget, PdfUploadTargetDialogComponent } from '../pdf-upload-target-dialog/pdf-upload-target-dialog.component';
import { AttachmentVideoUnitService } from '../lecture-units/services/attachment-video-unit.service';
import { AttachmentVideoUnit } from 'app/lecture/shared/entities/lecture-unit/attachmentVideoUnit.model';
import { PDF_UPLOAD_CONFIRMATION_STATE_KEY, PdfUploadConfirmation } from 'app/lecture/manage/lecture-update/pdf-upload-confirmation.model';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiEmptyStateActionsDirective, TumAetUiEmptyStateComponent, TumAetUiEmptyStateDocumentationDirective } from '@tumaet/ui-angular/empty-state';
import { TumAetUiPopoverComponent, TumAetUiPopoverTriggerDirective } from '@tumaet/ui-angular/popover';
import { TumAetUiTableDirective, TumAetUiTableSortableColumnComponent } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';

export enum LectureDateFilter {
    PAST = 'filterPast',
    CURRENT = 'filterCurrent',
    FUTURE = 'filterFuture',
    UNSPECIFIED = 'filterUnspecifiedDates',
}

@Component({
    selector: 'jhi-lecture',
    templateUrl: './lecture.component.html',
    imports: [
        LectureImportComponent,
        TumAetUiButtonDirective,
        TumAetUiCheckboxComponent,
        TumAetUiDialogComponent,
        TumAetUiPopoverComponent,
        TumAetUiPopoverTriggerDirective,
        TumAetUiTableDirective,
        TumAetUiTableLayoutComponent,
        TumAetUiTableSortableColumnComponent,
        TranslateDirective,
        DocumentationButtonComponent,
        FaIconComponent,
        RouterLink,
        DeleteButtonDirective,
        ArtemisDatePipe,
        CourseTitleBarTitleComponent,
        CourseTitleBarTitleDirective,
        CourseTitleBarActionsDirective,
        PdfDropZoneComponent,
        PdfUploadTargetDialogComponent,
        ArtemisTranslatePipe,
        TumAetUiEmptyStateActionsDirective,
        TumAetUiEmptyStateComponent,
        TumAetUiEmptyStateDocumentationDirective,
    ],
})
export class LectureComponent implements OnInit, OnDestroy {
    private lectureService = inject(LectureService);
    private lectureApi = inject(LectureApi);
    private attachmentVideoUnitService = inject(AttachmentVideoUnitService);
    private route = inject(ActivatedRoute);
    private router = inject(Router);
    private alertService = inject(AlertService);
    private sortService = inject(SortService);
    private tumLiveUploadService = inject(TumLiveUploadService);

    private preparationSelection = this.router.currentNavigation()?.extras.info;

    readonly lectures = signal<Lecture[]>([]);
    isUploadingPdfs = signal(false);
    /** The PDFs dropped last; the dialog asks where they go. */
    readonly droppedPdfFiles = signal<File[]>([]);
    readonly isPdfUploadTargetDialogVisible = signal(false);
    readonly filteredLectures = signal<Lecture[]>([]);
    readonly loaded = signal(false);
    courseId!: number; // set in ngOnInit() from route params

    private dialogErrorSource = new Subject<string>();
    dialogError$ = this.dialogErrorSource.asObservable();

    activeFilters = new Set<LectureDateFilter>();
    predicate = 'id';
    ascending = true;

    readonly filterType = LectureDateFilter;
    readonly documentationType: DocumentationType = 'Lecture';

    // Icons
    faPlus = faPlus;
    faFileImport = faFileImport;
    faTrash = faTrash;
    faPencilAlt = faPencilAlt;
    faChalkboardTeacher = faChalkboardTeacher;
    faPuzzlePiece = faPuzzlePiece;
    faFilter = faFilter;

    ngOnInit() {
        this.courseId = Number(this.route.snapshot.paramMap.get('courseId'));
        this.loadAll();
    }

    ngOnDestroy(): void {
        this.dialogErrorSource.unsubscribe();
    }

    trackId(_index: number, item: Lecture) {
        return item.id;
    }

    /**
     * Opens the import modal and imports the selected lecture
     */
    readonly isImportDialogVisible = signal(false);

    openImportModal(): void {
        this.isImportDialogVisible.set(true);
    }

    importLecture(result: Lecture): void {
        this.isImportDialogVisible.set(false);
        this.lectureService.import(this.courseId, result.id!).subscribe({
            next: (lecture: Lecture) => {
                this.lectures.set([...this.lectures(), lecture]);
                void this.router.navigate(['course-management', lecture.course!.id, 'lectures', lecture.id]);
            },
            error: (error: HttpErrorResponse) => onError(this.alertService, error),
        });
    }

    private deleteLectureFromDisplayedLectures(lectureId: number) {
        this.dialogErrorSource.next('');
        this.lectures.set(this.lectures().filter((lecture) => lecture.id !== lectureId));
        this.applyFilters();
    }

    /**
     * Deletes Lecture
     * @param lectureId the id of the lecture
     */
    deleteLecture(lectureId: number, checks: { [key: string]: boolean } = {}) {
        this.lectureApi.deleteLecture(lectureId, !!checks.deleteTumLiveRecordings).subscribe({
            next: () => {
                this.deleteLectureFromDisplayedLectures(lectureId);
            },
            error: (error: HttpErrorResponse) => this.dialogErrorSource.next(error.message),
        });
    }

    /** The lectures with units that have a video Artemis uploaded to TUM.Live, also one that still converts; deleting one asks whether to delete the videos there too. */
    readonly tumLiveUploadLectureIds = signal<Set<number>>(new Set());

    /** Identifies the latest request for the uploaded units, so an older answer that arrives later does not replace a newer one. */
    private tumLiveUploadsSequence = 0;

    /** Set while reading the uploaded units failed: deleting any lecture then asks about TUM.Live, since it may have videos there. */
    readonly tumLiveUploadsUnknown = signal(false);

    private loadTumLiveUploads() {
        const sequence = ++this.tumLiveUploadsSequence;
        this.tumLiveUploadService.getUploadedUnits(this.courseId).subscribe({
            next: (units) => {
                if (sequence === this.tumLiveUploadsSequence) {
                    this.tumLiveUploadLectureIds.set(new Set(units.map((unit) => unit.lectureId)));
                    this.tumLiveUploadsUnknown.set(false);
                }
            },
            // Say so and ask for every lecture instead of acting as if there were none: deleting a lecture would then not ask about its videos in TUM.Live.
            error: (error: HttpErrorResponse) => {
                if (sequence === this.tumLiveUploadsSequence) {
                    this.tumLiveUploadsUnknown.set(true);
                    onError(this.alertService, error);
                }
            },
        });
    }

    /**
     * Toggles some filters for the lectures
     * @param filters The filters which should be toggled (activated if not already activated, and vice versa)
     */
    toggleFilters(filters: LectureDateFilter[]) {
        filters.forEach((f) => (this.activeFilters.has(f) ? this.activeFilters.delete(f) : this.activeFilters.add(f)));
        this.applyFilters();
    }

    sortRows() {
        this.sortService.sortByProperty(this.filteredLectures(), this.predicate, this.ascending);
    }

    private loadAll() {
        this.lectureService.findAllByCourseId(this.courseId).subscribe({
            next: (lectures: Lecture[]) => {
                this.loadTumLiveUploads();
                this.lectures.set(lectures);
                this.applyFilters();
                this.loaded.set(true);
                if (this.preparationSelection instanceof PreparationPdfSelection && this.preparationSelection.courseId === this.courseId) {
                    this.onPdfFilesDropped(this.preparationSelection.files);
                }
            },
            error: (res: HttpErrorResponse) => onError(this.alertService, res),
        });
    }

    /**
     * Updates the lectures to show by applying the filters and sorting them
     */
    private applyFilters(): void {
        if (this.activeFilters.size === 0) {
            // If no filters selected, show all lectures
            this.filteredLectures.set(this.lectures());
        } else {
            // Get the current system time
            const now = dayjs();
            // Initialize empty arrays for filtered Lectures
            let filteredLectures: Array<Lecture> = [];

            // update filteredLectures based on the selected filter option checkboxes
            const pastLectures = this.lectures().filter((lecture) => lecture.endDate?.isBefore(now));
            const currentLectures = this.lectures().filter((lecture) => {
                if (lecture.startDate && lecture.endDate) {
                    return lecture.startDate.isSameOrBefore(now) && lecture.endDate.isSameOrAfter(now);
                } else if (lecture.startDate) {
                    return lecture.startDate.isSameOrBefore(now);
                } else if (lecture.endDate) {
                    return lecture.endDate.isSameOrAfter(now);
                }
                return false;
            });
            const futureLectures = this.lectures().filter((lecture) => lecture.startDate?.isAfter(now));
            const unspecifiedDatesLectures = this.lectures().filter((lecture) => lecture.startDate === undefined && lecture.endDate === undefined);

            filteredLectures = this.activeFilters.has(LectureDateFilter.PAST) ? filteredLectures.concat(pastLectures) : filteredLectures;
            filteredLectures = this.activeFilters.has(LectureDateFilter.CURRENT) ? filteredLectures.concat(currentLectures) : filteredLectures;
            filteredLectures = this.activeFilters.has(LectureDateFilter.FUTURE) ? filteredLectures.concat(futureLectures) : filteredLectures;
            filteredLectures = this.activeFilters.has(LectureDateFilter.UNSPECIFIED) ? filteredLectures.concat(unspecifiedDatesLectures) : filteredLectures;
            this.filteredLectures.set(filteredLectures);
        }

        this.sortRows();
    }

    navigateToLectureCreationPage(): void {
        void this.router.navigate(['course-management', this.courseId, 'lectures', 'new'], {
            state: { existingLectures: this.lectures() },
        });
    }

    /**
     * Handles PDF files dropped on the drop zone
     * Opens a dialog to select target lecture (new or existing)
     */
    onPdfFilesDropped(files: File[]): void {
        this.droppedPdfFiles.set(files);
        this.isPdfUploadTargetDialogVisible.set(true);
    }

    onPdfDialogVisibilityChange(visible: boolean): void {
        this.isPdfUploadTargetDialogVisible.set(visible);
        if (!visible) {
            this.preparationSelection = undefined;
            this.droppedPdfFiles.set([]);
        }
    }

    onPdfUploadTargetSelected(target: PdfUploadTarget): void {
        const files = this.droppedPdfFiles();
        const fromPreparation = this.preparationSelection instanceof PreparationPdfSelection && this.preparationSelection.files === files;
        if (target.targetType === 'new' && target.newLectureTitle) {
            this.createLectureWithUnits(target.newLectureTitle, files, fromPreparation);
        } else if (target.targetType === 'existing' && target.lectureId) {
            this.createUnitsForExistingLecture(target.lectureId, files, fromPreparation);
        }
    }

    /**
     * Creates a new lecture with the given title and then creates attachment units for all files
     */
    private createLectureWithUnits(title: string, files: File[], fromPreparation: boolean): void {
        this.isUploadingPdfs.set(true);

        const lecture = new Lecture();
        lecture.title = title;
        lecture.course = new Course();
        lecture.course.id = this.courseId;

        this.lectureService
            .create(lecture)
            .pipe(
                concatMap((createdLecture: Lecture) => {
                    // Add the new lecture to the list
                    this.lectures.set([...this.lectures(), createdLecture]);
                    this.applyFilters();

                    // Create attachment units sequentially to maintain order
                    return from(files).pipe(
                        concatMap((file) => this.createAttachmentUnit(createdLecture.id!, file)),
                        toArray(),
                        map((units) => ({ lecture: createdLecture, units })),
                    );
                }),
            )
            .subscribe({
                next: ({ lecture: createdLecture, units }) => {
                    this.isUploadingPdfs.set(false);
                    this.confirmPdfUpload(createdLecture.id!, true, files, units, fromPreparation);
                },
                error: (error: HttpErrorResponse) => {
                    this.isUploadingPdfs.set(false);
                    onError(this.alertService, error);
                },
            });
    }

    /**
     * Creates attachment units for files in an existing lecture
     */
    private createUnitsForExistingLecture(lectureId: number, files: File[], fromPreparation: boolean): void {
        this.isUploadingPdfs.set(true);

        from(files)
            .pipe(
                concatMap((file) => this.createAttachmentUnit(lectureId, file)),
                toArray(),
            )
            .subscribe({
                next: (units) => {
                    this.isUploadingPdfs.set(false);
                    this.confirmPdfUpload(lectureId, false, files, units, fromPreparation);
                },
                error: (error: HttpErrorResponse) => {
                    this.isUploadingPdfs.set(false);
                    onError(this.alertService, error);
                },
            });
    }

    /** Confirms the saved batch on the page where the instructor started the upload. */
    private confirmPdfUpload(lectureId: number, lectureCreated: boolean, files: File[], units: AttachmentVideoUnit[], fromPreparation: boolean): void {
        const releaseDates = units.map((unit) => unit.releaseDate).filter((releaseDate): releaseDate is dayjs.Dayjs => !!releaseDate);
        const earliestReleaseDate = releaseDates.reduce<dayjs.Dayjs | undefined>((earliest, date) => (!earliest || date.isBefore(earliest) ? date : earliest), undefined);
        const confirmation: PdfUploadConfirmation = {
            lectureCreated,
            fileNames: files.map((file) => file.name),
            releaseDate: earliestReleaseDate?.toISOString(),
        };
        const state = { [PDF_UPLOAD_CONFIRMATION_STATE_KEY]: confirmation };
        if (fromPreparation) {
            void this.router.navigate(['/course-management', this.courseId, 'onboarding'], { queryParams: { lecture: lectureId, unit: units[0]?.id }, state });
        } else {
            void this.router.navigate(['course-management', this.courseId, 'lectures', lectureId, 'edit'], { state });
        }
    }

    /**
     * Creates a single attachment unit for a file
     */
    private createAttachmentUnit(lectureId: number, file: File) {
        return this.attachmentVideoUnitService.createAttachmentVideoUnitFromFile(lectureId, file);
    }
}
