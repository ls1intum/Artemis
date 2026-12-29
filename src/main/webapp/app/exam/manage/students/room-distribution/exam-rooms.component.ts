import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { HttpResponse } from '@angular/common/http';
import { ActivatedRoute } from '@angular/router';
import { Observable, Subscription } from 'rxjs';
import { faDownload } from '@fortawesome/free-solid-svg-icons/faDownload';
import { faEllipsisVertical } from '@fortawesome/free-solid-svg-icons/faEllipsisVertical';
import { faEye } from '@fortawesome/free-solid-svg-icons/faEye';
import { faFileImport } from '@fortawesome/free-solid-svg-icons/faFileImport';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { faXmark } from '@fortawesome/free-solid-svg-icons/faXmark';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiAccordionComponent, TumAetUiAccordionPanelComponent } from '@tumaet/ui-angular/accordion';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiMenuComponent, TumAetUiMenuItemDirective, TumAetUiMenuSeparatorComponent, TumAetUiMenuTriggerDirective } from '@tumaet/ui-angular/menu';
import { TumAetUiMessageComponent, TumAetUiMessageSeverity } from '@tumaet/ui-angular/message';
import { TumAetUiTableDirective, TumAetUiTableSortEvent, TumAetUiTableSortableColumnComponent } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableEmptyLayoutActionsDirective, TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { AccountService } from 'app/core/auth/account.service';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { TranslateService } from '@ngx-translate/core';
import { downloadFile } from 'app/foundation/util/download.util';
import { AdminExamRoomManagementApi } from 'app/openapi/api/admin-exam-room-management-api';
import { ExamRoomManagementApi } from 'app/openapi/api/exam-room-management-api';
import { ExamRoom } from 'app/openapi/model/exam-room';
import { ExamRoomDetails } from 'app/openapi/model/exam-room-details';
import { ExamRoomImportPreview } from 'app/openapi/model/exam-room-import-preview';
import { ExamRoomOverview } from 'app/openapi/model/exam-room-overview';
import { SEAT_SIZE_PX, SeatKind, buildSeatPlan } from 'app/exam/manage/students/room-distribution/exam-room-seat-plan.util';

/** The name of the layout that the room distribution uses unless an exam names another one. */
const DEFAULT_LAYOUT_NAME = 'default';
const TRANSLATION_PREFIX = 'artemisApp.examRooms.management';

interface ExamRoomTableRow {
    room: ExamRoom;
    roomNumber: string;
    name: string;
    shortName: string;
    building: string;
    /** Undefined when the room has no default layout, so students cannot be distributed to it. */
    defaultCapacity?: number;
    maxCapacity: number;
    numberOfExams: number;
}

type SortField = 'roomNumber' | 'name' | 'shortName' | 'building' | 'defaultCapacity' | 'maxCapacity';

interface PageMessage {
    severity: TumAetUiMessageSeverity;
    key: string;
    params?: Record<string, unknown>;
}

/**
 * Lists the exam rooms with their capacities and shows the seating plan of each room.
 * Administrators also import rooms from JSON or ZIP files, export them in the same format and delete them.
 * Instructors reach the page from an exam, whose course and exam ids arrive as query parameters, and can only view the rooms.
 */
@Component({
    selector: 'jhi-exam-rooms',
    templateUrl: './exam-rooms.component.html',
    styleUrl: './exam-rooms.component.css',
    changeDetection: ChangeDetectionStrategy.OnPush,
    providers: [TumAetUiConfirmationService],
    imports: [
        ArtemisTranslatePipe,
        FaIconComponent,
        TumAetUiAccordionComponent,
        TumAetUiAccordionPanelComponent,
        TumAetUiButtonDirective,
        TumAetUiConfirmDialogComponent,
        TumAetUiDialogComponent,
        TumAetUiMenuComponent,
        TumAetUiMenuItemDirective,
        TumAetUiMenuSeparatorComponent,
        TumAetUiMenuTriggerDirective,
        TumAetUiMessageComponent,
        TumAetUiTableDirective,
        TumAetUiTableEmptyLayoutActionsDirective,
        TumAetUiTableLayoutComponent,
        TumAetUiTableSortableColumnComponent,
        TumAetUiTagComponent,
        TumAetUiTooltipDirective,
        TranslateDirective,
    ],
})
export class ExamRoomsComponent {
    private readonly examRoomApi = inject(ExamRoomManagementApi);
    private readonly adminExamRoomApi = inject(AdminExamRoomManagementApi);
    private readonly confirmationService = inject(TumAetUiConfirmationService);
    private readonly translateService = inject(TranslateService);
    private readonly route = inject(ActivatedRoute);
    private readonly accountService = inject(AccountService);

