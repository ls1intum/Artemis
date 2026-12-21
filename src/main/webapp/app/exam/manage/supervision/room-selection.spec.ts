import { describe, expect, it } from 'vitest';
import { RoomStorage, forgetRoom, rememberRoom, restoreRoom, roomStorageKey } from 'app/exam/manage/supervision/room-selection';

const EXAM_ID = 42;

/**
 * In-memory storage port that records every write, so a test can assert exactly what would reach the browser
 * storage. A stored `undefined` is reported as absent, as the port's `retrieve` promises.
 */
class FakeRoomStorage implements RoomStorage {
    readonly values = new Map<string, unknown>();
    readonly calls: { key: string; value: unknown }[] = [];

    store<T>(key: string, value: T): void {
        this.calls.push({ key, value });
        this.values.set(key, value);
    }

    retrieve<T>(key: string): T | undefined {
        return this.values.get(key) as T | undefined;
    }

    /** Returns the writes recorded since the last call, so one assertion can cover one operation. */
    takeCalls(): { key: string; value: unknown }[] {
        return this.calls.splice(0, this.calls.length);
    }
}

const rooms = [{ id: 10 }, { id: 20 }, { id: 30 }];

describe('roomStorageKey', () => {
    it('should scope the key per exam', () => {
        expect(roomStorageKey(1)).toBe('examSupervision.room.1');
        expect(roomStorageKey(2)).toBe('examSupervision.room.2');
        expect(roomStorageKey(1)).not.toBe(roomStorageKey(2));
    });
});

describe('restoreRoom', () => {
    it('should return the stored room and persist it again', () => {
        const storage = new FakeRoomStorage();
        rememberRoom(storage, EXAM_ID, 30);
        storage.takeCalls();

        expect(restoreRoom(storage, EXAM_ID, rooms)).toBe(30);
        expect(storage.takeCalls()).toEqual([{ key: roomStorageKey(EXAM_ID), value: 30 }]);
    });

    it('should fall back to the first room when the stored room is no longer offered and persist it', () => {
        const storage = new FakeRoomStorage();
        rememberRoom(storage, EXAM_ID, 99);
        storage.takeCalls();

        expect(restoreRoom(storage, EXAM_ID, rooms)).toBe(10);
        expect(storage.takeCalls()).toEqual([{ key: roomStorageKey(EXAM_ID), value: 10 }]);
    });

    it('should return the first room when nothing is stored and persist it', () => {
        const storage = new FakeRoomStorage();

        expect(restoreRoom(storage, EXAM_ID, rooms)).toBe(10);
        expect(storage.takeCalls()).toEqual([{ key: roomStorageKey(EXAM_ID), value: 10 }]);
    });

    it('should clear the entry and return undefined when the exam offers no room', () => {
        const storage = new FakeRoomStorage();
        rememberRoom(storage, EXAM_ID, 30);
        storage.takeCalls();

        expect(restoreRoom(storage, EXAM_ID, [])).toBeUndefined();
        expect(storage.takeCalls()).toEqual([{ key: roomStorageKey(EXAM_ID), value: undefined }]);
        expect(storage.retrieve(roomStorageKey(EXAM_ID))).toBeUndefined();
    });

    it('should ignore a stored value that is not a numeric room id', () => {
        for (const unreadable of [{ id: 30 }, '30', 30.5, null, true]) {
            const storage = new FakeRoomStorage();
            storage.store(roomStorageKey(EXAM_ID), unreadable);

            expect(restoreRoom(storage, EXAM_ID, rooms)).toBe(10);
            expect(storage.values.get(roomStorageKey(EXAM_ID))).toBe(10);
        }
    });

    it('should treat a throwing retrieve as empty and still return the first room', () => {
        const storage: RoomStorage = {
            store: () => {
                // recording is irrelevant for this case
            },
            retrieve: () => {
                throw new Error('storage is blocked');
            },
        };

        expect(() => restoreRoom(storage, EXAM_ID, rooms)).not.toThrow();
        expect(restoreRoom(storage, EXAM_ID, rooms)).toBe(10);
    });

    it('should not throw when the storage rejects writes', () => {
        const storage: RoomStorage = {
            store: () => {
                throw new Error('quota exceeded');
            },
            retrieve: () => undefined,
        };

        expect(restoreRoom(storage, EXAM_ID, rooms)).toBe(10);
        expect(() => restoreRoom(storage, EXAM_ID, [])).not.toThrow();
    });

    it('should keep the selections of distinct exams apart', () => {
        const storage = new FakeRoomStorage();
        rememberRoom(storage, 1, 30);
        rememberRoom(storage, 2, 20);

        expect(storage.takeCalls()).toEqual([
            { key: 'examSupervision.room.1', value: 30 },
            { key: 'examSupervision.room.2', value: 20 },
        ]);
        expect(restoreRoom(storage, 1, rooms)).toBe(30);
        expect(restoreRoom(storage, 2, rooms)).toBe(20);
    });

    it('should store only the numeric room id and never student data of the room', () => {
        const storage = new FakeRoomStorage();
        const roomsWithStudents = [{ id: 30, studentCount: 42 }];

        expect(restoreRoom(storage, EXAM_ID, roomsWithStudents)).toBe(30);
        expect(storage.takeCalls()).toEqual([{ key: roomStorageKey(EXAM_ID), value: 30 }]);
    });
});

describe('rememberRoom', () => {
    it('should store the numeric room id under the exam key', () => {
        const storage = new FakeRoomStorage();

        rememberRoom(storage, EXAM_ID, 20);

        expect(storage.takeCalls()).toEqual([{ key: 'examSupervision.room.42', value: 20 }]);
    });

    it('should not throw when the storage rejects writes', () => {
        const storage: RoomStorage = {
            store: () => {
                throw new Error('quota exceeded');
            },
            retrieve: () => undefined,
        };

        expect(() => rememberRoom(storage, EXAM_ID, 20)).not.toThrow();
    });
});

describe('forgetRoom', () => {
    it('should clear the entry of the exam so it is no longer restored', () => {
        const storage = new FakeRoomStorage();
        rememberRoom(storage, EXAM_ID, 30);
        storage.takeCalls();

        forgetRoom(storage, EXAM_ID);

        expect(storage.retrieve(roomStorageKey(EXAM_ID))).toBeUndefined();
        expect(storage.takeCalls()).toEqual([{ key: roomStorageKey(EXAM_ID), value: undefined }]);
    });

    it('should not throw when the storage rejects writes', () => {
        const storage: RoomStorage = {
            store: () => {
                throw new Error('quota exceeded');
            },
            retrieve: () => undefined,
        };

        expect(() => forgetRoom(storage, EXAM_ID)).not.toThrow();
    });
});
