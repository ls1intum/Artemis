import { expect } from '@playwright/test';
import { test } from '../support/fixtures';
import { UserRole, admin } from '../support/users';

const TEST_USER = { username: 'passkey_reminder_e2e', password: 'passkey_reminder_e2e' };

test.beforeEach(async ({ login, userManagementAPIRequests }) => {
    await login(admin);
    // A user that an earlier run left behind is removed first.
    await userManagementAPIRequests.deleteUser(TEST_USER.username);
    const response = await userManagementAPIRequests.createUser(TEST_USER.username, TEST_USER.password, UserRole.Student);
    expect(response.status()).toBe(201);
});

test.afterEach(async ({ login, userManagementAPIRequests }) => {
    await login(admin);
    await userManagementAPIRequests.deleteUser(TEST_USER.username);
});

test('Passkey reminder modal is not displayed on re-login after remind me in 30 days was chosen', async ({ page, loginPage, navigationBar }) => {
    // Ensure the passkey setup modal is shown on every page load.
    // The shared init script suppresses the modal by storing a far-future reminder date, so removing
    // that key is all it takes to get the modal back.
    // Logout in Artemis is SPA navigation (no page reload), so this init script fires only once
    // during page.goto('/sign-in'), and the key set by "Remind me in 30 days" persists afterward.
    // Artemis adds frames after the login, and the script runs in them as well. They share the storage, so without the
    // condition a frame that is added late would remove the date that "Remind me in 30 days" has just stored.
    await page.addInitScript(() => {
        if (window === window.top) {
            localStorage.removeItem('earliestSetupPasskeyReminderDate');
        }
    });

    // First login — clear the admin session from beforeEach
    await page.context().clearCookies();
    await page.goto('/sign-in');
    await loginPage.login(TEST_USER);

    // Modal should appear since the test user has no passkeys
    await expect(page.getByRole('button', { name: 'Remind Me in 30 Days' })).toBeVisible();
    await page.getByRole('button', { name: 'Remind Me in 30 Days' }).click();

    // Wait for navigation after dismissing the modal
    await page.waitForURL('**/courses**');

    // Logout — SPA navigation, localStorage key set by "Remind me in 30 days" persists
    await navigationBar.logout();

    // Second login — the 30-day suppression stored in localStorage should prevent the modal
    await loginPage.login(TEST_USER);
    await page.waitForURL('**/courses**');

    // Modal must not appear on re-login
    await expect(page.getByRole('button', { name: 'Remind Me in 30 Days' })).not.toBeVisible();
});
