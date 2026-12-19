import { describe, expect, it } from 'vitest';
import { ExamToiletSignBoard } from 'app/openapi/model/exam-toilet-sign-board';
import { ExamToiletSignGroup, ExamToiletSignGroupStatusEnum } from 'app/openapi/model/exam-toilet-sign-group';
import {
    ToiletSignActionError,
    groupOfRoom,
    isLockedByOtherRoom,
    mapToiletSignError,
    shouldAcceptBoard,
    syncedRoomIds,
} from 'app/exam/manage/supervision/toilet-sign/toilet-sign-board';

/**
 * The wire-contract sample `toilet-signs.json` as a fresh board: exam 42, revision 5, rooms 7 and 9 occupied by 7,
 * room 11 free. A factory keeps every test on a pristine copy, so a helper that mutated its input would be caught
 * by the test that calls it rather than by a later one.
 */
const contractBoard = (): ExamToiletSignBoard => ({
    examId: 42,
    revision: 5,
    groups: [
        { roomIds: [7, 9], status: ExamToiletSignGroupStatusEnum.Occupied, lockHolderRoomId: 7 },
        { roomIds: [11], status: ExamToiletSignGroupStatusEnum.Free },
    ],
});

/** A board whose first group is closed and whose lock, if any, was cleared. */
const closedBoard = (): ExamToiletSignBoard => ({
    examId: 42,
    revision: 6,
    groups: [
        { roomIds: [7, 9], status: ExamToiletSignGroupStatusEnum.Closed },
        { roomIds: [11], status: ExamToiletSignGroupStatusEnum.Free },
    ],
});

/** A board without a revision, as a never-changed board may arrive. */
const boardWithoutRevision = (): ExamToiletSignBoard => ({
    examId: 42,
    groups: [{ roomIds: [7, 9], status: ExamToiletSignGroupStatusEnum.Free }],
});

/** A free group whose ids are deliberately not ascending, to prove that board order is preserved, not sorted. */
const unsortedBoard = (): ExamToiletSignBoard => ({
    examId: 42,
    revision: 1,
    groups: [{ roomIds: [9, 7, 11], status: ExamToiletSignGroupStatusEnum.Free }],
});

/** A group occupied by room 9, for the "locked by another room" cases of a room 7 caller. */
const occupiedByOtherGroup = (): ExamToiletSignGroup => ({
    roomIds: [7, 9],
    status: ExamToiletSignGroupStatusEnum.Occupied,
    lockHolderRoomId: 9,
});

describe('groupOfRoom', () => {
    it('should return the multi-room group containing the room', () => {
        const board = contractBoard();

        const group = groupOfRoom(board, 7);

        expect(group).toBe(board.groups[0]);
        expect(group?.roomIds).toEqual([7, 9]);
        expect(group?.status).toBe(ExamToiletSignGroupStatusEnum.Occupied);
    });

    it('should return a single-room group for its room', () => {
        const board = contractBoard();

        expect(groupOfRoom(board, 11)).toBe(board.groups[1]);
    });

    it('should return undefined for a room the board does not list', () => {
        expect(groupOfRoom(contractBoard(), 13)).toBeUndefined();
    });

    it('should return undefined for a board without groups', () => {
        expect(groupOfRoom({ examId: 42, revision: 0, groups: [] }, 7)).toBeUndefined();
    });

    it('should not mutate the board it reads', () => {
        const board = contractBoard();
        const groupsBefore = [...board.groups];
        const roomIdsReference = board.groups[0].roomIds;

        groupOfRoom(board, 9);

        expect(board.groups).toEqual(groupsBefore);
        expect(board.groups[0].roomIds).toBe(roomIdsReference);
        expect(board.groups[0].roomIds).toEqual([7, 9]);
    });
});

describe('syncedRoomIds', () => {
    it('should return the other rooms of the group and exclude the own room', () => {
        expect(syncedRoomIds(contractBoard(), 7)).toEqual([9]);
        expect(syncedRoomIds(contractBoard(), 9)).toEqual([7]);
    });

    it('should return an empty list for a room without a group', () => {
        expect(syncedRoomIds(contractBoard(), 11)).toEqual([]);
        expect(syncedRoomIds(contractBoard(), 13)).toEqual([]);
    });

    it('should preserve board order instead of sorting the ids', () => {
        expect(syncedRoomIds(unsortedBoard(), 7)).toEqual([9, 11]);
        expect(syncedRoomIds(unsortedBoard(), 9)).toEqual([7, 11]);
    });

    it('should return a new array and never mutate the group', () => {
        const board = contractBoard();
        const group = board.groups[0];
        const before = [...group.roomIds];

        const result = syncedRoomIds(board, 7);

        expect(result).not.toBe(group.roomIds);
        expect(group.roomIds).toEqual(before);
        expect(board.groups[0].roomIds).toEqual([7, 9]);
        expect(syncedRoomIds(board, 7)).not.toBe(result);
    });

    it('should not mutate the board when called repeatedly', () => {
        const board = contractBoard();

        syncedRoomIds(board, 7);
        syncedRoomIds(board, 9);
        syncedRoomIds(board, 11);

        expect(board).toEqual(contractBoard());
    });
});

