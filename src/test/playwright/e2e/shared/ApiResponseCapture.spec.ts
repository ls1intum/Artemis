import { expect } from '@playwright/test';

import { test } from '../../support/fixtures';
import { readResponseJson } from '../../support/utils';

/** Transfer size the browser reports for a script whose cached copy the server only confirmed (304), as the dev server does. */
const REVALIDATED_TRANSFER_SIZE = 300;

/** The capture of API responses runs in every test, so a mistake in it slows down or breaks the whole suite. */
test.describe('Capture of API responses', { tag: '@fast' }, () => {
    test('Keeps the browser cache, so that a second page load does not download the client again', async ({ page }) => {
        const loadPageAndCountDownloadedScripts = async () => {
            await page.goto('/sign-in');
            await expect(page.locator('#username')).toBeVisible();
            const sizes = await page.evaluate(() =>
                performance
                    .getEntriesByType('resource')
                    .filter((entry) => new URL(entry.name).pathname.endsWith('.js'))
                    .map((entry) => (entry as PerformanceResourceTiming).transferSize),
            );
            expect(sizes.length, 'the page loads scripts').toBeGreaterThan(0);
            return sizes.filter((size) => size > REVALIDATED_TRANSFER_SIZE).length;
        };

        expect(await loadPageAndCountDownloadedScripts(), 'the first load downloads the scripts').toBeGreaterThan(0);
        expect(await loadPageAndCountDownloadedScripts(), 'the second load takes all scripts from the cache').toBe(0);
    });

    test('Keeps the answer to a POST request after the page has moved on', async ({ page }) => {
        await page.goto('/sign-in');
        const responsePromise = page.waitForResponse('**/api/core/public/authenticate');
        // An empty login is refused by the validation, so the request has an answer but no effect
        await page.evaluate(() => void fetch('/api/core/public/authenticate', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{}' }));
        const response = await responsePromise;
        await page.reload();

        expect(await readResponseJson(response)).toMatchObject({ status: 400, message: 'error.validation' });
    });
});
