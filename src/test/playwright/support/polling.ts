import { Page, expect } from '@playwright/test';
import { API_POLLING_INTERVAL, BUILD_FINISH_TIMEOUT } from './timeouts';

/**
 * Reads a value again and again until it is accepted, and returns it. Use it for a state that only the API shows, e.g. a finished build; for
 * everything on the page, a web-first assertion waits by itself.
 *
 * A failed read is repeated like a value that is not accepted yet. When the time is over, the error of the last attempt is reported.
 *
 * @param awaited what the caller waits for, shown in the error message
 * @param read reads the current value
 * @param isAccepted whether the value is the awaited one
 */
export async function readUntil<T>(
    awaited: string,
    read: () => Promise<T>,
    isAccepted: (value: T) => boolean,
    { interval = API_POLLING_INTERVAL, timeout = BUILD_FINISH_TIMEOUT } = {},
): Promise<T> {
    let value!: T;
    await expect(async () => {
        value = await read();
        expect(isAccepted(value), awaited).toBe(true);
    }).toPass({ intervals: [interval], timeout });
    return value;
}

/**
 * Checks that nothing changes a value for a while, e.g. that no second request follows. No event tells that something does not happen, so this is
 * the place for a fixed wait; everything that does happen is awaited with a web-first assertion or {@link readUntil}.
 *
 * @param what what must stay as it is, shown in the error message
 * @param read reads the current value
 * @param expected the value now and at the end of the time
 */
export async function expectToStay<T>(page: Page, what: string, read: () => T, expected: T, duration = 1500) {
    expect<unknown>(read(), what).toEqual(expected);
    // eslint-disable-next-line no-restricted-syntax
    await page.waitForTimeout(duration);
    expect<unknown>(read(), what).toEqual(expected);
}
