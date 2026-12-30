import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpHeaders, HttpResponse } from '@angular/common/http';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TumAetUiConfirmationRequest, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { AccountService } from 'app/core/auth/account.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { ExamRoomsComponent } from 'app/exam/manage/students/room-distribution/exam-rooms.component';
import * as downloadUtil from 'app/foundation/util/download.util';
import { AdminExamRoomManagementApi } from 'app/openapi/api/admin-exam-room-management-api';
import { ExamRoomManagementApi } from 'app/openapi/api/exam-room-management-api';
import { ExamRoom } from 'app/openapi/model/exam-room';
import { ExamRoomDetails } from 'app/openapi/model/exam-room-details';
import { ExamRoomImportPreview } from 'app/openapi/model/exam-room-import-preview';
import { ExamRoomOverview } from 'app/openapi/model/exam-room-overview';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

const AUDIMAX: ExamRoom = {
    roomNumber: '5602.EG.001',
    alternativeName: 'MW 0001',
    name: 'Audimax',
    building: '5602',
    numberOfSeats: 10,
    layoutStrategies: [
        { name: 'default', type: 'RELATIVE_DISTANCE', capacity: 4 },
        { name: 'wide', type: 'RELATIVE_DISTANCE', capacity: 2 },
        { name: 'all', type: 'FIXED_SELECTION', capacity: 9 },
    ],
    numberOfExams: 0,
};

const SMALL_ROOM: ExamRoom = {
    roomNumber: '10.01.002',
    name: 'Seminar room',
    building: '10',
    numberOfSeats: 3,
    layoutStrategies: [{ name: 'some', type: 'FIXED_SELECTION', capacity: 3 }],
    numberOfExams: 2,
};

const OTHER_ROOM: ExamRoom = {
    roomNumber: '2.01.002',
    name: 'Another room',
    building: '2',
    numberOfSeats: 1,
    // The server finds the default layout without regard to case
    layoutStrategies: [{ name: 'Default', type: 'FIXED_SELECTION', capacity: 1 }],
    numberOfExams: 0,
};

const OVERVIEW: ExamRoomOverview = { newestUniqueExamRooms: [AUDIMAX, SMALL_ROOM, OTHER_ROOM], numberOfOutdatedAndUnusedVersions: 3 };

const DETAILS: ExamRoomDetails = {
    roomNumber: AUDIMAX.roomNumber,
    name: AUDIMAX.name,
    building: AUDIMAX.building,
    layoutStrategies: AUDIMAX.layoutStrategies,
    rows: [
        {
            label: 'A',
            y: 0,
            seats: [
                { label: '1', condition: 'USABLE', x: 0 },
                { label: '2', condition: 'DEFECT', x: 1 },
                { label: '3', condition: 'DEFECT', x: 2 },
            ],
        },
        {
            label: 'B',
            y: 2,
            seats: [
                { label: '1', condition: 'WHEELCHAIR', x: 0.5 },
                { label: '2', condition: 'NO_TABLE', x: 1.5 },
            ],
        },
    ],
};