    protected readonly faDownload = faDownload;
    protected readonly faEllipsisVertical = faEllipsisVertical;
    protected readonly faEye = faEye;
    protected readonly faFileImport = faFileImport;
    protected readonly faTrash = faTrash;
    protected readonly faXmark = faXmark;
    protected readonly seatSize = SEAT_SIZE_PX;
    protected readonly t = TRANSLATION_PREFIX;
    protected readonly legendKinds: SeatKind[] = ['usable', 'defect', 'noTable', 'wheelchair'];
    protected readonly listedKinds: Exclude<SeatKind, 'usable'>[] = ['defect', 'noTable', 'wheelchair'];

    /** Only administrators import, export and delete rooms; instructors view them in the context of an exam. */
    readonly isAdmin = this.accountService.isAdmin();
    private readonly courseId = toId(this.route.snapshot.queryParamMap.get('courseId'));
    private readonly examId = toId(this.route.snapshot.queryParamMap.get('examId'));

    readonly overview = signal<ExamRoomOverview | undefined>(undefined);
    readonly isLoading = signal(true);
    readonly loadFailed = signal(false);
    readonly message = signal<PageMessage | undefined>(undefined);
    readonly isBusy = signal(false);

    readonly sortField = signal<SortField>('roomNumber');
    readonly sortOrder = signal(1);

    readonly tableRows = computed<ExamRoomTableRow[]>(() => {
        const rows = (this.overview()?.newestUniqueExamRooms ?? []).map(toTableRow);
        const field = this.sortField();
        const order = this.sortOrder();
        return rows.sort((first, second) => order * compareValues(first[field], second[field]));
    });

    readonly summary = computed(() => {
        const rows = this.tableRows();
        return {
            rooms: rows.length,
            defaultCapacity: rows.reduce((sum, row) => sum + (row.defaultCapacity ?? 0), 0),
            maxCapacity: rows.reduce((sum, row) => sum + row.maxCapacity, 0),
        };
    });

    readonly numberOfOldVersions = computed(() => this.overview()?.numberOfOutdatedAndUnusedVersions ?? 0);

    // The seating plan dialog
    readonly viewVisible = signal(false);
    readonly viewedRoom = signal<ExamRoomTableRow | undefined>(undefined);
    readonly roomDetails = signal<ExamRoomDetails | undefined>(undefined);
    readonly roomDetailsFailed = signal(false);
    readonly seatPlan = computed(() => {
        const details = this.roomDetails();
        return details ? buildSeatPlan(details) : undefined;
    });
    readonly layouts = computed(() =>
        (this.roomDetails()?.layoutStrategies ?? [])
            .map((layout) => ({ name: layout.name, capacity: layout.capacity ?? 0, isDefault: isDefaultLayout(layout.name) }))
            .sort((first, second) => compareValues(first.name, second.name)),
    );

    /** The running request for a seating plan, which opening another room makes obsolete. */
    private detailsSubscription?: Subscription;

    // The import dialog
    readonly importVisible = signal(false);
    readonly selectedFiles = signal<File[]>([]);
    readonly importPreview = signal<ExamRoomImportPreview | undefined>(undefined);
    readonly isChecking = signal(false);
    readonly checkFailed = signal(false);
    readonly isSaving = signal(false);
    /** The running check, which a newer selection or closing the dialog makes obsolete. */
    private checkSubscription?: Subscription;
    // The server leaves out empty lists, so a preview without problems has no "errors" and one without rooms has no "rooms".
    readonly previewRooms = computed(() => this.importPreview()?.rooms ?? []);
    readonly previewErrors = computed(() => this.importPreview()?.errors ?? []);
    readonly previewCounts = computed(() => {
        const rooms = this.previewRooms();
        const replaced = rooms.filter((room) => room.replacesExistingRoom).length;
        return { count: rooms.length, new: rooms.length - replaced, replaced };
    });
    readonly canSave = computed(() => {
        return this.previewRooms().length > 0 && this.previewErrors().length === 0 && !this.isSaving() && !this.isChecking();
    });

    constructor() {
        this.loadOverview();
    }

    /** Loads the newest version of every room. Instructors need the exam context to see them. */
    loadOverview(): void {
        const overview$ = this.isAdmin
            ? this.adminExamRoomApi.getAdminExamRoomOverview()
            : this.withExamContext((courseId, examId) => this.examRoomApi.getExamRoomOverview(courseId, examId));
        if (!overview$) {
            this.isLoading.set(false);
            this.loadFailed.set(true);
            return;
        }
        this.isLoading.set(true);
        overview$.subscribe({
            next: (overview) => {
                this.overview.set(overview);
                this.loadFailed.set(false);
                this.isLoading.set(false);
            },
            error: () => {
                this.loadFailed.set(true);
                this.isLoading.set(false);
            },
        });
    }

