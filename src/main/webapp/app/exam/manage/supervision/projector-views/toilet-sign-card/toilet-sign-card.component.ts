import { Component, computed, inject, input, output, signal } from '@angular/core';
import { faArrowUpRightFromSquare } from '@fortawesome/free-solid-svg-icons/faArrowUpRightFromSquare';
import { faLock } from '@fortawesome/free-solid-svg-icons/faLock';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCardComponent } from '@tumaet/ui-angular/card';
import { type TumAetUiCheckboxChangeEvent, TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiChipComponent } from '@tumaet/ui-angular/chip';
import { TumAetUiSearchFieldComponent } from '@tumaet/ui-angular/search-field';
import { groupOfRoom, isLockedByOtherRoom, syncedRoomIds } from 'app/exam/manage/supervision/toilet-sign/toilet-sign-board';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import type { ExamSupervisionRoom } from 'app/openapi/model/exam-supervision-room';
import type { ExamToiletSignBoard } from 'app/openapi/model/exam-toilet-sign-board';
import type { ExamToiletSignGroupStatusEnum } from 'app/openapi/model/exam-toilet-sign-group';

/** The `window.open` features of the sign window, the same popup size the seating plan opens with. */
const PROJECTOR_WINDOW_FEATURES = 'popup=yes,width=1600,height=900';

/** The translation key of the sign's status word, keyed by the generated status enum so a new status cannot be missed. */
const STATUS_WORD_KEYS: Record<ExamToiletSignGroupStatusEnum, string> = {
    FREE: 'artemisApp.examSupervision.toiletSign.statusFree',
    OCCUPIED: 'artemisApp.examSupervision.toiletSign.statusOccupied',
    CLOSED: 'artemisApp.examSupervision.toiletSign.statusClosed',
};

/** The CSS class that paints the card's status word in the status tokens. */
const STATUS_CLASSES: Record<ExamToiletSignGroupStatusEnum, string> = {
    FREE: 'status-free',
    OCCUPIED: 'status-occupied',
    CLOSED: 'status-closed',
};

/** One chip of the synced-room list: the room id and the label the context or its number provides. */
interface SyncRoomChip {
    id: number;
    label: string;
}

/**
 * The toilet-sign card of the Projector Views page.
 *
 * The card is presentation plus the local search term: the page owns the board and runs the sync and release
 * requests, and passes the board and the pending/offline flags in. The card derives the status word, the sync
 * picker and the lock note from that board, never keeps a selection of its own, and only reports the two
 * intentions the page turns into requests. In particular, an emitted `syncRooms` list never contains the own room
 * id (the server adds it) and an empty list unsyncs the room.
 *
 * The checked state of the picker follows the board, not the click: after a toggle the checkbox is put back to
 * what the board currently says and only a new board flips it. This keeps a racing or rejected change visible as
 * the server state instead of a locally invented one (D39).
 */
@Component({
    selector: 'jhi-toilet-sign-card',
    imports: [
        ArtemisTranslatePipe,
        FaIconComponent,
        TumAetUiButtonDirective,
        TumAetUiCardComponent,
        TumAetUiCheckboxComponent,
        TumAetUiChipComponent,
        TumAetUiSearchFieldComponent,
    ],
    templateUrl: './toilet-sign-card.component.html',
    styleUrl: './toilet-sign-card.component.css',
})
export class ToiletSignCardComponent {
    private readonly navigationUtil = inject(ArtemisNavigationUtilService);

    readonly courseId = input.required<number>();
    readonly examId = input.required<number>();
    readonly room = input.required<ExamSupervisionRoom>();
    readonly rooms = input.required<ExamSupervisionRoom[]>();
    readonly board = input.required<ExamToiletSignBoard | undefined>();
    readonly offline = input.required<boolean>();
    readonly pending = input.required<boolean>();

    /** Reports the full list of rooms to sync with this room, without the own room id. */
    readonly syncRooms = output<number[]>();
    /** Requests to free the lock of the own group. */
    readonly releaseLock = output<void>();

    /** The local search term of the picker; it never leaves the card and triggers no request. */
    protected readonly searchTerm = signal('');

    protected readonly faLock = faLock;
    protected readonly faArrowUpRightFromSquare = faArrowUpRightFromSquare;
    /** The placeholder is a translation key: the search field resolves it through its own translator. */
    protected readonly searchPlaceholderKey = 'artemisApp.examSupervision.toiletSign.syncSearchPlaceholder';

    /** The group of the selected room, absent while the first board load runs. */
    private readonly group = computed(() => {
        const board = this.board();
        return board === undefined ? undefined : groupOfRoom(board, this.room().id);
    });
    /** The other rooms of the own group, in board order. */
    private readonly syncedIds = computed(() => {
        const board = this.board();
        return board === undefined ? [] : syncedRoomIds(board, this.room().id);
    });

    /** The status of the own group, absent without a board. */
    protected readonly status = computed(() => this.group()?.status);
    /** The translation key of the status word shown beside the card title. */
    protected readonly statusWordKey = computed(() => {
        const status = this.status();
        return status === undefined ? undefined : STATUS_WORD_KEYS[status];
    });
    /** The class that paints the status word in the status tokens. */
    protected readonly statusClass = computed(() => {
        const status = this.status();
        return status === undefined ? '' : STATUS_CLASSES[status];
    });