describe('ExamRoomsComponent', () => {
    let fixture: ComponentFixture<ExamRoomsComponent>;
    let component: ExamRoomsComponent;
    let accountService: MockAccountService;
    let alertService: AlertService;
    let confirmation: TumAetUiConfirmationRequest | undefined;

    const examRoomApi = {
        getExamRoomOverview: vi.fn(),
        getExamRoomDetails: vi.fn(),
    };
    const adminExamRoomApi = {
        getAdminExamRoomOverview: vi.fn(),
        getAdminExamRoomDetails: vi.fn(),
        previewExamRoomUpload: vi.fn(),
        uploadExamRooms: vi.fn(),
        exportExamRoom: vi.fn(),
        exportAllExamRooms: vi.fn(),
        deleteExamRoom: vi.fn(),
        deleteAllOutdatedAndUnusedExamRooms: vi.fn(),
    };

    async function setUp(options: { admin: boolean; queryParams?: Record<string, string> }) {
        await TestBed.configureTestingModule({
            imports: [ExamRoomsComponent],
            providers: [
                { provide: AccountService, useClass: MockAccountService },
                { provide: AlertService, useClass: MockAlertService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap(options.queryParams ?? {}) } } },
                { provide: ExamRoomManagementApi, useValue: examRoomApi },
                { provide: AdminExamRoomManagementApi, useValue: adminExamRoomApi },
            ],
        }).compileComponents();
        accountService = TestBed.inject(AccountService) as unknown as MockAccountService;
        accountService.isAdmin.set(options.admin);
        alertService = TestBed.inject(AlertService);
        vi.spyOn(alertService, 'success');
        vi.spyOn(alertService, 'error');

        fixture = TestBed.createComponent(ExamRoomsComponent);
        component = fixture.componentInstance;
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
        vi.spyOn(confirmationService, 'confirm').mockImplementation((request) => (confirmation = request));
        fixture.detectChanges();
    }

    beforeEach(() => {
        confirmation = undefined;
        adminExamRoomApi.getAdminExamRoomOverview.mockReturnValue(of(OVERVIEW));
        examRoomApi.getExamRoomOverview.mockReturnValue(of(OVERVIEW));
    });

    afterEach(() => {
        vi.restoreAllMocks();
        vi.clearAllMocks();
    });

    describe('as an administrator', () => {
        beforeEach(async () => await setUp({ admin: true }));

        it('loads all rooms and computes their capacities', () => {
            expect(adminExamRoomApi.getAdminExamRoomOverview).toHaveBeenCalledOnce();
            expect(examRoomApi.getExamRoomOverview).not.toHaveBeenCalled();

            const audimax = component.tableRows().find((row) => row.roomNumber === AUDIMAX.roomNumber)!;
            expect(audimax.defaultCapacity).toBe(4);
            expect(audimax.maxCapacity).toBe(9);
            expect(audimax.shortName).toBe('MW 0001');
            const smallRoom = component.tableRows().find((row) => row.roomNumber === SMALL_ROOM.roomNumber)!;
            expect(smallRoom.defaultCapacity).toBeUndefined();
            expect(component.summary()).toEqual({ rooms: 3, defaultCapacity: 5, maxCapacity: 13 });
            expect(component.numberOfOldVersions()).toBe(3);
        });

        it('sorts room numbers naturally and by capacity', () => {
            expect(component.tableRows().map((row) => row.roomNumber)).toEqual(['2.01.002', '10.01.002', '5602.EG.001']);

            component['onSort']({ field: 'maxCapacity', order: -1 });
            expect(component.tableRows().map((row) => row.maxCapacity)).toEqual([9, 3, 1]);

            component['onSort']({ field: 'defaultCapacity', order: 1 });
            // A room without a default layout has no default capacity and comes last.
            expect(component.tableRows().map((row) => row.defaultCapacity)).toEqual([1, 4, undefined]);
        });

        it('shows the seating plan of a room', () => {
            adminExamRoomApi.getAdminExamRoomDetails.mockReturnValue(of(DETAILS));
            const row = component.tableRows().find((tableRow) => tableRow.roomNumber === AUDIMAX.roomNumber)!;

            component.openRoom(row);

            expect(adminExamRoomApi.getAdminExamRoomDetails).toHaveBeenCalledWith(AUDIMAX.roomNumber);
            expect(component.viewVisible()).toBe(true);
            const plan = component.seatPlan()!;
            expect(plan.numberOfSeats).toBe(5);
            expect(plan.rows).toHaveLength(2);
            expect(plan.counts).toEqual({ usable: 1, defect: 2, noTable: 1, wheelchair: 1 });
            expect(plan.seatsByKind.defect).toEqual([{ row: 1, labels: ['2', '3'], labelList: '2, 3' }]);
            expect(plan.seatsByKind.wheelchair).toEqual([{ row: 2, labels: ['1'], labelList: '1' }]);
            expect(component.layouts().map((layout) => layout.name)).toEqual(['all', 'default', 'wide']);
        });

        it('ignores the seating plan of a room when another room was opened in the meantime', () => {
            const lateDetails = new Subject<ExamRoomDetails>();
            const otherDetails: ExamRoomDetails = { roomNumber: OTHER_ROOM.roomNumber, name: OTHER_ROOM.name, building: OTHER_ROOM.building, layoutStrategies: [], rows: [] };
            adminExamRoomApi.getAdminExamRoomDetails.mockReturnValueOnce(lateDetails).mockReturnValueOnce(of(otherDetails));
            const rowOf = (room: ExamRoom) => component.tableRows().find((row) => row.roomNumber === room.roomNumber)!;

            component.openRoom(rowOf(AUDIMAX));
            component.openRoom(rowOf(OTHER_ROOM));
            lateDetails.next(DETAILS);

            expect(component.viewedRoom()?.roomNumber).toBe(OTHER_ROOM.roomNumber);
            expect(component.roomDetails()).toEqual(otherDetails);
        });

        it('reports a seating plan that cannot be loaded', () => {
            adminExamRoomApi.getAdminExamRoomDetails.mockReturnValue(throwError(() => new Error('not found')));

            component.openRoom(component.tableRows()[0]);

            expect(component.roomDetailsFailed()).toBe(true);
            expect(component.seatPlan()).toBeUndefined();
        });

        it('checks the selected files and saves them only when they are valid', () => {
            const file = new File(['{}'], '5602.EG.001.json', { type: 'application/json' });
            adminExamRoomApi.previewExamRoomUpload.mockReturnValue(
                of({
                    rooms: [
                        { fileName: '5602.EG.001.json', room: AUDIMAX, replacesExistingRoom: true },
                        { fileName: 'new.json', room: OTHER_ROOM, replacesExistingRoom: false },
                    ],
                    errors: [],
                }),
            );
            adminExamRoomApi.uploadExamRooms.mockReturnValue(of({ uploadedFileName: file.name, numberOfUploadedRooms: 2, uploadedRoomNames: [], numberOfReplacedRooms: 1 }));

            component.openImportDialog();
            component.onFilesSelected(fileSelection([file]));

            expect(adminExamRoomApi.previewExamRoomUpload).toHaveBeenCalledWith([file]);
            expect(component.previewCounts()).toEqual({ count: 2, new: 1, replaced: 1 });
            expect(component.canSave()).toBe(true);

            component.saveImport();

            expect(adminExamRoomApi.uploadExamRooms).toHaveBeenCalledWith([file]);
            expect(component.importVisible()).toBe(false);
            expect(alertService.success).toHaveBeenCalledExactlyOnceWith('artemisApp.examRooms.management.importDialog.saved', { files: file.name, rooms: 2, replaced: 1 });
            expect(adminExamRoomApi.getAdminExamRoomOverview).toHaveBeenCalledTimes(2);
        });

        it('saves a preview whose empty list of problems the server left out', () => {
            // The server serialises with NON_EMPTY, so a preview without problems has no "errors" property at all.
            adminExamRoomApi.previewExamRoomUpload.mockReturnValue(of({ rooms: [{ fileName: 'a.json', room: OTHER_ROOM }] } as unknown as ExamRoomImportPreview));

            component.openImportDialog();
            component.onFilesSelected(fileSelection([new File(['{}'], 'a.json')]));
            fixture.detectChanges();

            expect(component.previewErrors()).toEqual([]);
            expect(component.previewCounts()).toEqual({ count: 1, new: 1, replaced: 0 });
            expect(component.canSave()).toBe(true);
        });

        it('shows only the problems of a preview whose empty list of rooms the server left out', () => {
            adminExamRoomApi.previewExamRoomUpload.mockReturnValue(
                of({ errors: [{ fileName: 'b.json', errorKey: 'room.invalidJson', params: { roomNumber: 'b', details: 'x' } }] } as unknown as ExamRoomImportPreview),
            );

            component.openImportDialog();
            component.onFilesSelected(fileSelection([new File(['{'], 'b.json')]));
            fixture.detectChanges();

            expect(document.querySelector('[data-testid="exam-room-import-errors"]')?.textContent).toContain('error.room.invalidJson');
            expect(document.querySelector('[data-testid="exam-room-import-preview"]')).toBeNull();
            expect(component.canSave()).toBe(false);
        });

        it('shows rooms and rows whose empty lists the server left out', () => {
            const roomWithoutLayouts = { roomNumber: '0.01', name: 'Empty', building: 'B1', numberOfSeats: 0 } as unknown as ExamRoom;
            adminExamRoomApi.getAdminExamRoomOverview.mockReturnValue(of({ newestUniqueExamRooms: [roomWithoutLayouts] } as unknown as ExamRoomOverview));
            component.loadOverview();

            const row = component.tableRows()[0];
            expect(row.defaultCapacity).toBeUndefined();
            expect(row.maxCapacity).toBe(0);

            adminExamRoomApi.getAdminExamRoomDetails.mockReturnValue(of({ ...roomWithoutLayouts, rows: [{ label: 'A', y: 0 }] } as unknown as ExamRoomDetails));
            component.openRoom(row);

            expect(component.seatPlan()?.rows).toHaveLength(1);
            expect(component.seatPlan()?.numberOfSeats).toBe(0);
            expect(component.layouts()).toEqual([]);
        });

        it('adds files to the selection, lets a file with the same name take the place of the selected one and removes files', () => {
            adminExamRoomApi.previewExamRoomUpload.mockReturnValue(of({ rooms: [{ fileName: 'a.json', room: OTHER_ROOM }] }));
            const first = new File(['{}'], '0.01.json');
            const second = new File(['{}'], 'rooms.zip');
            const sameRoomAgain = new File(['{ }'], '0.01.JSON');

            component.openImportDialog();
            component.onFilesSelected(fileSelection([first]));
            component.onFilesSelected(fileSelection([second]));
            expect(component.selectedFiles()).toEqual([first, second]);
            expect(adminExamRoomApi.previewExamRoomUpload).toHaveBeenLastCalledWith([first, second]);

            // Selecting the same room again does not send it twice, so the server reports no duplicate and does not count it as replaced.
            component.onFilesSelected(fileSelection([sameRoomAgain]));
            expect(component.selectedFiles()).toEqual([second, sameRoomAgain]);
            expect(adminExamRoomApi.previewExamRoomUpload).toHaveBeenLastCalledWith([second, sameRoomAgain]);

            component.removeFile(second);
            expect(adminExamRoomApi.previewExamRoomUpload).toHaveBeenLastCalledWith([sameRoomAgain]);
            expect(adminExamRoomApi.previewExamRoomUpload).toHaveBeenCalledTimes(4);

            component.removeFile(sameRoomAgain);
            expect(component.selectedFiles()).toEqual([]);
            expect(component.importPreview()).toBeUndefined();
            expect(component.canSave()).toBe(false);
            expect(adminExamRoomApi.previewExamRoomUpload).toHaveBeenCalledTimes(4);
        });

        it('ignores the result of a check that a closed dialog made obsolete', () => {
            const pendingPreview = new Subject<ExamRoomImportPreview>();
            adminExamRoomApi.previewExamRoomUpload.mockReturnValue(pendingPreview);

            component.openImportDialog();
            component.onFilesSelected(fileSelection([new File(['{}'], 'a.json')]));
            expect(component.isChecking()).toBe(true);

            component.openImportDialog();
            pendingPreview.next({ rooms: [{ fileName: 'a.json', room: OTHER_ROOM, replacesExistingRoom: false }], errors: [] });

            expect(component.selectedFiles()).toEqual([]);
            expect(component.importPreview()).toBeUndefined();
            expect(component.isChecking()).toBe(false);
        });

        it('does not save files with problems', () => {
            adminExamRoomApi.previewExamRoomUpload.mockReturnValue(
                of({
                    rooms: [{ fileName: 'a.json', room: AUDIMAX, replacesExistingRoom: false }],
                    errors: [{ fileName: 'b.json', errorKey: 'room.invalidJson', params: { roomNumber: 'b', details: 'Unrecognized field "seat"' } }],
                }),
            );

            component.openImportDialog();
            component.onFilesSelected(fileSelection([new File(['{}'], 'a.json'), new File(['{'], 'b.json')]));
            fixture.detectChanges();

            expect(component.canSave()).toBe(false);
            component.saveImport();
            expect(adminExamRoomApi.uploadExamRooms).not.toHaveBeenCalled();
        });

        it('asks for fewer files instead of sending more files than the server accepts', () => {
            adminExamRoomApi.previewExamRoomUpload.mockReturnValue(of({ rooms: [{ fileName: '0.json', room: OTHER_ROOM }] }));
            component.openImportDialog();
            const files = Array.from({ length: 51 }, (_, index) => new File(['{}'], `${index}.json`));
            const message = () => document.querySelector('[data-testid="exam-room-too-many-files"]');

            component.onFilesSelected(fileSelection(files));
            fixture.detectChanges();

            expect(adminExamRoomApi.previewExamRoomUpload).not.toHaveBeenCalled();
            expect(message()).not.toBeNull();
            expect(component.canSave()).toBe(false);

            component.removeFile(files[50]);
            fixture.detectChanges();

            expect(adminExamRoomApi.previewExamRoomUpload).toHaveBeenCalledExactlyOnceWith(files.slice(0, 50));
            expect(message()).toBeNull();
            expect(component.canSave()).toBe(true);
        });

        it('reports files that cannot be checked and ignores an empty selection', () => {
            adminExamRoomApi.previewExamRoomUpload.mockReturnValue(throwError(() => new Error('too large')));

            component.onFilesSelected(fileSelection([]));
            expect(adminExamRoomApi.previewExamRoomUpload).not.toHaveBeenCalled();

            component.onFilesSelected(fileSelection([new File(['{}'], 'a.json')]));
            expect(component.checkFailed()).toBe(true);
            expect(component.canSave()).toBe(false);
        });

        it('keeps the import dialog open when saving fails', () => {
            adminExamRoomApi.previewExamRoomUpload.mockReturnValue(of({ rooms: [{ fileName: 'a.json', room: AUDIMAX }], errors: [] }));
            adminExamRoomApi.uploadExamRooms.mockReturnValue(throwError(() => new Error('changed')));

            component.openImportDialog();
            component.onFilesSelected(fileSelection([new File(['{}'], 'a.json')]));
            component.saveImport();

            expect(component.importVisible()).toBe(true);
            expect(component.isSaving()).toBe(false);
        });

        it('exports one room and all rooms under the file name the server sends', () => {
            const download = vi.spyOn(downloadUtil, 'downloadFile').mockImplementation(() => {});
            const roomFile = new Blob(['{}']);
            const archive = new Blob(['zip']);
            adminExamRoomApi.exportExamRoom.mockReturnValue(of(new HttpResponse({ body: roomFile, headers: new HttpHeaders({ filename: '5602.EG.001.json' }) })));
            adminExamRoomApi.exportAllExamRooms.mockReturnValue(of(new HttpResponse({ body: archive })));

            component.exportRoom(component.tableRows()[2]);
            expect(adminExamRoomApi.exportExamRoom).toHaveBeenCalledWith(AUDIMAX.roomNumber);
            expect(download).toHaveBeenCalledWith(roomFile, '5602.EG.001.json');

            component.exportAllRooms();
            expect(download).toHaveBeenCalledWith(archive, 'exam-rooms.zip');
            expect(alertService.success).toHaveBeenLastCalledWith('artemisApp.examRooms.management.exported', { fileName: 'exam-rooms.zip' });
        });

        it('reports an export without content', () => {
            const download = vi.spyOn(downloadUtil, 'downloadFile').mockImplementation(() => {});
            adminExamRoomApi.exportAllExamRooms.mockReturnValue(of(new HttpResponse<Blob>({ body: null })));

            component.exportAllRooms();

            expect(download).not.toHaveBeenCalled();
            expect(alertService.error).toHaveBeenCalledExactlyOnceWith('artemisApp.examRooms.management.exportError');
            expect(alertService.success).not.toHaveBeenCalled();
        });

        it('deletes a room after confirmation', () => {
            adminExamRoomApi.deleteExamRoom.mockReturnValue(of({ numberOfDeletedExamRooms: 2 }));
            const row = component.tableRows().find((tableRow) => tableRow.roomNumber === AUDIMAX.roomNumber)!;

            component.confirmDeleteRoom(row);
            expect(adminExamRoomApi.deleteExamRoom).not.toHaveBeenCalled();
            confirmation!.accept();

            expect(adminExamRoomApi.deleteExamRoom).toHaveBeenCalledWith(AUDIMAX.roomNumber);
            expect(alertService.success).toHaveBeenCalledExactlyOnceWith('artemisApp.examRooms.management.deleteRoom.deleted', { name: 'Audimax' });
        });

        it('does not offer to delete a room that an exam uses', () => {
            const row = component.tableRows().find((tableRow) => tableRow.roomNumber === SMALL_ROOM.roomNumber)!;

            component.confirmDeleteRoom(row);

            expect(confirmation).toBeUndefined();
        });

        it('deletes old versions after confirmation', () => {
            adminExamRoomApi.deleteAllOutdatedAndUnusedExamRooms.mockReturnValue(of({ numberOfDeletedExamRooms: 3 }));

            component.confirmDeleteOldVersions();
            confirmation!.accept();

            expect(adminExamRoomApi.deleteAllOutdatedAndUnusedExamRooms).toHaveBeenCalledOnce();
            expect(alertService.success).toHaveBeenCalledExactlyOnceWith('artemisApp.examRooms.management.deleteOldVersionsDialog.deleted', { count: 3 });
        });

        it('shows the toolbar and the actions of each room', () => {
            const element: HTMLElement = fixture.nativeElement;
            expect(element.querySelector('[data-testid="exam-rooms-import"]')).not.toBeNull();
            expect(element.querySelector('[data-testid="exam-rooms-export-all"]')).not.toBeNull();
            expect(element.querySelectorAll('[data-testid^="exam-room-row-"]')).toHaveLength(3);
        });
    });

    describe('as an administrator without rooms', () => {
        beforeEach(async () => {
            adminExamRoomApi.getAdminExamRoomOverview.mockReturnValue(of({ newestUniqueExamRooms: [], numberOfOutdatedAndUnusedVersions: 0 }));
            await setUp({ admin: true });
        });

        it('shows the empty state and offers no deletion of old versions', () => {
            const tableLayout = fixture.debugElement.query((element) => element.componentInstance instanceof TumAetUiTableLayoutComponent);
            expect((tableLayout.componentInstance as TumAetUiTableLayoutComponent).empty()).toBe(true);
            component.confirmDeleteOldVersions();
            expect(confirmation).toBeUndefined();
        });
    });

    describe('as an instructor', () => {
        it('loads the rooms in the context of the exam', async () => {
            examRoomApi.getExamRoomDetails.mockReturnValue(of(DETAILS));
            await setUp({ admin: false, queryParams: { courseId: '1', examId: '2' } });

            expect(examRoomApi.getExamRoomOverview).toHaveBeenCalledWith(1, 2);
            expect(adminExamRoomApi.getAdminExamRoomOverview).not.toHaveBeenCalled();

            component.openRoom(component.tableRows()[0]);
            expect(examRoomApi.getExamRoomDetails).toHaveBeenCalledWith('2.01.002', 1, 2);
            expect(fixture.nativeElement.querySelector('[data-testid="exam-rooms-import"]')).toBeNull();
        });

        it('cannot load the rooms without an exam', async () => {
            await setUp({ admin: false, queryParams: { courseId: 'abc' } });

            expect(examRoomApi.getExamRoomOverview).not.toHaveBeenCalled();
            expect(component.loadFailed()).toBe(true);
            expect(fixture.nativeElement.querySelector('[data-testid="exam-rooms-load-error"]')).not.toBeNull();
        });

        it('reports rooms that cannot be loaded', async () => {
            examRoomApi.getExamRoomOverview.mockReturnValue(throwError(() => new Error('forbidden')));
            await setUp({ admin: false, queryParams: { courseId: '1', examId: '2' } });

            expect(component.loadFailed()).toBe(true);
            expect(component.isLoading()).toBe(false);
        });
    });
});

function fileSelection(files: File[]): Event {
    const input = document.createElement('input');
    input.type = 'file';
    Object.defineProperty(input, 'files', { value: files });
    return { target: input } as unknown as Event;
}
