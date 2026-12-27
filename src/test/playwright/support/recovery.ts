import { test } from '@playwright/test';

/**
 * Records that a test had to recover from a page that did not settle (typically a lazy chunk that failed to load under heavy load and
 * left the router on the wrong route). The recovery is bounded to one attempt and shows up as an annotation in the report, so a test
 * that only passes thanks to it stays visible instead of turning into a silent flake.
 */
export function annotateRecovery(what: string) {
    console.warn(`[recovery] ${what}`);
    try {
        test.info().annotations.push({ type: 'recovered-navigation', description: what });
    } catch {
        // Not running inside a test (e.g. a plain script): the console warning above is all there is to record.
    }
}