describe('isLockedByOtherRoom', () => {
    it('should be true for another room of a group occupied by someone else', () => {
        expect(isLockedByOtherRoom(occupiedByOtherGroup(), 7)).toBe(true);
        expect(isLockedByOtherRoom(contractBoard().groups[0], 9)).toBe(true);
    });

    it('should be false for the holder itself', () => {
        expect(isLockedByOtherRoom(contractBoard().groups[0], 7)).toBe(false);
        expect(isLockedByOtherRoom(occupiedByOtherGroup(), 9)).toBe(false);
    });

    it('should be false for a free group', () => {
        expect(isLockedByOtherRoom(contractBoard().groups[1], 7)).toBe(false);
    });

    it('should be false for a closed group even if a holder id lingers', () => {
        expect(isLockedByOtherRoom(closedBoard().groups[0], 7)).toBe(false);
        expect(isLockedByOtherRoom({ roomIds: [7, 9], status: ExamToiletSignGroupStatusEnum.Closed, lockHolderRoomId: 9 }, 7)).toBe(false);
    });

    it('should treat an occupied group without a holder as unlocked', () => {
        expect(isLockedByOtherRoom({ roomIds: [7, 9], status: ExamToiletSignGroupStatusEnum.Occupied }, 7)).toBe(false);
    });

    it('should be false without a group', () => {
        expect(isLockedByOtherRoom(undefined, 7)).toBe(false);
    });
});

describe('shouldAcceptBoard', () => {
    it('should accept the first board when nothing is shown yet', () => {
        expect(shouldAcceptBoard(undefined, contractBoard())).toBe(true);
    });

    it('should accept a higher revision', () => {
        expect(shouldAcceptBoard(contractBoard(), { ...contractBoard(), revision: 6 })).toBe(true);
    });

    it('should accept an equal revision, because a REST answer and its topic push carry the same board', () => {
        expect(shouldAcceptBoard(contractBoard(), contractBoard())).toBe(true);
        expect(shouldAcceptBoard(contractBoard(), { ...contractBoard(), revision: 5 })).toBe(true);
    });

    it('should reject a lower revision', () => {
        expect(shouldAcceptBoard(contractBoard(), { ...contractBoard(), revision: 4 })).toBe(false);
    });

    it('should treat a missing incoming revision as 0 and reject it against a higher shown revision', () => {
        expect(shouldAcceptBoard(contractBoard(), boardWithoutRevision())).toBe(false);
    });

    it('should treat a missing shown revision as 0 and accept a higher incoming one', () => {
        expect(shouldAcceptBoard(boardWithoutRevision(), contractBoard())).toBe(true);
    });

    it('should accept when both revisions are missing', () => {
        expect(shouldAcceptBoard(boardWithoutRevision(), boardWithoutRevision())).toBe(true);
    });

    it('should accept a missing incoming revision against a shown revision of 0', () => {
        expect(shouldAcceptBoard({ ...contractBoard(), revision: 0 }, boardWithoutRevision())).toBe(true);
    });

    it('should accept a newer generation whatever its revision, as after an expiry or a restart', () => {
        expect(shouldAcceptBoard({ ...contractBoard(), generation: 1 }, { ...contractBoard(), generation: 2, revision: 0 })).toBe(true);
    });

    it('should reject an older generation whatever its revision', () => {
        expect(shouldAcceptBoard({ ...contractBoard(), generation: 2, revision: 0 }, { ...contractBoard(), generation: 1, revision: 9 })).toBe(false);
    });

    it('should treat a missing generation as 0', () => {
        expect(shouldAcceptBoard(contractBoard(), { ...contractBoard(), generation: 1, revision: 0 })).toBe(true);
        expect(shouldAcceptBoard({ ...contractBoard(), generation: 1, revision: 0 }, contractBoard())).toBe(false);
    });

    it('should not mutate either board', () => {
        const current = contractBoard();
        const incoming = { ...contractBoard(), revision: 4 };
        const incomingBefore = { ...incoming, groups: [...incoming.groups] };

        shouldAcceptBoard(current, incoming);

        expect(current).toEqual(contractBoard());
        expect(incoming).toEqual(incomingBefore);
    });
});

describe('mapToiletSignError', () => {
    it.each<[number, string | undefined, ToiletSignActionError]>([
        [409, 'lockedByOtherRoom', 'lockedByOtherRoom'],
        [409, 'toiletsClosed', 'toiletsClosed'],
        [409, 'groupNotFree', 'groupNotFree'],
        [409, 'boardChanged', 'boardChanged'],
        [409, 'toiletSignsBusy', 'toiletSignsBusy'],
        [409, undefined, 'generic'],
        [409, '', 'generic'],
        [409, 'lockedByOtherRoom ', 'generic'],
        [409, 'unknownServerKey', 'generic'],
        [400, 'roomNotInExam', 'roomNotInExam'],
        [400, undefined, 'generic'],
        [403, undefined, 'generic'],
        [404, undefined, 'generic'],
        [500, 'lockedByOtherRoom', 'generic'],
        [500, undefined, 'generic'],
        [0, undefined, 'generic'],
    ])('should map status %i and key %s to %s', (status, errorKey, expected) => {
        expect(mapToiletSignError(status, errorKey)).toBe(expected);
    });

    it('should map a bare 409 to generic, never to an action key the server did not send', () => {
        expect(mapToiletSignError(409, undefined)).toBe('generic');
        expect(mapToiletSignError(409, 'examCourseMismatch')).toBe('generic');
    });
});
