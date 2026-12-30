import { describe, expect, it } from 'vitest';

import {
    behaviorProblems,
    countBehaviorChanges,
    joinDuration,
    splitDuration,
    toInputDate,
    toPolicyDate,
    withBehavior,
} from 'app/sandbox/manage/policy-editor/sandbox-test-behavior.util';

describe('sandbox test behavior helpers', () => {
    it('splits and joins the durations of Ares', () => {
        expect(splitDuration('500 MILLISECONDS')).toEqual({ amount: '500', unit: 'MILLISECONDS' });
        expect(splitDuration('5 WEEKS')).toBeUndefined();
        expect(splitDuration(undefined)).toBeUndefined();
        expect(joinDuration(2, 'SECONDS')).toBe('2 SECONDS');
    });

    it('shows a date without its time zone and writes it back with it', () => {
        expect(toInputDate('2026-12-24 23:59 Europe/Berlin')).toEqual({ local: '2026-12-24T23:59', zone: 'Europe/Berlin' });
        expect(toInputDate('tomorrow')).toEqual({ local: '', zone: '' });
        expect(toPolicyDate('2026-12-24T23:59', 'Europe/Berlin')).toBe('2026-12-24 23:59 Europe/Berlin');
    });

    it('leaves out a category without a setting, and the section without a category', () => {
        const behavior = { timeout: { limit: '2 SECONDS' }, output: { mirrored: true } };

        expect(withBehavior(behavior, 'output', { mirrored: undefined })).toEqual({ timeout: { limit: '2 SECONDS' }, output: undefined });
        expect(withBehavior({ output: { mirrored: true } }, 'output', {})).toBeUndefined();
        expect(withBehavior(undefined, 'feedback', { privilegedOnly: false })).toEqual({ feedback: { privilegedOnly: false } });
    });

    it('counts each setting that differs', () => {
        const before = { timeout: { limit: '2 SECONDS', gracePeriod: '1 SECONDS' }, visibility: { deadline: 'a', hideOtherTests: false } };

        expect(countBehaviorChanges(before, { timeout: { limit: '3 SECONDS' }, visibility: { deadline: 'a', hideOtherTests: false, hiddenTests: [] } })).toBe(2);
        expect(countBehaviorChanges(before, undefined)).toBe(4);
        expect(countBehaviorChanges(undefined, undefined)).toBe(0);
    });

    it('names what Ares would refuse', () => {
        expect(behaviorProblems(undefined)).toEqual([]);
        expect(behaviorProblems({ output: { managedBy: 'CUSTOM' } })).toEqual(['customManager']);
        const deadline = '2026-12-24 23:59 Europe/Berlin';
        expect(behaviorProblems({ visibility: { deadline, runBefore: deadline } })).toEqual(['runBefore']);
        expect(behaviorProblems({ visibility: { deadline, runBefore: '2026-12-01 08:00 Europe/Berlin' } })).toEqual([]);
    });
});
