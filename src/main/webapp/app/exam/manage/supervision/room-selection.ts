/**
 * Remembers which room of an exam the supervising staff selected, so that reloading the Projector Views page
 * keeps the choice. The selection is scoped per exam and only the numeric room id is ever handed to the
 * storage: no student name, label or seat can reach it.
 *
 * The module is a plain function module, not an Angular service: the caller passes the storage in as
 * {@link RoomStorage}. `LocalStorageService` satisfies the port structurally, a test passes a stub.
 */

/** The minimal storage the room selection needs; `LocalStorageService` provides it. */
export interface RoomStorage {
    store<T>(key: string, value: T): void;
    retrieve<T>(key: string): T | undefined;
}

/** The per-exam key of the remembered room, e.g. `examSupervision.room.42`. */
export const roomStorageKey = (examId: number): string => `examSupervision.room.${examId}`;

/**
 * Restores the remembered room of an exam.
 *
 * The stored room is returned if the exam still offers it, otherwise the first offered room. With no offered
 * room at all the entry is cleared and `undefined` is returned. The returned id is persisted again, so a stale
 * entry is replaced and the page can hand the value straight to its room selection. A storage that throws is
 * treated as empty instead of propagating the error: a blocked or full local storage must not break the page.
 *
 * @param storage The storage port to read from and write to
 * @param examId The exam the selection belongs to
 * @param rooms The rooms the exam currently offers, in server order
 * @returns The id of the room to select, or `undefined` if the exam offers no room
 */
export function restoreRoom(storage: RoomStorage, examId: number, rooms: readonly { id: number }[]): number | undefined {
    if (rooms.length === 0) {
        forgetRoom(storage, examId);
        return undefined;
    }
    const storedRoomId = readStoredRoomId(storage, examId);
    const storedRoom = storedRoomId === undefined ? undefined : rooms.find((room) => room.id === storedRoomId);
    const roomId = storedRoom?.id ?? rooms[0].id;
    rememberRoom(storage, examId, roomId);
    return roomId;
}

/**
 * Persists the selected room of an exam. Only the numeric id is stored, never a room or student object.
 * A storage that throws is ignored: remembering the selection is a convenience, not a requirement.
 */
export function rememberRoom(storage: RoomStorage, examId: number, roomId: number): void {
    try {
        storage.store(roomStorageKey(examId), roomId);
    } catch {
        // a blocked or full storage must not break the page
    }
}

/**
 * Clears the remembered room of an exam, for example when the exam no longer offers any room.
 *
 * The port has no removal operation, so the entry is cleared by storing `undefined`, which `retrieve` reports
 * as absent. `LocalStorageService` additionally drops a value it cannot parse on the next read, so the entry
 * also disappears from the browser storage.
 */
export function forgetRoom(storage: RoomStorage, examId: number): void {
    try {
        storage.store(roomStorageKey(examId), undefined);
    } catch {
        // a blocked or full storage must not break the page
    }
}

/** Reads the stored id, ignoring a missing, unreadable or non-numeric value and any storage error. */
function readStoredRoomId(storage: RoomStorage, examId: number): number | undefined {
    try {
        const stored = storage.retrieve<unknown>(roomStorageKey(examId));
        return typeof stored === 'number' ? stored : undefined;
    } catch {
        return undefined;
    }
}
