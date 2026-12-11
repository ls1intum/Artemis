import { describe, expect, it } from 'vitest';
import dayjs from 'dayjs/esm';
import { windowEndFormat } from 'app/metis/shared/window-end.util';

describe('window-end.util', () => {
    const reference = dayjs('2026-12-10T19:30:00');

    it('should show only the time of an end later on the same day', () => {
        expect(windowEndFormat(dayjs('2026-12-10T23:35:00'), reference)).toBe('time');
    });

    it('should show the date and the time of an end on a later day', () => {
        expect(windowEndFormat(dayjs('2026-12-11T21:43:00'), reference)).toBe('short');
        expect(windowEndFormat(dayjs('2026-12-17T19:30:00'), reference)).toBe('short');
    });

    it('should show the date and the time of an end on an earlier day', () => {
        expect(windowEndFormat(dayjs('2026-12-09T23:35:00'), reference)).toBe('short');
    });

    it('should fall back to the date and the time without an end', () => {
        expect(windowEndFormat(undefined, reference)).toBe('short');
    });
});
