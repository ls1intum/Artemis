import { describe, expect, it } from 'vitest';
import { attendanceLevel, attendancePercentageLabel, formatAverageAttendance, tutorialGroupUtilization } from 'app/tutorialgroup/shared/util/tutorial-group-utilization';

describe('tutorial group utilization', () => {
    it('should take the percentage as the server computed it', () => {
        expect(tutorialGroupUtilization({ averageAttendance: 7.5, attendancePercentage: 63 })).toBe(63);
    });

    it('should not compute a percentage from the average itself', () => {
        expect(tutorialGroupUtilization({ averageAttendance: 7.5 })).toBeUndefined();
        expect(tutorialGroupUtilization({})).toBeUndefined();
    });

    it('should label a percentage', () => {
        expect(attendancePercentageLabel(67)).toBe('Ø 67%');
    });

    it.each([
        { average: 6.666666, expected: 6.7 },
        { average: 7, expected: 7 },
        { average: 0.04, expected: 0 },
    ])('should round the average $average to $expected for display', ({ average, expected }) => {
        expect(formatAverageAttendance(average)).toBe(expected);
    });

    it.each([
        { percentage: 0, expected: 'normal' },
        { percentage: 69, expected: 'normal' },
        { percentage: 70, expected: 'almostFull' },
        { percentage: 79, expected: 'almostFull' },
        { percentage: 80, expected: 'nearlyFull' },
        { percentage: 89, expected: 'nearlyFull' },
        { percentage: 90, expected: 'overfull' },
        { percentage: 120, expected: 'overfull' },
    ])('should classify $percentage% as $expected', ({ percentage, expected }) => {
        expect(attendanceLevel(percentage)).toBe(expected);
    });
});
