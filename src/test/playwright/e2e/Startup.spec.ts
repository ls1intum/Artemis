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
