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
    });

    for (const healthCheck of healthChecks) {
        test(`Checks ${healthCheck.name} health`, async () => {
            const statusLocator = page.locator(`[data-testid="healthCheck"] ${healthCheck.selector} [data-testid="status-cell"]`);
            await expect(statusLocator).toHaveText(healthCheck.expectedStatus, { timeout: 5000 });
        });
    }

    test('Shows the overall status of the system', async () => {
        const overallStatus = page.getByTestId('overall-status');
        await expect(overallStatus).toBeVisible({ timeout: 10000 });
        // The optional external systems are not part of the test environment, so the system is operational or degraded, but its core is not down
        await expect(overallStatus).not.toHaveAttribute('data-status', 'DOWN');
    });

    test('Identifies the database and the continuous integration server', async () => {
        // The figures of the build capacity are only reported by LocalCI, so that they are covered by the unit tests, while every provider names its product
        await expect(page.locator('[data-testid="healthCheck"] #db [data-testid="product-info"]')).toHaveText(/\S/, { timeout: 5000 });
        await expect(page.locator('[data-testid="healthCheck"] #continuousIntegrationServer [data-testid="product-info"]')).toHaveText(/\S/, { timeout: 5000 });
    });

    test('Checks websocket connection health', async () => {
        await expect(page.getByTestId('healthCheck').getByTestId('websocketConnection').getByTestId('status-cell')).toHaveText('Connected', { timeout: 30_000 });
    });
});
