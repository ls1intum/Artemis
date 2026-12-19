import { Component, computed, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';
import type { IconDefinition } from '@fortawesome/fontawesome-svg-core';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faLock } from '@fortawesome/free-solid-svg-icons/faLock';
import { faXmark } from '@fortawesome/free-solid-svg-icons/faXmark';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { type ToiletSignActionError, isLockedByOtherRoom } from 'app/exam/manage/supervision/toilet-sign/toilet-sign-board';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import type { ExamSupervisionRoom } from 'app/openapi/model/exam-supervision-room';
import type { ExamToiletSignGroup, ExamToiletSignGroupStatusEnum } from 'app/openapi/model/exam-toilet-sign-group';
import type { ExamToiletSignStatusUpdateStatusEnum } from 'app/openapi/model/exam-toilet-sign-status-update';

/**
 * The non-retryable failures a projector can show instead of a sign.
 *
 * The window maps a rejected request to one of these states; the display only names them, so it stays free of
 * HTTP and error handling.
 */
export type ToiletSignDisplayError = 'loadError' | 'forbidden' | 'roomNotFound';

/** The translation key of the state word, keyed by the generated status enum so a new status cannot be missed. */
const STATUS_WORD_KEYS: Record<ExamToiletSignGroupStatusEnum, string> = {
    FREE: 'artemisApp.examSupervision.toiletSign.statusFree',
    OCCUPIED: 'artemisApp.examSupervision.toiletSign.statusOccupied',
    CLOSED: 'artemisApp.examSupervision.toiletSign.statusClosed',
};

/** The translation key of the instruction line under the word. */
const STATUS_INSTRUCTION_KEYS: Record<ExamToiletSignGroupStatusEnum, string> = {
    FREE: 'artemisApp.examSupervision.toiletSign.instructionFree',
    OCCUPIED: 'artemisApp.examSupervision.toiletSign.instructionOccupied',
    CLOSED: 'artemisApp.examSupervision.toiletSign.instructionClosed',
};

/** The icon beside the word; the state is word and icon, never colour alone. */
const STATUS_ICONS: Record<ExamToiletSignGroupStatusEnum, IconDefinition> = {
    FREE: faCheck,
    OCCUPIED: faXmark,
    CLOSED: faBan,
};

/** The CSS class that maps the state to its status tokens. */
const STATUS_CLASSES: Record<ExamToiletSignGroupStatusEnum, string> = {
    FREE: 'status-free',
    OCCUPIED: 'status-occupied',
    CLOSED: 'status-closed',
};

/** Maps a display error to the message of the full-stage state. */
const ERROR_MESSAGE_KEYS: Record<ToiletSignDisplayError, string> = {
    loadError: 'artemisApp.examSupervision.toiletSign.loadError',
    forbidden: 'artemisApp.examSupervision.toiletSign.forbidden',
    roomNotFound: 'artemisApp.examSupervision.toiletSign.roomNotFound',
};

/** Maps an action failure to the inline message the client shows. */
const ACTION_ERROR_KEYS: Record<ToiletSignActionError, string> = {
    lockedByOtherRoom: 'artemisApp.examSupervision.toiletSign.error.lockedByOtherRoom',
    toiletsClosed: 'artemisApp.examSupervision.toiletSign.error.toiletsClosed',
    groupNotFree: 'artemisApp.examSupervision.toiletSign.error.groupNotFree',
    boardChanged: 'artemisApp.examSupervision.toiletSign.error.boardChanged',
    toiletSignsBusy: 'artemisApp.examSupervision.toiletSign.error.toiletSignsBusy',
    roomNotInExam: 'artemisApp.examSupervision.toiletSign.error.roomNotInExam',
    generic: 'artemisApp.examSupervision.toiletSign.error.generic',
};

/** One chip of the header: a room of the own group, with the label the context or its number provides. */
interface ToiletSignRoomChip {
    id: number;
    label: string;
    holder: boolean;
}

/**
 * Renders the toilet sign filling the whole projector window.
 *
 * The component is pure presentation: the window owns the board, the subscription and the action requests, and
 * passes the own group in. The display derives the word, the instruction, the icon, the room chips and the lock
 * note from that group and the supervision context, and reports the chosen status back. It never emits the status
 * the group already has, so a projector cannot produce a no-op request.
 *
 * The room labels come from the context; a group room the context does not (yet) know renders as its plain number,
 * and the lock holder keeps its danger-coloured chip so the supervisor can see who blocks the switch.
 */
