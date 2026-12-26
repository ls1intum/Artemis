import { expect, test } from '@playwright/test';

test.describe('Application startup', { tag: '@fast' }, () => {
    test('Shows the loading screen and offers help while scripts are pending, then finishes startup', async ({ page }) => {
        let resume!: () => void;
        const pending = new Promise<void>((resolve) => (resume = resolve));
        await page.route('**/*', async (route) => {
            if (route.request().resourceType() === 'script') {
                await pending;
            }
            await route.continue();
        });

        const status = page.getByTestId('loading-status');
        try {
            // A parser-blocking script would prevent the loading screen itself from appearing.
            await page.goto('/', { waitUntil: 'commit' });
            await expect(page.getByTestId('loading-spinner')).toBeVisible();
            await expect(status).toBeHidden();
            await expect(status).toBeVisible({ timeout: 15000 });
            await expect(page.getByTestId('loading-spinner')).toBeHidden();
            await expect(status.getByRole('heading')).toHaveText('Artemis is taking longer than expected to load');
        } finally {
            resume();
        }
        await expect(page.getByRole('main')).toBeVisible({ timeout: 30000 });
        await expect(status).toHaveCount(0);
    });

    test('Shows recovery instructions when the application script fails to download', async ({ page }) => {
        await page.route('**/*', (route) => (route.request().resourceType() === 'script' ? route.abort() : route.continue()));
        await page.goto('/', { waitUntil: 'commit' });
        const status = page.getByTestId('loading-status');
        await expect(status.getByRole('heading')).toHaveText('Artemis could not load');
        await expect(status.getByRole('link', { name: 'upgrade your browser' })).toBeVisible();
        await expect(page.getByTestId('loading-spinner')).toBeHidden();
    });
});

test.describe('Startup without JavaScript', { tag: '@fast' }, () => {
    test.use({ javaScriptEnabled: false });

    test('Keeps recovery instructions visible without running any scripts', async ({ page }) => {
        await page.goto('/', { waitUntil: 'domcontentloaded' });
        await expect(page.getByRole('heading', { name: 'Enable JavaScript to use Artemis.' })).toBeVisible();
        await expect(page.getByTestId('loading-status').getByRole('link')).toBeVisible();
        await expect(page.getByTestId('loading-spinner')).toBeHidden();
    });
});

test.describe('Offline startup', { tag: '@fast' }, () => {
    test.use({ serviceWorkers: 'allow' });

    test('Offers a retry on an offline root navigation and loads the application again online', async ({ page, context, request, browserName }) => {
        test.skip(browserName === 'firefox', 'Playwright keeps the Firefox service worker online when its browser context goes offline.');
        // WebConfigurer serves static JSON as text/html, including the production service worker manifest.
        const info = await request.get('/management/info');
        expect(info.ok()).toBe(true);
        test.skip((await info.json()).activeProfiles.includes('dev'), 'The Angular development server has no production service worker.');

        const manifest = await request.get('/ngsw.json');
        expect(manifest.ok()).toBe(true);
        const config = await manifest.json();
        expect(config).toMatchObject({ index: '/content/offline.html', navigationRequestStrategy: 'freshness' });
        // A partial video response cannot match the hash of the complete file and would disable this worker version.
        expect(Object.keys(config.hashTable).filter((path) => path.endsWith('.webm'))).toEqual([]);
        await page.goto('/');
        await expect(page.getByRole('main')).toBeVisible();
        // An online navigation through the worker must still render the application.
        await page.waitForFunction(() => !!navigator.serviceWorker.controller, undefined, { timeout: 45000 });
        await page.reload();
        await expect(page.getByRole('main')).toBeVisible();
        await expect(page.getByRole('heading', { name: 'Artemis is offline' })).toHaveCount(0);
        // Outside localhost Angular defers prefetching until the worker is idle, even after it controls the page.
        await expect.poll(() => page.evaluate(async () => !!(await caches.match('/content/offline.html'))), { timeout: 35000 }).toBe(true);
        await context.setOffline(true);
        try {
            const response = await page.reload({ waitUntil: 'domcontentloaded' });
            expect(response?.status()).toBe(200);
            await expect(page.getByRole('heading', { name: 'Artemis is offline' })).toBeVisible();
            await page.goto('/?from=offline-test');
            await expect(page.getByRole('heading', { name: 'Artemis is offline' })).toBeVisible();
        } finally {
            await context.setOffline(false);
        }

        await page.getByRole('link', { name: 'Try again' }).click();
        await expect(page).toHaveURL('/?from=offline-test');
        await expect(page.getByRole('main')).toBeVisible();
        await expect(page.getByRole('heading', { name: 'Artemis is offline' })).toHaveCount(0);
    });
});