    protected onSort(event: TumAetUiTableSortEvent): void {
        this.sortField.set(event.field as SortField);
        this.sortOrder.set(event.order);
    }

    protected dismissMessage(): void {
        this.message.set(undefined);
    }

    /** Opens the seating plan of a room and loads its seats. */
    openRoom(row: ExamRoomTableRow): void {
        this.detailsSubscription?.unsubscribe();
        this.viewedRoom.set(row);
        this.roomDetails.set(undefined);
        this.roomDetailsFailed.set(false);
        this.viewVisible.set(true);
        const details$ = this.isAdmin
            ? this.adminExamRoomApi.getAdminExamRoomDetails(row.roomNumber)
            : this.withExamContext((courseId, examId) => this.examRoomApi.getExamRoomDetails(row.roomNumber, courseId, examId));
        this.detailsSubscription = details$?.subscribe({
            next: (details) => this.roomDetails.set(details),
            error: () => this.roomDetailsFailed.set(true),
        });
    }

    openImportDialog(): void {
        this.resetImport();
        this.importVisible.set(true);
    }

    /**
     * Adds the chosen files to the files already selected in this dialog and checks all of them again.
     * The file name is the room number, so a file with the name of a selected file is the same room and takes its place instead of being added twice.
     */
    onFilesSelected(event: Event): void {
        const input = event.target as HTMLInputElement;
        const files = Array.from(input.files ?? []);
        // Clear the input so that selecting the same files again, e.g. after fixing them, triggers another check.
        input.value = '';
        if (!files.length) {
            return;
        }
        const newNames = new Set(files.map((file) => fileKey(file)));
        this.selectedFiles.set([...this.selectedFiles().filter((file) => !newNames.has(fileKey(file))), ...files]);
        this.checkSelectedFiles();
    }

    /** Removes a file from the selection and checks the remaining files again. */
    removeFile(file: File): void {
        this.selectedFiles.set(this.selectedFiles().filter((selected) => selected !== file));
        if (this.selectedFiles().length) {
            this.checkSelectedFiles();
        } else {
            this.checkSubscription?.unsubscribe();
            this.importPreview.set(undefined);
            this.checkFailed.set(false);
        }
    }

    /** Checks the selected files on the server, which reports the rooms it would save and every problem it found, without saving anything. */
    private checkSelectedFiles(): void {
        const files = this.selectedFiles();
        this.checkSubscription?.unsubscribe();
        this.importPreview.set(undefined);
        this.checkFailed.set(false);
        this.isChecking.set(true);
        this.checkSubscription = this.adminExamRoomApi.previewExamRoomUpload(files).subscribe({
            next: (preview) => {
                this.importPreview.set(preview);
                this.isChecking.set(false);
            },
            error: () => {
                this.checkFailed.set(true);
                this.isChecking.set(false);
            },
        });
    }

    saveImport(): void {
        if (!this.canSave()) {
            return;
        }
        this.isSaving.set(true);
        this.adminExamRoomApi.uploadExamRooms(this.selectedFiles()).subscribe({
            next: (information) => {
                this.isSaving.set(false);
                this.importVisible.set(false);
                this.resetImport();
                this.message.set({
                    severity: 'success',
                    key: `${TRANSLATION_PREFIX}.importDialog.saved`,
                    params: { files: information.uploadedFileName, rooms: information.numberOfUploadedRooms ?? 0, replaced: information.numberOfReplacedRooms ?? 0 },
                });
                this.loadOverview();
            },
            // The global error handler shows the reason, e.g. a file that changed since it was checked.
            error: () => this.isSaving.set(false),
        });
    }

    protected resetImport(): void {
        this.checkSubscription?.unsubscribe();
        this.selectedFiles.set([]);
        this.importPreview.set(undefined);
        this.isChecking.set(false);
        this.checkFailed.set(false);
    }

    exportRoom(row: ExamRoomTableRow): void {
        this.download(this.adminExamRoomApi.exportExamRoom(row.roomNumber), `${row.roomNumber}.json`);
    }

    exportAllRooms(): void {
        this.download(this.adminExamRoomApi.exportAllExamRooms(), 'exam-rooms.zip');
    }