@Component({
    selector: 'jhi-toilet-sign-display',
    imports: [RouterLink, FontAwesomeModule, TumAetUiButtonDirective, ArtemisTranslatePipe],
    templateUrl: './toilet-sign-display.component.html',
    styleUrl: './toilet-sign-display.component.css',
})
export class ToiletSignDisplayComponent {
    /** The group of the room this sign belongs to, in server order. */
    readonly group = input.required<ExamToiletSignGroup>();
    /** The rooms of the exam supervision context, for the chips and the lock note. */
    readonly rooms = input.required<ExamSupervisionRoom[]>();
    /** The id of the room this sign belongs to; it is never the lock of another room's switch. */
    readonly ownRoomId = input.required<number>();
    /** Whether the connection is lost, which keeps the sign readable but disables its controls. */
    readonly offline = input.required<boolean>();
    /** Whether an action request is running, which disables the controls. */
    readonly pending = input.required<boolean>();
    /** The failure to show instead of the sign, absent while a board is available. */
    readonly error = input<ToiletSignDisplayError>();
    /** The inline message of the last rejected action, absent after a successful one. */
    readonly actionError = input<ToiletSignActionError>();
    /** Whether the board could not be reloaded, so the sign may be out of date; the window disables the controls then. */
    readonly stale = input(false);

    /** Requests the given status for this sign's group. */
    readonly setStatus = output<ExamToiletSignStatusUpdateStatusEnum>();
    /** Requests the board again after it could not be reloaded. */
    readonly retry = output<void>();

    /** The status of the own group. */
    protected readonly status = computed(() => this.group().status);

    /** The translation key of the state word. */
    protected readonly wordKey = computed(() => STATUS_WORD_KEYS[this.status()]);
    /** The translation key of the instruction line. */
    protected readonly instructionKey = computed(() => STATUS_INSTRUCTION_KEYS[this.status()]);
    /** The icon beside the word. */
    protected readonly statusIcon = computed(() => STATUS_ICONS[this.status()]);
    /** The class that paints the word, icon and badge in the status tokens. */
    protected readonly statusClass = computed(() => STATUS_CLASSES[this.status()]);
    /** The translation key of a window-rendered failure, absent while the sign renders. */
    protected readonly errorMessageKey = computed(() => {
        const error = this.error();
        return error === undefined ? undefined : ERROR_MESSAGE_KEYS[error];
    });
    /** The translation key of the inline action failure, absent after a successful action. */
    protected readonly actionErrorMessageKey = computed(() => {
        const actionError = this.actionError();
        return actionError === undefined ? undefined : ACTION_ERROR_KEYS[actionError];
    });

    /** True while another room of the group holds the lock; its switch is dead for this room. */
    protected readonly lockedByOther = computed(() => isLockedByOtherRoom(this.group(), this.ownRoomId()));
    /** The label of the room holding the lock, for the lock note; an unknown room falls back to its number. */
    protected readonly holderLabel = computed(() => {
        const holder = this.group().lockHolderRoomId;
        return holder === undefined ? undefined : (this.roomLabel(holder) ?? String(holder));
    });
    /** The chips of the own group: every room in board order, the lock holder marked. */
    protected readonly roomChips = computed<ToiletSignRoomChip[]>(() =>
        this.group().roomIds.map((id) => ({
            id,
            label: this.roomLabel(id) ?? String(id),
            holder: this.status() === 'OCCUPIED' && this.group().lockHolderRoomId === id,
        })),
    );

    /** Whether the Free | Occupied switch is dead: offline, pending, or locked by another room. */
    protected readonly switchDisabled = computed(() => this.offline() || this.pending() || this.lockedByOther());
    /** Whether the close/reopen action is unavailable: offline or a request is running. */
    protected readonly actionDisabled = computed(() => this.offline() || this.pending());

    protected readonly faLock = faLock;
    protected readonly faBan = faBan;

    /** Emits `FREE` unless the sign is already free or the switch is dead. */
    protected selectFree(): void {
        if (this.switchDisabled() || this.status() === 'FREE') {
            return;
        }
        this.setStatus.emit('FREE');
    }

    /** Emits `OCCUPIED` unless the sign is already occupied or the switch is dead. */
    protected selectOccupied(): void {
        if (this.switchDisabled() || this.status() === 'OCCUPIED') {
            return;
        }
        this.setStatus.emit('OCCUPIED');
    }

    /** Emits `CLOSED` unless the sign is already closed or an action is unavailable. */
    protected closeToilets(): void {
        if (this.actionDisabled() || this.status() === 'CLOSED') {
            return;
        }
        this.setStatus.emit('CLOSED');
    }

    /** Emits `FREE` to reopen the toilets; this is the only control while the sign is closed. */
    protected reopenToilets(): void {
        if (this.actionDisabled() || this.status() !== 'CLOSED') {
            return;
        }
        this.setStatus.emit('FREE');
    }

    /** The room number of a context room, or `undefined` when the context has no such room. */
    private roomLabel(roomId: number | undefined): string | undefined {
        if (roomId === undefined) {
            return undefined;
        }
        return this.rooms().find((room) => room.id === roomId)?.roomNumber;
    }
}
