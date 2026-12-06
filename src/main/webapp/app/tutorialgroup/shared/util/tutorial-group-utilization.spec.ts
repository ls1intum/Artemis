import { describe, expect, it } from 'vitest';
import { attendanceColor, attendancePercentageLabel, formatAverageAttendance, tutorialGroupUtilization } from 'app/tutorialgroup/shared/util/tutorial-group-utilization';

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
        { average: 6.666666, expected: '6.7' },
        { average: 7, expected: '7' },
        { average: 0.04, expected: '0' },
    ])('should round the average $average to $expected for display', ({ average, expected }) => {
        expect(formatAverageAttendance(average, 'en')).toBe(expected);
    });

    it.each([
        { percentage: 0, expected: 'var(--success)' },
        { percentage: 69, expected: 'var(--success)' },
        { percentage: 70, expected: 'var(--warning)' },
        { percentage: 79, expected: 'var(--warning)' },
        { percentage: 80, expected: 'color-mix(in srgb, var(--warning) 50%, var(--danger))' },
        { percentage: 89, expected: 'color-mix(in srgb, var(--warning) 50%, var(--danger))' },
        { percentage: 90, expected: 'var(--danger)' },
        { percentage: 120, expected: 'var(--danger)' },
    ])('should use $expected for $percentage% attendance', ({ percentage, expected }) => {
        expect(attendanceColor(percentage)).toBe(expected);
    });
});