    private download(response$: Observable<HttpResponse<Blob>>, fallbackFileName: string): void {
        this.isBusy.set(true);
        response$.subscribe({
            next: (response) => {
                this.isBusy.set(false);
                if (!response.body) {
                    this.message.set({ severity: 'error', key: `${TRANSLATION_PREFIX}.exportError` });
                    return;
                }
                const fileName = response.headers.get('filename') ?? fallbackFileName;
                downloadFile(response.body, fileName);
                this.message.set({ severity: 'success', key: `${TRANSLATION_PREFIX}.exported`, params: { fileName } });
            },
            error: () => this.isBusy.set(false),
        });
    }

    confirmDeleteRoom(row: ExamRoomTableRow): void {
        if (row.numberOfExams > 0) {
            return;
        }
        this.confirmationService.confirm({
            key: 'examRooms',
            header: this.translateService.instant(`${TRANSLATION_PREFIX}.deleteRoom.title`),
            message: this.translateService.instant(`${TRANSLATION_PREFIX}.deleteRoom.message`, { name: row.name, roomNumber: row.roomNumber }),
            acceptLabel: this.translateService.instant(`${TRANSLATION_PREFIX}.delete`),
            rejectLabel: this.translateService.instant(`${TRANSLATION_PREFIX}.cancel`),
            acceptSeverity: 'danger',
            accept: () => this.deleteRoom(row),
        });
    }

    private deleteRoom(row: ExamRoomTableRow): void {
        this.isBusy.set(true);
        this.adminExamRoomApi.deleteExamRoom(row.roomNumber).subscribe({
            next: () => {
                this.isBusy.set(false);
                this.message.set({ severity: 'success', key: `${TRANSLATION_PREFIX}.deleteRoom.deleted`, params: { name: row.name } });
                this.loadOverview();
            },
            error: () => this.isBusy.set(false),
        });
    }

    confirmDeleteOldVersions(): void {
        const count = this.numberOfOldVersions();
        if (!count) {
            return;
        }
        this.confirmationService.confirm({
            key: 'examRooms',
            header: this.translateService.instant(`${TRANSLATION_PREFIX}.deleteOldVersionsDialog.title`),
            message: this.translateService.instant(`${TRANSLATION_PREFIX}.deleteOldVersionsDialog.message`, { count }),
            acceptLabel: this.translateService.instant(`${TRANSLATION_PREFIX}.delete`),
            rejectLabel: this.translateService.instant(`${TRANSLATION_PREFIX}.cancel`),
            acceptSeverity: 'danger',
            accept: () => this.deleteOldVersions(),
        });
    }

    private deleteOldVersions(): void {
        this.isBusy.set(true);
        this.adminExamRoomApi.deleteAllOutdatedAndUnusedExamRooms().subscribe({
            next: (summary) => {
                this.isBusy.set(false);
                this.message.set({ severity: 'success', key: `${TRANSLATION_PREFIX}.deleteOldVersionsDialog.deleted`, params: { count: summary.numberOfDeletedExamRooms ?? 0 } });
                this.loadOverview();
            },
            error: () => this.isBusy.set(false),
        });
    }

    private withExamContext<T>(request: (courseId: number, examId: number) => Observable<T>): Observable<T> | undefined {
        return this.courseId !== undefined && this.examId !== undefined ? request(this.courseId, this.examId) : undefined;
    }
}

/** The server finds the default layout by its name without regard to case, so the client does too. */
function isDefaultLayout(name: string): boolean {
    return name.toLowerCase() === DEFAULT_LAYOUT_NAME;
}

/** Room numbers are compared without case on the server, so file names are too. */
function fileKey(file: File): string {
    return file.name.toLowerCase();
}

function toId(value: string | null): number | undefined {
    const id = Number(value);
    return value && Number.isInteger(id) && id > 0 ? id : undefined;
}

function toTableRow(room: ExamRoom): ExamRoomTableRow {
    // The server leaves out the empty list of a room without layouts.
    const layouts = room.layoutStrategies ?? [];
    const capacities = layouts.map((layout) => layout.capacity ?? 0);
    return {
        room,
        roomNumber: room.roomNumber,
        name: room.name,
        shortName: room.alternativeName ?? '',
        building: room.building,
        defaultCapacity: layouts.find((layout) => isDefaultLayout(layout.name))?.capacity,
        maxCapacity: capacities.length ? Math.max(...capacities) : 0,
        numberOfExams: room.numberOfExams ?? 0,
    };
}

/** Orders numbers by value and text naturally, so that room 2 comes before room 10. Missing values come first. */
function compareValues(first: string | number | undefined, second: string | number | undefined): number {
    if (first === second) {
        return 0;
    }
    if (first === undefined) {
        return -1;
    }
    if (second === undefined) {
        return 1;
    }
    if (typeof first === 'number' && typeof second === 'number') {
        return first - second;
    }
    return String(first).localeCompare(String(second), undefined, { numeric: true, sensitivity: 'base' });
}
