import { test } from '../support/fixtures';
import { admin } from '../support/users';
import { Page, expect } from '@playwright/test';
import { Commands } from '../support/commands';

const healthChecks = [
    { selector: '#continuousIntegrationServer', name: 'continuous integration server', expectedStatus: 'UP' },
    { selector: '#db', name: 'db', expectedStatus: 'UP' },
    ...(process.env.DISTRIBUTED_DATA_PROVIDER?.toLowerCase() === 'redis' ? [{ selector: '#redis', name: 'redis', expectedStatus: 'UP' }] : []),
    { selector: '#ping', name: 'ping', expectedStatus: 'UP' },
    { selector: '#readinessState', name: 'readiness state', expectedStatus: 'UP' },
    { selector: '#websocketBroker', name: 'websocket broker', expectedStatus: 'UP' },
];

test.describe('Check artemis system health', { tag: '@fast' }, () => {
    let page: Page;

    test.beforeAll('Login as admin and visit system health page', async ({ browser }) => {
        page = await browser.newPage();
        await Commands.login(page, admin, '/admin/health');
        // Wait for the page to fully load
        await page.waitForLoadState('domcontentloaded');
    });

    for (const healthCheck of healthChecks) {
        test(`Checks ${healthCheck.name} health`, async () => {
            const statusLocator = page.locator(`[data-testid="healthCheck"] ${healthCheck.selector} [data-testid="status-cell"]`);
            await expect(statusLocator).toHaveText(healthCheck.expectedStatus, { timeout: 5000 });
        });
    }

    test('Shows the overall status of the system', async () => {
        const overallStatus = page.locator('[data-testid="overall-status"]');
        await expect(overallStatus).toBeVisible({ timeout: 10000 });
        // The optional external systems are not part of the test environment, so the system is operational or degraded, but its core is not down
        await expect(overallStatus).not.toHaveAttribute('data-status', 'DOWN');
    });

    test('Identifies the database and the continuous integration server', async () => {
        // The figures of the build capacity are only reported by LocalCI, so that they are covered by the unit tests, while every provider names its product
        await expect(page.locator('[data-testid="healthCheck"] #db [data-testid="product-info"]')).toHaveText(/\S/, { timeout: 5000 });
        await expect(page.locator('[data-testid="healthCheck"] #continuousIntegrationServer [data-testid="product-info"]')).toHaveText(/\S/, { timeout: 5000 });
    });

    // WebSocket connection test handled separately with reload mechanism since
    // the client-side WebSocket connection may take longer to establish on CI
    test('Checks websocket connection health', async () => {
        const statusLocator = page.locator('[data-testid="healthCheck"] [data-testid="websocketConnection"] [data-testid="status-cell"]');
        const timeout = 60000;
        const reloadInterval = 5000;
        const startTime = Date.now();

        while (Date.now() - startTime < timeout) {
            try {
                await expect(statusLocator).toHaveText('Connected', { timeout: reloadInterval });
                return; // Success
            } catch {
                // WebSocket not connected yet, reload and try again
                if (Date.now() - startTime + reloadInterval < timeout) {
                    await page.reload();
                    await page.waitForLoadState('domcontentloaded');
                }
            }
        }

        // Final check with remaining time
        await expect(statusLocator).toHaveText('Connected', { timeout: 5000 });
    });
});
