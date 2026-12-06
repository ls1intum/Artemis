/** Utilization below which a group counts as under-attended. */
export const UNDER_ATTENDED_PERCENTAGE = 25;

/** Utilization from which on a group counts as well attended. */
export const WELL_UTILIZED_PERCENTAGE = 50;

/** Utilization from which on the capacity of a group is almost used up. */
const ALMOST_FULL_PERCENTAGE = 70;

/** Utilization from which on a group is nearly full. */
const NEARLY_FULL_PERCENTAGE = 80;

/** Utilization from which on a group is overfull. */
const OVERFULL_PERCENTAGE = 90;

/** Number of decimal places shown for an average number of attendees. */
export const AVERAGE_ATTENDANCE_FRACTION_DIGITS = 1;

/** How close the attendance of a group is to its capacity. */
export type TutorialGroupAttendanceLevel = 'normal' | 'almostFull' | 'nearlyFull' | 'overfull';

/** The attendance figures the server sends with a tutorial group. They are computed once on the server, so every view shows the same numbers. */
export interface TutorialGroupAttendanceFigures {
    /** Average attendance of the last three sessions that took place, not rounded. */
    averageAttendance?: number;
    /** The average attendance as a percentage of the capacity, rounded once on the server. */
    attendancePercentage?: number;
}

/**
 * Average attendance of the last three sessions as a percentage of the group's capacity.
 * @param tutorialGroup the group to measure
 * @returns the rounded percentage, or undefined when attendance or capacity is unknown
 */
export function tutorialGroupUtilization(tutorialGroup: TutorialGroupAttendanceFigures): number | undefined {
    return tutorialGroup.attendancePercentage ?? undefined;
}

/**
 * The short text for an attendance percentage, for example in a chip or a chart.
 * @param attendancePercentage the percentage the server computed
 * @returns the label, for example "Ø 67%"
 */
export function attendancePercentageLabel(attendancePercentage: number): string {
    return `Ø ${attendancePercentage}%`;
}

/**
 * The average number of attendees for display, rounded to one decimal place.
 * @param averageAttendance the average the server computed
 * @returns the rounded value
 */
export function formatAverageAttendance(averageAttendance: number): number {
    const scale = 10 ** AVERAGE_ATTENDANCE_FRACTION_DIGITS;
    return Math.round(averageAttendance * scale) / scale;
}

/**
 * How close the attendance is to the capacity. Every view colours its attendance indicator from this one definition.
 * @param attendancePercentage the percentage the server computed
 * @returns the level
 */
export function attendanceLevel(attendancePercentage: number): TutorialGroupAttendanceLevel {
    if (attendancePercentage >= OVERFULL_PERCENTAGE) {
        return 'overfull';
    }
    if (attendancePercentage >= NEARLY_FULL_PERCENTAGE) {
        return 'nearlyFull';
    }
    if (attendancePercentage >= ALMOST_FULL_PERCENTAGE) {
        return 'almostFull';
    }
    return 'normal';
}
