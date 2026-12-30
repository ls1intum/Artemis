import { ExamRoomDetails } from 'app/openapi/model/exam-room-details';
import { SeatCondition } from 'app/openapi/model/seat-condition';

/** One seat unit of the room is drawn this many pixels wide and high. */
const SEAT_UNIT_PX = 18;
/** A seat is drawn smaller than a seat unit, which leaves a gap between neighbours. */
export const SEAT_SIZE_PX = 14;
/** Width of the column of row numbers left of the seats. */
const ROW_LABEL_WIDTH_PX = 32;

export type SeatKind = 'usable' | 'defect' | 'noTable' | 'wheelchair';

interface PlannedSeat {
    left: number;
    kind: SeatKind;
    label: string;
}

interface PlannedRow {
    /** The row number, counted from 1 at the front. */
    number: number;
    top: number;
    seats: PlannedSeat[];
}

/** The seats of one kind in one row, e.g. the defective seats of row 3. */
interface SeatsOfRow {
    row: number;
    labels: string[];
    /** The labels joined for display, so that the template does not join them on every check. */
    labelList: string;
}

export interface SeatPlan {
    rows: PlannedRow[];
    width: number;
    height: number;
    numberOfSeats: number;
    counts: Record<SeatKind, number>;
    /** For each kind of seat that is not usable, its seats grouped by row. */
    seatsByKind: Record<Exclude<SeatKind, 'usable'>, SeatsOfRow[]>;
}

const KIND_OF_CONDITION: Record<SeatCondition, SeatKind> = {
    USABLE: 'usable',
    DEFECT: 'defect',
    NO_TABLE: 'noTable',
    WHEELCHAIR: 'wheelchair',
};

/**
 * Lays out the seats of a room for drawing: rows from the front at the top, seats from left to right, positioned by their coordinates.
 * The rows arrive ordered by the server, front row first.
 *
 * @param room the room with its rows of seats
 * @returns the positions of the seats, the size of the plan and the seats that are not usable
 */
export function buildSeatPlan(room: ExamRoomDetails): SeatPlan {
    // The server leaves out empty lists, so a room without rows has no "rows" and a row without seats has no "seats".
    const rows = room.rows ?? [];
    const allX = rows.flatMap((row) => (row.seats ?? []).map((seat) => seat.x ?? 0));
    const allY = rows.map((row) => row.y ?? 0);
    const minX = allX.length ? Math.min(...allX) : 0;
    const maxX = allX.length ? Math.max(...allX) : 0;
    const minY = allY.length ? Math.min(...allY) : 0;
    const maxY = allY.length ? Math.max(...allY) : 0;

    const counts: Record<SeatKind, number> = { usable: 0, defect: 0, noTable: 0, wheelchair: 0 };
    const seatsByKind: SeatPlan['seatsByKind'] = { defect: [], noTable: [], wheelchair: [] };

    const plannedRows = rows.map((row, index): PlannedRow => {
        const rowNumber = index + 1;
        const seats = (row.seats ?? []).map((seat): PlannedSeat => {
            const kind = KIND_OF_CONDITION[seat.condition];
            const label = seat.label ?? '';
            counts[kind]++;
            if (kind !== 'usable') {
                const entries = seatsByKind[kind];
                const last = entries.at(-1);
                if (last?.row === rowNumber) {
                    last.labels.push(label);
                    last.labelList = last.labels.join(', ');
                } else {
                    entries.push({ row: rowNumber, labels: [label], labelList: label });
                }
            }
            return { left: Math.round(ROW_LABEL_WIDTH_PX + ((seat.x ?? 0) - minX) * SEAT_UNIT_PX), kind, label };
        });
        return { number: rowNumber, top: Math.round(((row.y ?? 0) - minY) * SEAT_UNIT_PX), seats };
    });

    return {
        rows: plannedRows,
        width: Math.round(ROW_LABEL_WIDTH_PX + (maxX - minX) * SEAT_UNIT_PX + SEAT_SIZE_PX),
        height: Math.round((maxY - minY) * SEAT_UNIT_PX + SEAT_SIZE_PX),
        numberOfSeats: allX.length,
        counts,
        seatsByKind,
    };
}