    /** True while another room of the group holds the lock. */
    protected readonly lockedByOther = computed(() => isLockedByOtherRoom(this.group(), this.room().id));
    /** The label of the room holding the lock, for the lock note; an unknown room falls back to its number. */
    protected readonly holderLabel = computed(() => {
        const holder = this.group()?.lockHolderRoomId;
        return holder === undefined ? undefined : (this.roomLabel(holder) ?? String(holder));
    });
    /** True while the group is not free, which is why the picker is disabled (D39). */
    protected readonly groupNotFree = computed(() => this.status() === 'OCCUPIED' || this.status() === 'CLOSED');

    /** The chips of the currently synced rooms, in board order. */
    protected readonly syncedRooms = computed<SyncRoomChip[]>(() => this.syncedIds().map((id) => ({ id, label: this.roomLabel(id) ?? String(id) })));
    /** How many of the offered rooms are synced — the count beside the sync label, announced politely. */
    protected readonly syncedCount = computed(() => this.syncedIds().length);
    /** The rooms the picker offers: every room of the exam except the own, in server order. */
    protected readonly options = computed(() => this.rooms().filter((room) => room.id !== this.room().id));
    /** The offered rooms after the local, case-insensitive search over number, name and building. */
    protected readonly filteredOptions = computed(() => {
        const query = this.searchTerm().trim().toLowerCase();
        if (query === '') {
            return this.options();
        }
        return this.options().filter((room) => this.matches(room, query));
    });
    /** True when the search hides every room, so the picker can explain the empty result. */
    protected readonly noMatches = computed(() => this.searchTerm().trim() !== '' && this.filteredOptions().length === 0);

    /** The picker is dead while the group is not free: syncing is refused then (D39). */
    protected readonly syncDisabled = computed(() => this.offline() || this.pending() || this.board() === undefined || this.status() !== 'FREE');
    /** Releasing the lock is only meaningful while the group is occupied. */
    protected readonly releaseDisabled = computed(() => this.offline() || this.pending() || this.board() === undefined || this.status() !== 'OCCUPIED');
    /** The sign window is only opened with a loaded board, so the sign cannot show a stale group. */
    protected readonly openDisabled = computed(() => this.offline() || this.pending() || this.board() === undefined);

    /** Whether the room is currently synced with the own room, according to the board. */
    protected isSynced(roomId: number): boolean {
        return this.syncedIds().includes(roomId);
    }

    /**
     * Reports the full new synced list and puts the checkbox back to the board state.
     *
     * The list is always a new array and never contains the own room id. The checkbox is re-asserted from the
     * board because the board, not the click, owns the tick (D39): until the answer or the push arrives, the
     * checkbox keeps showing the state the server last confirmed.
     */
    protected toggleRoom(roomId: number, event: TumAetUiCheckboxChangeEvent, checkbox: TumAetUiCheckboxComponent): void {
        if (!this.syncDisabled()) {
            const synced = this.syncedIds();
            const next = event.checked ? [...synced, roomId] : synced.filter((id) => id !== roomId);
            this.syncRooms.emit(next);
        }
        this.reassertCheckbox(roomId, checkbox, event);
    }

    /** Reports the synced list without the removed room. */
    protected removeRoom(roomId: number): void {
        if (this.syncDisabled()) {
            return;
        }
        this.syncRooms.emit(this.syncedIds().filter((id) => id !== roomId));
    }

    /** Asks the page to free the own group's lock. */
    protected release(): void {
        if (this.releaseDisabled()) {
            return;
        }
        this.releaseLock.emit();
    }

    /**
     * Opens the toilet sign in its own named window.
     *
     * The name is exam-scoped and differs from the seating plan's, so both projectors can be open at the same
     * time while opening the sign again for the same exam focuses the existing window.
     */
    protected open(): void {
        if (this.openDisabled()) {
            return;
        }
        this.navigationUtil.routeInWindow(
            ['/course-management', this.courseId(), 'exams', this.examId(), 'supervision', 'toilet-sign'],
            { name: `artemis-toilet-sign-${this.examId()}`, features: PROJECTOR_WINDOW_FEATURES },
            { queryParams: { roomId: this.room().id } },
        );
    }

    /** Puts the checkbox and its native input back to the board state after a click the board has not confirmed. */
    private reassertCheckbox(roomId: number, checkbox: TumAetUiCheckboxComponent, event: TumAetUiCheckboxChangeEvent): void {
        const shown = this.isSynced(roomId);
        checkbox.checked.set(shown);
        if (event.originalEvent.target instanceof HTMLInputElement) {
            event.originalEvent.target.checked = shown;
        }
    }

    /** Case-insensitive match of the search term against the room number, name and building. */
    private matches(room: ExamSupervisionRoom, query: string): boolean {
        return room.roomNumber.toLowerCase().includes(query) || room.name.toLowerCase().includes(query) || room.building.toLowerCase().includes(query);
    }

    /** The room number of a context room, or `undefined` when the context has no such room. */
    private roomLabel(roomId: number): string | undefined {
        return this.rooms().find((room) => room.id === roomId)?.roomNumber;
    }
}
