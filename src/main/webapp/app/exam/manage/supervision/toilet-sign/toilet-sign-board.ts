/**
 * Pure reading of a toilet-sign board: which group a room belongs to, who holds the lock, whether an incoming
 * board may replace the shown one, and which inline message a rejected action deserves.
 *
 * The board is the server's answer to every toilet-sign request and every topic push, and the components of the
 * feature only ever read it through these helpers. The helpers are deliberately plain functions, not an Angular
 * service: the same decisions are needed by the conduction page and the sign window, and keeping them here makes
 * them testable without a websocket, a router or a rendering.
 *
 * Board order is server order and is preserved everywhere. Nothing is sorted or regrouped, and the `roomIds` of
 * a group are never mutated; every returned array is a new one.
 */

import type { ExamToiletSignBoard } from 'app/openapi/model/exam-toilet-sign-board';
import type { ExamToiletSignGroup } from 'app/openapi/model/exam-toilet-sign-group';

/** The action failures the client shows inline; `generic` is the fallback for an unmapped rejection. */
export type ToiletSignActionError = 'lockedByOtherRoom' | 'toiletsClosed' | 'groupNotFree' | 'boardChanged' | 'toiletSignsBusy' | 'roomNotInExam' | 'generic';

/** The group containing `roomId`, or `undefined` when the board does not (yet) list the room. */
export function groupOfRoom(board: ExamToiletSignBoard, roomId: number): ExamToiletSignGroup | undefined {
    return board.groups.find((group) => group.roomIds.includes(roomId));
}

/** The other rooms sharing the toilets with `roomId`, in board order; `[]` without a group. */
export function syncedRoomIds(board: ExamToiletSignBoard, roomId: number): number[] {
    const group = groupOfRoom(board, roomId);
    return group === undefined ? [] : group.roomIds.filter((id) => id !== roomId);
}

/** True while the group is occupied by a room other than `roomId` (the switch is dead for it). */
export function isLockedByOtherRoom(group: ExamToiletSignGroup | undefined, roomId: number): boolean {
    return group?.status === 'OCCUPIED' && group.lockHolderRoomId !== undefined && group.lockHolderRoomId !== roomId;
}

/**
 * Whether `incoming` may replace the shown board: it may unless it is older.
 *
 * The generation comes first: a board created after an expiry or a server restart counts its revision from zero again,
 * but it is still the newer board. Within one generation the revision decides. A missing value counts as 0.
 */
export function shouldAcceptBoard(current: ExamToiletSignBoard | undefined, incoming: ExamToiletSignBoard): boolean {
    if (current === undefined) {
        return true;
    }
    const incomingGeneration = incoming.generation ?? 0;
    const currentGeneration = current.generation ?? 0;
    if (incomingGeneration !== currentGeneration) {
        return incomingGeneration > currentGeneration;
    }
    return (incoming.revision ?? 0) >= (current.revision ?? 0);
}

/** Maps a rejected action's status and server `errorKey` to the inline message the client shows. */
export function mapToiletSignError(status: number, errorKey: string | undefined): ToiletSignActionError {
    if (status === 409) {
        switch (errorKey) {
            case 'lockedByOtherRoom':
            case 'toiletsClosed':
            case 'groupNotFree':
            case 'boardChanged':
            case 'toiletSignsBusy':
                return errorKey;
            default:
                // A bare 409 is the exam/course conflict, not an action failure: its own load state handles it.
                break;
        }
    }
    return errorKey === 'roomNotInExam' ? 'roomNotInExam' : 'generic';
}
