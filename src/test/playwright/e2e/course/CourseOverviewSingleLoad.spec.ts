import { expect } from '@playwright/test';
import { test } from '../../support/fixtures';
import { admin, studentOne } from '../../support/users';
import { expectToStay } from '../../support/polling';

/**
 * Entering a course must load the course shell and its tab availability exactly once each.
 *
 * Originally a regression test for issue #12905, where a redundant routerLink on the course card produced two
 * navigations to the same URL (with onSameUrlNavigation: 'reload'), canceling the first navigation's fetch and
 * re-issuing it. The duplicate-request assertion is kept; what changed is which endpoints a course entry uses.
 */
test.describe('Course overview navigation', { tag: '@fast' }, () => {
    // Automatic page recovery would add requests outside this navigation contract.
    test.use({ recoverNavigation: false });

    test('loads the course shell and tabs once each', async ({ page, login, courseManagementAPIRequests }) => {
        await login(admin);
        const course = await courseManagementAPIRequests.createCourse();
        await courseManagementAPIRequests.addStudentToCourse(course, studentOne);

        const requests = { forOverview: 0, availableTabs: 0 };
        page.on('request', (request) => {
            if (request.url().includes(`courses/${course.id}/for-overview`)) {
                requests.forOverview++;
            } else if (request.url().includes(`courses/${course.id}/available-tabs`)) {
                requests.availableTabs++;
            }
        });

        await login(studentOne, '/courses');

        // Enter the course via the card (SPA navigation), mirroring how a student opens a course
        const courseCard = page.locator(`#course-${course.id}-header`);
        await courseCard.click();
        await page.waitForURL(`**/courses/${course.id}/**`);

        // The regression this guards is a duplicate request, which may arrive a little later than the first one.
        const once = { forOverview: 1, availableTabs: 1 };
        await expect.poll(() => requests, { timeout: 15_000 }).toEqual(once);
        await expectToStay(page, 'each request is sent once', () => requests, once);
    });

    test('loads exercises only when the exercises tab is opened, and reloads them when it is selected again', async ({ page, login, courseManagementAPIRequests }) => {
        await login(admin);
        const course = await courseManagementAPIRequests.createCourse();
        await courseManagementAPIRequests.addStudentToCourse(course, studentOne);

        const exercisesForOverview = `courses/${course.id}/exercises-for-overview`;
        const exerciseRequests: string[] = [];
        page.on('request', (request) => {
            if (request.url().includes(exercisesForOverview)) {
                exerciseRequests.push(request.url());
            }
        });

        // Home does not load the full exercise graph; opening Exercises loads it once.
        await login(studentOne, `/courses/${course.id}`);
        await page.waitForURL(`**/courses/${course.id}/home`);
        expect(exerciseRequests).toHaveLength(0);
        await page.locator(`jhi-course-sidebar a[href="/courses/${course.id}/exercises"]`).first().click();
        await expect.poll(() => exerciseRequests.length, { timeout: 15_000 }).toBe(1);

        // Selecting the tab that is already open acts as a refresh, so the data cannot go stale behind the user
        // Scoped to the sidebar: the refresh is driven by the sidebar reporting the click, so any other link to the
        // same URL elsewhere on the page would navigate without being a tab selection
        await page.locator(`jhi-course-sidebar a[href="/courses/${course.id}/exercises"]`).first().click();
        await expect.poll(() => exerciseRequests.length, { timeout: 15_000 }).toBe(2);

        // And it stays at two: the refresh is one request, not a loop
        await expectToStay(page, 'the refresh sends one request', () => exerciseRequests.length, 2);
    });
});
