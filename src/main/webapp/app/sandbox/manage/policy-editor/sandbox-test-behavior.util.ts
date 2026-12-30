import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { SandboxTestBehavior } from 'app/openapi/model/sandbox-test-behavior';

/** Pure helpers of the test behavior settings, whose durations and dates Ares writes as text. */

export type BehaviorCategory = keyof SandboxTestBehavior;

export const BEHAVIOR_CATEGORIES: readonly BehaviorCategory[] = ['timeout', 'output', 'feedback', 'visibility'];

/** The units Ares reads, which are the constants of the Java class TimeUnit. */
export const TIME_UNITS = ['NANOSECONDS', 'MICROSECONDS', 'MILLISECONDS', 'SECONDS', 'MINUTES', 'HOURS', 'DAYS'] as const;

export type TimeUnit = (typeof TIME_UNITS)[number];

/** @returns the amount and the unit of a duration such as "2 SECONDS"; undefined if it is none */
export function splitDuration(duration: string | undefined): { amount: string; unit: TimeUnit } | undefined {
    const [amount, unit] = duration?.split(' ') ?? [];
    const known = TIME_UNITS.find((candidate) => candidate === unit);
    return amount && known ? { amount, unit: known } : undefined;
}

export function joinDuration(amount: number, unit: TimeUnit): string {
    return `${amount} ${unit}`;
}

/** @returns a date such as "2026-12-24 23:59 Europe/Berlin" as the value of a date input, which has no time zone, and the time zone next to it */
export function toInputDate(date: string | undefined): { local: string; zone: string } {
    const match = date?.match(/^(\S{10})[ T](\S+) (\S+)$/);
    return match ? { local: `${match[1]}T${match[2]}`, zone: match[3] } : { local: '', zone: '' };
}

/** @returns the value of a date input as Ares writes a date; the inverse of {@link toInputDate} */
export function toPolicyDate(local: string, zone: string): string {
    return `${local.replace('T', ' ')} ${zone}`;
}

function isConfigured(value: unknown): boolean {
    return value !== undefined && value !== null && !(Array.isArray(value) && !value.length);
}

/** @returns the settings with one category replaced; a category without a setting is left out, and undefined if none is left */
export function withBehavior<C extends BehaviorCategory>(behavior: SandboxTestBehavior | undefined, category: C, value: SandboxTestBehavior[C]): SandboxTestBehavior | undefined {
    const changed = cloneWith(behavior ?? {}, { [category]: Object.values(value ?? {}).some(isConfigured) ? value : undefined });
    return BEHAVIOR_CATEGORIES.some((candidate) => changed[candidate]) ? changed : undefined;
}

/** @returns how many settings differ, where a setting that is absent equals an empty list */
export function countBehaviorChanges(before: SandboxTestBehavior | undefined, after: SandboxTestBehavior | undefined): number {
    return BEHAVIOR_CATEGORIES.reduce((count, category) => {
        const previous = new Map(Object.entries(before?.[category] ?? {}).filter(([, value]) => isConfigured(value)));
        const current = new Map(Object.entries(after?.[category] ?? {}).filter(([, value]) => isConfigured(value)));
        const fields = new Set([...previous.keys(), ...current.keys()]);
        return count + [...fields].filter((field) => JSON.stringify(previous.get(field)) !== JSON.stringify(current.get(field))).length;
    }, 0);
}

/** The keys of the texts that name what Ares would refuse in the settings, as far as the editor can tell before the server checks them. */
export function behaviorProblems(behavior: SandboxTestBehavior | undefined): ('customManager' | 'runBefore')[] {
    const problems: ('customManager' | 'runBefore')[] = [];
    if (behavior?.output?.managedBy === 'CUSTOM' && !behavior.output.customManager) {
        problems.push('customManager');
    }
    const deadline = toInputDate(behavior?.visibility?.deadline);
    const runBefore = toInputDate(behavior?.visibility?.runBefore);
    // Dates of different time zones are left to the server; the editor writes both in the same one.
    if (runBefore.local && runBefore.zone === deadline.zone && runBefore.local >= deadline.local) {
        problems.push('runBefore');
    }
    return problems;
}
